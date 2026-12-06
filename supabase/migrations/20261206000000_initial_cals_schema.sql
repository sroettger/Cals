-- Cals initial schema: user-owned nutrition data with owner-only RLS.
-- updated_at is set by the client (last-writer-wins sync); intentionally NO trigger.

GRANT USAGE ON SCHEMA public TO postgres, anon, authenticated, service_role;

-- ---------------------------------------------------------------------------
-- user_profiles
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.user_profiles (
  user_id uuid PRIMARY KEY REFERENCES auth.users (id) ON DELETE CASCADE,
  display_name text,
  sex text DEFAULT 'male',
  birth_year int,
  height_cm real,
  start_weight_kg real,
  physique_mode text DEFAULT 'maintain' CHECK (physique_mode IN ('cut', 'maintain', 'lean_gain')),
  weekly_rate_pct real DEFAULT 0.5,
  training_goals jsonb DEFAULT '[]'::jsonb,
  training_days_mask int DEFAULT 42, -- bitmask Mon=1, Tue=2, Wed=4, Thu=8, Fri=16, Sat=32, Sun=64
  is_deload_week boolean DEFAULT false,
  custom_goals jsonb DEFAULT '[]'::jsonb, -- array of free-text strings (prompt-only context)
  supplement_stack jsonb DEFAULT '[]'::jsonb, -- array of supplement id strings
  evening_reminder_enabled boolean DEFAULT false,
  adaptive_tdee_kcal real,
  updated_at timestamptz DEFAULT now()
);

-- ---------------------------------------------------------------------------
-- meal_logs
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.meal_logs (
  id uuid PRIMARY KEY, -- client-generated
  user_id uuid NOT NULL REFERENCES auth.users (id) ON DELETE CASCADE,
  logged_at timestamptz NOT NULL,
  meal_type text,
  title text,
  portion_multiplier real DEFAULT 1,
  calories real,
  protein_g real,
  carbs_g real,
  fat_g real,
  fiber_g real,
  soluble_fiber_g real,
  sugar_g real,
  water_ml real,
  caffeine_mg real,
  items_json jsonb DEFAULT '[]'::jsonb,
  micros_json jsonb DEFAULT '{}'::jsonb,
  coach_note text,
  source text,
  health_connect_id text,
  deleted_at timestamptz,
  updated_at timestamptz DEFAULT now()
);

CREATE INDEX IF NOT EXISTS meal_logs_user_logged_at_idx ON public.meal_logs (user_id, logged_at DESC);
CREATE INDEX IF NOT EXISTS meal_logs_user_updated_at_idx ON public.meal_logs (user_id, updated_at);

-- ---------------------------------------------------------------------------
-- daily_checkins
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.daily_checkins (
  user_id uuid NOT NULL REFERENCES auth.users (id) ON DELETE CASCADE,
  date_key date NOT NULL,
  hydration_status text NULL CHECK (hydration_status IN ('low', 'enough', 'plenty')),
  scale_weight_kg real,
  active_kcal real,
  steps int,
  sleep_hours real,
  is_training_day_override boolean,
  updated_at timestamptz DEFAULT now(),
  PRIMARY KEY (user_id, date_key)
);

-- ---------------------------------------------------------------------------
-- favorite_meals
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.favorite_meals (
  id uuid PRIMARY KEY,
  user_id uuid NOT NULL REFERENCES auth.users (id) ON DELETE CASCADE,
  title text,
  payload_json jsonb NOT NULL,
  use_count int DEFAULT 0,
  deleted_at timestamptz,
  updated_at timestamptz DEFAULT now()
);

CREATE INDEX IF NOT EXISTS favorite_meals_user_updated_at_idx ON public.favorite_meals (user_id, updated_at);

-- ---------------------------------------------------------------------------
-- Row Level Security: owner-only access for every table
-- ---------------------------------------------------------------------------
DO $$
DECLARE
  t text;
BEGIN
  FOREACH t IN ARRAY ARRAY['user_profiles', 'meal_logs', 'daily_checkins', 'favorite_meals'] LOOP
    EXECUTE format('ALTER TABLE public.%I ENABLE ROW LEVEL SECURITY', t);

    EXECUTE format('DROP POLICY IF EXISTS %I ON public.%I', t || '_select_own', t);
    EXECUTE format('DROP POLICY IF EXISTS %I ON public.%I', t || '_insert_own', t);
    EXECUTE format('DROP POLICY IF EXISTS %I ON public.%I', t || '_update_own', t);
    EXECUTE format('DROP POLICY IF EXISTS %I ON public.%I', t || '_delete_own', t);

    EXECUTE format(
      'CREATE POLICY %I ON public.%I FOR SELECT TO authenticated USING (auth.uid() = user_id)',
      t || '_select_own', t);
    EXECUTE format(
      'CREATE POLICY %I ON public.%I FOR INSERT TO authenticated WITH CHECK (auth.uid() = user_id)',
      t || '_insert_own', t);
    EXECUTE format(
      'CREATE POLICY %I ON public.%I FOR UPDATE TO authenticated USING (auth.uid() = user_id) WITH CHECK (auth.uid() = user_id)',
      t || '_update_own', t);
    EXECUTE format(
      'CREATE POLICY %I ON public.%I FOR DELETE TO authenticated USING (auth.uid() = user_id)',
      t || '_delete_own', t);
  END LOOP;
END
$$;

-- ---------------------------------------------------------------------------
-- Grants (anon gets nothing; Supabase default privileges would otherwise grant it)
-- ---------------------------------------------------------------------------
REVOKE ALL ON public.user_profiles, public.meal_logs, public.daily_checkins, public.favorite_meals FROM anon;

GRANT SELECT, INSERT, UPDATE, DELETE ON public.user_profiles TO authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON public.meal_logs TO authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON public.daily_checkins TO authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON public.favorite_meals TO authenticated;

GRANT ALL ON public.user_profiles TO service_role;
GRANT ALL ON public.meal_logs TO service_role;
GRANT ALL ON public.daily_checkins TO service_role;
GRANT ALL ON public.favorite_meals TO service_role;

NOTIFY pgrst, 'reload schema';

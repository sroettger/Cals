# Cals — AI Nutrition & Bio Coach

Native Android app (`com.tsuro.cals`, Kotlin + Jetpack Compose) with a Supabase backend.
Snap a meal, scan a label, or type it; Gemini estimates ingredients and macros, a local USDA-based catalog
computes micronutrients, and an adaptive TDEE engine sets training-aware daily targets.

## Architecture

```mermaid
flowchart LR
  A["Android app<br/>(Room + outbox sync)"] -- "PostgREST (JWT, RLS)" --> DB[("Supabase Postgres")]
  A -- "Edge Functions (JWT)" --> F["analyze-meal / coach-advise / delete-account"]
  F -- "photo + context (transient)" --> G["Google Gemini<br/>(OpenAI-compatible API)"]
  A <-- "read/write (opt-in)" --> HC["Health Connect (on device)"]
```

| Path | What |
| --- | --- |
| `android/` | Native app: Compose single-screen deck, Room DB, outbox sync, Health Connect, USDA micronutrient catalog |
| `supabase/migrations/` | Schema: `user_profiles`, `meal_logs`, `daily_checkins`, `favorite_meals` (owner-only RLS) |
| `supabase/functions/analyze-meal` | Photo / label / text → items, macros, disambiguation chips, drink, coach note |
| `supabase/functions/coach-advise` | Close today's gap, fridge/menu photo plans, free-text questions |
| `supabase/functions/delete-account` | Deletes all user rows and the auth user (Play Store requirement) |
| `supabase/functions/_shared/` | `auth.ts` (CORS + JWT), `ai.ts` (Gemini client), `nutrition.ts` (validation, prompts, normalization) |
| `scripts/provision-supabase.mjs` | Zero-password project discovery/creation, migrations, auth redirects, secrets via the Management API |
| `public/` | GitHub Pages landing page + privacy policy (`/privacy/`) |

### Sync model

Every row carries a client-set `updated_at`; the app upserts through an outbox and the server keeps the last writer.
Deletes of meals/favorites are soft (`deleted_at`). There are intentionally no `updated_at` triggers.

### AI contracts

`analyze-meal` request:

```json
{ "mode": "photo|label|text|refine",
  "image_base64": "<jpeg base64, no data: prefix, ≤ 6 MB>",
  "images_base64": ["<jpeg base64>", "... (≤ 5 images, ≤ 6 MB each, ≤ 12 MB total)"],
  "text": "...",
  "meal_type": "breakfast|lunch|dinner|snack", "local_time": "2026-12-06T12:30:00",
  "current_draft": { "title": "...", "meal_type": "breakfast", "items": [], "drink": { "water_ml": 0, "caffeine_mg": 0 } },
  "context": { "physique_mode": "cut|maintain|lean_gain", "training_goals": [], "is_training_day": true,
               "is_deload_week": false, "remaining": { "kcal": 0, "protein_g": 0, "carbs_g": 0, "fat_g": 0, "fiber_g": 0 },
               "custom_goals": [], "today_workouts": [], "post_workout_recovery_needed": false,
               "tendon_recovery_focus": false, "recovery_biometrics": null },
  "catalog_keys": ["salmon_atlantic", "..."] }
```

Response: `{ title, meal_type, confidence, items[≤12]{name, catalog_key|null, grams, kcal, protein_g, carbs_g, fat_g, fiber_g},
chips[≤2]{id, question, options[2-3]{label, kcal_delta, protein_delta, carbs_delta, fat_delta, default}}, drink{water_ml, caffeine_mg}, coach_note }`.
`catalog_key` is always one of the supplied `catalog_keys` or `null`; every chip has exactly one default whose deltas are 0.

`coach-advise` request: `{ mode: "gap|fridge|menu|ask", image_base64?, images_base64?[≤5], question?, context: { ...as above, micro_gaps: [{nutrient, pct_of_target}], recent_meals: [], supplements: [] } }`
→ `{ headline, options[≤3]{title, description, kcal, protein_g, carbs_g, fat_g, fiber_g, why}, grocery_picks[≤3]{ingredient, reason}, safety_note|null }`.

Errors are `{ "error": "..." }` with 400 (invalid request / > 5 images), 401, 413 (image > 6 MB or total > 12 MB), 429 (AI busy) or 502 (AI failure).

## Setup & Deployment

All shared credentials (`SUPABASE_ACCESS_TOKEN`, `GEMINI_API_KEY`, `PLAY_SERVICE_ACCOUNT_JSON`, and `KEYSTORE_MASTER_SECRET`) live centrally in [sroettger/android-publisher](https://github.com/sroettger/android-publisher) — **zero secrets need to be copied into `sroettger/Cals`**:

1. **GitHub Pages** (`deploy-pages.yml`) uses OIDC with zero secrets to publish `https://sroettger.github.io/Cals/` and `https://sroettger.github.io/Cals/privacy/`.
2. **`sroettger/android-publisher`** provisions/updates the `Cals` Supabase project, applies SQL migrations, configures `cals://auth-callback`, syncs `GEMINI_API_KEY`, deploys all Edge Functions, builds the signed release `.aab`, and uploads to Google Play.
3. **Android CI** (`android-ci.yml`) compiles, unit-tests, and uploads a debug APK on every change under `android/`. (Optional standalone `deploy-supabase.yml` can also be run directly if `SUPABASE_ACCESS_TOKEN` and `GEMINI_API_KEY` are set.)

### Local development

```bash
# Edge function + provisioning tests
deno test --allow-env supabase/functions/_shared/
node --test scripts/*.test.mjs

# Android
cd android && ./gradlew compileDebugKotlin testDebugUnitTest assembleDebug
```

`SUPABASE_URL` / `SUPABASE_ANON_KEY` are injected into the Android `BuildConfig` from the environment
(`node scripts/provision-supabase.mjs --resolve` prints them, or writes them to `$GITHUB_OUTPUT` in CI).

## Publishing to Google Play

Signed release builds and Play uploads are handled centrally by
[sroettger/android-publisher](https://github.com/sroettger/android-publisher) — no signing secrets live in this repo:

```bash
gh workflow run publish-app.yml -R sroettger/android-publisher \
  -f app_repo=sroettger/Cals -f app_ref=main -f play_track=internal
```

## Privacy

Meal photos are sent transiently to Gemini through the Edge Functions and are never stored server-side; thumbnails
stay on the device. See [`public/privacy/index.html`](public/privacy/index.html).

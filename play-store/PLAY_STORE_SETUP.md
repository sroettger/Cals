# Google Play Console Setup — Cals (`com.tsuro.cals`)

## 1. Store Listing Copy

- **App name:** `Cals — AI Macros & Micros`
- **Short description (≤80 chars):**
  `Snap meals, hit adaptive macros & 24 micronutrients with Health Connect sync.`
- **Full description:**
  ```text
  Cals is an athletic AI nutrition, micronutrient, and bio-feedback coach built natively for Android.

  • Snap or Describe Any Meal: Point the in-app camera at your plate or nutrition label (or type what you ate). Review ingredients, adjust gram steppers, answer 1–2 quick hidden-calorie chips, or slide "Ate X%" before saving.
  • Deterministic 24-Micronutrient Radar: Gemini identifies whole foods and portions, while vitamins, minerals, electrolytes, soluble fiber, and omega-3 are computed deterministically from a bundled USDA table—never hallucinated. Credit your daily supplement stack and get high-density whole-food grocery picks.
  • 14-Day Adaptive TDEE & Training Carb Cycling: Starts with a Mifflin-St Jeor baseline and smoothly adapts to your real 14-day EWMA weight trend and logged intake. Carbs automatically cycle higher on lifting/training days and trim on rest or deload weeks while keeping protein locked.
  • Proactive Coach Advisor: Close today's macro gap, snap your open fridge/pantry for meal ideas using what you already have, or scan a restaurant menu. Add personal digestion or satiety goals to tailor every suggestion.
  • Two-Way Android Health Connect: Reads weight, workouts, steps, active calories, sleep, resting HR, and HRV; writes logged meals (macros + vitamins/minerals) and beverage hydration back to Health Connect.
  • Private by Design: Meal, fridge, and menu photos are processed transiently in memory and never stored on our servers. Thumbnails stay strictly on your device.
  ```

## 2. Graphics (in `play-store/`)

- **App icon (512 × 512 PNG):** `play-store/icon-512.png`
- **Feature graphic (1024 × 500 PNG):** `play-store/feature-graphic-1024x500.png`

## 3. Policy & Account Deletion URLs

- **Privacy Policy URL:** `https://sroettger.github.io/Cals/privacy/`
- **Account & Data Deletion URL:** `https://sroettger.github.io/Cals/privacy/#delete-data`

## 4. Health Connect Declaration Summary

Matches `android/app/src/main/AndroidManifest.xml` and `public/privacy/index.html` 1:1:

- **Read:** `Weight`, `Exercise`, `Steps`, `ActiveCaloriesBurned`, `SleepSession`, `RestingHeartRate`, `HeartRateVariabilityRmssd`
- **Write:** `Nutrition`, `Hydration`

## 5. Publishing via `sroettger/android-publisher`

```bash
gh workflow run publish-app.yml \
  -R sroettger/android-publisher \
  -f app_repo=sroettger/Cals \
  -f app_ref=main \
  -f play_track=internal
```

> **One-time Build #1 note:** Google Play's Publishing API requires creating the `com.tsuro.cals` app entry once in Play Console (**Create app**, paste Privacy Policy URL `https://sroettger.github.io/Cals/privacy/`, and upload the signed Build #1 `.aab` from the `sroettger/android-publisher` workflow artifacts to **Internal testing**). Every build after Build #1 publishes automatically.

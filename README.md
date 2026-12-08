# Swoll

Native Android (Kotlin, Jetpack Compose) workout app with an AI personal trainer, built for a beginner who trains at a gym, at home, or with bodyweight only.

## Install

Download the latest APK from [Releases](https://github.com/buddharage/swoll/releases) on an Android 14+ phone and open it (allow installs from your browser when asked). Each release is signed with the same key, so new versions install over old ones and keep your data.

## First run

1. Settings > AI Coach > Add API key. Paste an Anthropic API key from the Claude Console and tap "Save and test connection".
2. Today > Start onboarding chat. Coach asks about goals, schedule, equipment and injuries, then builds your program.
3. Today > Connect Health Connect. Recovery data (sleep, resting heart rate, HRV, steps, weight) feeds the pre-workout check-in, and finished workouts are written back with calories.

The Coach button on every screen can do anything the app can: log sets, swap exercises, trim a workout to the time you have left, edit your program.

## Cloud sync and MCP (Claude / Gemini)

Sync pushes your data to `swoll_*` tables in your Supabase project; the MCP server lets Claude or Gemini read and edit it.

1. Run `supabase/schema/swoll_schema.sql`, then `supabase/schema/swoll_exercise_seed.sql`, in the project's SQL editor. Both only create or update `swoll_*` objects.
2. In the app: Settings > Cloud sync. Enter the project URL and publishable (anon) key, sign in, Sync now.
3. Deploy the MCP server: `supabase functions deploy mcp --project-ref <ref> --no-verify-jwt --use-api`. Don't run `supabase config push`; it would overwrite the shared project's settings.
4. OAuth for MCP clients needs: Authentication > OAuth Server enabled with dynamic client registration, asymmetric JWT signing keys, and `supabase/consent/index.html` hosted at `<Site URL>/oauth/consent` (fill in the publishable key first).
5. Connect: Claude > Settings > Connectors > Add custom connector with `https://<ref>.supabase.co/functions/v1/mcp`. Gemini CLI: add `{"mcpServers": {"swoll": {"httpUrl": "<same URL>"}}}` to `settings.json`, then `/mcp auth swoll`.

## Build

JDK 17+ and the Android SDK (platform 37.2, build-tools 36). `./gradlew testDebugUnitTest assembleDebug`. Release signing reads `SWOLL_KEYSTORE*` properties from `~/.gradle/gradle.properties`.

Seed data: `tools/exercise_curation.py` is the curated library; `tools/build_seed.py` regenerates `app/src/main/assets/exercises.json` from free-exercise-db, and `tools/build_exercise_sql.py` regenerates the Supabase seed.

## Credits

Exercise instructions and photos: [free-exercise-db](https://github.com/yuhonas/free-exercise-db) (Unlicense). Videos: [wger](https://wger.de) (CC BY-SA 4.0), streamed with attribution. Charts: [Vico](https://github.com/patrykandpatrick/vico) (Apache 2.0).

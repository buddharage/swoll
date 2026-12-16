# Swoll

Swoll is an Android workout app with an AI personal trainer built in. It's made for someone who's new to lifting: it gives you a program, tells you what weight to put on the bar, shows you how to do each exercise, and adjusts when you're tired, short on time, or training somewhere without the usual equipment.

It runs on Android 14 and newer. Everything except the AI Coach works offline.

## What it does

### A program that fits you

The first time you open the app you chat with Coach. It asks about your goals, how many days a week you can train, how long your sessions are, what equipment you have at the gym and at home, and any injuries. Then it writes a program for you. Until you do that chat, you're on a built-in 3-day beginner full-body plan.

You can redo the onboarding chat from Settings, or just ask Coach to change the program later.

Your date of birth, sex and height live in Settings > About you (height in feet and inches, or cm), and Coach asks for them during onboarding. Your current weight comes from Health Connect, so weigh-ins from Google Health, Fitbit or a smart scale show up on their own; you only type it in if Health Connect has none. Progress shows your BMI from that weight and your height, and body fat when your scale records it. Coach uses all of these when it designs your program, and the app uses them for the calorie estimate it saves to Health Connect.

### Gym or home

The Today screen has a Gym / Home toggle. Every exercise in your program belongs to a movement pattern (squat, hinge, horizontal push, vertical pull and so on), and when you switch location the app swaps each exercise for one of the same pattern that your equipment allows. A barbell bench press at the gym becomes a dumbbell press at home. The card shows what it was swapped from. Travelling with no equipment at all? Ask Coach for a no-equipment workout: it swaps everything to bodyweight moves and logs it like any other.

Your history is kept per exercise, so when you go back to the gym your barbell numbers are still there.

### Picking a day

Today shows your program's days with the next one in rotation marked "up next". Tap another day to do that one instead. Want an extra session this week, or something that isn't in your program, like an arms day? Ask Coach for a one-off workout. It builds and starts it without changing your program or moving the rotation, and favours muscles that have recovered.

Under the day you've picked, Today lists any of its muscles that are still recovering, with an estimated percentage. It's an estimate: a muscle counts as fully recovered 48 hours after you train it, a window Swoll chose to match the 36 to 48 hours that muscle protein synthesis stays raised after a session (ACSM 2009 position stand). That window, the steady fade across it and the cost of each set (ten hard sets take a muscle to 0%) are Swoll's own numbers, not published ones.

### Readiness check-in

Before each workout there's a quick check-in: how's your energy, how sore are you. If you're good to go, the workout starts straight away. If you've connected Health Connect, it also looks at last night's sleep, resting heart rate and HRV. If the signals are bad, the workout drops a set per exercise, or a set plus some weight, and it tells you why.

### Coached workouts

Each workout starts with a five-minute warm-up: easy cycling at the gym, or a no-equipment routine at home and on the road. Ask Coach to change either one and it's saved for next time. Every exercise card has:

- photos, plus a video for exercises that have one
- form cues for setup, execution and breathing, and two common beginner mistakes
- warm-up sets ramping up to your working weight, when Coach adds them
- your sets, prefilled from last time

Logging a set is one tap. Adjust weight and reps with the +/- buttons, or tap the number to type it, and rate it Easy, Good or Hard (or a finer RPE 1 to 10) if you want to. Tap a logged set to fix it.

The first time you do a lift, its weight comes from published research, not a guess: half of a beginner's one-rep max for your sex and body weight (Strength Level standards), lowered for age along their age tables, and 40% for ages 65 and up or high blood pressure, following ACSM and American Heart Association starting intensities. Asthma doesn't lower the weight, since asthma guidelines (EAACI, GINA) prescribe strength training as for anyone else; the warm-up reminds you to warm up fully and keep your inhaler with you. Lifts without a published standard, or a profile without sex and weight, use a hand-set default. Your energy check-in can still trim the day's loads.

Weights and reps move up on their own. Each set has its own rep target, and every session one set climbs a rep, first set first. Once every set reaches the top of the range, the weight goes up one step and the reps restart where your estimated one-rep max says you can work with two reps in reserve. A session rated Easy climbs two sets; a Hard set holds things where they are. Weights round to standard steps (for example 5 lb dumbbells), not your own plates. If a lift stays at the same weight for three full sessions without adding a rep, the next session drops it about 10% so you can build back up, and Today says why.

Exercises don't have to go in order. Tap another exercise's name to do it next, or use its menu to swap it for something your equipment allows (joint-friendly only, if you like) or skip it. If a rack, bench or cable station is taken, mark it in the swap list and the options leave it out.

Log the last set of the last exercise and the workout finishes and saves itself. The workout clock stops at 90 minutes, and a workout left running longer is saved as 90 minutes.

Short on time or energy? Tap End early: the sets you've logged are saved and count, and the rest are skipped. Weight only goes up next time on lifts where you finished every set. If you'd rather the session not count at all, use the menu and Abandon workout, which throws away everything logged in it.

### Classes

Did a yoga or spin class? Tap "Log a class" on Today, pick the type, how long it was and which day in the last week, or just tell Coach. Classes count toward your streak and workouts per week, appear in your recent workouts, and are saved to Health Connect as that activity with an estimated calorie burn. Yoga, cycling, pilates, HIIT, running, walking, swimming, dance and boxing are built in, plus Other.

### Rest timer

Finishing a working set starts a rest timer: 150 seconds for big compound lifts, 90 for bodyweight compounds, 75 for accessories. It runs in a notification, so it keeps going with the screen locked. You can add or remove 15 seconds or skip it from the lock screen, and the phone vibrates and plays a sound when it's done.

### Workout summary

When you finish, you get the total weight lifted, any personal records, the muscles you trained, every set you logged and one tip for next time. The workout is saved to Health Connect with an estimated calorie burn, so it shows up in Google Fit, Fitbit or whatever else reads from Health Connect.

### Coach

The Coach button on every screen opens a chat with the AI trainer, and Coach can do anything you can do in the app: log or fix a set, swap an exercise, change your location, start the rest timer, edit your program (rename it, add, remove or change exercises), update your profile, equipment and units, list or delete past workouts, or open a screen. It can also fix a past workout: move it to another day or time, change how long it lasted, add a missed exercise or set, or remove one. Before it replaces your program, ends, abandons or deletes a workout, or removes an exercise from one, it asks you to confirm.

During a workout there are four one-tap prompts:

- "Something pinches. Give me a joint-friendly alternative."
- "This machine is taken. Swap using what's open."
- "I only have 20 minutes left." (Coach compresses the rest of the workout.)
- "Check my form cues for this lift."

Coach also answers general questions about training, recovery, and why your program looks the way it does.

### Progress

The Progress tab shows:

- a strength score from 0 to 100, overall and per muscle, charted week by week. Your best lifts from the last 90 days are compared with published standards for your sex and body weight (Beginner 20, Novice 40, Intermediate 60, Advanced 80, Elite 100). It needs your sex and weight, and isn't adjusted for age
- your recent workouts (tap one to see and fix its sets, or "Show all workouts"), each with a delete button that also removes it from your charts and Health Connect
- weekly sets per muscle group, colour-coded green when you're in the useful range of 6 to 20 sets, amber when under, red when over
- a strength chart for each lift by date, as your heaviest set or your estimated one-rep max
- workouts per week for the last 8 weeks, and your streak
- your body weight from Health Connect, charted by date with the change over time. If it's empty, the card says why (no permission, or no weigh-ins shared with Health Connect)

### Units

Units are lb by default, with a kg switch in Settings.

### Updates

Swoll checks GitHub for a new release each time it opens and offers to install it. You can also check from Settings > App updates. The first time, Android asks you to allow Swoll to install apps; after that an update is one tap on Android's confirm screen.

### Cloud sync (optional)

Sync backs your training data up to a Supabase project, so a reinstall or a new phone picks up where you left off.

## Setup

1. On your phone, open [Releases](https://github.com/buddharage/swoll/releases), download the latest APK and open it. Allow installs from your browser when asked. Every release is signed with the same key, so new versions install over old ones and keep your data. You only do this once: from 0.3.0 on, the app updates itself (see Updates above).
2. Settings > AI Coach > Add API key. Paste an Anthropic API key from the [Claude Console](https://console.anthropic.com/settings/keys) and tap "Save and test connection". The key is encrypted by the phone's secure hardware and never leaves the device except to call Anthropic. Coach messages are billed to that key.
3. Today > Start onboarding chat.
4. Today > Connect Health Connect, and allow the permissions you're comfortable with. Swoll reads every Health Connect type except menstrual, fertility and sexual activity data, and writes workouts and calories. Anything you don't allow is skipped.

### Cloud sync

1. In your Supabase project's SQL editor, run `supabase/schema/swoll_schema.sql`, then `supabase/schema/swoll_exercise_seed.sql`. Both only create or update tables prefixed `swoll_`, and row-level security keeps each user's rows private.
2. In the app, open Settings > Cloud sync. Enter the project URL and the publishable key and tap "Save and test", then create an account or sign in, and tap Sync now. After that it syncs when the app opens and after each workout. Your API key and Coach chat history are never synced.

### MCP server

`supabase/functions/mcp` is an MCP server that lets Claude or Gemini read and edit your synced training data from their own apps: your profile and equipment, the program, past workouts and classes, and the workout you're doing right now. While the app is open it syncs every 15 seconds during a workout and every minute otherwise, so a change made from Claude shows up on the phone without a refresh. A workout moved or deleted this way keeps its old Health Connect entry, so make those changes through Coach when you can. Sign-in uses the Supabase OAuth server (with dynamic client registration) on the `thai-db` project. Its consent screen is `docs/oauth/consent.html`, which GitHub Pages serves at `https://buddharage.github.io/swoll/oauth/consent`, the project's Site URL plus `/oauth/consent`.

Deploy with `supabase functions deploy mcp --project-ref <ref> --no-verify-jwt --use-api`. Don't run `supabase config push`, which would overwrite the shared project's settings. Once it's live, add `https://<ref>.supabase.co/functions/v1/mcp` in Claude under Settings > Connectors > Add custom connector. For Gemini CLI, add `{"mcpServers": {"swoll": {"httpUrl": "<same URL>"}}}` to `settings.json` and run `/mcp auth swoll`.

## Build

You need JDK 17+ and the Android SDK (platform 37.2, build-tools 36). Run `./gradlew testDebugUnitTest assembleDebug`. Release signing reads `SWOLL_KEYSTORE*` properties from `~/.gradle/gradle.properties`.

The app is Kotlin with Jetpack Compose, Room for storage, Health Connect, the official Anthropic Java SDK (model `claude-sonnet-5-5`) and supabase-kt.

The exercise library lives in `tools/exercise_curation.py`. `tools/build_seed.py` regenerates `app/src/main/assets/exercises.json` from free-exercise-db, and `tools/build_exercise_sql.py` regenerates the Supabase seed.

## Credits

Exercise instructions and photos come from [free-exercise-db](https://github.com/yuhonas/free-exercise-db) (Unlicense). Videos are from [wger](https://wger.de) (CC BY-SA 4.0), streamed with attribution. Charts use [Vico](https://github.com/patrykandpatrick/vico) (Apache 2.0). The app icon is the flexed biceps from [Noto Emoji](https://github.com/googlefonts/noto-emoji) (Apache 2.0). Strength standards are the bodyweight-ratio tables from [Strength Level](https://strengthlevel.com/strength-standards), one page per lift.

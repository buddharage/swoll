# Swoll

Native Android workout app. See README.md for features and setup.

## Every commit to main ships a release

Each commit pushed to `main` gets its own GitHub release with a signed APK. The app's in-app updater only offers a release whose version is higher than the installed one, so a commit without a version bump and release never reaches the phone.

Include the release in the same dry run as the commit, so one confirmation covers both. For each commit to `main`:

1. Bump `versionCode` by 1 and `versionName` in `app/build.gradle.kts`. Bug fixes bump the patch (0.3.0 to 0.3.1); new features bump the minor (0.3.1 to 0.4.0).
2. Run `./gradlew testDebugUnitTest assembleRelease`. Don't release if a test fails.
3. Check the APK: `~/Android/Sdk/build-tools/36.0.0/apksigner verify app/build/outputs/apk/release/app-release.apk`, and confirm `aapt2 dump badging` reports the new `versionName`.
4. Commit and push `main` (the main-commit guard hook needs `ALLOW_MAIN_COMMIT=1`).
5. Copy the APK to `swoll-v<version>.apk` in the scratchpad and run `gh release create v<version> <that file> --title v<version> --notes "<one line on what changed>"`.
6. Confirm the release with `gh release view v<version>`.

Release signing reads `SWOLL_KEYSTORE*` from `~/.gradle/gradle.properties`; the keystore is `~/.android/swoll-release.jks` and never goes in the repo or to GitHub. Every release must be signed with that key, or it won't install over the previous version.

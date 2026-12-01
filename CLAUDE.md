# DoorBoard — notes for contributors and Claude Code

Read `SPEC.md` first; it is the source of truth for behaviour and phases.

## Hard rules
- **No personal data in the repo.** No real home stops, coordinates, addresses, API keys or exported settings in code, tests, fixtures, docs, screenshots or commit messages. Fixtures use public downtown stops. `private/` is git-ignored for personal notes.
- **No secrets.** The 511 key is typed into the app on the phone. Live tests read `SF511_API_KEY` from the environment and skip when it is absent.
- **Nothing runs while the screen is off.** No services, WorkManager, alarms, wake locks or `FLAG_KEEP_SCREEN_ON`.
- Ask before adding a dependency not listed in `SPEC.md` → Tech stack.

## Workflow
- TDD for `:core`: failing test → implementation → refactor.
- Conventional Commits. Work on a feature branch; **don't merge to `main` or push until the maintainer has reviewed the change on a device and approved it.** CI (GitHub Actions) runs `./gradlew test` and a debug build on every push.
- Build / test: `./gradlew test` (all unit tests), `./gradlew :core:test`, `./gradlew :app:assembleDebug`, `./gradlew installDebug` with a phone attached.
- Debug builds install as a separate app ("DoorBoard dev", `.debug` id), so they never replace an installed release or its settings.
- UI changes: install on a device (or the emulator) and check a screenshot; the Galaxy A20e (360 × 780 dp, camera notch) is the 1× reference for `BoardScale`. When both a phone and an emulator are attached, set `ANDROID_SERIAL`.
- Never clear app data on a device to test something; settings are the user's.

## Releases
1. Bump `versionCode` / `versionName` in `app/build.gradle.kts`.
2. `./gradlew clean :app:assembleRelease` — signing comes from `private/keystore.properties` (git-ignored) or the `DOORBOARD_KEYSTORE*` environment variables. The same key must sign every release, or it won't install over the previous one.
3. Copy the APK to `DoorBoard-<version>.apk`, check it with `apksigner verify`, tag `v<version>`, and attach it with `gh release create`.

## Local toolchain (macOS, Homebrew)
```
export JAVA_HOME=/opt/homebrew/opt/openjdk@17
export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools
```

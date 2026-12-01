# DoorBoard — notes for contributors and Claude Code

Read `SPEC.md` first; it is the source of truth for behaviour and phases.

## Hard rules
- **No personal data in the repo.** No real home stops, coordinates, addresses, API keys or exported settings in code, tests, fixtures, docs, screenshots or commit messages. Fixtures use public downtown stops. `private/` is git-ignored for personal notes.
- **No secrets.** The 511 key is typed into the app on the phone. Live tests read `SF511_API_KEY` from the environment and skip when it is absent.
- **Nothing runs while the screen is off.** No services, WorkManager, alarms, wake locks or `FLAG_KEEP_SCREEN_ON`.
- Ask before adding a dependency not listed in `SPEC.md` → Tech stack.

## Workflow
- TDD for `:core`: failing test → implementation → refactor.
- Conventional Commits; one branch per phase, merged to `main` when green.
- Build / test: `./gradlew test` (all unit tests), `./gradlew :core:test`, `./gradlew :app:assembleDebug`, `./gradlew installDebug` with a phone attached.

## Local toolchain (macOS, Homebrew)
```
export JAVA_HOME=/opt/homebrew/opt/openjdk@17
export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools
```

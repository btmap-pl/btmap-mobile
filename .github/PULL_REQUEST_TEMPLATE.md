## Description

What changes, and why? If it resolves an issue, write `Fixes #123`.

## How it was tested

Phone or emulator, Android version, chip, operator, and with or without root or Shizuku. Say what you
could not test.

## Checklist

- [ ] The pull request goes into `develop`.
- [ ] Unit tests pass: `./gradlew :core:testDebugUnitTest :modem:testDebugUnitTest`.
- [ ] `CHANGELOG.md` has a line under `[Unreleased]` if users will notice the change.
- [ ] Values the modem does not report are shown as missing, not guessed.

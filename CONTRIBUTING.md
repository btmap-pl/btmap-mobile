# Contributing to BTMap Mobile

Thank you for helping. You do not have to write code: a good bug report from a phone we do not have is
worth as much.

## Reporting a bug
Use the [bug report form](https://github.com/btmap-pl/btmap-mobile/issues/new/choose). The phone model,
its chip, the Android version, root or Shizuku, and the operator matter most, because modems differ a lot.

Issues are public. Do not post your phone number, IMEI or IMSI, or logs, routes and screenshots that show
where you live. Report security problems as described in the [security policy](.github/SECURITY.md).

## Station data
Stations, cells and photos are added in the app or on [btmap.pl](https://btmap.pl), not in this repository.

## Translations
Texts are written in the code as `tr("Polish", "English")`. Ukrainian is in
[`UkTexts.kt`](app/src/main/java/pl/btmap/mobile/i18n/UkTexts.kt), keyed by the English text. To add a
language, open an issue first so that we can prepare its file and the switch in Settings.

## Code
1. Fork the repository and branch from `develop`, for example `fix/samsung-nr-band`.
2. Build and test as described in [Building](README.md#building).
3. Write commits in English as [Conventional Commits](https://www.conventionalcommits.org/): `feat:`,
   `fix:`, `docs:`, `ci:`, `chore:`.
4. Add a line under `[Unreleased]` in [CHANGELOG.md](CHANGELOG.md) if users will notice the change.
5. Open a pull request into `develop`. `main` holds released versions.

### Rules the code follows
- **No guessing.** What the modem does not report is shown as missing. A band is never worked out from a
  PCI, and a cell whose station is uncertain stays on the list without a name.
- **No dangerous modem writes.** Nothing writes to the modem's EFS or NV storage. Anything that can take
  the phone off the network says so first and can be undone.
- **Privacy.** Coverage is shared only by choice, and no phone identifiers leave the phone.
- Code copied from other apps is not accepted. Facts about formats and protocols are, with their source.

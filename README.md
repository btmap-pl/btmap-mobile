# BTMap Mobile

[![CI](https://github.com/btmap-pl/btmap-mobile/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/btmap-pl/btmap-mobile/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/btmap-pl/btmap-mobile)](https://github.com/btmap-pl/btmap-mobile/releases/latest)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)

**See which mobile base station your phone is using, and what the modem really reports.**

BTMap Mobile is an open-source cell monitor for Android 9 and newer, in English, Polish and
Ukrainian. It shows serving and neighbour cells, carrier aggregation and signal quality, finds the
station on the map, and can share anonymous coverage measurements with [btmap.pl](https://btmap.pl),
whose [source](https://github.com/btmap-pl/btmapv2) is open as well. It reads the modem with its own
code, without third-party monitoring libraries.

| Live | Map | Log |
|---|---|---|
| ![Live screen with the signal, bands and station](docs/images/live.webp) | ![Map with the stations in use](docs/images/map.webp) | ![Log of cells](docs/images/log.webp) |

The pictures show made-up cells, stations and addresses.

**[Download the latest version](https://github.com/btmap-pl/btmap-mobile/releases/latest)** ·
[Changelog](CHANGELOG.md) · [Report a bug](https://github.com/btmap-pl/btmap-mobile/issues/new/choose) ·
[Contribute](CONTRIBUTING.md)

> **Status: beta.** Used daily on a POCO X6 Pro (MediaTek, HyperOS) and a Samsung Galaxy A22 5G
> (Android 13), and tried by testers in Poland, Romania and Ukraine. Some modem tools work only on
> certain chips, see [Known limitations](#known-limitations).

## Features

### Live
- Every SIM at once: LTE, 5G NR (NSA and SA), UMTS and GSM.
- Serving cell with eNB/gNB, CID, PCI, TAC/LAC, channel, band, frequency and bandwidth.
- **Carrier aggregation** read from the modem, not guessed from a database: each carrier with its
  own band, bandwidth and signal.
- **MIMO and modulation** of the bands in use, on MediaTek phones without root and on rooted
  Qualcomm phones.
- Placeholder values of phone makers (for example MIUI's TA 1282 or −44 dBm) are left out instead of
  being shown as measurements.
- Station name and address for the serving cell and its neighbours. When a match is uncertain, the
  cell stays on the list without a name.

### Map
- **Stations** around you, with the ones you are connected to highlighted. Stations, photos and
  comments can be added from the phone with a BTMap account.
- **Coverage** from users' measurements, by network, signal or technology. The same layer is on the
  website.
- **Routes:** record a trip and see the signal, cell and station at every point, for both SIMs.
  Routes can be sent to your own account and opened in the log analyser of btmap.pl.

### Log
- **Cells:** every cell the phone was connected to, with its identifiers, bands, signal, station and
  time.
- **History:** a new cell, a PCI or band change, aggregation starting or stopping, losing service.

### In the background
- A notification with the current bands and station, and an optional **dynamic island** at the top of
  the screen.
- Battery-aware: live refresh while the app is open, lighter polling with the screen on, and an idle
  mode with the screen off.

### Station database
- Station data of **BTSearch** can be downloaded per operator for use without a connection, and
  refreshed every day, week or month. Stations of **BTMap** appear on the map by themselves.

### Tools
With [Shizuku](https://shizuku.rikka.app/) running and BTMap allowed in it:
- **Band locking** for LTE and 5G NR, with named sets of bands and one tap to go back. The app checks
  that the modem applied the lock and says so if it did not.
- **Network mode:** combinations of 5G, 4G, 3G and 2G, including real 5G SA on MediaTek, with a
  return to automatic if the phone loses service.

With root and a Snapdragon phone, both experimental:
- **Cell lock** for 4G and 5G, several cells at once. Read the
  [limitations](#known-limitations) first: the phone can lose service, also for emergency calls.
- **Signal to a tenth of a decibel**, up to four times a second.

## Requirements

- Android 12 or newer for the **modern** APK, Android 9 to 11 for the **legacy** one.
- Location permission (Android requires it to read cell information).
- Optional: [Shizuku](https://shizuku.rikka.app/) or root for the tools above.

## Installing the beta

1. Download the APK from the [latest release](https://github.com/btmap-pl/btmap-mobile/releases/latest):
   `BTMap-<version>-modern.apk` for Android 12 and newer, `BTMap-<version>-legacy.apk` for Android 9
   to 11.
2. Open it on the phone and allow installing from that source.
3. Grant location and notification permissions when asked.

### Optional: carrier aggregation details without Shizuku

Per-carrier aggregation data comes from the telephony registry, which needs the `DUMP`
permission. With Shizuku the app grants it automatically. Without Shizuku, grant it once
over adb:

```bash
adb shell pm grant pl.btmap.mobile android.permission.DUMP
```

## Privacy

- Coverage sharing is **opt-in**. The app asks on first start and the choice can be changed
  in Settings at any time.
- A shared measurement contains only the operator (MCC/MNC), technology, band, RSRP and the
  position. The server keeps it aggregated into grid squares of about 110 × 110 m, and the
  map shows only those squares. No phone identifiers (IMEI, IMSI or phone number) are sent.
- The cell log stays on the device.

## Building

Requires JDK 17, the Android SDK (compile SDK 35) and the NDK named in `modem/build.gradle.kts`,
which compiles the small program for locking cells:

```bash
sdkmanager "ndk;30.0.16248370"
```

```bash
./gradlew :core:testDebugUnitTest :modem:testDebugUnitTest :app:assembleModernDebug
```

```bash
adb install -r -g app/build/outputs/apk/modern/debug/app-modern-debug.apk
```

### BTMap server address

The address is set with `btmap.apiBaseUrl` in `gradle.properties` and points at
[btmap.pl](https://btmap.pl). To use a local [btmapv2](https://github.com/btmap-pl/btmapv2) server
instead, set it to `http://127.0.0.1:3001` and connect the phone over USB:

```bash
adb reverse tcp:3001 tcp:3001
```

### Release builds

Release signing reads these properties from `~/.gradle/gradle.properties`, so no keys are
ever stored in the repository:

```properties
BTMAP_STORE_FILE=/path/to/btmap-release.jks
BTMAP_STORE_PASSWORD=...
BTMAP_KEY_ALIAS=btmap
BTMAP_KEY_PASSWORD=...
```

```bash
./gradlew :app:assembleModernRelease :app:assembleLegacyRelease
```

Without these properties the release build is left unsigned.

## Project structure

- `core/`: Android library with no UI.
  - `telephony/`: reading cells from every SIM, parsing CellInfo, SignalStrength and
    PhysicalChannelConfig, resolving the carrier, and filtering vendor placeholder values.
  - `radio/`: band and frequency math for EARFCN, NR-ARFCN, UARFCN and ARFCN; operators.
  - `stations/`: the local station database (SQLite), BTSearch and BTMap importers, and
    lookup by eNB/gNB, cell or physical cell.
  - `coverage/`: recording coverage measurements on the grid.
  - `api/`: BTMap web API client.
  - `BtmapCore`: the live state, power modes, cell log and change history.
- `modem/`: Android library that reads the modem's own log, with no UI and no access to the phone.
  - `mediatek/`: recordings of MediaTek's modem logger: unpacking, records, the radio link and cells.
  - `qualcomm/`: the Qualcomm DIAG protocol and its LTE and 5G downlink records.
  - `LinkReading`, `ModemCell`: what the app gets, the same for both makers.
  - `src/main/native/celllock.c`, `assets/celllock.sh`: locking a rooted Qualcomm phone to chosen cells.
  - `src/main/native/cellmeter.c`: reading a rooted Qualcomm phone's signal to a tenth of a decibel; it
    only asks. Both programs share `qmi.h`, and their tests run on Linux against a made-up modem, one
    after the other: `python3 modem/src/test/native/celllock_test.py` and `cellmeter_test.py`.
- `app/`: the application (Jetpack Compose).
  - `ui/`: Live, Map, Log and Settings screens.
  - `service/`: foreground monitoring service and notification.
  - `tools/`: Shizuku bridge, band locking and network mode.
  - `work/`: database downloads and coverage uploads (WorkManager).

## Known limitations

- **Band locking** uses MediaTek modem commands. On Qualcomm, Exynos and other chips it may
  only limit network scans, or have no effect.
- **Cell lock** needs root and a Qualcomm modem, and takes 4G and 5G cells only. It is experimental:
  the phone can lose service with it, also for emergency calls, and the lock may outlast a restart
  and the app, so unlock before uninstalling. It sends the modem's own QMI commands and writes no
  EFS or NV items. Which commands these are was learned from the documentation of
  [BunnyLock](https://github.com/btsearch/bunnylock); none of its code is used.
- **Signal to a tenth of a decibel** needs root and a Qualcomm modem that takes QMI over QRTR. The modem
  may measure less often than the app asks, above all while the phone is idle.
- Vendor ROMs (MIUI, HyperOS, One UI) may stop background work. If monitoring stops, allow
  BTMap to run without battery restrictions.
- Secondary carrier signal depends on what the vendor exposes; some phones report only the
  primary carrier.

## Contributing

Bug reports, translations, station data and code are welcome, see [CONTRIBUTING.md](CONTRIBUTING.md).
For a bug, open an [issue](https://github.com/btmap-pl/btmap-mobile/issues/new/choose) with your phone
model, Android version and operator. Settings → About → **Save diagnostics** makes a file that helps,
but issues are public: look through it first and do not post anything that shows where you live.
Security problems go through the [security policy](.github/SECURITY.md).

## License

[MIT](LICENSE).

### Third-party assets

- The Shizuku logo (`app/src/main/res/drawable-nodpi/shizuku_logo.png`) comes from
  [RikkaApps/Shizuku](https://github.com/RikkaApps/Shizuku) (Apache-2.0) and is used only to
  identify the Shizuku integration.
- Station data: [BTSearch](https://btsearch.pl) and [BTMap](https://github.com/btmap-pl/btmapv2).
- Maps: © [OpenStreetMap](https://www.openstreetmap.org/copyright) contributors.

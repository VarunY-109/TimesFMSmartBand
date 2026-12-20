# TimesFMSmartBand

A custom Android companion app for the **Xiaomi Mi Smart Band 4** that talks to the band
directly over BLE (no Zepp Life / Mi Fit needed after initial pairing) and runs
**TimesFM 2.5 on-device** for step, heart-rate and hybrid sleep forecasting.

> Personal / research project. Not affiliated with Xiaomi/Huami/Google. Wellness estimates
> only — not medical advice.

## Features

- **Direct Mi Band 4 BLE client** — scan, connect, Mi Band 4 AES auth handshake, per-minute
  activity sync (steps, intensity, activity kind, heart rate) into local SQLite, CSV export.
- **Modern Material 3 UI** — 6 tabs (Home · Activity · Sleep · Forecast · Connect · Settings),
  light/dark/system themes, animated charts, goal ring, insights, snackbars, goal dialog.
- **On-device TimesFM 2.5** (bundled LiteRT int8, 197 MB; ctx 512 × 15-min → horizon 128):
  - steps per 15-min bucket for the next **32 h** → EOD steps by 22:00, next-24h total
  - heart rate per 15-min bucket for the next **32 h** → evening HR, night-low HR
- **Hybrid sleep forecast** — TimesFM evening HR feeds a transparent formula layer
  (evening/resting HR + activity deviations from *your* recency-weighted baselines) →
  bedtime, wake time, total / deep / light sleep minutes. Personal ridge regression blends in
  after ~10 nights (full takeover ~21); Pearson correlations shown after 5 nights.
- **Forecast gating** — 2-day warm-up before any forecast unlocks; TimesFM requires the full
  512-bucket context (~5.3 days) and never runs on partial context.
- **Background service** — connectedDevice foreground service: periodic sync
  (15m/30m/1h/3h), auto TimesFM runs, notifications (sync, forecast, sedentary, low battery),
  boot restart, battery-optimisation shortcut.
- **Band settings over BLE** — HR interval (1/5/10/30 min), assisted sleep monitoring,
  activity detection, high-HR alert, inactivity reminder, wrist-raise (+ sensitivity),
  night mode, find band, step-goal sync.
- **Band screen messages** — push the sleep forecast text to the band (chunked New Alert) and
  send it automatically after background syncs.

## Screenshots

| | |
|---|---|
| ![Home dark](screenshots_v6/01_home_dark.png) | ![Home light](screenshots_v6/03_home_light.png) |
| ![Activity](screenshots_v6/05_activity_hourly_segmented.png) | ![TimesFM result](screenshots_v3/01_timesfm_result.png) |
| ![Sleep prediction](screenshots_v4/03_sleep_tab_prediction.png) | ![Settings](screenshots_v6/02_settings_light_theme.png) |

## Requirements

- Android phone, API 26+ (developed against a Motorola Edge 50 Neo, Android 14+)
- JDK 17, Android SDK (platform 35, build-tools 35.0.0)
- Mi Band 4 auth key (extract once from your Zepp account with
  [`huami-token`](https://codeberg.org/argrento/huami-token) `-m amazfit ... -b`)

## Build

```bash
# 1. Download the bundled TimesFM 2.5 LiteRT model (~197 MB, gitignored) and verify SHA-256
./scripts/fetch_model.sh

# 2. Build
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
export ANDROID_HOME=$HOME/Android/Sdk
./gradlew testDebugUnitTest assembleDebug --no-daemon
# APK: app/build/outputs/apk/debug/app-debug.apk (~220 MB)
```

## Install / first run

1. Close or uninstall **Zepp Life** (never tap "Unpair" there — it invalidates the auth key),
   forget "Mi Smart Band 4" in Android Bluetooth settings, enable Bluetooth + Location.
2. Install the APK, open the app → **Connect** tab → paste the 32-hex auth key → **Scan** →
   allow Nearby devices + Location → tap the band card → wait for *Authenticated ✓ / Ready*.
3. **Connect** tab → **1d / 7d / 30d** to sync activity data.
4. After 2 days of data: baseline + sleep forecast unlock; after ~5.3 days (512 buckets):
   TimesFM steps + HR unlock. (Connect → **Demo week** injects labelled synthetic data for UI preview.)
5. Settings → **Run in background** and exempt the app from battery optimisation for periodic syncs.

## Source map

| File | Role |
|---|---|
| `HuamiProtocol.kt` | Mi Band 4 UUIDs, auth + activity-fetch + settings commands, chunked band-message encoder |
| `MiBandManager.kt` | BLE scan/connect/auth/sync state machine, serialized GATT write queue, band settings |
| `SampleStore.kt` | SQLite sample storage, CSV export |
| `Analytics.kt` | kind normalization, daily/hourly summaries, sleep sessions, insights, pace projection, 15-min bucketing, warm-up gating |
| `SleepForecast.kt` | hybrid HR→sleep formulas, recency-weighted baselines, per-user ridge regression, Pearson correlations |
| `TimesFmRunner.kt` | bundled LiteRT/TFLite TimesFM 2.5 inference (ctx 512 → horizon 128) |
| `BandSyncService.kt` | foreground background service, periodic sync, auto forecasts, notifications, boot receiver |
| `Charts.kt` | animated Canvas bar/line/ring/timeline charts (theme-aware) |
| `MainActivity.kt` | Material 3 Compose UI (6 tabs), themes, dialogs, snackbars |
| `DemoData.kt` | synthetic week for UI preview (labelled demo) |
| `app/src/test/...` | JVM unit tests (analytics, sleep model, protocol bytes) |

## Protocol notes (Mi Band 4, from Gadgetbridge's tested implementation)

- Auth: enable CCCD on `00000009-…`, write `01 00 + key[16]` → `10 01 01`; write
  `82 00 02 01 00` → `10 02 01 + challenge[16]`; send `83 00 + AES-128-ECB(key, challenge)`
  → `10 03 01`.
- Activity: notify `00000004` (control) + `00000005` (data); write
  `01 01 + ylo yhi month day hour minute 00 tz` → metadata `10 01 01 + len(LE32) + start`;
  send `02`; data packets carry a sequence counter + 4-byte samples/minute
  (kind, intensity, steps, HR); after `10 02 01`, send `03` ack.
- Settings: HR Control Point `2a39` (`14 <min>`, `15 00 01/00`), Config `00000003`
  (activity detection `06 22`, HR alert `06 1a`, wrist raise `06 05`/`06 23`,
  inactivity `08 …`, night mode `1a …`), User Settings `00000008` (step goal `10 00 00`),
  Alert Level `2a06` (`03` find band), chunked New Alert `00000020` (`FA` CustomHuami +
  4-byte MB4 header + icon + text + app suffix, 17-byte chunks).

## Credits & licenses

- App code: this repository.
- TimesFM: © Google Research, model `google/timesfm-2.5-200m-pytorch` (Apache-2.0);
  LiteRT export `jaichang/timesfm-2p5-200m-litert` (Apache-2.0), int8 `drq_w8a32`.
- Protocol reverse-engineering: Gadgetbridge contributors (AGPL-3.0) and community projects.
- TimesFM 3.0 is intentionally not used (self-hosted weights are non-commercial; 330M params).

# TimesFMSmartBand

[![Platform](https://img.shields.io/badge/Platform-Android%2026%2B-3DDC84?logo=android&logoColor=white)](#requirements)
[![Language](https://img.shields.io/badge/Language-Kotlin%202.0-7F52FF?logo=kotlin&logoColor=white)](#source-map)
[![UI](https://img.shields.io/badge/UI-Jetpack%20Compose%20%2F%20Material%203-4285F4?logo=jetpackcompose&logoColor=white)](#user-interface)
[![Model](https://img.shields.io/badge/Model-TimesFM%202.5%20(LiteRT%20int8)-FF6F00)](https://huggingface.co/jaichang/timesfm-2p5-200m-litert)
[![Device](https://img.shields.io/badge/Device-Mi%20Smart%20Band%204-FF6900)](#mi-band-4-protocol)

A custom Android companion app for the **Xiaomi Mi Smart Band 4** that talks to the band
**directly over Bluetooth LE** — no Zepp Life / Mi Fit needed after initial pairing — and
runs **Google's TimesFM 2.5 foundation model on-device** to forecast steps, heart rate and
tonight's sleep.

> Personal / research project · not affiliated with Xiaomi/Huami/Google · wellness estimates
> only, **not medical advice**.

---

## Table of contents

- [Why this exists](#why-this-exists)
- [Features](#features)
- [Forecasts — what, how far, how](#forecasts)
- [Screenshots](#screenshots)
- [Architecture](#architecture)
- [User interface](#user-interface)
- [Data & privacy](#data--privacy)
- [Getting started](#getting-started)
  - [Requirements](#requirements)
  - [Build](#build)
  - [First run on the phone](#first-run-on-the-phone)
  - [Getting your band's auth key](#getting-your-bands-auth-key)
- [Background running](#background-running)
- [Band settings over BLE](#band-settings-over-ble)
- [Source map](#source-map)
- [Tests](#tests)
- [Mi Band 4 protocol](#mi-band-4-protocol)
- [Troubleshooting](#troubleshooting)
- [Credits & licenses](#credits--licenses)

---

## Why this exists

The official apps (Zepp Life / Mi Fitness) show you data and their own black-box sleep
stages. This project takes a different route:

1. **Own the pipeline** — a from-scratch Kotlin BLE client authenticates with the band's
   auth key, pulls raw per-minute samples and stores them locally in SQLite.
2. **Forecast locally with a foundation model** — TimesFM 2.5 is bundled as a ~197 MB
   LiteRT (TFLite) int8 model and runs on the phone with no network access.
3. **Blend ML with transparent formulas** — a documented, testable formula layer turns
   predicted heart rate and activity deviations into tonight's sleep forecast, then learns
   per-user coefficients as nights accumulate.

## Features

| Area | What it does |
|---|---|
| **Direct BLE client** | Scan → connect → Mi Band 4 AES auth handshake → per-minute activity sync (steps, intensity, activity kind, HR) → SQLite |
| **Home dashboard** | Goal ring (animated, editable goal), latest/avg HR, active time, sedentary streak, wear time, insights & nudges, hourly steps |
| **Activity** | Daily steps bar chart (last 14 days), Daily ⇄ Hourly segmented view, HR line chart (today), activity breakdown, recent minutes |
| **Sleep** | Hybrid forecast card (bedtime, wake, total/deep/light sleep), deep/light timeline, session history |
| **Forecast** | TimesFM steps, baseline pace projection, TimesFM HR curve, hybrid sleep forecast, resting-HR trend, readiness checklist |
| **Connect** | Auth-key input, device scanner, 1d/7d/30d sync, CSV export, labelled demo week for UI preview, live protocol log |
| **Band settings** | HR interval (1/5/10/30 min), assisted sleep monitoring, activity detection, high-HR alert, inactivity reminder, wrist raise + sensitivity, night mode, find band, step-goal sync |
| **Band messages** | Push the sleep forecast text to the band screen (chunked New Alert), manually or automatically after background sync |
| **Background service** | Foreground `connectedDevice` service: periodic sync (15m/30m/1h/3h), auto forecasts, notifications (sync, forecast, sedentary, low band battery), boot restart, battery-optimisation shortcut |
| **UI / UX** | Jetpack Compose + Material 3, light/dark/system themes (teal primary · sky secondary · violet deep-sleep · rose HR), animated tab transitions, animated charts, snackbars, goal dialog |
| **Forecast gating** | 2-day warm-up before any forecast unlocks; TimesFM needs the full 512-bucket context (~5.3 days) and never runs on partial context |

## Forecasts

Everything the app predicts, clearly separated by method:

| # | Forecast | Method | Horizon |
|---|---|---|---|
| 1 | Steps per 15-min bucket | **TimesFM 2.5** (bundled LiteRT, on-device) | Next 32 h |
| 2 | Projected steps by 22:00 today · next-24h total · next-12h chart | Derived from #1 | Rest of today / 12–24 h |
| 3 | Heart rate per 15-min bucket | **TimesFM 2.5** (on-device) | Next 32 h |
| 4 | Evening HR (18:00–22:00 avg) · night-low (23:00–05:00) · peak | Derived from #3 | Tonight |
| 5 | Bedtime, wake time, **total / deep / light sleep minutes** | **Hybrid**: TimesFM evening HR + formula layer → per-user ridge regression (blends in after ~10 nights, takes over ~21) | Tonight |
| 6 | Projected end-of-day steps + likely range | Baseline pace model (06:00–22:00 window) — for comparison | Rest of today |
| 7 | Minutes of brisk walking needed to hit your step goal | Rule-based | Today |

Also shown (descriptive, not forecasts): sedentary streak, peak effort, stale-data warnings,
resting-HR trend, and your own Pearson correlations (evening/afternoon/resting HR and active
minutes ↔ sleep duration / deep sleep) once ≥ 5 nights exist.

### The hybrid sleep formula (research-grounded priors)

Baselines are **recency-weighted medians** (7-day half-life) of the user's own nights —
suited to variable/student schedules. Adjustments on deviations from those baselines:

| Signal | Effect |
|---|---|
| Evening HR (TimesFM-predicted, 18:00–22:00) | **−2.0 min/bpm** on total sleep, −1.2 min/bpm on deep sleep, +1.5 min/bpm later bedtime |
| Today's lowest HR (resting proxy) | **−3.0 min/bpm** total, −1.5 min/bpm deep |
| Active minutes today | **+0.05 min/min** total, +0.03 min/min deep (clamped) |
| Vigorous effort after 19:00 (HR ≥ 120 for ≥ 10 min) | **−15 min** total, +15 min later bedtime |
| High evening steps (> 600 after 19:00) | −10 min total |
| Late bedtime deviation | +1.5 min per bpm of evening-HR deviation (clamped ±45 min) |

Bounds: total 4–10 h, deep 5–45% of total, light = total − deep. The pool of evidence for
the signs/magnitudes: pre-bed HR ↔ sleep onset (Meredith-Jones et al., *J Sleep Res* 2026),
late-evening exercise window (Monash 2025), bedtime shifts → higher resting HR (Faust et al.,
*npj Digit Med* 2020), daytime activity → total & slow-wave sleep (Kredlow et al. 2015
meta-analysis). With ≥ 10 nights, a **standardized ridge regression** on six features
(evening HR, afternoon HR, resting HR, active minutes, late steps, late vigorous minutes) is
fitted per user and blended 50/50 (full takeover at ≥ 21 nights).

### Why TimesFM 2.5 and not 3.0?

- **License:** TimesFM 3.0 self-hosted weights are **non-commercial / non-production**; 2.5
  weights are Apache-2.0, so the model can be redistributed inside the APK.
- **Mobile size:** 3.0 is 330M params and natively multivariate with covariates; no ready
  mobile export. 2.5 has a verified **LiteRT int8** export (197 MB), context 512 → horizon
  128 point forecast.
- **Scope:** our series are univariate (steps, HR) — exactly what 2.5 is built for.

## Screenshots

| Home (dark) | Home (light) |
|---|---|
| ![Home dark](screenshots_v6/01_home_dark.png) | ![Home light](screenshots_v6/03_home_light.png) |

| Activity — segmented | TimesFM steps result |
|---|---|
| ![Activity](screenshots_v6/05_activity_hourly_segmented.png) | ![TimesFM](screenshots_v3/01_timesfm_result.png) |

| HR forecast + hybrid sleep | Sleep tab prediction |
|---|---|
| ![HR forecast](screenshots_v4/01_hr_forecast.png) | ![Sleep](screenshots_v4/03_sleep_tab_prediction.png) |

| Settings (band settings) | Forecast warm-up gate |
|---|---|
| ![Band settings](screenshots_v7/01_band_settings_part1.png) | ![Warm-up](screenshots_v8/01_forecast_warmup_locked.png) |

More in [`screenshots/`](screenshots), [`screenshots_v2/`](screenshots_v2), … `screenshots_v8/`.
*(Values in charts/forecasts above come from the labelled "Demo week" used for UI preview.)*

## Architecture

```
 ┌────────────────────────────┐          BLE (GATT)            ┌───────────────────────────────────────────┐
 │  Mi Smart Band 4           │ ◀──────────────────────────▶ │  Band Forecast (Android, Kotlin)          │
 │  accel · gyro · PPG HR     │   auth · activity · settings  │                                           │
 └────────────────────────────┘                               │  MiBandManager   (scan/auth/sync/queue)   │
                                                               │      │                                    │
                                                               │      ▼                                    │
                                                               │  SampleStore  (SQLite "band.db")          │
                                                               │      │                                    │
                                                               │      ▼                                    │
                                                               │  Analytics    (buckets, sessions, gates)  │
                                                               │      │                                    │
                                                               │      ├──▶ TimesFmRunner (LiteRT int8)     │
                                                               │      │      steps 15-min · HR 15-min     │
                                                               │      │                                    │
                                                               │      └──▶ SleepForecaster (TimesFM HR     │
                                                               │             + formula + ridge regression) │
                                                               │                    │                      │
                                                               │                    ▼                      │
                                                               │  Compose UI (6 tabs)  +  BandSyncService  │
                                                               │  notifications · band screen messages     │
                                                               └───────────────────────────────────────────┘
```

- **Model input:** 512 × 15-min buckets → **output:** 128 × 15-min point forecast (next 32 h).
- **Inference:** TFLite 2.17, up to 4 CPU threads, ~1.5–2 s per forecast on the test device.
- **No cloud calls anywhere.**

## User interface

Six bottom-navigation tabs:

1. **Home** — device card (battery, live steps, last sample), goal ring with count-up %,
   stat cards (latest/avg HR, active today, sedentary streak, wear time, DB samples),
   insights & nudges, today's hourly steps chart.
2. **Activity** — Material segmented control **Daily ⇄ Hourly**; daily steps bar chart
   (14 days, best/average); heart-rate line chart with avg/low/peak chips; activity
   breakdown (walking, running, cycling, sleep, not worn, sedentary); recent minutes table.
3. **Sleep** — hybrid forecast card or warm-up card, latest session with deep/light timeline,
   all-sessions list.
4. **Forecast** — TimesFM steps card → baseline pace → TimesFM HR card → hybrid sleep
   forecast → resting-HR trend → TimesFM readiness checklist.
5. **Connect** — auth key, scan/connect, 1d/7d/30d sync, data tools (CSV export, demo week,
   clear data), protocol log.
6. **Settings** — appearance (System/Light/Dark), band settings, background service, sync
   schedule, automation toggles, notifications, battery optimisation shortcut.

Themes: full Material 3 `colorScheme`s for **dark** and **light** (`ThemeMode` persisted):
teal primary, sky secondary (light sleep), violet tertiary (deep sleep), rose error (HR).

## Data & privacy

- Everything is stored **on-device**:
  - samples → SQLite `band.db` in app-private storage
  - auth key, settings, goal, theme → SharedPreferences `band.xml`
  - model copy → `files/timesfm-model/timesfm_ctx512.tflite` (extracted from APK assets on first use)
  - CSV export → `/sdcard/Android/data/com.varun.bandforecast/files/band_samples.csv`
- `android:allowBackup="false"` — uninstalling deletes the database, settings and model copy.
- The auth key is never sent anywhere except to the band during the BLE handshake.
- No analytics, no telemetry, no network permission requested by the app (the model is bundled).

## Getting started

### Requirements

- Android phone, **API 26+** (developed/tested against a Motorola Edge 50 Neo, Android 14+)
- JDK **17**, Android SDK **platform 35**, build-tools 35.0.0
- Mi Smart Band 4 paired once in Zepp Life / Mi Fit (to obtain the auth key)

### Build

```bash
git clone https://github.com/VarunY-109/TimesFMSmartBand.git
cd TimesFMSmartBand

# 1. Download the bundled TimesFM 2.5 LiteRT model (~197 MB, gitignored) and verify SHA-256
./scripts/fetch_model.sh

# 2. Build (debug APK ≈ 220 MB because the model is bundled)
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
export ANDROID_HOME=$HOME/Android/Sdk
./gradlew testDebugUnitTest assembleDebug --no-daemon
# → app/build/outputs/apk/debug/app-debug.apk
```

Model SHA-256: `0a9120c22a731722b7cef4d209e2d80186120b529d295b856ebd16ce1ba9eeaa`.

### First run on the phone

1. In Zepp Life: keep the band bound (do **not** tap "Unpair" — it invalidates the auth key),
   then force-stop or uninstall Zepp Life.
2. Android settings → Bluetooth → forget "Mi Smart Band 4" if listed. Turn **Bluetooth +
   Location ON**.
3. Install the APK (`adb install app-debug.apk` or copy it to the phone), open **Band Forecast**.
4. Go to **Connect** tab → paste the 32-hex **auth key** (with or without `0x`).
5. Tap **Scan** → allow **Nearby devices** and **Location** → tap the band card
   (`Mi Smart Band 4 · MAC · RSSI`). The log shows:
   `Sending auth key… → Key accepted → Sending encrypted challenge → Authenticated ✓ → ready`.
   The MAC address is captured from the scan and saved automatically — never typed manually.
6. Tap **1d / 7d / 30d** under *Sync activity data*.
7. Wait for the gating: after **2 calendar days** baseline pace + sleep forecast appear;
   after **512 × 15-min buckets (~5.3 days)** TimesFM steps + HR unlock. (For an instant UI
   preview, *Demo week* inserts 7 days of clearly-labelled synthetic data.)

### Getting your band's auth key

The key is stored on Huami/Zepp servers for the account that paired the band (and in the
official app's private database on rooted phones). A simple non-rooted route:

```bash
git clone https://codeberg.org/argrento/huami-token.git
cd huami-token && uv venv .venv && uv pip install -e .
.venv/bin/huami-token -m amazfit -e your-zepp-email -b   # password prompt is hidden
# → prints MAC and "Key: 0x…" for each linked device
```

Treat the key like a password. If the band is unpaired or factory-reset, the key changes.

## Background running

Settings → **Run in background** starts `BandSyncService`, a foreground `connectedDevice`
service with a persistent notification. It reuses the saved band address + auth key,
auto-connects, syncs on the chosen interval (15m/30m/1h/3h; 1d/7d/30d history; optional
charging-only), then optionally runs TimesFM steps/HR forecasts and posts notifications:

- sync complete · forecast ready · sedentary streak (threshold 30m/45m/1h/90m) · low band
  battery (≤ 20%)
- optional auto push of the sleep forecast to the **band screen** (chunked New Alert)

A boot receiver restarts the service after reboot when enabled. On Motorola/Android, exempt
the app from battery optimisation from Settings → *Open battery optimisation settings*
otherwise background syncs may be deferred.

> While the background service owns the BLE link, manual Scan/Connect in the Connect tab can
> conflict — connect once in the app first, then enable background mode.

## Band settings over BLE

All in **Settings → Band settings — Mi Band 4** (applied immediately while connected):

| Setting | UI | Command |
|---|---|---|
| Heart-rate interval | 1m / 5m / 10m / 30m | HR Control Point `2a39`: `[0x14, min]` |
| Assisted sleep monitoring | switch | HR Control Point: `[0x15, 0x00, 1/0]` |
| Activity detection (HR in workouts) | switch | config `00000003`: `[06 22 00 1/0]` |
| High heart-rate alert | switch + 120/140/160 bpm | config: `[06 1a 00 1 bpm]` |
| Inactivity reminder | switch + 45m/1h/90m/2h (09:00–21:00) | config: `[08 en thr 00 09 00 15 00 …]` |
| Find band | button | Alert Level `2a06` ← `0x03` |
| Sync step goal | button | User Settings `00000008`: `[10 00 00 lo hi 00 00]` |
| Wrist raise | Off / On / 8–22h + Sensitive switch | config: `[06 05 …]`, `[06 23 00 0/1]` |
| Night mode | Off / Sunset / 22–7h | config: `[1a 00 | 02 | 01 16 00 07 00]` |
| Forecast to band screen | button + auto toggle | chunked New Alert on `00000020` |

Not available on Mi Band 4 hardware: SpO₂ / sleep breathing quality, stress, skin temperature,
GPS, DND. Schedule times are fixed defaults in the current UI.

## Source map

```
app/src/main/java/com/varun/bandforecast/
├── HuamiProtocol.kt     UUIDs, auth + activity-fetch + settings commands, chunked band-message encoder
├── MiBandManager.kt     BLE scan/connect/auth/sync state machine, serialized GATT write queue, band settings
├── SampleStore.kt       SQLite sample storage + CSV export
├── Analytics.kt         kind normalization, daily/hourly summaries, sleep sessions, insights,
│                         pace projection, 15-min bucketing, warm-up + TimesFM gating
├── SleepForecast.kt     hybrid HR→sleep formula, recency-weighted baselines, ridge regression, correlations
├── TimesFmRunner.kt     bundled LiteRT TimesFM 2.5 inference (ctx 512 → horizon 128)
├── BandSyncService.kt   foreground background service, periodic sync, auto forecasts, notifications
├── Charts.kt            animated Canvas bar/line/ring/timeline charts (theme-aware)
├── MainActivity.kt      Material 3 Compose UI (6 tabs), themes, dialogs, snackbars
└── DemoData.kt          synthetic week generator for UI preview (labelled demo)

app/src/test/java/com/varun/bandforecast/
├── AnalyticsTest.kt     normalization, summaries, sleep sessions, pace, bucketing, warm-up days, model bounds
└── ProtocolTest.kt      byte-exact band-setting commands + chunked New Alert encoding
```

## Tests

```bash
./gradlew testDebugUnitTest --no-daemon
```

14 JVM unit tests cover:
- activity-kind normalization (0x0F mask + "no change" carry-forward)
- day summaries (steps, active/sedentary minutes, valid-HR filtering, sleep minutes)
- sleep-session detection (≥ 15 min runs, deep/light split)
- 15-min bucketization + gap filling + rest-of-day forecast aggregation
- TimesFM gating (2-day warm-up, 512-bucket context requirement)
- sleep model sanity (bounded totals, deep + light = total, wake > onset, Pearson, recency-weighted median)
- byte-exact Mi Band 4 setting commands and chunked band-message frames

## Mi Band 4 protocol

Reverse-engineered constants follow Gadgetbridge's tested implementation.

**Auth handshake** (characteristic `00000009-…-0009af100700`, authFlags `0x00`, cryptFlags `0x80`):

```
app → band: 01 00 + key[16]                       (send auth key)
band → app: 10 01 01
app → band: 82 00 02 01 00                        (request challenge)
band → app: 10 02 01 + challenge[16]
app → band: 83 00 + AES-128-ECB(key, challenge)   (encrypted challenge)
band → app: 10 03 01                              (authenticated)
```

**Activity sync:** enable notifications on `00000004` (control) + `00000005` (data); write
`01 01 + ylo yhi month day hour minute 00 tz` to control → band replies
`10 01 01 + <expectedLen LE32> + <start y,m,d,h,m,s,tz>`; send `02` to control to trigger;
data packets arrive on `00000005` starting with a sequence counter, payload = 4-byte samples
per minute `(kind, intensity, steps, heartRate)`; after `10 02 01` parse and reply `03` (ack).

**Kind codes** (mask `& 0x0F`, `0` = repeat previous): `1` activity/walking, `2` running,
`3` not worn, `4` cycling, `6` charging, `9` light sleep, `11` deep sleep, `12` wake up.

## Troubleshooting

| Symptom | Fix |
|---|---|
| `Authentication failed — wrong auth key?` | Key must be exactly 32 hex chars (`0x` optional). If the band was unpaired/factory-reset, the key changed — re-run huami-token. |
| Band not found in Scan | Bluetooth + Location ON; Nearby devices + Location permissions granted; Zepp Life force-stopped/uninstalled. |
| `No bound devices` from huami-token | Band still bound to another account (e.g. Mi account) — bind it to the Zepp email account in Zepp Life first. |
| Connect fails right after a previous app held the link | Toggle Bluetooth off/on or reboot the band (Settings → Reboot); make sure background service is off while doing a manual connect. |
| Background syncs delayed | Exempt the app from battery optimisation (Settings tab button) and keep "Run in background" ON. |
| Forecasts locked | 2-day warm-up for baseline/formula; TimesFM needs 512 × 15-min buckets (~5.3 days). Write more data or use *Demo week* to preview. |
| Build fails: missing model asset | Run `./scripts/fetch_model.sh` first. |

## Credits & licenses

- **App code:** this repository (no license file yet — all rights reserved by the author
  unless stated otherwise).
- **TimesFM:** © Google Research — base weights `google/timesfm-2.5-200m-pytorch`
  (**Apache-2.0**); LiteRT export `jaichang/timesfm-2p5-200m-litert` (Apache-2.0), int8
  dynamic-range `drq_w8a32`, ctx 512 → horizon 128.
- **Protocol reference:** [Gadgetbridge](https://gadgetbridge.org/) contributors (AGPL-3.0) —
  constants and command bytes were derived from their Mi Band 4 implementation; no
  Gadgetbridge source is included in this repo.
- **Tools:** `huami-token` (Codeberg) for auth-key extraction from a Zepp account.

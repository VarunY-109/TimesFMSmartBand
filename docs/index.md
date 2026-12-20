# TimesFMSmartBand (Band Forecast)

Band Forecast is a custom Android companion app for the **Xiaomi Mi Smart Band 4**. It talks to
the band directly over Bluetooth LE (no Zepp Life / Mi Fit required after initial pairing) and
runs **TimesFM 2.5 on-device** to forecast steps, heart rate, and tonight's sleep.

> Personal research project — not affiliated with Xiaomi/Huami/Google. Wellness estimates only,
> not medical advice.

## Features

- **Direct BLE client** — scan, connect, AES auth handshake, per-minute activity sync to SQLite.
- **Home dashboard** — goal ring, heart-rate stats, activity breakdown, insights and nudges.
- **Activity** — daily/hourly steps charts, heart-rate trends, activity kind breakdown.
- **Sleep** — hybrid forecast with bedtime, wake time, and deep/light stages.
- **Forecast** — TimesFM steps and HR forecasts, baseline pace, readiness checklist.
- **Band settings & messages** — HR interval, sleep monitoring, alerts, and forecast text pushed
  to the band screen.
- **Background service** — periodic sync, auto forecasts, notifications, boot restart.
- **Privacy** — all data stays on-device in SQLite (`band.db`); no cloud calls or telemetry.

## Forecasts

| Forecast | Method | Horizon |
|---|---|---|
| Steps per 15-min bucket | TimesFM 2.5 (LiteRT int8, on-device) | Next 32 h |
| Heart rate per 15-min bucket | TimesFM 2.5 (on-device) | Next 32 h |
| Sleep (bedtime, wake, deep/light) | TimesFM HR + formula + ridge regression | Tonight |
| Baseline pace projection | Derived from recent history | Rest of day |

Forecasts unlock after a 2-day warm-up; TimesFM requires 512 × 15-min buckets (~5.3 days) and
never runs on partial context.

## Service catalog metadata

- **Owner:** `user:default/varuny-109`
- **System:** `timesfm-smart-band`
- **Provided API:** `miband4-ble-protocol` (AsyncAPI)
- **Dependencies:** `timesfm-2-5-model`, `mi-smart-band-4`, `band-forecast-sqlite`

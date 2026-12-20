# Architecture

```text
Mi Smart Band 4
  accel · gyro · PPG HR
        │  BLE GATT (auth · activity · settings)
        ▼
MiBandManager        scan / connect / auth / sync / GATT write queue
        ▼
SampleStore          SQLite band.db + CSV export
        ▼
Analytics            normalization, daily/hourly summaries, sleep sessions, buckets, gating
        ├──► TimesFmRunner       LiteRT int8 TimesFM 2.5 (512 buckets → 128 buckets / 32 h)
        └──► SleepForecast       TimesFM HR + formula + recency-weighted ridge regression
        ▼
Compose UI (6 tabs) + BandSyncService (foreground sync, notifications, boot restart)
```

## Source map

| File | Responsibility |
|---|---|
| `HuamiProtocol.kt` | GATT UUIDs, auth/activity/settings commands, chunked alert encoder |
| `MiBandManager.kt` | BLE scan/connect/auth/sync state machine and serialized GATT write queue |
| `SampleStore.kt` | SQLite sample storage and CSV export |
| `Analytics.kt` | Activity normalization, summaries, sleep sessions, 15-min bucketing, gating |
| `SleepForecast.kt` | Hybrid sleep formula, baselines, ridge regression, correlations |
| `TimesFmRunner.kt` | Bundled LiteRT TimesFM 2.5 inference (context 512 → horizon 128) |
| `BandSyncService.kt` | Foreground service, periodic sync, auto forecasts, notifications |
| `Charts.kt` | Animated Canvas bar/line/ring/timeline charts |
| `MainActivity.kt` | Material 3 Compose UI (6 tabs), themes, dialogs |
| `DemoData.kt` | Synthetic labeled demo week for UI preview |

## Data & privacy

- Samples live in app-private SQLite `band.db`.
- Auth key, settings, goal, and theme live in SharedPreferences (`band.xml`).
- The model is extracted from APK assets to app storage on first use.
- `android:allowBackup="false"`; uninstalling removes all local data.
- No network permission is requested by the app.

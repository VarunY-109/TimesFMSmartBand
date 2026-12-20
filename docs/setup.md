# Setup & Build

## Requirements

- Android phone API 26+ (tested on Android 14+)
- JDK 17, Android SDK platform 35, build-tools 35.0.0
- Mi Smart Band 4 paired once in Zepp Life / Mi Fit to obtain the auth key

## Build

```bash
git clone https://github.com/VarunY-109/TimesFMSmartBand.git
cd TimesFMSmartBand

# Download the bundled TimesFM 2.5 LiteRT model (~197 MB, gitignored)
./scripts/fetch_model.sh

export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
export ANDROID_HOME=$HOME/Android/Sdk
./gradlew testDebugUnitTest assembleDebug --no-daemon
# → app/build/outputs/apk/debug/app-debug.apk
```

Model SHA-256: `0a9120c22a731722b7cef4d209e2d80186120b529d295b856ebd16ce1ba9eeaa`.

## First run

1. Keep the band bound in Zepp Life (do not tap "Unpair"), then force-stop/uninstall Zepp Life.
2. Forget the band in Android Bluetooth settings; enable Bluetooth and Location.
3. Install the APK and open **Band Forecast**.
4. In **Connect**, paste the 32-hex auth key, tap **Scan**, and select the band.
5. Sync 1d / 7d / 30d history. Use **Demo week** for an instant preview.

## Tests

```bash
./gradlew testDebugUnitTest --no-daemon
```

14 JVM unit tests cover activity normalization, summaries, sleep detection, 15-min bucketing,
TimesFM gating, sleep model sanity, and byte-exact Mi Band 4 commands.

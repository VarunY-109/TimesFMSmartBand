package com.varun.bandforecast

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** In-process status shared between the UI and [BandSyncService] (same process). */
object BandServiceState {
    @Volatile var running: Boolean = false
    @Volatile var statusText: String = "Stopped"
    @Volatile var lastSyncMs: Long = 0L
}

/**
 * Background companion service:
 *  - keeps/for re-establishes the Mi Band 4 BLE connection,
 *  - syncs activity data on the configured interval,
 *  - optionally runs TimesFM steps/HR forecasts + the hybrid sleep forecast after each sync,
 *  - posts notifications (sync result, sleep forecast, sedentary streak, low battery).
 *
 * Settings live in the "band" SharedPreferences (written by the Settings tab).
 */
class BandSyncService : Service() {

    companion object {
        private const val CHANNEL_ID = "band_sync"
        private const val NOTIF_ID = 1001

        fun start(context: Context) {
            val intent = Intent(context, BandSyncService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, BandSyncService::class.java))
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var store: SampleStore
    private var manager: MiBandManager? = null
    private var managerState = MiBandManager.State.IDLE
    private var autoSyncOnReadyArmed = true

    private fun prefs() = getSharedPreferences("band", Context.MODE_PRIVATE)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        store = SampleStore(applicationContext)
        BandServiceState.running = true
        BandServiceState.statusText = "Starting…"
        startForegroundCompat(buildNotification("Band Forecast is running in the background"))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val p = prefs()
        if (!p.getBoolean("bg_enabled", false)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (manager == null) {
            manager = MiBandManager(applicationContext, store, object : MiBandManager.Listener {
                override fun onLog(line: String) {
                    BandServiceState.statusText = line
                }

                override fun onDevices(devices: List<MiBandManager.ScannedBand>) = Unit

                override fun onState(state: MiBandManager.State, detail: String) {
                    managerState = state
                    BandServiceState.statusText = detail.ifBlank { state.name }
                    updateNotification("Band Forecast — $state: $detail")
                    if (state == MiBandManager.State.CONNECTING ||
                        state == MiBandManager.State.DISCOVERING ||
                        state == MiBandManager.State.AUTHENTICATING
                    ) {
                        autoSyncOnReadyArmed = true
                    }
                    // Sync once per fresh connection (not after every completed sync, which
                    // returns the manager to READY and would otherwise loop).
                    if (state == MiBandManager.State.READY && autoSyncOnReadyArmed) {
                        autoSyncOnReadyArmed = false
                        mainHandler.postDelayed({ maybeSync("ready") }, 800)
                    }
                }

                override fun onBattery(percent: Int, chargingNow: Boolean) {
                    if (prefs().getBoolean("notify_low_battery", true) && percent <= 20 && !chargingNow) {
                        notifyUser("Band battery low", "Mi Band 4 is at $percent%. Charge soon.")
                    }
                }

                override fun onRealtimeSteps(stepsNow: Int) = Unit

                override fun onSyncProgress(received: Int, total: Int) = Unit

                override fun onSyncFinished(parsedSamples: Int) {
                    BandServiceState.lastSyncMs = System.currentTimeMillis()
                    prefs().edit().putLong("last_bg_sync_ms", BandServiceState.lastSyncMs).apply()
                    if (prefs().getBoolean("notify_sync", true)) {
                        notifyUser("Sync complete", "$parsedSamples new samples stored.")
                    }
                    maybeRunForecasts()
                }
            })
            connectFromPrefs()
        } else {
            // Settings changed while running: reschedule with the new interval.
            schedulePeriodic()
        }
        schedulePeriodic()
        return START_STICKY
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        try {
            manager?.disconnect()
        } catch (_: Exception) {
        }
        manager = null
        scope.cancel()
        BandServiceState.running = false
        BandServiceState.statusText = "Stopped"
        super.onDestroy()
    }

    // -------------------------------------------------------------------------------------------------

    private fun connectFromPrefs() {
        val p = prefs()
        val address = p.getString("band_address", null)
        val key = p.getString("authkey", null)
        if (address.isNullOrBlank() || key.isNullOrBlank()) {
            BandServiceState.statusText = "Open the app once and connect to the band"
            updateNotification("Open Band Forecast once and connect to your band")
            return
        }
        manager?.connect(address, key)
    }

    private fun isCharging(): Boolean {
        val intent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return false
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        return status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
    }

    private fun maybeSync(reason: String) {
        val p = prefs()
        if (!p.getBoolean("bg_enabled", false)) return
        if (p.getBoolean("sync_charging_only", false) && !isCharging()) {
            BandServiceState.statusText = "Sync skipped (charging only)"
            return
        }
        if (managerState != MiBandManager.State.READY) {
            if (managerState == MiBandManager.State.IDLE || managerState == MiBandManager.State.ERROR) {
                connectFromPrefs()
            }
            return
        }
        val days = p.getInt("sync_days", 7)
        BandServiceState.statusText = "Syncing (${days}d) via $reason"
        manager?.syncActivity(days)
    }

    private val periodicRunnable = object : Runnable {
        override fun run() {
            maybeSync("interval")
            mainHandler.postDelayed(this, intervalMs())
        }
    }

    private fun intervalMs(): Long {
        val mins = prefs().getInt("sync_interval_min", 60)
        return mins.coerceAtLeast(15) * 60_000L
    }

    private fun schedulePeriodic() {
        mainHandler.removeCallbacks(periodicRunnable)
        mainHandler.postDelayed(periodicRunnable, intervalMs())
    }

    private fun maybeRunForecasts() {
        val p = prefs()
        val wantSteps = p.getBoolean("auto_run_steps", false)
        val wantHr = p.getBoolean("auto_run_hr", true)
        if (!wantSteps && !wantHr) {
            maybeSedentaryReminder()
            return
        }
        scope.launch {
            try {
                val now = System.currentTimeMillis()
                val samples = store.getSamplesSince(now - 31L * 24 * 3600_000)
                val analysis = Analytics.analyze(samples, nowMs = now, stepGoal = p.getInt("stepGoal", 10_000))
                val warmupDays = Analytics.daysWithData(analysis.normalized)
                if (warmupDays < Analytics.MIN_WARMUP_DAYS) {
                    // Warm-up gate: no TimesFM / formula forecast before 2 days of synced data.
                    withContext(Dispatchers.Main) {
                        BandServiceState.statusText =
                            "Collecting data (day $warmupDays of ${Analytics.MIN_WARMUP_DAYS}) — forecasts locked"
                    }
                    maybeSedentaryReminder()
                    return@launch
                }
                var hrForecast: FloatArray? = null
                var hrStart = 0L

                if (wantSteps) {
                    val buckets = Analytics.bucketize15(analysis.normalized)
                    val input = Analytics.lastNBucketsAsFloats(buckets, TimesFmRunner.CONTEXT)
                    if (input != null) {
                        val res = TimesFmRunner.runForecast(applicationContext, input)
                        val lastBucket = (now / 900_000L) * 900_000L
                        val eod = Analytics.eodFromForecast(
                            analysis.today?.steps ?: 0, res.values, lastBucket + 15L * 60_000
                        )
                        if (p.getBoolean("notify_forecast", true)) {
                            notifyUser(
                                "Steps forecast (TimesFM)",
                                "Projected ${eod} steps by 22:00 today (${res.elapsedMs} ms on-device)."
                            )
                        }
                    }
                }

                if (wantHr) {
                    val hrSeries = Analytics.bucketizeHr15(analysis.normalized)
                    val input = hrSeries?.let { Analytics.lastNDoublesAsFloats(it, TimesFmRunner.CONTEXT) }
                    if (input != null) {
                        val res = TimesFmRunner.runForecast(applicationContext, input)
                        hrForecast = res.values
                        hrStart = ((analysis.dataEndMs ?: now) / 900_000L) * 900_000L + 15L * 60_000
                    }
                }

                val prediction = SleepForecaster.predict(analysis, hrForecast, hrStart, nowMs = now)
                withContext(Dispatchers.Main) {
                    BandServiceState.statusText =
                        "Sleep forecast: bedtime ${fmtClock(prediction.onsetMs)}, " +
                            "${Analytics.fmtDuration(prediction.totalMinutes)} total"
                }
                if (p.getBoolean("notify_forecast", true)) {
                    notifyUser(
                        "Tonight's sleep forecast",
                        "Bedtime ${fmtTime(prediction.onsetMs)} · wake ${fmtClock(prediction.wakeMs)} · " +
                            "total ${Analytics.fmtDuration(prediction.totalMinutes)} · " +
                            "deep ${Analytics.fmtDuration(prediction.deepMinutes)} · " +
                            "light ${Analytics.fmtDuration(prediction.lightMinutes)}"
                    )
                }
                if (p.getBoolean("band_send_forecast", true) && managerState == MiBandManager.State.READY) {
                    manager?.sendBandMessage(
                        "Tonight: bed ${fmtClock(prediction.onsetMs)} wake ${fmtClock(prediction.wakeMs)} " +
                            "${Analytics.fmtDuration(prediction.totalMinutes)} deep ${Analytics.fmtDuration(prediction.deepMinutes)}"
                    )
                }
            } catch (e: Exception) {
                BandServiceState.statusText = "Forecast failed: ${e.message}"
            }
            maybeSedentaryReminder()
        }
    }

    private fun maybeSedentaryReminder() {
        val p = prefs()
        if (!p.getBoolean("notify_sedentary", true)) return
        scope.launch {
            try {
                val now = System.currentTimeMillis()
                val analysis = Analytics.analyze(
                    store.getSamplesSince(now - 24L * 3600_000), nowMs = now, stepGoal = p.getInt("stepGoal", 10_000)
                )
                val streak = analysis.currentSedentaryStreakMinutes
                if (streak >= p.getInt("sedentary_threshold_min", 45)) {
                    notifyUser("Time to move", "You've been sedentary for ${streak}m. A short walk helps.")
                }
            } catch (_: Exception) {
            }
        }
    }

    // -------------------------------------------------------------------------------------------------
    // Notifications
    // -------------------------------------------------------------------------------------------------

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Band background sync", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val b = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION") Notification.Builder(this)
        }
        return b
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("Band Forecast")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .build()
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIF_ID, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            )
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun updateNotification(text: String) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIF_ID, buildNotification(text))
    }

    private fun notifyUser(title: String, text: String) {
        val nm = getSystemService(NotificationManager::class.java)
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val b = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION") Notification.Builder(this)
        }
        val n = b
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()
        try {
            nm.notify((System.currentTimeMillis() % 100_000).toInt() + 2000, n)
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS not granted (Android 13+): foreground notification still shows status.
        }
    }

    private fun fmtClock(ms: Long): String =
        java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(java.util.Date(ms))

    private fun fmtTime(ms: Long): String =
        java.text.SimpleDateFormat("MMM d, HH:mm", java.util.Locale.US).format(java.util.Date(ms))
}

/** Restarts the background service after reboot when it was left enabled. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val enabled = context.getSharedPreferences("band", Context.MODE_PRIVATE)
            .getBoolean("bg_enabled", false)
        if (!enabled) return
        try {
            BandSyncService.start(context)
        } catch (_: Exception) {
            // Android may defer FGS starts from boot; user opening the app restarts it.
        }
    }
}

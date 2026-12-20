package com.varun.bandforecast

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Material 3 palettes (teal health accent; sky = light sleep/HR-adjacent, violet = deep sleep)
private val DarkScheme = darkColorScheme(
    primary = Color(0xFF2DD4BF),
    onPrimary = Color(0xFF04211D),
    primaryContainer = Color(0xFF134E4A),
    onPrimaryContainer = Color(0xFF99F6E4),
    secondary = Color(0xFF38BDF8),
    onSecondary = Color(0xFF082F49),
    tertiary = Color(0xFFA78BFA),
    onTertiary = Color(0xFF2E1065),
    error = Color(0xFFFB7185),
    onError = Color(0xFF2A0A12),
    background = Color(0xFF0B0E14),
    onBackground = Color(0xFFF1F5F9),
    surface = Color(0xFF151A24),
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = Color(0xFF1C2331),
    onSurfaceVariant = Color(0xFF94A3B8),
    outline = Color(0xFF334155),
    outlineVariant = Color(0xFF273449)
)

private val LightScheme = androidx.compose.material3.lightColorScheme(
    primary = Color(0xFF0F766E),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFCCFBF1),
    onPrimaryContainer = Color(0xFF134E4A),
    secondary = Color(0xFF0284C7),
    onSecondary = Color(0xFFFFFFFF),
    tertiary = Color(0xFF7C3AED),
    onTertiary = Color(0xFFFFFFFF),
    error = Color(0xFFDC2626),
    onError = Color(0xFFFFFFFF),
    background = Color(0xFFF6F8FB),
    onBackground = Color(0xFF0F172A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFE8EEF5),
    onSurfaceVariant = Color(0xFF64748B),
    outline = Color(0xFFCBD5E1),
    outlineVariant = Color(0xFFDDE6F0)
)

enum class ThemeMode { SYSTEM, LIGHT, DARK }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("band", Context.MODE_PRIVATE)
        setContent {
            var themeMode by remember {
                mutableStateOf(
                    runCatching { ThemeMode.valueOf(prefs.getString("theme_mode", "SYSTEM") ?: "SYSTEM") }
                        .getOrDefault(ThemeMode.SYSTEM)
                )
            }
            val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
            val dark = when (themeMode) {
                ThemeMode.SYSTEM -> systemDark
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            MaterialTheme(colorScheme = if (dark) DarkScheme else LightScheme) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    BandApp(
                        this,
                        themeMode = themeMode,
                        onThemeModeChange = { mode ->
                            themeMode = mode
                            prefs.edit().putString("theme_mode", mode.name).apply()
                        }
                    )
                }
            }
        }
    }
}

private enum class Tab(val label: String, val glyph: String) {
    HOME("Home", "⌂"),
    ACTIVITY("Activity", "↗"),
    SLEEP("Sleep", "☾"),
    FORECAST("Forecast", "◈"),
    CONNECT("Connect", "◎"),
    SETTINGS("Settings", "⚙")
}

private fun fmtTime(ms: Long?): String =
    if (ms == null) "—" else SimpleDateFormat("MMM d, HH:mm", Locale.US).format(Date(ms))

private fun fmtClock(ms: Long): String =
    SimpleDateFormat("HH:mm", Locale.US).format(Date(ms))

private fun fmtDay(ms: Long): String =
    SimpleDateFormat("EEE, MMM d", Locale.US).format(Date(ms))

private fun fmtNum(n: Int): String = String.format(Locale.US, "%,d", n)

@Composable
fun BandApp(
    activity: ComponentActivity,
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    onThemeModeChange: (ThemeMode) -> Unit = {}
) {
    val store = remember { SampleStore(activity) }
    val prefs = remember { activity.getSharedPreferences("band", Context.MODE_PRIVATE) }

    var tab by remember { mutableStateOf(Tab.HOME) }
    var devices by remember { mutableStateOf(listOf<MiBandManager.ScannedBand>()) }
    var state by remember { mutableStateOf(MiBandManager.State.IDLE) }
    var detail by remember { mutableStateOf("Idle") }
    var authKey by remember { mutableStateOf(prefs.getString("authkey", "") ?: "") }
    var stepGoal by remember { mutableStateOf(prefs.getInt("stepGoal", 10_000)) }
    var logs by remember { mutableStateOf(listOf<String>()) }
    var battery by remember { mutableStateOf<Int?>(null) }
    var charging by remember { mutableStateOf(false) }
    var stepsLive by remember { mutableStateOf<Int?>(null) }
    var sampleCount by remember { mutableStateOf(store.count()) }
    var syncText by remember { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }

    fun analyzeNow(): Analytics.Analysis {
        val since = System.currentTimeMillis() - 31L * 24 * 3600_000
        return Analytics.analyze(store.getSamplesSince(since), stepGoal = stepGoal)
    }

    var analysis by remember { mutableStateOf(analyzeNow()) }

    fun refresh() {
        analysis = analyzeNow()
        sampleCount = store.count()
    }

    fun addLog(line: String) {
        val stamp = android.text.format.DateFormat.format("HH:mm:ss", System.currentTimeMillis()).toString()
        logs = (logs + "$stamp  $line").takeLast(300)
    }

    val snackbarHostState = remember { SnackbarHostState() }
    val snackScope = rememberCoroutineScope()

    fun showSnack(msg: String) {
        snackScope.launch { snackbarHostState.showSnackbar(msg) }
    }

    val manager = remember {
        MiBandManager(activity.applicationContext, store, object : MiBandManager.Listener {
            override fun onLog(line: String) {
                addLog(line)
            }

            override fun onDevices(d: List<MiBandManager.ScannedBand>) {
                devices = d
            }

            override fun onState(s: MiBandManager.State, d: String) {
                state = s
                detail = d
            }

            override fun onBattery(percent: Int, chargingNow: Boolean) {
                battery = percent
                charging = chargingNow
            }

            override fun onRealtimeSteps(stepsNow: Int) {
                stepsLive = stepsNow
            }

            override fun onSyncProgress(received: Int, total: Int) {
                syncText = "$received / $total bytes"
            }

            override fun onSyncFinished(parsedSamples: Int) {
                refresh()
                syncText = ""
                showSnack("Sync complete — $parsedSamples samples stored")
            }

            override fun onCommandStatus(message: String) {
                addLog(message)
                showSnack(message)
            }
        })
    }

    val neededPermissions = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.ACCESS_FINE_LOCATION
            )
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result.values.all { it }) {
            manager.startScan()
        } else {
            addLog("Permissions denied: ${result.filterValues { !it }.keys.joinToString()}")
        }
    }

    fun scan() {
        val granted = neededPermissions.all {
            ContextCompat.checkSelfPermission(activity, it) == PackageManager.PERMISSION_GRANTED
        }
        if (granted) manager.startScan() else permissionLauncher.launch(neededPermissions)
    }

    fun saveKeyAnd(key: () -> Unit) {
        prefs.edit().putString("authkey", authKey).apply()
        key()
    }

    // --- TimesFM (bundled LiteRT model, on-device) ---
    val tfScope = rememberCoroutineScope()
    var tfRunning by remember { mutableStateOf(false) }
    var tfResult by remember { mutableStateOf<FloatArray?>(null) }
    var tfElapsedMs by remember { mutableStateOf(0L) }
    var tfError by remember { mutableStateOf<String?>(null) }
    val tfBuckets = remember(analysis.totalSamples) { Analytics.bucketize15(analysis.normalized) }
    val warmupDays = remember(analysis.totalSamples) { Analytics.daysWithData(analysis.normalized) }
    val warmupDone = warmupDays >= Analytics.MIN_WARMUP_DAYS

    fun runTimesFm() {
        val input = Analytics.lastNBucketsAsFloats(tfBuckets, TimesFmRunner.CONTEXT) ?: return
        tfRunning = true
        tfError = null
        addLog("TimesFM steps: starting on-device inference (ctx ${TimesFmRunner.CONTEXT} → horizon ${TimesFmRunner.HORIZON})…")
        tfScope.launch {
            try {
                val res = withContext(Dispatchers.Default) {
                    TimesFmRunner.runForecast(activity.applicationContext, input)
                }
                tfResult = res.values
                tfElapsedMs = res.elapsedMs
                addLog("TimesFM steps: inference done in ${res.elapsedMs} ms")
            } catch (e: Throwable) {
                tfError = e.message ?: e.javaClass.simpleName
                addLog("TimesFM steps failed: $tfError")
            } finally {
                tfRunning = false
            }
        }
    }

    // --- TimesFM heart-rate forecast + hybrid sleep prediction ---
    var hrRunning by remember { mutableStateOf(false) }
    var hrResult by remember { mutableStateOf<FloatArray?>(null) }
    var hrElapsedMs by remember { mutableStateOf(0L) }
    var hrError by remember { mutableStateOf<String?>(null) }
    var hrForecastStartMs by remember { mutableStateOf(0L) }
    val hrSeries = remember(analysis.totalSamples) { Analytics.bucketizeHr15(analysis.normalized) }

    fun runTimesFmHr() {
        val series = hrSeries ?: return
        val input = Analytics.lastNDoublesAsFloats(series, TimesFmRunner.CONTEXT) ?: return
        val endMs = analysis.dataEndMs ?: return
        hrForecastStartMs = (endMs / 900_000L) * 900_000L + 15L * 60_000
        hrRunning = true
        hrError = null
        addLog("TimesFM HR: starting on-device inference…")
        tfScope.launch {
            try {
                val res = withContext(Dispatchers.Default) {
                    TimesFmRunner.runForecast(activity.applicationContext, input)
                }
                hrResult = res.values
                hrElapsedMs = res.elapsedMs
                addLog("TimesFM HR: inference done in ${res.elapsedMs} ms")
            } catch (e: Throwable) {
                hrError = e.message ?: e.javaClass.simpleName
                addLog("TimesFM HR failed: $hrError")
            } finally {
                hrRunning = false
            }
        }
    }

    val sleepPredictionWithHr = remember(hrResult, analysis.totalSamples) {
        hrResult?.let { SleepForecaster.predict(analysis, it, hrForecastStartMs) }
    }
    val sleepPredictionFormulaOnly = remember(analysis.totalSamples, analysis.dataEndMs) {
        SleepForecaster.predict(analysis, null, 0L)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                Tab.values().forEach { t ->
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = { tab = t },
                        icon = { Text(t.glyph, fontSize = 18.sp, color = if (tab == t) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) },
                        label = {
                            Text(
                                t.label,
                                color = if (tab == t) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 11.sp
                            )
                        },
                        colors = NavigationBarItemDefaults.colors(
                            indicatorColor = MaterialTheme.colorScheme.primaryContainer
                        )
                    )
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            Header(state, detail, battery, charging)
            Spacer(Modifier.height(10.dp))

            AnimatedContent(
                targetState = tab,
                transitionSpec = {
                    val dir = if (targetState.ordinal > initialState.ordinal) 1 else -1
                    (slideInHorizontally(animationSpec = tween(280)) { it / 4 * dir } +
                        fadeIn(animationSpec = tween(220))) togetherWith
                        (slideOutHorizontally(animationSpec = tween(220)) { -it / 4 * dir } +
                            fadeOut(animationSpec = tween(170)))
                },
                label = "tab-transition"
            ) { selectedTab ->
            when (selectedTab) {
                Tab.HOME -> HomeTab(
                    a = analysis,
                    battery = battery, charging = charging, stepsLive = stepsLive,
                    state = state, syncText = syncText,
                    stepGoal = stepGoal,
                    onGoalChange = { g ->
                        stepGoal = g
                        prefs.edit().putInt("stepGoal", g).apply()
                        refresh()
                    },
                    onScan = { scan() },
                    onSync = { saveKeyAnd { manager.syncActivity(7) } }
                )

                Tab.ACTIVITY -> ActivityTab(analysis)
                Tab.SLEEP -> SleepTab(
                    a = analysis,
                    prediction = sleepPredictionWithHr ?: sleepPredictionFormulaOnly,
                    usingHrForecast = hrResult != null,
                    warmupDone = warmupDone,
                    warmupDays = warmupDays,
                    onSendToBand = {
                        val p = sleepPredictionWithHr ?: sleepPredictionFormulaOnly
                        manager.sendBandMessage(
                            "Tonight: bed ${fmtClock(p.onsetMs)} wake ${fmtClock(p.wakeMs)} " +
                                "${Analytics.fmtDuration(p.totalMinutes)} deep ${Analytics.fmtDuration(p.deepMinutes)}"
                        )
                    }
                )
                Tab.FORECAST -> ForecastTab(
                    a = analysis,
                    battery = battery,
                    stepGoal = stepGoal,
                    bucketCount = tfBuckets.size,
                    tfRunning = tfRunning,
                    tfResult = tfResult,
                    tfElapsedMs = tfElapsedMs,
                    tfError = tfError,
                    onRunTimesFm = { runTimesFm() },
                    hrBucketCount = hrSeries?.size ?: 0,
                    hrRunning = hrRunning,
                    hrResult = hrResult,
                    hrElapsedMs = hrElapsedMs,
                    hrError = hrError,
                    hrForecastStartMs = hrForecastStartMs,
                    onRunHr = { runTimesFmHr() },
                    sleepPrediction = sleepPredictionWithHr ?: sleepPredictionFormulaOnly,
                    usingHrForecast = hrResult != null,
                    warmupDone = warmupDone,
                    warmupDays = warmupDays,
                    onSendToBand = {
                        val p = sleepPredictionWithHr ?: sleepPredictionFormulaOnly
                        manager.sendBandMessage(
                            "Tonight: bed ${fmtClock(p.onsetMs)} wake ${fmtClock(p.wakeMs)} " +
                                "${Analytics.fmtDuration(p.totalMinutes)} deep ${Analytics.fmtDuration(p.deepMinutes)}"
                        )
                    }
                )
                Tab.CONNECT -> ConnectTab(
                    activity = activity,
                    store = store,
                    manager = manager,
                    devices = devices,
                    state = state,
                    authKey = authKey,
                    onAuthKeyChange = { authKey = it },
                    logs = logs,
                    sampleCount = sampleCount,
                    syncText = syncText,
                    confirmClear = confirmClear,
                    onConfirmClearChange = { confirmClear = it },
                    onScan = { scan() },
                    onConnect = { addr ->
                        prefs.edit().putString("band_address", addr).apply()
                        saveKeyAnd { manager.connect(addr, authKey) }
                    },
                    onDisconnect = { manager.disconnect() },
                    onSync = { days -> saveKeyAnd { manager.syncActivity(days) } },
                    onRefresh = { refresh() },
                    onLog = { addLog(it) },
                    onNotify = { showSnack(it) }
                )

                Tab.SETTINGS -> SettingsTab(
                    activity = activity,
                    manager = manager,
                    bandState = state,
                    stepGoal = stepGoal,
                    themeMode = themeMode,
                    onThemeModeChange = onThemeModeChange,
                    onLog = { addLog(it) }
                )
            }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Shared components
// ---------------------------------------------------------------------------------------------

@Composable
private fun Header(state: MiBandManager.State, detail: String, battery: Int?, charging: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column {
            Text("Band Forecast", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            Text(fmtDay(System.currentTimeMillis()), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val (dot, label) = when (state) {
            MiBandManager.State.READY, MiBandManager.State.SYNCING -> Color(0xFF34D399) to "Connected"
            MiBandManager.State.SCANNING, MiBandManager.State.CONNECTING,
            MiBandManager.State.DISCOVERING, MiBandManager.State.AUTHENTICATING -> MaterialTheme.colorScheme.tertiary to "Working"
            MiBandManager.State.ERROR -> MaterialTheme.colorScheme.error to "Error"
            else -> MaterialTheme.colorScheme.onSurfaceVariant to "Idle"
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .border(1.dp, MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Box(
                Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(dot)
            )
            Spacer(Modifier.width(6.dp))
            Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold)
            if (battery != null) {
                Spacer(Modifier.width(8.dp))
                Text(
                    "$battery%${if (charging) " ⚡" else ""}",
                    fontSize = 12.sp,
                    color = if (charging) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun Section(title: String, modifier: Modifier = Modifier) {
    Text(
        title,
        modifier = modifier.padding(top = 4.dp, bottom = 8.dp),
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun AppCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            content()
        }
    }
}

@Composable
private fun StatCard(label: String, value: String, accent: Color = MaterialTheme.colorScheme.primary, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(accent)
                )
                Spacer(Modifier.width(6.dp))
                Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(4.dp))
            Text(value, fontSize = 19.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun Chip(text: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Text(text, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun EmptyNote(title: String, body: String) {
    AppCard {
        Text(title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.height(6.dp))
        Text(body, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ---------------------------------------------------------------------------------------------
// Tabs
// ---------------------------------------------------------------------------------------------

@Composable
private fun HomeTab(
    a: Analytics.Analysis,
    battery: Int?,
    charging: Boolean,
    stepsLive: Int?,
    state: MiBandManager.State,
    syncText: String,
    stepGoal: Int,
    onGoalChange: (Int) -> Unit,
    onScan: () -> Unit,
    onSync: () -> Unit
) {
    val today = a.today
    val goalProgress = if (today == null || stepGoal <= 0) 0f else today.steps.toFloat() / stepGoal
    val animatedSteps by animateIntAsState(
        targetValue = today?.steps ?: 0,
        animationSpec = tween(800),
        label = "steps-count"
    )
    val animatedPct by animateIntAsState(
        targetValue = (goalProgress * 100).toInt(),
        animationSpec = tween(800),
        label = "goal-pct"
    )
    var showGoalDialog by remember { mutableStateOf(false) }
    var dialogGoal by remember { mutableStateOf(stepGoal.toFloat()) }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxSize()) {
        item {
            AppCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Mi Smart Band 4", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            when {
                                battery != null -> "Battery $battery%${if (charging) " · charging" else ""}"
                                state == MiBandManager.State.READY -> "Battery — tap Sync"
                                else -> "Not connected"
                            },
                            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            "Live steps: ${stepsLive?.let { fmtNum(it) } ?: "—"}",
                            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            "Last sample: ${fmtTime(a.dataEndMs)}" +
                                (a.lastSyncAgeMinutes?.let { " (${it}m ago)" } ?: ""),
                            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Button(
                            onClick = onScan,
                            enabled = state != MiBandManager.State.SCANNING,
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary)
                        ) { Text("Scan") }
                        Spacer(Modifier.height(6.dp))
                        OutlinedButton(
                            onClick = onSync,
                            enabled = state == MiBandManager.State.READY || state == MiBandManager.State.SYNCING
                        ) { Text(if (state == MiBandManager.State.SYNCING) "Syncing…" else "Sync 7d") }
                        if (syncText.isNotEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            Text(syncText, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }

        item {
            AppCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = Modifier.size(118.dp), contentAlignment = Alignment.Center) {
                        GoalRing(goalProgress, modifier = Modifier.size(118.dp))
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                "$animatedPct%",
                                fontSize = 20.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface
                            )
                            Text("of goal", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Spacer(Modifier.width(16.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Today's steps", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.SemiBold)
                        Text(
                            if (today == null) "—" else fmtNum(animatedSteps),
                            fontSize = 30.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            "of ${fmtNum(stepGoal)} · ${(today?.distanceKm ?: 0.0).let { String.format(Locale.US, "%.2f km", it) }}",
                            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = {
                                dialogGoal = stepGoal.toFloat()
                                showGoalDialog = true
                            },
                            modifier = Modifier.height(40.dp)
                        ) { Text("Set goal", fontSize = 13.sp) }
                    }
                }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatCard(
                    "Latest HR",
                    a.latestHr?.let { "$it bpm" } ?: "—",
                    accent = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f)
                )
                StatCard(
                    "Avg HR today",
                    today?.avgHr?.let { "$it bpm" } ?: "—",
                    accent = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f)
                )
                StatCard(
                    "Active today",
                    today?.let { Analytics.fmtDuration(it.activeMinutes) } ?: "—",
                    accent = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatCard(
                    "Sedentary streak",
                    if (a.totalSamples == 0) "—" else "${a.currentSedentaryStreakMinutes}m",
                    accent = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.weight(1f)
                )
                StatCard(
                    "Wear time today",
                    today?.let { Analytics.fmtDuration(it.wearMinutes) } ?: "—",
                    accent = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.weight(1f)
                )
                StatCard(
                    "Samples in DB",
                    fmtNum(a.totalSamples),
                    accent = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            Section("Insights & nudges")
            if (a.insights.isEmpty()) {
                EmptyNote(
                    "No insights yet",
                    "Wear the band for a while and sync. Insights (sedentary streaks, goal pace, peak effort) will appear here."
                )
            } else {
                AppCard {
                    a.insights.forEachIndexed { i, ins ->
                        if (i > 0) Spacer(Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.Top) {
                            Box(
                                Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.tertiary)
                            )
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(ins.title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                                Text(ins.body, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }

        item {
            Section("Today by hour — steps")
            AppCard {
                if (a.todayHours.isEmpty() || (today?.steps ?: 0) == 0) {
                    Text("No step data today yet — wear the band and sync.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    BarChart(a.todayHours.map { it.steps })
                    Spacer(Modifier.height(6.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        listOf(0, 4, 8, 12, 16, 20, 23).forEach { h ->
                            Text("${h}h", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }

    if (showGoalDialog) {
        AlertDialog(
            onDismissRequest = { showGoalDialog = false },
            title = { Text("Daily step goal") },
            text = {
                Column {
                    Text(
                        fmtNum(dialogGoal.toInt()),
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text("steps per day", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(12.dp))
                    Slider(
                        value = dialogGoal,
                        onValueChange = { dialogGoal = it },
                        valueRange = 4000f..20000f,
                        steps = 31
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("4,000", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("20,000", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onGoalChange(dialogGoal.toInt())
                    showGoalDialog = false
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showGoalDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ActivityTab(a: Analytics.Analysis) {
    val today = a.today
    val daySteps = a.days.takeLast(14).map { it.steps }
    val dayLabels = a.days.takeLast(14).map { d ->
        SimpleDateFormat("d", Locale.US).format(Date(d.dayStartMs))
    }
    val todaySamples = remember(a.normalized.size, a.dataEndMs) {
        val start = Analytics.startOfDay(System.currentTimeMillis())
        a.normalized.filter { it.ts >= start }
    }
    val hrSeries = remember(todaySamples) { todaySamples.map { if (Analytics.isValidHr(it.hr)) it.hr else null } }
    var activityView by remember { mutableStateOf(0) }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxSize()) {
        item {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                listOf("Daily", "Hourly").forEachIndexed { i, label ->
                    SegmentedButton(
                        shape = SegmentedButtonDefaults.itemShape(i, 2),
                        selected = activityView == i,
                        onClick = { activityView = i }
                    ) { Text(label) }
                }
            }
        }

        if (activityView == 0) {
            item {
                Section("Daily steps — last ${daySteps.size} days")
                AppCard {
                    if (daySteps.isEmpty() || daySteps.all { it == 0 }) {
                        Text("No steps recorded yet. Wear the band, then sync (7d/30d) from the Connect tab.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        BarChart(daySteps)
                        Spacer(Modifier.height(6.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            dayLabels.forEach { Text(it, fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Best day: ${fmtNum(daySteps.max())} steps · Average: ${fmtNum(daySteps.average().let { if (it.isNaN()) 0 else it.toInt() })}",
                            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            item {
                Section("Today by hour — steps")
                AppCard {
                    if (a.todayHours.isEmpty() || (today?.steps ?: 0) == 0) {
                        Text("No step data today yet — wear the band and sync.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        BarChart(a.todayHours.map { it.steps })
                        Spacer(Modifier.height(6.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            listOf(0, 4, 8, 12, 16, 20, 23).forEach { h ->
                                Text("${h}h", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }

        item {
            Section("Heart rate — today")
            AppCard {
                if (hrSeries.count { it != null } < 2) {
                    Text("Not enough heart-rate samples today yet. Keep the band snug and sync again.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    LineChart(
                        hrSeries,
                        minY = 40, maxY = 200,
                        lineColor = MaterialTheme.colorScheme.error
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Chip("Avg ${today?.avgHr ?: "—"}")
                        Chip("Low ${today?.minHr ?: "—"}")
                        Chip("Peak ${today?.maxHr ?: "—"}")
                    }
                }
            }
        }

        item {
            Section("Today's activity breakdown")
            AppCard {
                if (today == null || today.sampleMinutes == 0) {
                    Text("No data today yet.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    BreakdownRow("Walking", today.walkingMinutes, MaterialTheme.colorScheme.primary)
                    BreakdownRow("Running", today.runningMinutes, Color(0xFFF59E0B))
                    BreakdownRow("Cycling", today.cyclingMinutes, Color(0xFF65A30D))
                    BreakdownRow("Sleep", today.sleepMinutes, MaterialTheme.colorScheme.secondary)
                    BreakdownRow("Not worn / charging", today.notWornMinutes, Color(0xFF475569))
                    BreakdownRow("Sedentary (worn, still)", today.sedentaryMinutes, MaterialTheme.colorScheme.tertiary)
                }
            }
        }

        item {
            Section("Recent minutes")
            AppCard {
                val recent = a.normalized.takeLast(15).reversed()
                if (recent.isEmpty()) {
                    Text("Nothing synced yet.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    recent.forEachIndexed { i, s ->
                        if (i > 0) Spacer(Modifier.height(6.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(fmtClock(s.ts), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface, fontFamily = FontFamily.Monospace)
                            Text("${s.steps} steps", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, fontFamily = FontFamily.Monospace)
                            Text(
                                if (Analytics.isValidHr(s.hr)) "${s.hr} bpm" else "— bpm",
                                fontSize = 12.sp, color = MaterialTheme.colorScheme.error, fontFamily = FontFamily.Monospace
                            )
                            Text(Analytics.kindLabel(s.kind), fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary)
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

@Composable
private fun BreakdownRow(label: String, minutes: Int, color: Color) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(Modifier.width(8.dp))
        Text(label, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
        Text(Analytics.fmtDuration(minutes), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun SleepTab(
    a: Analytics.Analysis,
    prediction: SleepForecaster.SleepPrediction,
    usingHrForecast: Boolean,
    warmupDone: Boolean = true,
    warmupDays: Int = Analytics.MIN_WARMUP_DAYS,
    onSendToBand: (() -> Unit)? = null
) {
    val sessions = a.sleepSessions
    val latest = sessions.lastOrNull()

    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxSize()) {
        if (!warmupDone) {
            item {
                WarmupCard(warmupDays = warmupDays)
            }
        } else {
            item {
                SleepPredictionCard(prediction = prediction, usingHrForecast = usingHrForecast, onSendToBand = onSendToBand)
            }
        }
        if (latest == null) {
            item {
                EmptyNote(
                    "No sleep recorded yet",
                    "Sleep appears here after you wear the band overnight and sync.\n\n" +
                        "Note: you factory-reset the band a few hours ago, so it has no night data yet. " +
                        "Light/deep stages come from the band's own per-minute activity kinds."
                )
            }
        } else {
            item {
                Section("Latest sleep")
                AppCard {
                    Text(Analytics.fmtDuration(latest.durationMinutes), fontSize = 28.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                    Text(
                        "${fmtTime(latest.startMs)} → ${fmtClock(latest.endMs)}",
                        fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    val kinds = a.normalized
                        .filter { it.ts in latest.startMs until latest.endMs }
                        .map { it.kind }
                    if (kinds.isNotEmpty()) {
                        KindTimeline(kinds)
                        Spacer(Modifier.height(4.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Deep ${Analytics.fmtDuration(latest.deepMinutes)}", fontSize = 11.sp, color = MaterialTheme.colorScheme.tertiary)
                            Text("Light ${Analytics.fmtDuration(latest.lightMinutes)}", fontSize = 11.sp, color = MaterialTheme.colorScheme.secondary)
                        }
                    }
                }
            }
            item {
                Section("All sessions (${sessions.size})")
                AppCard {
                    sessions.reversed().take(14).forEachIndexed { i, s ->
                        if (i > 0) Spacer(Modifier.height(10.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Column {
                                Text(fmtDay(s.startMs), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                                Text(
                                    "${fmtClock(s.startMs)} → ${fmtClock(s.endMs)}",
                                    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(Analytics.fmtDuration(s.durationMinutes), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                                Text(
                                    "deep ${Analytics.fmtDuration(s.deepMinutes)}",
                                    fontSize = 11.sp, color = MaterialTheme.colorScheme.tertiary
                                )
                            }
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

@Composable
private fun WarmupCard(warmupDays: Int) {
    AppCard {
        Text("Collecting data — forecasts locked", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.height(4.dp))
        Text(
            "Day $warmupDays of ${Analytics.MIN_WARMUP_DAYS}. Forecasts unlock after " +
                "${Analytics.MIN_WARMUP_DAYS} calendar days of synced data so the baseline reflects " +
                "at least one full day/night cycle. TimesFM additionally needs " +
                "${Analytics.TIMESFM_CONTEXT_BUCKETS} × 15-min buckets (~5.3 days) of context.",
            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))
        LinearProgressIndicator(
            progress = { (warmupDays.toFloat() / Analytics.MIN_WARMUP_DAYS).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(8.dp),
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.surfaceVariant
        )
    }
}

@Composable
private fun TimesFmCard(
    a: Analytics.Analysis,
    bucketCount: Int,
    tfRunning: Boolean,
    tfResult: FloatArray?,
    tfElapsedMs: Long,
    tfError: String?,
    onRun: () -> Unit
) {
    val ready = bucketCount >= TimesFmRunner.CONTEXT
    val missing = (TimesFmRunner.CONTEXT - bucketCount).coerceAtLeast(0)
    val bucketsNeededHours = missing * TimesFmRunner.BUCKET_MINUTES / 60.0

    Section("TimesFM — on-device forecast (bundled model)")
    AppCard {
        Text(
            "TimesFM 2.5 · LiteRT int8 · ctx ${TimesFmRunner.CONTEXT} · horizon ${TimesFmRunner.HORIZON}",
            fontSize = 15.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "Bundled in the APK (197 MB) — runs 100% on this phone, no download, no cloud. " +
                "Input: last ${TimesFmRunner.CONTEXT} × ${TimesFmRunner.BUCKET_MINUTES}-min step buckets (~5.3 days). " +
                "Output: next ${TimesFmRunner.HORIZON * TimesFmRunner.BUCKET_MINUTES / 60} hours of steps (point forecast).",
            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(10.dp))
        LinearProgressIndicator(
            progress = { (bucketCount.toFloat() / TimesFmRunner.CONTEXT).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(8.dp),
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.surfaceVariant
        )
        Spacer(Modifier.height(6.dp))
        Text(
            if (ready) "Context ready: $bucketCount buckets available."
            else "Locked: $bucketCount / ${TimesFmRunner.CONTEXT} buckets — ~${String.format(Locale.US, "%.1f", bucketsNeededHours)}h more of synced data needed (never runs on partial context).",
            fontSize = 12.sp, color = if (ready) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = onRun,
            enabled = ready && !tfRunning,
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (tfRunning) "Running TimesFM on-device…" else "Run TimesFM forecast")
        }
        if (tfRunning) {
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.primary, trackColor = MaterialTheme.colorScheme.surfaceVariant)
            Text("First run loads the 197 MB model — may take a minute.", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (tfError != null) {
            Spacer(Modifier.height(8.dp))
            Text("TimesFM error: $tfError", fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
        }
        if (tfResult != null && !tfRunning) {
            val todaySteps = a.today?.steps ?: 0
            val lastBucketStart = a.normalized.lastOrNull()?.let { (it.ts / 900_000L) * 900_000L } ?: System.currentTimeMillis()
            val forecastStart = lastBucketStart + 15L * 60_000
            val eod = Analytics.eodFromForecast(todaySteps, tfResult, forecastStart)
            val next24hBuckets = tfResult.take(96).sumOf { maxOf(0.0, it.toDouble()) }.toInt()
            val chartValues = tfResult.take(48).map { maxOf(0, it.toInt()) }
            Spacer(Modifier.height(12.dp))
            Text("Projected steps by 22:00 today", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.SemiBold)
            Text(fmtNum(eod), fontSize = 30.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            Text(
                "Today so far: ${fmtNum(todaySteps)} · Next 24h forecast total: ${fmtNum(next24hBuckets)} steps",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            Text("Next 12 hours (15-min buckets)", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            BarChart(chartValues)
            Spacer(Modifier.height(6.dp))
            Text(
                "Inference: ${tfElapsedMs} ms on-device · point forecast (no uncertainty bands in this export) · " +
                    "wellness estimate, not medical advice.",
                fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun TimesFmHrCard(
    bucketCount: Int,
    hrRunning: Boolean,
    hrResult: FloatArray?,
    hrElapsedMs: Long,
    hrError: String?,
    hrForecastStartMs: Long,
    onRun: () -> Unit
) {
    val ready = bucketCount >= TimesFmRunner.CONTEXT
    Section("Heart rate — TimesFM forecast (bundled model)")
    AppCard {
        Text(
            "Next ${TimesFmRunner.HORIZON * TimesFmRunner.BUCKET_MINUTES / 60} hours of heart rate",
            fontSize = 15.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "Same bundled TimesFM model, fed 15-min average HR buckets. " +
                "Used to estimate tonight's evening HR for the sleep formula below.",
            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(10.dp))
        LinearProgressIndicator(
            progress = { (bucketCount.toFloat() / TimesFmRunner.CONTEXT).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(8.dp),
            color = MaterialTheme.colorScheme.error,
            trackColor = MaterialTheme.colorScheme.surfaceVariant
        )
        Spacer(Modifier.height(6.dp))
        Text(
            if (ready) "Context ready: $bucketCount HR buckets available."
            else "Locked: $bucketCount / ${TimesFmRunner.CONTEXT} HR buckets — waiting for full context.",
            fontSize = 12.sp, color = if (ready) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = onRun,
            enabled = ready && !hrRunning,
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (hrRunning) "Running HR forecast…" else "Run HR forecast (TimesFM)")
        }
        if (hrRunning) {
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.error, trackColor = MaterialTheme.colorScheme.surfaceVariant)
        }
        if (hrError != null) {
            Spacer(Modifier.height(8.dp))
            Text("HR forecast error: $hrError", fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
        }
        if (hrResult != null && !hrRunning) {
            val values = hrResult.map { it.toInt().coerceIn(30, 220) }
            val todayStart = Analytics.startOfDay(hrForecastStartMs)
            val eveningHr = SleepForecaster.eveningHrFromForecast(hrResult, hrForecastStartMs, todayStart)
            // overnight trough: buckets between 23:00 today and 05:00 tomorrow
            val trough = hrResult.indices.mapNotNull { i ->
                val t = hrForecastStartMs + i * TimesFmRunner.BUCKET_MINUTES * 60_000L
                val c = java.util.Calendar.getInstance().apply { timeInMillis = t }
                val hod = c.get(java.util.Calendar.HOUR_OF_DAY)
                if (hod >= 23 || hod < 5) hrResult[i].toDouble() else null
            }.minOrNull()
            Spacer(Modifier.height(12.dp))
            LineChart(values.map { it }, lineColor = MaterialTheme.colorScheme.error)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Evening HR ${eveningHr?.let { "${it.toInt()} bpm" } ?: "—"}")
                Chip("Night low ${trough?.let { "${it.toInt()} bpm" } ?: "—"}")
                Chip("Peak ${values.max()} bpm")
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "Inference ${hrElapsedMs} ms · point forecast · next 32 h at 15-min resolution.",
                fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SleepPredictionCard(
    prediction: SleepForecaster.SleepPrediction,
    usingHrForecast: Boolean,
    onSendToBand: (() -> Unit)? = null
) {
    val deepPct = if (prediction.totalMinutes > 0)
        (prediction.deepMinutes * 100 / prediction.totalMinutes) else 0

    Section("Tonight's sleep — hybrid forecast (TimesFM HR + formula)")
    AppCard {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text("Bedtime", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.SemiBold)
                Text(fmtTime(prediction.onsetMs), fontSize = 17.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("Wake up", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.SemiBold)
                Text(fmtTime(prediction.wakeMs), fontSize = 17.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatCard(
                "Total sleep",
                Analytics.fmtDuration(prediction.totalMinutes),
                accent = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.weight(1f)
            )
            StatCard(
                "Deep sleep",
                "${Analytics.fmtDuration(prediction.deepMinutes)} ($deepPct%)",
                accent = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.weight(1f)
            )
            StatCard(
                "Light sleep",
                Analytics.fmtDuration(prediction.lightMinutes),
                accent = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "Evening HR: predicted ${prediction.predictedEveningHr?.let { "${it.toInt()} bpm" } ?: "—"} · " +
                "your typical ${prediction.typicalEveningHr?.let { "${it.toInt()} bpm" } ?: "—"}",
            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(4.dp))
        Chip(prediction.modeLabel)
        if (usingHrForecast) {
            Spacer(Modifier.height(6.dp))
            Chip("Uses TimesFM-predicted evening HR")
        }
        if (prediction.explanations.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text("Why this estimate", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.height(4.dp))
            prediction.explanations.forEach { line ->
                Text("•  $line", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(2.dp))
            }
        }
        if (prediction.correlations.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(
                "Your correlations (${prediction.nightsUsed} nights, r)",
                fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(4.dp))
            prediction.correlations.forEach { (k, v) ->
                val strength = when {
                    kotlin.math.abs(v) >= 0.5 -> "strong"
                    kotlin.math.abs(v) >= 0.3 -> "moderate"
                    else -> "weak"
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(k, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        String.format(Locale.US, "%+.2f (%s)", v, strength),
                        fontSize = 12.sp,
                        color = if (v < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }
        if (onSendToBand != null) {
            Spacer(Modifier.height(10.dp))
            OutlinedButton(onClick = onSendToBand, modifier = Modifier.fillMaxWidth()) {
                Text("Send forecast to band screen", fontSize = 13.sp)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Hybrid model: TimesFM predicts evening HR; formula adjusts your usual sleep by " +
                "evening-HR, resting-HR and activity deviations (becomes your personal regression after ~10–21 nights). " +
                "Wellness estimate only — not medical advice.",
            fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ForecastTab(
    a: Analytics.Analysis,
    battery: Int?,
    stepGoal: Int,
    bucketCount: Int,
    tfRunning: Boolean,
    tfResult: FloatArray?,
    tfElapsedMs: Long,
    tfError: String?,
    onRunTimesFm: () -> Unit,
    hrBucketCount: Int,
    hrRunning: Boolean,
    hrResult: FloatArray?,
    hrElapsedMs: Long,
    hrError: String?,
    hrForecastStartMs: Long,
    onRunHr: () -> Unit,
    sleepPrediction: SleepForecaster.SleepPrediction,
    usingHrForecast: Boolean,
    warmupDone: Boolean = true,
    warmupDays: Int = Analytics.MIN_WARMUP_DAYS,
    onSendToBand: (() -> Unit)? = null
) {
    val now = System.currentTimeMillis()
    val proj = remember(a.totalSamples, a.today?.steps) { Analytics.paceProjection(a, now) }
    val today = a.today
    val distinctDays = a.days.count { it.sampleMinutes > 0 }
    val readiness = (distinctDays.coerceAtMost(14) / 14f + bucketCount.coerceAtMost(512) / 512f) / 2f

    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxSize()) {
        if (!warmupDone) {
            item { WarmupCard(warmupDays = warmupDays) }
        }

        item {
            TimesFmCard(
                a = a,
                bucketCount = bucketCount,
                tfRunning = tfRunning,
                tfResult = tfResult,
                tfElapsedMs = tfElapsedMs,
                tfError = tfError,
                onRun = onRunTimesFm
            )
        }

        item {
            Section("Today — pace projection (baseline)")
            AppCard {
                if (!warmupDone) {
                    Text(
                        "Locked during warm-up: collecting 2 days of data first so the pace baseline " +
                            "reflects a full day's pattern.",
                        fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else if (proj == null) {
                    Text(
                        "Not enough wear time today yet (${today?.wearMinutes ?: 0} min). " +
                            "Wear the band for at least 30 minutes, sync, and this projection appears.",
                        fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    val (projected, low, high) = proj
                    Text("Projected end-of-day steps", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.SemiBold)
                    Text(fmtNum(projected), fontSize = 32.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                    Text(
                        "Likely range ${fmtNum(low)} – ${fmtNum(high)} · goal ${fmtNum(stepGoal)}",
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    val remaining = (stepGoal - (today?.steps ?: 0)).coerceAtLeast(0)
                    if (remaining > 0) {
                        Text(
                            "To hit your goal: ~${(remaining + 99) / 100} min of brisk walking " +
                                "(${remaining} steps left at ~100 steps/min).",
                            fontSize = 13.sp, color = MaterialTheme.colorScheme.primary
                        )
                    } else {
                        Text("Goal already reached today.", fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Baseline pace model (active window 06:00–22:00), kept for comparison " +
                            "with the TimesFM forecast above.",
                        fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item {
            TimesFmHrCard(
                bucketCount = hrBucketCount,
                hrRunning = hrRunning,
                hrResult = hrResult,
                hrElapsedMs = hrElapsedMs,
                hrError = hrError,
                hrForecastStartMs = hrForecastStartMs,
                onRun = onRunHr
            )
        }

        if (warmupDone) {
            item {
                SleepPredictionCard(
                    prediction = sleepPrediction,
                    usingHrForecast = usingHrForecast,
                    onSendToBand = onSendToBand
                )
            }
        }

        item {
            Section("Resting HR trend (daily lowest)")
            AppCard {
                val trend = a.days.filter { it.minHr != null }.map { it.minHr }
                if (trend.size < 2) {
                    Text(
                        "Need at least 2 days of heart-rate data. So far: ${trend.size} day(s). " +
                            "Keep syncing daily; this chart fills in automatically.",
                        fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LineChart(trend.map { it }, lineColor = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Lowest HR per day over the last ${trend.size} days (bpm). Wellness trend only — not medical advice.",
                        fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item {
            Section("TimesFM on-device — readiness")
            AppCard {
                Text("TimesFM 2.5 (LiteRT, ctx 512 · horizon 128)", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Runs locally on this phone (no cloud). Needs a couple of weeks of your data first.",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { readiness.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(8.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                ReadinessRow("Warm-up days (2 unlock baseline/formula)", "$warmupDays / ${Analytics.MIN_WARMUP_DAYS}", warmupDone)
                ReadinessRow("Days of band data collected", "$distinctDays / 14 days", distinctDays >= 14)
                ReadinessRow(
                    "15-min buckets (model ctx 512)",
                    "$bucketCount / 512",
                    bucketCount >= 512
                )
                ReadinessRow(
                    "Model file bundled in app",
                    "Yes — TimesFM 2.5 LiteRT int8 (197 MB)",
                    true
                )
                ReadinessRow(
                    "Phone battery level",
                    battery?.let { "$it%" } ?: "Connect band / check phone",
                    battery != null
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "You factory-reset the band recently, so the clock starts from your syncs now. " +
                        "Once you have 512 buckets (~5.3 days), tap Run above — inference is fully on-device.",
                    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

@Composable
private fun ReadinessRow(label: String, value: String, done: Boolean) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (done) "✓" else "○",
            fontSize = 14.sp,
            color = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.width(8.dp))
        Text(label, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
        Text(value, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ConnectTab(
    activity: ComponentActivity,
    store: SampleStore,
    manager: MiBandManager,
    devices: List<MiBandManager.ScannedBand>,
    state: MiBandManager.State,
    authKey: String,
    onAuthKeyChange: (String) -> Unit,
    logs: List<String>,
    sampleCount: Int,
    syncText: String,
    confirmClear: Boolean,
    onConfirmClearChange: (Boolean) -> Unit,
    onScan: () -> Unit,
    onConnect: (String) -> Unit,
    onDisconnect: () -> Unit,
    onSync: (Int) -> Unit,
    onRefresh: () -> Unit,
    onLog: (String) -> Unit,
    onNotify: (String) -> Unit = {}
) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxSize()) {
        item {
            Section("1 · Auth key")
            AppCard {
                OutlinedTextField(
                    value = authKey,
                    onValueChange = onAuthKeyChange,
                    label = { Text("Auth key (32 hex chars, 0x optional)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                        focusedLabelColor = MaterialTheme.colorScheme.primary,
                        unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                        focusedTextColor = MaterialTheme.colorScheme.onSurface
                    )
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "Stored only on this phone. Get it from huami-token (Zepp account). " +
                        "Never share it, never paste it into chat.",
                    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            Section("2 · Devices")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onScan,
                    enabled = state != MiBandManager.State.SCANNING,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary)
                ) { Text("Scan") }
                OutlinedButton(
                    onClick = onDisconnect,
                    enabled = state == MiBandManager.State.CONNECTING ||
                        state == MiBandManager.State.DISCOVERING ||
                        state == MiBandManager.State.AUTHENTICATING ||
                        state == MiBandManager.State.READY ||
                        state == MiBandManager.State.SYNCING
                ) { Text("Disconnect") }
            }
            Spacer(Modifier.height(8.dp))
            if (devices.isEmpty()) {
                AppCard {
                    Text(
                        "No devices yet. Tap Scan, keep the band nearby and awake, then tap it here to connect.",
                        fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                devices.forEach { d ->
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).clickable { onConnect(d.address) },
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text(d.name, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                                Text("${d.address} · ${d.rssi} dBm", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Chip("Connect")
                        }
                    }
                }
            }
        }

        item {
            Section("3 · Sync activity data")
            AppCard {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1, 7, 30).forEach { days ->
                        OutlinedButton(
                            onClick = { onSync(days) },
                            enabled = state == MiBandManager.State.READY || state == MiBandManager.State.SYNCING,
                            modifier = Modifier.weight(1f)
                        ) { Text("${days}d", fontSize = 13.sp) }
                    }
                }
                if (syncText.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text("Syncing: $syncText", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "Band keeps only recent data on-device (less after a factory reset). " +
                        "Sync regularly so nothing is lost.",
                    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            Section("4 · Data tools")
            AppCard {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val dir = activity.getExternalFilesDir(null) ?: activity.filesDir
                            val f = File(dir, "band_samples.csv")
                            try {
                                val n = store.exportCsv(f)
                                onLog("Exported $n samples → $f")
                                onNotify("Exported $n samples to CSV")
                            } catch (e: Exception) {
                                onLog("Export failed: ${e.message}")
                                onNotify("Export failed: ${e.message}")
                            }
                        },
                        enabled = sampleCount > 0,
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary),
                        modifier = Modifier.weight(1f)
                    ) { Text("Export CSV") }
                    OutlinedButton(
                        onClick = {
                            try {
                                val demo = DemoData.generate()
                                store.upsert(demo)
                                onRefresh()
                                onLog("Inserted ${demo.size} DEMO samples (UI preview only — clear them before trusting charts)")
                                onNotify("Demo week inserted (preview only)")
                            } catch (e: Exception) {
                                onLog("Demo insert failed: ${e.message}")
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("Demo week", fontSize = 12.sp) }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        if (confirmClear) {
                            val n = store.deleteAll()
                            onConfirmClearChange(false)
                            onRefresh()
                            onLog("Cleared $n samples")
                            onNotify("Cleared $n samples")
                        } else {
                            onConfirmClearChange(true)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(
                        if (confirmClear) "Tap again to delete ALL samples" else "Clear all data",
                        fontSize = 13.sp
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "Demo week = synthetic data for UI preview only (sleep/steps/HR charts). " +
                        "It is labelled demo in the log; clear it once you have real syncs.",
                    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text("In DB: $sampleCount samples", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        item {
            Section("Log")
            Card(
                modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.inverseSurface)
            ) {
                if (logs.isEmpty()) {
                    Text(
                        "No events yet. Scan, connect, and sync — protocol frames will appear here.",
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(12.dp)
                    )
                } else {
                    LazyColumn(modifier = Modifier.padding(12.dp)) {
                        items(logs) { line ->
                            Text(line, fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = MaterialTheme.colorScheme.inverseOnSurface)
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

// ---------------------------------------------------------------------------------------------
// Settings tab — background running & automation
// ---------------------------------------------------------------------------------------------

@Composable
private fun SettingSwitchRow(title: String, desc: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
            if (desc.isNotBlank()) Text(desc, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                checkedTrackColor = MaterialTheme.colorScheme.primary,
                uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant
            )
        )
    }
}

@Composable
private fun ChoiceChipsRow(options: List<Pair<Int, String>>, selected: Int, onSelect: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        options.forEach { (value, label) ->
            if (value == selected) {
                Button(
                    onClick = { onSelect(value) },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary),
                    modifier = Modifier.weight(1f)
                ) { Text(label, fontSize = 13.sp) }
            } else {
                OutlinedButton(
                    onClick = { onSelect(value) },
                    modifier = Modifier.weight(1f)
                ) { Text(label, fontSize = 13.sp) }
            }
        }
    }
}

@Composable
private fun SettingsTab(
    activity: ComponentActivity,
    manager: MiBandManager? = null,
    bandState: MiBandManager.State = MiBandManager.State.IDLE,
    stepGoal: Int = 10_000,
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    onThemeModeChange: (ThemeMode) -> Unit = {},
    onLog: (String) -> Unit
) {
    val prefs = remember { activity.getSharedPreferences("band", Context.MODE_PRIVATE) }
    val bandReady = bandState == MiBandManager.State.READY || bandState == MiBandManager.State.SYNCING

    // --- band settings state (persisted; pushed to the band when connected) ---
    var hrInterval by remember { mutableStateOf(prefs.getInt("band_hr_interval", 1)) }
    var assistedSleep by remember { mutableStateOf(prefs.getBoolean("band_assisted_sleep", true)) }
    var activityDetection by remember { mutableStateOf(prefs.getBoolean("band_activity_detection", true)) }
    var hrAlertOn by remember { mutableStateOf(prefs.getBoolean("band_hr_alert_enabled", false)) }
    var hrAlertBpm by remember { mutableStateOf(prefs.getInt("band_hr_alert_bpm", 140)) }
    var wristMode by remember { mutableStateOf(prefs.getString("band_wrist_mode", "ON") ?: "ON") }
    var wristSensitive by remember { mutableStateOf(prefs.getBoolean("band_wrist_sensitive", false)) }
    var nightMode by remember { mutableStateOf(prefs.getString("band_night_mode", "OFF") ?: "OFF") }
    var inactivityOn by remember { mutableStateOf(prefs.getBoolean("band_inactivity_enabled", true)) }
    var inactivityMin by remember { mutableStateOf(prefs.getInt("band_inactivity_threshold", 60)) }
    var sendForecastToBand by remember { mutableStateOf(prefs.getBoolean("band_send_forecast", true)) }

    var bgEnabled by remember { mutableStateOf(prefs.getBoolean("bg_enabled", false)) }
    var intervalMin by remember { mutableStateOf(prefs.getInt("sync_interval_min", 60)) }
    var syncDays by remember { mutableStateOf(prefs.getInt("sync_days", 7)) }
    var autoSteps by remember { mutableStateOf(prefs.getBoolean("auto_run_steps", false)) }
    var autoHr by remember { mutableStateOf(prefs.getBoolean("auto_run_hr", true)) }
    var notifySync by remember { mutableStateOf(prefs.getBoolean("notify_sync", true)) }
    var notifyForecast by remember { mutableStateOf(prefs.getBoolean("notify_forecast", true)) }
    var notifySedentary by remember { mutableStateOf(prefs.getBoolean("notify_sedentary", true)) }
    var sedentaryMin by remember { mutableStateOf(prefs.getInt("sedentary_threshold_min", 45)) }
    var notifyLowBatt by remember { mutableStateOf(prefs.getBoolean("notify_low_battery", true)) }
    var chargingOnly by remember { mutableStateOf(prefs.getBoolean("sync_charging_only", false)) }
    var statusTick by remember { mutableStateOf(0) }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        onLog(if (granted) "Notifications allowed" else "Notifications denied — background service still runs, alerts hidden")
    }

    fun save(key: String, value: Any) {
        prefs.edit().apply {
            when (value) {
                is Boolean -> putBoolean(key, value)
                is Int -> putInt(key, value)
                is Long -> putLong(key, value)
                is String -> putString(key, value)
            }
        }.apply()
    }

    fun restartServiceIfRunning() {
        if (bgEnabled) BandSyncService.start(activity)
    }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxSize()) {
        item {
            Section("Appearance")
            AppCard {
                Text("Theme", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.height(8.dp))
                ChoiceChipsRow(
                    options = listOf(
                        ThemeMode.SYSTEM.ordinal to "System",
                        ThemeMode.LIGHT.ordinal to "Light",
                        ThemeMode.DARK.ordinal to "Dark"
                    ),
                    selected = themeMode.ordinal
                ) { onThemeModeChange(ThemeMode.values()[it]) }
                Spacer(Modifier.height(6.dp))
                Text(
                    "Material 3 palette — teal accent, sky/violet sleep colours. " +
                        "System follows your phone's dark-mode setting.",
                    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            Section("Band settings — Mi Band 4")
            AppCard {
                Text(
                    if (bandReady) "Connected — changes are written to the band immediately."
                    else "Not connected — connect in the Connect tab first, then change settings here.",
                    fontSize = 12.sp,
                    color = if (bandReady) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Text("Heart-rate interval", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.height(6.dp))
                ChoiceChipsRow(
                    options = listOf(1 to "1m", 5 to "5m", 10 to "10m", 30 to "30m"),
                    selected = hrInterval
                ) { v ->
                    hrInterval = v
                    save("band_hr_interval", v)
                    manager?.setHrInterval(v)
                }
                Text(
                    "1 min gives the densest HR series for TimesFM and sleep staging (small battery cost).",
                    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
                SettingSwitchRow(
                    "Assisted sleep monitoring",
                    "Band raises HR sampling while you sleep (needs 1m interval ideally).",
                    assistedSleep
                ) { on ->
                    assistedSleep = on
                    save("band_assisted_sleep", on)
                    manager?.setAssistedSleep(on)
                }
                SettingSwitchRow(
                    "Activity detection (HR during workouts)",
                    "Continuous HR during detected workouts.",
                    activityDetection
                ) { on ->
                    activityDetection = on
                    save("band_activity_detection", on)
                    manager?.setActivityDetection(on)
                }
                SettingSwitchRow(
                    "High heart-rate alert",
                    "Band vibrates when HR stays above the threshold while inactive.",
                    hrAlertOn
                ) { on ->
                    hrAlertOn = on
                    save("band_hr_alert_enabled", on)
                    manager?.setHrAlert(on, hrAlertBpm)
                }
                if (hrAlertOn) {
                    Spacer(Modifier.height(4.dp))
                    ChoiceChipsRow(
                        options = listOf(120 to "120 bpm", 140 to "140 bpm", 160 to "160 bpm"),
                        selected = hrAlertBpm
                    ) { v ->
                        hrAlertBpm = v
                        save("band_hr_alert_bpm", v)
                        manager?.setHrAlert(true, v)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text("Inactivity reminder (on band)", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.height(6.dp))
                SettingSwitchRow(
                    "Enable idle alert",
                    "Band vibrates after the threshold while still (active 09:00–21:00).",
                    inactivityOn
                ) { on ->
                    inactivityOn = on
                    save("band_inactivity_enabled", on)
                    manager?.setInactivity(on, inactivityMin)
                }
                if (inactivityOn) {
                    ChoiceChipsRow(
                        options = listOf(45 to "45m", 60 to "1h", 90 to "90m", 120 to "2h"),
                        selected = inactivityMin
                    ) { v ->
                        inactivityMin = v
                        save("band_inactivity_threshold", v)
                        manager?.setInactivity(true, v)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text("Wrist raise to wake", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.height(6.dp))
                ChoiceChipsRow(
                    options = listOf(0 to "Off", 1 to "On", 2 to "8–22h"),
                    selected = when (wristMode.uppercase()) { "OFF" -> 0; "SCHEDULED" -> 2; else -> 1 }
                ) { v ->
                    wristMode = when (v) { 0 -> "OFF"; 2 -> "SCHEDULED"; else -> "ON" }
                    save("band_wrist_mode", wristMode)
                    manager?.setWristRaise(wristMode, sensitive = wristSensitive)
                }
                SettingSwitchRow(
                    "Sensitive wrist raise",
                    "Detects smaller wrist movements.",
                    wristSensitive
                ) { on ->
                    wristSensitive = on
                    save("band_wrist_sensitive", on)
                    manager?.setWristRaise(wristMode, sensitive = on)
                }
                Spacer(Modifier.height(10.dp))
                Text("Night mode (dim display)", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.height(6.dp))
                ChoiceChipsRow(
                    options = listOf(0 to "Off", 1 to "Sunset", 2 to "22–7h"),
                    selected = when (nightMode.uppercase()) { "SUNSET" -> 1; "SCHEDULED" -> 2; else -> 0 }
                ) { v ->
                    nightMode = when (v) { 1 -> "SUNSET"; 2 -> "SCHEDULED"; else -> "OFF" }
                    save("band_night_mode", nightMode)
                    manager?.setNightMode(nightMode)
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { manager?.findBand() },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier.weight(1f)
                    ) { Text("Find band", fontSize = 13.sp) }
                    OutlinedButton(
                        onClick = { manager?.setBandStepGoal(stepGoal) },
                        modifier = Modifier.weight(1f)
                    ) { Text("Sync goal $stepGoal", fontSize = 12.sp) }
                }
            }
        }

        item {
            Section("Background service")
            AppCard {
                // statusTick read forces recomposition on Refresh tap
                val tick = statusTick
                Text(
                    if (BandServiceState.running) "Running" else "Stopped",
                    fontSize = 16.sp, fontWeight = FontWeight.Bold,
                    color = if (BandServiceState.running) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text("Status: ${BandServiceState.statusText}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                BandServiceState.lastSyncMs.takeIf { it > 0 }?.let { last ->
                    Text("Last background sync: ${fmtTime(last)} · tick $tick", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                prefs.getLong("last_bg_sync_ms", 0).takeIf { it > 0 }?.let { last ->
                    Text("Saved last sync: ${fmtTime(last)}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(8.dp))
                SettingSwitchRow(
                    "Run in background",
                    "Foreground service keeps the band connected and syncs with the screen off. " +
                        "Needs a visible notification (normal for health companions).",
                    bgEnabled
                ) { on ->
                    bgEnabled = on
                    save("bg_enabled", on)
                    if (on) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS) !=
                            PackageManager.PERMISSION_GRANTED
                        ) {
                            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        try {
                            BandSyncService.start(activity)
                            onLog("Background service started")
                        } catch (e: Exception) {
                            onLog("Could not start background service: ${e.message}")
                        }
                    } else {
                        BandSyncService.stop(activity)
                        onLog("Background service stopped")
                    }
                    statusTick++
                }
                OutlinedButton(onClick = { statusTick++ }, modifier = Modifier.fillMaxWidth()) {
                    Text("Refresh status")
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "While the background service owns the BLE connection, in-app Scan/Connect may conflict. " +
                        "Connect once in the Connect tab first (the service reuses that band + auth key), then enable this.",
                    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            Section("Sync schedule")
            AppCard {
                Text("Sync every", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.height(6.dp))
                ChoiceChipsRow(
                    options = listOf(15 to "15m", 30 to "30m", 60 to "1h", 180 to "3h"),
                    selected = intervalMin
                ) { v ->
                    intervalMin = v
                    save("sync_interval_min", v)
                    restartServiceIfRunning()
                    onLog("Background sync interval set to ${v}m")
                }
                Spacer(Modifier.height(12.dp))
                Text("How much history to fetch", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.height(6.dp))
                ChoiceChipsRow(
                    options = listOf(1 to "1 day", 7 to "7 days", 30 to "30 days"),
                    selected = syncDays
                ) { v ->
                    syncDays = v
                    save("sync_days", v)
                    onLog("Background sync range set to ${v}d")
                }
                Spacer(Modifier.height(4.dp))
                SettingSwitchRow(
                    "Sync only while charging",
                    "Skips background syncs unless the phone is plugged in (saves battery).",
                    chargingOnly
                ) { on ->
                    chargingOnly = on
                    save("sync_charging_only", on)
                }
            }
        }

        item {
            Section("Automation after each background sync")
            AppCard {
                SettingSwitchRow(
                    "Run TimesFM steps forecast",
                    "Needs 512 buckets (~5.3 days) of synced data; runs silently on-device.",
                    autoSteps
                ) { on ->
                    autoSteps = on
                    save("auto_run_steps", on)
                }
                SettingSwitchRow(
                    "Run TimesFM HR + sleep forecast",
                    "Predicts evening HR, then tonight's bedtime/wake/total/deep/light sleep.",
                    autoHr
                ) { on ->
                    autoHr = on
                    save("auto_run_hr", on)
                }
            }
        }

        item {
            Section("Notifications")
            AppCard {
                SettingSwitchRow("Sync complete", "Notify after each background sync.", notifySync) { on ->
                    notifySync = on; save("notify_sync", on)
                }
                SettingSwitchRow("Forecast ready", "Notify with steps/sleep forecast results.", notifyForecast) { on ->
                    notifyForecast = on; save("notify_forecast", on)
                }
                SettingSwitchRow("Send forecast to band screen", "After each background sync, push the sleep forecast text to the band.", sendForecastToBand) { on ->
                    sendForecastToBand = on; save("band_send_forecast", on)
                }
                SettingSwitchRow("Sedentary reminders", "Warn when you've been still too long.", notifySedentary) { on ->
                    notifySedentary = on; save("notify_sedentary", on)
                }
                Spacer(Modifier.height(4.dp))
                Text("Remind after", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.height(6.dp))
                ChoiceChipsRow(
                    options = listOf(30 to "30m", 45 to "45m", 60 to "1h", 90 to "90m"),
                    selected = sedentaryMin
                ) { v ->
                    sedentaryMin = v
                    save("sedentary_threshold_min", v)
                }
                SettingSwitchRow("Low band battery", "Notify at ≤20% battery.", notifyLowBatt) { on ->
                    notifyLowBatt = on; save("notify_low_battery", on)
                }
            }
        }

        item {
            Section("Battery optimisation (important)")
            AppCard {
                Text(
                    "Motorola/Android may kill background apps to save battery. Exempt Band Forecast " +
                        "from battery optimisation so background syncs are not deferred for hours.",
                    fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = {
                        try {
                            activity.startActivity(
                                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                            )
                        } catch (e: Exception) {
                            try {
                                activity.startActivity(
                                    Intent(
                                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        Uri.parse("package:" + activity.packageName)
                                    )
                                )
                            } catch (_: Exception) {
                                onLog("Could not open battery settings")
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Open battery optimisation settings") }
                Spacer(Modifier.height(6.dp))
                Text(
                    "Choose Band Forecast → Don't optimise / Unrestricted. Also keep the \"Run in background\" " +
                        "toggle above ON — the service restarts after reboot if left enabled.",
                    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

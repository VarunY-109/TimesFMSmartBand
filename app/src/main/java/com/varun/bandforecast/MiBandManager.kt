package com.varun.bandforecast

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.varun.bandforecast.HuamiProtocol.ACTIVITY_SAMPLE_SIZE
import com.varun.bandforecast.HuamiProtocol.AUTH_FAIL
import com.varun.bandforecast.HuamiProtocol.AUTH_REQUEST_RANDOM
import com.varun.bandforecast.HuamiProtocol.AUTH_RESPONSE
import com.varun.bandforecast.HuamiProtocol.AUTH_SEND_ENCRYPTED
import com.varun.bandforecast.HuamiProtocol.AUTH_SEND_KEY
import com.varun.bandforecast.HuamiProtocol.AUTH_SUCCESS
import com.varun.bandforecast.HuamiProtocol.CCCD
import com.varun.bandforecast.HuamiProtocol.CHAR_ACTIVITY_CONTROL
import com.varun.bandforecast.HuamiProtocol.CHAR_ACTIVITY_DATA
import com.varun.bandforecast.HuamiProtocol.CHAR_AUTH
import com.varun.bandforecast.HuamiProtocol.CHAR_ALERT_LEVEL
import com.varun.bandforecast.HuamiProtocol.CHAR_BATTERY
import com.varun.bandforecast.HuamiProtocol.CHAR_CHUNKED
import com.varun.bandforecast.HuamiProtocol.CHAR_CONFIG
import com.varun.bandforecast.HuamiProtocol.CHAR_HR_CONTROL
import com.varun.bandforecast.HuamiProtocol.CHAR_REALTIME_STEPS
import com.varun.bandforecast.HuamiProtocol.CHAR_USER_SETTINGS
import com.varun.bandforecast.HuamiProtocol.CMD_ACK_DATA
import com.varun.bandforecast.HuamiProtocol.CMD_FETCH_DATA
import com.varun.bandforecast.HuamiProtocol.CMD_START_DATE
import com.varun.bandforecast.HuamiProtocol.RESPONSE
import com.varun.bandforecast.HuamiProtocol.SUCCESS
import com.varun.bandforecast.HuamiProtocol.aesEncryptEcb
import com.varun.bandforecast.HuamiProtocol.activityDetectionCommand
import com.varun.bandforecast.HuamiProtocol.bandMessageChunks
import com.varun.bandforecast.HuamiProtocol.encryptedRandomCommand
import com.varun.bandforecast.HuamiProtocol.findBandCommand
import com.varun.bandforecast.HuamiProtocol.hrAlertCommand
import com.varun.bandforecast.HuamiProtocol.hrIntervalCommand
import com.varun.bandforecast.HuamiProtocol.hrSleepSupportCommand
import com.varun.bandforecast.HuamiProtocol.inactivityCommand
import com.varun.bandforecast.HuamiProtocol.nightModeCommand
import com.varun.bandforecast.HuamiProtocol.stepGoalCommand
import com.varun.bandforecast.HuamiProtocol.wristRaiseCommand
import com.varun.bandforecast.HuamiProtocol.wristRaiseSensitivityCommand
import com.varun.bandforecast.HuamiProtocol.hex
import com.varun.bandforecast.HuamiProtocol.keyCommand
import com.varun.bandforecast.HuamiProtocol.parseActivitySamples
import com.varun.bandforecast.HuamiProtocol.parseHexKey
import com.varun.bandforecast.HuamiProtocol.parseStartDateResponse
import com.varun.bandforecast.HuamiProtocol.requestRandomCommand
import com.varun.bandforecast.HuamiProtocol.startActivityCommand
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.GregorianCalendar
import java.util.Locale
import java.util.UUID

/**
 * Minimal Mi Band 4 BLE client (Phase 1):
 *  - scan + connect
 *  - Mi Band 4 auth handshake (AES-128-ECB challenge/response)
 *  - read battery + realtime steps
 *  - fetch per-minute activity samples since N days back and store them in [SampleStore]
 */
class MiBandManager(
    private val context: Context,
    private val store: SampleStore,
    private val listener: Listener
) {

    interface Listener {
        fun onLog(line: String)
        fun onDevices(devices: List<ScannedBand>)
        fun onState(state: State, detail: String)
        fun onBattery(percent: Int, charging: Boolean)
        fun onRealtimeSteps(steps: Int)
        fun onSyncProgress(received: Int, total: Int)
        fun onSyncFinished(parsedSamples: Int)

        /** Called (on main thread) when a band setting command / band message is sent. */
        fun onCommandStatus(message: String) {}
    }

    enum class State { IDLE, SCANNING, CONNECTING, DISCOVERING, AUTHENTICATING, READY, SYNCING, ERROR }

    data class ScannedBand(val address: String, val name: String, val rssi: Int)

    private val main = Handler(Looper.getMainLooper())
    private val adapter: BluetoothAdapter? =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    @Volatile
    private var state: State = State.IDLE

    private var gatt: BluetoothGatt? = null
    private var authKey: ByteArray? = null
    private var scanCallback: ScanCallback? = null
    private val seen = LinkedHashMap<String, ScannedBand>()

    private var charAuth: BluetoothGattCharacteristic? = null
    private var charControl: BluetoothGattCharacteristic? = null
    private var charData: BluetoothGattCharacteristic? = null
    private var charBattery: BluetoothGattCharacteristic? = null
    private var charSteps: BluetoothGattCharacteristic? = null
    private var charHrControl: BluetoothGattCharacteristic? = null
    private var charConfig: BluetoothGattCharacteristic? = null
    private var charUserSettings: BluetoothGattCharacteristic? = null
    private var charAlertLevel: BluetoothGattCharacteristic? = null
    private var charChunked: BluetoothGattCharacteristic? = null

    // Serialized GATT write queue (Android allows one outstanding GATT operation at a time)
    private val writeQueue = ArrayDeque<Pair<BluetoothGattCharacteristic, ByteArray>>()
    private var writing = false

    // Activity sync state
    private var syncing = false
    private var syncValid = true
    private var counterErrorLogged = false
    private var expectedBytes = 0L
    private var syncStartMs = 0L
    private var packetCounter = -1
    private val buffer = ByteArrayOutputStream()
    private var lastParsedCount = 0

    // Read pipeline
    private var pendingRead: UUID? = null

    // ---------------------------------------------------------------------------------------------
    // Public API
    // ---------------------------------------------------------------------------------------------

    @SuppressLint("MissingPermission")
    fun startScan() {
        val a = adapter
        if (a == null) {
            fail("No Bluetooth adapter")
            return
        }
        if (!a.isEnabled) {
            fail("Bluetooth is turned off")
            return
        }
        stopScan()
        synchronized(seen) { seen.clear() }
        main.post { listener.onDevices(emptyList()) }
        val scanner = a.bluetoothLeScanner
        if (scanner == null) {
            fail("BLE scanner unavailable")
            return
        }
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val dev = result.device ?: return
                val name = try {
                    dev.name ?: result.scanRecord?.deviceName
                } catch (e: SecurityException) {
                    null
                }
                if (name.isNullOrBlank()) return
                if (!name.contains("Mi", ignoreCase = true) && !name.contains("Band", ignoreCase = true)) return
                val snapshot: List<ScannedBand>
                synchronized(seen) {
                    seen[dev.address] = ScannedBand(dev.address, name, result.rssi)
                    snapshot = seen.values.toList()
                }
                main.post { listener.onDevices(snapshot) }
            }

            override fun onScanFailed(errorCode: Int) {
                log("Scan failed (code $errorCode)")
                setState(State.ERROR, "Scan failed ($errorCode)")
            }
        }
        scanCallback = cb
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        try {
            scanner.startScan(null, settings, cb)
            setState(State.SCANNING, "Scanning…")
            log("Scanning for BLE devices…")
            main.postDelayed({
                if (scanCallback === cb) {
                    stopScan()
                    if (state == State.SCANNING) {
                        val found = synchronized(seen) { seen.isEmpty() }
                        if (found) log("Scan finished — no devices found")
                        setState(State.IDLE, if (found) "Scan finished — no devices found" else "Scan finished")
                    }
                }
            }, 15_000)
        } catch (e: SecurityException) {
            fail("Bluetooth permission missing")
        }
    }

    @SuppressLint("MissingPermission")
    fun stopScan() {
        val cb = scanCallback ?: return
        scanCallback = null
        try {
            adapter?.bluetoothLeScanner?.stopScan(cb)
        } catch (_: Exception) {
        }
    }

    @SuppressLint("MissingPermission")
    fun connect(address: String, keyHex: String) {
        val key = parseHexKey(keyHex)
        if (key == null) {
            fail("Auth key must be 32 hex characters (16 bytes), optionally prefixed with 0x")
            return
        }
        val a = adapter ?: return
        val device: BluetoothDevice = try {
            a.getRemoteDevice(address)
        } catch (e: IllegalArgumentException) {
            fail("Invalid device address")
            return
        }
        stopScan()
        authKey = key
        closeGatt()
        resetSession()
        setState(State.CONNECTING, "Connecting…")
        log("Connecting to $address…")
        try {
            gatt = device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
        } catch (e: SecurityException) {
            fail("Bluetooth permission missing")
            return
        }
        if (gatt == null) fail("connectGatt() failed")
    }

    @SuppressLint("MissingPermission")
    fun disconnect() {
        stopScan()
        val g = gatt
        gatt = null
        syncing = false
        if (g != null) {
            try {
                g.disconnect()
            } catch (_: Exception) {
            }
            try {
                g.close()
            } catch (_: Exception) {
            }
        }
        setState(State.IDLE, "Disconnected")
    }

    @SuppressLint("MissingPermission")
    fun syncActivity(daysBack: Int = 7) {
        if (state != State.READY) {
            log("Connect to the band first")
            return
        }
        if (syncing) return
        val from = GregorianCalendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, -daysBack)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        syncing = true
        syncValid = true
        counterErrorLogged = false
        expectedBytes = 0L
        syncStartMs = 0L
        packetCounter = -1
        buffer.reset()
        lastParsedCount = 0
        setState(State.SYNCING, "Syncing since ${fmt(from.timeInMillis)}")
        log("Requesting activity since ${fmt(from.timeInMillis)}")
        writeChar(charControl, startActivityCommand(from))
    }

    // ---------------------------------------------------------------------------------------------
    // Band settings & band-screen messages (all are GATT writes, serialized by the write queue)
    // ---------------------------------------------------------------------------------------------

    private fun readyForCommand(): Boolean {
        if (state != State.READY && state != State.SYNCING) {
            commandStatus("Connect to the band first")
            return false
        }
        return true
    }

    private fun commandStatus(msg: String) {
        log("Settings: $msg")
        main.post { listener.onCommandStatus(msg) }
    }

    /** HR detection interval in minutes (1 / 5 / 10 / 30). */
    fun setHrInterval(minutes: Int) {
        if (!readyForCommand()) return
        val ch = charHrControl
        if (ch == null) { commandStatus("HR control point not found on this band"); return }
        writeChar(ch, hrIntervalCommand(minutes))
        commandStatus("HR interval set to ${minutes}m — takes effect on band")
    }

    /** "Assisted sleep monitoring" — raises HR sampling while asleep. */
    fun setAssistedSleep(enable: Boolean) {
        if (!readyForCommand()) return
        val ch = charHrControl
        if (ch == null) { commandStatus("HR control point not found on this band"); return }
        writeChar(ch, hrSleepSupportCommand(enable))
        commandStatus("Assisted sleep monitoring ${if (enable) "ON" else "OFF"}")
    }

    /** Continuous HR during workouts (activity detection). */
    fun setActivityDetection(enable: Boolean) {
        if (!readyForCommand()) return
        val ch = charConfig
        if (ch == null) { commandStatus("Config characteristic not found on this band"); return }
        writeChar(ch, activityDetectionCommand(enable))
        commandStatus("Activity detection ${if (enable) "ON" else "OFF"}")
    }

    /** High heart-rate alert with threshold in bpm. */
    fun setHrAlert(enable: Boolean, thresholdBpm: Int) {
        if (!readyForCommand()) return
        val ch = charConfig
        if (ch == null) { commandStatus("Config characteristic not found on this band"); return }
        writeChar(ch, hrAlertCommand(enable, thresholdBpm))
        commandStatus("High-HR alert ${if (enable) "ON at $thresholdBpm bpm" else "OFF"}")
    }

    /** Sync the app's daily step goal to the band. */
    fun setBandStepGoal(goal: Int) {
        if (!readyForCommand()) return
        val ch = charUserSettings
        if (ch == null) { commandStatus("User settings characteristic not found on this band"); return }
        writeChar(ch, stepGoalCommand(goal))
        commandStatus("Step goal $goal sent to band")
    }

    /** Makes the band vibrate (find band). */
    fun findBand() {
        if (!readyForCommand()) return
        val ch = charAlertLevel
        if (ch == null) { commandStatus("Alert level characteristic not found on this band"); return }
        writeChar(ch, findBandCommand())
        commandStatus("Find band: vibrating")
    }

    /** Wrist-raise to wake: mode OFF / ON / SCHEDULED (+ optional sensitivity). */
    fun setWristRaise(mode: String, startHour: Int = 8, startMinute: Int = 0, endHour: Int = 22, endMinute: Int = 0, sensitive: Boolean? = null) {
        if (!readyForCommand()) return
        val ch = charConfig
        if (ch == null) { commandStatus("Config characteristic not found on this band"); return }
        writeChar(ch, wristRaiseCommand(mode, startHour, startMinute, endHour, endMinute))
        if (sensitive != null) writeChar(ch, wristRaiseSensitivityCommand(sensitive))
        commandStatus("Wrist raise → ${mode.lowercase()}" + (sensitive?.let { if (it) " (sensitive)" else " (normal)" } ?: ""))
    }

    /** Night mode: OFF / SUNSET / SCHEDULED (+ start/end). */
    fun setNightMode(mode: String, startHour: Int = 22, startMinute: Int = 0, endHour: Int = 7, endMinute: Int = 0) {
        if (!readyForCommand()) return
        val ch = charConfig
        if (ch == null) { commandStatus("Config characteristic not found on this band"); return }
        writeChar(ch, nightModeCommand(mode, startHour, startMinute, endHour, endMinute))
        commandStatus("Night mode → ${mode.lowercase()}")
    }

    /** On-band inactivity (idle) reminder. */
    fun setInactivity(enabled: Boolean, thresholdMin: Int, startHour: Int = 9, startMinute: Int = 0, endHour: Int = 21, endMinute: Int = 0) {
        if (!readyForCommand()) return
        val ch = charConfig
        if (ch == null) { commandStatus("Config characteristic not found on this band"); return }
        writeChar(ch, inactivityCommand(enabled, thresholdMin, startHour, startMinute, endHour, endMinute))
        commandStatus("Idle reminder ${if (enabled) "ON (${thresholdMin}m, ${startHour}:00–${endHour}:00)" else "OFF"}")
    }

    /** Shows a text alert on the band screen (chunked new-alert, MB4 format). */
    fun sendBandMessage(text: String) {
        if (!readyForCommand()) return
        val ch = charChunked
        if (ch == null) { commandStatus("Chunked transfer characteristic not found on this band"); return }
        bandMessageChunks(text).forEach { writeChar(ch, it) }
        commandStatus("Sent to band screen: ${text.take(48)}")
    }

    // ---------------------------------------------------------------------------------------------
    // Internal state helpers
    // ---------------------------------------------------------------------------------------------

    private fun log(msg: String) {
        main.post { listener.onLog(msg) }
    }

    private fun setState(s: State, detail: String = "") {
        state = s
        main.post { listener.onState(s, detail) }
    }

    private fun fail(msg: String) {
        log("✗ $msg")
        setState(State.ERROR, msg)
    }

    private fun resetSession() {
        charAuth = null
        charControl = null
        charData = null
        charBattery = null
        charSteps = null
        charHrControl = null
        charConfig = null
        charUserSettings = null
        charAlertLevel = null
        charChunked = null
        writing = false
        writeQueue.clear()
        syncing = false
        pendingRead = null
        buffer.reset()
        packetCounter = -1
        expectedBytes = 0L
    }

    @SuppressLint("MissingPermission")
    private fun closeGatt() {
        val g = gatt
        gatt = null
        if (g != null) {
            try {
                g.disconnect()
            } catch (_: Exception) {
            }
            try {
                g.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun uuidShort(u: UUID): String = when (u) {
        CHAR_AUTH -> "AUTH"
        CHAR_ACTIVITY_CONTROL -> "ACTIVITY_CONTROL"
        CHAR_ACTIVITY_DATA -> "ACTIVITY_DATA"
        CHAR_BATTERY -> "BATTERY"
        CHAR_REALTIME_STEPS -> "STEPS"
        CHAR_HR_CONTROL -> "HR_CONTROL"
        CHAR_CONFIG -> "CONFIG"
        CHAR_USER_SETTINGS -> "USER_SETTINGS"
        CHAR_ALERT_LEVEL -> "ALERT_LEVEL"
        CHAR_CHUNKED -> "CHUNKED"
        else -> u.toString().substring(0, 8)
    }

    private fun fmt(ms: Long): String = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(ms))

    @SuppressLint("MissingPermission")
    private fun enableNotify(ch: BluetoothGattCharacteristic, enable: Boolean) {
        val g = gatt ?: return
        g.setCharacteristicNotification(ch, enable)
        val cccd = ch.getDescriptor(CCCD)
        if (cccd == null) {
            log("No CCCD descriptor on ${uuidShort(ch.uuid)}")
            return
        }
        @Suppress("DEPRECATION")
        cccd.value = if (enable) {
            BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        } else {
            BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE
        }
        try {
            g.writeDescriptor(cccd)
        } catch (e: SecurityException) {
            log("Permission error enabling notifications: ${e.message}")
        }
    }

    @SuppressLint("MissingPermission")
    private fun writeChar(ch: BluetoothGattCharacteristic?, value: ByteArray) {
        if (ch == null) {
            log("Characteristic missing for write")
            return
        }
        log("→ ${uuidShort(ch.uuid)} ${hex(value)}")
        writeQueue.add(ch to value)
        if (!writing) writeNext()
    }

    /** Writes the next queued chunk; onCharacteristicWrite triggers the following one. */
    @SuppressLint("MissingPermission")
    private fun writeNext() {
        val g = gatt ?: run { writing = false; return }
        val next = writeQueue.removeFirstOrNull() ?: run { writing = false; return }
        val (ch, value) = next
        writing = true
        try {
            @Suppress("DEPRECATION")
            ch.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            @Suppress("DEPRECATION")
            ch.value = value
            @Suppress("DEPRECATION")
            val ok = g.writeCharacteristic(ch)
            if (!ok) {
                log("writeCharacteristic returned false on ${uuidShort(ch.uuid)}")
                writing = false
                if (writeQueue.isNotEmpty()) writeNext()
            }
        } catch (e: SecurityException) {
            log("Permission error writing: ${e.message}")
            writing = false
        }
    }

    // ---------------------------------------------------------------------------------------------
    // GATT callback
    // ---------------------------------------------------------------------------------------------

    private val gattCallback = object : BluetoothGattCallback() {

        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (g !== gatt) return
            log("Connection state: status=$status newState=$newState")
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                setState(State.DISCOVERING, "Discovering services…")
                try {
                    g.discoverServices()
                } catch (e: SecurityException) {
                    fail("Bluetooth permission missing")
                }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                val wasSyncing = syncing
                syncing = false
                g.close()
                if (gatt === g) gatt = null
                if (wasSyncing) {
                    main.post { listener.onSyncFinished(0) }
                    setState(State.ERROR, "Disconnected during sync")
                } else {
                    setState(State.IDLE, "Disconnected (status=$status)")
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (g !== gatt) return
            if (status != BluetoothGatt.GATT_SUCCESS) {
                fail("Service discovery failed (status=$status)")
                return
            }
            val all = g.services.flatMap { s -> s.characteristics }
            charAuth = all.firstOrNull { it.uuid == CHAR_AUTH }
            charControl = all.firstOrNull { it.uuid == CHAR_ACTIVITY_CONTROL }
            charData = all.firstOrNull { it.uuid == CHAR_ACTIVITY_DATA }
            charBattery = all.firstOrNull { it.uuid == CHAR_BATTERY }
            charSteps = all.firstOrNull { it.uuid == CHAR_REALTIME_STEPS }
            charHrControl = all.firstOrNull { it.uuid == CHAR_HR_CONTROL }
            charConfig = all.firstOrNull { it.uuid == CHAR_CONFIG }
            charUserSettings = all.firstOrNull { it.uuid == CHAR_USER_SETTINGS }
            charAlertLevel = all.firstOrNull { it.uuid == CHAR_ALERT_LEVEL }
            charChunked = all.firstOrNull { it.uuid == CHAR_CHUNKED }
            log(
                "Services discovered: auth=${charAuth != null} control=${charControl != null} " +
                    "data=${charData != null} battery=${charBattery != null} steps=${charSteps != null} " +
                    "hrControl=${charHrControl != null} config=${charConfig != null} " +
                    "userSettings=${charUserSettings != null} alertLevel=${charAlertLevel != null} chunked=${charChunked != null}"
            )
            val auth = charAuth
            if (auth == null) {
                fail("AUTH characteristic not found — is this a Mi Band 4?")
                return
            }
            setState(State.AUTHENTICATING, "Authenticating…")
            enableNotify(auth, true)
        }

        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (g !== gatt) return
            val chUuid = descriptor.characteristic.uuid
            log("Descriptor write → ${uuidShort(chUuid)} (status=$status)")
            if (status != BluetoothGatt.GATT_SUCCESS) {
                fail("Enabling notifications failed on ${uuidShort(chUuid)}")
                return
            }
            when (chUuid) {
                CHAR_AUTH -> sendKey()
                CHAR_ACTIVITY_CONTROL -> charData?.let { enableNotify(it, true) }
                CHAR_ACTIVITY_DATA -> onReady()
            }
        }

        @Deprecated("Deprecated in Java")
        override fun onCharacteristicRead(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            if (g !== gatt) return
            @Suppress("DEPRECATION")
            val v = if (status == BluetoothGatt.GATT_SUCCESS) characteristic.value else null
            handleRead(characteristic.uuid, v)
        }

        override fun onCharacteristicRead(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
            if (g !== gatt) return
            handleRead(characteristic.uuid, if (status == BluetoothGatt.GATT_SUCCESS) value else null)
        }

        @Deprecated("Deprecated in Java")
        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            if (g !== gatt) return
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                @Suppress("DEPRECATION")
                handleNotification(characteristic.uuid, characteristic.value ?: ByteArray(0))
            }
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            if (g !== gatt) return
            handleNotification(characteristic.uuid, value)
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            if (g !== gatt) return
            if (status != BluetoothGatt.GATT_SUCCESS) {
                log("Write failed on ${uuidShort(characteristic.uuid)} (status=$status)")
            }
            writing = false
            if (writeQueue.isNotEmpty()) writeNext()
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Auth handshake
    // ---------------------------------------------------------------------------------------------

    private fun sendKey() {
        val key = authKey ?: return
        log("Sending auth key…")
        writeChar(charAuth, keyCommand(key))
    }

    private fun handleAuth(value: ByteArray) {
        val key = authKey ?: return
        log("← AUTH ${hex(value)}")
        if (value.size < 3 || (value[0].toInt() and 0xFF) != AUTH_RESPONSE) return
        val rawCmd = value[1].toInt() and 0xFF
        val cmd = rawCmd and 0x0F
        val status = value[2].toInt() and 0xFF

        when {
            rawCmd == AUTH_SEND_KEY && status == AUTH_SUCCESS -> {
                log("Key accepted; requesting challenge")
                writeChar(charAuth, requestRandomCommand())
            }

            cmd == AUTH_REQUEST_RANDOM && status == AUTH_SUCCESS -> {
                if (value.size < 19) {
                    fail("Auth challenge frame too short")
                    return
                }
                val challenge = value.copyOfRange(3, 19)
                val encrypted = try {
                    aesEncryptEcb(key, challenge)
                } catch (e: Exception) {
                    fail("AES error: ${e.message}")
                    return
                }
                log("Sending encrypted challenge")
                writeChar(charAuth, encryptedRandomCommand(encrypted))
            }

            cmd == AUTH_SEND_ENCRYPTED && status == AUTH_SUCCESS -> {
                log("Authenticated ✓")
                val ctl = charControl
                if (ctl == null) {
                    fail("Activity control characteristic missing")
                    return
                }
                enableNotify(ctl, true)
            }

            status == AUTH_FAIL -> fail("Authentication failed — wrong auth key?")
            else -> log("Unhandled auth frame ${hex(value)}")
        }
    }

    private fun onReady() {
        if (state == State.READY || state == State.SYNCING) return
        log("Notifications enabled — ready")
        setState(State.READY, "Ready")
        readNext(CHAR_BATTERY)
    }

    // ---------------------------------------------------------------------------------------------
    // Info reads (battery -> steps)
    // ---------------------------------------------------------------------------------------------

    @SuppressLint("MissingPermission")
    private fun readNext(uuid: UUID) {
        val g = gatt ?: return
        val ch = when (uuid) {
            CHAR_BATTERY -> charBattery
            CHAR_REALTIME_STEPS -> charSteps
            else -> null
        }
        if (ch == null) {
            if (uuid == CHAR_BATTERY) readNext(CHAR_REALTIME_STEPS)
            return
        }
        pendingRead = uuid
        try {
            g.readCharacteristic(ch)
        } catch (e: SecurityException) {
            pendingRead = null
            log("Permission error reading ${uuidShort(uuid)}")
        }
    }

    private fun handleRead(uuid: UUID, value: ByteArray?) {
        if (pendingRead != uuid) return
        pendingRead = null
        log("← ${uuidShort(uuid)} ${if (value != null) hex(value) else "error"}")
        when (uuid) {
            CHAR_BATTERY -> {
                if (value != null && value.size >= 3) {
                    val percent = value[1].toInt() and 0xFF
                    val charging = (value[2].toInt() and 0xFF) == 1
                    main.post { listener.onBattery(percent, charging) }
                }
                readNext(CHAR_REALTIME_STEPS)
            }

            CHAR_REALTIME_STEPS -> {
                if (value != null && value.size >= 3) {
                    val steps = (value[1].toInt() and 0xFF) or ((value[2].toInt() and 0xFF) shl 8)
                    main.post { listener.onRealtimeSteps(steps) }
                }
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Notifications + activity sync
    // ---------------------------------------------------------------------------------------------

    private fun handleNotification(uuid: UUID, value: ByteArray) {
        when (uuid) {
            CHAR_AUTH -> handleAuth(value)
            CHAR_ACTIVITY_CONTROL -> handleActivityControl(value)
            CHAR_ACTIVITY_DATA -> handleActivityData(value)
            else -> log("← ${uuidShort(uuid)} ${hex(value)}")
        }
    }

    private fun handleActivityControl(value: ByteArray) {
        log("← CONTROL ${hex(value)}")
        if (!syncing) return
        if (value.size < 3 || (value[0].toInt() and 0xFF) != RESPONSE) return
        val cmd = value[1].toInt() and 0xFF
        when (cmd) {
            CMD_START_DATE -> {
                val info = parseStartDateResponse(value)
                if (info == null) {
                    finishSync("Start-date request rejected")
                    return
                }
                expectedBytes = info.expectedBytes
                syncStartMs = info.startEpochMs
                log("Band will send $expectedBytes bytes starting ${fmt(info.startEpochMs)}")
                if (expectedBytes == 0L) {
                    lastParsedCount = 0
                    writeChar(charControl, byteArrayOf(CMD_ACK_DATA.toByte()))
                } else {
                    packetCounter = -1
                    buffer.reset()
                    main.post { listener.onSyncProgress(0, expectedBytes.toInt()) }
                    writeChar(charControl, byteArrayOf(CMD_FETCH_DATA.toByte()))
                }
            }

            CMD_FETCH_DATA -> {
                if ((value[2].toInt() and 0xFF) == SUCCESS) {
                    processSamples()
                    main.post { listener.onSyncProgress(expectedBytes.toInt().coerceAtLeast(0), expectedBytes.toInt().coerceAtLeast(0)) }
                    writeChar(charControl, byteArrayOf(CMD_ACK_DATA.toByte()))
                } else {
                    finishSync("Fetch rejected")
                }
            }

            CMD_ACK_DATA -> finishSync(null)
            else -> log("Unknown control frame ${hex(value)}")
        }
    }

    private fun handleActivityData(value: ByteArray) {
        if (!syncing || value.isEmpty()) return
        val counter = value[0].toInt() and 0xFF
        val expectedCounter = (packetCounter + 1) and 0xFF
        if (counter != expectedCounter && !counterErrorLogged) {
            counterErrorLogged = true
            syncValid = false
            log("Packet counter mismatch: got $counter, expected $expectedCounter")
        }
        packetCounter = counter
        if (value.size > 1) buffer.write(value, 1, value.size - 1)
        if (expectedBytes > 0) {
            val got = buffer.size().coerceAtMost(expectedBytes.toInt())
            main.post { listener.onSyncProgress(got, expectedBytes.toInt()) }
        }
    }

    private fun processSamples() {
        val data = buffer.toByteArray()
        if (!syncValid) {
            log("Warning: transfer had packet counter errors; parsing what was received")
        }
        if (data.isEmpty()) {
            lastParsedCount = 0
            log("No sample bytes received")
            return
        }
        if (data.size % ACTIVITY_SAMPLE_SIZE != 0) {
            log("Unexpected payload size ${data.size} (not a multiple of $ACTIVITY_SAMPLE_SIZE); discarding")
            lastParsedCount = 0
            return
        }
        val samples = parseActivitySamples(data, syncStartMs)
        if (samples.isEmpty()) {
            lastParsedCount = 0
            return
        }
        try {
            store.upsert(samples)
        } catch (e: Exception) {
            log("DB write failed: ${e.message}")
        }
        lastParsedCount = samples.size
        log("Parsed ${samples.size} samples: ${fmt(samples.first().ts)} → ${fmt(samples.last().ts)}")
    }

    private fun finishSync(error: String?) {
        if (!syncing) return
        syncing = false
        main.post { listener.onSyncFinished(lastParsedCount) }
        if (error != null) {
            fail(error)
        } else {
            log("Sync complete ✓ ($lastParsedCount samples parsed)")
            setState(State.READY, "Sync complete")
        }
    }
}

package com.varun.bandforecast

import java.util.Calendar
import java.util.GregorianCalendar
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * Mi Band 4 (Huami) BLE protocol constants and helpers.
 *
 * Auth / activity-fetch flow mirrors Gadgetbridge's HuamiSupport / InitOperation /
 * FetchActivityOperation (MiBand4Support uses authFlags = 0x00, cryptFlags = 0x80).
 */
object HuamiProtocol {

    // Services
    val SERVICE_MIBAND = UUID.fromString("0000fee0-0000-1000-8000-00805f9b34fb")
    val SERVICE_MIBAND2 = UUID.fromString("0000fee1-0000-1000-8000-00805f9b34fb")

    // Characteristics
    val CHAR_AUTH = UUID.fromString("00000009-0000-3512-2118-0009af100700")
    val CHAR_ACTIVITY_CONTROL = UUID.fromString("00000004-0000-3512-2118-0009af100700")
    val CHAR_ACTIVITY_DATA = UUID.fromString("00000005-0000-3512-2118-0009af100700")
    val CHAR_BATTERY = UUID.fromString("00000006-0000-3512-2118-0009af100700")
    val CHAR_REALTIME_STEPS = UUID.fromString("00000007-0000-3512-2118-0009af100700")
    val CHAR_CURRENT_TIME = UUID.fromString("00000002-0000-3512-2118-0009af100700")

    // Settings / notifications characteristics
    val CHAR_HR_CONTROL = UUID.fromString("00002a39-0000-1000-8000-00805f9b34fb")
    val CHAR_CONFIG = UUID.fromString("00000003-0000-3512-2118-0009af100700")
    val CHAR_USER_SETTINGS = UUID.fromString("00000008-0000-3512-2118-0009af100700")
    val CHAR_ALERT_LEVEL = UUID.fromString("00002a06-0000-1000-8000-00805f9b34fb")
    val CHAR_CHUNKED = UUID.fromString("00000020-0000-3512-2118-0009af100700")

    // --- band setting commands (Gadgetbridge HuamiService / MiBand3Service / InitOperation) ---
    const val HR_CMD_SET_INTERVAL: Byte = 0x14
    const val HR_CMD_SLEEP_SUPPORT: Byte = 0x15
    const val CFG_DISPLAY: Byte = 0x06 // ENDPOINT_DISPLAY

    /** HR control point: [0x14, minutes] (1/5/10/30...) */
    fun hrIntervalCommand(minutes: Int): ByteArray = byteArrayOf(HR_CMD_SET_INTERVAL, minutes.toByte())

    /** HR control point: [0x15, 0x00, enable] — "assisted sleep monitoring" */
    fun hrSleepSupportCommand(enable: Boolean): ByteArray =
        byteArrayOf(HR_CMD_SLEEP_SUPPORT, 0x00, if (enable) 0x01 else 0x00)

    /** config: [06, 22, 00, enable] — activity detection (continuous HR during workouts) */
    fun activityDetectionCommand(enable: Boolean): ByteArray =
        byteArrayOf(CFG_DISPLAY, 0x22, 0x00, if (enable) 0x01 else 0x00)

    /** config: [06, 1a, 00, enable, thresholdBpm] — high HR alert */
    fun hrAlertCommand(enable: Boolean, thresholdBpm: Int): ByteArray =
        byteArrayOf(CFG_DISPLAY, 0x1a, 0x00, if (enable) 0x01 else 0x00, thresholdBpm.coerceIn(100, 200).toByte())

    /** user settings: [10 00 00 <goal LE16> 00 00] */
    fun stepGoalCommand(goal: Int): ByteArray =
        byteArrayOf(0x10, 0x00, 0x00, (goal and 0xFF).toByte(), ((goal shr 8) and 0xFF).toByte(), 0x00, 0x00)

    /** alert level char: 0x03 vibrates (find band) */
    fun findBandCommand(): ByteArray = byteArrayOf(0x03)

    /**
     * config wrist-raise: mode OFF/ON/SCHEDULED.
     * ON: [06 05 00 01 00 00 00 00]; OFF: [06 05 00 00];
     * SCHEDULED: [06 05 00 01 startH startM endH endM]
     */
    fun wristRaiseCommand(mode: String, startHour: Int = 8, startMinute: Int = 0, endHour: Int = 22, endMinute: Int = 0): ByteArray =
        when (mode.uppercase()) {
            "OFF" -> byteArrayOf(CFG_DISPLAY, 0x05, 0x00, 0x00)
            "SCHEDULED" -> byteArrayOf(CFG_DISPLAY, 0x05, 0x00, 0x01, startHour.toByte(), startMinute.toByte(), endHour.toByte(), endMinute.toByte())
            else -> byteArrayOf(CFG_DISPLAY, 0x05, 0x00, 0x01, 0x00, 0x00, 0x00, 0x00)
        }

    /** config wrist-raise sensitivity: [06 23 00 00=normal/01=sensitive] */
    fun wristRaiseSensitivityCommand(sensitive: Boolean): ByteArray =
        byteArrayOf(CFG_DISPLAY, 0x23, 0x00, if (sensitive) 0x01 else 0x00)

    /**
     * config night mode (MiBand3Service):
     * OFF [1a 00] · SUNSET [1a 02] · SCHEDULED [1a 01 startH startM endH endM]
     */
    fun nightModeCommand(mode: String, startHour: Int = 22, startMinute: Int = 0, endHour: Int = 7, endMinute: Int = 0): ByteArray =
        when (mode.uppercase()) {
            "SUNSET" -> byteArrayOf(0x1a, 0x02)
            "SCHEDULED" -> byteArrayOf(0x1a, 0x01, startHour.toByte(), startMinute.toByte(), endHour.toByte(), endMinute.toByte())
            else -> byteArrayOf(0x1a, 0x00)
        }

    /**
     * config inactivity (idle) warnings: 12-byte command
     * [08, enable, threshold, 00, startH, startM, endH, endM, 00, 00, 00, 00]
     */
    fun inactivityCommand(enable: Boolean, thresholdMin: Int, startHour: Int = 9, startMinute: Int = 0, endHour: Int = 21, endMinute: Int = 0): ByteArray =
        byteArrayOf(
            0x08,
            if (enable) 0x01 else 0x00,
            thresholdMin.coerceIn(15, 240).toByte(),
            0x00,
            startHour.toByte(), startMinute.toByte(),
            endHour.toByte(), endMinute.toByte(),
            0x00, 0x00, 0x00, 0x00
        )

    /**
     * Builds the MB4 chunked "new alert" command (Gadgetbridge HuamiSupport.onNotification):
     * custom Huami category (-6 = 0xFA), 4-byte extra header (MB4), numAlerts=1, icon,
     * message (UTF-8), then "\0Band Forecast\0" app suffix.
     * Splits into chunks of at most 17 data bytes: [00, flags, count, payload…] where
     * flags 0x80 = last chunk, 0x40 = first/consecutive.
     */
    fun bandMessageChunks(text: String, iconId: Byte = 13): List<ByteArray> {
        val maxLength = 230
        val suffix = "\u0000Band Forecast\u0000".toByteArray(Charsets.UTF_8)
        val prefixLength = 3 + 4 // category + extra header + numAlerts + icon
        val msg = text.toByteArray(Charsets.UTF_8).let { if (it.size > maxLength - prefixLength) it.copyOf(maxLength - prefixLength) else it }
        val command = ByteArray(prefixLength + msg.size + suffix.size)
        var pos = 0
        command[pos++] = (-6).toByte()            // AlertCategory.CustomHuami
        command[pos++] = 0; command[pos++] = 0; command[pos++] = 0; command[pos++] = 0 // MB4 extra header
        command[pos++] = 1                         // numAlerts
        command[pos++] = iconId                    // custom icon
        System.arraycopy(msg, 0, command, pos, msg.size); pos += msg.size
        System.arraycopy(suffix, 0, command, pos, suffix.size)

        val maxChunk = 17
        val chunks = mutableListOf<ByteArray>()
        var offset = 0
        var count = 0
        while (offset < command.size) {
            val remaining = command.size - offset
            val copy = minOf(remaining, maxChunk)
            var flags = 0
            if (remaining <= maxChunk) {
                flags = flags or 0x80
                if (count == 0) flags = flags or 0x40
            } else if (count > 0) {
                flags = flags or 0x40
            }
            val chunk = ByteArray(3 + copy)
            chunk[0] = 0x00
            chunk[1] = flags.toByte()
            chunk[2] = (count and 0xFF).toByte()
            System.arraycopy(command, offset, chunk, 3, copy)
            chunks.add(chunk)
            offset += copy
            count++
        }
        return chunks
    }

    // Client Characteristic Configuration Descriptor (standard)
    val CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    // Auth command bytes
    const val AUTH_SEND_KEY: Int = 0x01
    const val AUTH_REQUEST_RANDOM: Int = 0x02
    const val AUTH_SEND_ENCRYPTED: Int = 0x03
    const val AUTH_RESPONSE: Int = 0x10
    const val AUTH_SUCCESS: Int = 0x01
    const val AUTH_FAIL: Int = 0x04
    const val AUTH_FLAGS: Int = 0x00
    const val CRYPT_FLAGS: Int = 0x80

    // Activity fetch commands
    const val CMD_START_DATE: Int = 0x01
    const val CMD_FETCH_DATA: Int = 0x02
    const val CMD_ACK_DATA: Int = 0x03
    const val FETCH_TYPE_ACTIVITY: Int = 0x01
    const val RESPONSE: Int = 0x10
    const val SUCCESS: Int = 0x01

    /** Bytes per per-minute activity sample on Mi Band 4: kind, intensity, steps, hr. */
    const val ACTIVITY_SAMPLE_SIZE: Int = 4

    data class StartDateInfo(val expectedBytes: Long, val startEpochMs: Long)

    /**
     * Accepts either 32 hex chars or 34 chars with a 0x prefix. Returns 16 raw bytes or null.
     */
    fun parseHexKey(input: String): ByteArray? {
        val s = input.trim().removePrefix("0x").removePrefix("0X").replace(" ", "").replace(":", "")
        if (s.length != 32) return null
        val hex = "0123456789abcdef"
        val lower = s.lowercase()
        if (!lower.all { it in hex }) return null
        return ByteArray(16) { i -> lower.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    }

    fun hex(bytes: ByteArray): String = bytes.joinToString(" ") { String.format("%02X", it) }

    /** [0x01, 0x00] + 16-byte key */
    fun keyCommand(key: ByteArray): ByteArray =
        byteArrayOf(AUTH_SEND_KEY.toByte(), AUTH_FLAGS.toByte()) + key

    /** [0x82, 0x00, 0x02, 0x01, 0x00] — request random challenge with crypt flag set (Mi Band 4) */
    fun requestRandomCommand(): ByteArray = byteArrayOf(
        (CRYPT_FLAGS or AUTH_REQUEST_RANDOM).toByte(),
        AUTH_FLAGS.toByte(),
        0x02, 0x01, 0x00
    )

    /** [0x83, 0x00] + encrypted(16) */
    fun encryptedRandomCommand(encrypted: ByteArray): ByteArray =
        byteArrayOf((CRYPT_FLAGS or AUTH_SEND_ENCRYPTED).toByte(), AUTH_FLAGS.toByte()) + encrypted

    fun aesEncryptEcb(key: ByteArray, data: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/ECB/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
        return cipher.doFinal(data)
    }

    /**
     * [0x01, 0x01] + year(LE16), month, day, hour, minute + [0x00, tzQuarterHours]
     */
    fun startActivityCommand(from: Calendar): ByteArray {
        val year = from.get(Calendar.YEAR)
        val offsetMinutes = from.timeZone.getOffset(from.timeInMillis) / 60000
        val tzQuarterHours = offsetMinutes / 15
        val time = byteArrayOf(
            (year and 0xFF).toByte(),
            ((year shr 8) and 0xFF).toByte(),
            (from.get(Calendar.MONTH) + 1).toByte(),
            from.get(Calendar.DAY_OF_MONTH).toByte(),
            from.get(Calendar.HOUR_OF_DAY).toByte(),
            from.get(Calendar.MINUTE).toByte(),
            0x00,
            tzQuarterHours.toByte()
        )
        return byteArrayOf(CMD_START_DATE.toByte(), FETCH_TYPE_ACTIVITY.toByte()) + time
    }

    /**
     * Parses the metadata reply:
     * 10 01 01 <expectedLen LE32> <year LE16><month><day><hour><minute><second><tzQuarterHours>
     */
    fun parseStartDateResponse(value: ByteArray): StartDateInfo? {
        if (value.size < 15) return null
        if ((value[0].toInt() and 0xFF) != RESPONSE) return null
        if ((value[1].toInt() and 0xFF) != CMD_START_DATE) return null
        if ((value[2].toInt() and 0xFF) != SUCCESS) return null

        val expected =
            (value[3].toLong() and 0xFF) or
                ((value[4].toLong() and 0xFF) shl 8) or
                ((value[5].toLong() and 0xFF) shl 16) or
                ((value[6].toLong() and 0xFF) shl 24)

        val year = (value[7].toInt() and 0xFF) or ((value[8].toInt() and 0xFF) shl 8)
        val month = value[9].toInt() and 0xFF
        val day = value[10].toInt() and 0xFF
        val hour = value[11].toInt() and 0xFF
        val minute = value[12].toInt() and 0xFF
        val second = value[13].toInt() and 0xFF
        // value[14] is the timezone offset in quarter hours; timestamps are reconstructed
        // in the phone's current timezone, which matches the band's displayed local time.
        return try {
            val cal = GregorianCalendar(year, month - 1, day, hour, minute, second)
            cal.set(Calendar.MILLISECOND, 0)
            StartDateInfo(expected, cal.timeInMillis)
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Splits the 4-byte-per-sample buffer into samples starting at [startEpochMs],
     * one sample per minute.
     */
    fun parseActivitySamples(data: ByteArray, startEpochMs: Long): List<Sample> {
        if (data.isEmpty() || data.size % ACTIVITY_SAMPLE_SIZE != 0) return emptyList()
        val count = data.size / ACTIVITY_SAMPLE_SIZE
        val out = ArrayList<Sample>(count)
        var ts = startEpochMs
        var i = 0
        while (i + 3 < data.size) {
            out.add(
                Sample(
                    ts = ts,
                    kind = data[i].toInt() and 0xFF,
                    intensity = data[i + 1].toInt() and 0xFF,
                    steps = data[i + 2].toInt() and 0xFF,
                    hr = data[i + 3].toInt() and 0xFF
                )
            )
            ts += 60_000L
            i += ACTIVITY_SAMPLE_SIZE
        }
        return out
    }
}

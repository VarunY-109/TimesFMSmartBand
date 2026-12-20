package com.varun.bandforecast

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolTest {

    @Test
    fun bandSettingCommands_matchGadgetbridgeBytes() {
        assertArrayEquals(byteArrayOf(0x14, 5), HuamiProtocol.hrIntervalCommand(5))
        assertArrayEquals(byteArrayOf(0x15, 0x00, 0x01), HuamiProtocol.hrSleepSupportCommand(true))
        assertArrayEquals(byteArrayOf(0x15, 0x00, 0x00), HuamiProtocol.hrSleepSupportCommand(false))
        assertArrayEquals(byteArrayOf(0x06, 0x22, 0x00, 0x01), HuamiProtocol.activityDetectionCommand(true))
        assertArrayEquals(byteArrayOf(0x06, 0x1a, 0x00, 0x01, 140.toByte()), HuamiProtocol.hrAlertCommand(true, 140))
        assertArrayEquals(
            byteArrayOf(0x10, 0x00, 0x00, 0x10.toByte(), 0x27, 0x00, 0x00),
            HuamiProtocol.stepGoalCommand(10_000)
        )
        assertArrayEquals(byteArrayOf(0x03), HuamiProtocol.findBandCommand())
        // wrist raise
        assertArrayEquals(byteArrayOf(0x06, 0x05, 0x00, 0x00), HuamiProtocol.wristRaiseCommand("OFF"))
        assertArrayEquals(byteArrayOf(0x06, 0x05, 0x00, 0x01, 0x00, 0x00, 0x00, 0x00), HuamiProtocol.wristRaiseCommand("ON"))
        assertArrayEquals(
            byteArrayOf(0x06, 0x05, 0x00, 0x01, 8, 0, 22, 0),
            HuamiProtocol.wristRaiseCommand("SCHEDULED", 8, 0, 22, 0)
        )
        assertArrayEquals(byteArrayOf(0x06, 0x23, 0x00, 0x01), HuamiProtocol.wristRaiseSensitivityCommand(true))
        // night mode
        assertArrayEquals(byteArrayOf(0x1a, 0x00), HuamiProtocol.nightModeCommand("OFF"))
        assertArrayEquals(byteArrayOf(0x1a, 0x02), HuamiProtocol.nightModeCommand("SUNSET"))
        assertArrayEquals(byteArrayOf(0x1a, 0x01, 22, 0, 7, 0), HuamiProtocol.nightModeCommand("SCHEDULED", 22, 0, 7, 0))
        // inactivity
        assertArrayEquals(
            byteArrayOf(0x08, 0x01, 60, 0x00, 9, 0, 21, 0, 0, 0, 0, 0),
            HuamiProtocol.inactivityCommand(true, 60, 9, 0, 21, 0)
        )
        assertArrayEquals(
            byteArrayOf(0x08, 0x00, 60, 0x00, 9, 0, 21, 0, 0, 0, 0, 0),
            HuamiProtocol.inactivityCommand(false, 60, 9, 0, 21, 0)
        )
    }

    @Test
    fun bandMessageChunks_haveMb4HeaderAndValidFlags() {
        val chunks = HuamiProtocol.bandMessageChunks("Tonight: bed 23:47 wake 07:11")
        assertTrue(chunks.isNotEmpty())
        // first chunk: [00, flags, count, cmd...]
        val first = chunks.first()
        assertEquals(0x00, first[0].toInt())
        assertEquals(0, first[2].toInt())
        // command header: category CustomHuami (-6 = 0xFA), 4 zero bytes, numAlerts=1, icon=13
        assertEquals(0xFA.toByte(), first[3])
        assertEquals(0, first[4].toInt()); assertEquals(0, first[5].toInt())
        assertEquals(0, first[6].toInt()); assertEquals(0, first[7].toInt())
        assertEquals(1, first[8].toInt())
        assertEquals(13, first[9].toInt())
        // last chunk has the 0x80 flag (and first chunk 0x40 when multiple chunks)
        val last = chunks.last()
        assertTrue((last[1].toInt() and 0x80) != 0)
        // Gadgetbridge encoding: first chunk flags = 0x00, subsequent chunks get 0x40
        if (chunks.size > 1) {
            assertEquals(0x00, first[1].toInt())
            assertTrue((chunks[1][1].toInt() and 0x40) != 0)
        }
        // count increments
        chunks.forEachIndexed { i, c -> assertEquals(i and 0xFF, c[2].toInt()) }
        // all chunks fit a 20-byte ATT payload (MTU 23): 3 header + <=17 data
        assertTrue(chunks.all { it.size <= 20 })
        // long message produces multiple chunks and gets truncated to 230 bytes total command
        val big = HuamiProtocol.bandMessageChunks("x".repeat(500))
        assertTrue(big.size > 5)
        // message is truncated so prefix(10) + message <= 230; the 15-byte app suffix is appended after
        val totalData = big.sumOf { it.size - 3 }
        assertTrue("totalData=$totalData", totalData <= 230 + 15)
    }
}

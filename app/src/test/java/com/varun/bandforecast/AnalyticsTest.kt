package com.varun.bandforecast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class AnalyticsTest {

    private fun dayStartMs(dayEpochDay: Long): Long {
        val c = Calendar.getInstance()
        c.set(2026, Calendar.DECEMBER, 20, 0, 0, 0)
        c.set(Calendar.MILLISECOND, 0)
        c.add(Calendar.DAY_OF_YEAR, dayEpochDay.toInt())
        return c.timeInMillis
    }

    @Test
    fun normalizeKinds_carriesForwardNoChange() {
        val t0 = dayStartMs(0)
        val samples = listOf(
            Sample(t0, 1, 0, 10, 80),
            Sample(t0 + 60_000, 0, 0, 20, 81),   // no-change -> stays 1
            Sample(t0 + 120_000, 9, 0, 0, 55),   // light sleep
            Sample(t0 + 180_000, 0, 0, 0, 54),   // stays light sleep
            Sample(t0 + 240_000, 0x70, 0, 0, 53) // masked 0x70 & 0x0F = 0 -> stays light sleep
        )
        val n = Analytics.normalizeKinds(samples)
        assertEquals(listOf(1, 1, 9, 9, 9), n.map { it.kind })
    }

    @Test
    fun summarizeDay_countsStepsActiveSedentaryHr() {
        val t0 = dayStartMs(0)
        val samples = Analytics.normalizeKinds(
            listOf(
                Sample(t0, 1, 100, 50, 90),
                Sample(t0 + 60_000, 1, 100, 0, 88),
                Sample(t0 + 120_000, 1, 0, 0, 255), // invalid HR
                Sample(t0 + 180_000, 3, 0, 0, 0),    // not worn
                Sample(t0 + 240_000, 9, 0, 0, 55)    // sleep
            )
        )
        val d = Analytics.summarizeDay(samples, t0)
        assertEquals(50, d.steps)
        assertEquals(1, d.activeMinutes)
        assertEquals(2, d.sedentaryMinutes)
        assertEquals(4, d.wearMinutes)
        assertEquals(78, d.avgHr) // (90 + 88 + 55) / 3, invalid 255 and 0 excluded
        assertEquals(55, d.minHr)
        assertEquals(90, d.maxHr)
        assertEquals(1, d.sleepMinutes)
        assertEquals(1, d.notWornMinutes)
    }

    @Test
    fun sleepSessions_detectsRunAndIgnoresShortNoise() {
        val t0 = dayStartMs(0)
        val samples = (0 until 30).map { i ->
            Sample(t0 + i * 60_000L, if (i % 3 == 0) 11 else 9, 0, 0, 55)
        } + listOf(
            Sample(t0 + 31 * 60_000L, 1, 50, 30, 80), // breaks the run
            Sample(t0 + 32 * 60_000L, 9, 0, 0, 56),   // 1-min noise
            Sample(t0 + 33 * 60_000L, 9, 0, 0, 56)
        )
        val sessions = Analytics.sleepSessions(Analytics.normalizeKinds(samples))
        assertEquals(1, sessions.size)
        assertEquals(30, sessions[0].durationMinutes)
        assertEquals(10, sessions[0].deepMinutes)
        assertEquals(20, sessions[0].lightMinutes)
    }

    @Test
    fun paceProjection_projectsFromMorningSteps() {
        val t0 = dayStartMs(0)
        // 08:00 -> 3000 steps by 10:00 => elapsed window 4h (06:00-10:00), pace 750/h,
        // remaining 12h => projected 3000 + 9000 = 12000
        val samples = (0 until 120).map { i ->
            Sample(t0 + (8 * 60 + i) * 60_000L, 1, 100, 25, 95)
        }
        val cal = Calendar.getInstance().apply { timeInMillis = t0; set(Calendar.HOUR_OF_DAY, 10); set(Calendar.MINUTE, 0) }
        val a = Analytics.analyze(samples, nowMs = cal.timeInMillis)
        val p = Analytics.paceProjection(a, cal.timeInMillis)
        requireNotNull(p)
        assertEquals(12_000, p.first)
        assertTrue(p.second < p.first && p.first < p.third)
    }

    @Test
    fun bucketize15_sumsAndFillsGaps() {
        val t0 = dayStartMs(0) // midnight, aligned to 15-min boundary
        val samples = listOf(
            Sample(t0 + 5 * 60_000L, 1, 100, 40, 90),   // bucket 0
            Sample(t0 + 14 * 60_000L, 1, 100, 60, 92),  // bucket 0 -> 100
            Sample(t0 + 31 * 60_000L, 1, 100, 25, 95)   // bucket 2 (bucket 1 missing -> 0)
        )
        val b = Analytics.bucketize15(samples)
        assertEquals(3, b.size)
        assertEquals(listOf(100, 0, 25), b.map { it.steps })
        assertNull(Analytics.lastNBucketsAsFloats(b, 512))
    }

    @Test
    fun eodFromForecast_sumsUntil22() {
        val t0 = dayStartMs(0)
        val forecastStart = t0 + 20 * 3600_000L // 20:00
        val forecast = FloatArray(16) { 100f }  // 16 x 15min = until 24:00; only until 22:00 counts (8 buckets)
        assertEquals(5800, Analytics.eodFromForecast(5000, forecast, forecastStart))
    }

    @Test
    fun bucketizeHr15_fillsMissingWithLastValid() {
        val t0 = dayStartMs(0)
        val samples = listOf(
            Sample(t0 + 60_000L, 1, 0, 10, 70),
            Sample(t0 + 30 * 60_000L, 1, 0, 10, 90) // bucket 2; bucket 1 missing
        )
        val hr = Analytics.bucketizeHr15(samples)
        requireNotNull(hr)
        assertEquals(3, hr.size)
        assertEquals(70.0, hr[0], 0.001)
        assertEquals(70.0, hr[1], 0.001)
        assertEquals(90.0, hr[2], 0.001)
    }

    @Test
    fun sleepForecast_pearsonAndEveningWindow() {
        assertEquals(1.0, SleepForecaster.pearson(listOf(1.0, 2.0, 3.0, 4.0), listOf(2.0, 4.0, 6.0, 8.0))!!, 0.001)
        assertEquals(-1.0, SleepForecaster.pearson(listOf(1.0, 2.0, 3.0, 4.0), listOf(8.0, 6.0, 4.0, 2.0))!!, 0.001)
        assertNull(SleepForecaster.pearson(listOf(1.0, 2.0), listOf(1.0, 2.0)))

        val t0 = dayStartMs(0)
        // forecast buckets from 17:00, 8 buckets of 15 min at 80 bpm; evening window 18:00-22:00
        val fc = FloatArray(8) { 80f }
        val ev = SleepForecaster.eveningHrFromForecast(fc, t0 + 17 * 3600_000L, t0)
        assertEquals(80.0, ev!!, 0.001)
    }

    @Test
    fun weightedMedian_favorsRecentValues() {
        val t0 = dayStartMs(0)
        val day = 86_400_000L
        // Old nights say 400, recent nights say 500 -> weighted median should be 500
        val pairs = listOf(
            400.0 to t0,
            400.0 to t0 + day,
            500.0 to t0 + 13 * day,
            500.0 to t0 + 14 * day
        )
        // Interpolated: weights by age (ref = last night) are .25,.25,.906,1.0 -> ~477.6
        val wm = SleepForecaster.weightedMedian(pairs)!!
        assertTrue(wm in 470.0..485.0)
        // Equal weights, same timestamp -> weighted median is the lower middle value
        assertEquals(400.0, SleepForecaster.weightedMedian(listOf(400.0 to t0, 500.0 to t0))!!, 0.001)
    }

    @Test
    fun sleepForecast_demoDataProducesBoundedPrediction() {
        val now = dayStartMs(3) + 10 * 3600_000L // day 3, 10:00
        val samples = DemoData.generate(nowMs = now, seed = 7)
        val a = Analytics.analyze(samples, nowMs = now)
        assertTrue(a.sleepSessions.isNotEmpty())
        val p = SleepForecaster.predict(a, null, now, nowMs = now)
        assertTrue(p.totalMinutes in 240..600)
        assertTrue(p.deepMinutes in 1..p.totalMinutes)
        assertEquals(p.totalMinutes, p.deepMinutes + p.lightMinutes)
        assertTrue(p.wakeMs > p.onsetMs)
        // duration is bounded by the onset->wake span drift anchoring (within ~2x of total)
        val spanMin = ((p.wakeMs - p.onsetMs) / 60000).toInt()
        assertTrue(spanMin in 120..720)
    }

    @Test
    fun daysWithData_countsCalendarDays() {
        val t0 = dayStartMs(0)
        assertEquals(0, Analytics.daysWithData(emptyList()))
        // 4 hours on day 0 -> 1 day (today's situation)
        val fourHours = (0 until 240).map { Sample(t0 + 12 * 3600_000L + it * 60_000L, 1, 0, 10, 80) }
        assertEquals(1, Analytics.daysWithData(fourHours))
        // same + next day -> 2 days -> warm-up gate opens
        val twoDays = fourHours + (0 until 60).map { Sample(t0 + 24 * 3600_000L + 9 * 3600_000L + it * 60_000L, 1, 0, 10, 80) }
        assertEquals(2, Analytics.daysWithData(twoDays))
        assertTrue(Analytics.daysWithData(twoDays) >= Analytics.MIN_WARMUP_DAYS)
        // TimesFM still locked: 2 days at 15-min buckets = 192 < 512
        val buckets = Analytics.bucketize15(twoDays)
        assertTrue(buckets.size < Analytics.TIMESFM_CONTEXT_BUCKETS)
        assertNull(Analytics.lastNBucketsAsFloats(buckets, Analytics.TIMESFM_CONTEXT_BUCKETS))
    }

    @Test
    fun analyze_emptyInputIsSafe() {
        val a = Analytics.analyze(emptyList())
        assertNull(a.today)
        assertTrue(a.days.all { it.steps == 0 })
        assertEquals(0, a.totalSamples)
        assertNull(Analytics.paceProjection(a, System.currentTimeMillis()))
    }
}

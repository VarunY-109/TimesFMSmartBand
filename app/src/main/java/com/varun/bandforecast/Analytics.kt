package com.varun.bandforecast

import java.util.Calendar
import kotlin.math.roundToInt

/**
 * Pure-Kotlin analytics over per-minute [Sample]s (Kotlin/JVM testable, no Android deps).
 *
 * Kind codes follow Gadgetbridge's HuamiConst (Mi Band 4 via MiBand2SampleProvider):
 * raw byte is masked with 0x0F; 0 = "no change" (repeat previous kind), 10 = ignore.
 *   1 activity (walking) · 2 running · 3 not worn · 4 cycling · 6 charging
 *   9 light sleep · 11 deep sleep · 12 wake up
 */
object Analytics {

    const val KIND_ACTIVITY = 1
    const val KIND_RUNNING = 2
    const val KIND_NONWEAR = 3
    const val KIND_CYCLING = 4
    const val KIND_CHARGING = 6
    const val KIND_LIGHT_SLEEP = 9
    const val KIND_DEEP_SLEEP = 11
    const val KIND_WAKE_UP = 12
    private const val KIND_NO_CHANGE = 0
    private const val KIND_IGNORE = 10

    fun isValidHr(hr: Int): Boolean = hr in 30..220

    fun isSleepKind(kind: Int): Boolean = kind == KIND_LIGHT_SLEEP || kind == KIND_DEEP_SLEEP

    fun isWornKind(kind: Int): Boolean = kind != KIND_NONWEAR && kind != KIND_CHARGING

    fun kindLabel(kind: Int): String = when (kind) {
        KIND_ACTIVITY, KIND_WAKE_UP -> "Walking"
        KIND_RUNNING -> "Running"
        KIND_CYCLING -> "Cycling"
        KIND_NONWEAR -> "Not worn"
        KIND_CHARGING -> "Charging"
        KIND_LIGHT_SLEEP -> "Light sleep"
        KIND_DEEP_SLEEP -> "Deep sleep"
        else -> "Activity"
    }

    /** Applies the band's "no change / ignore" repetition rule and the 0x0F mask. */
    fun normalizeKinds(samples: List<Sample>): List<Sample> {
        var prev = KIND_ACTIVITY
        return samples.map { s ->
            val raw = s.kind and 0xFF
            val masked = raw and 0x0F
            val effective = if (masked == KIND_NO_CHANGE || masked == KIND_IGNORE) prev else masked
            if (masked != KIND_NO_CHANGE && masked != KIND_IGNORE) prev = effective
            if (effective == s.kind) s else s.copy(kind = effective)
        }
    }

    data class DaySummary(
        val dayStartMs: Long,
        val steps: Int,
        val activeMinutes: Int,
        val sedentaryMinutes: Int,
        val wearMinutes: Int,
        val sampleMinutes: Int,
        val sleepMinutes: Int,
        val deepSleepMinutes: Int,
        val lightSleepMinutes: Int,
        val avgHr: Int?,
        val minHr: Int?,
        val maxHr: Int?,
        val walkingMinutes: Int,
        val runningMinutes: Int,
        val cyclingMinutes: Int,
        val notWornMinutes: Int
    ) {
        /** Rough distance estimate at ~0.75 m/step. */
        val distanceKm: Double get() = steps * 0.00075

        val restingProxyHr: Int? get() = minHr
    }

    data class HourBucket(
        val hour: Int,
        val steps: Int,
        val avgHr: Int?,
        val samples: Int
    )

    data class SleepSession(
        val startMs: Long,
        val endMs: Long,
        val durationMinutes: Int,
        val deepMinutes: Int,
        val lightMinutes: Int
    )

    data class Insight(val title: String, val body: String)

    data class Analysis(
        val normalized: List<Sample>,
        val today: DaySummary?,
        val days: List<DaySummary>,
        val todayHours: List<HourBucket>,
        val sleepSessions: List<SleepSession>,
        val latest: Sample?,
        val latestHr: Int?,
        val dataStartMs: Long?,
        val dataEndMs: Long?,
        val totalSamples: Int,
        val currentSedentaryStreakMinutes: Int,
        val longestSedentaryStreakToday: Int,
        val lastSyncAgeMinutes: Long?,
        val insights: List<Insight>
    )

    fun startOfDay(ms: Long): Long {
        val c = Calendar.getInstance()
        c.timeInMillis = ms
        c.set(Calendar.HOUR_OF_DAY, 0)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }

    fun summarizeDay(samples: List<Sample>, dayStartMs: Long): DaySummary {
        val dayEnd = dayStartMs + 24L * 3600_000
        val inDay = samples.filter { it.ts in dayStartMs until dayEnd }
        val hrs = inDay.map { it.hr }.filter { isValidHr(it) }
        return DaySummary(
            dayStartMs = dayStartMs,
            steps = inDay.sumOf { it.steps },
            activeMinutes = inDay.count { it.steps > 0 },
            sedentaryMinutes = inDay.count { it.steps == 0 && isWornKind(it.kind) && !isSleepKind(it.kind) },
            wearMinutes = inDay.count { isWornKind(it.kind) },
            sampleMinutes = inDay.size,
            sleepMinutes = inDay.count { isSleepKind(it.kind) },
            deepSleepMinutes = inDay.count { it.kind == KIND_DEEP_SLEEP },
            lightSleepMinutes = inDay.count { it.kind == KIND_LIGHT_SLEEP },
            avgHr = if (hrs.isEmpty()) null else hrs.average().roundToInt(),
            minHr = hrs.minOrNull(),
            maxHr = hrs.maxOrNull(),
            walkingMinutes = inDay.count { it.steps > 0 && (it.kind == KIND_ACTIVITY || it.kind == KIND_WAKE_UP) },
            runningMinutes = inDay.count { it.steps > 0 && it.kind == KIND_RUNNING },
            cyclingMinutes = inDay.count { it.kind == KIND_CYCLING },
            notWornMinutes = inDay.count { it.kind == KIND_NONWEAR || it.kind == KIND_CHARGING }
        )
    }

    fun hourlyBuckets(samples: List<Sample>, dayStartMs: Long): List<HourBucket> {
        val cal = Calendar.getInstance()
        cal.timeInMillis = dayStartMs
        return (0..23).map { h ->
            val from = dayStartMs + h * 3600_000L
            val to = from + 3600_000L
            val inHour = samples.filter { it.ts in from until to }
            val hrs = inHour.map { it.hr }.filter { isValidHr(it) }
            HourBucket(
                hour = h,
                steps = inHour.sumOf { it.steps },
                avgHr = if (hrs.isEmpty()) null else hrs.average().roundToInt(),
                samples = inHour.size
            )
        }
    }

    /**
     * Sleep sessions = contiguous runs of light/deep-sleep kinds lasting >= 15 minutes.
     * (Band reports kind 9/11 per minute; shorter runs are treated as noise/rests.)
     */
    fun sleepSessions(normalized: List<Sample>): List<SleepSession> {
        val out = mutableListOf<SleepSession>()
        var runStart = -1L
        var runEnd = -1L
        var deep = 0
        var light = 0
        fun closeRun() {
            if (runStart >= 0) {
                val mins = (runEnd - runStart) / 60000 + 1
                if (mins >= 15) {
                    out.add(SleepSession(runStart, runEnd + 60_000L, mins.toInt(), deep, light))
                }
            }
            runStart = -1; runEnd = -1; deep = 0; light = 0
        }
        for (s in normalized) {
            if (isSleepKind(s.kind)) {
                if (runStart < 0L) runStart = s.ts
                runEnd = s.ts
                if (s.kind == KIND_DEEP_SLEEP) deep++ else light++
            } else {
                closeRun()
            }
        }
        closeRun()
        return out
    }

    private fun sedentaryStreaks(normalized: List<Sample>, dayStartMs: Long): Pair<Int, Int> {
        val dayEnd = dayStartMs + 24L * 3600_000
        var current = 0
        var longest = 0
        var run = 0
        for (s in normalized) {
            if (s.ts < dayStartMs) continue
            if (s.ts >= dayEnd) break
            val sedentary = s.steps == 0 && isWornKind(s.kind) && !isSleepKind(s.kind)
            if (sedentary) {
                run++
                if (run > longest) longest = run
            } else {
                run = 0
            }
        }
        // current streak = trailing sedentary run up to the last sample of the day
        var trailing = 0
        for (i in normalized.indices.reversed()) {
            val s = normalized[i]
            if (s.ts < dayStartMs || s.ts >= dayEnd) break
            val sedentary = s.steps == 0 && isWornKind(s.kind) && !isSleepKind(s.kind)
            if (sedentary) trailing++ else break
        }
        current = trailing
        return current to longest
    }

    fun analyze(all: List<Sample>, nowMs: Long = System.currentTimeMillis(), stepGoal: Int = 10_000): Analysis {
        val sorted = all.sortedBy { it.ts }
        val normalized = normalizeKinds(sorted)
        val todayStart = startOfDay(nowMs)
        val today = if (normalized.isEmpty()) null else summarizeDay(normalized, todayStart)

        val firstDay = if (normalized.isEmpty()) todayStart else startOfDay(normalized.first().ts)
        val days = mutableListOf<DaySummary>()
        var d = firstDay
        while (d <= todayStart) {
            days.add(summarizeDay(normalized, d))
            d += 24L * 3600_000
        }

        val latest = normalized.lastOrNull()
        val (currentStreak, longestStreak) = if (latest == null) 0 to 0 else sedentaryStreaks(normalized, todayStart)

        val insights = buildList {
            if (today != null && latest != null) {
                if (currentStreak >= 45) {
                    add(
                        Insight(
                            "Time to move",
                            "You've been sedentary for ${currentStreak}m. A short walk now helps."
                        )
                    )
                }
                val remaining = (stepGoal - today.steps).coerceAtLeast(0)
                if (remaining > 0 && today.wearMinutes > 0) {
                    val minsAt100 = (remaining + 99) / 100
                    add(
                        Insight(
                            "Goal pace",
                            "$remaining steps to your $stepGoal goal — about ${minsAt100}m of brisk walking."
                        )
                    )
                } else if (remaining == 0) {
                    add(Insight("Goal reached", "Daily step goal reached. Well done."))
                }
                if (today.maxHr != null && today.maxHr >= 120) {
                    add(Insight("Peak effort today", "Highest heart rate: ${today.maxHr} bpm."))
                }
                val ageMin = (nowMs - latest.ts) / 60000
                if (ageMin > 120) {
                    add(Insight("Stale data", "Last sample is ${ageMin / 60}h old. Wear the band and sync again."))
                }
            }
        }

        return Analysis(
            normalized = normalized,
            today = today,
            days = days,
            todayHours = if (normalized.isEmpty()) emptyList() else hourlyBuckets(normalized, todayStart),
            sleepSessions = sleepSessions(normalized),
            latest = latest,
            latestHr = latest?.hr?.takeIf { isValidHr(it) },
            dataStartMs = normalized.firstOrNull()?.ts,
            dataEndMs = latest?.ts,
            totalSamples = normalized.size,
            currentSedentaryStreakMinutes = currentStreak,
            longestSedentaryStreakToday = longestStreak,
            lastSyncAgeMinutes = latest?.let { (nowMs - it.ts) / 60000 },
            insights = insights
        )
    }

    /**
     * Simple pace projection used until TimesFM lands (Phase 3).
     * Assumes the active window is 06:00–22:00 and today's steps/min-worn pace continues.
     * Returns (projectedByEod, lowEstimate, highEstimate).
     */
    fun paceProjection(a: Analysis, nowMs: Long): Triple<Int, Int, Int>? {
        val today = a.today ?: return null
        if (today.wearMinutes < 30) return null
        val cal = Calendar.getInstance()
        cal.timeInMillis = nowMs
        val hourNow = cal.get(Calendar.HOUR_OF_DAY) + cal.get(Calendar.MINUTE) / 60.0
        val windowStart = 6.0
        val windowEnd = 22.0
        val elapsedWindowH = (hourNow - windowStart).coerceIn(0.0, windowEnd - windowStart)
        val remainingH = (windowEnd - hourNow).coerceIn(0.0, windowEnd - windowStart)
        if (elapsedWindowH <= 0.0) return null
        val pacePerHour = today.steps / elapsedWindowH
        val projected = (today.steps + pacePerHour * remainingH).roundToInt()
        val low = (today.steps + pacePerHour * remainingH * 0.8).roundToInt()
        val high = (today.steps + pacePerHour * remainingH * 1.2).roundToInt()
        return Triple(projected, low, high)
    }

    // -----------------------------------------------------------------------------------------
    // Forecast gating: warm-up (2 days) + TimesFM full context (512 buckets ≈ 5.3 days)
    // -----------------------------------------------------------------------------------------

    /** Minimum calendar days with data before ANY forecast (baseline / formula / TimesFM) is shown. */
    const val MIN_WARMUP_DAYS = 2

    /** TimesFM 2.5 LiteRT model input length in 15-min buckets (512 × 15 min ≈ 5.3 days). */
    const val TIMESFM_CONTEXT_BUCKETS = 512

    /** Number of distinct calendar days that contain at least one synced sample. */
    fun daysWithData(normalized: List<Sample>): Int {
        if (normalized.isEmpty()) return 0
        val fmt = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US)
        return normalized.map { fmt.format(java.util.Date(it.ts)) }.distinct().size
    }

    // -----------------------------------------------------------------------------------------
    // TimesFM series preparation (bundled LiteRT model: context 512, horizon 128)
    // -----------------------------------------------------------------------------------------

    data class Bucket(val startMs: Long, val steps: Int)

    /**
     * Contiguous 15-minute step buckets from the first to the last sample.
     * 512 buckets ≈ 5.3 days of context — the bundled model's input size.
     */
    fun bucketize15(samples: List<Sample>): List<Bucket> {
        if (samples.isEmpty()) return emptyList()
        val bucketMs = 15L * 60_000
        val sorted = samples.sortedBy { it.ts }
        val first = (sorted.first().ts / bucketMs) * bucketMs
        val last = (sorted.last().ts / bucketMs) * bucketMs
        val byBucket = HashMap<Long, Int>()
        for (s in sorted) {
            val b = (s.ts / bucketMs) * bucketMs
            byBucket[b] = (byBucket[b] ?: 0) + s.steps
        }
        val out = ArrayList<Bucket>()
        var t = first
        while (t <= last) {
            out.add(Bucket(t, byBucket[t] ?: 0))
            t += bucketMs
        }
        return out
    }

    /**
     * Aligned 15-min buckets with the average valid HR per bucket, aligned 1:1 with
     * [bucketize15]. Missing buckets are filled by carrying the last valid value
     * (or the first valid value at the start), so the series is continuous for TimesFM.
     * Returns null if there is no valid HR at all.
     */
    fun bucketizeHr15(samples: List<Sample>): List<Double>? {
        val buckets = bucketize15(samples)
        if (buckets.isEmpty()) return null
        val bucketMs = 15L * 60_000
        val byBucket = HashMap<Long, MutableList<Int>>()
        for (s in samples) {
            if (!isValidHr(s.hr)) continue
            val b = (s.ts / bucketMs) * bucketMs
            byBucket.getOrPut(b) { mutableListOf() }.add(s.hr)
        }
        val avgs: List<Double?> = buckets.map { b -> byBucket[b.startMs]?.let { it.average() } }
        if (avgs.all { it == null }) return null
        val firstValid = avgs.first { it != null }!!
        val out = ArrayList<Double>(avgs.size)
        var last = firstValid
        for (v in avgs) {
            if (v != null) last = v
            out.add(last)
        }
        return out
    }

    /** Last [n] values as floats, or null if there aren't enough yet. */
    fun lastNDoublesAsFloats(values: List<Double>, n: Int = 512): FloatArray? {
        if (values.size < n) return null
        val slice = values.takeLast(n)
        return FloatArray(n) { slice[it].toFloat() }
    }

    /** Last [n] bucket step-values as floats, or null if there aren't enough yet. */
    fun lastNBucketsAsFloats(buckets: List<Bucket>, n: Int = 512): FloatArray? {
        if (buckets.size < n) return null
        val slice = buckets.takeLast(n)
        return FloatArray(n) { slice[it].steps.toFloat() }
    }

    /**
     * End-of-day steps estimate from a 15-min-bucket forecast:
     * today's steps so far + forecast buckets from [forecastStartMs] up to 22:00 today.
     */
    fun eodFromForecast(
        todayStepsSoFar: Int,
        forecast: FloatArray,
        forecastStartMs: Long,
        bucketMinutes: Int = 15
    ): Int {
        val dayStart = startOfDay(forecastStartMs)
        val cutoff = dayStart + 22L * 3600_000
        var extra = 0.0
        forecast.forEachIndexed { i, v ->
            val bucketStart = forecastStartMs + i * bucketMinutes * 60_000L
            if (bucketStart < cutoff) extra += maxOf(0.0, v.toDouble())
        }
        return todayStepsSoFar + extra.toInt()
    }

    fun fmtDuration(minutes: Int): String {
        val h = minutes / 60
        val m = minutes % 60
        return if (h == 0) "${m}m" else if (m == 0) "${h}h" else "${h}h ${m}m"
    }
}

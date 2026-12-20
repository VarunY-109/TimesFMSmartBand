package com.varun.bandforecast

import java.util.Calendar
import kotlin.math.max
import kotlin.random.Random

/**
 * Synthetic 7-day dataset used ONLY to preview the dashboard/forecast UI.
 * Clearly labelled in the app; never presented as real band data.
 *
 * Pattern: night sleep (kinds 9/11), morning/evening walks, mostly sedentary
 * work hours, HR loosely follows steps.
 */
object DemoData {

    fun generate(nowMs: Long = System.currentTimeMillis(), seed: Int = 42): List<Sample> {
        val rnd = Random(seed)
        val out = mutableListOf<Sample>()
        val startCal = Calendar.getInstance().apply {
            timeInMillis = nowMs
            add(Calendar.DAY_OF_YEAR, -6)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        fun dayMs(offsetDays: Int): Long {
            val c = startCal.clone() as Calendar
            c.add(Calendar.DAY_OF_YEAR, offsetDays)
            return c.timeInMillis
        }

        for (day in 0..6) {
            val base = dayMs(day)
            val isWeekend = Calendar.getInstance().apply { timeInMillis = base }
                .get(Calendar.DAY_OF_WEEK).let { it == Calendar.SATURDAY || it == Calendar.SUNDAY }
            val sleepStartMin = 23 * 60 + rnd.nextInt(0, 60)          // 23:xx
            val sleepEndMin = 6 * 60 + rnd.nextInt(15, 90)            // 06:15–07:30
            val walkBursts = listOf(
                (7 * 60 + rnd.nextInt(0, 40)) to rnd.nextInt(15, 35),
                (12 * 60 + rnd.nextInt(0, 30)) to rnd.nextInt(10, 25),
                (18 * 60 + rnd.nextInt(0, 45)) to rnd.nextInt(30, 60)
            )
            val runStart = 19 * 60 + rnd.nextInt(0, 30)
            val runLen = if (day == 1 || day == 4) rnd.nextInt(25, 40) else 0

            for (minute in 0 until 24 * 60) {
                val ts = base + minute * 60_000L
                if (ts > nowMs) break
                // Sleep spans midnight: treat minutes before sleepEnd (same day) as sleep tail.
                val inSleep = minute >= sleepStartMin || minute < sleepEndMin
                if (inSleep) {
                    val deep = rnd.nextFloat() < 0.35f
                    out.add(Sample(ts, if (deep) 11 else 9, 0, 0, 52 + rnd.nextInt(0, 8)))
                    continue
                }
                var kind = 1
                var steps = 0
                var hr = 66 + rnd.nextInt(0, 10)
                val inWalk = walkBursts.any { (s, len) -> minute in s until s + len }
                val inRun = runLen > 0 && minute in runStart until runStart + runLen
                when {
                    inRun -> {
                        kind = 2
                        steps = 150 + rnd.nextInt(0, 40)
                        hr = 148 + rnd.nextInt(0, 22)
                    }
                    inWalk -> {
                        kind = 1
                        steps = 95 + rnd.nextInt(0, 45)
                        hr = 102 + rnd.nextInt(0, 24)
                    }
                    else -> {
                        // mostly sedentary, occasional drift
                        if (rnd.nextFloat() < 0.06f) {
                            steps = rnd.nextInt(20, 70)
                            hr = 84 + rnd.nextInt(0, 14)
                        }
                        if (isWeekend && rnd.nextFloat() < 0.10f) {
                            steps = max(steps, rnd.nextInt(40, 90))
                            hr = max(hr, 92 + rnd.nextInt(0, 16))
                        }
                    }
                }
                // 0 = "no change" repeats occasionally, like the real band
                if (rnd.nextFloat() < 0.18f) kind = 0
                out.add(Sample(ts, kind, if (steps > 0) 120 else 10, steps, hr))
            }
        }
        return out.sortedBy { it.ts }
    }
}

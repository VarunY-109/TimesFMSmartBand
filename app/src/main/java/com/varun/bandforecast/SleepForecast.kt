package com.varun.bandforecast

import java.util.Calendar
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Hybrid HR + sleep forecasting.
 *
 * Stage 1 (TimesFM, on-device): predicts the next 32 h of (15-min bucket) heart rate from
 * the last 512 buckets — see TimesFmRunner / Forecast tab "Run HR forecast".
 * Stage 2 (this file): a transparent formula layer converts the predicted evening HR
 * (and today's activity / resting-HR deviations from the user's own baselines) into
 * tonight's predicted sleep onset, wake time, total sleep, deep- and light-sleep minutes.
 *
 * Literature basis for term signs/magnitudes (priors, refined per-user by regression):
 *  - Higher HR in the ~2 h before bed is associated with later sleep onset and shorter sleep
 *    (Meredith-Jones et al., JS R 2026; screen-time/HR study).
 *  - Vigorous exercise within ~4 h of bedtime → later onset, shorter/lighter sleep,
 *    higher resting HR that night (Monash, 2025).
 *  - Bedtime shifts >30 min from the usual time raise RHR through the night (Faust et al. 2020).
 *  - Regular daytime physical activity has small beneficial effects on total sleep time and
 *    slow-wave (deep) sleep (Kredlow et al. 2015 meta-analysis).
 *  - Short sleep is in turn associated with elevated next-day resting HR (wearable cohort 2025) —
 *    the loop is bidirectional, hence the resting-HR term uses *today's* value to predict *tonight*.
 *
 * Until >= 10 nights of history exist these are population-prior coefficients applied to
 * deviations from the user's own medians. With more nights a per-user ridge regression
 * (standardized features) is blended in, and finally takes over. Pearson correlations
 * between each feature and each sleep target are shown in the UI once enough nights exist.
 * Wellness estimates only — not medical advice.
 */
object SleepForecaster {

    // ---- feature windows (minutes of day) ----
    private const val AFTERNOON_START = 12 * 60
    private const val EVENING_START = 18 * 60
    private const val EVENING_END = 22 * 60
    private const val LATE_START = 19 * 60

    data class DayFeatures(
        val dayStartMs: Long,
        val steps: Int,
        val activeMinutes: Int,
        val avgHr: Int?,
        val afternoonHr: Double?,
        val eveningHr: Double?,
        val lateSteps: Int,
        val lateVigorousMinutes: Int,
        val restingProxyHr: Int?
    )

    data class NightRecord(
        val session: Analytics.SleepSession,
        val features: DayFeatures,
        val durationMinutes: Int,
        val deepMinutes: Int,
        val lightMinutes: Int
    )

    data class SleepPrediction(
        val onsetMs: Long,
        val wakeMs: Long,
        val totalMinutes: Int,
        val deepMinutes: Int,
        val lightMinutes: Int,
        val predictedEveningHr: Double?,
        val typicalEveningHr: Double?,
        val modeLabel: String,
        val explanations: List<String>,
        val correlations: Map<String, Double>,
        val nightsUsed: Int
    )

    private fun median(values: List<Double>): Double? {
        if (values.isEmpty()) return null
        val s = values.sorted()
        val mid = s.size / 2
        return if (s.size % 2 == 1) s[mid] else (s[mid - 1] + s[mid]) / 2.0
    }

    /**
     * Recency-weighted median: recent nights weigh more (exponential decay, half-life
     * [halfLifeDays]). Suits variable/student schedules where last week's routine
     * may not describe this week. [pairs] are (value, timestampMs).
     */
    fun weightedMedian(pairs: List<Pair<Double, Long>>, halfLifeDays: Double = 7.0): Double? {
        if (pairs.isEmpty()) return null
        if (pairs.size == 1) return pairs[0].first
        val ref = pairs.maxOf { it.second }
        val weighted = pairs.map { (v, ts) ->
            val ageDays = (ref - ts).coerceAtLeast(0) / 86_400_000.0
            v to Math.pow(0.5, ageDays / halfLifeDays)
        }.sortedBy { it.first }
        val totalW = weighted.sumOf { it.second }
        if (totalW <= 0.0) return null
        val half = totalW / 2.0
        var acc = 0.0
        var prevValue = weighted.first().first
        var prevAcc = 0.0
        for ((v, w) in weighted) {
            acc += w
            if (acc >= half) {
                if (prevAcc == 0.0) return v
                val frac = (half - prevAcc) / w
                return prevValue + (v - prevValue) * frac
            }
            prevValue = v
            prevAcc = acc
        }
        return weighted.last().first
    }

    private fun timeOfDayMinutes(ms: Long): Int {
        val c = Calendar.getInstance()
        c.timeInMillis = ms
        return c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
    }

    /** Onset minutes shifted by +1440 when before noon, so 23:xx and 00:xx cluster together. */
    private fun onsetMinutesWrapped(ms: Long): Int {
        val m = timeOfDayMinutes(ms)
        return if (m < 12 * 60) m + 24 * 60 else m
    }

    fun dayFeatures(samples: List<Sample>, dayStartMs: Long): DayFeatures {
        val dayEnd = dayStartMs + 24L * 3600_000
        val inDay = samples.filter { it.ts in dayStartMs until dayEnd }
        fun avgHrIn(fromMin: Int, toMin: Int): Double? {
            val vals = inDay.filter { s ->
                val m = timeOfDayMinutes(s.ts)
                m in fromMin until toMin && Analytics.isValidHr(s.hr)
            }.map { it.hr.toDouble() }
            return if (vals.isEmpty()) null else vals.average()
        }
        val allHr = inDay.map { it.hr }.filter { Analytics.isValidHr(it) }
        return DayFeatures(
            dayStartMs = dayStartMs,
            steps = inDay.sumOf { it.steps },
            activeMinutes = inDay.count { it.steps > 0 },
            avgHr = if (allHr.isEmpty()) null else allHr.average().roundToInt(),
            afternoonHr = avgHrIn(AFTERNOON_START, EVENING_START),
            eveningHr = avgHrIn(EVENING_START, EVENING_END),
            lateSteps = inDay.filter { timeOfDayMinutes(it.ts) in LATE_START until EVENING_END }.sumOf { it.steps },
            lateVigorousMinutes = inDay.count {
                timeOfDayMinutes(it.ts) >= LATE_START && Analytics.isValidHr(it.hr) && it.hr >= 120
            },
            restingProxyHr = allHr.minOrNull()
        )
    }

    /** One record per detected sleep session, features taken from the preceding daytime. */
    fun buildNightRecords(a: Analytics.Analysis): List<NightRecord> {
        val out = mutableListOf<NightRecord>()
        for (session in a.sleepSessions) {
            // Daytime belonging to this night: if sleep starts after midnight, use previous day.
            var dayStart = Analytics.startOfDay(session.startMs)
            val c = Calendar.getInstance().apply { timeInMillis = session.startMs }
            if (c.get(Calendar.HOUR_OF_DAY) < 12) dayStart -= 24L * 3600_000
            val f = dayFeatures(a.normalized, dayStart)
            out.add(
                NightRecord(
                    session = session,
                    features = f,
                    durationMinutes = session.durationMinutes,
                    deepMinutes = session.deepMinutes,
                    lightMinutes = session.lightMinutes
                )
            )
        }
        return out
    }

    fun pearson(xs: List<Double>, ys: List<Double>): Double? {
        if (xs.size != ys.size || xs.size < 4) return null
        val mx = xs.average()
        val my = ys.average()
        var num = 0.0
        var dx = 0.0
        var dy = 0.0
        for (i in xs.indices) {
            val a = xs[i] - mx
            val b = ys[i] - my
            num += a * b
            dx += a * a
            dy += b * b
        }
        if (dx <= 1e-9 || dy <= 1e-9) return null
        return num / sqrt(dx * dy)
    }

    // -------------------------------------------------------------------------------------------------
    // Per-user ridge regression on standardized features
    // features: [eveningHr, afternoonHr, restingHr, activeMinutes, lateSteps, lateVigorousMinutes]
    // -------------------------------------------------------------------------------------------------

    private fun featureVector(f: DayFeatures): DoubleArray = doubleArrayOf(
        f.eveningHr ?: Double.NaN,
        f.afternoonHr ?: Double.NaN,
        (f.restingProxyHr ?: 0).toDouble().let { if (f.restingProxyHr == null) Double.NaN else it },
        f.activeMinutes.toDouble(),
        f.lateSteps.toDouble(),
        f.lateVigorousMinutes.toDouble()
    )

    private class FittedModel(
        val targetMean: Double,
        val featureMeans: DoubleArray,
        val featureStds: DoubleArray,
        val betas: DoubleArray
    ) {
        fun predict(features: DoubleArray): Double {
            var out = targetMean
            for (i in betas.indices) {
                val x = if (features[i].isNaN()) featureMeans[i] else features[i]
                out += betas[i] * (x - featureMeans[i]) / featureStds[i]
            }
            return out
        }
    }

    private fun fitRidge(records: List<NightRecord>, targets: List<Double>): FittedModel? {
        if (records.size < 8) return null
        val n = records.size
        val p = 6
        val xs = records.map { f -> val v = featureVector(f.features); DoubleArray(p) { if (v[it].isNaN()) 0.0 else v[it] } }
        // replace NaNs with column medians before standardization
        val medians = DoubleArray(p) { j ->
            median(records.map { featureVector(it.features)[j] }.filter { !it.isNaN() }) ?: 0.0
        }
        val filled = records.map { r ->
            val v = featureVector(r.features)
            DoubleArray(p) { if (v[it].isNaN()) medians[it] else v[it] }
        }
        val means = DoubleArray(p) { j -> filled.map { it[j] }.average() }
        val stds = DoubleArray(p) { j ->
            val m = means[j]
            val sd = sqrt(filled.map { (it[j] - m) * (it[j] - m) }.average())
            if (sd < 1e-6) 1.0 else sd
        }
        val yMean = targets.average()
        // Normal equations in standardized space: (ZtZ + lambda I) b = Zt (y - yMean)
        val lambda = 1.0
        val ata = Array(p) { DoubleArray(p) }
        val atb = DoubleArray(p)
        for (r in 0 until n) {
            val z = DoubleArray(p) { filled[r][it] }
            for (i in 0 until p) z[i] = (filled[r][i] - means[i]) / stds[i]
            val yc = targets[r] - yMean
            for (i in 0 until p) {
                atb[i] += z[i] * yc
                for (j in 0 until p) ata[i][j] += z[i] * z[j]
            }
        }
        for (i in 0 until p) ata[i][i] += lambda
        val betas = solveLinear(ata, atb) ?: return null
        return FittedModel(yMean, means, stds, betas)
    }

    private fun solveLinear(aIn: Array<DoubleArray>, bIn: DoubleArray): DoubleArray? {
        val n = bIn.size
        val a = Array(n) { aIn[it].copyOf() }
        val b = bIn.copyOf()
        for (col in 0 until n) {
            var pivot = col
            for (row in col + 1 until n) {
                if (abs(a[row][col]) > abs(a[pivot][col])) pivot = row
            }
            if (abs(a[pivot][col]) < 1e-12) return null
            if (pivot != col) {
                val tmp = a[col]; a[col] = a[pivot]; a[pivot] = tmp
                val tb = b[col]; b[col] = b[pivot]; b[pivot] = tb
            }
            for (row in col + 1 until n) {
                val factor = a[row][col] / a[col][col]
                if (factor == 0.0) continue
                for (k in col until n) a[row][k] -= factor * a[col][k]
                b[row] -= factor * b[col]
            }
        }
        val x = DoubleArray(n)
        for (row in n - 1 downTo 0) {
            var sum = b[row]
            for (k in row + 1 until n) sum -= a[row][k] * x[k]
            if (abs(a[row][row]) < 1e-12) return null
            x[row] = sum / a[row][row]
        }
        return x
    }

    // -------------------------------------------------------------------------------------------------
    // Prediction
    // -------------------------------------------------------------------------------------------------

    /**
     * @param hrForecastTimesFm predicted 15-min HR buckets (optional) starting at [hrForecastStartMs]
     * @param hrForecastStartMs start time of the first forecast bucket
     */
    fun predict(
        a: Analytics.Analysis,
        hrForecastTimesFm: FloatArray?,
        hrForecastStartMs: Long,
        nowMs: Long = System.currentTimeMillis()
    ): SleepPrediction {
        val records = buildNightRecords(a)
        val todayStart = Analytics.startOfDay(nowMs)
        val todayF = dayFeatures(a.normalized, todayStart)
        val hist = records

        // --- baselines (personal RECENCY-weighted medians; variable/student schedule) ---
        // Population priors only when there is no history yet.
        val baseDuration = weightedMedian(hist.map { it.durationMinutes.toDouble() to it.session.endMs }) ?: 450.0 // 7.5 h
        val baseDeep = weightedMedian(hist.map { it.deepMinutes.toDouble() to it.session.endMs }) ?: 90.0
        val baseDeepFrac = if (baseDuration > 0) (baseDeep / baseDuration).coerceIn(0.10, 0.35) else 0.20
        val typicalEveningHr = weightedMedian(
            hist.mapNotNull { r -> r.features.eveningHr?.let { it to r.session.endMs } }
        ) ?: todayF.eveningHr
        val typicalRestingHr = weightedMedian(
            hist.mapNotNull { r -> r.features.restingProxyHr?.toDouble()?.let { it to r.session.endMs } }
        ) ?: a.days.mapNotNull { it.minHr?.toDouble() }.let { median(it) }
        val typicalActive = weightedMedian(hist.map { it.features.activeMinutes.toDouble() to it.session.endMs }) ?: 180.0

        // --- tonight's predicted evening HR ---
        val predictedEveningHr: Double? = when {
            hrForecastTimesFm != null -> eveningHrFromForecast(hrForecastTimesFm, hrForecastStartMs, todayStart)
            todayF.eveningHr != null -> todayF.eveningHr
            else -> typicalEveningHr
        }
        val eveningDev = if (predictedEveningHr != null && typicalEveningHr != null)
            predictedEveningHr - typicalEveningHr else 0.0
        val restDev = if (todayF.restingProxyHr != null && typicalRestingHr != null)
            todayF.restingProxyHr - typicalRestingHr else 0.0
        val activeDev = todayF.activeMinutes - typicalActive

        val explanations = mutableListOf<String>()
        if (hist.size >= 2) {
            explanations.add("Baselines are recency-weighted (7-day half-life) — recent nights count more (variable schedule mode).")
        }

        // --- heuristic-prior formula ---
        var duration = baseDuration
        var deep = baseDeep
        fun clamp(v: Double, lo: Double, hi: Double) = max(lo, min(hi, v))

        val dEvening = clamp(-2.0 * eveningDev, -60.0, 60.0)
        duration += dEvening
        deep += clamp(-1.2 * eveningDev, -30.0, 30.0)
        if (abs(eveningDev) >= 1.0) {
            explanations.add(
                "Evening HR ${predictedEveningHr?.roundToInt()} bpm vs your typical ${typicalEveningHr?.roundToInt()} bpm " +
                    "(${if (eveningDev >= 0) "+" else ""}${eveningDev.roundToInt()}): ${dEvening.roundToInt()} min on sleep duration."
            )
        }

        val dRest = clamp(-3.0 * restDev, -45.0, 45.0)
        duration += dRest
        deep += clamp(-1.5 * restDev, -25.0, 25.0)
        if (abs(restDev) >= 1.0) {
            explanations.add(
                "Today's lowest HR ${todayF.restingProxyHr} bpm vs typical ${typicalRestingHr?.roundToInt()} bpm " +
                    "(${if (restDev >= 0) "+" else ""}${restDev.roundToInt()}): ${dRest.roundToInt()} min."
            )
        }

        val dActive = clamp(0.05 * activeDev, -30.0, 30.0)
        duration += dActive
        deep += clamp(0.03 * activeDev, -20.0, 20.0)
        if (abs(activeDev) >= 20) {
            explanations.add(
                "Active minutes today ${todayF.activeMinutes} vs typical ${typicalActive.roundToInt()}: " +
                    "${dActive.roundToInt()} min (daytime activity slightly deepens sleep)."
            )
        }

        if (todayF.lateVigorousMinutes >= 10) {
            duration -= 15.0
            explanations.add("Vigorous effort late evening (${todayF.lateVigorousMinutes} min ≥120 bpm after 19:00): −15 min, later onset.")
        } else if (todayF.lateSteps > 600) {
            duration -= 10.0
            explanations.add("High evening step load (${todayF.lateSteps} steps after 19:00): −10 min.")
        }

        // --- per-user regression blend ---
        var modeLabel = "Formula heuristic (population priors on your baselines)"
        val n = hist.size
        if (n >= 10) {
            val tonightFeatures = todayF.copy(
                eveningHr = predictedEveningHr ?: todayF.eveningHr,
                afternoonHr = todayF.afternoonHr
            )
            val fv = featureVector(tonightFeatures)
            val durFit = fitRidge(hist, hist.map { it.durationMinutes.toDouble() })
            val deepFit = fitRidge(hist, hist.map { it.deepMinutes.toDouble() })
            var blended = false
            if (durFit != null) {
                val reg = durFit.predict(fv)
                duration = if (n >= 21) reg else 0.5 * duration + 0.5 * reg
                blended = true
            }
            if (deepFit != null) {
                val reg = deepFit.predict(fv)
                deep = if (n >= 21) reg else 0.5 * deep + 0.5 * reg
                blended = true
            }
            if (blended) {
                modeLabel = if (n >= 21) "Your personalized regression ($n nights)"
                else "Heuristic + your regression, 50/50 blend ($n nights)"
                explanations.add("Coefficients refit from your last $n nights (ridge regression).")
            }
        }

        duration = clamp(duration, 240.0, 600.0)
        val deepClamped = clamp(deep, duration * 0.05, duration * 0.45)
        val light = (duration - deepClamped).roundToInt()
        val deepI = deepClamped.roundToInt()
        val totalI = deepI + light

        // --- onset / wake clock times ---
        val onsetBaseWrapped = weightedMedian(
            hist.map { onsetMinutesWrapped(it.session.startMs).toDouble() to it.session.endMs }
        ) ?: (23 * 60 + 30).toDouble()
        val wakeBase = weightedMedian(
            hist.map { timeOfDayMinutes(it.session.endMs).toDouble() to it.session.endMs }
        ) ?: (7 * 60).toDouble()
        val onsetAdj = clamp(1.5 * eveningDev, -45.0, 45.0) +
            if (todayF.lateVigorousMinutes >= 10) 15.0 else 0.0
        val onsetWrapped = onsetBaseWrapped + onsetAdj
        val onsetMs = todayStart + (onsetWrapped * 60_000).toLong()
        val wakeComputed = onsetMs + totalI * 60_000L
        // Anchor wake to your usual wake clock time, pulled halfway if formula disagrees strongly.
        val wakeDayStart = Analytics.startOfDay(wakeComputed) // calendar date of the computed wake
        val wakeTypicalMs = wakeDayStart + (wakeBase * 60_000).toLong()
        val driftMin = (wakeComputed - wakeTypicalMs) / 60000.0
        val wakeMs = if (abs(driftMin) > 90) wakeComputed - (driftMin * 60000 / 2).toLong() else wakeComputed

        // --- correlations (shown when >=5 nights) ---
        val correlations = linkedMapOf<String, Double>()
        if (n >= 5) {
            fun corr(get: (DayFeatures) -> Double?, target: (NightRecord) -> Double): Double? {
                val pairs = hist.mapNotNull { r -> get(r.features)?.let { it to target(r) } }
                return pearson(pairs.map { it.first }, pairs.map { it.second })
            }
            corr({ it.eveningHr }, { it.durationMinutes.toDouble() })?.let { correlations["Evening HR ↔ sleep duration"] = it }
            corr({ it.eveningHr }, { it.deepMinutes.toDouble() })?.let { correlations["Evening HR ↔ deep sleep"] = it }
            corr({ it.restingProxyHr?.toDouble() }, { it.durationMinutes.toDouble() })?.let { correlations["Resting HR ↔ sleep duration"] = it }
            corr({ it.activeMinutes.toDouble() }, { it.deepMinutes.toDouble() })?.let { correlations["Active minutes ↔ deep sleep"] = it }
            corr({ it.afternoonHr }, { it.durationMinutes.toDouble() })?.let { correlations["Afternoon HR ↔ sleep duration"] = it }
        }

        return SleepPrediction(
            onsetMs = onsetMs,
            wakeMs = wakeMs,
            totalMinutes = totalI,
            deepMinutes = deepI,
            lightMinutes = light,
            predictedEveningHr = predictedEveningHr,
            typicalEveningHr = typicalEveningHr,
            modeLabel = modeLabel,
            explanations = explanations,
            correlations = correlations,
            nightsUsed = n
        )
    }

    /** Average predicted HR over tonight's 18:00–22:00 window from a 15-min TimesFM HR forecast. */
    fun eveningHrFromForecast(forecast: FloatArray, forecastStartMs: Long, todayStartMs: Long): Double? {
        val from = todayStartMs + EVENING_START * 60_000L
        val to = todayStartMs + EVENING_END * 60_000L
        val vals = mutableListOf<Double>()
        forecast.forEachIndexed { i, v ->
            val t = forecastStartMs + i * TimesFmRunner.BUCKET_MINUTES * 60_000L
            if (t in from until to && v.isFinite()) vals.add(v.toDouble())
        }
        return if (vals.isEmpty()) null else vals.average()
    }
}

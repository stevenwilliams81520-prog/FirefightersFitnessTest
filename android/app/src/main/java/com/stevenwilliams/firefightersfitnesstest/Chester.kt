package com.stevenwilliams.firefightersfitnesstest

import kotlin.math.roundToInt

/** Step heights supported by the Chester Step Test. */
enum class StepHeight(val cm: Int, val costs: DoubleArray) {
    CM15(15, doubleArrayOf(11.0, 14.0, 18.0, 21.0, 25.0)),
    CM20(20, doubleArrayOf(12.0, 17.0, 21.0, 25.0, 29.0)),
    CM25(25, doubleArrayOf(14.0, 19.0, 24.0, 28.0, 33.0)),
    CM30(30, doubleArrayOf(16.0, 21.0, 27.0, 32.0, 37.0));

    val label: String get() = if (this == CM30) "30 cm (recommended)" else "$cm cm"

    companion object {
        fun fromCm(cm: Int): StepHeight = entries.firstOrNull { it.cm == cm } ?: CM30
    }
}

/** How the age-predicted maximum heart rate is worked out. */
enum class MaxHRFormula(val key: String, val title: String, val detail: String) {
    TANAKA_OVER_40(
        "tanakaOver40", "Automatic by age",
        "Under 40 uses 220 − age. From 40 uses Tanaka (208 − 0.7 × age). This switches automatically from your age."
    ),
    CLASSIC("classic", "220 − age", "220 − age at every age."),
    TANAKA("tanaka", "Tanaka (208 − 0.7 × age)", "Tanaka (208 − 0.7 × age) at every age.");

    fun usesTanaka(age: Int): Boolean = this == TANAKA || (this == TANAKA_OVER_40 && age >= 40)

    fun maxHR(age: Int): Int =
        if (usesTanaka(age)) (208 - 0.7 * age).roundToInt() else 220 - age

    /** Plain-English line saying which formula applies at this age. */
    fun explain(age: Int): String =
        if (usesTanaka(age)) "Age $age: Tanaka, 208 − 0.7 × $age = ${maxHR(age)} bpm."
        else "Age $age: 220 − $age = ${maxHR(age)} bpm."

    companion object {
        fun fromKey(key: String?): MaxHRFormula = entries.firstOrNull { it.key == key } ?: TANAKA_OVER_40
    }
}

data class ChesterResult(
    val vo2max: Double,
    val slope: Double,
    val intercept: Double,
    val pointsUsed: Int,
    val r2: Double
)

object Chester {
    val stepRates = intArrayOf(15, 20, 25, 30, 35)   // steps per minute, stages 1–5
    const val STAGE_SECONDS = 120.0
    const val DEFAULT_STANDARD = 42.3                 // common UK firefighter standard, ml/kg/min

    fun maxHR(age: Int, formula: MaxHRFormula): Int = formula.maxHR(age)
    fun stopHR(age: Int, formula: MaxHRFormula): Int = (maxHR(age, formula) * 0.8).roundToInt()

    /** Line of best fit through (oxygen cost, heart rate), extended to age-predicted max heart rate. */
    fun estimate(age: Int, height: StepHeight, stageHR: List<Int?>, formula: MaxHRFormula): ChesterResult? {
        val costs = height.costs
        val xs = ArrayList<Double>()
        val ys = ArrayList<Double>()
        for (i in 0 until minOf(5, stageHR.size)) {
            val hr = stageHR[i]
            if (hr != null && hr > 0) { xs.add(costs[i]); ys.add(hr.toDouble()) }
        }
        if (xs.size < 2) return null
        val n = xs.size.toDouble()
        val mx = xs.sum() / n
        val my = ys.sum() / n
        var sxy = 0.0; var sxx = 0.0; var syy = 0.0
        for (k in xs.indices) {
            sxy += (xs[k] - mx) * (ys[k] - my)
            sxx += (xs[k] - mx) * (xs[k] - mx)
            syy += (ys[k] - my) * (ys[k] - my)
        }
        if (sxx <= 0) return null
        val slope = sxy / sxx
        if (slope <= 0) return null
        val intercept = my - slope * mx
        val vo2 = (maxHR(age, formula) - intercept) / slope
        val r2 = if (syy > 0) (sxy * sxy) / (sxx * syy) else 1.0
        return ChesterResult(vo2, slope, intercept, xs.size, r2)
    }

    /** "42" for whole numbers, "42.3" otherwise. */
    fun formatStandard(v: Double): String =
        if (Math.rint(v) == v) v.toInt().toString() else String.format(java.util.Locale.UK, "%.1f", v)
}

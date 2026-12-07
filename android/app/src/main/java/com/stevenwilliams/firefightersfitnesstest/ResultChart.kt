package com.stevenwilliams.firefightersfitnesstest

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.view.View
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Heart rate against oxygen cost: the stage readings, the line of best fit
 * extended to max heart rate, the 80% stop line and the pass mark.
 */
class ResultChart(context: Context, private val theme: Palette) : View(context) {
    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11 * d; color = theme.secondary }

    var costs = DoubleArray(5)
    var hrs: List<Int?> = emptyList()
    var result: ChesterResult? = null
    var maxHR = 0.0
    var stopHR = 0.0
    var standard = 42.3

    override fun onDraw(canvas: Canvas) {
        val r = result ?: return
        val pts = (0 until 5).mapNotNull { i -> hrs.getOrNull(i)?.let { costs[i] to it.toDouble() } }
        val left = 36 * d; val right = 10 * d; val top = 16 * d; val bottom = 30 * d
        val w = width - left - right; val h = height - top - bottom
        if (w <= 0 || h <= 0) return

        val xMin = floor((costs[0] - 4) / 10) * 10
        val xMax = max(ceil((max(r.vo2max, standard) + 4) / 10) * 10, xMin + 20)
        val lowest = min(pts.minOfOrNull { it.second } ?: maxHR, r.intercept + r.slope * xMin)
        val yMin = floor((lowest - 10) / 20) * 20
        val yMax = ceil((maxHR + 10) / 20) * 20
        fun X(x: Double) = (left + (x - xMin) / (xMax - xMin) * w).toFloat()
        fun Y(y: Double) = (top + (yMax - y) / (yMax - yMin) * h).toFloat()

        // Grid and axis labels
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1 * d
        paint.pathEffect = null
        paint.color = theme.grid
        text.textAlign = Paint.Align.CENTER
        var x = xMin
        while (x <= xMax) {
            canvas.drawLine(X(x), top, X(x), top + h, paint)
            canvas.drawText(x.toInt().toString(), X(x), top + h + 14 * d, text)
            x += 10
        }
        text.textAlign = Paint.Align.RIGHT
        var y = yMin
        while (y <= yMax) {
            canvas.drawLine(left, Y(y), left + w, Y(y), paint)
            canvas.drawText(y.toInt().toString(), left - 5 * d, Y(y) + 4 * d, text)
            y += 20
        }
        text.textAlign = Paint.Align.CENTER
        canvas.drawText("Oxygen cost (ml/kg/min)", left + w / 2, height - 2 * d, text)

        // Pass mark
        paint.strokeWidth = 1.5f * d
        paint.color = theme.green
        paint.pathEffect = DashPathEffect(floatArrayOf(2 * d, 4 * d), 0f)
        canvas.drawLine(X(standard), top, X(standard), top + h, paint)
        // 80% stop line
        paint.color = theme.orange
        paint.pathEffect = DashPathEffect(floatArrayOf(5 * d, 4 * d), 0f)
        canvas.drawLine(left, Y(stopHR), left + w, Y(stopHR), paint)
        // Max heart rate
        paint.color = theme.text
        paint.pathEffect = null
        canvas.drawLine(left, Y(maxHR), left + w, Y(maxHR), paint)
        text.textAlign = Paint.Align.LEFT
        text.color = theme.text
        canvas.drawText("Max ${maxHR.toInt()}", left + 4 * d, Y(maxHR) - 4 * d, text)
        text.color = theme.green
        canvas.drawText(Chester.formatStandard(standard), X(standard) + 4 * d, top + h - 6 * d, text)
        text.color = theme.secondary

        // Line of best fit to max heart rate
        paint.color = theme.accent
        paint.strokeWidth = 2.5f * d
        canvas.drawLine(X(xMin), Y(r.intercept + r.slope * xMin), X(r.vo2max), Y(maxHR), paint)

        // Readings and the estimate
        paint.style = Paint.Style.FILL
        paint.color = theme.text
        pts.forEach { (px, py) -> canvas.drawCircle(X(px), Y(py), 4.5f * d, paint) }
        paint.color = theme.accent
        canvas.drawCircle(X(r.vo2max), Y(maxHR), 6.5f * d, paint)
    }
}

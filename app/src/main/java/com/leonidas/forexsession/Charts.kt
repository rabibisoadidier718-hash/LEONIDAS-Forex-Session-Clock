package com.leonidas.forexsession

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import java.util.Locale

private val grid = Color.argb(70, 120, 140, 165)
private val label = Color.rgb(115, 130, 150)

private fun View.unit(value: Int) = value * resources.displayMetrics.density

private fun short(v: Double) = String.format(Locale.US, "%,.0f", v)

/** Cercle du taux de réussite : gagnants, perdants, neutres. */
class DonutView(
    context: Context,
    private val wins: Int,
    private val losses: Int,
    private val even: Int,
    private val textColor: Int
) : View(context) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        val size = minOf(width, height).toFloat()
        val stroke = unit(14)
        val box = RectF(
            (width - size) / 2 + stroke, stroke,
            (width + size) / 2 - stroke, size - stroke
        )
        val total = wins + losses + even
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = stroke
        paint.color = grid
        canvas.drawArc(box, 0f, 360f, false, paint)
        var start = -90f
        listOf(
            wins to Color.rgb(50, 210, 140),
            losses to Color.rgb(245, 85, 100),
            even to label
        ).forEach { (value, color) ->
            if (total > 0 && value > 0) {
                val sweep = 360f * value / total
                paint.color = color
                canvas.drawArc(box, start, sweep, false, paint)
                start += sweep
            }
        }
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.color = textColor
        paint.textSize = unit(24)
        val rate = if (total > 0) String.format(Locale.US, "%.1f %%", wins * 100.0 / total) else "—"
        canvas.drawText(rate, width / 2f, size / 2 + unit(4), paint)
        paint.color = label
        paint.textSize = unit(11)
        canvas.drawText("de réussite", width / 2f, size / 2 + unit(20), paint)
    }
}

/** Courbe remplie avec échelle min / max et dates de début et de fin. */
class LineChartView(
    context: Context,
    private val values: List<Double>,
    private val color: Int,
    private val firstLabel: String,
    private val lastLabel: String
) : View(context) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        paint.textSize = unit(10)
        if (values.size < 2) {
            paint.color = label
            paint.textAlign = Paint.Align.CENTER
            paint.style = Paint.Style.FILL
            canvas.drawText("Pas encore de données", width / 2f, height / 2f, paint)
            return
        }
        var low = values.minOrNull() ?: 0.0
        var high = values.maxOrNull() ?: 0.0
        if (low == high) {
            low -= 1.0
            high += 1.0
        }
        val left = unit(4)
        val right = width - unit(4)
        val top = unit(16)
        val bottom = height - unit(28)
        fun x(i: Int) = left + (right - left) * i / (values.size - 1)
        fun y(v: Double) = bottom - ((v - low) / (high - low)).toFloat() * (bottom - top)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = unit(1)
        paint.color = grid
        canvas.drawLine(left, top, right, top, paint)
        canvas.drawLine(left, bottom, right, bottom, paint)

        val line = Path()
        val fill = Path()
        fill.moveTo(left, bottom)
        values.forEachIndexed { i, v ->
            if (i == 0) line.moveTo(x(i), y(v)) else line.lineTo(x(i), y(v))
            fill.lineTo(x(i), y(v))
        }
        fill.lineTo(right, bottom)
        fill.close()
        paint.style = Paint.Style.FILL
        paint.color = color
        paint.alpha = 40
        canvas.drawPath(fill, paint)
        paint.alpha = 255
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = unit(2)
        canvas.drawPath(line, paint)

        paint.style = Paint.Style.FILL
        paint.color = label
        paint.textAlign = Paint.Align.LEFT
        canvas.drawText(short(high), left, top - unit(4), paint)
        canvas.drawText(short(low), left, bottom + unit(12), paint)
        canvas.drawText(firstLabel, left, height - unit(3), paint)
        paint.textAlign = Paint.Align.RIGHT
        canvas.drawText(lastLabel, right, height - unit(3), paint)
    }
}

/** Barres mensuelles : vertes au-dessus de zéro, rouges en dessous. */
class BarChartView(context: Context, private val bars: List<Pair<String, Double>>) : View(context) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = unit(10)
        if (bars.isEmpty()) {
            paint.color = label
            canvas.drawText("Pas encore de données", width / 2f, height / 2f, paint)
            return
        }
        val high = maxOf(0.0, bars.maxOf { it.second })
        val low = minOf(0.0, bars.minOf { it.second })
        val range = if (high - low > 0) high - low else 1.0
        val top = unit(16)
        val bottom = height - unit(32)
        val zero = bottom - ((0.0 - low) / range).toFloat() * (bottom - top)
        val slot = width.toFloat() / bars.size

        bars.forEachIndexed { i, (name, value) ->
            val center = slot * i + slot / 2
            val half = minOf(slot * 0.3f, unit(22))
            val end = bottom - ((value - low) / range).toFloat() * (bottom - top)
            paint.color = if (value >= 0) Color.rgb(50, 210, 140) else Color.rgb(245, 85, 100)
            canvas.drawRect(center - half, minOf(zero, end), center + half, maxOf(zero, end), paint)
            canvas.drawText(short(value), center, if (value >= 0) end - unit(4) else end + unit(12), paint)
            paint.color = label
            canvas.drawText(name, center, height - unit(4), paint)
        }
        paint.color = grid
        paint.strokeWidth = unit(1)
        canvas.drawLine(0f, zero, width.toFloat(), zero, paint)
    }
}

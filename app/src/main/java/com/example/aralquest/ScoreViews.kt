package com.example.aralquest

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.LinearGradient
import android.graphics.Path
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import kotlin.math.min

/** Draws an actual result; values come from the completed attempt. */
class ScoreRing(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var value = 0
    private var total = 0

    fun update(score: Int, questions: Int) {
        value = score
        total = questions
        contentDescription = "$score out of $questions correct"
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val d = resources.displayMetrics.density
        val radius = min(width, height) / 2f - 9 * d
        if (radius <= 0) return
        val cx = width / 2f
        val cy = height / 2f
        val bounds = RectF(cx-radius, cy-radius, cx+radius, cy+radius)
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = 9 * d
        paint.color = Color.parseColor("#C7E9C0")
        canvas.drawCircle(cx, cy, radius, paint)
        paint.color = Color.parseColor("#2B8146")
        val angle = if (total > 0) value * 360f / total else 0f
        canvas.drawArc(bounds, -90f, angle, false, paint)
        paint.style = Paint.Style.FILL
        paint.color = Color.parseColor("#163F2B")
        paint.textSize = 19 * resources.displayMetrics.scaledDensity
        paint.typeface = AppFonts.bold(context)
        paint.textAlign = Paint.Align.CENTER
        canvas.drawText("$value/$total", cx, cy-(paint.ascent()+paint.descent())/2, paint)
    }
}

/** Draws actual filtered attempts, oldest to newest, with a fading area fill. */
class ScoreTrend(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var scores: List<Int> = emptyList()
    private var axisMax = 100
    private var percentage = true

    fun update(values: List<Int>, maxValue: Int, showPercent: Boolean = false) {
        scores = values.toList()
        axisMax = maxValue.coerceAtLeast(1)
        percentage = showPercent
        val unit = if (percentage) "%" else "/$axisMax"
        contentDescription = if (scores.isEmpty()) "No quiz attempts found" else
            "Recent scores, oldest to newest: " + scores.joinToString { "$it$unit" }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (scores.isEmpty()) return
        val d = resources.displayMetrics.density
        paint.textSize = 11 * resources.displayMetrics.scaledDensity
        paint.typeface = AppFonts.medium(context)
        paint.shader = null
        paint.style = Paint.Style.FILL
        val suffix = if (percentage) "%" else ""
        val left = paint.measureText("$axisMax$suffix") + 13*d
        val right = width - 14*d
        val top = 14*d
        val bottom = height - 30*d
        if (right <= left || bottom <= top) return
        paint.textAlign = Paint.Align.RIGHT

        // The six question-count choices are multiples of five; percentages use 20% steps.
        val step = (axisMax / 5).coerceAtLeast(1)
        for (score in 0..axisMax step step) {
            val y = bottom - (bottom-top) * score / axisMax.toFloat()
            paint.color = Color.parseColor("#DCECDD")
            paint.strokeWidth = d
            canvas.drawLine(left, y, right, y, paint)
            paint.color = Color.parseColor("#4C6252")
            canvas.drawText("$score$suffix", left-7*d, y-(paint.ascent()+paint.descent())/2, paint)
        }

        val positions = scores.mapIndexed { i, v ->
            val x = if (scores.size == 1) (left+right)/2 else left+(right-left)*i/(scores.size-1)
            val y = bottom-(bottom-top)*v.coerceIn(0, axisMax)/axisMax.toFloat()
            x to y
        }

        if (positions.size > 1) {
            val line = Path().apply {
                moveTo(positions.first().first, positions.first().second)
                positions.drop(1).forEach { (x, y) -> lineTo(x, y) }
            }
            val area = Path(line).apply {
                lineTo(positions.last().first, bottom)
                lineTo(positions.first().first, bottom)
                close()
            }
            paint.style = Paint.Style.FILL
            paint.color = Color.WHITE
            paint.shader = LinearGradient(
                0f, top, 0f, bottom,
                intArrayOf(Color.parseColor("#9974C476"), Color.parseColor("#0041AB5D")),
                null, Shader.TileMode.CLAMP
            )
            canvas.drawPath(area, paint)
            paint.shader = null

            paint.color = Color.parseColor("#2B8146")
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2.5f*d
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeJoin = Paint.Join.ROUND
            canvas.drawPath(line, paint)
        }

        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        val pointSpacing = if (scores.size <= 1) right-left else (right-left)/(scores.size-1)
        val labelWidth = paint.measureText("Q${scores.size}") + 6*d
        val labelStep = kotlin.math.ceil(labelWidth / pointSpacing).toInt().coerceAtLeast(1)
        positions.forEachIndexed { i, point ->
            paint.color = Color.parseColor("#2B8146")
            canvas.drawCircle(point.first, point.second, 4.5f*d, paint)
            paint.color = Color.WHITE
            canvas.drawCircle(point.first, point.second, 2*d, paint)
            // Keep X-axis labels readable on smaller phones; draw every actual point.
            if (i == positions.lastIndex || (i % labelStep == 0 && positions.lastIndex-i >= labelStep)) {
                paint.color = Color.parseColor("#4C6252")
                canvas.drawText("Q${i+1}", point.first, bottom+19*d, paint)
            }
        }
    }
}

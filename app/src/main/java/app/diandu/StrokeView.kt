package app.diandu

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.view.View
import android.view.animation.LinearInterpolator

internal class StrokeView(context: Context, private val ink: Int, private val accent: Int) : View(context) {
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 44f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val tip = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
    private val position = FloatArray(2)
    private val trace = Path()
    private var paths = emptyList<Path>()
    private var current = 0
    private var drawing = false
    private var animation: ValueAnimator? = null

    fun stop() {
        animation?.cancel()
        animation = null
        visibility = GONE
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    fun play(data: String, status: (String) -> Unit, finish: () -> Unit) {
        paths = data.split('|').map { stroke ->
            val points = stroke.split(' ').map(String::toFloat)
            Path().apply {
                moveTo(points[0], points[1])
                for (i in 2 until points.size step 2) lineTo(points[i], points[i + 1])
            }
        }
        val measures = paths.map { PathMeasure(it, false) }
        // Allow time to see short dots and lift the pen between strokes.
        val times = measures.map { (it.length * 1.2f).toInt().coerceAtLeast(350) }
        val ends = times.runningFold(0) { elapsed, time -> elapsed + time + 220 }
        visibility = VISIBLE
        current = -1
        animation = ValueAnimator.ofInt(0, ends.last() + 750).apply {
            duration = (ends.last() + 750).toLong()
            interpolator = LinearInterpolator()
            addUpdateListener {
                val elapsed = it.animatedValue as Int
                val index = ends.indexOfLast { end -> end <= elapsed }
                if (current != index) {
                    current = index
                    status(if (index == paths.size) "Complete" else "Stroke ${index + 1} / ${paths.size}")
                }
                drawing = index < paths.size && elapsed - ends[index] < times[index]
                if (drawing) {
                    val measure = measures[index]
                    val distance = measure.length * (elapsed - ends[index]) / times[index]
                    trace.rewind()
                    measure.getSegment(0f, distance, trace, true)
                    measure.getPosTan(distance, position, null)
                }
                invalidate()
                if (elapsed == ends.last() + 750) finish()
            }
        }
        animation?.start()
    }

    override fun onDraw(canvas: Canvas) {
        val scale = minOf(width, height) * 0.88f / 1024
        canvas.translate(width / 2f, height / 2f)
        canvas.scale(scale, scale)
        canvas.translate(-512f, -512f)
        pen.color = ink
        paths.forEachIndexed { index, path ->
            pen.alpha = if (index < current || (index == current && !drawing)) 255 else 45
            canvas.drawPath(path, pen)
        }
        if (drawing) {
            pen.color = accent
            canvas.drawPath(trace, pen)
            canvas.drawCircle(position[0], position[1], 35f, tip)
        }
    }
}

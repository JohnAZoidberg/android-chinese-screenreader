package app.diandu

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import java.util.Locale
import android.view.MotionEvent
import android.view.View

class WritingPad(context: Context, ink: Int, rule: Int, private val paper: Int) : View(context) {
    private val grid = RectF()
    private val reference = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ink
        alpha = 46
        textLocale = if (Prefs.traditional(context)) Locale.TAIWAN else Locale.SIMPLIFIED_CHINESE
    }
    private val bounds = android.graphics.Rect()
    private var character: String? = null

    fun setReference(char: String?, font: Typeface) {
        character = char
        reference.typeface = font
        measureReference()
        invalidate()
    }

    private fun measureReference() {
        val char = character ?: return
        if (grid.isEmpty) return
        reference.textSize = grid.width() * 0.94f
        reference.getTextBounds(char, 0, char.length, bounds)
    }

    private val guide = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = rule
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density
    }
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ink
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val strokes = mutableListOf<Path>()
    private var active: Path? = null
    private var pointer = -1

    fun undo() {
        if (strokes.isNotEmpty()) strokes.removeAt(strokes.lastIndex)
        invalidate()
    }

    fun clear() {
        strokes.clear()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val side = minOf(w, h).toFloat()
        val x = (w - side) / 2
        val y = (h - side) / 2
        grid.set(x, y, x + side, y + side)
        measureReference()
        pen.strokeWidth = side * 0.024f
    }

    override fun onDraw(canvas: Canvas) {
        canvas.save()
        canvas.clipRect(grid)
        canvas.drawColor(paper)
        canvas.drawRect(grid, guide)
        canvas.drawLine(grid.left, grid.centerY(), grid.right, grid.centerY(), guide)
        canvas.drawLine(grid.centerX(), grid.top, grid.centerX(), grid.bottom, guide)
        canvas.drawLine(grid.left, grid.top, grid.right, grid.bottom, guide)
        canvas.drawLine(grid.left, grid.bottom, grid.right, grid.top, guide)
        character?.let {
            canvas.drawText(it, grid.centerX() - bounds.exactCenterX(),
                grid.centerY() - bounds.exactCenterY(), reference)
        }
        for (stroke in strokes) canvas.drawPath(stroke, pen)
        active?.let { canvas.drawPath(it, pen) }
        canvas.restore()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!grid.contains(event.x, event.y)) return false
                parent.requestDisallowInterceptTouchEvent(true)
                pointer = event.getPointerId(0)
                active = Path().apply {
                    moveTo(event.x, event.y)
                    rLineTo(0.01f, 0f) // A tap leaves a round dot.
                }
            }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val stroke = active ?: return true
                val i = event.findPointerIndex(pointer)
                if (i < 0) return true
                for (sample in 0 until event.historySize) {
                    stroke.lineTo(event.getHistoricalX(i, sample), event.getHistoricalY(i, sample))
                }
                stroke.lineTo(event.getX(i), event.getY(i))
                if (event.actionMasked != MotionEvent.ACTION_MOVE && event.actionIndex == i) {
                    strokes.add(stroke)
                    active = null
                }
            }
            MotionEvent.ACTION_CANCEL -> active = null
        }
        invalidate()
        return true
    }
}

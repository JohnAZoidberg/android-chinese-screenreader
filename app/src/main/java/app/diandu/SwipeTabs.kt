package app.diandu

import android.content.Context
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import kotlin.math.abs
import kotlin.math.sign

/**
 * Stacks one panel per tab and lets a horizontal drag move between them.
 * Vertical drags and taps still reach the panels; hidden panels stay
 * attached so they keep their scroll positions.
 */
class SwipeTabs(context: Context, private val onSwipe: (Int) -> Unit) : FrameLayout(context) {
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val flingVelocity = 400 * resources.displayMetrics.density
    private var current = 0
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var tracker: VelocityTracker? = null

    fun show(index: Int, animate: Boolean) {
        val previous = current
        current = index
        val w = width.toFloat()
        for (i in 0 until childCount) {
            val panel = getChildAt(i)
            panel.animate().cancel()
            if (i == index) {
                if (animate && w > 0f && panel.visibility != View.VISIBLE) {
                    panel.translationX = (index - previous).sign * w
                }
                panel.visibility = View.VISIBLE
                if (animate && w > 0f) slide(panel, 0f) else panel.translationX = 0f
            } else if (animate && w > 0f && panel.visibility == View.VISIBLE) {
                slide(panel, (i - index).sign * w) { panel.visibility = View.INVISIBLE }
            } else {
                panel.visibility = View.INVISIBLE
                panel.translationX = 0f
            }
        }
    }

    private fun slide(panel: View, x: Float, end: (() -> Unit)? = null) {
        panel.animate().translationX(x).setDuration(220).setInterpolator(DecelerateInterpolator())
            .withEndAction { end?.invoke() }.start()
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        track(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> if (startsDrag(event)) return true
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> recycle()
        }
        return false
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        track(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> if (dragging || startsDrag(event)) drag(event.x - downX)
            MotionEvent.ACTION_UP -> {
                if (dragging) settle(event.x - downX)
                recycle()
            }
            MotionEvent.ACTION_CANCEL -> {
                if (dragging) show(current, true)
                recycle()
            }
        }
        return true
    }

    private fun startsDrag(event: MotionEvent): Boolean {
        val dx = abs(event.x - downX)
        if (dx <= slop || dx <= abs(event.y - downY) * 1.5f) return false
        dragging = true
        parent?.requestDisallowInterceptTouchEvent(true)
        return true
    }

    private fun drag(offset: Float) {
        val w = width.toFloat()
        val neighbor = current - offset.sign.toInt()
        val hasNeighbor = offset != 0f && neighbor in 0 until childCount
        // Resist dragging past the first or last tab.
        val dx = if (hasNeighbor || offset == 0f) offset.coerceIn(-w, w) else offset / 3
        for (i in 0 until childCount) {
            val panel = getChildAt(i)
            panel.animate().cancel()
            when {
                i == current -> panel.translationX = dx
                hasNeighbor && i == neighbor -> {
                    panel.visibility = View.VISIBLE
                    panel.translationX = dx + (i - current) * w
                }
                else -> panel.visibility = View.INVISIBLE
            }
        }
    }

    private fun settle(offset: Float) {
        tracker?.computeCurrentVelocity(1000)
        val velocity = tracker?.xVelocity ?: 0f
        val direction = -offset.sign.toInt()
        val target = current + direction
        val flung = abs(velocity) > flingVelocity && velocity.sign == offset.sign
        dragging = false
        if (target in 0 until childCount && (abs(offset) > width / 3f || flung)) onSwipe(target)
        else show(current, true)
    }

    private fun track(event: MotionEvent) {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) recycle()
        (tracker ?: VelocityTracker.obtain().also { tracker = it }).addMovement(event)
    }

    private fun recycle() {
        tracker?.recycle()
        tracker = null
    }
}

package com.browsertoc.app.ui

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.widget.LinearLayout
import kotlin.math.abs

class SwipeableDockLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {

    var onTouchWake: (() -> Unit)? = null
    var onDragStart: (() -> Unit)? = null
    var onDragDelta: ((deltaY: Float) -> Unit)? = null
    var onDragEnd: ((velocityY: Float) -> Unit)? = null

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop * 1.25f
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var tracker: VelocityTracker? = null

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                onTouchWake?.invoke()
                downX = ev.rawX
                downY = ev.rawY
                dragging = false
                tracker?.recycle()
                tracker = VelocityTracker.obtain().apply { addMovement(ev) }
            }
            MotionEvent.ACTION_MOVE -> {
                tracker?.addMovement(ev)
                val dx = ev.rawX - downX
                val dy = ev.rawY - downY
                if (abs(dy) > touchSlop && abs(dy) > abs(dx) * 1.2f) {
                    dragging = true
                    downY = ev.rawY
                    parent?.requestDisallowInterceptTouchEvent(true)
                    onDragStart?.invoke()
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
                tracker?.recycle()
                tracker = null
            }
        }
        return false
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!dragging && event.actionMasked == MotionEvent.ACTION_DOWN) {
            onTouchWake?.invoke()
            return true
        }
        tracker?.addMovement(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (dragging) {
                    val delta = event.rawY - downY
                    onDragDelta?.invoke(delta)
                    translationY = (delta * 0.16f).coerceIn(-dp(28), dp(28))
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                tracker?.computeCurrentVelocity(1000)
                val vy = tracker?.yVelocity ?: 0f
                tracker?.recycle()
                tracker = null
                animate().translationY(0f).setDuration(150).start()
                if (dragging) {
                    dragging = false
                    onDragEnd?.invoke(vy)
                }
            }
        }
        return true
    }

    private fun dp(v: Int): Float = v * resources.displayMetrics.density
}

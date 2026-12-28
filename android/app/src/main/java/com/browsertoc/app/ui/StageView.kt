package com.browsertoc.app.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import androidx.core.content.ContextCompat
import com.browsertoc.app.R
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Universal vertical TikTok-style transition stage hosting either a native ReaderCardView
 * or a kept-alive WebView, with smooth 2-finger vertical swipe anywhere.
 */
class StageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : FrameLayout(context, attrs) {

    var swipeDownForNext: Boolean = true
    var twoFingerSwipeEnabled: Boolean = true

    var onRequestNavigate: ((offset: Int) -> Unit)? = null
    var onSwipeHaptic: (() -> Unit)? = null

    private val activeContainer = FrameLayout(context)
    private var currentView: View? = null
    private var animator: ValueAnimator? = null
    private var isAnimating = false

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var trackingTwo = false
    private var intercepted = false
    private var downAvgY = 0f
    private var downSpan = 0f
    private var tracker: VelocityTracker? = null
    private var dragDeltaY = 0f

    init {
        setBackgroundColor(ContextCompat.getColor(context, R.color.bt_bg_deep))
        clipChildren = true
        addView(activeContainer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    fun showView(view: View, animatedOffset: Int = 0) {
        if (currentView === view && animatedOffset == 0) return
        animator?.cancel()
        (view.parent as? ViewGroup)?.removeView(view)

        if (animatedOffset == 0 || currentView == null || height <= 0) {
            activeContainer.removeAllViews()
            activeContainer.translationY = 0f
            activeContainer.alpha = 1f
            activeContainer.addView(view, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            currentView = view
            return
        }

        val dir = if (swipeDownForNext) {
            if (animatedOffset > 0) 1f else -1f
        } else {
            if (animatedOffset > 0) -1f else 1f
        }
        val travel = height.toFloat() * 0.25f

        activeContainer.removeAllViews()
        activeContainer.addView(view, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        currentView = view
        activeContainer.translationY = -dir * travel
        activeContainer.alpha = 0.65f
        isAnimating = true

        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 210L
            interpolator = DecelerateInterpolator(2.0f)
            addUpdateListener { a ->
                val f = a.animatedValue as Float
                activeContainer.translationY = -dir * travel * (1f - f)
                activeContainer.alpha = 0.65f + 0.35f * f
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    activeContainer.translationY = 0f
                    activeContainer.alpha = 1f
                    isAnimating = false
                }
            })
            start()
        }
    }

    fun beginDrag() {
        if (isAnimating) return
        animator?.cancel()
        dragDeltaY = 0f
    }

    fun updateDrag(deltaY: Float) {
        if (height <= 0) return
        dragDeltaY = deltaY
        activeContainer.translationY = deltaY * 0.65f
        val frac = (abs(deltaY) / height.toFloat()).coerceIn(0f, 1f)
        activeContainer.alpha = 1f - frac * 0.35f
    }

    fun endDrag(velocityY: Float) {
        val threshold = height.toFloat().coerceAtLeast(1f) * 0.14f
        val commit = abs(dragDeltaY) > threshold || abs(velocityY) > 700f
        val dirMatches = velocityY == 0f || dragDeltaY == 0f || velocityY * dragDeltaY > 0f
        val sign = if (abs(dragDeltaY) > 8f) dragDeltaY else velocityY
        val offset = if (swipeDownForNext) (if (sign > 0f) 1 else -1) else (if (sign < 0f) 1 else -1)

        if (commit && dirMatches && abs(sign) > 4f) {
            onSwipeHaptic?.invoke()
            isAnimating = true
            val startY = activeContainer.translationY
            val endY = (if (sign > 0f) 1f else -1f) * height.toFloat() * 0.45f
            animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 140L
                interpolator = DecelerateInterpolator(1.8f)
                addUpdateListener { a ->
                    val f = a.animatedValue as Float
                    activeContainer.translationY = startY + (endY - startY) * f
                    activeContainer.alpha = 0.7f * (1f - f)
                }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        isAnimating = false
                        dragDeltaY = 0f
                        activeContainer.translationY = 0f
                        activeContainer.alpha = 1f
                        onRequestNavigate?.invoke(offset)
                    }
                })
                start()
            }
        } else {
            animator = ValueAnimator.ofFloat(activeContainer.translationY, 0f).apply {
                duration = 170L
                interpolator = DecelerateInterpolator(2.0f)
                addUpdateListener { a ->
                    activeContainer.translationY = a.animatedValue as Float
                    activeContainer.alpha = 1f
                }
                start()
            }
            dragDeltaY = 0f
        }
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (!twoFingerSwipeEnabled || isAnimating) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                intercepted = false
                trackingTwo = false
                tracker?.recycle()
                tracker = VelocityTracker.obtain().apply { addMovement(ev) }
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (ev.pointerCount == 2) {
                    trackingTwo = true
                    downAvgY = (ev.getY(0) + ev.getY(1)) * 0.5f
                    downSpan = hypot((ev.getX(1) - ev.getX(0)).toDouble(), (ev.getY(1) - ev.getY(0)).toDouble()).toFloat()
                }
            }
            MotionEvent.ACTION_MOVE -> {
                tracker?.addMovement(ev)
                if (trackingTwo && ev.pointerCount == 2) {
                    val avgY = (ev.getY(0) + ev.getY(1)) * 0.5f
                    val span = hypot((ev.getX(1) - ev.getX(0)).toDouble(), (ev.getY(1) - ev.getY(0)).toDouble()).toFloat()
                    val dy = avgY - downAvgY
                    val dSpan = abs(span - downSpan)
                    if (abs(dy) > touchSlop * 1.4f && abs(dy) > dSpan * 1.6f) {
                        intercepted = true
                        downAvgY = avgY
                        beginDrag()
                        return true
                    }
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (ev.pointerCount <= 2) trackingTwo = false
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                intercepted = false
                trackingTwo = false
                tracker?.recycle()
                tracker = null
            }
        }
        return false
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!intercepted) return super.onTouchEvent(event)
        tracker?.addMovement(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (trackingTwo && event.pointerCount >= 2) {
                    val avgY = (event.getY(0) + event.getY(1)) * 0.5f
                    updateDrag(avgY - downAvgY)
                }
            }
            MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                tracker?.computeCurrentVelocity(1000)
                val vy = tracker?.yVelocity ?: 0f
                tracker?.recycle()
                tracker = null
                intercepted = false
                trackingTwo = false
                endDrag(vy)
            }
        }
        return true
    }
}

package com.ravenous.browser

import android.content.Context
import android.view.MotionEvent
import android.view.ViewConfiguration
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.PanZoomController
import kotlin.math.abs

class PullToRefreshGeckoView(context: Context) : GeckoView(context) {
    var canRefresh: () -> Boolean = { false }
    var onPull: (Float, Boolean) -> Unit = { _, _ -> }
    var onRefresh: () -> Unit = {}

    private val slop: Int = ViewConfiguration.get(context).scaledTouchSlop
    private val threshold: Float = resources.displayMetrics.density * 120f
    private var generation: Int = 0
    private var touching: Boolean = false
    private var eligible: Boolean = false
    private var dragging: Boolean = false
    private var refreshing: Boolean = false
    private var distance: Float = 0f
    private var startX: Float = 0f
    private var startY: Float = 0f
    private val timeout = Runnable { resetPull() }

    override fun onDetachedFromWindow() {
        resetPull()
        super.onDetachedFromWindow()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val gen = ++generation
                touching = true
                eligible = false
                dragging = false
                distance = 0f
                startX = event.x
                startY = event.y
                onTouchEventForDetailResult(event).accept(
                    { detail ->
                        if (detail != null &&
                            gen == generation &&
                            touching &&
                            !refreshing &&
                            canRefresh()
                        ) {
                            val handled = detail.handledResult()
                            eligible = handled == PanZoomController.INPUT_RESULT_UNHANDLED ||
                                (handled == PanZoomController.INPUT_RESULT_HANDLED &&
                                    (detail.scrollableDirections() and PanZoomController.SCROLLABLE_FLAG_TOP) == 0 &&
                                    (detail.overscrollDirections() and PanZoomController.OVERSCROLL_FLAG_VERTICAL) != 0)
                        }
                    },
                    {
                        if (gen == generation) {
                            eligible = false
                        }
                    }
                )
                return true
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                generation++
                eligible = false
                distance = 0f
                if (dragging) {
                    onPull(0f, false)
                }
            }

            MotionEvent.ACTION_MOVE -> {
                val dx = abs(event.x - startX)
                val dy = event.y - startY
                if (!dragging && ((dx > slop && dx >= abs(dy)) || dy < -slop)) {
                    generation++
                    eligible = false
                }
                if (eligible && !canRefresh()) {
                    eligible = false
                    distance = 0f
                }
                if (eligible && dy > slop && dy > dx * 1.2f) {
                    if (!dragging) {
                        dragging = true
                        val cancel = MotionEvent.obtain(event)
                        cancel.action = MotionEvent.ACTION_CANCEL
                        super.onTouchEvent(cancel)
                        cancel.recycle()
                    }
                    distance = (dy - slop).coerceAtLeast(0f)
                    onPull((distance / threshold).coerceIn(0f, 1.5f), false)
                } else if (dragging) {
                    distance = 0f
                    onPull(0f, false)
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val wasDragging = dragging
                val shouldRefresh = dragging &&
                    eligible &&
                    event.actionMasked == MotionEvent.ACTION_UP &&
                    distance >= threshold &&
                    canRefresh()
                generation++
                touching = false
                eligible = false
                dragging = false
                distance = 0f
                if (shouldRefresh) {
                    refreshing = true
                    onPull(1f, true)
                    postDelayed(timeout, 15_000L)
                    onRefresh()
                } else if (wasDragging) {
                    onPull(0f, false)
                }
                if (wasDragging) {
                    return true
                }
            }
        }
        return if (dragging) true else super.onTouchEvent(event)
    }

    fun pageStopped() {
        if (refreshing) {
            resetPull()
        }
    }

    fun resetPull() {
        generation++
        touching = false
        eligible = false
        dragging = false
        distance = 0f
        refreshing = false
        removeCallbacks(timeout)
        onPull(0f, false)
    }
}

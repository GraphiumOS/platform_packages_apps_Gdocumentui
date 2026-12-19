package com.graphium.documentui.feature.viewer

import android.content.Context
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.abs

/**
 * Document-wide zoomable PDF RecyclerView.
 *
 * Zooming (pinch or double-tap) and horizontal panning apply uniformly to ALL pages
 * in the PDF document together (like Google Drive / Acrobat), while vertical scrolling
 * and flinging continue seamlessly across page boundaries at any zoom level.
 */
class ZoomablePdfRecyclerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : RecyclerView(context, attrs, defStyleAttr) {

    var zoomScale: Float = 1f
        private set
    var panX: Float = 0f
        private set

    var onZoomStateChanged: ((scale: Float, panX: Float) -> Unit)? = null
    var onDocumentSingleTap: (() -> Unit)? = null

    private var lastTouchX = 0f
    private var isScaling = false
    private var activePointerId = MotionEvent.INVALID_POINTER_ID

    private val crispRefreshRunnable = Runnable {
        requestCrispTilesForVisiblePages()
    }

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                isScaling = true
                removeCallbacks(crispRefreshRunnable)
                return true
            }

            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val target = (zoomScale * detector.scaleFactor).coerceIn(1f, MAX_ZOOM)
                applyZoom(target, detector.focusX, detector.focusY, scheduleCrisp = false)
                return true
            }

            override fun onScaleEnd(detector: ScaleGestureDetector) {
                isScaling = false
                scheduleCrispRefresh(delayMs = 90L)
            }
        }
    )

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean {
                val target = if (zoomScale > 1.3f) 1f else 2.5f
                applyZoom(target, e.x, e.y, scheduleCrisp = true)
                return true
            }

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                // If a page had an active text selection, clear it first instead of toggling fullscreen
                for (i in 0 until childCount) {
                    val page = getChildAt(i) as? CrispPdfPageView ?: continue
                    if (page.hasActiveSelection()) {
                        page.clearSelectionAndNotify()
                        return true
                    }
                }
                onDocumentSingleTap?.invoke()
                return true
            }
        }
    )

    init {
        addOnScrollListener(object : OnScrollListener() {
            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                if (newState == SCROLL_STATE_IDLE && zoomScale > 1.05f) {
                    scheduleCrispRefresh(delayMs = 60L)
                }
            }
        })
    }

    fun resetZoom() {
        applyZoom(1f, width / 2f, height / 2f, scheduleCrisp = false)
    }

    private fun isAnyChildSelecting(): Boolean {
        for (i in 0 until childCount) {
            val page = getChildAt(i) as? CrispPdfPageView ?: continue
            if (page.isSelectionDragActive()) return true
        }
        return false
    }

    private fun clampPanX(rawPanX: Float, scale: Float): Float {
        if (width <= 0 || scale <= 1.01f) return 0f
        val minPan = width - width * scale
        return rawPanX.coerceIn(minPan, 0f)
    }

    private fun applyZoom(newScale: Float, focusX: Float, focusY: Float, scheduleCrisp: Boolean) {
        val clampedScale = if (newScale <= 1.02f) 1f else newScale.coerceIn(1f, MAX_ZOOM)
        val oldScale = zoomScale
        if (abs(clampedScale - oldScale) < 0.001f) return

        val factor = clampedScale / oldScale

        // Find anchor page & vertical offset under focusY before resizing all pages
        val lm = layoutManager as? LinearLayoutManager
        var anchorPos = NO_POSITION
        var newAnchorTop = 0
        if (lm != null && childCount > 0) {
            val anchorChild = findChildViewUnder(width / 2f, focusY.coerceIn(0f, height.toFloat()))
                ?: getChildAt(0)
            if (anchorChild != null) {
                anchorPos = getChildAdapterPosition(anchorChild)
                val distFromChildTop = focusY - anchorChild.top
                newAnchorTop = (focusY - distFromChildTop * factor).toInt()
            }
        }

        zoomScale = clampedScale
        panX = if (clampedScale <= 1f) {
            0f
        } else {
            clampPanX(focusX - (focusX - panX) * factor, clampedScale)
        }

        // Apply uniform scale + pan to EVERY currently attached page view
        for (i in 0 until childCount) {
            val page = getChildAt(i) as? CrispPdfPageView ?: continue
            page.setDocumentTransform(zoomScale, panX, clearTile = clampedScale <= 1f)
        }

        onZoomStateChanged?.invoke(zoomScale, panX)

        if (lm != null && anchorPos != NO_POSITION) {
            lm.scrollToPositionWithOffset(anchorPos, newAnchorTop)
        }

        if (scheduleCrisp) {
            scheduleCrispRefresh(delayMs = 80L)
        }
    }

    private fun applyHorizontalPan(dx: Float) {
        if (zoomScale <= 1.01f || abs(dx) < 0.25f) return
        val nextPan = clampPanX(panX + dx, zoomScale)
        if (abs(nextPan - panX) < 0.25f) return
        panX = nextPan
        for (i in 0 until childCount) {
            val page = getChildAt(i) as? CrispPdfPageView ?: continue
            page.setDocumentPanX(panX)
        }
        onZoomStateChanged?.invoke(zoomScale, panX)
        scheduleCrispRefresh(delayMs = 110L)
    }

    private fun scheduleCrispRefresh(delayMs: Long) {
        removeCallbacks(crispRefreshRunnable)
        if (zoomScale > 1.05f) {
            postDelayed(crispRefreshRunnable, delayMs)
        }
    }

    fun requestCrispTilesForVisiblePages() {
        if (zoomScale <= 1.05f || height <= 0) return
        for (i in 0 until childCount) {
            val page = getChildAt(i) as? CrispPdfPageView ?: continue
            page.requestCrispTileForVisibleSlice(height)
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val childSelecting = isAnyChildSelecting()
        if (!childSelecting) {
            scaleDetector.onTouchEvent(ev)
            gestureDetector.onTouchEvent(ev)
        }

        if (isScaling || scaleDetector.isInProgress || ev.pointerCount > 1) {
            // While pinching, don't let RecyclerView scroll or children start selection
            if (ev.actionMasked == MotionEvent.ACTION_POINTER_DOWN) {
                val cancel = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
                super.dispatchTouchEvent(cancel)
                cancel.recycle()
            }
            return true
        }

        if (!childSelecting && zoomScale > 1.01f) {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    activePointerId = ev.getPointerId(0)
                    lastTouchX = ev.x
                }
                MotionEvent.ACTION_MOVE -> {
                    val idx = ev.findPointerIndex(activePointerId)
                    if (idx >= 0) {
                        val x = ev.getX(idx)
                        val dx = x - lastTouchX
                        lastTouchX = x
                        applyHorizontalPan(dx)
                    }
                }
                MotionEvent.ACTION_POINTER_UP -> {
                    val ptrIdx = ev.actionIndex
                    if (ev.getPointerId(ptrIdx) == activePointerId) {
                        val newIdx = if (ptrIdx == 0) 1 else 0
                        if (newIdx < ev.pointerCount) {
                            activePointerId = ev.getPointerId(newIdx)
                            lastTouchX = ev.getX(newIdx)
                        }
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    activePointerId = MotionEvent.INVALID_POINTER_ID
                    scheduleCrispRefresh(delayMs = 90L)
                }
            }
        }

        return super.dispatchTouchEvent(ev)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(crispRefreshRunnable)
        super.onDetachedFromWindow()
    }

    companion object {
        private const val MAX_ZOOM = 6f
    }
}

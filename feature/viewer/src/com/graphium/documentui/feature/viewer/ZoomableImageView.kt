package com.graphium.documentui.feature.viewer

import android.content.Context
import android.graphics.Matrix
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import androidx.appcompat.widget.AppCompatImageView

/**
 * Pinch-to-zoom, pan, and double-tap zoom/reset ImageView that cooperates cleanly
 * with ViewPager2 horizontal scrolling when at 1x scale.
 */
class ZoomableImageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : AppCompatImageView(context, attrs, defStyleAttr) {

    private val matrixValues = FloatArray(9)
    private val displayMatrix = Matrix()
    private var currentScale = 1f
    private var lastX = 0f
    private var lastY = 0f
    private var isDragging = false

    val isZoomed: Boolean get() = currentScale > 1.02f

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val factor = detector.scaleFactor
                val target = (currentScale * factor).coerceIn(1f, 5f)
                val applied = target / currentScale
                currentScale = target
                if (currentScale <= 1.01f) {
                    resetZoom()
                } else {
                    if (scaleType != ScaleType.MATRIX) {
                        displayMatrix.set(imageMatrix)
                        scaleType = ScaleType.MATRIX
                    }
                    displayMatrix.postScale(applied, applied, detector.focusX, detector.focusY)
                    imageMatrix = displayMatrix
                }
                return true
            }
        }
    )

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (isZoomed) {
                    resetZoom()
                } else {
                    displayMatrix.set(imageMatrix)
                    scaleType = ScaleType.MATRIX
                    currentScale = 2.5f
                    displayMatrix.postScale(2.5f, 2.5f, e.x, e.y)
                    imageMatrix = displayMatrix
                }
                return true
            }
        }
    )

    init {
        scaleType = ScaleType.FIT_CENTER
    }

    fun resetZoom() {
        currentScale = 1f
        displayMatrix.reset()
        scaleType = ScaleType.FIT_CENTER
        imageMatrix = displayMatrix
        parent?.requestDisallowInterceptTouchEvent(false)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        gestureDetector.onTouchEvent(event)
        scaleDetector.onTouchEvent(event)

        // Only capture horizontal drags away from ViewPager2 when zoomed in or multi-touch pinching
        val shouldBlockParent = event.pointerCount > 1 || scaleDetector.isInProgress || isZoomed
        parent?.requestDisallowInterceptTouchEvent(shouldBlockParent)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = event.x
                lastY = event.y
                isDragging = true
            }
            MotionEvent.ACTION_MOVE -> {
                if (isDragging && isZoomed && !scaleDetector.isInProgress) {
                    val dx = event.x - lastX
                    val dy = event.y - lastY
                    displayMatrix.postTranslate(dx, dy)
                    displayMatrix.getValues(matrixValues)
                    imageMatrix = displayMatrix
                    lastX = event.x
                    lastY = event.y
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isDragging = false
                parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        return true
    }
}

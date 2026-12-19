package com.graphium.documentui.feature.viewer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Hardware-accelerated PDF page surface driven by [ZoomablePdfRecyclerView]'s document-wide
 * zoom scale and horizontal pan so ALL pages scale and pan uniformly together.
 *
 * Supports:
 * 1. Full-width edge-to-edge page layout with crisp inter-page divider.
 * 2. Viewport-clipped PDFium vector re-rendering at any zoom level (never blurs on zoom).
 * 3. Direct on-page text selection (long-press word + drag handles) and search highlights.
 */
class CrispPdfPageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    interface Callbacks {
        fun onRequestCrispTile(viewWidth: Int, viewHeight: Int, pdfToViewMatrix: Matrix)
        fun onSelectionGesture(startPdfX: Float, startPdfY: Float, endPdfX: Float, endPdfY: Float)
        fun onSelectionCleared()
    }

    var callbacks: Callbacks? = null

    private var baseBitmap: Bitmap? = null
    private var crispTileBitmap: Bitmap? = null
    private var crispTileMatrix: Matrix? = null
    private var pageWidthPt: Float = 0f
    private var pageHeightPt: Float = 0f
    private var aspectRatio: Float = 1.414f

    private val pdfToView = Matrix()
    private val inversePdfToView = Matrix()
    private val bitmapDrawMatrix = Matrix()
    private val tileDiffMatrix = Matrix()
    private val tmpRect = RectF()
    private val tmpPts = FloatArray(2)

    private var docScale = 1f
    private var docPanX = 0f

    private var selectionRectsPt: List<RectF> = emptyList()
    private var searchRectsPt: List<RectF> = emptyList()
    private var activeSearchRectPt: RectF? = null
    private var startHandlePt: RectF? = null
    private var endHandlePt: RectF? = null

    private var selStartPdfX = 0f
    private var selStartPdfY = 0f
    private var selEndPdfX = 0f
    private var selEndPdfY = 0f

    private enum class DragMode { NONE, SELECT_DRAG, HANDLE_START, HANDLE_END }
    private var dragMode = DragMode.NONE

    private val density = resources.displayMetrics.density
    private val pageGapPx = 3f * density
    private val handleRadius = 11f * density
    private val handleHitRadius = 32f * density

    private val pagePaperPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
    }
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val selectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x552563EB
        style = Paint.Style.FILL
    }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF2563EB.toInt()
        style = Paint.Style.FILL
    }
    private val searchPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x77FACC15
        style = Paint.Style.FILL
    }
    private val activeSearchPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xBBFF6D00.toInt()
        style = Paint.Style.FILL
    }

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onLongPress(e: MotionEvent) {
                if (pageWidthPt <= 0f) return
                val pdfPt = viewToPdf(e.x, e.y) ?: return
                selStartPdfX = pdfPt.first
                selStartPdfY = pdfPt.second
                selEndPdfX = pdfPt.first
                selEndPdfY = pdfPt.second
                dragMode = DragMode.SELECT_DRAG
                parent?.requestDisallowInterceptTouchEvent(true)
                performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                callbacks?.onSelectionGesture(selStartPdfX, selStartPdfY, selEndPdfX, selEndPdfY)
            }
        }
    )

    fun isSelectionDragActive(): Boolean = dragMode != DragMode.NONE

    fun hasActiveSelection(): Boolean = selectionRectsPt.isNotEmpty()

    fun clearSelectionAndNotify() {
        clearSelection()
        callbacks?.onSelectionCleared()
    }

    fun setDocumentTransform(scale: Float, panX: Float, clearTile: Boolean = false) {
        val scaleChanged = abs(scale - docScale) > 0.001f
        docScale = scale.coerceAtLeast(1f)
        docPanX = if (docScale <= 1.01f) 0f else panX
        if (clearTile || docScale <= 1.01f) {
            clearCrispTile()
        }
        if (scaleChanged) {
            requestLayout()
        }
        rebuildMatrix()
        invalidate()
    }

    fun setDocumentPanX(panX: Float) {
        docPanX = if (docScale <= 1.01f) 0f else panX
        rebuildMatrix()
        invalidate()
    }

    fun requestCrispTileForVisibleSlice(parentViewportHeight: Int) {
        if (width <= 0 || height <= 0 || pageWidthPt <= 0f || pageHeightPt <= 0f || docScale <= 1.05f) {
            return
        }
        val visTop = (-top).coerceIn(0, height)
        val visBottom = (parentViewportHeight - top).coerceIn(0, height)
        val sliceH = visBottom - visTop
        if (sliceH <= 8) return

        val sliceMatrix = Matrix(pdfToView)
        sliceMatrix.postTranslate(0f, -visTop.toFloat())
        callbacks?.onRequestCrispTile(width, sliceH, sliceMatrix)
    }

    fun setExpectedAspectRatio(widthPt: Int, heightPt: Int) {
        if (widthPt > 0 && heightPt > 0) {
            val nextRatio = (heightPt.toFloat() / widthPt.toFloat()).coerceIn(0.4f, 3.0f)
            if (abs(nextRatio - aspectRatio) > 0.01f) {
                aspectRatio = nextRatio
                requestLayout()
            }
        }
    }

    fun setPage(bitmap: Bitmap, size: PdfPageSize, scale: Float = docScale, panX: Float = docPanX) {
        val prevBase = baseBitmap
        baseBitmap = bitmap
        clearCrispTile()
        pageWidthPt = size.widthPt.toFloat()
        pageHeightPt = size.heightPt.toFloat()
        docScale = scale.coerceAtLeast(1f)
        docPanX = if (docScale <= 1.01f) 0f else panX
        setExpectedAspectRatio(size.widthPt, size.heightPt)
        clearSelection()
        rebuildMatrix()
        invalidate()
        if (prevBase != null && prevBase !== bitmap) {
            prevBase.recycle()
        }
    }

    fun clearPage() {
        clearCrispTile()
        baseBitmap?.recycle()
        baseBitmap = null
        pageWidthPt = 0f
        pageHeightPt = 0f
        dragMode = DragMode.NONE
        selectionRectsPt = emptyList()
        searchRectsPt = emptyList()
        activeSearchRectPt = null
        startHandlePt = null
        endHandlePt = null
        invalidate()
    }

    fun setCrispTile(bitmap: Bitmap, renderedPdfToTileMatrix: Matrix) {
        val prev = crispTileBitmap
        crispTileBitmap = bitmap
        crispTileMatrix = Matrix(renderedPdfToTileMatrix)
        invalidate()
        if (prev != null && prev !== bitmap) {
            prev.recycle()
        }
    }

    fun setSelection(result: PdfSelectionResult?) {
        if (result == null) {
            selectionRectsPt = emptyList()
            startHandlePt = null
            endHandlePt = null
        } else {
            selectionRectsPt = result.highlightRectsPt
            startHandlePt = result.startHandlePt
            endHandlePt = result.endHandlePt
            result.startHandlePt?.let {
                selStartPdfX = it.left
                selStartPdfY = it.centerY()
            }
            result.endHandlePt?.let {
                selEndPdfX = it.right
                selEndPdfY = it.centerY()
            }
        }
        invalidate()
    }

    fun clearSelection() {
        selectionRectsPt = emptyList()
        startHandlePt = null
        endHandlePt = null
        invalidate()
    }

    fun setSearchHighlights(rectsPt: List<RectF>, activeRectPt: RectF? = null) {
        searchRectsPt = rectsPt
        activeSearchRectPt = activeRectPt
        invalidate()
    }

    fun clearCrispTile() {
        crispTileBitmap?.recycle()
        crispTileBitmap = null
        crispTileMatrix = null
    }

    fun releaseBitmaps() {
        clearPage()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec).coerceAtLeast(100)
        val hMode = MeasureSpec.getMode(heightMeasureSpec)
        val h = if (hMode == MeasureSpec.EXACTLY) {
            MeasureSpec.getSize(heightMeasureSpec)
        } else {
            val zoomedContentW = w.toFloat() * docScale
            (zoomedContentW * aspectRatio + pageGapPx).toInt().coerceAtLeast(120)
        }
        setMeasuredDimension(w, h)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (pageWidthPt > 0f && pageHeightPt > 0f) {
            rebuildMatrix()
        }
    }

    private fun rebuildMatrix() {
        if (width <= 0 || pageWidthPt <= 0f || pageHeightPt <= 0f) return
        val totalScale = (width.toFloat() / pageWidthPt) * docScale
        pdfToView.reset()
        pdfToView.postScale(totalScale, totalScale)
        pdfToView.postTranslate(docPanX, 0f)
        pdfToView.invert(inversePdfToView)
    }

    private fun viewToPdf(vx: Float, vy: Float): Pair<Float, Float>? {
        if (pageWidthPt <= 0f || pageHeightPt <= 0f) return null
        tmpPts[0] = vx
        tmpPts[1] = vy
        inversePdfToView.mapPoints(tmpPts)
        val px = tmpPts[0].coerceIn(0f, pageWidthPt)
        val py = tmpPts[1].coerceIn(0f, pageHeightPt)
        return px to py
    }

    private fun handleScreenPos(rectPt: RectF, isStart: Boolean): Pair<Float, Float> {
        tmpRect.set(rectPt)
        pdfToView.mapRect(tmpRect)
        val x = if (isStart) tmpRect.left else tmpRect.right
        val y = tmpRect.bottom + handleRadius * 0.9f
        return x to y
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val base = baseBitmap
        if (base == null || base.isRecycled || pageWidthPt <= 0f || pageHeightPt <= 0f) {
            tmpRect.set(0f, 0f, width.toFloat(), (height - pageGapPx).coerceAtLeast(0f))
            canvas.drawRect(tmpRect, pagePaperPaint)
            return
        }

        tmpRect.set(0f, 0f, pageWidthPt, pageHeightPt)
        pdfToView.mapRect(tmpRect)
        canvas.drawRect(tmpRect, pagePaperPaint)

        bitmapDrawMatrix.reset()
        bitmapDrawMatrix.postScale(pageWidthPt / base.width, pageHeightPt / base.height)
        bitmapDrawMatrix.postConcat(pdfToView)
        canvas.drawBitmap(base, bitmapDrawMatrix, bitmapPaint)

        val tile = crispTileBitmap
        val tileMat = crispTileMatrix
        if (tile != null && !tile.isRecycled && tileMat != null) {
            val invTile = Matrix()
            if (tileMat.invert(invTile)) {
                tileDiffMatrix.set(invTile)
                tileDiffMatrix.postConcat(pdfToView)
                canvas.save()
                canvas.clipRect(tmpRect)
                canvas.drawBitmap(tile, tileDiffMatrix, bitmapPaint)
                canvas.restore()
            }
        }

        for (r in searchRectsPt) {
            tmpRect.set(r)
            pdfToView.mapRect(tmpRect)
            canvas.drawRoundRect(tmpRect, 3f * density, 3f * density, searchPaint)
        }
        activeSearchRectPt?.let { r ->
            tmpRect.set(r)
            pdfToView.mapRect(tmpRect)
            canvas.drawRoundRect(tmpRect, 3f * density, 3f * density, activeSearchPaint)
        }

        for (r in selectionRectsPt) {
            tmpRect.set(r)
            pdfToView.mapRect(tmpRect)
            canvas.drawRoundRect(tmpRect, 3f * density, 3f * density, selectionPaint)
        }

        startHandlePt?.let { rect ->
            val (hx, hy) = handleScreenPos(rect, isStart = true)
            canvas.drawCircle(hx, hy, handleRadius, handlePaint)
        }
        endHandlePt?.let { rect ->
            val (hx, hy) = handleScreenPos(rect, isStart = false)
            canvas.drawCircle(hx, hy, handleRadius, handlePaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.pointerCount > 1) {
            dragMode = DragMode.NONE
            parent?.requestDisallowInterceptTouchEvent(false)
            return false
        }

        gestureDetector.onTouchEvent(event)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragMode = detectHandleHit(event.x, event.y)
                if (dragMode != DragMode.NONE) {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                when (dragMode) {
                    DragMode.SELECT_DRAG -> {
                        val pt = viewToPdf(event.x, event.y)
                        if (pt != null) {
                            selEndPdfX = pt.first
                            selEndPdfY = pt.second
                            callbacks?.onSelectionGesture(selStartPdfX, selStartPdfY, selEndPdfX, selEndPdfY)
                        }
                        return true
                    }
                    DragMode.HANDLE_START -> {
                        val pt = viewToPdf(event.x, event.y - handleRadius * 1.4f)
                        if (pt != null) {
                            selStartPdfX = pt.first
                            selStartPdfY = pt.second
                            callbacks?.onSelectionGesture(selStartPdfX, selStartPdfY, selEndPdfX, selEndPdfY)
                        }
                        return true
                    }
                    DragMode.HANDLE_END -> {
                        val pt = viewToPdf(event.x, event.y - handleRadius * 1.4f)
                        if (pt != null) {
                            selEndPdfX = pt.first
                            selEndPdfY = pt.second
                            callbacks?.onSelectionGesture(selStartPdfX, selStartPdfY, selEndPdfX, selEndPdfY)
                        }
                        return true
                    }
                    DragMode.NONE -> return false
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val wasSelecting = dragMode != DragMode.NONE
                dragMode = DragMode.NONE
                parent?.requestDisallowInterceptTouchEvent(false)
                return wasSelecting
            }
        }
        return false
    }

    private fun detectHandleHit(x: Float, y: Float): DragMode {
        startHandlePt?.let { rect ->
            val (hx, hy) = handleScreenPos(rect, isStart = true)
            if (hypot((x - hx).toDouble(), (y - hy).toDouble()) <= handleHitRadius) {
                return DragMode.HANDLE_START
            }
        }
        endHandlePt?.let { rect ->
            val (hx, hy) = handleScreenPos(rect, isStart = false)
            if (hypot((x - hx).toDouble(), (y - hy).toDouble()) <= handleHitRadius) {
                return DragMode.HANDLE_END
            }
        }
        return DragMode.NONE
    }
}

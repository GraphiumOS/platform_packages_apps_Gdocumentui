package com.graphium.documentui.feature.viewer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Point
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.graphics.pdf.models.selection.SelectionBoundary
import android.os.Build
import android.os.ParcelFileDescriptor
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

data class PdfPageSize(val widthPt: Int, val heightPt: Int)

data class PdfWordBox(
    val text: String,
    val boundsPt: RectF
)

data class PdfSelectionResult(
    val selectedText: String,
    val highlightRectsPt: List<RectF>,
    val startHandlePt: RectF?,
    val endHandlePt: RectF?
)

/**
 * Thread-safe PDF rendering, search, and text-selection engine.
 * - Uses native PdfRenderer viewport matrix rendering for razor-sharp vector text at ANY zoom level.
 * - Uses native Android 15+ (API 35+) PdfRenderer.Page selectContent/searchText/getTextContents when available.
 * - Falls back to PDFBox word-level bounding boxes on API 24-34 so direct on-page selection & search work everywhere.
 */
class PdfEngine(
    context: Context,
    private val file: File
) {
    private val appContext = context.applicationContext
    private val mutex = Mutex()
    private var descriptor: ParcelFileDescriptor? = null
    private var renderer: PdfRenderer? = null
    private var pdDocument: PDDocument? = null
    private val wordBoxCache = mutableMapOf<Int, List<PdfWordBox>>()
    private val pageSizeCache = mutableMapOf<Int, PdfPageSize>()

    var pageCount: Int = 0
        private set

    suspend fun open(): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                PDFBoxResourceLoader.init(appContext)
                val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                val r = PdfRenderer(pfd)
                descriptor = pfd
                renderer = r
                pageCount = r.pageCount
                true
            }.getOrDefault(false)
        }
    }

    suspend fun getPageSize(pageIndex: Int): PdfPageSize? = withContext(Dispatchers.IO) {
        mutex.withLock {
            pageSizeCache[pageIndex]?.let { return@withLock it }
            val r = renderer ?: return@withLock null
            if (pageIndex !in 0 until pageCount) return@withLock null
            runCatching {
                r.openPage(pageIndex).use { page ->
                    PdfPageSize(page.width, page.height).also { pageSizeCache[pageIndex] = it }
                }
            }.getOrNull()
        }
    }

    /**
     * Renders a clean base bitmap sized to fit the view width (up to 1600px) for smooth zooming/panning.
     */
    suspend fun renderBasePage(pageIndex: Int, maxWidthPx: Int): Pair<Bitmap, PdfPageSize>? =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val r = renderer ?: return@withLock null
                if (pageIndex !in 0 until pageCount) return@withLock null
                runCatching {
                    r.openPage(pageIndex).use { page ->
                        val size = PdfPageSize(page.width, page.height)
                        pageSizeCache[pageIndex] = size
                        val targetW = maxWidthPx.coerceIn(720, 1800)
                        val scale = targetW.toFloat() / page.width.coerceAtLeast(1)
                        val targetH = (page.height * scale).toInt().coerceIn(400, 3200)
                        val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bmp to size
                    }
                }.getOrNull()
            }
        }

    /**
     * Renders the EXACT visible viewport directly from PDF vectors at the current zoomed Matrix.
     * Guarantees razor-sharp text even at 8x zoom with ZERO bitmap blur.
     */
    suspend fun renderViewportTile(
        pageIndex: Int,
        viewWidth: Int,
        viewHeight: Int,
        pdfToViewMatrix: Matrix
    ): Pair<Bitmap, Matrix>? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val r = renderer ?: return@withLock null
            if (pageIndex !in 0 until pageCount || viewWidth <= 0 || viewHeight <= 0) return@withLock null
            val safeW = viewWidth.coerceAtMost(2400)
            val safeH = viewHeight.coerceAtMost(3200)
            val renderMatrix = Matrix(pdfToViewMatrix)
            if (safeW != viewWidth || safeH != viewHeight) {
                renderMatrix.postScale(safeW.toFloat() / viewWidth, safeH.toFloat() / viewHeight)
            }
            runCatching {
                r.openPage(pageIndex).use { page ->
                    val bmp = Bitmap.createBitmap(safeW, safeH, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(Color.TRANSPARENT)
                    page.render(bmp, null, renderMatrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bmp to renderMatrix
                }
            }.getOrNull()
        }
    }

    /**
     * Selects PDF text between two PDF-point coordinates.
     */
    suspend fun selectText(
        pageIndex: Int,
        startPdfX: Float,
        startPdfY: Float,
        endPdfX: Float,
        endPdfY: Float
    ): PdfSelectionResult? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val r = renderer ?: return@withLock null
            if (pageIndex !in 0 until pageCount) return@withLock null

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                val nativeResult = runCatching {
                    r.openPage(pageIndex).use { page ->
                        val start = SelectionBoundary(Point(startPdfX.toInt(), startPdfY.toInt()))
                        val stop = SelectionBoundary(Point(endPdfX.toInt(), endPdfY.toInt()))
                        val sel = page.selectContent(start, stop) ?: return@use null
                        val contents = sel.selectedTextContents
                        val text = contents.joinToString("\n") { it.text }.trim()
                        val rects = contents.flatMap { it.bounds }
                        if (text.isEmpty() || rects.isEmpty()) null
                        else PdfSelectionResult(
                            selectedText = text,
                            highlightRectsPt = rects,
                            startHandlePt = rects.firstOrNull(),
                            endHandlePt = rects.lastOrNull()
                        )
                    }
                }.getOrNull()
                if (nativeResult != null) return@withLock nativeResult
            }

            // Fallback for API 24-34 (or PDFs where native selection returns empty): PDFBox word boxes
            val words = loadWordBoxesLocked(pageIndex)
            if (words.isEmpty()) return@withLock null
            val startIdx = findNearestWordIndex(words, startPdfX, startPdfY) ?: return@withLock null
            val endIdx = findNearestWordIndex(words, endPdfX, endPdfY) ?: startIdx
            val lo = minOf(startIdx, endIdx)
            val hi = maxOf(startIdx, endIdx)
            val slice = words.subList(lo, hi + 1)
            val rects = slice.map { it.boundsPt }
            PdfSelectionResult(
                selectedText = slice.joinToString(" ") { it.text },
                highlightRectsPt = rects,
                startHandlePt = rects.firstOrNull(),
                endHandlePt = rects.lastOrNull()
            )
        }
    }

    /**
     * Selects all text on the current page.
     */
    suspend fun selectAllText(pageIndex: Int): PdfSelectionResult? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val r = renderer ?: return@withLock null
            if (pageIndex !in 0 until pageCount) return@withLock null

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                val nativeResult = runCatching {
                    r.openPage(pageIndex).use { page ->
                        val contents = page.textContents
                        val text = contents.joinToString("\n") { it.text }.trim()
                        val rects = contents.flatMap { it.bounds }
                        if (text.isNotEmpty() && rects.isNotEmpty()) {
                            PdfSelectionResult(text, rects, rects.firstOrNull(), rects.lastOrNull())
                        } else null
                    }
                }.getOrNull()
                if (nativeResult != null) return@withLock nativeResult
            }

            val words = loadWordBoxesLocked(pageIndex)
            if (words.isEmpty()) return@withLock null
            val rects = words.map { it.boundsPt }
            PdfSelectionResult(
                selectedText = words.joinToString(" ") { it.text },
                highlightRectsPt = rects,
                startHandlePt = rects.firstOrNull(),
                endHandlePt = rects.lastOrNull()
            )
        }
    }

    /**
     * Searches text on a specific page and returns PDF-point highlight rectangles.
     */
    suspend fun searchOnPage(pageIndex: Int, query: String): List<RectF> = withContext(Dispatchers.IO) {
        val needle = query.trim()
        if (needle.isEmpty()) return@withContext emptyList()
        mutex.withLock {
            val r = renderer ?: return@withLock emptyList()
            if (pageIndex !in 0 until pageCount) return@withLock emptyList()

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                val nativeMatches = runCatching {
                    r.openPage(pageIndex).use { page ->
                        page.searchText(needle).flatMap { it.bounds }
                    }
                }.getOrNull()
                if (nativeMatches != null) return@withLock nativeMatches
            }

            val words = loadWordBoxesLocked(pageIndex)
            val lower = needle.lowercase()
            words.filter { it.text.lowercase().contains(lower) }.map { it.boundsPt }
        }
    }

    /**
     * Extracts plain selectable text of a page for the Text Selection Sheet.
     */
    suspend fun extractPageText(pageIndex: Int): String = withContext(Dispatchers.IO) {
        mutex.withLock {
            val r = renderer ?: return@withLock ""
            if (pageIndex !in 0 until pageCount) return@withLock ""

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                val nativeText = runCatching {
                    r.openPage(pageIndex).use { page ->
                        page.textContents.joinToString("\n") { it.text }.trim()
                    }
                }.getOrNull()
                if (!nativeText.isNullOrBlank()) return@withLock nativeText
            }

            runCatching {
                val doc = getOrOpenPdDocumentLocked() ?: return@withLock ""
                val stripper = PDFTextStripper().apply {
                    startPage = pageIndex + 1
                    endPage = pageIndex + 1
                    sortByPosition = true
                }
                stripper.getText(doc).trim()
            }.getOrDefault("")
        }
    }

    private fun getOrOpenPdDocumentLocked(): PDDocument? {
        if (pdDocument != null) return pdDocument
        pdDocument = runCatching { PDDocument.load(file) }.getOrNull()
        return pdDocument
    }

    private fun loadWordBoxesLocked(pageIndex: Int): List<PdfWordBox> {
        wordBoxCache[pageIndex]?.let { return it }
        val doc = getOrOpenPdDocumentLocked() ?: return emptyList()
        val pageSize = pageSizeCache[pageIndex]
        val boxes = mutableListOf<PdfWordBox>()
        runCatching {
            val pdPage = doc.getPage(pageIndex)
            val mediaBox = pdPage.cropBox ?: pdPage.mediaBox
            val scaleX = if (pageSize != null && mediaBox.width > 0f) pageSize.widthPt / mediaBox.width else 1f
            val scaleY = if (pageSize != null && mediaBox.height > 0f) pageSize.heightPt / mediaBox.height else 1f

            val stripper = object : PDFTextStripper() {
                override fun writeString(text: String?, textPositions: MutableList<TextPosition>?) {
                    if (text.isNullOrBlank() || textPositions.isNullOrEmpty()) return
                    val currentChars = StringBuilder()
                    var minX = Float.MAX_VALUE
                    var minY = Float.MAX_VALUE
                    var maxX = Float.MIN_VALUE
                    var maxY = Float.MIN_VALUE

                    fun flushWord() {
                        val word = currentChars.toString().trim()
                        if (word.isNotEmpty() && minX < maxX && minY < maxY) {
                            boxes += PdfWordBox(
                                text = word,
                                boundsPt = RectF(
                                    (minX - 1f) * scaleX,
                                    (minY - 1f) * scaleY,
                                    (maxX + 1f) * scaleX,
                                    (maxY + 1f) * scaleY
                                )
                            )
                        }
                        currentChars.clear()
                        minX = Float.MAX_VALUE
                        minY = Float.MAX_VALUE
                        maxX = Float.MIN_VALUE
                        maxY = Float.MIN_VALUE
                    }

                    for (pos in textPositions) {
                        val ch = pos.unicode ?: continue
                        if (ch.isBlank()) {
                            flushWord()
                        } else {
                            currentChars.append(ch)
                            val x = pos.xDirAdj
                            val yTop = pos.yDirAdj - pos.heightDir
                            val xEnd = x + pos.widthDirAdj
                            val yBot = pos.yDirAdj + (pos.heightDir * 0.25f)
                            if (x < minX) minX = x
                            if (yTop < minY) minY = yTop
                            if (xEnd > maxX) maxX = xEnd
                            if (yBot > maxY) maxY = yBot
                        }
                    }
                    flushWord()
                }
            }
            stripper.startPage = pageIndex + 1
            stripper.endPage = pageIndex + 1
            stripper.sortByPosition = true
            stripper.getText(doc)
        }
        wordBoxCache[pageIndex] = boxes
        return boxes
    }

    private fun findNearestWordIndex(words: List<PdfWordBox>, pdfX: Float, pdfY: Float): Int? {
        words.indexOfFirst { it.boundsPt.contains(pdfX, pdfY) }.takeIf { it >= 0 }?.let { return it }
        var bestIdx = -1
        var bestDist = Float.MAX_VALUE
        words.forEachIndexed { idx, w ->
            val cx = w.boundsPt.centerX()
            val cy = w.boundsPt.centerY()
            val dx = cx - pdfX
            val dy = (cy - pdfY) * 2.5f // prioritize same line
            val d2 = dx * dx + dy * dy
            if (d2 < bestDist) {
                bestDist = d2
                bestIdx = idx
            }
        }
        return if (bestIdx >= 0 && bestDist < 80f * 80f) bestIdx else null
    }

    fun close() {
        runCatching { renderer?.close() }
        runCatching { descriptor?.close() }
        runCatching { pdDocument?.close() }
        renderer = null
        descriptor = null
        pdDocument = null
        wordBoxCache.clear()
        pageSizeCache.clear()
    }
}

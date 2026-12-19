package com.graphium.documentui.feature.viewer

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.text.Editable
import android.text.InputType
import android.text.Spannable
import android.text.TextWatcher
import android.text.style.BackgroundColorSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import coil3.load
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.graphium.documentui.core.data.db.PdfAnnotationEntity
import com.graphium.documentui.core.data.di.graphiumContainer
import com.graphium.documentui.core.data.storage.StorageRepository.Companion.toDocumentItem
import com.graphium.documentui.core.data.tools.HtmlDocumentSanitizer
import com.graphium.documentui.core.data.tools.MarkdownToHtmlRenderer
import com.graphium.documentui.core.data.tools.OfficeDocumentParser
import com.graphium.documentui.core.data.tools.ParsedOfficeContent
import com.graphium.documentui.core.data.tools.TextDocumentCodec
import com.graphium.documentui.core.data.tools.TextDocumentEncoding
import com.graphium.documentui.core.designsystem.GraphiumNavigator
import com.graphium.documentui.core.designsystem.ViewerPlaylistStore
import com.graphium.documentui.core.designsystem.R as DesignR
import com.graphium.documentui.core.model.FileTypeRegistry
import com.graphium.documentui.core.model.FormatUtils
import com.graphium.documentui.core.model.ViewerKind
import com.graphium.documentui.feature.viewer.databinding.FragmentDocumentViewerBinding
import com.graphium.documentui.feature.viewer.databinding.ViewAudioViewerBinding
import com.graphium.documentui.feature.viewer.databinding.ViewGenericListViewerBinding
import com.graphium.documentui.feature.viewer.databinding.ViewImageViewerBinding
import com.graphium.documentui.feature.viewer.databinding.ViewPdfViewerBinding
import com.graphium.documentui.feature.viewer.databinding.ViewTextCodeViewerBinding
import com.graphium.documentui.feature.viewer.databinding.ViewVideoViewerBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import kotlin.math.ceil

class DocumentViewerFragment : Fragment() {

    private var _binding: FragmentDocumentViewerBinding? = null
    private val binding get() = _binding!!

    private val chromeHost = object : ViewerChromeHost {
        override fun setToolbarSubtitle(subtitle: String) = updateToolbarSubtitle(subtitle)
        override fun setMenuActions(actions: List<ViewerMenuAction>) = updateMenuActions(actions)
        override fun updateBottomNav(
            pageLabel: String,
            canPrev: Boolean,
            canNext: Boolean,
            onPrev: (() -> Unit)?,
            onNext: (() -> Unit)?,
            onPageTap: (() -> Unit)?
        ) = this@DocumentViewerFragment.updateBottomNav(pageLabel, canPrev, canNext, onPrev, onNext, onPageTap)

        override fun showGoToPage(currentZeroBased: Int, totalPages: Int, onGoTo: (Int) -> Unit) {
            showGoToPageDialog(currentZeroBased, totalPages, onGoTo)
        }
    }

    private var activeFile: File? = null
    private var activeExternalUri: Uri? = null
    private var baseToolbarSubtitle: String = ""
    private var sessionSiblings: List<File> = emptyList()
    private var typeMenuActions: List<ViewerMenuAction> = emptyList()

    private var exoPlayer: ExoPlayer? = null
    private var pdfEngine: PdfEngine? = null
    private var pdfPagesRecyclerRef: RecyclerView? = null
    private var imagePagerRef: ViewPager2? = null
    private var imagePagerCallback: ViewPager2.OnPageChangeCallback? = null
    private var pdfSelectJob: Job? = null
    private var pdfSearchJob: Job? = null
    private var slideshowJob: Job? = null
    private var audioTickerJob: Job? = null
    private var metadataJob: Job? = null
    private var activeCleanupAction: (() -> Unit)? = null
    private var pendingSubtitleCallback: ((Uri) -> Unit)? = null
    private var isFullscreen: Boolean = false
    private var lastBottomInsetPx: Int = 0

    private val subtitlePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            pendingSubtitleCallback?.invoke(uri)
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentDocumentViewerBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val filePath = requireArguments().getString(ARG_FILE_PATH).orEmpty()
        val externalUriStr = requireArguments().getString(ARG_EXTERNAL_URI)
        val externalName = requireArguments().getString(ARG_EXTERNAL_NAME)
        val externalMime = requireArguments().getString(ARG_EXTERNAL_MIME)
        val playlistId = requireArguments().getString(ARG_PLAYLIST_ID)
        sessionSiblings = ViewerPlaylistStore.get(playlistId)
            .map(::File)
            .filter { it.exists() && it.isFile }

        val navigator = activity as? GraphiumNavigator

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val topBars = insets.getInsets(
                WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val navBars = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
            lastBottomInsetPx = navBars.bottom
            binding.appBarLayout.setPadding(
                topBars.left,
                topBars.top,
                topBars.right,
                0,
            )
            binding.viewerContentContainer.setPadding(
                navBars.left,
                0,
                navBars.right,
                if (isFullscreen) 0 else navBars.bottom,
            )
            insets
        }
        ViewCompat.requestApplyInsets(binding.root)

        binding.toolbar.setNavigationOnClickListener { navigator?.navigateBack() }
        binding.toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_more -> {
                    val anchor = binding.toolbar.findViewById<View>(R.id.action_more) ?: binding.toolbar
                    showMoreMenu(anchor)
                    true
                }
                else -> false
            }
        }

        if (!externalUriStr.isNullOrBlank()) {
            openMediaUriInViewer(
                uri = Uri.parse(externalUriStr),
                displayName = externalName.orEmpty().ifBlank { "Media" },
                mimeType = externalMime.orEmpty()
            )
        } else {
            openFileInViewer(File(filePath))
        }
    }

    private fun resolveSiblings(file: File, requiredKind: ViewerKind?): List<File> {
        val fromSession = if (sessionSiblings.any { it.absolutePath == file.absolutePath }) {
            if (requiredKind != null) {
                sessionSiblings.filter { FileTypeRegistry.viewerKindFor(it.toDocumentItem()) == requiredKind }
            } else {
                sessionSiblings
            }
        } else {
            emptyList()
        }
        if (fromSession.isNotEmpty()) return fromSession

        val fromParent = file.parentFile?.listFiles()
            ?.filter { candidate ->
                candidate.isFile && (requiredKind == null || FileTypeRegistry.viewerKindFor(candidate.toDocumentItem()) == requiredKind)
            }
            ?.sortedBy { it.name.lowercase() }
            .orEmpty()
        return fromParent.takeIf { it.isNotEmpty() } ?: listOf(file)
    }

    private fun releaseActiveViewerResources() {
        pdfSelectJob?.cancel()
        pdfSearchJob?.cancel()
        slideshowJob?.cancel()
        audioTickerJob?.cancel()
        metadataJob?.cancel()
        imagePagerCallback?.let { imagePagerRef?.unregisterOnPageChangeCallback(it) }
        imagePagerCallback = null
        imagePagerRef = null
        exoPlayer?.release()
        exoPlayer = null
        pdfPagesRecyclerRef?.adapter = null
        pdfPagesRecyclerRef = null
        pdfEngine?.close()
        pdfEngine = null
        activeCleanupAction?.invoke()
        activeCleanupAction = null
    }

    private fun openMediaUriInViewer(uri: Uri, displayName: String, mimeType: String) {
        if (_binding == null) return
        releaseActiveViewerResources()
        activeFile = null
        activeExternalUri = uri
        typeMenuActions = emptyList()
        binding.viewerContentContainer.removeAllViews()

        binding.toolbar.title = displayName
        baseToolbarSubtitle = mimeType.ifBlank { "External Media" }
        binding.toolbar.subtitle = baseToolbarSubtitle

        val item = MediaSourceItem(
            uri = uri,
            title = displayName,
            subtitle = mimeType.ifBlank { "Stream" },
            file = null
        )
        if (mimeType.startsWith("audio/", ignoreCase = true)) {
            attachAudioViewer(listOf(item), 0)
        } else {
            attachVideoViewer(listOf(item), 0)
        }
    }

    private fun openFileInViewer(file: File) {
        if (_binding == null) return
        releaseActiveViewerResources()
        activeFile = file
        activeExternalUri = null
        typeMenuActions = emptyList()
        binding.viewerContentContainer.removeAllViews()

        binding.toolbar.title = file.name.ifBlank { "Document Viewer" }
        baseToolbarSubtitle = if (file.exists()) {
            "${FormatUtils.formatFileSize(file.length())} • ${file.extension.uppercase().ifBlank { "FILE" }}"
        } else {
            "File not found"
        }
        binding.toolbar.subtitle = baseToolbarSubtitle

        if (!file.exists() || !file.canRead()) {
            showErrorCard("Cannot open file", "The file does not exist or permission was denied:\n${file.absolutePath}")
            return
        }

        val kind = FileTypeRegistry.viewerKindFor(file.toDocumentItem())
        when (kind) {
            ViewerKind.PDF -> attachPdfViewer(file)
            ViewerKind.IMAGE -> attachImageViewer(file)
            ViewerKind.VIDEO -> {
                val videos = resolveSiblings(file, ViewerKind.VIDEO)
                val startIdx = videos.indexOfFirst { it.absolutePath == file.absolutePath }.coerceAtLeast(0)
                val sources = videos.map {
                    MediaSourceItem(
                        uri = Uri.fromFile(it),
                        title = it.name,
                        subtitle = FormatUtils.formatFileSize(it.length()),
                        file = it
                    )
                }
                attachVideoViewer(sources, startIdx)
            }
            ViewerKind.AUDIO -> {
                val tracks = resolveSiblings(file, ViewerKind.AUDIO)
                val startIdx = tracks.indexOfFirst { it.absolutePath == file.absolutePath }.coerceAtLeast(0)
                val sources = tracks.map {
                    MediaSourceItem(
                        uri = Uri.fromFile(it),
                        title = it.nameWithoutExtension.ifBlank { it.name },
                        subtitle = FormatUtils.formatFileSize(it.length()),
                        file = it
                    )
                }
                attachAudioViewer(sources, startIdx)
            }
            ViewerKind.TEXT_CODE -> attachTextCodeViewer(file)
            ViewerKind.MARKDOWN -> attachMarkdownPreviewViewer(file)
            ViewerKind.HTML_WEB -> attachHtmlReaderViewer(file)
            ViewerKind.OFFICE_DOC, ViewerKind.SPREADSHEET_CSV -> attachStructuredOfficeViewer(file)
            ViewerKind.ARCHIVE -> {
                val sub = ViewGenericListViewerBinding.inflate(layoutInflater, binding.viewerContentContainer, true)
                OfficeAndArchivePanes.bindArchiveViewer(
                    requireContext(),
                    sub,
                    file,
                    requireContext().graphiumContainer(),
                    viewLifecycleOwner.lifecycleScope,
                    chromeHost
                )
            }
            ViewerKind.APK -> {
                val sub = ViewGenericListViewerBinding.inflate(layoutInflater, binding.viewerContentContainer, true)
                OfficeAndArchivePanes.bindApkViewer(
                    requireContext(),
                    sub,
                    file,
                    requireContext().graphiumContainer(),
                    viewLifecycleOwner.lifecycleScope,
                    chromeHost
                ) { openExternal(activeFile ?: file) }
            }
            ViewerKind.EXTERNAL_HEX -> {
                val sub = ViewGenericListViewerBinding.inflate(layoutInflater, binding.viewerContentContainer, true)
                OfficeAndArchivePanes.bindHexFallbackViewer(
                    requireContext(),
                    sub,
                    file,
                    viewLifecycleOwner.lifecycleScope,
                    chromeHost
                )
            }
        }
    }

    private fun updateToolbarSubtitle(subtitle: String) {
        baseToolbarSubtitle = subtitle
        if (_binding != null) {
            binding.toolbar.subtitle = subtitle
        }
    }

    private fun updateMenuActions(actions: List<ViewerMenuAction>) {
        typeMenuActions = actions
    }

    private fun updateBottomNav(
        pageLabel: String,
        canPrev: Boolean,
        canNext: Boolean,
        onPrev: (() -> Unit)? = null,
        onNext: (() -> Unit)? = null,
        onPageTap: (() -> Unit)? = null
    ) {
        if (_binding == null) return
        val showProgress = pageLabel.isNotBlank() && pageLabel != "1 / 1" && (canPrev || canNext || pageLabel == "Editing")
        binding.toolbar.subtitle = if (showProgress) {
            if (baseToolbarSubtitle.isNotBlank()) "$baseToolbarSubtitle • $pageLabel" else pageLabel
        } else {
            baseToolbarSubtitle
        }
    }

    private fun showMoreMenu(anchor: View) {
        val currentFile = activeFile
        val popup = PopupMenu(requireContext(), anchor)
        var nextId = 1
        val handlers = HashMap<Int, () -> Unit>()

        typeMenuActions.forEach { action ->
            val id = nextId++
            popup.menu.add(0, id, id, action.title)
            handlers[id] = action.onSelect
        }

        val fsId = nextId++
        popup.menu.add(0, fsId, fsId, if (isFullscreen) "Exit Full Screen" else "Full Screen")
        handlers[fsId] = { setFullscreen(!isFullscreen) }

        if (currentFile != null) {
            val shareId = nextId++
            popup.menu.add(1, shareId, shareId, "Share")
            handlers[shareId] = { shareFile(currentFile) }

            val openExternalId = nextId++
            popup.menu.add(1, openExternalId, openExternalId, "Open With External App")
            handlers[openExternalId] = { openExternal(currentFile) }

            val infoId = nextId
            popup.menu.add(1, infoId, infoId, "File Info")
            handlers[infoId] = { showFileInfoDialog(currentFile) }
        }

        popup.setOnMenuItemClickListener { menuItem ->
            handlers[menuItem.itemId]?.invoke()
            true
        }
        popup.show()
    }

    private fun showGoToPageDialog(currentPageZeroBased: Int, totalPages: Int, onGoTo: (Int) -> Unit) {
        if (totalPages <= 1) return
        val input = EditText(requireContext()).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            hint = "Page 1–$totalPages"
            setText((currentPageZeroBased + 1).toString())
            selectAll()
        }
        val pad = (resources.displayMetrics.density * 20).toInt()
        val box = LinearLayout(requireContext()).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(input, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Go to Page (1–$totalPages)")
            .setView(box)
            .setPositiveButton("Go") { _, _ ->
                val pageNum = input.text.toString().toIntOrNull()
                if (pageNum != null && pageNum in 1..totalPages) {
                    onGoTo(pageNum - 1)
                } else {
                    Toast.makeText(requireContext(), "Enter a page between 1 and $totalPages", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun attachPdfViewer(file: File) {
        val sub = ViewPdfViewerBinding.inflate(layoutInflater, binding.viewerContentContainer, true)
        val pdfRecycler = sub.pdfPagesRecycler as ZoomablePdfRecyclerView
        pdfPagesRecyclerRef = pdfRecycler
        val container = requireContext().graphiumContainer()
        val engine = PdfEngine(requireContext(), file).also { pdfEngine = it }
        val lm = LinearLayoutManager(requireContext())
        pdfRecycler.layoutManager = lm
        pdfRecycler.onDocumentSingleTap = {
            setFullscreen(!isFullscreen)
        }

        var currentPage = 0
        var totalPages = 0
        var selectedPageIdx = -1
        var selectedText = ""
        var activeSearchQuery = ""
        var annotationsByPage: Map<Int, List<PdfAnnotationEntity>> = emptyMap()
        val searchHighlightsByPage = mutableMapOf<Int, List<RectF>>()
        var searchHits: List<Pair<Int, RectF>> = emptyList()
        var activeMatchIndex = -1
        var pagesAdapter: PdfPagesAdapter? = null

        fun refreshAnnotationBanner() {
            if (_binding == null) return
            val notes = annotationsByPage[currentPage].orEmpty()
            if (notes.isEmpty()) {
                sub.annotationsText.isVisible = false
            } else {
                sub.annotationsText.isVisible = true
                sub.annotationsText.text = notes.joinToString("\n") { "• ${it.noteText}" }
            }
        }

        fun updateSelectionUi(pageIdx: Int, result: PdfSelectionResult?) {
            if (_binding == null) return
            selectedPageIdx = if (result != null) pageIdx else -1
            selectedText = result?.selectedText.orEmpty()
            pagesAdapter?.setSelection(pageIdx, result)
            sub.selectionBarCard.isVisible = selectedText.isNotEmpty()
        }

        lateinit var scrollToPage: (Int) -> Unit

        fun publishCurrentPage(index: Int) {
            if (totalPages <= 0 || _binding == null) return
            val clamped = index.coerceIn(0, totalPages - 1)
            currentPage = clamped
            updateBottomNav(
                pageLabel = "Page ${clamped + 1} / $totalPages",
                canPrev = clamped > 0,
                canNext = clamped < totalPages - 1
            )
            refreshAnnotationBanner()
        }

        scrollToPage = { index ->
            if (index in 0 until totalPages) {
                lm.scrollToPositionWithOffset(index, 0)
                publishCurrentPage(index)
            }
        }

        fun updatePdfSearchCounterAndHighlight(jumpToActive: Boolean) {
            if (_binding == null) return
            val total = searchHits.size
            val hasHits = total > 0 && activeMatchIndex in 0 until total
            sub.pdfSearchCountText.text = when {
                activeSearchQuery.isBlank() -> ""
                hasHits -> "${activeMatchIndex + 1}/$total"
                else -> "0/0"
            }
            sub.pdfSearchPrevBtn.isEnabled = total > 0
            sub.pdfSearchPrevBtn.alpha = if (total > 0) 1f else 0.32f
            sub.pdfSearchNextBtn.isEnabled = total > 0
            sub.pdfSearchNextBtn.alpha = if (total > 0) 1f else 0.32f

            val activeHit = if (hasHits) searchHits[activeMatchIndex] else null
            pagesAdapter?.updateSearchHighlights(
                map = searchHighlightsByPage.toMap(),
                activePage = activeHit?.first ?: -1,
                activeRect = activeHit?.second
            )
            if (jumpToActive && activeHit != null) {
                scrollToPage(activeHit.first)
            }
        }

        fun stepPdfSearchMatch(delta: Int) {
            if (searchHits.isEmpty()) return
            val next = if (activeMatchIndex < 0) 0 else (activeMatchIndex + delta + searchHits.size) % searchHits.size
            activeMatchIndex = next
            updatePdfSearchCounterAndHighlight(jumpToActive = true)
        }

        fun runSearchAcrossPages(query: String) {
            activeSearchQuery = query
            pdfSearchJob?.cancel()
            searchHighlightsByPage.clear()
            searchHits = emptyList()
            activeMatchIndex = -1
            if (query.isBlank()) {
                updatePdfSearchCounterAndHighlight(jumpToActive = false)
                return
            }
            sub.pdfSearchCountText.text = "..."
            pdfSearchJob = viewLifecycleOwner.lifecycleScope.launch {
                delay(220L)
                val collected = mutableListOf<Pair<Int, RectF>>()
                for (p in 0 until totalPages) {
                    if (!isActive) return@launch
                    val rects = engine.searchOnPage(p, query)
                    if (rects.isNotEmpty()) {
                        searchHighlightsByPage[p] = rects
                        rects.forEach { collected.add(p to it) }
                    }
                }
                if (_binding != null && activeSearchQuery == query) {
                    searchHits = collected
                    activeMatchIndex = if (collected.isNotEmpty()) 0 else -1
                    updatePdfSearchCounterAndHighlight(jumpToActive = collected.isNotEmpty())
                }
            }
        }

        fun openPageTextDialog() {
            viewLifecycleOwner.lifecycleScope.launch {
                val pageText = engine.extractPageText(currentPage)
                if (pageText.isBlank()) {
                    Toast.makeText(requireContext(), "No selectable text found on page ${currentPage + 1}", Toast.LENGTH_SHORT).show()
                    return@launch
                }
                val scroll = ScrollView(requireContext()).apply {
                    val pad = (resources.displayMetrics.density * 18).toInt()
                    setPadding(pad, pad, pad, pad)
                }
                val tv = TextView(requireContext()).apply {
                    setText(pageText, TextView.BufferType.SPANNABLE)
                    setTextIsSelectable(true)
                    textSize = 14f
                    setLineSpacing(4f, 1.15f)
                }
                scroll.addView(tv)
                MaterialAlertDialogBuilder(requireContext())
                    .setTitle("Page ${currentPage + 1} Text (Select & Copy)")
                    .setView(scroll)
                    .setPositiveButton("Copy All") { _, _ -> copyTextToClipboard(pageText) }
                    .setNegativeButton("Close", null)
                    .show()
            }
        }

        fun openAddNoteDialog() {
            val input = EditText(requireContext()).apply {
                hint = "Note for page ${currentPage + 1}"
            }
            val pad = (resources.displayMetrics.density * 20).toInt()
            val box = LinearLayout(requireContext()).apply {
                setPadding(pad, pad / 2, pad, 0)
                addView(input, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            }
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Add PDF Annotation")
                .setView(box)
                .setPositiveButton("Save") { _, _ ->
                    val note = input.text.toString().trim()
                    if (note.isNotEmpty()) {
                        viewLifecycleOwner.lifecycleScope.launch {
                            container.addPdfAnnotation(
                                filePath = file.absolutePath,
                                pageIndex = currentPage,
                                noteText = note
                            )
                        }
                    }
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        fun syncPdfMenu() {
            updateMenuActions(
                listOf(
                    ViewerMenuAction(if (sub.pdfSearchBar.isVisible) "Hide Search" else "Find in PDF") {
                        sub.pdfSearchBar.isVisible = !sub.pdfSearchBar.isVisible
                        if (!sub.pdfSearchBar.isVisible) {
                            sub.pdfSearchEditText.setText("")
                            runSearchAcrossPages("")
                        } else {
                            sub.pdfSearchEditText.requestFocus()
                        }
                        syncPdfMenu()
                    },
                    ViewerMenuAction("Select / Copy Page Text") { openPageTextDialog() },
                    ViewerMenuAction("Add Page Note") { openAddNoteDialog() },
                    ViewerMenuAction("Go to Page...") {
                        showGoToPageDialog(currentPage, totalPages) { scrollToPage(it) }
                    },
                    ViewerMenuAction("Reset Zoom") {
                        pdfRecycler.resetZoom()
                    },
                    ViewerMenuAction("Print PDF") { printPdfFile(file) }
                )
            )
        }

        sub.pdfPagesRecycler.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (totalPages <= 0) return
                val first = lm.findFirstVisibleItemPosition()
                val last = lm.findLastVisibleItemPosition()
                if (first == RecyclerView.NO_POSITION) return
                val centerY = rv.height / 2
                var bestPos = first
                var bestDist = Int.MAX_VALUE
                for (p in first..last) {
                    val child = lm.findViewByPosition(p) ?: continue
                    val childCenter = (child.top + child.bottom) / 2
                    val dist = kotlin.math.abs(childCenter - centerY)
                    if (dist < bestDist) {
                        bestDist = dist
                        bestPos = p
                    }
                }
                if (bestPos != currentPage) {
                    publishCurrentPage(bestPos)
                }
            }
        })

        syncPdfMenu()

        viewLifecycleOwner.lifecycleScope.launch {
            val opened = engine.open()
            if (!opened || engine.pageCount <= 0) {
                showErrorCard("Cannot render PDF", "This PDF may be password-protected or corrupted.")
                return@launch
            }
            totalPages = engine.pageCount

            val screenW = resources.displayMetrics.widthPixels.coerceAtLeast(1080)
            val adapter = PdfPagesAdapter(
                totalPages = totalPages,
                engine = engine,
                screenWidthPx = screenW,
                scope = viewLifecycleOwner.lifecycleScope,
                scaleProvider = { pdfRecycler.zoomScale },
                panXProvider = { pdfRecycler.panX },
                viewportHeightProvider = { pdfRecycler.height },
                onSelectionGesture = { pageIdx, sx, sy, ex, ey ->
                    pdfSelectJob?.cancel()
                    pdfSelectJob = viewLifecycleOwner.lifecycleScope.launch {
                        val sel = engine.selectText(pageIdx, sx, sy, ex, ey)
                        if (_binding != null && sel != null) {
                            updateSelectionUi(pageIdx, sel)
                        }
                    }
                },
                onSelectionCleared = {
                    updateSelectionUi(-1, null)
                }
            )
            pagesAdapter = adapter
            pdfRecycler.adapter = adapter
            publishCurrentPage(0)
        }

        viewLifecycleOwner.lifecycleScope.launch {
            container.observePdfAnnotations(file.absolutePath).collectLatest { list ->
                annotationsByPage = list.groupBy { it.pageIndex }
                refreshAnnotationBanner()
            }
        }

        sub.pdfSearchEditText.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                runSearchAcrossPages(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        sub.pdfSearchPrevBtn.setOnClickListener { stepPdfSearchMatch(-1) }
        sub.pdfSearchNextBtn.setOnClickListener { stepPdfSearchMatch(+1) }
        updatePdfSearchCounterAndHighlight(jumpToActive = false)

        sub.copySelectionBtn.setOnClickListener {
            if (selectedText.isNotEmpty()) copyTextToClipboard(selectedText)
        }
        sub.selectAllPdfBtn.setOnClickListener {
            val targetPage = if (selectedPageIdx >= 0) selectedPageIdx else currentPage
            viewLifecycleOwner.lifecycleScope.launch {
                val all = engine.selectAllText(targetPage)
                if (all != null) updateSelectionUi(targetPage, all)
            }
        }
        sub.shareSelectionBtn.setOnClickListener {
            if (selectedText.isNotEmpty()) {
                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, selectedText)
                }
                startActivity(Intent.createChooser(sendIntent, "Share selected text"))
            }
        }
        sub.clearSelectionBtn.setOnClickListener { updateSelectionUi(-1, null) }
    }

    private fun copyTextToClipboard(text: String) {
        val cm = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Document Selection", text))
        Toast.makeText(requireContext(), "Copied to clipboard", Toast.LENGTH_SHORT).show()
    }

    private fun attachImageViewer(file: File) {
        val sub = ViewImageViewerBinding.inflate(layoutInflater, binding.viewerContentContainer, true)
        imagePagerRef = sub.imagePager
        val siblings = resolveSiblings(file, ViewerKind.IMAGE)
        var currentIndex = siblings.indexOfFirst { it.absolutePath == file.absolutePath }.coerceAtLeast(0)

        val pagerAdapter = ImageGalleryPagerAdapter(siblings)
        sub.imagePager.adapter = pagerAdapter
        sub.imagePager.offscreenPageLimit = 1

        fun onPageChanged(idx: Int) {
            if (siblings.isEmpty() || _binding == null) return
            currentIndex = idx.coerceIn(0, siblings.lastIndex)
            val target = siblings[currentIndex]
            activeFile = target
            binding.toolbar.title = target.name
            binding.toolbar.subtitle = FormatUtils.formatFileSize(target.length())
            updateBottomNav(
                pageLabel = "${currentIndex + 1} / ${siblings.size}",
                canPrev = currentIndex > 0,
                canNext = currentIndex < siblings.lastIndex,
                onPrev = {
                    if (currentIndex > 0) sub.imagePager.setCurrentItem(currentIndex - 1, true)
                },
                onNext = {
                    if (currentIndex < siblings.lastIndex) sub.imagePager.setCurrentItem(currentIndex + 1, true)
                },
                onPageTap = {
                    if (siblings.size > 1) {
                        showGoToPageDialog(currentIndex, siblings.size) { targetIdx ->
                            sub.imagePager.setCurrentItem(targetIdx, false)
                        }
                    }
                }
            )
        }

        fun syncImageMenu() {
            val running = slideshowJob?.isActive == true
            updateMenuActions(
                listOf(
                    ViewerMenuAction(if (running) "Stop Slideshow" else "Start Slideshow") {
                        if (slideshowJob?.isActive == true) {
                            slideshowJob?.cancel()
                            Toast.makeText(requireContext(), "Slideshow stopped", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(requireContext(), "Slideshow started", Toast.LENGTH_SHORT).show()
                            slideshowJob = viewLifecycleOwner.lifecycleScope.launch {
                                while (isActive) {
                                    delay(3000)
                                    val next = (currentIndex + 1) % siblings.size
                                    sub.imagePager.setCurrentItem(next, true)
                                }
                            }
                        }
                        syncImageMenu()
                    },
                    ViewerMenuAction("Reset Zoom") {
                        val rv = sub.imagePager.getChildAt(0) as? RecyclerView
                        val vh = rv?.findViewHolderForAdapterPosition(currentIndex) as? ImageGalleryPagerAdapter.VH
                        vh?.imageView?.resetZoom()
                    }
                )
            )
        }

        imagePagerCallback = object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                onPageChanged(position)
            }
        }.also { sub.imagePager.registerOnPageChangeCallback(it) }

        syncImageMenu()
        sub.imagePager.setCurrentItem(currentIndex, false)
        onPageChanged(currentIndex)
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun attachVideoViewer(videos: List<MediaSourceItem>, initialIndex: Int) {
        val sub = ViewVideoViewerBinding.inflate(layoutInflater, binding.viewerContentContainer, true)
        var currentIndex = initialIndex.coerceIn(0, (videos.size - 1).coerceAtLeast(0))

        val player = ExoPlayer.Builder(requireContext()).build().also { exoPlayer = it }
        sub.playerView.player = player

        val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
        var currentSpeed = 1.0f
        var isMuted = false
        val resizeModes = listOf(
            AspectRatioFrameLayout.RESIZE_MODE_FIT to "Fit",
            AspectRatioFrameLayout.RESIZE_MODE_ZOOM to "Zoom",
            AspectRatioFrameLayout.RESIZE_MODE_FILL to "Stretch"
        )
        var resizeIdx = 0

        lateinit var playVideoAt: (Int) -> Unit

        fun pickSubtitles() {
            val currentTarget = videos[currentIndex]
            pendingSubtitleCallback = { subtitleUri ->
                val mime = if (subtitleUri.toString().endsWith(".vtt", ignoreCase = true)) {
                    MimeTypes.TEXT_VTT
                } else {
                    MimeTypes.APPLICATION_SUBRIP
                }
                val subtitleConfig = MediaItem.SubtitleConfiguration.Builder(subtitleUri)
                    .setMimeType(mime)
                    .setLanguage("en")
                    .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                    .build()
                val pos = player.currentPosition
                val item = MediaItem.Builder()
                    .setUri(currentTarget.uri)
                    .setSubtitleConfigurations(listOf(subtitleConfig))
                    .build()
                player.setMediaItem(item)
                player.prepare()
                player.seekTo(pos)
                player.playWhenReady = true
                Toast.makeText(requireContext(), "Subtitles attached", Toast.LENGTH_SHORT).show()
            }
            subtitlePicker.launch(arrayOf("*/*"))
        }

        fun pickSpeed() {
            val labels = speeds.map { "${it}x" }.toTypedArray()
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Playback Speed")
                .setItems(labels) { _, which ->
                    currentSpeed = speeds[which]
                    player.playbackParameters = PlaybackParameters(currentSpeed)
                    sub.videoSpeedBtn.text = "${currentSpeed}x"
                }
                .show()
        }

        fun toggleMute() {
            isMuted = !isMuted
            player.volume = if (isMuted) 0f else 1f
            sub.videoMuteBtn.setImageResource(
                if (isMuted) DesignR.drawable.ic_volume_off else DesignR.drawable.ic_volume_up
            )
        }

        fun cycleAspectRatio() {
            resizeIdx = (resizeIdx + 1) % resizeModes.size
            val (mode, label) = resizeModes[resizeIdx]
            sub.playerView.resizeMode = mode
            Toast.makeText(requireContext(), "Aspect: $label", Toast.LENGTH_SHORT).show()
        }

        fun syncVideoMenu() {
            updateMenuActions(
                listOf(
                    ViewerMenuAction("Load Subtitles (.srt / .vtt)") { pickSubtitles() },
                    ViewerMenuAction("Playback Speed (${currentSpeed}x)") { pickSpeed() },
                    ViewerMenuAction("Aspect Ratio (${resizeModes[resizeIdx].second})") { cycleAspectRatio() }
                )
            )
        }

        playVideoAt = { idx ->
            currentIndex = (idx + videos.size) % videos.size
            val target = videos[currentIndex]
            activeFile = target.file
            activeExternalUri = target.uri
            binding.toolbar.title = target.title
            baseToolbarSubtitle = target.subtitle
            binding.toolbar.subtitle = baseToolbarSubtitle

            sub.videoIndexText.text = "${currentIndex + 1} / ${videos.size}"
            val hasMultiple = videos.size > 1
            sub.prevVideoBtn.isEnabled = hasMultiple
            sub.prevVideoBtn.alpha = if (hasMultiple) 1f else 0.35f
            sub.nextVideoBtn.isEnabled = hasMultiple
            sub.nextVideoBtn.alpha = if (hasMultiple) 1f else 0.35f

            player.setMediaItem(MediaItem.fromUri(target.uri))
            player.playbackParameters = PlaybackParameters(currentSpeed)
            player.volume = if (isMuted) 0f else 1f
            player.prepare()
            player.playWhenReady = true
            syncVideoMenu()
        }

        sub.prevVideoBtn.setOnClickListener { if (videos.size > 1) playVideoAt(currentIndex - 1) }
        sub.nextVideoBtn.setOnClickListener { if (videos.size > 1) playVideoAt(currentIndex + 1) }
        sub.videoSpeedBtn.setOnClickListener { pickSpeed() }
        sub.aspectRatioBtn.setOnClickListener { cycleAspectRatio() }
        sub.videoMuteBtn.setOnClickListener { toggleMute() }
        sub.videoSubtitlesBtn.setOnClickListener { pickSubtitles() }

        playVideoAt(currentIndex)
    }

    private fun attachAudioViewer(tracks: List<MediaSourceItem>, initialIndex: Int) {
        val sub = ViewAudioViewerBinding.inflate(layoutInflater, binding.viewerContentContainer, true)
        var currentIndex = initialIndex.coerceIn(0, (tracks.size - 1).coerceAtLeast(0))

        val player = ExoPlayer.Builder(requireContext()).build().also { exoPlayer = it }
        val speeds = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
        var currentSpeed = 1.0f
        var repeatMode = 0 // 0 = Off, 1 = Repeat One, 2 = Repeat All
        var showPlaylist = tracks.size > 1
        var isScrubbing = false

        sub.playlistCard.isVisible = showPlaylist
        sub.queuePillBtn.isVisible = tracks.size > 1

        fun updatePlayPauseIcon(playing: Boolean) {
            sub.playPauseIcon.setImageResource(
                if (playing) DesignR.drawable.ic_pause else DesignR.drawable.ic_play
            )
        }

        fun updateRepeatUi() {
            player.repeatMode = if (repeatMode == 1) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            sub.repeatPillBtn.text = when (repeatMode) {
                1 -> "Repeat 1"
                2 -> "Repeat All"
                else -> "Repeat Off"
            }
        }

        fun syncAudioMenu() {
            val actions = mutableListOf(
                ViewerMenuAction("Playback Speed (${currentSpeed}x)") {
                    val labels = speeds.map { "${it}x" }.toTypedArray()
                    MaterialAlertDialogBuilder(requireContext())
                        .setTitle("Playback Speed")
                        .setItems(labels) { _, which ->
                            currentSpeed = speeds[which]
                            player.playbackParameters = PlaybackParameters(currentSpeed)
                            sub.speedPillBtn.text = "${currentSpeed}x"
                            syncAudioMenu()
                        }
                        .show()
                }
            )
            if (tracks.size > 1) {
                actions.add(
                    0,
                    ViewerMenuAction(if (showPlaylist) "Hide Queue" else "Show Queue") {
                        showPlaylist = !showPlaylist
                        sub.playlistCard.isVisible = showPlaylist
                        syncAudioMenu()
                    }
                )
            }
            updateMenuActions(actions)
        }

        lateinit var playlistAdapter: RecyclerView.Adapter<RecyclerView.ViewHolder>
        lateinit var playTrack: (Int) -> Unit

        fun loadMetadataFor(target: MediaSourceItem) {
            metadataJob?.cancel()
            sub.albumArtImage.isVisible = false
            sub.albumArtFallbackIcon.isVisible = true
            sub.trackArtistText.text = if (tracks.size > 1) {
                "${target.subtitle} • Track ${currentIndex + 1} of ${tracks.size}"
            } else {
                target.subtitle
            }
            val ctx = context?.applicationContext ?: return
            metadataJob = viewLifecycleOwner.lifecycleScope.launch {
                val meta = withContext(Dispatchers.IO) {
                    runCatching {
                        val mmr = MediaMetadataRetriever()
                        try {
                            if (target.file != null) {
                                mmr.setDataSource(target.file.absolutePath)
                            } else {
                                mmr.setDataSource(ctx, target.uri)
                            }
                            val title = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                            val artist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                            val album = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                            val pic = mmr.embeddedPicture?.let { bytes ->
                                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                            }
                            Triple(title, listOfNotNull(artist, album).filter { it.isNotBlank() }.joinToString(" • "), pic)
                        } finally {
                            mmr.release()
                        }
                    }.getOrNull()
                }
                if (_binding == null || meta == null) return@launch
                if (!meta.first.isNullOrBlank()) {
                    sub.trackTitleText.text = meta.first
                }
                if (meta.second.isNotBlank()) {
                    sub.trackArtistText.text = if (tracks.size > 1) {
                        "${meta.second} • ${currentIndex + 1}/${tracks.size}"
                    } else {
                        meta.second
                    }
                }
                if (meta.third != null) {
                    sub.albumArtImage.setImageBitmap(meta.third)
                    sub.albumArtImage.isVisible = true
                    sub.albumArtFallbackIcon.isVisible = false
                }
            }
        }

        playTrack = { index ->
            currentIndex = (index + tracks.size) % tracks.size
            val target = tracks[currentIndex]
            activeFile = target.file
            activeExternalUri = target.uri
            binding.toolbar.title = target.file?.name ?: target.title
            baseToolbarSubtitle = target.subtitle
            binding.toolbar.subtitle = baseToolbarSubtitle
            sub.trackTitleText.text = target.title
            sub.playlistHeader.text = "Up Next (${currentIndex + 1} / ${tracks.size})"

            val hasMultiple = tracks.size > 1
            sub.prevTrackBtn.isEnabled = hasMultiple
            sub.prevTrackBtn.alpha = if (hasMultiple) 1f else 0.35f
            sub.nextTrackBtn.isEnabled = hasMultiple
            sub.nextTrackBtn.alpha = if (hasMultiple) 1f else 0.35f

            player.setMediaItem(MediaItem.fromUri(target.uri))
            player.playbackParameters = PlaybackParameters(currentSpeed)
            player.prepare()
            player.playWhenReady = true
            updatePlayPauseIcon(true)
            loadMetadataFor(target)
            playlistAdapter.notifyDataSetChanged()
            if (showPlaylist) sub.playlistRecycler.scrollToPosition(currentIndex)
        }

        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (_binding != null) updatePlayPauseIcon(isPlaying)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED && _binding != null) {
                    if (tracks.size > 1 && (currentIndex < tracks.lastIndex || repeatMode == 2)) {
                        playTrack(currentIndex + 1)
                    } else if (repeatMode == 2) {
                        player.seekTo(0)
                        player.play()
                    } else {
                        updatePlayPauseIcon(false)
                    }
                }
            }
        })

        sub.playPauseBtn.setOnClickListener {
            if (player.isPlaying) {
                player.pause()
            } else {
                if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
                player.play()
            }
        }
        sub.prevTrackBtn.setOnClickListener {
            if (player.currentPosition > 3000L) {
                player.seekTo(0)
            } else if (tracks.size > 1) {
                playTrack(currentIndex - 1)
            }
        }
        sub.nextTrackBtn.setOnClickListener {
            if (tracks.size > 1) playTrack(currentIndex + 1)
        }
        sub.rewind10Btn.setOnClickListener {
            player.seekTo((player.currentPosition - 10_000L).coerceAtLeast(0L))
        }
        sub.forward10Btn.setOnClickListener {
            val dur = player.duration.coerceAtLeast(0L)
            val targetPos = player.currentPosition + 10_000L
            player.seekTo(if (dur > 0L) targetPos.coerceAtMost(dur) else targetPos)
        }
        sub.speedPillBtn.setOnClickListener {
            val nextIdx = (speeds.indexOf(currentSpeed) + 1) % speeds.size
            currentSpeed = speeds[nextIdx]
            player.playbackParameters = PlaybackParameters(currentSpeed)
            sub.speedPillBtn.text = "${currentSpeed}x"
            syncAudioMenu()
        }
        sub.repeatPillBtn.setOnClickListener {
            repeatMode = (repeatMode + 1) % 3
            updateRepeatUi()
        }
        sub.queuePillBtn.setOnClickListener {
            showPlaylist = !showPlaylist
            sub.playlistCard.isVisible = showPlaylist
            syncAudioMenu()
        }

        sub.audioSeekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    sub.elapsedTimeText.text = formatMillis(progress.toLong())
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {
                isScrubbing = true
            }
            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                isScrubbing = false
                if (seekBar != null) player.seekTo(seekBar.progress.toLong())
            }
        })

        sub.playlistRecycler.layoutManager = LinearLayoutManager(requireContext())
        playlistAdapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                val d = parent.resources.displayMetrics.density
                val tv = TextView(parent.context).apply {
                    setPadding((10 * d).toInt(), (10 * d).toInt(), (10 * d).toInt(), (10 * d).toInt())
                    textSize = 14f
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    layoutParams = RecyclerView.LayoutParams(
                        RecyclerView.LayoutParams.MATCH_PARENT,
                        RecyclerView.LayoutParams.WRAP_CONTENT
                    )
                }
                return object : RecyclerView.ViewHolder(tv) {}
            }

            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                val track = tracks[position]
                val isCurrent = position == currentIndex
                val tv = holder.itemView as TextView
                tv.text = if (isCurrent) "▶  ${track.title}" else "${position + 1}. ${track.title}"
                tv.setTypeface(null, if (isCurrent) Typeface.BOLD else Typeface.NORMAL)
                val colorAttr = if (isCurrent) {
                    androidx.appcompat.R.attr.colorPrimary
                } else {
                    com.google.android.material.R.attr.colorOnSurface
                }
                tv.setTextColor(MaterialColors.getColor(tv, colorAttr))
                tv.setOnClickListener { playTrack(position) }
            }

            override fun getItemCount(): Int = tracks.size
        }
        sub.playlistRecycler.adapter = playlistAdapter

        updateRepeatUi()
        syncAudioMenu()
        playTrack(currentIndex)
        audioTickerJob = viewLifecycleOwner.lifecycleScope.launch {
            while (isActive) {
                val dur = player.duration.coerceAtLeast(0L)
                val pos = player.currentPosition.coerceAtLeast(0L)
                if (!isScrubbing) {
                    sub.audioSeekBar.max = dur.toInt().coerceAtLeast(1)
                    sub.audioSeekBar.progress = pos.toInt()
                    sub.elapsedTimeText.text = formatMillis(pos)
                }
                sub.totalTimeText.text = formatMillis(dur)
                delay(400)
            }
        }
    }

    private fun attachMarkdownPreviewViewer(file: File) {
        updateToolbarSubtitle("Rendering Markdown…")
        updateBottomNav("1 / 1", canPrev = false, canNext = false)
        viewLifecycleOwner.lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    val decoded = TextDocumentCodec.decode(file.readBytes())
                    val html = MarkdownToHtmlRenderer.renderToHtml(decoded.text)
                    val words = decoded.text.split(Regex("\\s+")).count { it.isNotBlank() }
                    Triple(html, decoded.text, words)
                }
            }
            if (_binding == null || activeFile?.absolutePath != file.absolutePath) return@launch
            loaded.onSuccess { (html, plain, words) ->
                binding.viewerContentContainer.removeAllViews()
                activeCleanupAction = RichWebDocumentPane.attach(
                    context = requireContext(),
                    container = binding.viewerContentContainer,
                    config = RichWebDocumentPane.Config(
                        title = file.name,
                        subtitle = "Markdown • $words words",
                        sanitizedHtml = html,
                        plainText = plain,
                        secondaryModeLabel = "Edit Markdown",
                        onSwitchSecondaryMode = {
                            if (_binding != null) {
                                releaseActiveViewerResources()
                                binding.viewerContentContainer.removeAllViews()
                                attachTextCodeViewer(file, startInEditMode = true, richPreviewReturnLabel = "Preview Markdown")
                            }
                        },
                    ),
                    host = chromeHost,
                )
            }.onFailure { err ->
                showErrorCard("Could not open Markdown", err.message ?: "Failed to read file.")
            }
        }
    }

    private fun attachHtmlReaderViewer(file: File) {
        updateToolbarSubtitle("Loading HTML…")
        updateBottomNav("1 / 1", canPrev = false, canNext = false)
        viewLifecycleOwner.lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    val decoded = TextDocumentCodec.decode(file.readBytes())
                    val sanitized = HtmlDocumentSanitizer.sanitize(decoded.text, isFragment = false)
                    sanitized to decoded.text
                }
            }
            if (_binding == null || activeFile?.absolutePath != file.absolutePath) return@launch
            loaded.onSuccess { (sanitized, raw) ->
                binding.viewerContentContainer.removeAllViews()
                activeCleanupAction = RichWebDocumentPane.attach(
                    context = requireContext(),
                    container = binding.viewerContentContainer,
                    config = RichWebDocumentPane.Config(
                        title = file.name,
                        subtitle = "HTML Reader • ${FormatUtils.formatFileSize(file.length())}",
                        sanitizedHtml = sanitized,
                        plainText = raw,
                        secondaryModeLabel = "View / Edit Source",
                        onSwitchSecondaryMode = {
                            if (_binding != null) {
                                releaseActiveViewerResources()
                                binding.viewerContentContainer.removeAllViews()
                                attachTextCodeViewer(file, startInEditMode = false, richPreviewReturnLabel = "HTML Reader")
                            }
                        },
                    ),
                    host = chromeHost,
                )
            }.onFailure { err ->
                showErrorCard("Could not open HTML", err.message ?: "Failed to read file.")
            }
        }
    }

    private fun attachStructuredOfficeViewer(file: File) {
        updateToolbarSubtitle("Parsing ${file.name}…")
        updateBottomNav("1 / 1", canPrev = false, canNext = false)
        viewLifecycleOwner.lifecycleScope.launch {
            val parsed = OfficeDocumentParser.parseOfficeFile(file)
            if (_binding == null || activeFile?.absolutePath != file.absolutePath) return@launch
            binding.viewerContentContainer.removeAllViews()
            when (parsed) {
                is ParsedOfficeContent.RichHtml -> {
                    activeCleanupAction = RichWebDocumentPane.attach(
                        context = requireContext(),
                        container = binding.viewerContentContainer,
                        config = RichWebDocumentPane.Config(
                            title = parsed.title,
                            subtitle = parsed.subtitle,
                            sanitizedHtml = parsed.html,
                            plainText = parsed.plainText,
                        ),
                        host = chromeHost,
                    )
                }
                is ParsedOfficeContent.Spreadsheet -> {
                    SpreadsheetTablePane.attach(
                        context = requireContext(),
                        container = binding.viewerContentContainer,
                        file = file,
                        sheets = parsed.sheets,
                        canEditAsText = parsed.canEditAsText,
                        graphiumContainer = requireContext().graphiumContainer(),
                        scope = viewLifecycleOwner.lifecycleScope,
                        host = chromeHost,
                        onEditAsText = if (parsed.canEditAsText) {
                            {
                                if (_binding != null) {
                                    releaseActiveViewerResources()
                                    binding.viewerContentContainer.removeAllViews()
                                    attachTextCodeViewer(file, startInEditMode = true, richPreviewReturnLabel = "Table View")
                                }
                            }
                        } else null,
                    )
                }
                is ParsedOfficeContent.DocumentPages, is ParsedOfficeContent.UnsupportedBinary -> {
                    val sub = ViewGenericListViewerBinding.inflate(layoutInflater, binding.viewerContentContainer, true)
                    OfficeAndArchivePanes.bindOfficeViewer(
                        requireContext(),
                        sub,
                        file,
                        requireContext().graphiumContainer(),
                        viewLifecycleOwner.lifecycleScope,
                        chromeHost
                    )
                }
            }
        }
    }

    private fun attachTextCodeViewer(
        file: File,
        startInEditMode: Boolean = false,
        richPreviewReturnLabel: String? = null,
    ) {
        val sub = ViewTextCodeViewerBinding.inflate(layoutInflater, binding.viewerContentContainer, true)
        val container = requireContext().graphiumContainer()
        val ext = FileTypeRegistry.extensionFromName(file.name)
        val isMarkdownFile = ext in setOf("md", "markdown", "mdown", "mkd")
        val language = FileTypeRegistry.descriptorForExtension(ext)?.syntaxLanguage
        val isDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

        val markdownToolbar = if (isMarkdownFile) {
            MarkdownToolbarHelper.createToolbar(requireContext(), sub.codeEditText).also { tb ->
                tb.isVisible = false
                (sub.root as? LinearLayout)?.addView(tb, 1)
            }
        } else null

        val linesPerPage = 120
        val lm = LinearLayoutManager(requireContext())
        sub.codePagesRecycler.layoutManager = lm

        var rawContent = ""
        var detectedEncoding: TextDocumentEncoding? = TextDocumentEncoding.UTF_8
        var lines: List<String> = emptyList()
        var pageChunks: List<String> = emptyList()
        var currentPage = 0
        var totalPages = 1
        var editing = false

        val codeAdapter = CodePagesAdapter(language, isDark)
        sub.codePagesRecycler.adapter = codeAdapter

        lateinit var scrollToPage: (Int) -> Unit

        fun publishPage(pageIdx: Int) {
            if (_binding == null || editing) return
            val clamped = pageIdx.coerceIn(0, (totalPages - 1).coerceAtLeast(0))
            currentPage = clamped
            updateBottomNav(
                pageLabel = "${clamped + 1} / $totalPages",
                canPrev = clamped > 0,
                canNext = clamped < totalPages - 1,
                onPrev = { scrollToPage(currentPage - 1) },
                onNext = { scrollToPage(currentPage + 1) },
                onPageTap = {
                    if (totalPages > 1) showGoToPageDialog(currentPage, totalPages) { scrollToPage(it) }
                }
            )
        }

        scrollToPage = { idx ->
            val clamped = idx.coerceIn(0, (totalPages - 1).coerceAtLeast(0))
            lm.scrollToPositionWithOffset(clamped, 0)
            publishPage(clamped)
        }

        var textSearchHits: List<TextSearchHit> = emptyList()
        var activeTextMatchIdx = -1
        var activeTextQuery = ""

        fun updateTextSearchUi(jumpToActive: Boolean) {
            if (_binding == null) return
            val total = textSearchHits.size
            val hasHits = total > 0 && activeTextMatchIdx in 0 until total
            sub.textSearchCountText.text = when {
                activeTextQuery.isBlank() -> ""
                hasHits -> "${activeTextMatchIdx + 1}/$total"
                else -> "0/0"
            }
            sub.textSearchPrevBtn.isEnabled = total > 0
            sub.textSearchPrevBtn.alpha = if (total > 0) 1f else 0.32f
            sub.textSearchNextBtn.isEnabled = total > 0
            sub.textSearchNextBtn.alpha = if (total > 0) 1f else 0.32f

            val activeHit = if (hasHits) textSearchHits[activeTextMatchIdx] else null
            codeAdapter.submit(pageChunks, activeTextQuery, activeHit)
            if (jumpToActive && activeHit != null) {
                scrollToPage(activeHit.pageIdx)
            }
        }

        fun stepTextSearchMatch(delta: Int) {
            if (textSearchHits.isEmpty()) return
            activeTextMatchIdx = if (activeTextMatchIdx < 0) {
                0
            } else {
                (activeTextMatchIdx + delta + textSearchHits.size) % textSearchHits.size
            }
            updateTextSearchUi(jumpToActive = true)
        }

        fun rebuildPages(query: String, jumpToFirstMatch: Boolean = false) {
            activeTextQuery = query
            totalPages = if (lines.isEmpty()) 1 else ceil(lines.size / linesPerPage.toDouble()).toInt().coerceAtLeast(1)
            pageChunks = if (lines.isEmpty()) {
                listOf("")
            } else {
                (0 until totalPages).map { p ->
                    val from = p * linesPerPage
                    val to = minOf(from + linesPerPage, lines.size)
                    lines.subList(from, to).joinToString("\n")
                }
            }
            val hits = mutableListOf<TextSearchHit>()
            if (query.isNotBlank()) {
                val needle = query.lowercase()
                pageChunks.forEachIndexed { pageIdx, chunk ->
                    val hay = chunk.lowercase()
                    var start = hay.indexOf(needle)
                    while (start >= 0) {
                        hits.add(TextSearchHit(pageIdx, start, start + needle.length))
                        start = hay.indexOf(needle, start + needle.length.coerceAtLeast(1))
                    }
                }
            }
            textSearchHits = hits
            activeTextMatchIdx = if (hits.isNotEmpty()) 0 else -1
            updateTextSearchUi(jumpToActive = jumpToFirstMatch && hits.isNotEmpty())
            publishPage(currentPage)
        }

        sub.codePagesRecycler.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (editing) return
                val complete = lm.findFirstCompletelyVisibleItemPosition()
                val pos = if (complete != RecyclerView.NO_POSITION) complete else lm.findFirstVisibleItemPosition()
                if (pos != RecyclerView.NO_POSITION && pos != currentPage) {
                    publishPage(pos)
                }
            }
        })

        fun syncTextMenu() {
            val actions = mutableListOf<ViewerMenuAction>()
            if (richPreviewReturnLabel != null) {
                actions += ViewerMenuAction(richPreviewReturnLabel) {
                    if (editing) {
                        val updated = sub.codeEditText.text.toString()
                        if (updated != rawContent) {
                            viewLifecycleOwner.lifecycleScope.launch {
                                withContext(Dispatchers.IO) {
                                    runCatching {
                                        val bytes = TextDocumentCodec.encode(updated, detectedEncoding ?: TextDocumentEncoding.UTF_8)
                                        file.writeBytes(bytes)
                                    }
                                }
                                openFileInViewer(file)
                            }
                            return@ViewerMenuAction
                        }
                    }
                    openFileInViewer(file)
                }
            }
            actions += ViewerMenuAction(if (sub.textSearchBar.isVisible) "Hide Search" else "Find in Document") {
                sub.textSearchBar.isVisible = !sub.textSearchBar.isVisible
                if (!sub.textSearchBar.isVisible) {
                    sub.findEditText.setText("")
                    rebuildPages("")
                } else {
                    sub.findEditText.requestFocus()
                }
                syncTextMenu()
            }
            actions += ViewerMenuAction(if (editing) "Save Changes" else "Edit File") {
                if (!editing) {
                    editing = true
                    sub.codeEditText.setText(rawContent)
                    sub.codePagesRecycler.isVisible = false
                    sub.codeEditText.isVisible = true
                    markdownToolbar?.isVisible = true
                    updateBottomNav("Editing", canPrev = false, canNext = false)
                    syncTextMenu()
                } else {
                    val updated = sub.codeEditText.text.toString()
                    viewLifecycleOwner.lifecycleScope.launch {
                        val saved = withContext(Dispatchers.IO) {
                            runCatching {
                                val bytes = TextDocumentCodec.encode(updated, detectedEncoding ?: TextDocumentEncoding.UTF_8)
                                file.writeBytes(bytes)
                            }
                        }
                        saved.onSuccess {
                            rawContent = updated
                            lines = rawContent.split("\n")
                            editing = false
                            sub.codeEditText.isVisible = false
                            markdownToolbar?.isVisible = false
                            sub.codePagesRecycler.isVisible = true
                            rebuildPages(sub.findEditText.text?.toString().orEmpty())
                            syncTextMenu()
                            Toast.makeText(requireContext(), "File saved", Toast.LENGTH_SHORT).show()
                        }.onFailure { err ->
                            Toast.makeText(requireContext(), "Save failed: ${err.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
            actions += ViewerMenuAction("Copy All Text") {
                copyTextToClipboard(rawContent)
            }
            actions += ViewerMenuAction("Export to PDF") {
                viewLifecycleOwner.lifecycleScope.launch {
                    val outPdf = File(file.parentFile ?: requireContext().cacheDir, "${file.nameWithoutExtension}.pdf")
                    container.batchConverter.textFileToPdf(file, outPdf)
                        .onSuccess { Toast.makeText(requireContext(), "Exported ${it.name}", Toast.LENGTH_LONG).show() }
                        .onFailure { Toast.makeText(requireContext(), it.message, Toast.LENGTH_LONG).show() }
                }
            }
            updateMenuActions(actions)
        }

        syncTextMenu()
        sub.textSearchPrevBtn.setOnClickListener { stepTextSearchMatch(-1) }
        sub.textSearchNextBtn.setOnClickListener { stepTextSearchMatch(+1) }
        updateTextSearchUi(jumpToActive = false)

        viewLifecycleOwner.lifecycleScope.launch {
            val decodedResult = withContext(Dispatchers.IO) {
                runCatching {
                    val maxBytes = 2 * 1024 * 1024
                    val buffer = ByteArray(16 * 1024)
                    val out = java.io.ByteArrayOutputStream()
                    file.inputStream().use { input ->
                        var total = 0
                        while (total < maxBytes) {
                            val read = input.read(buffer, 0, minOf(buffer.size, maxBytes - total))
                            if (read <= 0) break
                            out.write(buffer, 0, read)
                            total += read
                        }
                    }
                    TextDocumentCodec.decode(out.toByteArray())
                }
            }
            if (_binding == null) return@launch
            val decoded = decodedResult.getOrNull()
            rawContent = decoded?.text ?: "Error reading file: ${decodedResult.exceptionOrNull()?.message}"
            detectedEncoding = decoded?.encoding
            lines = rawContent.split("\n")
            val encLabel = detectedEncoding?.displayName ?: "Binary/Fallback"
            updateToolbarSubtitle("${FormatUtils.formatFileSize(file.length())} • ${lines.size} lines • $encLabel")
            if (startInEditMode && detectedEncoding != null) {
                editing = true
                sub.codeEditText.setText(rawContent)
                sub.codePagesRecycler.isVisible = false
                sub.codeEditText.isVisible = true
                markdownToolbar?.isVisible = true
                updateBottomNav("Editing", canPrev = false, canNext = false)
                syncTextMenu()
            } else {
                rebuildPages("")
            }
        }

        sub.findEditText.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                rebuildPages(s?.toString().orEmpty(), jumpToFirstMatch = true)
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
    }

    private fun showFileInfoDialog(file: File) {
        val doc = file.toDocumentItem()
        val info = buildString {
            appendLine("Name: ${file.name}")
            appendLine("Location: ${file.parent.orEmpty()}")
            appendLine("Type: ${doc.mimeType}")
            appendLine("Size: ${FormatUtils.formatFileSize(file.length())}")
            appendLine("Modified: ${FormatUtils.formatDate(file.lastModified())}")
            append("Permissions: ${FormatUtils.formatPermissions(file.canRead(), file.canWrite(), file.canExecute())}")
        }
        val tv = TextView(requireContext()).apply {
            val pad = (resources.displayMetrics.density * 20).toInt()
            setPadding(pad, pad, pad, pad)
            setTextIsSelectable(true)
            text = info
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("File Info")
            .setView(tv)
            .setPositiveButton("Close", null)
            .show()
    }

    private fun printPdfFile(file: File) {
        val printManager = requireContext().getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return
        val adapter = object : PrintDocumentAdapter() {
            override fun onLayout(
                oldAttributes: PrintAttributes?,
                newAttributes: PrintAttributes,
                cancellationSignal: CancellationSignal?,
                callback: LayoutResultCallback,
                extras: Bundle?
            ) {
                if (cancellationSignal?.isCanceled == true) {
                    callback.onLayoutCancelled()
                    return
                }
                val info = PrintDocumentInfo.Builder(file.name)
                    .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                    .build()
                callback.onLayoutFinished(info, true)
            }

            override fun onWrite(
                pages: Array<out PageRange>?,
                destination: ParcelFileDescriptor,
                cancellationSignal: CancellationSignal?,
                callback: WriteResultCallback
            ) {
                runCatching {
                    FileInputStream(file).use { input ->
                        FileOutputStream(destination.fileDescriptor).use { output ->
                            input.copyTo(output)
                        }
                    }
                    callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                }.onFailure {
                    callback.onWriteFailed(it.message)
                }
            }
        }
        printManager.print(file.name, adapter, null)
    }

    private fun shareFile(file: File) {
        if (!file.exists()) return
        runCatching {
            val uri = FileProvider.getUriForFile(requireContext(), "${requireContext().packageName}.fileprovider", file)
            val mime = FileTypeRegistry.mimeTypeForExtension(FileTypeRegistry.extensionFromName(file.name))
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "Share ${file.name}"))
        }.onFailure {
            Toast.makeText(requireContext(), "Unable to share file", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openExternal(file: File) {
        if (!file.exists()) return
        runCatching {
            val uri = FileProvider.getUriForFile(requireContext(), "${requireContext().packageName}.fileprovider", file)
            val mime = FileTypeRegistry.mimeTypeForExtension(FileTypeRegistry.extensionFromName(file.name))
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "Open ${file.name} with"))
        }.onFailure {
            Toast.makeText(requireContext(), "No external app found", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showErrorCard(title: String, message: String) {
        binding.toolbar.subtitle = title
        val tv = TextView(requireContext()).apply {
            val pad = (resources.displayMetrics.density * 20).toInt()
            setPadding(pad, pad, pad, pad)
            text = "$title\n\n$message"
            textSize = 14f
        }
        binding.viewerContentContainer.addView(tv)
    }

    private fun formatMillis(ms: Long): String {
        val totalSec = ms / 1000
        val min = totalSec / 60
        val sec = totalSec % 60
        return "%d:%02d".format(min, sec)
    }

    private fun setFullscreen(enabled: Boolean) {
        isFullscreen = enabled
        val b = _binding ?: return
        b.appBarLayout.isVisible = !enabled
        b.viewerContentContainer.setPadding(
            b.viewerContentContainer.paddingLeft,
            0,
            b.viewerContentContainer.paddingRight,
            if (enabled) 0 else lastBottomInsetPx,
        )
        val window = activity?.window ?: return
        val controller = WindowCompat.getInsetsController(window, b.root)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (enabled) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onDestroyView() {
        if (isFullscreen) {
            setFullscreen(false)
        }
        releaseActiveViewerResources()
        _binding = null
        super.onDestroyView()
    }

    companion object {
        private const val ARG_FILE_PATH = "file_path"
        private const val ARG_PLAYLIST_ID = "playlist_id"
        private const val ARG_EXTERNAL_URI = "external_uri"
        private const val ARG_EXTERNAL_NAME = "external_name"
        private const val ARG_EXTERNAL_MIME = "external_mime"

        fun newInstance(
            filePath: String,
            playlistSessionId: String? = null
        ): DocumentViewerFragment = DocumentViewerFragment().apply {
            arguments = Bundle().apply {
                putString(ARG_FILE_PATH, filePath)
                if (!playlistSessionId.isNullOrBlank()) {
                    putString(ARG_PLAYLIST_ID, playlistSessionId)
                }
            }
        }

        fun newInstanceForUri(
            uriString: String,
            displayName: String,
            mimeType: String
        ): DocumentViewerFragment = DocumentViewerFragment().apply {
            arguments = Bundle().apply {
                putString(ARG_EXTERNAL_URI, uriString)
                putString(ARG_EXTERNAL_NAME, displayName)
                putString(ARG_EXTERNAL_MIME, mimeType)
            }
        }
    }
}

private data class MediaSourceItem(
    val uri: Uri,
    val title: String,
    val subtitle: String,
    val file: File?
)

private data class TextSearchHit(
    val pageIdx: Int,
    val startInPage: Int,
    val endInPage: Int
)

/**
 * Vertically scrollable PDF adapter rendering every page crisply on demand with
 * zoomable vector tile re-rendering, search highlights, and on-page text selection.
 */
private class PdfPagesAdapter(
    private val totalPages: Int,
    private val engine: PdfEngine,
    private val screenWidthPx: Int,
    private val scope: kotlinx.coroutines.CoroutineScope,
    private val scaleProvider: () -> Float,
    private val panXProvider: () -> Float,
    private val viewportHeightProvider: () -> Int,
    private val onSelectionGesture: (pageIdx: Int, sx: Float, sy: Float, ex: Float, ey: Float) -> Unit,
    private val onSelectionCleared: () -> Unit
) : RecyclerView.Adapter<PdfPagesAdapter.PageVH>() {

    private var selectedPage: Int = -1
    private var selectionResult: PdfSelectionResult? = null
    private var searchHighlights: Map<Int, List<RectF>> = emptyMap()
    private var activeSearchPage: Int = -1
    private var activeSearchRect: RectF? = null

    fun setSelection(pageIdx: Int, result: PdfSelectionResult?) {
        val prev = selectedPage
        selectedPage = if (result != null) pageIdx else -1
        selectionResult = result
        if (prev in 0 until totalPages && prev != pageIdx) notifyItemChanged(prev, "OVERLAY")
        if (pageIdx in 0 until totalPages) notifyItemChanged(pageIdx, "OVERLAY")
    }

    fun updateSearchHighlights(
        map: Map<Int, List<RectF>>,
        activePage: Int = -1,
        activeRect: RectF? = null
    ) {
        searchHighlights = map
        activeSearchPage = activePage
        activeSearchRect = activeRect
        notifyItemRangeChanged(0, totalPages, "OVERLAY")
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageVH {
        val pageView = CrispPdfPageView(parent.context).apply {
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        return PageVH(pageView)
    }

    override fun onBindViewHolder(holder: PageVH, position: Int, payloads: MutableList<Any>) {
        if (payloads.contains("OVERLAY")) {
            holder.pageView.setSelection(if (position == selectedPage) selectionResult else null)
            holder.pageView.setSearchHighlights(
                searchHighlights[position].orEmpty(),
                if (position == activeSearchPage) activeSearchRect else null
            )
            return
        }
        onBindViewHolder(holder, position)
    }

    override fun onBindViewHolder(holder: PageVH, position: Int) {
        holder.renderJob?.cancel()
        holder.tileJob?.cancel()
        holder.boundPage = position
        holder.pageView.clearPage()
        holder.pageView.setDocumentTransform(scaleProvider(), panXProvider(), clearTile = true)
        holder.pageView.setSelection(if (position == selectedPage) selectionResult else null)
        holder.pageView.setSearchHighlights(
            searchHighlights[position].orEmpty(),
            if (position == activeSearchPage) activeSearchRect else null
        )

        holder.pageView.callbacks = object : CrispPdfPageView.Callbacks {
            override fun onRequestCrispTile(viewWidth: Int, viewHeight: Int, pdfToViewMatrix: Matrix) {
                val pageIndex = holder.boundPage
                if (pageIndex < 0) return
                holder.tileJob?.cancel()
                holder.tileJob = scope.launch {
                    val res = engine.renderViewportTile(pageIndex, viewWidth, viewHeight, pdfToViewMatrix)
                    if (res != null && holder.boundPage == pageIndex) {
                        holder.pageView.setCrispTile(res.first, res.second)
                    } else {
                        res?.first?.recycle()
                    }
                }
            }

            override fun onSelectionGesture(startPdfX: Float, startPdfY: Float, endPdfX: Float, endPdfY: Float) {
                val pageIndex = holder.boundPage
                if (pageIndex >= 0) {
                    this@PdfPagesAdapter.onSelectionGesture(pageIndex, startPdfX, startPdfY, endPdfX, endPdfY)
                }
            }

            override fun onSelectionCleared() {
                this@PdfPagesAdapter.onSelectionCleared()
            }
        }

        val pageIndex = holder.boundPage
        holder.renderJob = scope.launch {
            val size = engine.getPageSize(pageIndex)
            if (size != null && holder.boundPage == pageIndex) {
                holder.pageView.setExpectedAspectRatio(size.widthPt, size.heightPt)
            }
            val rendered = engine.renderBasePage(pageIndex, screenWidthPx)
            if (rendered != null && holder.boundPage == pageIndex) {
                val curScale = scaleProvider()
                val curPanX = panXProvider()
                holder.pageView.setPage(rendered.first, rendered.second, curScale, curPanX)
                holder.pageView.setSelection(if (pageIndex == selectedPage) selectionResult else null)
                holder.pageView.setSearchHighlights(
                    searchHighlights[pageIndex].orEmpty(),
                    if (pageIndex == activeSearchPage) activeSearchRect else null
                )
                if (curScale > 1.05f) {
                    holder.pageView.post {
                        if (holder.boundPage == pageIndex) {
                            holder.pageView.requestCrispTileForVisibleSlice(viewportHeightProvider())
                        }
                    }
                }
            } else {
                rendered?.first?.recycle()
            }
        }
    }

    override fun onViewRecycled(holder: PageVH) {
        holder.renderJob?.cancel()
        holder.tileJob?.cancel()
        holder.renderJob = null
        holder.tileJob = null
        holder.boundPage = -1
        holder.pageView.releaseBitmaps()
        super.onViewRecycled(holder)
    }

    override fun getItemCount(): Int = totalPages

    class PageVH(
        val pageView: CrispPdfPageView,
        var boundPage: Int = -1,
        var renderJob: Job? = null,
        var tileJob: Job? = null
    ) : RecyclerView.ViewHolder(pageView)
}

/**
 * Swipeable ViewPager2 gallery adapter for scrolling seamlessly across all sibling images.
 */
private class ImageGalleryPagerAdapter(
    private val images: List<File>
) : RecyclerView.Adapter<ImageGalleryPagerAdapter.VH>() {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val imageView = ZoomableImageView(parent.context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            // The page behind a small picture is the theme's surface, like the bars around it.
            setBackgroundColor(
                com.google.android.material.color.MaterialColors.getColor(
                    context,
                    com.google.android.material.R.attr.colorSurface,
                    0xFF000000.toInt(),
                ),
            )
        }
        return VH(imageView)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        holder.imageView.resetZoom()
        holder.imageView.load(images[position])
    }

    override fun getItemCount(): Int = images.size

    class VH(val imageView: ZoomableImageView) : RecyclerView.ViewHolder(imageView)
}

/**
 * Vertically scrollable paged text/code adapter so large text files scroll smoothly across all pages.
 */
private class CodePagesAdapter(
    private val language: String?,
    private val isDark: Boolean
) : RecyclerView.Adapter<CodePagesAdapter.VH>() {

    private var pages: List<String> = emptyList()
    private var query: String = ""
    private var activeHit: TextSearchHit? = null

    fun submit(newPages: List<String>, newQuery: String, newActiveHit: TextSearchHit? = null) {
        pages = newPages
        query = newQuery
        activeHit = newActiveHit
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val ctx = parent.context
        val d = ctx.resources.displayMetrics.density
        val container = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setPadding(0, 0, 0, (12 * d).toInt())
        }
        val header = TextView(ctx).apply {
            textSize = 11f
            setTypeface(typeface, Typeface.BOLD)
            alpha = 0.6f
            setPadding((2 * d).toInt(), 0, 0, (4 * d).toInt())
        }
        val codeTv = TextView(ctx).apply {
            typeface = Typeface.MONOSPACE
            textSize = 13f
            setLineSpacing(4f * d, 1f)
            setTextIsSelectable(true)
            isFocusable = true
            isFocusableInTouchMode = true
            isLongClickable = true
        }
        container.addView(header)
        container.addView(codeTv)
        return VH(container, header, codeTv)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        holder.header.isVisible = pages.size > 1
        holder.header.text = "Page ${position + 1} / ${pages.size}"
        val spannable = SpannableSyntaxHighlighter.highlight(pages[position], language, query, isDark)
        val hit = activeHit
        if (hit != null && hit.pageIdx == position && hit.startInPage >= 0 && hit.endInPage <= spannable.length) {
            spannable.setSpan(
                BackgroundColorSpan(0xCCFF6D00.toInt()),
                hit.startInPage,
                hit.endInPage,
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        holder.codeTv.setText(spannable, TextView.BufferType.SPANNABLE)
        holder.codeTv.setTextIsSelectable(true)
    }

    override fun getItemCount(): Int = pages.size

    class VH(val root: View, val header: TextView, val codeTv: TextView) : RecyclerView.ViewHolder(root)
}

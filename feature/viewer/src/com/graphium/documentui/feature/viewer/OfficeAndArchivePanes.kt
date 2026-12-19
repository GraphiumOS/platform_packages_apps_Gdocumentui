package com.graphium.documentui.feature.viewer

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TableLayout
import android.widget.TableRow
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.card.MaterialCardView
import com.graphium.documentui.core.data.di.GraphiumContainer
import com.graphium.documentui.core.data.tools.OfficeDocumentParser
import com.graphium.documentui.core.data.tools.ParsedOfficeContent
import com.graphium.documentui.core.model.FormatUtils
import com.graphium.documentui.feature.viewer.databinding.ViewGenericListViewerBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.ceil

internal data class ViewerMenuAction(
    val title: String,
    val onSelect: () -> Unit
)

internal interface ViewerChromeHost {
    fun setToolbarSubtitle(subtitle: String)
    fun setMenuActions(actions: List<ViewerMenuAction>)
    fun updateBottomNav(
        pageLabel: String,
        canPrev: Boolean,
        canNext: Boolean,
        onPrev: (() -> Unit)? = null,
        onNext: (() -> Unit)? = null,
        onPageTap: (() -> Unit)? = null
    )
    fun showGoToPage(currentZeroBased: Int, totalPages: Int, onGoTo: (Int) -> Unit)
}

internal object OfficeAndArchivePanes {

    private data class TextPage(
        val title: String,
        val body: String,
        val monospace: Boolean = false
    )

    private fun attachPagedScrollTracking(
        recycler: RecyclerView,
        totalPages: Int,
        host: ViewerChromeHost,
        onPageVisible: ((Int) -> Unit)? = null
    ) {
        val safeTotal = totalPages.coerceAtLeast(1)
        val lm = LinearLayoutManager(recycler.context)
        recycler.layoutManager = lm
        var currentPage = 0

        fun scrollToPage(target: Int) {
            val clamped = target.coerceIn(0, safeTotal - 1)
            currentPage = clamped
            lm.scrollToPositionWithOffset(clamped, 0)
            onPageVisible?.invoke(clamped)
            host.updateBottomNav(
                pageLabel = "${clamped + 1} / $safeTotal",
                canPrev = clamped > 0,
                canNext = clamped < safeTotal - 1,
                onPrev = { scrollToPage(currentPage - 1) },
                onNext = { scrollToPage(currentPage + 1) },
                onPageTap = {
                    if (safeTotal > 1) host.showGoToPage(currentPage, safeTotal) { scrollToPage(it) }
                }
            )
        }

        fun publishPage(page: Int) {
            val clamped = page.coerceIn(0, safeTotal - 1)
            currentPage = clamped
            onPageVisible?.invoke(clamped)
            host.updateBottomNav(
                pageLabel = "${clamped + 1} / $safeTotal",
                canPrev = clamped > 0,
                canNext = clamped < safeTotal - 1,
                onPrev = { scrollToPage(currentPage - 1) },
                onNext = { scrollToPage(currentPage + 1) },
                onPageTap = {
                    if (safeTotal > 1) host.showGoToPage(currentPage, safeTotal) { scrollToPage(it) }
                }
            )
        }

        recycler.clearOnScrollListeners()
        recycler.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                val complete = lm.findFirstCompletelyVisibleItemPosition()
                val pos = if (complete != RecyclerView.NO_POSITION) complete else lm.findFirstVisibleItemPosition()
                if (pos != RecyclerView.NO_POSITION && pos != currentPage) {
                    publishPage(pos)
                }
            }
        })
        publishPage(0)
    }

    fun bindOfficeViewer(
        context: Context,
        binding: ViewGenericListViewerBinding,
        file: File,
        container: GraphiumContainer,
        scope: CoroutineScope,
        host: ViewerChromeHost
    ) {
        val recycler = binding.root
        host.setToolbarSubtitle("Parsing ${file.name}...")
        host.updateBottomNav("1 / 1", canPrev = false, canNext = false)

        scope.launch {
            when (val parsed = OfficeDocumentParser.parseOfficeFile(file)) {
                is ParsedOfficeContent.RichHtml -> {
                    host.setToolbarSubtitle(parsed.subtitle)
                    recycler.adapter = TextPagesAdapter(listOf(TextPage(parsed.title, parsed.plainText.ifBlank { "(Empty)" })))
                    attachPagedScrollTracking(recycler, 1, host)
                    host.setMenuActions(listOf(ViewerMenuAction("Copy All Text") {
                        copyToClipboard(context, parsed.plainText)
                    }))
                }
                is ParsedOfficeContent.DocumentPages -> {
                    val sections = parsed.sections.ifEmpty { listOf(parsed.title to "No readable content found.") }
                    val pages = sections.map { (title, body) -> TextPage(title, body, monospace = false) }
                    host.setToolbarSubtitle("${parsed.title} • ${pages.size} page(s)")

                    var activeIdx = 0
                    recycler.adapter = TextPagesAdapter(pages)
                    attachPagedScrollTracking(recycler, pages.size, host) { activeIdx = it }

                    val actions = mutableListOf<ViewerMenuAction>()
                    actions.add(ViewerMenuAction("Copy Current Page") {
                        copyToClipboard(context, pages.getOrNull(activeIdx)?.body.orEmpty())
                    })
                    actions.add(ViewerMenuAction("Copy All Pages") {
                        copyToClipboard(context, pages.joinToString("\n\n") { "${it.title}\n${it.body}" })
                    })
                    if (file.extension.equals("csv", ignoreCase = true)) {
                        actions.add(ViewerMenuAction("Export to JSON") { exportCsvToJson(context, file, container, scope) })
                    }
                    host.setMenuActions(actions)
                }
                is ParsedOfficeContent.Spreadsheet -> {
                    val headerRow = parsed.rows.firstOrNull()
                    val dataRows = if (parsed.rows.size > 1) parsed.rows.drop(1) else emptyList()
                    val rowsPerPage = 50
                    val totalPages = if (dataRows.isEmpty()) 1 else ceil(dataRows.size / rowsPerPage.toDouble()).toInt()
                    val rowChunks: List<List<List<String>>> = (0 until totalPages).map { pageIdx ->
                        val from = pageIdx * rowsPerPage
                        val to = minOf(from + rowsPerPage, dataRows.size)
                        buildList {
                            if (headerRow != null) add(headerRow)
                            if (from < to) addAll(dataRows.subList(from, to))
                        }
                    }

                    host.setToolbarSubtitle("${parsed.sheetName} • ${parsed.rows.size} row(s)")
                    var activeIdx = 0
                    recycler.adapter = SpreadsheetPagesAdapter(rowChunks, hasHeader = headerRow != null)
                    attachPagedScrollTracking(recycler, rowChunks.size, host) { activeIdx = it }

                    val actions = mutableListOf<ViewerMenuAction>()
                    if (file.extension.equals("csv", ignoreCase = true)) {
                        actions.add(ViewerMenuAction("Export to JSON") { exportCsvToJson(context, file, container, scope) })
                    }
                    actions.add(ViewerMenuAction("Copy Current Page Rows") {
                        val rows = rowChunks.getOrNull(activeIdx).orEmpty()
                        copyToClipboard(context, rows.joinToString("\n") { it.joinToString("\t") })
                    })
                    host.setMenuActions(actions)
                }
                is ParsedOfficeContent.UnsupportedBinary -> {
                    host.setToolbarSubtitle("External App Recommended")
                    recycler.adapter = TextPagesAdapter(listOf(TextPage(file.name, parsed.message)))
                    attachPagedScrollTracking(recycler, 1, host)
                    host.setMenuActions(emptyList())
                }
            }
        }
    }

    private fun exportCsvToJson(
        context: Context,
        file: File,
        container: GraphiumContainer,
        scope: CoroutineScope
    ) {
        scope.launch {
            val out = File(file.parentFile ?: context.cacheDir, "${file.nameWithoutExtension}.json")
            container.batchConverter.csvToJson(file, out)
                .onSuccess { Toast.makeText(context, "Saved ${it.name}", Toast.LENGTH_SHORT).show() }
                .onFailure { Toast.makeText(context, it.message, Toast.LENGTH_SHORT).show() }
        }
    }

    fun bindArchiveViewer(
        context: Context,
        binding: ViewGenericListViewerBinding,
        file: File,
        container: GraphiumContainer,
        scope: CoroutineScope,
        host: ViewerChromeHost
    ) {
        val recycler = binding.root
        host.setToolbarSubtitle("Inspecting archive...")
        host.updateBottomNav("1 / 1", canPrev = false, canNext = false)

        val extractAction = ViewerMenuAction("Extract All Here") {
            val destDir = File(file.parentFile ?: context.cacheDir, file.nameWithoutExtension).absolutePath
            Toast.makeText(context, "Extracting ${file.name}...", Toast.LENGTH_SHORT).show()
            scope.launch {
                container.fileOperations.extractArchive(file.absolutePath, destDir)
                    .onSuccess { out ->
                        Toast.makeText(context, "Extracted to ${out.name}", Toast.LENGTH_LONG).show()
                    }
                    .onFailure { err ->
                        Toast.makeText(context, err.message ?: "Extraction failed", Toast.LENGTH_LONG).show()
                    }
            }
        }
        host.setMenuActions(listOf(extractAction))

        scope.launch {
            container.archiveEngine.listEntries(file)
                .onSuccess { entries ->
                    val totalSize = entries.sumOf { it.sizeBytes }
                    host.setToolbarSubtitle("${entries.size} entries • ${FormatUtils.formatFileSize(totalSize)}")
                    if (entries.isEmpty()) {
                        recycler.adapter = TextPagesAdapter(listOf(TextPage("Empty Archive", "No entries found.")))
                        attachPagedScrollTracking(recycler, 1, host)
                        return@onSuccess
                    }

                    val perPage = 60
                    val totalPages = ceil(entries.size / perPage.toDouble()).toInt().coerceAtLeast(1)
                    val pages = (0 until totalPages).map { pageIdx ->
                        val from = pageIdx * perPage
                        val to = minOf(from + perPage, entries.size)
                        val body = entries.subList(from, to).joinToString("\n") { entry ->
                            val prefix = if (entry.isDirectory) "[DIR]  " else "[FILE] "
                            val size = if (entry.isDirectory) "" else "  (${FormatUtils.formatFileSize(entry.sizeBytes)})"
                            "$prefix${entry.name}$size"
                        }
                        TextPage("Page ${pageIdx + 1} • Entries ${from + 1}–$to", body, monospace = true)
                    }
                    recycler.adapter = TextPagesAdapter(pages)
                    attachPagedScrollTracking(recycler, pages.size, host)
                }
                .onFailure { err ->
                    host.setToolbarSubtitle("Archive inspection unavailable")
                    recycler.adapter = TextPagesAdapter(
                        listOf(TextPage(file.name, err.message ?: "This archive format requires an external extractor."))
                    )
                    attachPagedScrollTracking(recycler, 1, host)
                }
        }
    }

    fun bindApkViewer(
        context: Context,
        binding: ViewGenericListViewerBinding,
        file: File,
        container: GraphiumContainer,
        scope: CoroutineScope,
        host: ViewerChromeHost,
        onInstallOrOpen: () -> Unit
    ) {
        val recycler = binding.root
        host.setToolbarSubtitle("Inspecting APK...")
        host.setMenuActions(listOf(ViewerMenuAction("Install / Open APK") { onInstallOrOpen() }))
        host.updateBottomNav("1 / 1", canPrev = false, canNext = false)

        scope.launch {
            container.apkInspector.inspect(file.absolutePath)
                .onSuccess { meta ->
                    host.setToolbarSubtitle("${meta.appName} (${meta.versionName})")
                    val summary = buildString {
                        appendLine("Package Name: ${meta.packageName}")
                        appendLine("Version: ${meta.versionName} (code ${meta.versionCode})")
                        appendLine("Min SDK: ${meta.minSdk}  •  Target SDK: ${meta.targetSdk}")
                        appendLine("APK Size: ${FormatUtils.formatFileSize(meta.fileSizeBytes)}")
                        appendLine("DEX Files: ${meta.dexCount}")
                        appendLine(
                            "Native ABIs: ${
                                if (meta.nativeLibs.isEmpty()) "None (Pure JVM/ART)" else meta.nativeLibs.joinToString(", ")
                            }"
                        )
                    }.trimEnd()
                    val permsText = if (meta.permissions.isEmpty()) {
                        "No permissions declared."
                    } else {
                        meta.permissions.joinToString("\n")
                    }

                    val pages = listOf(
                        TextPage("Package Overview", summary, monospace = false),
                        TextPage("Signing Certificate (SHA-256)", meta.signatureSha256, monospace = true),
                        TextPage("Requested Permissions (${meta.permissions.size})", permsText, monospace = true)
                    )
                    recycler.adapter = TextPagesAdapter(pages)
                    attachPagedScrollTracking(recycler, pages.size, host)
                }
                .onFailure { err ->
                    host.setToolbarSubtitle("Unable to inspect APK")
                    recycler.adapter = TextPagesAdapter(
                        listOf(TextPage(file.name, err.message ?: "Failed to parse APK manifest."))
                    )
                    attachPagedScrollTracking(recycler, 1, host)
                }
        }
    }

    fun bindHexFallbackViewer(
        context: Context,
        binding: ViewGenericListViewerBinding,
        file: File,
        scope: CoroutineScope,
        host: ViewerChromeHost
    ) {
        val recycler = binding.root
        val pageBytes = 4096L
        val fileSize = file.length().coerceAtLeast(0L)
        val totalPages = if (fileSize == 0L) 1 else ceil(fileSize / pageBytes.toDouble()).toInt().coerceAtLeast(1)

        host.setToolbarSubtitle("Binary Inspector • ${FormatUtils.formatFileSize(fileSize)}")
        host.setMenuActions(emptyList())

        recycler.adapter = HexPagesAdapter(file, pageBytes, totalPages, scope)
        attachPagedScrollTracking(recycler, totalPages, host)
    }

    private class TextPagesAdapter(
        private val pages: List<TextPage>
    ) : RecyclerView.Adapter<TextPagesAdapter.VH>() {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val ctx = parent.context
            val card = MaterialCardView(ctx).apply {
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(ctx, 12) }
                radius = dp(ctx, 16).toFloat()
                strokeWidth = dp(ctx, 1)
            }
            val inner = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                val p = dp(ctx, 14)
                setPadding(p, p, p, p)
            }
            val titleView = TextView(ctx).apply {
                textSize = 15f
                setTypeface(typeface, Typeface.BOLD)
                setTextIsSelectable(true)
                gravity = Gravity.START
            }
            val bodyView = TextView(ctx).apply {
                setTextIsSelectable(true)
                setPadding(0, dp(ctx, 8), 0, 0)
            }
            inner.addView(titleView)
            inner.addView(bodyView)
            card.addView(inner)
            return VH(card, titleView, bodyView)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val page = pages[position]
            holder.titleView.text = page.title
            holder.bodyView.text = page.body
            holder.bodyView.textSize = if (page.monospace) 12f else 14f
            holder.bodyView.typeface = if (page.monospace) Typeface.MONOSPACE else Typeface.DEFAULT
        }

        override fun getItemCount(): Int = pages.size

        class VH(val card: View, val titleView: TextView, val bodyView: TextView) : RecyclerView.ViewHolder(card)
    }

    private class SpreadsheetPagesAdapter(
        private val chunks: List<List<List<String>>>,
        private val hasHeader: Boolean
    ) : RecyclerView.Adapter<SpreadsheetPagesAdapter.VH>() {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val ctx = parent.context
            val card = MaterialCardView(ctx).apply {
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(ctx, 12) }
                radius = dp(ctx, 16).toFloat()
                strokeWidth = dp(ctx, 1)
            }
            val outer = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                val p = dp(ctx, 10)
                setPadding(p, p, p, p)
            }
            val pageTitle = TextView(ctx).apply {
                textSize = 13f
                setTypeface(typeface, Typeface.BOLD)
                setPadding(dp(ctx, 4), 0, dp(ctx, 4), dp(ctx, 8))
            }
            val hScroll = HorizontalScrollView(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
            val tableContainer = FrameLayout(ctx)
            hScroll.addView(tableContainer)
            outer.addView(pageTitle)
            outer.addView(hScroll)
            card.addView(outer)
            return VH(card, pageTitle, tableContainer)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val ctx = holder.itemView.context
            val rows = chunks[position]
            holder.pageTitle.text = "Page ${position + 1} of ${chunks.size}"
            holder.tableContainer.removeAllViews()

            val table = TableLayout(ctx).apply {
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
            val padH = dp(ctx, 12)
            val padV = dp(ctx, 8)
            rows.forEachIndexed { rowIdx, row ->
                val tr = TableRow(ctx)
                row.take(30).forEach { cell ->
                    val tv = TextView(ctx).apply {
                        text = cell
                        setPadding(padH, padV, padH, padV)
                        maxWidth = dp(ctx, 220)
                        textSize = 13f
                        setTextIsSelectable(true)
                        if (rowIdx == 0 && hasHeader) {
                            setTypeface(typeface, Typeface.BOLD)
                            setBackgroundColor(0x223B82F6)
                        } else if (rowIdx % 2 == 1) {
                            setBackgroundColor(0x11888888)
                        }
                    }
                    tr.addView(tv)
                }
                table.addView(tr)
            }
            holder.tableContainer.addView(table)
        }

        override fun getItemCount(): Int = chunks.size

        class VH(val card: View, val pageTitle: TextView, val tableContainer: FrameLayout) : RecyclerView.ViewHolder(card)
    }

    private class HexPagesAdapter(
        private val file: File,
        private val pageBytes: Long,
        private val totalPages: Int,
        private val scope: CoroutineScope
    ) : RecyclerView.Adapter<HexPagesAdapter.VH>() {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val ctx = parent.context
            val card = MaterialCardView(ctx).apply {
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(ctx, 12) }
                radius = dp(ctx, 16).toFloat()
                strokeWidth = dp(ctx, 1)
            }
            val inner = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                val p = dp(ctx, 14)
                setPadding(p, p, p, p)
            }
            val titleView = TextView(ctx).apply {
                textSize = 14f
                setTypeface(typeface, Typeface.BOLD)
            }
            val hScroll = HorizontalScrollView(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
            val bodyView = TextView(ctx).apply {
                textSize = 11.5f
                typeface = Typeface.MONOSPACE
                setTextIsSelectable(true)
                setPadding(0, dp(ctx, 8), 0, 0)
            }
            hScroll.addView(bodyView)
            inner.addView(titleView)
            inner.addView(hScroll)
            card.addView(inner)
            return VH(card, titleView, bodyView)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            holder.loadJob?.cancel()
            val startOffset = position.toLong() * pageBytes
            holder.titleView.text = "Page ${position + 1} / $totalPages  •  Offset 0x%06X".format(startOffset)
            holder.bodyView.text = "Loading..."
            holder.loadJob = scope.launch {
                val dump = withContext(Dispatchers.IO) {
                    runCatching {
                        val buf = ByteArray(pageBytes.toInt())
                        val read = RandomAccessFile(file, "r").use { raf ->
                            raf.seek(startOffset)
                            raf.read(buf)
                        }.coerceAtLeast(0)
                        buildString {
                            var offset = 0
                            while (offset < read) {
                                append("%06X  ".format(startOffset + offset))
                                val rowEnd = minOf(offset + 16, read)
                                for (i in offset until offset + 16) {
                                    if (i < rowEnd) append("%02X ".format(buf[i])) else append("   ")
                                    if (i == offset + 7) append(' ')
                                }
                                append(" |")
                                for (i in offset until rowEnd) {
                                    val c = buf[i].toInt() and 0xFF
                                    append(if (c in 32..126) c.toChar() else '.')
                                }
                                append("|\n")
                                offset += 16
                            }
                        }
                    }.getOrElse { "Unable to read binary data: ${it.message}" }
                }
                holder.bodyView.text = dump.ifBlank { "(Empty)" }
            }
        }

        override fun onViewRecycled(holder: VH) {
            holder.loadJob?.cancel()
            holder.loadJob = null
            super.onViewRecycled(holder)
        }

        override fun getItemCount(): Int = totalPages

        class VH(
            val card: View,
            val titleView: TextView,
            val bodyView: TextView,
            var loadJob: Job? = null
        ) : RecyclerView.ViewHolder(card)
    }

    private fun copyToClipboard(context: Context, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Document Content", text))
        Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
    }

    private fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()
}

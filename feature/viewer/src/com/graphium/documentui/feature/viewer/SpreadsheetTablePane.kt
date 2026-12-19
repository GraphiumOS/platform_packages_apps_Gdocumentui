package com.graphium.documentui.feature.viewer

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.color.MaterialColors
import com.graphium.documentui.core.data.di.GraphiumContainer
import com.graphium.documentui.core.data.tools.SpreadsheetSheet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.io.File

/**
 * Fossify-inspired Sticky-Header Table Viewer for CSV, TSV, XLSX, and ODS spreadsheets.
 *
 * Features:
 * - Multi-sheet selector tabs for XLSX & ODS workbooks
 * - Sticky header row locked above a smoothly scrolling virtualized body RecyclerView
 * - Synchronized horizontal scroll + auto-calculated column widths
 * - Alternating row shading, hairline cell borders, and selectable/copyable cell text
 * - Live in-table filter/search, Edit as Text toggle (for CSV/TSV), Copy TSV, and Export to JSON
 */
internal object SpreadsheetTablePane {

    fun attach(
        context: Context,
        container: ViewGroup,
        file: File,
        sheets: List<SpreadsheetSheet>,
        canEditAsText: Boolean,
        graphiumContainer: GraphiumContainer,
        scope: CoroutineScope,
        host: ViewerChromeHost,
        onEditAsText: (() -> Unit)? = null,
    ) {
        val d = context.resources.displayMetrics.density
        val surfaceColor = MaterialColors.getColor(context, com.google.android.material.R.attr.colorSurface, Color.WHITE)
        val onSurfaceColor = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnSurface, Color.BLACK)
        val primaryColor = MaterialColors.getColor(context, androidx.appcompat.R.attr.colorPrimary, Color.BLUE)
        val outlineColor = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOutlineVariant, Color.GRAY)
        val surfaceVariantColor = MaterialColors.getColor(context, com.google.android.material.R.attr.colorSurfaceContainerHigh, surfaceColor)
        val headerBgColor = (primaryColor and 0x00FFFFFF) or 0x26000000
        val zebraBgColor = (surfaceVariantColor and 0x00FFFFFF) or 0x55000000

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setBackgroundColor(surfaceColor)
        }

        // ---- Optional top action bar for CSV/TSV Edit-as-Text ----
        if (canEditAsText && onEditAsText != null) {
            val actionBar = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundColor(surfaceVariantColor)
                setPadding((14 * d).toInt(), (4 * d).toInt(), (10 * d).toInt(), (4 * d).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
            }
            val label = TextView(context).apply {
                text = "Table View"
                setTextColor(onSurfaceColor)
                alpha = 0.75f
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val editBtn = MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                text = "Edit as Text"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                minHeight = (32 * d).toInt()
                minimumHeight = (32 * d).toInt()
                insetTop = 0
                insetBottom = 0
                setOnClickListener { onEditAsText.invoke() }
            }
            actionBar.addView(label)
            actionBar.addView(editBtn)
            root.addView(actionBar)
        }

        // ---- Collapsible Table Search Bar ----
        val searchBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(surfaceVariantColor)
            setPadding((12 * d).toInt(), (6 * d).toInt(), (8 * d).toInt(), (6 * d).toInt())
            isVisible = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        val searchInput = EditText(context).apply {
            hint = "Filter rows…"
            setTextColor(onSurfaceColor)
            setHintTextColor((onSurfaceColor and 0x00FFFFFF) or 0x80000000.toInt())
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            background = null
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val matchLabel = TextView(context).apply {
            setTextColor(onSurfaceColor)
            alpha = 0.72f
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding((8 * d).toInt(), 0, (8 * d).toInt(), 0)
        }
        val clearSearchBtn = TextView(context).apply {
            text = "✕"
            setTextColor(primaryColor)
            gravity = Gravity.CENTER
            minWidth = (36 * d).toInt()
            minHeight = (36 * d).toInt()
        }
        searchBar.addView(searchInput)
        searchBar.addView(matchLabel)
        searchBar.addView(clearSearchBtn)
        root.addView(searchBar)

        // ---- Multi-Sheet Selector Strip (XLSX / ODS) ----
        var activeSheetIndex = 0
        if (sheets.size > 1) {
            val stripScroll = HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                setBackgroundColor(surfaceVariantColor)
                setPadding((12 * d).toInt(), (4 * d).toInt(), (12 * d).toInt(), (6 * d).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
            }
            val chipGroup = ChipGroup(context).apply {
                isSingleSelection = true
                isSelectionRequired = true
            }
            stripScroll.addView(chipGroup)
            root.addView(stripScroll)

            sheets.forEachIndexed { idx, sheet ->
                val chip = Chip(context).apply {
                    id = View.generateViewId()
                    text = sheet.name
                    isCheckable = true
                    isChecked = idx == 0
                }
                chipGroup.addView(chip)
                chip.setOnClickListener {
                    if (activeSheetIndex != idx) {
                        activeSheetIndex = idx
                        searchInput.setText("")
                    }
                }
            }
        }

        // ---- Horizontally Scrollable Sticky Header + Vertically Virtualized Rows ----
        val hScroll = HorizontalScrollView(context).apply {
            isFillViewport = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f,
            )
        }

        val tableColumn = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }

        val stickyHeaderRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(headerBgColor)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }

        val rowsRecycler = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                0,
                1f,
            )
        }

        tableColumn.addView(stickyHeaderRow)
        tableColumn.addView(rowsRecycler)
        hScroll.addView(tableColumn)
        root.addView(hScroll)
        container.addView(root)

        fun cellBorderDrawable(bgColor: Int): GradientDrawable = GradientDrawable().apply {
            setColor(bgColor)
            setStroke((0.75f * d).toInt().coerceAtLeast(1), outlineColor)
        }

        var visibleBodyRows: List<List<String>> = emptyList()
        var activeHeaderRow: List<String> = emptyList()

        fun renderActiveSheet(query: String) {
            val sheet = sheets.getOrElse(activeSheetIndex) { SpreadsheetSheet(file.name, emptyList()) }
            val allRows = sheet.rows
            if (allRows.isEmpty()) {
                stickyHeaderRow.removeAllViews()
                rowsRecycler.adapter = null
                host.setToolbarSubtitle("${sheet.name} • Empty table")
                matchLabel.text = "0 rows"
                return
            }

            val colCount = sheet.columnCount.coerceAtLeast(allRows.maxOfOrNull { it.size } ?: 1)
            val colWidthsPx = IntArray(colCount) { col ->
                val longest = allRows.take(250).maxOfOrNull { r -> r.getOrElse(col) { "" }.length } ?: 0
                val widthDp = (longest.coerceIn(8, 28) * 8 + 24)
                (widthDp * d).toInt()
            }

            val header = allRows.first()
            val body = if (allRows.size > 1) allRows.drop(1) else emptyList()
            val needle = query.trim().lowercase()
            val filtered = if (needle.isEmpty()) {
                body
            } else {
                body.filter { r -> r.any { cell -> cell.lowercase().contains(needle) } }
            }

            activeHeaderRow = header
            visibleBodyRows = filtered

            // Populate sticky header
            stickyHeaderRow.removeAllViews()
            for (c in 0 until colCount) {
                val tv = TextView(context).apply {
                    text = header.getOrElse(c) { "" }
                    setTextColor(onSurfaceColor)
                    setTypeface(null, Typeface.BOLD)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                    setTextIsSelectable(true)
                    setPadding((12 * d).toInt(), (11 * d).toInt(), (12 * d).toInt(), (11 * d).toInt())
                    background = cellBorderDrawable(headerBgColor)
                    minHeight = (44 * d).toInt()
                    gravity = Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        colWidthsPx[c],
                        LinearLayout.LayoutParams.MATCH_PARENT,
                    )
                }
                stickyHeaderRow.addView(tv)
            }

            rowsRecycler.adapter = TableBodyAdapter(
                rows = filtered,
                colWidthsPx = colWidthsPx,
                density = d,
                onSurfaceColor = onSurfaceColor,
                surfaceColor = surfaceColor,
                zebraColor = zebraBgColor,
                outlineColor = outlineColor,
            )

            val sheetInfo = if (sheets.size > 1) "${sheet.name} • " else ""
            host.setToolbarSubtitle("${sheetInfo}${allRows.size} rows • $colCount cols")
            matchLabel.text = if (needle.isEmpty()) "${body.size} rows" else "${filtered.size}/${body.size}"
        }

        // Re-bind chip listeners so switching sheets triggers renderActiveSheet immediately
        if (sheets.size > 1) {
            val stripScroll = root.getChildAt(if (canEditAsText && onEditAsText != null) 2 else 1) as? HorizontalScrollView
            val chipGroup = stripScroll?.getChildAt(0) as? ChipGroup
            if (chipGroup != null) {
                for (i in 0 until chipGroup.childCount) {
                    val chip = chipGroup.getChildAt(i) as? Chip ?: continue
                    chip.setOnClickListener {
                        activeSheetIndex = i
                        renderActiveSheet(searchInput.text?.toString().orEmpty())
                    }
                }
            }
        }

        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                renderActiveSheet(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        clearSearchBtn.setOnClickListener {
            searchInput.setText("")
            searchBar.isVisible = false
        }

        fun syncMenu() {
            val actions = mutableListOf<ViewerMenuAction>()
            if (canEditAsText && onEditAsText != null) {
                actions += ViewerMenuAction("Edit as Text") { onEditAsText.invoke() }
            }
            actions += ViewerMenuAction(if (searchBar.isVisible) "Hide Filter" else "Filter / Search Table") {
                searchBar.isVisible = !searchBar.isVisible
                if (searchBar.isVisible) searchInput.requestFocus() else searchInput.setText("")
                syncMenu()
            }
            actions += ViewerMenuAction("Copy Visible Table (TSV)") {
                val allVisible = buildList {
                    if (activeHeaderRow.isNotEmpty()) add(activeHeaderRow)
                    addAll(visibleBodyRows)
                }
                val text = allVisible.joinToString("\n") { it.joinToString("\t") }
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText(file.name, text))
                Toast.makeText(context, "Copied ${allVisible.size} rows", Toast.LENGTH_SHORT).show()
            }
            if (file.extension.equals("csv", ignoreCase = true)) {
                actions += ViewerMenuAction("Export to JSON") {
                    scope.launch {
                        val out = File(file.parentFile ?: context.cacheDir, "${file.nameWithoutExtension}.json")
                        graphiumContainer.batchConverter.csvToJson(file, out)
                            .onSuccess { Toast.makeText(context, "Saved ${it.name}", Toast.LENGTH_SHORT).show() }
                            .onFailure { Toast.makeText(context, it.message, Toast.LENGTH_SHORT).show() }
                    }
                }
            }
            host.setMenuActions(actions)
        }

        host.updateBottomNav("1 / 1", canPrev = false, canNext = false)
        syncMenu()
        renderActiveSheet("")
    }

    private class TableBodyAdapter(
        private val rows: List<List<String>>,
        private val colWidthsPx: IntArray,
        private val density: Float,
        private val onSurfaceColor: Int,
        private val surfaceColor: Int,
        private val zebraColor: Int,
        private val outlineColor: Int,
    ) : RecyclerView.Adapter<TableBodyAdapter.RowVH>() {

        private val strokePx = (0.75f * density).toInt().coerceAtLeast(1)
        private val padH = (12 * density).toInt()
        private val padV = (10 * density).toInt()
        private val minCellH = (44 * density).toInt()

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RowVH {
            val ctx = parent.context
            val rowLayout = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            }
            val cells = Array(colWidthsPx.size) { col ->
                TextView(ctx).apply {
                    setTextColor(onSurfaceColor)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                    setTextIsSelectable(true)
                    setPadding(padH, padV, padH, padV)
                    minHeight = minCellH
                    gravity = Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        colWidthsPx[col],
                        LinearLayout.LayoutParams.MATCH_PARENT,
                    )
                }.also { rowLayout.addView(it) }
            }
            return RowVH(rowLayout, cells)
        }

        override fun onBindViewHolder(holder: RowVH, position: Int) {
            val row = rows[position]
            val bg = if (position % 2 == 1) zebraColor else surfaceColor
            holder.cells.forEachIndexed { col, tv ->
                tv.text = row.getOrElse(col) { "" }
                tv.background = GradientDrawable().apply {
                    setColor(bg)
                    setStroke(strokePx, outlineColor)
                }
            }
        }

        override fun getItemCount(): Int = rows.size

        class RowVH(view: View, val cells: Array<TextView>) : RecyclerView.ViewHolder(view)
    }
}

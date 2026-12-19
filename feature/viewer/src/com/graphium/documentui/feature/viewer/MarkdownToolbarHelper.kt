package com.graphium.documentui.feature.viewer

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.color.MaterialColors

/**
 * Markdown formatting actions ported from Fossify Documents' MarkdownEditAction &
 * MarkdownFormattingToolbar, adapted to work directly on Android EditText.
 */
internal enum class MarkdownFormatAction(val label: String) {
    HEADING("H"),
    BOLD("B"),
    ITALIC("I"),
    BULLET("•"),
    NUMBERED("1."),
    TASK("☑"),
    QUOTE("❝"),
    CODE("</>"),
}

internal object MarkdownToolbarHelper {

    private val headingPrefixRegex = Regex("^#{1,6}\\s*")
    private val numberedPrefixRegex = Regex("^\\d+[.)]\\s+")

    fun createToolbar(context: Context, editText: EditText): HorizontalScrollView {
        val d = context.resources.displayMetrics.density
        val bg = MaterialColors.getColor(context, com.google.android.material.R.attr.colorSurfaceContainerHigh, Color.DKGRAY)
        val fg = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnSurface, Color.WHITE)
        val primary = MaterialColors.getColor(context, androidx.appcompat.R.attr.colorPrimary, Color.CYAN)

        val scroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            setBackgroundColor(bg)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((8 * d).toInt(), (4 * d).toInt(), (8 * d).toInt(), (4 * d).toInt())
        }

        val outVal = TypedValue()
        context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, outVal, true)

        MarkdownFormatAction.entries.forEach { action ->
            val btn = TextView(context).apply {
                text = action.label
                setTextColor(if (action == MarkdownFormatAction.HEADING || action == MarkdownFormatAction.BOLD) primary else fg)
                setTypeface(null, if (action == MarkdownFormatAction.BOLD) Typeface.BOLD else if (action == MarkdownFormatAction.ITALIC) Typeface.ITALIC else Typeface.NORMAL)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                gravity = Gravity.CENTER
                minWidth = (42 * d).toInt()
                minHeight = (38 * d).toInt()
                setPadding((10 * d).toInt(), (6 * d).toInt(), (10 * d).toInt(), (6 * d).toInt())
                setBackgroundResource(outVal.resourceId)
                setOnClickListener { applyAction(editText, action) }
            }
            row.addView(btn)
        }

        scroll.addView(row)
        return scroll
    }

    fun applyAction(editText: EditText, action: MarkdownFormatAction) {
        val text = editText.text?.toString().orEmpty()
        val rawStart = editText.selectionStart.coerceIn(0, text.length)
        val rawEnd = editText.selectionEnd.coerceIn(0, text.length)
        val start = minOf(rawStart, rawEnd)
        val end = maxOf(rawStart, rawEnd)

        val (newText, newSelStart, newSelEnd) = when (action) {
            MarkdownFormatAction.HEADING -> transformSelectedLines(text, start, end) { lines ->
                lines.map { line ->
                    if (line.startsWith("# ")) line.removePrefix("# ")
                    else "# " + line.replace(headingPrefixRegex, "")
                }
            }
            MarkdownFormatAction.BOLD -> wrapSelection(text, start, end, "**", "**", "bold")
            MarkdownFormatAction.ITALIC -> wrapSelection(text, start, end, "_", "_", "italic")
            MarkdownFormatAction.BULLET -> transformSelectedLines(text, start, end) { lines ->
                lines.map { line ->
                    if (line.startsWith("- ")) line.removePrefix("- ") else "- $line"
                }
            }
            MarkdownFormatAction.TASK -> transformSelectedLines(text, start, end) { lines ->
                lines.map { line ->
                    when {
                        line.startsWith("- [ ] ") -> "- [x] " + line.removePrefix("- [ ] ")
                        line.startsWith("- [x] ") -> line.removePrefix("- [x] ")
                        else -> "- [ ] $line"
                    }
                }
            }
            MarkdownFormatAction.NUMBERED -> transformSelectedLines(text, start, end) { lines ->
                val remove = lines.all(numberedPrefixRegex::containsMatchIn)
                lines.mapIndexed { idx, line ->
                    val stripped = line.replace(numberedPrefixRegex, "")
                    if (remove) stripped else "${idx + 1}. $stripped"
                }
            }
            MarkdownFormatAction.QUOTE -> transformSelectedLines(text, start, end) { lines ->
                lines.map { line ->
                    if (line.startsWith("> ")) line.removePrefix("> ") else "> $line"
                }
            }
            MarkdownFormatAction.CODE -> {
                val sel = text.substring(start, end)
                if ('\n' in sel) wrapSelection(text, start, end, "```\n", "\n```", sel)
                else wrapSelection(text, start, end, "`", "`", "code")
            }
        }

        editText.setText(newText)
        editText.setSelection(newSelStart.coerceIn(0, newText.length), newSelEnd.coerceIn(0, newText.length))
    }

    private fun wrapSelection(
        text: String,
        start: Int,
        end: Int,
        prefix: String,
        suffix: String,
        placeholder: String,
    ): Triple<String, Int, Int> {
        val selected = text.substring(start, end)
        if (selected.length >= prefix.length + suffix.length &&
            selected.startsWith(prefix) && selected.endsWith(suffix)
        ) {
            val unwrapped = selected.removePrefix(prefix).removeSuffix(suffix)
            return Triple(text.replaceRange(start, end, unwrapped), start, start + unwrapped.length)
        }
        val outerStart = start - prefix.length
        val outerEnd = end + suffix.length
        if (outerStart >= 0 && outerEnd <= text.length &&
            text.regionMatches(outerStart, prefix, 0, prefix.length) &&
            text.regionMatches(end, suffix, 0, suffix.length)
        ) {
            return Triple(text.replaceRange(outerStart, outerEnd, selected), outerStart, outerStart + selected.length)
        }
        val content = selected.ifEmpty { placeholder }
        val replacement = prefix + content + suffix
        val newText = text.replaceRange(start, end, replacement)
        return if (selected.isEmpty()) {
            Triple(newText, start + prefix.length, start + prefix.length + placeholder.length)
        } else {
            Triple(newText, start, start + replacement.length)
        }
    }

    private fun transformSelectedLines(
        text: String,
        start: Int,
        end: Int,
        transform: (List<String>) -> List<String>,
    ): Triple<String, Int, Int> {
        val lineStart = if (start == 0) 0 else text.lastIndexOf('\n', start - 1).let { if (it == -1) 0 else it + 1 }
        val lineEnd = text.indexOf('\n', end).let { if (it == -1) text.length else it }
        val selectedLines = text.substring(lineStart, lineEnd)
        val replacement = transform(selectedLines.split('\n')).joinToString("\n")
        val newText = text.replaceRange(lineStart, lineEnd, replacement)
        val cursor = (end + (replacement.length - selectedLines.length)).coerceIn(0, newText.length)
        return Triple(newText, cursor, cursor)
    }
}

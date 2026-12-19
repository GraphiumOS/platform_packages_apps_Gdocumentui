package com.graphium.documentui.core.data.tools

/**
 * Pure-Kotlin GitHub-Flavored Markdown to sanitized HTML renderer.
 * Supports headings, bold, italic, strikethrough, inline & fenced code blocks,
 * GFM tables with column alignment, task lists, bullet/numbered lists,
 * blockquotes, horizontal rules, links, and autolinks.
 */
object MarkdownToHtmlRenderer {

    private val headingRegex = Regex("^(#{1,6})\\s+(.*?)(?:\\s+#+\\s*)?$")
    private val hrRegex = Regex("^\\s*(?:[-*_]\\s*){3,}$")
    private val fenceRegex = Regex("^\\s*(`{3,}|~{3,})(.*)$")
    private val ulRegex = Regex("^(\\s*)[-*+]\\s+(.*)$")
    private val olRegex = Regex("^(\\s*)\\d+[.)]\\s+(.*)$")
    private val taskRegex = Regex("^\\[([ xX])]\\s+(.*)$")
    private val tableSeparatorRegex = Regex("^\\|?\\s*:?-{3,}:?\\s*(?:\\|\\s*:?-{3,}:?\\s*)*\\|?$")

    fun renderToHtml(markdown: String): String {
        val lines = markdown.replace("\r\n", "\n").replace("\r", "\n").split("\n")
        val out = StringBuilder(markdown.length * 2)
        var i = 0

        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()

            if (trimmed.isEmpty()) {
                i++
                continue
            }

            // Fenced code block
            val fenceMatch = fenceRegex.matchEntire(line)
            if (fenceMatch != null) {
                val fenceChar = fenceMatch.groupValues[1].first()
                val fenceLen = fenceMatch.groupValues[1].length
                val lang = fenceMatch.groupValues[2].trim()
                val codeLines = mutableListOf<String>()
                i++
                while (i < lines.size) {
                    val closeLine = lines[i].trim()
                    if (closeLine.length >= fenceLen && closeLine.all { it == fenceChar }) {
                        i++
                        break
                    }
                    codeLines += lines[i]
                    i++
                }
                out.append("<pre>")
                if (lang.isNotEmpty()) {
                    out.append("<div class=\"code-lang\">")
                        .append(HtmlDocumentSanitizer.escapeHtml(lang))
                        .append("</div>")
                }
                out.append("<code>")
                    .append(HtmlDocumentSanitizer.escapeHtml(codeLines.joinToString("\n")))
                    .append("</code></pre>\n")
                continue
            }

            // ATX Heading
            val headingMatch = headingRegex.matchEntire(trimmed)
            if (headingMatch != null) {
                val level = headingMatch.groupValues[1].length.coerceIn(1, 6)
                val body = renderInline(headingMatch.groupValues[2])
                out.append("<h$level>$body</h$level>\n")
                i++
                continue
            }

            // Horizontal rule
            if (hrRegex.matches(line)) {
                out.append("<hr>\n")
                i++
                continue
            }

            // Blockquote
            if (trimmed.startsWith(">")) {
                val quoteLines = mutableListOf<String>()
                while (i < lines.size && lines[i].trim().startsWith(">")) {
                    quoteLines += lines[i].trim().removePrefix(">").removePrefix(" ")
                    i++
                }
                out.append("<blockquote>")
                    .append(renderToHtml(quoteLines.joinToString("\n")))
                    .append("</blockquote>\n")
                continue
            }

            // GFM Table
            if (i + 1 < lines.size && line.contains("|") && tableSeparatorRegex.matches(lines[i + 1].trim())) {
                val headers = splitTableRow(line)
                val alignments = splitTableRow(lines[i + 1]).map { col ->
                    val t = col.trim()
                    when {
                        t.startsWith(":") && t.endsWith(":") -> "center"
                        t.endsWith(":") -> "right"
                        else -> "left"
                    }
                }
                i += 2
                out.append("<table><thead><tr>")
                headers.forEachIndexed { idx, cell ->
                    val align = alignments.getOrElse(idx) { "left" }
                    out.append("<th style=\"text-align:$align\">").append(renderInline(cell)).append("</th>")
                }
                out.append("</tr></thead><tbody>")
                while (i < lines.size && lines[i].contains("|") && lines[i].trim().isNotEmpty()) {
                    val cells = splitTableRow(lines[i])
                    out.append("<tr>")
                    val colCount = maxOf(headers.size, cells.size)
                    for (c in 0 until colCount) {
                        val align = alignments.getOrElse(c) { "left" }
                        val cellText = cells.getOrElse(c) { "" }
                        out.append("<td style=\"text-align:$align\">").append(renderInline(cellText)).append("</td>")
                    }
                    out.append("</tr>")
                    i++
                }
                out.append("</tbody></table>\n")
                continue
            }

            // Unordered / Task list
            if (ulRegex.matches(line)) {
                out.append("<ul>")
                while (i < lines.size) {
                    val m = ulRegex.matchEntire(lines[i]) ?: break
                    val itemText = m.groupValues[2]
                    val taskMatch = taskRegex.matchEntire(itemText)
                    if (taskMatch != null) {
                        val checked = taskMatch.groupValues[1].equals("x", ignoreCase = true)
                        val icon = if (checked) "&#9745;" else "&#9744;"
                        out.append("<li class=\"task-item\"><span class=\"task-box\">$icon</span>")
                            .append(renderInline(taskMatch.groupValues[2]))
                            .append("</li>")
                    } else {
                        out.append("<li>").append(renderInline(itemText)).append("</li>")
                    }
                    i++
                }
                out.append("</ul>\n")
                continue
            }

            // Ordered list
            if (olRegex.matches(line)) {
                out.append("<ol>")
                while (i < lines.size) {
                    val m = olRegex.matchEntire(lines[i]) ?: break
                    out.append("<li>").append(renderInline(m.groupValues[2])).append("</li>")
                    i++
                }
                out.append("</ol>\n")
                continue
            }

            // Paragraph (collect consecutive text lines until block boundary)
            val paraLines = mutableListOf<String>()
            while (i < lines.size) {
                val cur = lines[i]
                val curTrim = cur.trim()
                if (curTrim.isEmpty() ||
                    fenceRegex.matches(cur) ||
                    headingRegex.matches(curTrim) ||
                    hrRegex.matches(cur) ||
                    curTrim.startsWith(">") ||
                    ulRegex.matches(cur) ||
                    olRegex.matches(cur) ||
                    (i + 1 < lines.size && cur.contains("|") && tableSeparatorRegex.matches(lines[i + 1].trim()))
                ) {
                    break
                }
                paraLines += curTrim
                i++
            }
            if (paraLines.isNotEmpty()) {
                val joined = paraLines.joinToString("\n")
                out.append("<p>").append(renderInline(joined).replace("\n", "<br>")).append("</p>\n")
            }
        }

        return HtmlDocumentSanitizer.sanitize(out.toString(), isFragment = true)
    }

    private fun splitTableRow(row: String): List<String> {
        var trimmed = row.trim()
        if (trimmed.startsWith("|")) trimmed = trimmed.substring(1)
        if (trimmed.endsWith("|")) trimmed = trimmed.dropLast(1)
        return trimmed.split("|").map { it.trim() }
    }

    private fun renderInline(raw: String): String {
        // Protect inline code spans first so formatting tokens inside code aren't expanded
        val codeTokens = mutableListOf<String>()
        var text = Regex("`([^`]+)`").replace(raw) { m ->
            val idx = codeTokens.size
            codeTokens += "<code>${HtmlDocumentSanitizer.escapeHtml(m.groupValues[1])}</code>"
            "\u0000CODE$idx\u0000"
        }

        // Escape remaining HTML safely
        text = HtmlDocumentSanitizer.escapeHtml(text)

        // Markdown links [label](url) (also handle ![alt](url) gracefully as alt text)
        val linkTokens = mutableListOf<String>()
        text = Regex("!?\\[([^\\]]+)]\\(([^)]+)\\)").replace(text) { m ->
            val isImage = m.value.startsWith("!")
            val label = m.groupValues[1]
            val dest = m.groupValues[2].trim().substringBefore(' ')
            val idx = linkTokens.size
            linkTokens += if (isImage) {
                if (dest.startsWith("data:image/", ignoreCase = true)) {
                    "<img src=\"$dest\" alt=\"$label\">"
                } else {
                    "<em>[$label]</em>"
                }
            } else if (HtmlDocumentSanitizer.isAllowedLink(dest)) {
                "<a href=\"$dest\">$label</a>"
            } else {
                label
            }
            "\u0000LINK$idx\u0000"
        }

        // Bold + Italic, Bold, Italic, Strikethrough
        text = Regex("\\*\\*\\*(.+?)\\*\\*\\*").replace(text, "<strong><em>$1</em></strong>")
        text = Regex("\\*\\*(.+?)\\*\\*").replace(text, "<strong>$1</strong>")
        text = Regex("__(.+?)__").replace(text, "<strong>$1</strong>")
        text = Regex("(?<!\\w)\\*([^*]+?)\\*(?!\\w)").replace(text, "<em>$1</em>")
        text = Regex("(?<!\\w)_([^_]+?)_(?!\\w)").replace(text, "<em>$1</em>")
        text = Regex("~~(.+?)~~").replace(text, "<del>$1</del>")

        // Bare autolinks (https://..., http://..., mailto:...)
        text = Regex("""\b(https?://[^\s<>&]+)""").replace(text) { m ->
            val url = m.groupValues[1].trimEnd('.', ',', ';', ')', ']')
            val suffix = m.groupValues[1].substring(url.length)
            "<a href=\"$url\">$url</a>$suffix"
        }

        // Restore links & inline code
        linkTokens.forEachIndexed { idx, html ->
            text = text.replace("\u0000LINK$idx\u0000", html)
        }
        codeTokens.forEachIndexed { idx, html ->
            text = text.replace("\u0000CODE$idx\u0000", html)
        }
        return text
    }
}

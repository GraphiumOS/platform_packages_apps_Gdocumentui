package com.graphium.documentui.core.data.tools

import android.util.Base64
import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.Locale
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

data class SpreadsheetSheet(
    val name: String,
    val rows: List<List<String>>,
    val columnCount: Int = rows.maxOfOrNull { it.size } ?: 0,
)

sealed interface ParsedOfficeContent {
    data class RichHtml(
        val title: String,
        val html: String,
        val plainText: String,
        val subtitle: String = title,
    ) : ParsedOfficeContent

    data class DocumentPages(
        val title: String,
        val sections: List<Pair<String, String>>,
    ) : ParsedOfficeContent

    data class Spreadsheet(
        val sheets: List<SpreadsheetSheet>,
        val canEditAsText: Boolean = false,
    ) : ParsedOfficeContent {
        val sheetName: String get() = sheets.firstOrNull()?.name.orEmpty()
        val rows: List<List<String>> get() = sheets.firstOrNull()?.rows.orEmpty()
    }

    data class UnsupportedBinary(val message: String) : ParsedOfficeContent
}

/**
 * Full-featured, offline, zero-bloat parser for DOCX, XLSX, PPTX, ODT, ODS, ODP, RTF, CSV, and TSV.
 * Includes Fossify Documents' OOXML zip-bomb / DOCTYPE XXE validator and smart CSV delimiter scoring.
 */
object OfficeDocumentParser {

    private const val MAX_ARCHIVE_ENTRIES = 4_096
    private const val MAX_UNCOMPRESSED_BYTES = 64L * 1024L * 1024L
    private const val MAX_INLINE_IMAGE_BYTES = 2 * 1024 * 1024
    private const val SAMPLE_CSV_ROWS = 24
    private val csvCandidateDelimiters = listOf(',', ';', '\t', '|')

    private val doctypeMarkers = listOf(
        "<!DOCTYPE".encodeToByteArray(),
        utf16Marker("<!DOCTYPE", littleEndian = true),
        utf16Marker("<!DOCTYPE", littleEndian = false),
    )

    suspend fun parseOfficeFile(file: File): ParsedOfficeContent = withContext(Dispatchers.IO) {
        val ext = file.extension.lowercase(Locale.ROOT)
        runCatching {
            when (ext) {
                "csv", "tsv" -> parseCsvOrTsv(file)
                "docx" -> parseDocxRich(file)
                "xlsx" -> parseXlsxMultiSheet(file)
                "pptx" -> parsePptxRich(file)
                "odt" -> parseOdtRich(file)
                "ods" -> parseOdsMultiSheet(file)
                "odp" -> parseOdpRich(file)
                "rtf" -> parseRtfRich(file)
                "doc", "xls", "ppt" -> ParsedOfficeContent.UnsupportedBinary(
                    "Legacy binary .$ext format detected. Use 'Open With' to view in an external Office suite, or convert to .${ext}x."
                )
                else -> ParsedOfficeContent.UnsupportedBinary("Format .$ext cannot be previewed natively.")
            }
        }.getOrElse { err ->
            ParsedOfficeContent.UnsupportedBinary("Could not parse ${file.name}: ${err.message}")
        }
    }

    // ---- Smart CSV / TSV Parser (Fossify delimiter scoring + RFC-4180 multi-line quotes) ----

    fun parseDelimitedFile(file: File, delimiter: Char? = null, maxRows: Int = 5_000): List<List<String>> {
        val decoded = TextDocumentCodec.decode(file.readBytes())
        val text = decoded.text.removePrefix("\uFEFF")
        val chosen = delimiter ?: detectDelimiter(text, file.name)
        return parseCsvRecords(text, chosen, maxRows)
    }

    private fun parseCsvOrTsv(file: File): ParsedOfficeContent.Spreadsheet {
        val decoded = TextDocumentCodec.decode(file.readBytes())
        val text = decoded.text.removePrefix("\uFEFF")
        val delimiter = detectDelimiter(text, file.name)
        val rows = parseCsvRecords(text, delimiter, maxRows = 5_000)
        return ParsedOfficeContent.Spreadsheet(
            sheets = listOf(SpreadsheetSheet(name = file.name, rows = rows)),
            canEditAsText = decoded.encoding != null,
        )
    }

    private fun detectDelimiter(text: String, fileName: String): Char {
        if (fileName.endsWith(".tsv", ignoreCase = true)) return '\t'
        return csvCandidateDelimiters.maxByOrNull { candidate ->
            runCatching {
                delimiterScore(parseCsvRecords(text, candidate, maxRows = SAMPLE_CSV_ROWS))
            }.getOrDefault(Int.MIN_VALUE)
        } ?: ','
    }

    private fun delimiterScore(rows: List<List<String>>): Int {
        if (rows.isEmpty()) return 0
        val widths = rows.map { it.size }
        val mostCommon = widths.groupingBy { it }.eachCount().maxByOrNull { it.value } ?: return 0
        if (mostCommon.key <= 1) return 0
        return mostCommon.key * 100 + mostCommon.value * 10 - widths.distinct().size
    }

    private fun parseCsvRecords(text: String, delimiter: Char, maxRows: Int): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        if (text.isEmpty()) return rows
        var row = mutableListOf<String>()
        val cell = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < text.length && rows.size < maxRows) {
            val ch = text[i]
            when {
                inQuotes -> {
                    if (ch == '"') {
                        if (i + 1 < text.length && text[i + 1] == '"') {
                            cell.append('"')
                            i++
                        } else {
                            inQuotes = false
                        }
                    } else {
                        cell.append(ch)
                    }
                }
                ch == '"' && cell.isEmpty() -> inQuotes = true
                ch == delimiter -> {
                    row.add(cell.toString())
                    cell.clear()
                }
                ch == '\r' || ch == '\n' -> {
                    if (ch == '\r' && i + 1 < text.length && text[i + 1] == '\n') i++
                    row.add(cell.toString())
                    cell.clear()
                    rows.add(row)
                    row = mutableListOf()
                }
                else -> cell.append(ch)
            }
            i++
        }
        if ((cell.isNotEmpty() || row.isNotEmpty()) && rows.size < maxRows) {
            row.add(cell.toString())
            rows.add(row)
        }
        return rows
    }

    // ---- OOXML / ODF Security Validation (ported from Fossify StructuredDocumentLoader) ----

    private fun validateZipXmlArchive(file: File) {
        file.inputStream().buffered().use { raw ->
            ZipInputStream(raw).use { zip ->
                var entries = 0
                var totalBytes = 0L
                val buf = ByteArray(8_192)
                while (true) {
                    val entry = zip.nextEntry ?: break
                    entries++
                    if (entries > MAX_ARCHIVE_ENTRIES) {
                        throw IOException("Document archive has too many entries.")
                    }
                    val lower = entry.name.lowercase(Locale.ROOT)
                    val scanXml = lower.endsWith(".xml") || lower.endsWith(".rels")
                    val matched = IntArray(doctypeMarkers.size)
                    while (true) {
                        val n = zip.read(buf)
                        if (n == -1) break
                        totalBytes += n
                        if (totalBytes > MAX_UNCOMPRESSED_BYTES) {
                            throw IOException("Document is too large to open safely.")
                        }
                        if (!scanXml) continue
                        for (idx in 0 until n) {
                            var v = buf[idx].toInt() and 0xFF
                            if (v in 'a'.code..'z'.code) v -= 32
                            for (mIdx in doctypeMarkers.indices) {
                                val marker = doctypeMarkers[mIdx]
                                val expected = marker[matched[mIdx]].toInt() and 0xFF
                                matched[mIdx] = when (v) {
                                    expected -> matched[mIdx] + 1
                                    marker[0].toInt() and 0xFF -> 1
                                    else -> 0
                                }
                                if (matched[mIdx] == marker.size) {
                                    throw IOException("Unsupported XML DOCTYPE declaration in archive.")
                                }
                            }
                        }
                    }
                    zip.closeEntry()
                }
            }
        }
    }

    private fun utf16Marker(text: String, littleEndian: Boolean): ByteArray {
        return ByteArray(text.length * 2) { index ->
            val ch = text[index / 2].code.toByte()
            if ((index % 2 == 0) == littleEndian) ch else 0
        }
    }

    // ---- Rich DOCX -> HTML Reader (headings, styles, lists, tables, hyperlinks, inline images) ----

    private fun parseDocxRich(file: File): ParsedOfficeContent {
        validateZipXmlArchive(file)
        ZipFile(file).use { zip ->
            val docEntry = zip.getEntry("word/document.xml")
                ?: return ParsedOfficeContent.UnsupportedBinary("Missing word/document.xml inside DOCX")

            val rels = parseRelationships(zip, "word/_rels/document.xml.rels")
            val html = StringBuilder(8_192)
            val plain = StringBuilder(4_096)

            zip.getInputStream(docEntry).use { input ->
                val parser = Xml.newPullParser()
                parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
                parser.setInput(input, "UTF-8")

                var inTable = false
                var inTableRow = false
                var inTableCell = false
                var isFirstRowInTable = false
                var inList = false

                var inParagraph = false
                var paraTag = "p"
                var paraIsListItem = false
                val paraHtml = StringBuilder()
                val paraPlain = StringBuilder()

                var inRun = false
                var runBold = false
                var runItalic = false
                var runUnderline = false
                var runStrike = false
                val runText = StringBuilder()

                var activeLinkUrl: String? = null

                fun flushRun() {
                    if (runText.isEmpty()) return
                    var escaped = HtmlDocumentSanitizer.escapeHtml(runText.toString())
                    if (runBold) escaped = "<strong>$escaped</strong>"
                    if (runItalic) escaped = "<em>$escaped</em>"
                    if (runUnderline) escaped = "<u>$escaped</u>"
                    if (runStrike) escaped = "<del>$escaped</del>"
                    paraHtml.append(escaped)
                    paraPlain.append(runText)
                    runText.clear()
                }

                fun closeListIfOpen() {
                    if (inList) {
                        html.append("</ul>\n")
                        inList = false
                    }
                }

                var event = parser.eventType
                while (event != XmlPullParser.END_DOCUMENT) {
                    when (event) {
                        XmlPullParser.START_TAG -> {
                            when (parser.name) {
                                "tbl" -> {
                                    closeListIfOpen()
                                    inTable = true
                                    isFirstRowInTable = true
                                    html.append("<table>")
                                }
                                "tr" -> {
                                    inTableRow = true
                                    html.append("<tr>")
                                }
                                "tc" -> {
                                    inTableCell = true
                                    html.append(if (isFirstRowInTable) "<th>" else "<td>")
                                }
                                "p" -> {
                                    inParagraph = true
                                    paraTag = "p"
                                    paraIsListItem = false
                                    paraHtml.clear()
                                    paraPlain.clear()
                                }
                                "pStyle" -> if (inParagraph) {
                                    val styleVal = attrByLocalName(parser, "val").orEmpty()
                                    paraTag = when {
                                        styleVal.equals("Title", true) -> "h1"
                                        styleVal.equals("Subtitle", true) -> "h2"
                                        styleVal.startsWith("Heading", true) -> {
                                            val lvl = styleVal.removePrefix("Heading").removePrefix("heading").toIntOrNull()?.coerceIn(1, 6) ?: 2
                                            "h$lvl"
                                        }
                                        else -> "p"
                                    }
                                }
                                "numPr" -> if (inParagraph && !inTableCell) {
                                    paraIsListItem = true
                                }
                                "hyperlink" -> if (inParagraph) {
                                    val rid = attrByLocalName(parser, "id")
                                    val url = rid?.let { rels[it] }
                                    if (url != null && HtmlDocumentSanitizer.isAllowedLink(url)) {
                                        activeLinkUrl = url
                                        paraHtml.append("<a href=\"${HtmlDocumentSanitizer.escapeHtml(url)}\">")
                                    }
                                }
                                "r" -> {
                                    inRun = true
                                    runBold = false
                                    runItalic = false
                                    runUnderline = false
                                    runStrike = false
                                    runText.clear()
                                }
                                "b" -> if (inRun) {
                                    val v = attrByLocalName(parser, "val")
                                    runBold = v != "0" && !v.equals("false", true)
                                }
                                "i" -> if (inRun) {
                                    val v = attrByLocalName(parser, "val")
                                    runItalic = v != "0" && !v.equals("false", true)
                                }
                                "u" -> if (inRun) {
                                    val v = attrByLocalName(parser, "val")
                                    runUnderline = !v.equals("none", true)
                                }
                                "strike", "dstrike" -> if (inRun) {
                                    val v = attrByLocalName(parser, "val")
                                    runStrike = v != "0" && !v.equals("false", true)
                                }
                                "br" -> if (inParagraph) {
                                    flushRun()
                                    paraHtml.append("<br>")
                                    paraPlain.append('\n')
                                }
                                "tab" -> if (inParagraph) {
                                    runText.append("    ")
                                }
                                "blip" -> if (inParagraph) {
                                    val embedId = attrByLocalName(parser, "embed")
                                    val target = embedId?.let { rels[it] }
                                    if (target != null) {
                                        buildInlineDataImage(zip, "word/$target")?.let { dataUri ->
                                            flushRun()
                                            paraHtml.append("<img src=\"$dataUri\" alt=\"Embedded image\">")
                                        }
                                    }
                                }
                            }
                        }
                        XmlPullParser.TEXT -> {
                            if (inRun) {
                                runText.append(parser.text.orEmpty())
                            }
                        }
                        XmlPullParser.END_TAG -> {
                            when (parser.name) {
                                "r" -> {
                                    flushRun()
                                    inRun = false
                                }
                                "hyperlink" -> {
                                    flushRun()
                                    if (activeLinkUrl != null) {
                                        paraHtml.append("</a>")
                                        activeLinkUrl = null
                                    }
                                }
                                "p" -> {
                                    flushRun()
                                    val contentHtml = paraHtml.toString()
                                    val contentPlain = paraPlain.toString().trim()
                                    if (contentHtml.isNotBlank()) {
                                        if (inTableCell) {
                                            html.append("<div>$contentHtml</div>")
                                        } else if (paraIsListItem) {
                                            if (!inList) {
                                                html.append("<ul>")
                                                inList = true
                                            }
                                            html.append("<li>$contentHtml</li>\n")
                                        } else {
                                            closeListIfOpen()
                                            html.append("<$paraTag>$contentHtml</$paraTag>\n")
                                        }
                                    }
                                    if (contentPlain.isNotEmpty()) {
                                        plain.append(contentPlain).append("\n\n")
                                    }
                                    inParagraph = false
                                }
                                "tc" -> {
                                    html.append(if (isFirstRowInTable) "</th>" else "</td>")
                                    inTableCell = false
                                }
                                "tr" -> {
                                    html.append("</tr>\n")
                                    isFirstRowInTable = false
                                    inTableRow = false
                                }
                                "tbl" -> {
                                    html.append("</table>\n")
                                    inTable = false
                                }
                            }
                        }
                    }
                    event = parser.next()
                }
                closeListIfOpen()
                if (inTableCell) html.append("</td>")
                if (inTableRow) html.append("</tr>")
                if (inTable) html.append("</table>")
            }

            val body = html.toString().ifBlank { "<p><em>(Empty document)</em></p>" }
            val plainOut = plain.toString().trim()
            val wordCount = plainOut.split(Regex("\\s+")).count { it.isNotBlank() }
            return ParsedOfficeContent.RichHtml(
                title = file.name,
                html = HtmlDocumentSanitizer.sanitize(body, isFragment = true),
                plainText = plainOut,
                subtitle = "Word Document • $wordCount words",
            )
        }
    }

    private fun parseRelationships(zip: ZipFile, relsPath: String): Map<String, String> {
        val entry = zip.getEntry(relsPath) ?: return emptyMap()
        val map = mutableMapOf<String, String>()
        runCatching {
            zip.getInputStream(entry).use { input ->
                val parser = Xml.newPullParser()
                parser.setInput(input, "UTF-8")
                var event = parser.eventType
                while (event != XmlPullParser.END_DOCUMENT) {
                    if (event == XmlPullParser.START_TAG && parser.name == "Relationship") {
                        val id = parser.getAttributeValue(null, "Id")
                        val target = parser.getAttributeValue(null, "Target")
                        if (!id.isNullOrBlank() && !target.isNullOrBlank()) {
                            map[id] = target.removePrefix("/")
                        }
                    }
                    event = parser.next()
                }
            }
        }
        return map
    }

    private fun buildInlineDataImage(zip: ZipFile, normalizedPath: String): String? {
        val cleanPath = normalizedPath.replace("word/word/", "word/").replace("../", "")
        val entry = zip.getEntry(cleanPath) ?: return null
        if (entry.size > MAX_INLINE_IMAGE_BYTES) return null
        val mime = when (cleanPath.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            else -> return null
        }
        val bytes = zip.getInputStream(entry).use { it.readBytes() }
        if (bytes.size > MAX_INLINE_IMAGE_BYTES) return null
        val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
        return "data:$mime;base64,$b64"
    }

    private fun attrByLocalName(parser: XmlPullParser, localName: String): String? {
        for (idx in 0 until parser.attributeCount) {
            if (parser.getAttributeName(idx) == localName) {
                return parser.getAttributeValue(idx)
            }
        }
        return null
    }

    // ---- Rich PPTX -> HTML Slides Reader ----

    private fun parsePptxRich(file: File): ParsedOfficeContent {
        validateZipXmlArchive(file)
        ZipFile(file).use { zip ->
            val slideEntries = zip.entries().toList()
                .filter { it.name.startsWith("ppt/slides/slide") && it.name.endsWith(".xml") }
                .sortedBy { entry ->
                    entry.name.substringAfter("slide").substringBefore(".xml").toIntOrNull() ?: 0
                }
            if (slideEntries.isEmpty()) {
                return ParsedOfficeContent.UnsupportedBinary("No slides found inside PPTX")
            }

            val html = StringBuilder()
            val plain = StringBuilder()
            slideEntries.forEachIndexed { idx, entry ->
                val slideText = extractXmlText(zip.getInputStream(entry), paragraphTags = setOf("p"))
                val paragraphs = slideText.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
                html.append("<section class=\"slide-card\">")
                html.append("<div class=\"slide-badge\">Slide ${idx + 1} / ${slideEntries.size}</div>")
                if (paragraphs.isEmpty()) {
                    html.append("<p><em>(No text on slide)</em></p>")
                } else {
                    paragraphs.forEachIndexed { pIdx, line ->
                        val escaped = HtmlDocumentSanitizer.escapeHtml(line)
                        if (pIdx == 0) html.append("<h3>$escaped</h3>") else html.append("<p>$escaped</p>")
                    }
                }
                html.append("</section>\n")
                plain.append("Slide ${idx + 1}\n").append(slideText).append("\n\n")
            }

            return ParsedOfficeContent.RichHtml(
                title = file.name,
                html = HtmlDocumentSanitizer.sanitize(html.toString(), isFragment = true),
                plainText = plain.toString().trim(),
                subtitle = "Presentation • ${slideEntries.size} slides",
            )
        }
    }

    // ---- Multi-Sheet XLSX Parser ----

    private fun parseXlsxMultiSheet(file: File): ParsedOfficeContent {
        validateZipXmlArchive(file)
        ZipFile(file).use { zip ->
            val sharedStrings = mutableListOf<String>()
            zip.getEntry("xl/sharedStrings.xml")?.let { ssEntry ->
                zip.getInputStream(ssEntry).use { input ->
                    val parser = Xml.newPullParser()
                    parser.setInput(input, "UTF-8")
                    val current = StringBuilder()
                    var inSi = false
                    var event = parser.eventType
                    while (event != XmlPullParser.END_DOCUMENT) {
                        when (event) {
                            XmlPullParser.START_TAG -> if (parser.name == "si") {
                                inSi = true
                                current.clear()
                            }
                            XmlPullParser.TEXT -> if (inSi) current.append(parser.text)
                            XmlPullParser.END_TAG -> if (parser.name == "si") {
                                sharedStrings += current.toString()
                                inSi = false
                            }
                        }
                        event = parser.next()
                    }
                }
            }

            val sheetNames = parseXlsxSheetNames(zip)
            val sheetEntries = zip.entries().toList()
                .filter { it.name.startsWith("xl/worksheets/sheet") && it.name.endsWith(".xml") }
                .sortedBy { entry ->
                    entry.name.substringAfter("sheet").substringBefore(".xml").toIntOrNull() ?: 0
                }
            if (sheetEntries.isEmpty()) {
                return ParsedOfficeContent.UnsupportedBinary("Missing worksheet inside XLSX")
            }

            val sheets = sheetEntries.mapIndexed { idx, sheetEntry ->
                val rows = parseXlsxSheet(zip.getInputStream(sheetEntry), sharedStrings)
                val name = sheetNames.getOrNull(idx)?.takeIf { it.isNotBlank() } ?: "Sheet ${idx + 1}"
                SpreadsheetSheet(name = name, rows = rows)
            }
            return ParsedOfficeContent.Spreadsheet(sheets = sheets, canEditAsText = false)
        }
    }

    private fun parseXlsxSheetNames(zip: ZipFile): List<String> {
        val entry = zip.getEntry("xl/workbook.xml") ?: return emptyList()
        val names = mutableListOf<String>()
        runCatching {
            zip.getInputStream(entry).use { input ->
                val parser = Xml.newPullParser()
                parser.setInput(input, "UTF-8")
                var event = parser.eventType
                while (event != XmlPullParser.END_DOCUMENT) {
                    if (event == XmlPullParser.START_TAG && parser.name == "sheet") {
                        val name = parser.getAttributeValue(null, "name")
                        if (!name.isNullOrBlank()) names += name
                    }
                    event = parser.next()
                }
            }
        }
        return names
    }

    private fun parseXlsxSheet(input: InputStream, sharedStrings: List<String>): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        input.use { stream ->
            val parser = Xml.newPullParser()
            parser.setInput(stream, "UTF-8")
            var currentRow = mutableListOf<String>()
            var cellType = ""
            var inValue = false
            var cellText = StringBuilder()
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT && rows.size < 1_000) {
                when (event) {
                    XmlPullParser.START_TAG -> when (parser.name) {
                        "row" -> currentRow = mutableListOf()
                        "c" -> {
                            cellType = parser.getAttributeValue(null, "t").orEmpty()
                            cellText = StringBuilder()
                        }
                        "v", "t" -> inValue = true
                    }
                    XmlPullParser.TEXT -> if (inValue) cellText.append(parser.text)
                    XmlPullParser.END_TAG -> when (parser.name) {
                        "v", "t" -> inValue = false
                        "c" -> {
                            val raw = cellText.toString()
                            val resolved = if (cellType == "s") {
                                raw.toIntOrNull()?.let { sharedStrings.getOrNull(it) } ?: raw
                            } else raw
                            currentRow += resolved
                        }
                        "row" -> if (currentRow.isNotEmpty()) rows += currentRow
                    }
                }
                event = parser.next()
            }
        }
        return rows
    }

    // ---- OpenDocument (ODT, ODS, ODP) Rich Parsers ----

    private fun parseOdtRich(file: File): ParsedOfficeContent {
        validateZipXmlArchive(file)
        ZipFile(file).use { zip ->
            val contentEntry = zip.getEntry("content.xml")
                ?: return ParsedOfficeContent.UnsupportedBinary("Missing content.xml in ODT")
            val html = StringBuilder()
            val plain = StringBuilder()
            zip.getInputStream(contentEntry).use { input ->
                val parser = Xml.newPullParser()
                parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
                parser.setInput(input, "UTF-8")
                var inBlock = false
                var tag = "p"
                val buf = StringBuilder()
                var event = parser.eventType
                while (event != XmlPullParser.END_DOCUMENT && plain.length < 250_000) {
                    when (event) {
                        XmlPullParser.START_TAG -> when (parser.name) {
                            "h" -> {
                                inBlock = true
                                val level = attrByLocalName(parser, "outline-level")?.toIntOrNull()?.coerceIn(1, 6) ?: 2
                                tag = "h$level"
                                buf.clear()
                            }
                            "p" -> {
                                inBlock = true
                                tag = "p"
                                buf.clear()
                            }
                            "table" -> html.append("<table>")
                            "table-row" -> html.append("<tr>")
                            "table-cell" -> html.append("<td>")
                        }
                        XmlPullParser.TEXT -> if (inBlock) buf.append(parser.text.orEmpty())
                        XmlPullParser.END_TAG -> when (parser.name) {
                            "h", "p" -> {
                                val text = buf.toString().trim()
                                if (text.isNotEmpty()) {
                                    html.append("<$tag>").append(HtmlDocumentSanitizer.escapeHtml(text)).append("</$tag>\n")
                                    plain.append(text).append("\n\n")
                                }
                                inBlock = false
                            }
                            "table-cell" -> html.append("</td>")
                            "table-row" -> html.append("</tr>\n")
                            "table" -> html.append("</table>\n")
                        }
                    }
                    event = parser.next()
                }
            }
            val body = html.toString().ifBlank { "<p><em>(Empty document)</em></p>" }
            return ParsedOfficeContent.RichHtml(
                title = file.name,
                html = HtmlDocumentSanitizer.sanitize(body, isFragment = true),
                plainText = plain.toString().trim(),
                subtitle = "OpenDocument Text",
            )
        }
    }

    private fun parseOdsMultiSheet(file: File): ParsedOfficeContent {
        validateZipXmlArchive(file)
        ZipFile(file).use { zip ->
            val contentEntry = zip.getEntry("content.xml")
                ?: return ParsedOfficeContent.UnsupportedBinary("Missing content.xml in ODS")
            val sheets = mutableListOf<SpreadsheetSheet>()
            zip.getInputStream(contentEntry).use { input ->
                val parser = Xml.newPullParser()
                parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
                parser.setInput(input, "UTF-8")
                var sheetName = "Sheet 1"
                var rows = mutableListOf<List<String>>()
                var currentRow = mutableListOf<String>()
                var inCell = false
                val cellBuf = StringBuilder()
                var event = parser.eventType
                while (event != XmlPullParser.END_DOCUMENT) {
                    when (event) {
                        XmlPullParser.START_TAG -> when (parser.name) {
                            "table" -> {
                                sheetName = attrByLocalName(parser, "name") ?: "Sheet ${sheets.size + 1}"
                                rows = mutableListOf()
                            }
                            "table-row" -> currentRow = mutableListOf()
                            "table-cell" -> {
                                inCell = true
                                cellBuf.clear()
                            }
                        }
                        XmlPullParser.TEXT -> if (inCell) cellBuf.append(parser.text.orEmpty())
                        XmlPullParser.END_TAG -> when (parser.name) {
                            "table-cell" -> {
                                inCell = false
                                currentRow += cellBuf.toString().trim()
                            }
                            "table-row" -> {
                                if (currentRow.any { it.isNotEmpty() } && rows.size < 1_000) {
                                    rows += currentRow
                                }
                            }
                            "table" -> {
                                if (rows.isNotEmpty()) {
                                    sheets += SpreadsheetSheet(name = sheetName, rows = rows)
                                }
                            }
                        }
                    }
                    event = parser.next()
                }
            }
            if (sheets.isEmpty()) {
                return ParsedOfficeContent.Spreadsheet(
                    sheets = listOf(SpreadsheetSheet(name = file.name, rows = emptyList())),
                )
            }
            return ParsedOfficeContent.Spreadsheet(sheets = sheets)
        }
    }

    private fun parseOdpRich(file: File): ParsedOfficeContent {
        validateZipXmlArchive(file)
        ZipFile(file).use { zip ->
            val contentEntry = zip.getEntry("content.xml")
                ?: return ParsedOfficeContent.UnsupportedBinary("Missing content.xml in ODP")
            val slides = mutableListOf<String>()
            zip.getInputStream(contentEntry).use { input ->
                val parser = Xml.newPullParser()
                parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
                parser.setInput(input, "UTF-8")
                var inPage = false
                val pageText = StringBuilder()
                var event = parser.eventType
                while (event != XmlPullParser.END_DOCUMENT) {
                    when (event) {
                        XmlPullParser.START_TAG -> if (parser.name == "page") {
                            inPage = true
                            pageText.clear()
                        }
                        XmlPullParser.TEXT -> if (inPage) {
                            val t = parser.text
                            if (!t.isNullOrBlank()) pageText.append(t)
                        }
                        XmlPullParser.END_TAG -> when (parser.name) {
                            "p", "h" -> if (inPage) pageText.append('\n')
                            "page" -> {
                                slides += pageText.toString().trim()
                                inPage = false
                            }
                        }
                    }
                    event = parser.next()
                }
            }
            val html = StringBuilder()
            slides.forEachIndexed { idx, text ->
                html.append("<section class=\"slide-card\">")
                html.append("<div class=\"slide-badge\">Slide ${idx + 1} / ${slides.size}</div>")
                val lines = text.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
                if (lines.isEmpty()) {
                    html.append("<p><em>(No text on slide)</em></p>")
                } else {
                    lines.forEachIndexed { pIdx, l ->
                        val esc = HtmlDocumentSanitizer.escapeHtml(l)
                        if (pIdx == 0) html.append("<h3>$esc</h3>") else html.append("<p>$esc</p>")
                    }
                }
                html.append("</section>\n")
            }
            return ParsedOfficeContent.RichHtml(
                title = file.name,
                html = HtmlDocumentSanitizer.sanitize(html.toString().ifBlank { "<p><em>(Empty presentation)</em></p>" }, isFragment = true),
                plainText = slides.joinToString("\n\n"),
                subtitle = "OpenDocument Slides • ${slides.size} slides",
            )
        }
    }

    // ---- RTF -> Clean Formatted HTML Reader ----

    private fun parseRtfRich(file: File): ParsedOfficeContent {
        val raw = file.readText(Charsets.ISO_8859_1)
        val plain = StringBuilder(raw.length / 2)
        val skipDestinations = setOf(
            "fonttbl", "colortbl", "stylesheet", "info", "pict",
            "object", "header", "footer", "listtable", "listoverridetable"
        )
        var i = 0
        var depth = 0
        var skipDepth = -1
        while (i < raw.length) {
            val ch = raw[i]
            when (ch) {
                '{' -> {
                    depth++
                    i++
                }
                '}' -> {
                    if (depth == skipDepth) skipDepth = -1
                    depth = (depth - 1).coerceAtLeast(0)
                    i++
                }
                '\\' -> {
                    i++
                    if (i >= raw.length) break
                    val next = raw[i]
                    when {
                        next == '\\' || next == '{' || next == '}' -> {
                            if (skipDepth == -1) plain.append(next)
                            i++
                        }
                        next == '~' -> {
                            if (skipDepth == -1) plain.append(' ')
                            i++
                        }
                        next == '*' -> {
                            if (skipDepth == -1) skipDepth = depth
                            i++
                        }
                        next == '\'' && i + 2 < raw.length -> {
                            val hex = raw.substring(i + 1, i + 3).toIntOrNull(16)
                            if (skipDepth == -1 && hex != null) plain.append(hex.toChar())
                            i += 3
                        }
                        next == '\r' || next == '\n' -> {
                            if (skipDepth == -1) plain.append('\n')
                            i++
                        }
                        next.isLetter() -> {
                            val start = i
                            while (i < raw.length && raw[i].isLetter()) i++
                            val word = raw.substring(start, i)
                            val paramStart = i
                            if (i < raw.length && (raw[i] == '-' || raw[i].isDigit())) {
                                i++
                                while (i < raw.length && raw[i].isDigit()) i++
                            }
                            val param = raw.substring(paramStart, i).toIntOrNull()
                            if (i < raw.length && raw[i] == ' ') i++
                            when {
                                word in skipDestinations && skipDepth == -1 -> skipDepth = depth
                                skipDepth != -1 -> Unit
                                word == "par" || word == "line" -> plain.append('\n')
                                word == "tab" -> plain.append("    ")
                                word == "u" && param != null -> {
                                    val codePoint = if (param < 0) param + 65536 else param
                                    plain.append(codePoint.toChar())
                                    if (i < raw.length && raw[i] == '?') i++
                                }
                            }
                        }
                        else -> i++
                    }
                }
                '\r', '\n' -> i++
                else -> {
                    if (skipDepth == -1) plain.append(ch)
                    i++
                }
            }
        }

        val cleaned = plain.toString().trim()
        val html = cleaned.split(Regex("\n+"))
            .filter { it.isNotBlank() }
            .joinToString("\n") { "<p>${HtmlDocumentSanitizer.escapeHtml(it.trim())}</p>" }
            .ifBlank { "<p><em>(Empty RTF document)</em></p>" }

        return ParsedOfficeContent.RichHtml(
            title = file.name,
            html = HtmlDocumentSanitizer.sanitize(html, isFragment = true),
            plainText = cleaned,
            subtitle = "Rich Text Document",
        )
    }

    private fun extractXmlText(input: InputStream, paragraphTags: Set<String>): String {
        val sb = StringBuilder()
        input.use { stream ->
            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
            parser.setInput(stream, "UTF-8")
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT && sb.length < 150_000) {
                when (event) {
                    XmlPullParser.TEXT -> {
                        val txt = parser.text
                        if (!txt.isNullOrBlank()) sb.append(txt)
                    }
                    XmlPullParser.END_TAG -> {
                        if (parser.name in paragraphTags) {
                            sb.append('\n')
                        }
                    }
                }
                event = parser.next()
            }
        }
        return sb.toString().trim()
    }
}

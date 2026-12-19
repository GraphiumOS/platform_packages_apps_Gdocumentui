package com.graphium.documentui.core.data.tools

import java.util.Locale

/**
 * Offline HTML sanitizer and mobile reading-view template builder inspired by Fossify Documents.
 *
 * Removes active/scriptable elements, inline event handlers, external tracking images, and
 * unsafe link schemes while preserving clean semantic structure for DOCX, HTML, Markdown,
 * ODT, PPTX, ODP, and RTF rendering in a locked-down offline WebView.
 */
object HtmlDocumentSanitizer {

    private val allowedExternalLinkSchemes = setOf("http", "https", "mailto", "tel")

    private val stripPairedBlocks = listOf(
        "script", "iframe", "frame", "object", "embed", "applet",
        "noscript", "textarea", "select", "option", "button"
    ).map { tag ->
        Regex("<$tag\\b[^>]*>[\\s\\S]*?</$tag\\s*>", setOf(RegexOption.IGNORE_CASE))
    }

    private val stripVoidOrUnpairedTags = Regex(
        "</?(?:script|iframe|frame|object|embed|applet|base|link|meta|form|input|button|textarea|select|option)\\b[^>]*>",
        setOf(RegexOption.IGNORE_CASE)
    )

    private val eventOrSrcdocAttr = Regex(
        """\s+(?:on[a-z0-9_-]+|srcdoc)\s*=\s*(?:"[^"]*"|'[^']*'|[^\s>]+)""",
        setOf(RegexOption.IGNORE_CASE)
    )

    private val hrefAttr = Regex(
        """(<a\b[^>]*?)\s+href\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""",
        setOf(RegexOption.IGNORE_CASE)
    )

    private val imgSrcAttr = Regex(
        """(<img\b[^>]*?)\s+src\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""",
        setOf(RegexOption.IGNORE_CASE)
    )

    private val srcsetAttr = Regex(
        """\s+srcset\s*=\s*(?:"[^"]*"|'[^']*'|[^\s>]+)""",
        setOf(RegexOption.IGNORE_CASE)
    )

    private val styleBlockAttr = Regex(
        """url\s*\(\s*['"]?\s*(?!data:image/)[^)]*\)""",
        setOf(RegexOption.IGNORE_CASE)
    )

    fun isAllowedExternalLink(destination: String): Boolean {
        val scheme = destination.trim().substringBefore(':', missingDelimiterValue = "").lowercase(Locale.ROOT)
        return scheme in allowedExternalLinkSchemes
    }

    fun isAllowedLink(href: String): Boolean {
        val trimmed = href.trim()
        return trimmed.startsWith("#") || isAllowedExternalLink(trimmed)
    }

    fun escapeHtml(text: String): String {
        val sb = StringBuilder(text.length + 16)
        for (ch in text) {
            when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&#39;")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    fun sanitize(source: String, isFragment: Boolean = false): String {
        var cleaned = source
        for (regex in stripPairedBlocks) {
            cleaned = regex.replace(cleaned, "")
        }
        cleaned = stripVoidOrUnpairedTags.replace(cleaned, "")
        cleaned = eventOrSrcdocAttr.replace(cleaned, "")
        cleaned = srcsetAttr.replace(cleaned, "")
        cleaned = styleBlockAttr.replace(cleaned, "none")

        cleaned = hrefAttr.replace(cleaned) { match ->
            val prefix = match.groupValues[1]
            val url = (match.groupValues[2].ifEmpty {
                match.groupValues[3].ifEmpty { match.groupValues[4] }
            }).trim()
            if (isAllowedLink(url)) match.value else prefix
        }

        cleaned = imgSrcAttr.replace(cleaned) { match ->
            val prefix = match.groupValues[1]
            val src = (match.groupValues[2].ifEmpty {
                match.groupValues[3].ifEmpty { match.groupValues[4] }
            }).trim()
            if (src.startsWith("data:image/", ignoreCase = true)) match.value else prefix
        }

        return if (isFragment || !cleaned.contains("<html", ignoreCase = true)) {
            "<!DOCTYPE html><html><head></head><body>$cleaned</body></html>"
        } else if (!cleaned.contains("</head>", ignoreCase = true)) {
            val htmlTag = Regex("<html[^>]*>", RegexOption.IGNORE_CASE).find(cleaned)
            if (htmlTag != null) {
                cleaned.replaceRange(htmlTag.range, "${htmlTag.value}<head></head>")
            } else {
                "<!DOCTYPE html><html><head></head><body>$cleaned</body></html>"
            }
        } else {
            cleaned
        }
    }

    /**
     * Wraps sanitized HTML with GraphiumOS / Fossify-inspired mobile typography, responsive tables,
     * task list checkboxes, slide cards, code styling, and `::search-text` highlights.
     */
    fun buildStyledReaderPage(
        sanitizedHtml: String,
        backgroundColorArgb: Int,
        textColorArgb: Int,
        accentColorArgb: Int,
        outlineColorArgb: Int,
        surfaceVariantArgb: Int,
        fontSizePx: Int = 16,
    ): String {
        val bgCss = argbToCss(backgroundColorArgb)
        val textCss = argbToCss(textColorArgb)
        val accentCss = argbToCss(accentColorArgb)
        val outlineCss = argbToCss(outlineColorArgb)
        val surfaceCss = argbToCss(surfaceVariantArgb)

        val injectedHead = """
            <meta charset="utf-8">
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <style>
                :root { color-scheme: light dark; }
                html {
                    background: $bgCss;
                    font-family: -apple-system, BlinkMacSystemFont, "Roboto", "Segoe UI", sans-serif;
                }
                body {
                    box-sizing: border-box;
                    max-width: 900px;
                    min-height: 100vh;
                    margin: 0 auto;
                    padding: 20px 18px 48px 18px;
                    background: $bgCss;
                    color: $textCss;
                    font-size: ${fontSizePx}px;
                    line-height: 1.6;
                    overflow-wrap: anywhere;
                }
                h1, h2, h3, h4, h5, h6 {
                    line-height: 1.3;
                    margin-top: 1.25em;
                    margin-bottom: 0.45em;
                    font-weight: 600;
                }
                h1 { font-size: 1.65em; border-bottom: 1px solid $outlineCss; padding-bottom: 0.25em; }
                h2 { font-size: 1.38em; }
                h3 { font-size: 1.18em; }
                p { margin: 0.6em 0; }
                a { color: $accentCss; text-decoration: underline; }
                img { max-width: 100%; height: auto; border-radius: 8px; margin: 8px 0; }
                hr { border: none; border-top: 1px solid $outlineCss; margin: 1.4em 0; }
                ul, ol { padding-inline-start: 1.45em; margin: 0.55em 0; }
                li { margin: 0.25em 0; }
                li.task-item { list-style-type: none; margin-inline-start: -1.1em; }
                .task-box {
                    display: inline-block;
                    width: 1.1em;
                    font-weight: 700;
                    color: $accentCss;
                    margin-inline-end: 0.35em;
                }
                table {
                    display: block;
                    max-width: 100%;
                    overflow-x: auto;
                    border-collapse: collapse;
                    margin: 0.9em 0;
                    font-size: 0.94em;
                }
                th, td {
                    padding: 8px 11px;
                    border: 1px solid $outlineCss;
                    text-align: start;
                    vertical-align: top;
                }
                th {
                    background: $surfaceCss;
                    font-weight: 600;
                }
                blockquote {
                    margin: 0.85em 0;
                    padding: 6px 14px;
                    border-inline-start: 3.5px solid $accentCss;
                    background: $surfaceCss;
                    border-radius: 0 8px 8px 0;
                }
                pre {
                    overflow-x: auto;
                    padding: 12px 14px;
                    background: $surfaceCss;
                    border: 1px solid $outlineCss;
                    border-radius: 10px;
                    font-size: 0.9em;
                    line-height: 1.5;
                }
                code {
                    font-family: ui-monospace, "Roboto Mono", monospace;
                    font-size: 0.92em;
                    background: $surfaceCss;
                    padding: 1px 5px;
                    border-radius: 5px;
                }
                pre code {
                    background: transparent;
                    padding: 0;
                }
                .slide-card {
                    border: 1px solid $outlineCss;
                    background: $surfaceCss;
                    border-radius: 16px;
                    padding: 16px 18px;
                    margin: 0 0 16px 0;
                }
                .slide-badge {
                    display: inline-block;
                    font-size: 0.78em;
                    font-weight: 700;
                    letter-spacing: 0.06em;
                    text-transform: uppercase;
                    color: $accentCss;
                    margin-bottom: 8px;
                }
                .code-lang {
                    font-family: ui-monospace, "Roboto Mono", monospace;
                    font-size: 0.75em;
                    opacity: 0.72;
                    margin-bottom: 6px;
                    text-transform: uppercase;
                }
                ::search-text {
                    background-color: rgba(255, 213, 79, 0.42);
                    color: $textCss;
                }
                ::search-text:current {
                    background-color: rgba(255, 143, 0, 0.72);
                    color: #000000;
                }
            </style>
        """.trimIndent()

        val headCloseMatch = Regex("</head>", RegexOption.IGNORE_CASE).find(sanitizedHtml)
        return if (headCloseMatch != null) {
            sanitizedHtml.replaceRange(headCloseMatch.range, "$injectedHead</head>")
        } else {
            "<!DOCTYPE html><html><head>$injectedHead</head><body>$sanitizedHtml</body></html>"
        }
    }

    private fun argbToCss(argb: Int): String {
        val a = ((argb ushr 24) and 0xFF) / 255f
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        return String.format(Locale.ROOT, "rgba(%d, %d, %d, %.3f)", r, g, b, a)
    }
}

package com.graphium.documentui.feature.viewer

import android.graphics.Color
import android.graphics.Typeface
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan

object SpannableSyntaxHighlighter {

    private val keywordSets: Map<String, Set<String>> = mapOf(
        "kotlin" to setOf(
            "package", "import", "class", "interface", "object", "fun", "val", "var", "if", "else",
            "when", "for", "while", "return", "true", "false", "null", "private", "public", "internal",
            "override", "suspend", "data", "sealed", "enum", "companion", "try", "catch", "finally"
        ),
        "java" to setOf(
            "package", "import", "class", "interface", "enum", "public", "private", "protected", "static",
            "final", "void", "return", "if", "else", "switch", "case", "for", "while", "new", "try", "catch",
            "true", "false", "null", "extends", "implements", "int", "long", "boolean", "String"
        ),
        "python" to setOf(
            "def", "class", "import", "from", "as", "if", "elif", "else", "for", "while", "return",
            "True", "False", "None", "and", "or", "not", "in", "is", "try", "except", "finally", "with", "async", "await"
        ),
        "javascript" to setOf(
            "const", "let", "var", "function", "return", "if", "else", "for", "while", "switch", "case",
            "import", "export", "default", "class", "extends", "new", "async", "await", "true", "false", "null"
        ),
        "cpp" to setOf(
            "include", "define", "int", "long", "float", "double", "char", "void", "bool", "class", "struct",
            "namespace", "using", "return", "if", "else", "for", "while", "const", "auto", "nullptr", "true", "false"
        ),
        "sql" to setOf(
            "SELECT", "FROM", "WHERE", "INSERT", "INTO", "UPDATE", "DELETE", "CREATE", "TABLE", "INDEX",
            "ORDER", "BY", "GROUP", "LIMIT", "JOIN", "ON", "AND", "OR", "NOT", "NULL", "AS"
        )
    )

    private val tokenRegex = Regex(
        """(//[^\n]*|#[^\n]*|/\*[\s\S]*?\*/|"(?:\\.|[^"\\])*"|'(?:\\.|[^'\\])*'|\b\d+(?:\.\d+)?\b|\b[A-Za-z_][A-Za-z0-9_]*\b|</?[A-Za-z0-9:_-]+|>)"""
    )

    fun highlight(code: String, language: String?, query: String = "", isDark: Boolean = true): Spannable {
        val builder = SpannableStringBuilder(code)
        val keywordColor = if (isDark) Color.parseColor("#C792EA") else Color.parseColor("#7C3AED")
        val stringColor = if (isDark) Color.parseColor("#C3E88D") else Color.parseColor("#15803D")
        val commentColor = if (isDark) Color.parseColor("#7F8C98") else Color.parseColor("#64748B")
        val numberColor = if (isDark) Color.parseColor("#F78C6C") else Color.parseColor("#EA580C")
        val tagColor = if (isDark) Color.parseColor("#82AAFF") else Color.parseColor("#1D4ED8")

        val keywords = keywordSets[language] ?: emptySet()
        if (language != null && language != "text") {
            tokenRegex.findAll(code).forEach { match ->
                val token = match.value
                val start = match.range.first
                val end = match.range.last + 1
                when {
                    token.startsWith("//") || token.startsWith("/*") ||
                        (language in setOf("python", "shell", "yaml", "ini") && token.startsWith("#")) -> {
                        builder.setSpan(ForegroundColorSpan(commentColor), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                    token.startsWith("\"") || token.startsWith("'") -> {
                        builder.setSpan(ForegroundColorSpan(stringColor), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                    (token.startsWith("<") || token == ">") && language in setOf("xml", "html") -> {
                        builder.setSpan(ForegroundColorSpan(tagColor), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                    token.first().isDigit() -> {
                        builder.setSpan(ForegroundColorSpan(numberColor), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                    token in keywords || (language == "sql" && token.uppercase() in keywords) -> {
                        builder.setSpan(ForegroundColorSpan(keywordColor), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                        builder.setSpan(StyleSpan(Typeface.BOLD), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                }
            }
        }

        if (query.isNotBlank()) {
            val needle = query.lowercase()
            val hay = code.lowercase()
            var idx = hay.indexOf(needle)
            while (idx >= 0) {
                builder.setSpan(
                    BackgroundColorSpan(Color.parseColor("#66FACC15")),
                    idx,
                    idx + needle.length,
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                )
                idx = hay.indexOf(needle, idx + needle.length)
            }
        }
        return builder
    }
}

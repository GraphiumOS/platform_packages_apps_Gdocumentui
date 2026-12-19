package com.graphium.documentui.feature.viewer

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.print.PrintAttributes
import android.print.PrintManager
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.isVisible
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.graphium.documentui.core.data.tools.HtmlDocumentSanitizer

/**
 * Hardened offline WebView document reader ported from Fossify Documents' StructuredDocumentScreen.
 *
 * Used for DOCX, HTML/XHTML, Markdown Preview, ODT, PPTX, ODP, and RTF documents:
 * - JavaScript, DOM storage, file/content access, and network loads strictly disabled
 * - Adaptive Material 3 light/dark/AMOLED theme styling
 * - Built-in find-in-document search bar with match counter & Next/Prev navigation
 * - Pinch zoom + A-/A+ text scaling + system Print + Copy Plain Text
 * - Safe external link handling (http/https/mailto/tel only)
 */
internal object RichWebDocumentPane {

    private const val WEB_BASE_HOST = "document.graphium.invalid"
    private const val WEB_BASE_URL = "https://$WEB_BASE_HOST/"

    data class Config(
        val title: String,
        val subtitle: String,
        val sanitizedHtml: String,
        val plainText: String,
        val secondaryModeLabel: String? = null,
        val onSwitchSecondaryMode: (() -> Unit)? = null,
    )

    /**
     * Inflates and binds the offline rich document reader inside [container].
     * Returns a cleanup callback that destroys the WebView when the viewer is released.
     */
    fun attach(
        context: Context,
        container: ViewGroup,
        config: Config,
        host: ViewerChromeHost,
    ): () -> Unit {
        val d = context.resources.displayMetrics.density
        val surfaceColor = MaterialColors.getColor(context, com.google.android.material.R.attr.colorSurface, Color.WHITE)
        val onSurfaceColor = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnSurface, Color.BLACK)
        val primaryColor = MaterialColors.getColor(context, androidx.appcompat.R.attr.colorPrimary, Color.BLUE)
        val outlineColor = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOutlineVariant, Color.GRAY)
        val surfaceVariantColor = MaterialColors.getColor(context, com.google.android.material.R.attr.colorSurfaceContainerHigh, surfaceColor)

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setBackgroundColor(surfaceColor)
        }

        // ---- Collapsible In-Document Search Bar ----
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
            hint = "Find in document…"
            setTextColor(onSurfaceColor)
            setHintTextColor((onSurfaceColor and 0x00FFFFFF) or 0x80000000.toInt())
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            background = null
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val matchCountLabel = TextView(context).apply {
            setTextColor(onSurfaceColor)
            alpha = 0.72f
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding((6 * d).toInt(), 0, (6 * d).toInt(), 0)
        }

        fun makeMiniButton(label: String): TextView = TextView(context).apply {
            text = label
            setTextColor(primaryColor)
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            minWidth = (36 * d).toInt()
            minHeight = (36 * d).toInt()
            setPadding((8 * d).toInt(), (4 * d).toInt(), (8 * d).toInt(), (4 * d).toInt())
            val outVal = TypedValue()
            context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, outVal, true)
            setBackgroundResource(outVal.resourceId)
        }

        val prevBtn = makeMiniButton("▲")
        val nextBtn = makeMiniButton("▼")
        val closeBtn = makeMiniButton("✕")

        searchBar.addView(searchInput)
        searchBar.addView(matchCountLabel)
        searchBar.addView(prevBtn)
        searchBar.addView(nextBtn)
        searchBar.addView(closeBtn)

        // Optional quick action bar when editable (e.g. Markdown Preview <-> Edit, HTML Reader <-> Source)
        if (config.secondaryModeLabel != null && config.onSwitchSecondaryMode != null) {
            val modeStrip = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundColor(surfaceVariantColor)
                setPadding((14 * d).toInt(), (4 * d).toInt(), (10 * d).toInt(), (4 * d).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
            }
            val badge = TextView(context).apply {
                text = "Reading View"
                setTextColor(onSurfaceColor)
                alpha = 0.75f
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val switchBtn = MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                text = config.secondaryModeLabel
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                minHeight = (32 * d).toInt()
                minimumHeight = (32 * d).toInt()
                insetTop = 0
                insetBottom = 0
                setOnClickListener { config.onSwitchSecondaryMode.invoke() }
            }
            modeStrip.addView(badge)
            modeStrip.addView(switchBtn)
            root.addView(modeStrip)
        }

        root.addView(searchBar)

        // ---- Locked-down Offline WebView ----
        var fontSizePx = 16
        var pageReady = false
        var activeQuery = ""

        val webView = WebView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f,
            )
            setBackgroundColor(surfaceColor)
            settings.javaScriptEnabled = false
            settings.domStorageEnabled = false
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.blockNetworkLoads = true
            settings.blockNetworkImage = true
            settings.cacheMode = WebSettings.LOAD_NO_CACHE
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            settings.safeBrowsingEnabled = true
            settings.setSupportZoom(true)
            settings.builtInZoomControls = true
            settings.displayZoomControls = false

            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String?) {
                    pageReady = true
                    if (activeQuery.isNotEmpty()) {
                        view.findAllAsync(activeQuery)
                    }
                }

                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val target = request.url ?: return true
                    if (target.host == WEB_BASE_HOST && target.fragment != null) {
                        return false
                    }
                    if (HtmlDocumentSanitizer.isAllowedExternalLink(target.toString())) {
                        runCatching {
                            val intent = Intent(Intent.ACTION_VIEW, target).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            context.startActivity(intent)
                        }.onFailure {
                            Toast.makeText(context, "No app available to open link", Toast.LENGTH_SHORT).show()
                        }
                    }
                    return true
                }
            }

            setFindListener { activeOrdinal, numberOfMatches, isDoneCounting ->
                if (!isDoneCounting) return@setFindListener
                matchCountLabel.text = when {
                    activeQuery.isEmpty() -> ""
                    numberOfMatches > 0 -> "${activeOrdinal + 1}/$numberOfMatches"
                    else -> "0/0"
                }
                val hasMatches = numberOfMatches > 0
                prevBtn.isEnabled = hasMatches
                prevBtn.alpha = if (hasMatches) 1f else 0.35f
                nextBtn.isEnabled = hasMatches
                nextBtn.alpha = if (hasMatches) 1f else 0.35f
            }
        }

        fun loadStyledHtml() {
            pageReady = false
            val fullHtml = HtmlDocumentSanitizer.buildStyledReaderPage(
                sanitizedHtml = config.sanitizedHtml,
                backgroundColorArgb = surfaceColor,
                textColorArgb = onSurfaceColor,
                accentColorArgb = primaryColor,
                outlineColorArgb = outlineColor,
                surfaceVariantArgb = surfaceVariantColor,
                fontSizePx = fontSizePx,
            )
            webView.loadDataWithBaseURL(WEB_BASE_URL, fullHtml, "text/html", "UTF-8", null)
        }

        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                activeQuery = s?.toString().orEmpty()
                if (activeQuery.isEmpty()) {
                    webView.clearMatches()
                    matchCountLabel.text = ""
                    prevBtn.isEnabled = false
                    nextBtn.isEnabled = false
                } else if (pageReady) {
                    webView.findAllAsync(activeQuery)
                }
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        searchInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH && activeQuery.isNotEmpty()) {
                webView.findNext(true)
                true
            } else {
                false
            }
        }
        prevBtn.setOnClickListener { if (activeQuery.isNotEmpty()) webView.findNext(false) }
        nextBtn.setOnClickListener { if (activeQuery.isNotEmpty()) webView.findNext(true) }
        closeBtn.setOnClickListener {
            searchInput.setText("")
            searchBar.isVisible = false
            webView.clearMatches()
        }

        root.addView(webView)
        container.addView(root)

        fun syncMenu() {
            val actions = mutableListOf<ViewerMenuAction>()
            if (config.secondaryModeLabel != null && config.onSwitchSecondaryMode != null) {
                actions += ViewerMenuAction(config.secondaryModeLabel) {
                    config.onSwitchSecondaryMode.invoke()
                }
            }
            actions += ViewerMenuAction(if (searchBar.isVisible) "Hide Search" else "Find in Document") {
                searchBar.isVisible = !searchBar.isVisible
                if (searchBar.isVisible) {
                    searchInput.requestFocus()
                } else {
                    searchInput.setText("")
                    webView.clearMatches()
                }
                syncMenu()
            }
            actions += ViewerMenuAction("Increase Text Size (A+)") {
                fontSizePx = (fontSizePx + 2).coerceAtMost(28)
                loadStyledHtml()
            }
            actions += ViewerMenuAction("Decrease Text Size (A−)") {
                fontSizePx = (fontSizePx - 2).coerceAtLeast(11)
                loadStyledHtml()
            }
            if (config.plainText.isNotBlank()) {
                actions += ViewerMenuAction("Copy Plain Text") {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText(config.title, config.plainText))
                    Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
                }
            }
            actions += ViewerMenuAction("Print Document") {
                val pm = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager
                if (pm != null) {
                    val adapter = webView.createPrintDocumentAdapter(config.title.ifBlank { "Document" })
                    pm.print(config.title.ifBlank { "Document" }, adapter, PrintAttributes.Builder().build())
                }
            }
            host.setMenuActions(actions)
        }

        host.setToolbarSubtitle(config.subtitle)
        host.updateBottomNav("1 / 1", canPrev = false, canNext = false)
        syncMenu()
        loadStyledHtml()

        return {
            runCatching {
                webView.setFindListener(null)
                webView.stopLoading()
                webView.destroy()
            }
        }
    }
}

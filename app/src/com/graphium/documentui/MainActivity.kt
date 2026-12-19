package com.graphium.documentui

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.OpenableColumns
import android.view.View
import android.view.ViewGroup
import android.webkit.MimeTypeMap
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.content.FileProvider
import androidx.core.content.IntentCompat
import androidx.fragment.app.FragmentContainerView
import androidx.lifecycle.lifecycleScope
import com.google.android.material.color.DynamicColors
import com.google.android.material.color.MaterialColors
import com.graphium.documentui.core.data.di.graphiumContainer
import com.graphium.documentui.core.data.storage.StoragePermissionHelper
import com.graphium.documentui.core.designsystem.GraphiumNavigator
import com.graphium.documentui.core.designsystem.ViewerPlaylistStore
import com.graphium.documentui.core.model.DocumentItem
import com.graphium.documentui.core.model.FileCategory
import com.graphium.documentui.core.model.ThemeMode
import com.graphium.documentui.feature.viewer.DocumentViewerFragment
import com.graphium.documentui.ui.AppScreen
import com.graphium.documentui.ui.GraphiumDocumentApp
import com.graphium.documentui.ui.components.RootTab
import com.graphium.documentui.ui.screens.PickerUiMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicLong

class MainActivity : AppCompatActivity(), GraphiumNavigator {

    private lateinit var composeView: ComposeView
    private lateinit var viewerContainer: FragmentContainerView
    private val screenIdGen = AtomicLong(1L)

    private var backStack by mutableStateOf<List<AppScreen>>(listOf(AppScreen.Root))
    private var selectedRootTab by mutableStateOf(RootTab.HOME)
    private var pickerMode by mutableStateOf(PickerUiMode.NONE)
    private var createDocumentSuggestedName by mutableStateOf("untitled.txt")
    private var lastBrowsedDir: String = Environment.getExternalStorageDirectory().absolutePath

    private val runtimePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        graphiumContainer().triggerBackgroundIndex()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val initialPrefs = runBlocking {
            graphiumContainer().preferencesRepository.preferencesFlow.first()
        }
        applyThemePreCreate(initialPrefs.themeMode, initialPrefs.dynamicColor)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        val rootLayout = FrameLayout(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }

        composeView = ComposeView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            )
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                GraphiumDocumentApp(
                    backStack = backStack,
                    selectedRootTab = selectedRootTab,
                    onSelectRootTab = { tab ->
                        selectedRootTab = tab
                        backStack = listOf(AppScreen.Root)
                    },
                    pickerMode = pickerMode,
                    createDocSuggestedName = createDocumentSuggestedName,
                    onCurrentDirChanged = { dir -> lastBrowsedDir = dir },
                    onCreateDocumentHere = { completeCreateDocument() },
                    navigator = this@MainActivity,
                )
            }
        }

        val opaqueSurface = MaterialColors.getColor(
            this,
            com.google.android.material.R.attr.colorSurface,
            Color.BLACK,
        )
        rootLayout.setBackgroundColor(opaqueSurface)

        viewerContainer = FragmentContainerView(this).apply {
            id = R.id.fragmentContainer
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            )
            setBackgroundColor(opaqueSurface)
            isClickable = true
            isFocusable = true
            visibility = View.GONE
        }

        rootLayout.addView(composeView)
        rootLayout.addView(viewerContainer)
        setContentView(rootLayout)

        supportFragmentManager.addOnBackStackChangedListener {
            syncViewerContainerVisibility()
        }

        setupBackNavigation()
        requestStartupPermissions()

        if (savedInstanceState == null) {
            handleIncomingIntent(intent)
        } else {
            syncViewerContainerVisibility()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun applyThemePreCreate(mode: ThemeMode, dynamicColor: Boolean) {
        when (mode) {
            ThemeMode.SYSTEM -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
            ThemeMode.LIGHT -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO)
            ThemeMode.DARK -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
            ThemeMode.AMOLED -> {
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
                setTheme(com.graphium.documentui.core.designsystem.R.style.Theme_GraphiumDocumentUI_Amoled)
            }
        }
        if (dynamicColor) {
            DynamicColors.applyToActivityIfAvailable(this)
        }
    }

    private fun requestStartupPermissions() {
        val perms = StoragePermissionHelper.checkPermissions(this)
        if (!perms.hasAnyStorageAccess || !perms.hasNotificationPermission) {
            runtimePermissionLauncher.launch(StoragePermissionHelper.requiredRuntimePermissions())
        } else {
            graphiumContainer().triggerBackgroundIndex()
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (supportFragmentManager.isStateSaved) return
                    if (supportFragmentManager.backStackEntryCount > 0) {
                        supportFragmentManager.popBackStack()
                        return
                    }
                    if (backStack.size > 1) {
                        backStack = backStack.dropLast(1)
                        return
                    }
                    if (backStack.lastOrNull() == AppScreen.Root && selectedRootTab != RootTab.HOME && pickerMode == PickerUiMode.NONE) {
                        selectedRootTab = RootTab.HOME
                        return
                    }
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                    isEnabled = true
                }
            }
        )
    }

    private fun syncViewerContainerVisibility() {
        val hasViewer = supportFragmentManager.backStackEntryCount > 0 ||
            supportFragmentManager.findFragmentById(R.id.fragmentContainer) != null
        viewerContainer.visibility = if (hasViewer) View.VISIBLE else View.GONE
        composeView.visibility = if (hasViewer) View.INVISIBLE else View.VISIBLE
    }

    private fun pushScreen(screen: AppScreen) {
        backStack = backStack + screen
    }

    private fun pushViewerFragment(fragment: DocumentViewerFragment) {
        if (supportFragmentManager.isStateSaved) return
        viewerContainer.visibility = View.VISIBLE
        composeView.visibility = View.INVISIBLE
        supportFragmentManager.beginTransaction()
            .replace(R.id.fragmentContainer, fragment)
            .addToBackStack("DocumentViewer")
            .commit()
    }

    private fun handleIncomingIntent(intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_OPEN_DOCUMENT, Intent.ACTION_GET_CONTENT -> {
                pickerMode = PickerUiMode.OPEN_DOCUMENT
                backStack = listOf(AppScreen.Explorer(id = screenIdGen.getAndIncrement(), initialPath = lastBrowsedDir))
            }
            Intent.ACTION_CREATE_DOCUMENT -> {
                pickerMode = PickerUiMode.CREATE_DOCUMENT
                createDocumentSuggestedName = intent.getStringExtra(Intent.EXTRA_TITLE) ?: "document.txt"
                backStack = listOf(AppScreen.Explorer(id = screenIdGen.getAndIncrement(), initialPath = lastBrowsedDir))
            }
            Intent.ACTION_VIEW -> {
                pickerMode = PickerUiMode.NONE
                if (backStack.isEmpty()) backStack = listOf(AppScreen.Root)
                val uri = intent.data ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
                if (uri != null) {
                    openIncomingUri(uri, intent.type)
                }
            }
            Intent.ACTION_SEND -> {
                pickerMode = PickerUiMode.NONE
                if (backStack.isEmpty()) backStack = listOf(AppScreen.Root)
                val uri = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                    ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
                if (uri != null) {
                    openIncomingUri(uri, intent.type)
                }
            }
            else -> {
                pickerMode = PickerUiMode.NONE
                backStack = listOf(AppScreen.Root)
            }
        }
    }

    private fun openIncomingUri(uri: Uri, explicitMime: String?) {
        if (uri.scheme == "file" && uri.path != null) {
            openFilePath(uri.path!!)
            return
        }

        val displayName = resolveDisplayName(uri)
            ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: "External File"

        val resolvedMime = explicitMime
            ?.takeIf { it.isNotBlank() && it != "*/*" }
            ?: runCatching { contentResolver.getType(uri) }.getOrNull()
                ?.takeIf { it.isNotBlank() && it != "*/*" }
            ?: displayName.substringAfterLast('.', "")
                .lowercase()
                .takeIf { it.isNotBlank() }
                ?.let { MimeTypeMap.getSingleton().getMimeTypeFromExtension(it) }
            ?: MimeTypeMap.getFileExtensionFromUrl(uri.toString())
                ?.lowercase()
                ?.takeIf { it.isNotBlank() }
                ?.let { MimeTypeMap.getSingleton().getMimeTypeFromExtension(it) }
            ?: ""

        val lowerMime = resolvedMime.lowercase()
        val isStreamableMedia = lowerMime.startsWith("audio/") ||
            lowerMime.startsWith("video/") ||
            lowerMime == "application/ogg" ||
            lowerMime == "application/mp4" ||
            lowerMime == "application/x-mpegurl" ||
            lowerMime == "application/vnd.apple.mpegurl" ||
            lowerMime == "application/dash+xml" ||
            uri.scheme.equals("http", ignoreCase = true) ||
            uri.scheme.equals("https", ignoreCase = true)

        if (isStreamableMedia) {
            pushViewerFragment(
                DocumentViewerFragment.newInstanceForUri(
                    uriString = uri.toString(),
                    displayName = displayName,
                    mimeType = resolvedMime,
                )
            )
            return
        }

        lifecycleScope.launch {
            val cachedFile = withContext(Dispatchers.IO) {
                runCatching {
                    val sanitized = displayName.replace(Regex("[\\\\/:*?\"<>|]"), "_")
                    val extFromMime = MimeTypeMap.getSingleton().getExtensionFromMimeType(lowerMime)
                    val finalName = if (sanitized.contains('.') || extFromMime.isNullOrBlank()) {
                        sanitized
                    } else {
                        "$sanitized.$extFromMime"
                    }
                    val dir = File(cacheDir, "incoming_view").apply { mkdirs() }
                    val out = File(dir, finalName)
                    contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(out).use { output -> input.copyTo(output, bufferSize = 32 * 1024) }
                    }
                    out
                }.getOrNull()
            }
            if (cachedFile != null && cachedFile.exists()) {
                openFilePath(cachedFile.absolutePath)
            } else {
                Toast.makeText(this@MainActivity, "Unable to open external URI", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun resolveDisplayName(uri: Uri): String? = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    private fun completeCreateDocument() {
        lifecycleScope.launch {
            val res = graphiumContainer().fileOperations.createFile(lastBrowsedDir, createDocumentSuggestedName)
            res.onSuccess { file ->
                returnPickerResult(file)
            }.onFailure { err ->
                Toast.makeText(this@MainActivity, err.message ?: "Failed to create file", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun returnPickerResult(file: File) {
        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
        val resultIntent = Intent().apply {
            data = uri
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        setResult(RESULT_OK, resultIntent)
        finish()
    }

    // ---- GraphiumNavigator implementation ----

    override fun openDirectory(path: String) {
        lastBrowsedDir = path
        pushScreen(AppScreen.Explorer(id = screenIdGen.getAndIncrement(), initialPath = path))
    }

    override fun openCategory(category: FileCategory) {
        pushScreen(AppScreen.Explorer(id = screenIdGen.getAndIncrement(), category = category))
    }

    override fun openFavorites() {
        pushScreen(AppScreen.Explorer(id = screenIdGen.getAndIncrement(), favoritesOnly = true))
    }

    override fun openFile(item: DocumentItem, siblingPaths: List<String>) {
        if (item.isDirectory) {
            openDirectory(item.path)
            return
        }
        if (pickerMode == PickerUiMode.OPEN_DOCUMENT) {
            returnPickerResult(File(item.path))
            return
        }
        openFilePath(item.path, siblingPaths)
    }

    override fun openFilePath(path: String, siblingPaths: List<String>) {
        if (pickerMode == PickerUiMode.OPEN_DOCUMENT) {
            returnPickerResult(File(path))
            return
        }
        val playlistId = ViewerPlaylistStore.put(siblingPaths)
        pushViewerFragment(DocumentViewerFragment.newInstance(path, playlistId))
    }

    override fun openSearch() {
        pushScreen(AppScreen.Search(id = screenIdGen.getAndIncrement()))
    }

    override fun openCleaner() = pushScreen(AppScreen.Cleaner)

    override fun openVault() = pushScreen(AppScreen.Vault)

    override fun openLocalShare() = pushScreen(AppScreen.LocalShare)

    override fun openBatchConverter() = pushScreen(AppScreen.BatchConverter)

    override fun openTrash() = pushScreen(AppScreen.Trash)

    override fun openSettings() = pushScreen(AppScreen.Settings)

    override fun requestAllFilesPermission() {
        startActivity(StoragePermissionHelper.createAllFilesAccessIntent(this))
    }

    override fun navigateBack() {
        if (isFinishing || isDestroyed || supportFragmentManager.isStateSaved) return
        if (supportFragmentManager.backStackEntryCount > 0) {
            supportFragmentManager.popBackStack()
        } else if (backStack.size > 1) {
            backStack = backStack.dropLast(1)
        } else {
            onBackPressedDispatcher.onBackPressed()
        }
    }
}

package com.graphium.documentui.ui.screens

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.FolderOff
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NoteAdd
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.graphium.documentui.core.designsystem.GraphiumNavigator
import com.graphium.documentui.core.model.BatchRenameSpec
import com.graphium.documentui.core.model.ClipboardOperation
import com.graphium.documentui.core.model.DocumentItem
import com.graphium.documentui.core.model.FileTypeRegistry
import com.graphium.documentui.core.model.FormatUtils
import com.graphium.documentui.core.model.GroupMode
import com.graphium.documentui.core.model.SortDirection
import com.graphium.documentui.core.model.SortField
import com.graphium.documentui.core.model.ViewMode
import com.graphium.documentui.core.model.ViewerKind
import com.graphium.documentui.feature.explorer.ExplorerUiState
import com.graphium.documentui.feature.explorer.ExplorerViewModel
import com.graphium.documentui.ui.components.CoilFileThumbnail
import com.graphium.documentui.ui.components.DocumentVisuals
import com.graphium.documentui.ui.components.GraphiumCircularIconButton
import com.graphium.documentui.ui.components.GraphiumEmptyStateCard
import com.graphium.documentui.ui.components.GraphiumExpressiveSwitch
import com.graphium.documentui.ui.components.GraphiumFilterPill
import com.graphium.documentui.ui.components.GraphiumSectionHeader
import com.graphium.documentui.ui.components.GraphiumSegmentedRow
import com.graphium.documentui.ui.components.GraphiumSubpageTopBar
import com.graphium.documentui.ui.components.GraphiumTonalIconBadge
import com.graphium.documentui.ui.components.GraphiumTone
import com.graphium.documentui.ui.components.GraphiumTopGradientBackdrop
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

enum class PickerUiMode { NONE, OPEN_DOCUMENT, CREATE_DOCUMENT }

@Composable
fun ExplorerScreen(
    viewModel: ExplorerViewModel,
    navigator: GraphiumNavigator,
    pickerMode: PickerUiMode = PickerUiMode.NONE,
    createDocSuggestedName: String = "",
    onCurrentDirChanged: (String) -> Unit = {},
    onCreateDocumentHere: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val clipboard by viewModel.clipboard.collectAsStateWithLifecycle()

    var showCreateSheet by remember { mutableStateOf(false) }
    var showSortSheet by remember { mutableStateOf(false) }
    var activeItemMenu by remember { mutableStateOf<DocumentItem?>(null) }
    var pendingDeletePaths by remember { mutableStateOf<List<String>?>(null) }
    var pendingRenameItem by remember { mutableStateOf<DocumentItem?>(null) }
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var showCreateFileDialog by remember { mutableStateOf(false) }
    var showCompressDialog by remember { mutableStateOf(false) }
    var showBatchRenameDialog by remember { mutableStateOf(false) }
    var showSelectionOverflow by remember { mutableStateOf(false) }

    val safTreeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            viewModel.mountSafTree(uri.toString())
        }
    }

    LaunchedEffect(state.currentPath, state.activeCategory, state.isFavoritesMode) {
        if (state.activeCategory == null && !state.isFavoritesMode && state.currentPath.isNotBlank()) {
            onCurrentDirChanged(state.currentPath)
        }
    }

    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage
        if (msg != null) {
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            viewModel.clearStatus()
        }
    }

    BackHandler(enabled = state.isSelectionMode || (!state.isFavoritesMode && state.activeCategory == null && state.currentPath != state.activeRootPath && !state.currentPath.startsWith("content://"))) {
        when {
            state.isSelectionMode -> viewModel.clearSelection()
            viewModel.navigateUp() -> Unit
            else -> navigator.navigateBack()
        }
    }

    val isCategoryMode = state.activeCategory != null
    val isDirMode = !isCategoryMode && !state.isFavoritesMode

    val screenTitle = when {
        state.isSelectionMode -> "${state.selectedPaths.size} selected"
        state.isFavoritesMode -> "Bookmarks"
        state.activeCategory != null -> state.activeCategory!!.displayName
        else -> {
            val folderName = File(state.currentPath).name
            when {
                folderName == "0" -> "Internal Storage"
                folderName.isBlank() -> if (state.activeRootLabel == "0") "Internal Storage" else state.activeRootLabel
                else -> folderName
            }
        }
    }

    val handleOpenItem: (DocumentItem, List<DocumentItem>) -> Unit = { item, scopeItems ->
        if (state.isSelectionMode) {
            viewModel.toggleSelection(item.path)
        } else if (item.isDirectory) {
            viewModel.navigateToDirectory(item.path)
        } else {
            val clickedKind = FileTypeRegistry.viewerKindFor(item)
            val siblingPaths = scopeItems
                .filter { candidate ->
                    !candidate.isDirectory && !candidate.isSafDocument && when (clickedKind) {
                        ViewerKind.IMAGE, ViewerKind.VIDEO, ViewerKind.AUDIO ->
                            FileTypeRegistry.viewerKindFor(candidate) == clickedKind
                        else -> true
                    }
                }
                .map { it.path }
            navigator.openFile(item, siblingPaths)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        GraphiumTopGradientBackdrop(height = 200.dp)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
        ) {
            // Picker mode banner
            if (pickerMode != PickerUiMode.NONE) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (pickerMode == PickerUiMode.CREATE_DOCUMENT) {
                                    "Create Document"
                                } else {
                                    "Select a File"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            Text(
                                text = if (pickerMode == PickerUiMode.CREATE_DOCUMENT) {
                                    "Navigate to destination and tap Create: $createDocSuggestedName"
                                } else {
                                    "Tap any file to return it to the requesting app"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                            )
                        }
                        if (pickerMode == PickerUiMode.CREATE_DOCUMENT) {
                            Button(
                                onClick = onCreateDocumentHere,
                                shape = RoundedCornerShape(50),
                            ) {
                                Text("Create Here")
                            }
                        }
                    }
                }
            }

            // Top bar
            GraphiumSubpageTopBar(
                title = screenTitle,
                subtitle = if (state.isSelectionMode) "Tap items to toggle selection" else "${state.items.size} item(s)",
                onBack = {
                    when {
                        state.isSelectionMode -> viewModel.clearSelection()
                        !viewModel.navigateUp() -> navigator.navigateBack()
                    }
                },
                actions = {
                    if (state.isSelectionMode) {
                        GraphiumCircularIconButton(
                            icon = Icons.Rounded.SelectAll,
                            contentDescription = "Select all",
                            onClick = { viewModel.selectAll() },
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    } else {
                        GraphiumCircularIconButton(
                            icon = if (prefs.defaultViewMode == ViewMode.LIST) Icons.Rounded.GridView else Icons.AutoMirrored.Rounded.ViewList,
                            contentDescription = "Switch view mode",
                            onClick = { viewModel.toggleViewMode() },
                        )
                        GraphiumCircularIconButton(
                            icon = Icons.AutoMirrored.Rounded.Sort,
                            contentDescription = "Sort and group",
                            onClick = { showSortSheet = true },
                        )
                        GraphiumCircularIconButton(
                            icon = if (prefs.showHiddenFiles) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                            contentDescription = "Toggle hidden files",
                            onClick = { viewModel.toggleHiddenFiles() },
                            containerColor = if (prefs.showHiddenFiles) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = if (prefs.showHiddenFiles) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                        )
                        if (pickerMode == PickerUiMode.NONE) {
                            GraphiumCircularIconButton(
                                icon = Icons.Rounded.Search,
                                contentDescription = "Search",
                                onClick = { navigator.openSearch() },
                            )
                        }
                    }
                },
            )

            // Directory mode: Volumes + Breadcrumbs
            if (isDirMode) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(state.volumes, key = { it.id }) { vol ->
                        GraphiumFilterPill(
                            label = vol.label,
                            selected = state.activeRootPath == vol.rootPath,
                            onClick = { viewModel.navigateToDirectory(vol.rootPath, vol.label) },
                        )
                    }
                    item(key = "mount_saf") {
                        GraphiumFilterPill(
                            label = "+ Mount SAF",
                            selected = false,
                            onClick = { safTreeLauncher.launch(null) },
                        )
                    }
                }

                if (!state.currentPath.startsWith("content://")) {
                    BreadcrumbTrail(
                        rootPath = state.activeRootPath,
                        currentPath = state.currentPath,
                        rootLabel = state.activeRootLabel,
                        onNavigate = { viewModel.navigateToDirectory(it) },
                    )
                }
            }

            // Clipboard floating strip (in directory mode)
            AnimatedVisibility(visible = clipboard.isActive && isDirMode) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        val verb = if (clipboard.operation == ClipboardOperation.COPY) "Copy" else "Move"
                        Text(
                            text = "$verb ${clipboard.paths.size} item(s)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.weight(1f),
                        )
                        FilledTonalButton(
                            onClick = { viewModel.pasteHere() },
                            shape = RoundedCornerShape(50),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        ) {
                            Icon(Icons.Rounded.ContentPaste, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Paste Here")
                        }
                        GraphiumCircularIconButton(
                            icon = Icons.Rounded.Close,
                            contentDescription = "Clear clipboard",
                            onClick = { viewModel.clearClipboard() },
                            size = 34.dp,
                        )
                    }
                }
            }

            // Main content: Category Pager vs Directory / Favorites List
            val folderScrollStateHolder = rememberSaveableStateHolder()
            PullToRefreshBox(
                isRefreshing = state.isLoading,
                onRefresh = { viewModel.refresh() },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                if (isCategoryMode && state.categoryPages.isNotEmpty()) {
                    val pages = state.categoryPages
                    val pagerState = rememberPagerState(
                        initialPage = pages.indexOfFirst { it.folderPath == state.selectedCategoryFolderPath }.coerceAtLeast(0),
                        pageCount = { pages.size },
                    )

                    LaunchedEffect(pagerState.currentPage, pages) {
                        pages.getOrNull(pagerState.currentPage)?.let { page ->
                            viewModel.selectCategoryFolder(page.folderPath)
                        }
                    }

                    Column(modifier = Modifier.fillMaxSize()) {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            itemsIndexed(pages, key = { idx, p -> "${p.folderPath ?: "all"}_$idx" }) { idx, page ->
                                GraphiumFilterPill(
                                    label = "${page.label} (${page.count})",
                                    selected = pagerState.currentPage == idx,
                                    onClick = { scope.launch { pagerState.animateScrollToPage(idx) } },
                                )
                            }
                        }

                        HorizontalPager(
                            state = pagerState,
                            modifier = Modifier.fillMaxSize(),
                        ) { pageIdx ->
                            val page = pages.getOrNull(pageIdx)
                            val pageItems = page?.items.orEmpty()
                            val pageScopeKey = "cat:${state.activeCategory?.name}:${page?.folderPath ?: "all"}"
                            folderScrollStateHolder.SaveableStateProvider(key = pageScopeKey) {
                                ExplorerItemsCollection(
                                    items = pageItems,
                                    selectedPaths = state.selectedPaths,
                                    viewMode = prefs.defaultViewMode,
                                    groupByDate = true,
                                    isSelectionMode = state.isSelectionMode,
                                    emptyMessage = "No files in this folder",
                                    bottomPadding = if (state.isSelectionMode) 110.dp else 24.dp,
                                    onItemClick = { item -> handleOpenItem(item, pageItems) },
                                    onItemLongClick = { item -> viewModel.toggleSelection(item.path) },
                                    onItemMoreClick = { item -> activeItemMenu = item },
                                    onGroupSelectToggle = { paths -> viewModel.toggleGroupSelection(paths) },
                                )
                            }
                        }
                    }
                } else {
                    val emptyMsg = state.errorMessage ?: when {
                        state.isFavoritesMode -> "No bookmarks yet. Tap the menu on any file or folder to bookmark it."
                        isCategoryMode -> "No files found in this category."
                        else -> "This folder is empty."
                    }
                    val dirScopeKey = if (state.isFavoritesMode) "favorites" else "dir:${state.currentPath}"
                    folderScrollStateHolder.SaveableStateProvider(key = dirScopeKey) {
                        ExplorerItemsCollection(
                            items = state.items,
                            selectedPaths = state.selectedPaths,
                            viewMode = prefs.defaultViewMode,
                            groupByDate = prefs.groupMode == GroupMode.BY_DATE,
                            isSelectionMode = state.isSelectionMode,
                            emptyMessage = if (state.isLoading) "" else emptyMsg,
                            bottomPadding = if (state.isSelectionMode || isDirMode) 110.dp else 24.dp,
                            onItemClick = { item -> handleOpenItem(item, state.items) },
                            onItemLongClick = { item -> viewModel.toggleSelection(item.path) },
                            onItemMoreClick = { item -> activeItemMenu = item },
                            onGroupSelectToggle = { paths -> viewModel.toggleGroupSelection(paths) },
                        )
                    }
                }
            }
        }

        // Expressive FAB to create Folder/File (Directory mode, not selection mode)
        AnimatedVisibility(
            visible = isDirMode && !state.currentPath.startsWith("content://") && !state.isSelectionMode,
            enter = fadeIn() + slideInVertically { it },
            exit = fadeOut() + slideOutVertically { it },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 20.dp, bottom = 20.dp),
        ) {
            FloatingActionButton(
                onClick = { showCreateSheet = true },
                shape = RoundedCornerShape(22.dp),
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Create new")
            }
        }

        // Floating Contextual Multi-Selection Action Pill Bar
        AnimatedVisibility(
            visible = state.isSelectionMode,
            enter = fadeIn() + slideInVertically { it },
            exit = fadeOut() + slideOutVertically { it },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            val selectedList = state.selectedPaths.toList()
            Surface(
                shape = RoundedCornerShape(30.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                tonalElevation = 8.dp,
                shadowElevation = 12.dp,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { viewModel.copySelected(selectedList) }) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy")
                    }
                    IconButton(onClick = { viewModel.moveSelected(selectedList) }) {
                        Icon(Icons.AutoMirrored.Rounded.DriveFileMove, contentDescription = "Move")
                    }
                    IconButton(onClick = {
                        val docs = state.items.filter { it.path in selectedList }
                        viewModel.shareItems(context, docs)
                    }) {
                        Icon(Icons.Rounded.Share, contentDescription = "Share")
                    }
                    IconButton(onClick = { pendingDeletePaths = selectedList }) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete")
                    }
                    Box {
                        IconButton(onClick = { showSelectionOverflow = true }) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = "More actions")
                        }
                        DropdownMenu(
                            expanded = showSelectionOverflow,
                            onDismissRequest = { showSelectionOverflow = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text(if (selectedList.size == 1) "Rename" else "Batch Rename (${selectedList.size})") },
                                leadingIcon = { Icon(Icons.Rounded.DriveFileRenameOutline, null) },
                                onClick = {
                                    showSelectionOverflow = false
                                    if (selectedList.size == 1) {
                                        val doc = state.items.firstOrNull { it.path == selectedList.first() }
                                        if (doc != null) pendingRenameItem = doc
                                    } else {
                                        showBatchRenameDialog = true
                                    }
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Compress to ZIP") },
                                leadingIcon = { Icon(Icons.Rounded.FolderZip, null) },
                                onClick = {
                                    showSelectionOverflow = false
                                    showCompressDialog = true
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Move to Encrypted Vault") },
                                leadingIcon = { Icon(Icons.Rounded.Lock, null) },
                                onClick = {
                                    showSelectionOverflow = false
                                    viewModel.addToVault(selectedList)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Add to LAN Share") },
                                leadingIcon = { Icon(Icons.Rounded.WifiTethering, null) },
                                onClick = {
                                    showSelectionOverflow = false
                                    viewModel.addToLocalShare(selectedList)
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    // ---- Modal Bottom Sheets & Dialogs ----

    // Create Folder / File Sheet
    if (showCreateSheet) {
        ModalBottomSheet(
            onDismissRequest = { showCreateSheet = false },
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Create New",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    GraphiumSegmentedRow(
                        title = "New Folder",
                        subtitle = "Create a subfolder in this directory",
                        icon = Icons.Rounded.CreateNewFolder,
                        tone = GraphiumTone.PRIMARY,
                        index = 0,
                        count = 2,
                        onClick = {
                            showCreateSheet = false
                            showCreateFolderDialog = true
                        },
                    )
                    GraphiumSegmentedRow(
                        title = "New File",
                        subtitle = "Create an empty document or text file",
                        icon = Icons.Rounded.NoteAdd,
                        tone = GraphiumTone.SECONDARY,
                        index = 1,
                        count = 2,
                        onClick = {
                            showCreateSheet = false
                            showCreateFileDialog = true
                        },
                    )
                }
            }
        }
    }

    // Item Actions Sheet
    activeItemMenu?.let { item ->
        ModalBottomSheet(
            onDismissRequest = { activeItemMenu = null },
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            val actions = buildList {
                add(Triple("Details & SHA-256", Icons.Rounded.Info, GraphiumTone.PRIMARY) to { viewModel.inspectItem(item) })
                add(
                    Triple(
                        if (item.isFavorite) "Remove Bookmark" else "Add to Bookmarks",
                        if (item.isFavorite) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                        GraphiumTone.SECONDARY,
                    ) to { viewModel.toggleFavorite(item) }
                )
                if (!item.isSafDocument) {
                    add(Triple("Copy", Icons.Rounded.ContentCopy, GraphiumTone.PRIMARY) to { viewModel.copySelected(listOf(item.path)) })
                    add(Triple("Move", Icons.AutoMirrored.Rounded.DriveFileMove, GraphiumTone.PRIMARY) to { viewModel.moveSelected(listOf(item.path)) })
                    add(Triple("Rename", Icons.Rounded.DriveFileRenameOutline, GraphiumTone.SECONDARY) to { pendingRenameItem = item })
                    if (!item.isDirectory) {
                        add(Triple("Share", Icons.Rounded.Share, GraphiumTone.TERTIARY) to { viewModel.shareItems(context, listOf(item)) })
                        add(Triple("Open With External App", Icons.AutoMirrored.Rounded.OpenInNew, GraphiumTone.PRIMARY) to { viewModel.openWithExternalApp(context, item) })
                        add(Triple("Move to Encrypted Vault", Icons.Rounded.Lock, GraphiumTone.SECONDARY) to { viewModel.addToVault(listOf(item.path)) })
                        add(Triple("Add to LAN Share", Icons.Rounded.WifiTethering, GraphiumTone.TERTIARY) to { viewModel.addToLocalShare(listOf(item.path)) })
                        if (FileTypeRegistry.viewerKindFor(item) == ViewerKind.ARCHIVE) {
                            add(Triple("Extract Archive", Icons.Rounded.Unarchive, GraphiumTone.PRIMARY) to { viewModel.extractArchive(item.path) })
                        }
                    }
                    add(Triple("Delete", Icons.Rounded.DeleteOutline, GraphiumTone.ERROR) to { pendingDeletePaths = listOf(item.path) })
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (item.isDirectory) "${item.childCount} item(s)" else "${FormatUtils.formatFileSize(item.sizeBytes)} • ${FormatUtils.formatDate(item.lastModifiedMillis)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    actions.forEachIndexed { idx, (meta, action) ->
                        GraphiumSegmentedRow(
                            title = meta.first,
                            icon = meta.second,
                            tone = meta.third,
                            index = idx,
                            count = actions.size,
                            onClick = {
                                activeItemMenu = null
                                action()
                            },
                        )
                    }
                }
            }
        }
    }

    // Sort & Group Sheet
    if (showSortSheet) {
        val sortOptions = remember {
            listOf(
                Triple("Name (A → Z)", SortField.NAME, SortDirection.ASCENDING),
                Triple("Name (Z → A)", SortField.NAME, SortDirection.DESCENDING),
                Triple("Newest first", SortField.DATE, SortDirection.DESCENDING),
                Triple("Oldest first", SortField.DATE, SortDirection.ASCENDING),
                Triple("Largest first", SortField.SIZE, SortDirection.DESCENDING),
                Triple("Smallest first", SortField.SIZE, SortDirection.ASCENDING),
                Triple("Type (A → Z)", SortField.TYPE, SortDirection.ASCENDING),
            )
        }
        ModalBottomSheet(
            onDismissRequest = { showSortSheet = false },
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Sort & Group",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                GraphiumSectionHeader(title = "SORT BY", modifier = Modifier.padding(horizontal = 0.dp))
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    sortOptions.forEachIndexed { idx, (label, field, dir) ->
                        val isSel = prefs.sortField == field && prefs.sortDirection == dir
                        GraphiumSegmentedRow(
                            title = label,
                            selected = isSel,
                            trailingContent = if (isSel) {
                                { Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.primary) }
                            } else null,
                            index = idx,
                            count = sortOptions.size,
                            onClick = {
                                viewModel.updateSort(field, dir)
                                showSortSheet = false
                            },
                        )
                    }
                }
                GraphiumSectionHeader(title = "GROUPING", modifier = Modifier.padding(horizontal = 0.dp))
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    GroupMode.entries.forEachIndexed { idx, mode ->
                        val isSel = prefs.groupMode == mode
                        GraphiumSegmentedRow(
                            title = mode.label,
                            selected = isSel,
                            trailingContent = if (isSel) {
                                { Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.primary) }
                            } else null,
                            index = idx,
                            count = GroupMode.entries.size,
                            onClick = {
                                viewModel.updateGroupMode(mode)
                                showSortSheet = false
                            },
                        )
                    }
                }
            }
        }
    }

    // File Details & Hashes Inspector Sheet
    state.inspectedItem?.let { inspected ->
        FileDetailsBottomSheet(
            state = state,
            item = inspected,
            onComputeHashes = { viewModel.computeInspectedHashes() },
            onDismiss = { viewModel.dismissInspect() },
        )
    }

    // Safe Delete Dialog
    pendingDeletePaths?.let { paths ->
        AlertDialog(
            onDismissRequest = { pendingDeletePaths = null },
            shape = RoundedCornerShape(28.dp),
            title = { Text("Delete ${paths.size} item(s)?", fontWeight = FontWeight.Bold) },
            text = {
                Text("Move to Recycle Bin so you can restore later, or permanently erase immediately.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.moveToTrash(paths)
                        pendingDeletePaths = null
                    },
                    shape = RoundedCornerShape(50),
                ) {
                    Text("Move to Trash")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(
                        onClick = {
                            viewModel.deletePermanently(paths)
                            pendingDeletePaths = null
                        },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) {
                        Text("Erase Forever")
                    }
                    TextButton(onClick = { pendingDeletePaths = null }) {
                        Text("Cancel")
                    }
                }
            },
        )
    }

    // Input Dialogs
    if (showCreateFolderDialog) {
        SingleTextInputDialog(
            title = "Create Folder",
            hint = "Folder name",
            initial = "",
            confirmLabel = "Create",
            onDismiss = { showCreateFolderDialog = false },
            onConfirm = {
                viewModel.createFolder(it)
                showCreateFolderDialog = false
            },
        )
    }

    if (showCreateFileDialog) {
        SingleTextInputDialog(
            title = "Create File",
            hint = "File name",
            initial = "notes.txt",
            confirmLabel = "Create",
            onDismiss = { showCreateFileDialog = false },
            onConfirm = {
                viewModel.createFile(it)
                showCreateFileDialog = false
            },
        )
    }

    pendingRenameItem?.let { doc ->
        SingleTextInputDialog(
            title = "Rename",
            hint = "New name",
            initial = doc.name,
            confirmLabel = "Rename",
            onDismiss = { pendingRenameItem = null },
            onConfirm = {
                viewModel.renameItem(doc.path, it)
                pendingRenameItem = null
            },
        )
    }

    if (showCompressDialog) {
        SingleTextInputDialog(
            title = "Compress to ZIP",
            hint = "Archive name",
            initial = "archive.zip",
            confirmLabel = "Compress",
            onDismiss = { showCompressDialog = false },
            onConfirm = {
                viewModel.compressSelected(it)
                showCompressDialog = false
            },
        )
    }

    if (showBatchRenameDialog) {
        BatchRenameDialog(
            count = state.selectedPaths.size,
            onDismiss = { showBatchRenameDialog = false },
            onConfirm = { spec ->
                viewModel.batchRenameSelected(spec)
                showBatchRenameDialog = false
            },
        )
    }
}

@Composable
private fun BreadcrumbTrail(
    rootPath: String,
    currentPath: String,
    rootLabel: String,
    onNavigate: (String) -> Unit,
) {
    val crumbs = remember(rootPath, currentPath, rootLabel) {
        val relative = currentPath.removePrefix(rootPath).trim('/')
        val segments = if (relative.isEmpty()) emptyList() else relative.split('/')
        val displayRoot = if (rootLabel == "0" || File(rootPath).name == "0") "Internal Storage" else rootLabel
        buildList {
            add(displayRoot to rootPath)
            var acc = rootPath.trimEnd('/')
            segments.forEach { seg ->
                acc = "$acc/$seg"
                add((if (seg == "0") "Internal Storage" else seg) to acc)
            }
        }
    }

    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        itemsIndexed(crumbs, key = { idx, pair -> "${pair.second}_$idx" }) { idx, (label, path) ->
            val isLast = idx == crumbs.lastIndex
            Surface(
                onClick = { onNavigate(path) },
                shape = RoundedCornerShape(50),
                color = if (isLast) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (isLast) FontWeight.Bold else FontWeight.Medium,
                    color = if (isLast) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
            if (!isLast) {
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

private sealed interface ExplorerEntry {
    data class DateHeader(val key: String, val label: String, val childPaths: List<String>) : ExplorerEntry
    data class FileRow(val item: DocumentItem, val indexInGroup: Int, val groupSize: Int) : ExplorerEntry
}

private fun buildExplorerEntries(items: List<DocumentItem>, groupByDate: Boolean): List<ExplorerEntry> {
    if (!groupByDate) {
        return items.mapIndexed { idx, item -> ExplorerEntry.FileRow(item, idx, items.size) }
    }
    val todayCal = Calendar.getInstance()
    val cal = Calendar.getInstance()
    val monthDayFmt = SimpleDateFormat("EEE, MMM d", Locale.getDefault())
    val fullDateFmt = SimpleDateFormat("MMM d, yyyy", Locale.getDefault())

    val groups = LinkedHashMap<String, MutableList<DocumentItem>>()
    items.forEach { item ->
        val label = if (item.lastModifiedMillis <= 0L) {
            "Unknown Date"
        } else {
            cal.timeInMillis = item.lastModifiedMillis
            val sameYear = cal.get(Calendar.YEAR) == todayCal.get(Calendar.YEAR)
            val dayDiff = todayCal.get(Calendar.DAY_OF_YEAR) - cal.get(Calendar.DAY_OF_YEAR)
            when {
                sameYear && dayDiff == 0 -> "Today"
                sameYear && dayDiff == 1 -> "Yesterday"
                sameYear -> monthDayFmt.format(Date(item.lastModifiedMillis))
                else -> fullDateFmt.format(Date(item.lastModifiedMillis))
            }
        }
        groups.getOrPut(label) { mutableListOf() }.add(item)
    }

    return buildList {
        groups.forEach { (label, groupItems) ->
            add(ExplorerEntry.DateHeader(key = "hdr_$label", label = label, childPaths = groupItems.map { it.path }))
            groupItems.forEachIndexed { idx, doc ->
                add(ExplorerEntry.FileRow(doc, idx, groupItems.size))
            }
        }
    }
}

@Composable
private fun ExplorerItemsCollection(
    items: List<DocumentItem>,
    selectedPaths: Set<String>,
    viewMode: ViewMode,
    groupByDate: Boolean,
    isSelectionMode: Boolean,
    emptyMessage: String,
    bottomPadding: androidx.compose.ui.unit.Dp,
    onItemClick: (DocumentItem) -> Unit,
    onItemLongClick: (DocumentItem) -> Unit,
    onItemMoreClick: (DocumentItem) -> Unit,
    onGroupSelectToggle: (List<String>) -> Unit,
) {
    val gridState = rememberLazyGridState()
    val listState = rememberLazyListState()

    if (items.isEmpty()) {
        if (emptyMessage.isNotBlank()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                GraphiumEmptyStateCard(
                    icon = Icons.Rounded.FolderOff,
                    title = "Nothing here",
                    subtitle = emptyMessage,
                )
            }
        } else {
            Box(modifier = Modifier.fillMaxSize())
        }
        return
    }

    val entries = remember(items, groupByDate) { buildExplorerEntries(items, groupByDate) }

    if (viewMode == ViewMode.GRID) {
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Fixed(3),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomPadding),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(
                items = entries,
                key = { entry ->
                    when (entry) {
                        is ExplorerEntry.DateHeader -> entry.key
                        is ExplorerEntry.FileRow -> entry.item.path
                    }
                },
                span = { entry ->
                    when (entry) {
                        is ExplorerEntry.DateHeader -> GridItemSpan(3)
                        is ExplorerEntry.FileRow -> GridItemSpan(1)
                    }
                },
            ) { entry ->
                when (entry) {
                    is ExplorerEntry.DateHeader -> {
                        DateGroupHeaderRow(
                            label = entry.label,
                            childPaths = entry.childPaths,
                            selectedPaths = selectedPaths,
                            isSelectionMode = isSelectionMode,
                            onToggle = { onGroupSelectToggle(entry.childPaths) },
                        )
                    }
                    is ExplorerEntry.FileRow -> {
                        ExplorerGridTile(
                            item = entry.item,
                            selected = entry.item.path in selectedPaths,
                            isSelectionMode = isSelectionMode,
                            onClick = { onItemClick(entry.item) },
                            onLongClick = { onItemLongClick(entry.item) },
                            onMoreClick = { onItemMoreClick(entry.item) },
                        )
                    }
                }
            }
        }
    } else {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomPadding),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            items(
                items = entries,
                key = { entry ->
                    when (entry) {
                        is ExplorerEntry.DateHeader -> entry.key
                        is ExplorerEntry.FileRow -> entry.item.path
                    }
                },
            ) { entry ->
                when (entry) {
                    is ExplorerEntry.DateHeader -> {
                        DateGroupHeaderRow(
                            label = entry.label,
                            childPaths = entry.childPaths,
                            selectedPaths = selectedPaths,
                            isSelectionMode = isSelectionMode,
                            onToggle = { onGroupSelectToggle(entry.childPaths) },
                            modifier = Modifier.padding(top = 10.dp, bottom = 4.dp),
                        )
                    }
                    is ExplorerEntry.FileRow -> {
                        val item = entry.item
                        val isSelected = item.path in selectedPaths
                        val visual = remember(item.path, item.mimeType) { DocumentVisuals.forDocument(item) }
                        val showThumb = remember(item.path, item.mimeType) { DocumentVisuals.supportsVisualThumbnail(item) }
                        val subtitle = if (item.isDirectory) {
                            "${item.childCount} item(s) • ${FormatUtils.formatShortDate(item.lastModifiedMillis)}"
                        } else {
                            "${FormatUtils.formatFileSize(item.sizeBytes)} • ${FormatUtils.formatShortDate(item.lastModifiedMillis)}"
                        }

                        GraphiumSegmentedRow(
                            title = item.name,
                            subtitle = subtitle,
                            icon = if (showThumb) null else visual.icon,
                            customIconTint = visual.accent,
                            leadingContent = if (showThumb) {
                                {
                                    CoilFileThumbnail(
                                        filePath = item.path,
                                        fallbackIcon = visual.icon,
                                        fallbackTint = visual.accent,
                                        sizePx = 140,
                                        cornerRadius = 12.dp,
                                        modifier = Modifier.size(44.dp),
                                    )
                                }
                            } else null,
                            selected = isSelected,
                            index = entry.indexInGroup,
                            count = entry.groupSize,
                            onClick = { onItemClick(item) },
                            onLongClick = { onItemLongClick(item) },
                            trailingContent = {
                                if (isSelectionMode) {
                                    Icon(
                                        imageVector = if (isSelected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                        contentDescription = null,
                                        tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                } else {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (item.isFavorite) {
                                            Icon(
                                                imageVector = Icons.Rounded.Bookmark,
                                                contentDescription = "Bookmarked",
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier
                                                    .padding(end = 4.dp)
                                                    .size(16.dp),
                                            )
                                        }
                                        IconButton(
                                            onClick = { onItemMoreClick(item) },
                                            modifier = Modifier.size(34.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.MoreVert,
                                                contentDescription = "More options",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DateGroupHeaderRow(
    label: String,
    childPaths: List<String>,
    selectedPaths: Set<String>,
    isSelectionMode: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val selectedInGroup = remember(childPaths, selectedPaths) {
        childPaths.count { it in selectedPaths }
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = "$label  (${childPaths.size})",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
        )
        if (isSelectionMode) {
            val icon = when {
                selectedInGroup == 0 -> Icons.Rounded.RadioButtonUnchecked
                selectedInGroup == childPaths.size -> Icons.Rounded.CheckCircle
                else -> Icons.Rounded.RemoveCircleOutline
            }
            IconButton(onClick = onToggle, modifier = Modifier.size(30.dp)) {
                Icon(
                    imageVector = icon,
                    contentDescription = "Select group",
                    tint = if (selectedInGroup > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ExplorerGridTile(
    item: DocumentItem,
    selected: Boolean,
    isSelectionMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMoreClick: () -> Unit,
) {
    val visual = remember(item.path, item.mimeType) { DocumentVisuals.forDocument(item) }
    val showThumb = remember(item.path, item.mimeType) { DocumentVisuals.supportsVisualThumbnail(item) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        shape = RoundedCornerShape(20.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f) else MaterialTheme.colorScheme.surfaceContainer,
        border = if (selected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
    ) {
        Column(modifier = Modifier.padding(8.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.1f),
            ) {
                if (showThumb) {
                    CoilFileThumbnail(
                        filePath = item.path,
                        fallbackIcon = visual.icon,
                        fallbackTint = visual.accent,
                        sizePx = 220,
                        cornerRadius = 14.dp,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(14.dp))
                            .background(visual.accent.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = visual.icon,
                            contentDescription = null,
                            tint = visual.accent,
                            modifier = Modifier.size(32.dp),
                        )
                    }
                }

                if (isSelectionMode) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(
                                if (selected) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.45f)
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (selected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(4.dp)
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.72f))
                            .clickable(onClick = onMoreClick),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = "Options",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = item.name,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = if (item.isDirectory) "${item.childCount} items" else FormatUtils.formatFileSize(item.sizeBytes),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun FileDetailsBottomSheet(
    state: ExplorerUiState,
    item: DocumentItem,
    onComputeHashes: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        SelectionContainer {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )

                val infoRows = listOf(
                    "Location" to item.parentPath,
                    "Type" to if (item.isDirectory) "Folder" else item.mimeType,
                    "Category" to item.category.displayName,
                    "Size" to if (item.isDirectory) "${item.childCount} item(s)" else FormatUtils.formatFileSize(item.sizeBytes),
                    "Modified" to FormatUtils.formatDate(item.lastModifiedMillis),
                    "Permissions" to FormatUtils.formatPermissions(item.canRead, item.canWrite, item.canExecute),
                )

                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    infoRows.forEachIndexed { idx, (k, v) ->
                        GraphiumSegmentedRow(
                            title = k,
                            subtitle = v,
                            index = idx,
                            count = infoRows.size,
                        )
                    }
                }

                state.inspectedApk?.let { apk ->
                    GraphiumSectionHeader(title = "APK INSPECTOR", modifier = Modifier.padding(horizontal = 0.dp))
                    val apkRows = listOf(
                        "Package" to apk.packageName,
                        "Version" to "${apk.versionName} (${apk.versionCode})",
                        "SDK" to "min ${apk.minSdk} / target ${apk.targetSdk}",
                        "DEX & Native" to "${apk.dexCount} DEX • ${apk.nativeLibs.ifEmpty { listOf("None") }.joinToString()}",
                        "Signature SHA-256" to apk.signatureSha256,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        apkRows.forEachIndexed { idx, (k, v) ->
                            GraphiumSegmentedRow(
                                title = k,
                                subtitle = v,
                                index = idx,
                                count = apkRows.size,
                            )
                        }
                    }
                }

                if (!item.isDirectory) {
                    if (state.inspectedHashes != null) {
                        GraphiumSectionHeader(title = "CRYPTOGRAPHIC CHECKSUMS", modifier = Modifier.padding(horizontal = 0.dp))
                        val h = state.inspectedHashes!!
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text("SHA-256", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                Text(h.sha256, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                                Text("SHA-1", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                Text(h.sha1, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                                Text("MD5", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                Text(h.md5, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                            }
                        }
                    } else {
                        FilledTonalButton(
                            onClick = onComputeHashes,
                            enabled = !state.isHashing,
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (state.isHashing) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(10.dp))
                                Text("Computing MD5 / SHA-1 / SHA-256...")
                            } else {
                                Icon(Icons.Rounded.Fingerprint, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Compute SHA-256 / SHA-1 / MD5")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SingleTextInputDialog(
    title: String,
    hint: String,
    initial: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember(initial) { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(28.dp),
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text(hint) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmed = text.trim()
                    if (trimmed.isNotEmpty()) onConfirm(trimmed)
                },
                shape = RoundedCornerShape(50),
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun BatchRenameDialog(
    count: Int,
    onDismiss: () -> Unit,
    onConfirm: (BatchRenameSpec) -> Unit,
) {
    var prefix by remember { mutableStateOf("") }
    var suffix by remember { mutableStateOf("") }
    var find by remember { mutableStateOf("") }
    var replace by remember { mutableStateOf("") }
    var appendSeq by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(28.dp),
        title = { Text("Batch Rename ($count items)", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = prefix,
                    onValueChange = { prefix = it },
                    label = { Text("Prefix") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                )
                OutlinedTextField(
                    value = suffix,
                    onValueChange = { suffix = it },
                    label = { Text("Suffix") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                )
                OutlinedTextField(
                    value = find,
                    onValueChange = { find = it },
                    label = { Text("Find text") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                )
                OutlinedTextField(
                    value = replace,
                    onValueChange = { replace = it },
                    label = { Text("Replace with") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Append sequence (_1, _2...)", style = MaterialTheme.typography.bodyMedium)
                    GraphiumExpressiveSwitch(checked = appendSeq, onCheckedChange = { appendSeq = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirm(
                        BatchRenameSpec(
                            prefix = prefix,
                            suffix = suffix,
                            findText = find,
                            replaceText = replace,
                            appendSequence = appendSeq,
                            startIndex = 1,
                        )
                    )
                },
                shape = RoundedCornerShape(50),
            ) {
                Text("Rename All")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

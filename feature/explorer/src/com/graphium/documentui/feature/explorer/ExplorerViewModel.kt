package com.graphium.documentui.feature.explorer

import android.content.Context
import android.content.Intent
import android.os.Parcelable
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.graphium.documentui.core.data.di.GraphiumContainer
import com.graphium.documentui.core.data.operations.OverwritePolicy
import com.graphium.documentui.core.model.ApkMetadata
import com.graphium.documentui.core.model.BatchRenameSpec
import com.graphium.documentui.core.model.ClipboardOperation
import com.graphium.documentui.core.model.ClipboardState
import com.graphium.documentui.core.model.DocumentItem
import com.graphium.documentui.core.model.FileCategory
import com.graphium.documentui.core.model.FileHashes
import com.graphium.documentui.core.model.GroupMode
import com.graphium.documentui.core.model.SortDirection
import com.graphium.documentui.core.model.SortField
import com.graphium.documentui.core.model.StorageVolumeInfo
import com.graphium.documentui.core.model.TransferTask
import com.graphium.documentui.core.model.UserPreferences
import com.graphium.documentui.core.model.ViewMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

data class CategoryFolderPage(
    val folderPath: String?, // null represents "All"
    val label: String,
    val items: List<DocumentItem>
) {
    val count: Int get() = items.size
}

data class ExplorerUiState(
    val currentPath: String = "",
    val activeRootPath: String = "",
    val activeRootLabel: String = "Internal Storage",
    val activeCategory: FileCategory? = null,
    val isFavoritesMode: Boolean = false,
    val categoryPages: List<CategoryFolderPage> = emptyList(),
    val selectedCategoryFolderPath: String? = null,
    val volumes: List<StorageVolumeInfo> = emptyList(),
    val items: List<DocumentItem> = emptyList(),
    val selectedPaths: Set<String> = emptySet(),
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val statusMessage: String? = null,
    val inspectedItem: DocumentItem? = null,
    val inspectedHashes: FileHashes? = null,
    val inspectedApk: ApkMetadata? = null,
    val isHashing: Boolean = false
) {
    val isSelectionMode: Boolean get() = selectedPaths.isNotEmpty()
}

class ExplorerViewModel(
    private val container: GraphiumContainer,
    initialPath: String?,
    initialCategory: FileCategory?,
    initialFavoritesOnly: Boolean = false
) : ViewModel() {

    private val primaryRoot = container.storageRepository.getPrimaryStorageRoot()

    private val _uiState = MutableStateFlow(
        ExplorerUiState(
            currentPath = initialPath?.takeIf { it.isNotBlank() } ?: primaryRoot,
            activeRootPath = primaryRoot,
            activeCategory = initialCategory,
            isFavoritesMode = initialFavoritesOnly
        )
    )
    val uiState: StateFlow<ExplorerUiState> = _uiState.asStateFlow()

    val preferences: StateFlow<UserPreferences> = container.preferencesRepository.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UserPreferences())

    val clipboard: StateFlow<ClipboardState> = container.fileOperations.clipboard
    val transfers: StateFlow<List<TransferTask>> = container.fileOperations.transfers

    private val savedScrollStates = mutableMapOf<String, Parcelable>()

    fun saveScrollState(key: String, state: Parcelable?) {
        if (state != null) {
            savedScrollStates[key] = state
        }
    }

    fun getScrollState(key: String): Parcelable? = savedScrollStates[key]

    init {
        loadVolumesAndCurrent()
    }

    fun loadVolumesAndCurrent() {
        viewModelScope.launch {
            val volumes = container.storageRepository.getStorageVolumes()
            val current = _uiState.value.currentPath.ifBlank { primaryRoot }
            val matchingVol = volumes.firstOrNull { current.startsWith(it.rootPath) } ?: volumes.firstOrNull()
            _uiState.update {
                it.copy(
                    volumes = volumes,
                    activeRootPath = matchingVol?.rootPath ?: primaryRoot,
                    activeRootLabel = matchingVol?.label ?: "Internal Storage"
                )
            }
            refresh()
        }
    }

    fun navigateToDirectory(path: String, volumeLabel: String? = null) {
        val volumes = _uiState.value.volumes
        val vol = volumes.firstOrNull { path.startsWith(it.rootPath) }
        _uiState.update {
            it.copy(
                currentPath = path,
                activeCategory = null,
                isFavoritesMode = false,
                categoryPages = emptyList(),
                selectedCategoryFolderPath = null,
                activeRootPath = vol?.rootPath ?: it.activeRootPath,
                activeRootLabel = volumeLabel ?: vol?.label ?: it.activeRootLabel,
                items = emptyList(),
                selectedPaths = emptySet(),
                isLoading = true,
                errorMessage = null
            )
        }
        refresh()
    }

    fun navigateUp(): Boolean {
        val state = _uiState.value
        if (state.activeCategory != null || state.isFavoritesMode) return false
        if (state.currentPath == state.activeRootPath || state.currentPath.startsWith("content://")) {
            return false
        }
        val parent = File(state.currentPath).parent ?: return false
        if (!parent.startsWith(state.activeRootPath) && parent != state.activeRootPath) {
            return false
        }
        navigateToDirectory(parent)
        return true
    }

    fun openCategory(category: FileCategory) {
        _uiState.update {
            it.copy(
                activeCategory = category,
                isFavoritesMode = false,
                categoryPages = emptyList(),
                selectedCategoryFolderPath = null,
                selectedPaths = emptySet(),
                errorMessage = null
            )
        }
        refresh()
    }

    fun selectCategoryFolder(folderPath: String?) {
        val state = _uiState.value
        if (state.activeCategory == null) return
        val normalized = folderPath?.trimEnd('/')
        if (state.selectedCategoryFolderPath == normalized && state.items.isNotEmpty()) return
        val matchingPage = state.categoryPages.firstOrNull { it.folderPath == normalized }
            ?: state.categoryPages.firstOrNull()
        _uiState.update {
            it.copy(
                selectedCategoryFolderPath = matchingPage?.folderPath,
                items = matchingPage?.items.orEmpty(),
                selectedPaths = emptySet()
            )
        }
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val prefs = container.preferencesRepository.preferencesFlow.first()
            val state = _uiState.value
            when {
                state.isFavoritesMode -> {
                    val favs = container.storageRepository.favoritesFlow.first()
                    val sorted = sortAndGroupItems(favs, prefs)
                    _uiState.update {
                        it.copy(
                            categoryPages = emptyList(),
                            selectedCategoryFolderPath = null,
                            items = sorted,
                            isLoading = false
                        )
                    }
                }
                state.activeCategory != null -> {
                    val rawItems = container.storageRepository.getFilesByCategory(
                        state.activeCategory,
                        prefs.showHiddenFiles
                    )
                    val pages = buildCategoryFolderPages(rawItems)
                    val validSelected = state.selectedCategoryFolderPath?.takeIf { sel ->
                        pages.any { it.folderPath == sel }
                    }
                    val activePage = pages.firstOrNull { it.folderPath == validSelected } ?: pages.firstOrNull()
                    _uiState.update {
                        it.copy(
                            categoryPages = pages,
                            selectedCategoryFolderPath = activePage?.folderPath,
                            items = activePage?.items.orEmpty(),
                            isLoading = false
                        )
                    }
                }
                else -> {
                    val rawItems = container.storageRepository.listDirectory(state.currentPath, prefs.showHiddenFiles)
                        .getOrElse { err ->
                            _uiState.update {
                                it.copy(isLoading = false, errorMessage = err.message ?: "Unable to read folder")
                            }
                            return@launch
                        }
                    val sorted = sortAndGroupItems(rawItems, prefs)
                    _uiState.update {
                        it.copy(
                            categoryPages = emptyList(),
                            selectedCategoryFolderPath = null,
                            items = sorted,
                            isLoading = false
                        )
                    }
                }
            }
        }
    }

    private fun buildCategoryFolderPages(items: List<DocumentItem>): List<CategoryFolderPage> {
        val sortedAll = sortCategoryByDate(items)
        val grouped = sortedAll.groupBy { it.parentPath.trimEnd('/') }
        val normalizedRoot = primaryRoot.trimEnd('/')
        val baseNames = grouped.keys.associateWith { path ->
            if (path == normalizedRoot || path.isBlank()) {
                "Internal Storage"
            } else {
                File(path).name.ifBlank { path }
            }
        }
        val duplicateNames = baseNames.values.groupingBy { it.lowercase(Locale.ROOT) }.eachCount()
            .filterValues { it > 1 }.keys

        val childPages = grouped.entries.map { (folderPath, folderItems) ->
            val shortName = baseNames[folderPath] ?: folderPath
            val displayLabel = if (shortName.lowercase(Locale.ROOT) in duplicateNames) {
                val parentName = File(folderPath).parentFile?.name
                if (!parentName.isNullOrBlank() && folderPath != normalizedRoot) {
                    "$parentName/$shortName"
                } else {
                    shortName
                }
            } else {
                shortName
            }
            CategoryFolderPage(
                folderPath = folderPath,
                label = displayLabel,
                items = folderItems
            )
        }.sortedWith(
            compareByDescending<CategoryFolderPage> { it.count }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.label }
        )

        return listOf(CategoryFolderPage(folderPath = null, label = "All", items = sortedAll)) + childPages
    }

    private fun sortCategoryByDate(items: List<DocumentItem>): List<DocumentItem> =
        items.sortedWith(
            compareByDescending<DocumentItem> { it.lastModifiedMillis }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        )

    private fun sortAndGroupItems(items: List<DocumentItem>, prefs: UserPreferences): List<DocumentItem> {
        val baseComparator: Comparator<DocumentItem> = when (prefs.sortField) {
            SortField.NAME -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            SortField.DATE -> compareBy { it.lastModifiedMillis }
            SortField.SIZE -> compareBy { it.sizeBytes }
            SortField.TYPE -> compareBy<DocumentItem> { it.extension.lowercase(Locale.ROOT) }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        }
        val directed = if (prefs.sortDirection == SortDirection.DESCENDING) {
            baseComparator.reversed()
        } else {
            baseComparator
        }
        return when (prefs.groupMode) {
            GroupMode.FOLDERS_FIRST -> items.sortedWith(compareByDescending<DocumentItem> { it.isDirectory }.then(directed))
            GroupMode.BY_TYPE -> items.sortedWith(compareBy<DocumentItem> { !it.isDirectory }.thenBy { it.category.ordinal }.then(directed))
            GroupMode.BY_DATE -> items.sortedWith(compareByDescending<DocumentItem> { it.lastModifiedMillis / 86_400_000L }.then(directed))
            GroupMode.NONE -> items.sortedWith(directed)
        }
    }

    fun toggleSelection(path: String) {
        _uiState.update { state ->
            val next = state.selectedPaths.toMutableSet()
            if (!next.add(path)) next.remove(path)
            state.copy(selectedPaths = next)
        }
    }

    fun toggleGroupSelection(paths: Collection<String>) {
        if (paths.isEmpty()) return
        _uiState.update { state ->
            val next = state.selectedPaths.toMutableSet()
            val allSelected = paths.all { it in next }
            if (allSelected) {
                next.removeAll(paths.toSet())
            } else {
                next.addAll(paths)
            }
            state.copy(selectedPaths = next)
        }
    }

    fun selectAll() {
        _uiState.update { state ->
            state.copy(selectedPaths = state.items.map { it.path }.toSet())
        }
    }

    fun clearSelection() {
        _uiState.update { it.copy(selectedPaths = emptySet()) }
    }

    fun toggleViewMode() {
        viewModelScope.launch {
            val next = if (preferences.value.defaultViewMode == ViewMode.LIST) ViewMode.GRID else ViewMode.LIST
            container.preferencesRepository.setViewMode(next)
        }
    }

    fun toggleHiddenFiles() {
        viewModelScope.launch {
            container.preferencesRepository.setShowHiddenFiles(!preferences.value.showHiddenFiles)
            refresh()
        }
    }

    fun updateSort(field: SortField, direction: SortDirection) {
        viewModelScope.launch {
            container.preferencesRepository.setSort(field, direction)
            refresh()
        }
    }

    fun updateGroupMode(mode: GroupMode) {
        viewModelScope.launch {
            container.preferencesRepository.setGroupMode(mode)
            refresh()
        }
    }

    fun mountSafTree(uriString: String) {
        viewModelScope.launch {
            container.preferencesRepository.addSafTreeUri(uriString)
            loadVolumesAndCurrent()
            navigateToDirectory(uriString)
        }
    }

    fun createFolder(name: String) {
        val dir = _uiState.value.currentPath
        viewModelScope.launch {
            container.fileOperations.createFolder(dir, name)
                .onSuccess {
                    emitStatus("Created folder '${it.name}'")
                    refresh()
                }
                .onFailure { emitStatus(it.message ?: "Failed to create folder") }
        }
    }

    fun createFile(name: String) {
        val dir = _uiState.value.currentPath
        viewModelScope.launch {
            container.fileOperations.createFile(dir, name)
                .onSuccess {
                    emitStatus("Created file '${it.name}'")
                    refresh()
                }
                .onFailure { emitStatus(it.message ?: "Failed to create file") }
        }
    }

    fun copySelected(paths: List<String> = _uiState.value.selectedPaths.toList()) {
        if (paths.isEmpty()) return
        container.fileOperations.setClipboard(ClipboardOperation.COPY, paths)
        clearSelection()
        emitStatus("${paths.size} item(s) copied to clipboard")
    }

    fun moveSelected(paths: List<String> = _uiState.value.selectedPaths.toList()) {
        if (paths.isEmpty()) return
        container.fileOperations.setClipboard(ClipboardOperation.MOVE, paths)
        clearSelection()
        emitStatus("${paths.size} item(s) ready to move")
    }

    fun pasteHere(policy: OverwritePolicy = OverwritePolicy.RENAME_AUTO) {
        val dest = _uiState.value.currentPath
        if (dest.startsWith("content://")) {
            emitStatus("Paste into SAF trees is not supported yet")
            return
        }
        viewModelScope.launch {
            container.fileOperations.pasteClipboard(dest, policy)
                .onSuccess { count ->
                    emitStatus("Processed $count item(s)")
                    refresh()
                }
                .onFailure { emitStatus(it.message ?: "Paste failed") }
        }
    }

    fun clearClipboard() {
        container.fileOperations.clearClipboard()
    }

    fun renameItem(path: String, newName: String) {
        viewModelScope.launch {
            container.fileOperations.rename(path, newName)
                .onSuccess {
                    emitStatus("Renamed to '${it.name}'")
                    clearSelection()
                    refresh()
                }
                .onFailure { emitStatus(it.message ?: "Rename failed") }
        }
    }

    fun batchRenameSelected(spec: BatchRenameSpec) {
        val paths = _uiState.value.selectedPaths.toList()
        if (paths.isEmpty()) return
        viewModelScope.launch {
            container.fileOperations.batchRename(paths, spec)
                .onSuccess { count ->
                    emitStatus("Batch renamed $count item(s)")
                    clearSelection()
                    refresh()
                }
                .onFailure { emitStatus(it.message ?: "Batch rename failed") }
        }
    }

    fun moveToTrash(paths: List<String>) {
        viewModelScope.launch {
            container.fileOperations.moveToTrash(paths)
                .onSuccess { count ->
                    emitStatus("Moved $count item(s) to Recycle Bin")
                    clearSelection()
                    refresh()
                }
                .onFailure { emitStatus(it.message ?: "Failed to move to trash") }
        }
    }

    fun deletePermanently(paths: List<String>) {
        viewModelScope.launch {
            container.fileOperations.deletePermanently(paths)
                .onSuccess { count ->
                    emitStatus("Permanently deleted $count item(s)")
                    clearSelection()
                    refresh()
                }
                .onFailure { emitStatus(it.message ?: "Delete failed") }
        }
    }

    fun compressSelected(archiveName: String) {
        val paths = _uiState.value.selectedPaths.toList()
        val dest = _uiState.value.currentPath
        if (paths.isEmpty()) return
        viewModelScope.launch {
            container.fileOperations.compressItems(paths, dest, archiveName)
                .onSuccess {
                    emitStatus("Created ${it.name}")
                    clearSelection()
                    refresh()
                }
                .onFailure { emitStatus(it.message ?: "Compression failed") }
        }
    }

    fun extractArchive(archivePath: String) {
        val dest = File(archivePath).parent ?: _uiState.value.currentPath
        viewModelScope.launch {
            container.fileOperations.extractArchive(archivePath, dest)
                .onSuccess {
                    emitStatus("Extracted to ${it.name}")
                    refresh()
                }
                .onFailure { emitStatus(it.message ?: "Extraction failed") }
        }
    }

    fun toggleFavorite(item: DocumentItem) {
        viewModelScope.launch {
            val isNowFav = container.storageRepository.toggleFavorite(item)
            emitStatus(if (isNowFav) "Added '${item.name}' to Bookmarks" else "Removed from Bookmarks")
            refresh()
        }
    }

    fun addToVault(paths: List<String>) {
        viewModelScope.launch {
            var count = 0
            paths.forEach { path ->
                if (container.vaultManager.importFileToVault(path, deleteOriginal = true).isSuccess) {
                    count++
                }
            }
            emitStatus("Encrypted $count file(s) into Vault")
            clearSelection()
            refresh()
        }
    }

    fun addToLocalShare(paths: List<String>) {
        container.localShareServer.addFiles(paths)
        clearSelection()
        emitStatus("Added ${paths.size} file(s) to Local Wi-Fi Share")
    }

    fun inspectItem(item: DocumentItem) {
        _uiState.update {
            it.copy(inspectedItem = item, inspectedHashes = null, inspectedApk = null, isHashing = false)
        }
        if (!item.isDirectory && item.extension.equals("apk", ignoreCase = true)) {
            viewModelScope.launch {
                val apk = container.apkInspector.inspect(item.path).getOrNull()
                _uiState.update { it.copy(inspectedApk = apk) }
            }
        }
    }

    fun computeInspectedHashes() {
        val item = _uiState.value.inspectedItem ?: return
        if (item.isDirectory) return
        viewModelScope.launch {
            _uiState.update { it.copy(isHashing = true) }
            val hashes = container.fileOperations.computeHashes(item.path).getOrNull()
            _uiState.update { it.copy(inspectedHashes = hashes, isHashing = false) }
        }
    }

    fun dismissInspect() {
        _uiState.update { it.copy(inspectedItem = null, inspectedHashes = null, inspectedApk = null) }
    }

    fun dismissTransfer(taskId: String) {
        container.fileOperations.dismissTransfer(taskId)
    }

    fun shareItems(context: Context, items: List<DocumentItem>) {
        val files = items.filter { !it.isDirectory }.map { File(it.path) }.filter { it.exists() }
        if (files.isEmpty()) {
            emitStatus("Select at least one file to share")
            return
        }
        runCatching {
            val authority = "${context.packageName}.fileprovider"
            val uris = ArrayList(files.map { FileProvider.getUriForFile(context, authority, it) })
            val intent = if (uris.size == 1) {
                Intent(Intent.ACTION_SEND).apply {
                    type = items.first().mimeType
                    putExtra(Intent.EXTRA_STREAM, uris.first())
                }
            } else {
                Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                    type = "*/*"
                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                }
            }
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(Intent.createChooser(intent, "Share via"))
        }.onFailure { emitStatus("Unable to share: ${it.message}") }
    }

    fun openWithExternalApp(context: Context, item: DocumentItem) {
        runCatching {
            val file = File(item.path)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, item.mimeType)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Open ${item.name} with"))
        }.onFailure { emitStatus("No external app found for ${item.name}") }
    }

    fun clearStatus() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    private fun emitStatus(message: String) {
        _uiState.update { it.copy(statusMessage = message) }
    }

    class Factory(
        private val container: GraphiumContainer,
        private val initialPath: String?,
        private val initialCategory: FileCategory?,
        private val initialFavoritesOnly: Boolean = false
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            ExplorerViewModel(container, initialPath, initialCategory, initialFavoritesOnly) as T
    }
}

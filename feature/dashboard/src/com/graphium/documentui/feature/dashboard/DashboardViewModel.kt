package com.graphium.documentui.feature.dashboard

import android.os.Parcelable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.graphium.documentui.core.data.di.GraphiumContainer
import com.graphium.documentui.core.data.indexer.IndexingStatus
import com.graphium.documentui.core.data.indexer.StorageIndexWorker
import com.graphium.documentui.core.data.storage.QuickFolderShortcut
import com.graphium.documentui.core.data.storage.StoragePermissionHelper
import com.graphium.documentui.core.data.storage.StoragePermissionState
import com.graphium.documentui.core.model.DashboardSection
import com.graphium.documentui.core.model.DocumentItem
import com.graphium.documentui.core.model.FileCategory
import com.graphium.documentui.core.model.StorageBreakdown
import com.graphium.documentui.core.model.StorageVolumeInfo
import com.graphium.documentui.core.model.UserPreferences
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class DashboardUiState(
    val permissionState: StoragePermissionState = StoragePermissionState(false, false, true),
    val volumes: List<StorageVolumeInfo> = emptyList(),
    val breakdown: StorageBreakdown = StorageBreakdown(),
    val quickFolders: List<QuickFolderShortcut> = emptyList(),
    val recentFiles: List<DocumentItem> = emptyList(),
    val isLoading: Boolean = false
)

class DashboardViewModel(private val container: GraphiumContainer) : ViewModel() {

    private val _uiState = MutableStateFlow(DashboardUiState())
    val uiState: StateFlow<DashboardUiState> = _uiState.asStateFlow()

    val preferences: StateFlow<UserPreferences> = container.preferencesRepository.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UserPreferences())

    val favorites: StateFlow<List<DocumentItem>> = container.storageRepository.favoritesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val indexingStatus: StateFlow<IndexingStatus> = StorageIndexWorker.status

    val indexedCount: StateFlow<Int> = container.storageRepository.indexedCountFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    var recentScrollState: Parcelable? = null
    var dashboardScrollY: Int = 0

    private var refreshJob: Job? = null

    init {
        refresh(showSpinner = false)
    }

    fun refresh(showSpinner: Boolean = false) {
        if (refreshJob?.isActive == true && !showSpinner) return
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            val perms = StoragePermissionHelper.checkPermissions(container.appContext)
            val current = _uiState.value
            val hasData = current.recentFiles.isNotEmpty() || current.breakdown.totalBytes > 0L
            if (showSpinner || !hasData) {
                _uiState.value = current.copy(permissionState = perms, isLoading = showSpinner)
            } else if (current.permissionState != perms) {
                _uiState.value = current.copy(permissionState = perms)
            }

            val volumes = container.storageRepository.getStorageVolumes()
            val breakdown = container.storageRepository.getStorageBreakdown()
            val quickFolders = container.storageRepository.getQuickFolders()
            val recent = if (perms.hasAnyStorageAccess) {
                container.storageRepository.getFilesByCategory(FileCategory.RECENT, includeHidden = false).take(20)
            } else {
                emptyList()
            }
            _uiState.value = DashboardUiState(
                permissionState = perms,
                volumes = volumes,
                breakdown = breakdown,
                quickFolders = quickFolders,
                recentFiles = recent,
                isLoading = false
            )
        }
    }

    fun triggerIndex() {
        container.triggerBackgroundIndex()
    }

    fun toggleSection(section: DashboardSection) {
        viewModelScope.launch {
            container.preferencesRepository.toggleDashboardSection(section)
        }
    }

    class Factory(private val container: GraphiumContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = DashboardViewModel(container) as T
    }
}

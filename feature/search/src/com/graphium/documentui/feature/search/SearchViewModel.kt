package com.graphium.documentui.feature.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.graphium.documentui.core.data.di.GraphiumContainer
import com.graphium.documentui.core.data.indexer.IndexingStatus
import com.graphium.documentui.core.data.indexer.StorageIndexWorker
import com.graphium.documentui.core.model.DocumentItem
import com.graphium.documentui.core.model.FileCategory
import com.graphium.documentui.core.model.SearchFilter
import com.graphium.documentui.core.model.SortDirection
import com.graphium.documentui.core.model.SortField
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Locale

data class SearchUiState(
    val filter: SearchFilter = SearchFilter(),
    val results: List<DocumentItem> = emptyList(),
    val sortField: SortField = SortField.DATE,
    val sortDirection: SortDirection = SortDirection.DESCENDING,
    val isSearching: Boolean = false,
    val hasSearched: Boolean = false
)

class SearchViewModel(private val container: GraphiumContainer) : ViewModel() {

    private val _uiState = MutableStateFlow(SearchUiState())
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    val recentSearches: StateFlow<List<String>> = container.storageRepository.recentSearchesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val indexedCount: StateFlow<Int> = container.storageRepository.indexedCountFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val indexingStatus: StateFlow<IndexingStatus> = StorageIndexWorker.status

    private var searchJob: Job? = null
    private var rawResults: List<DocumentItem> = emptyList()

    fun updateQuery(query: String) {
        updateFilter(_uiState.value.filter.copy(query = query), debounceMs = 180L)
    }

    fun submitQuery() {
        val q = _uiState.value.filter.query.trim()
        if (q.isNotEmpty()) {
            viewModelScope.launch { container.storageRepository.recordRecentSearch(q) }
        }
        executeSearch(_uiState.value.filter)
    }

    fun selectCategory(category: FileCategory?) {
        val next = if (_uiState.value.filter.category == category) null else category
        updateFilter(_uiState.value.filter.copy(category = next))
    }

    fun selectExtension(extension: String?) {
        val next = if (_uiState.value.filter.extension == extension) null else extension
        updateFilter(_uiState.value.filter.copy(extension = next))
    }

    fun selectMinSize(bytes: Long?) {
        val next = if (_uiState.value.filter.minSizeBytes == bytes) null else bytes
        updateFilter(_uiState.value.filter.copy(minSizeBytes = next))
    }

    fun selectModifiedAfter(millis: Long?) {
        val next = if (_uiState.value.filter.modifiedAfterMillis == millis) null else millis
        updateFilter(_uiState.value.filter.copy(modifiedAfterMillis = next))
    }

    fun toggleContentSearch() {
        val current = _uiState.value.filter
        updateFilter(current.copy(includeContentSearch = !current.includeContentSearch))
    }

    fun toggleHidden() {
        val current = _uiState.value.filter
        updateFilter(current.copy(includeHidden = !current.includeHidden))
    }

    fun updateSort(field: SortField, direction: SortDirection) {
        val sorted = sortItems(rawResults, field, direction)
        _uiState.value = _uiState.value.copy(
            sortField = field,
            sortDirection = direction,
            results = sorted
        )
    }

    fun clearFilters() {
        updateFilter(SearchFilter(query = _uiState.value.filter.query))
    }

    fun deleteRecent(query: String) {
        viewModelScope.launch { container.storageRepository.deleteRecentSearch(query) }
    }

    fun clearRecent() {
        viewModelScope.launch { container.storageRepository.clearRecentSearches() }
    }

    fun triggerReindex() {
        container.triggerBackgroundIndex()
    }

    private fun updateFilter(newFilter: SearchFilter, debounceMs: Long = 0L) {
        _uiState.value = _uiState.value.copy(filter = newFilter)
        searchJob?.cancel()
        val hasCriteria = newFilter.query.isNotBlank() ||
            newFilter.category != null ||
            !newFilter.extension.isNullOrBlank() ||
            newFilter.minSizeBytes != null ||
            newFilter.modifiedAfterMillis != null ||
            !newFilter.folderPath.isNullOrBlank()

        if (!hasCriteria) {
            rawResults = emptyList()
            _uiState.value = _uiState.value.copy(results = emptyList(), isSearching = false, hasSearched = false)
            return
        }
        searchJob = viewModelScope.launch {
            if (debounceMs > 0L) delay(debounceMs)
            executeSearch(newFilter)
        }
    }

    private fun executeSearch(filter: SearchFilter) {
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSearching = true)
            val hits = container.storageRepository.search(filter)
            rawResults = hits
            val current = _uiState.value
            val sorted = sortItems(hits, current.sortField, current.sortDirection)
            _uiState.value = current.copy(
                results = sorted,
                isSearching = false,
                hasSearched = true
            )
        }
    }

    private fun sortItems(
        items: List<DocumentItem>,
        field: SortField,
        direction: SortDirection
    ): List<DocumentItem> {
        val base: Comparator<DocumentItem> = when (field) {
            SortField.NAME -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            SortField.DATE -> compareBy<DocumentItem> { it.lastModifiedMillis }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            SortField.SIZE -> compareBy<DocumentItem> { it.sizeBytes }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            SortField.TYPE -> compareBy<DocumentItem> { it.extension.lowercase(Locale.ROOT) }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        }
        val directed = if (direction == SortDirection.DESCENDING) base.reversed() else base
        return items.sortedWith(directed)
    }

    class Factory(private val container: GraphiumContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = SearchViewModel(container) as T
    }
}

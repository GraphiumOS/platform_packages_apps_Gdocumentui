package com.graphium.documentui.ui.screens

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.graphium.documentui.core.designsystem.GraphiumNavigator
import com.graphium.documentui.core.model.FileCategory
import com.graphium.documentui.core.model.FormatUtils
import com.graphium.documentui.core.model.SortDirection
import com.graphium.documentui.core.model.SortField
import com.graphium.documentui.feature.search.SearchViewModel
import com.graphium.documentui.ui.components.CoilFileThumbnail
import com.graphium.documentui.ui.components.DocumentVisuals
import com.graphium.documentui.ui.components.GraphiumCircularIconButton
import com.graphium.documentui.ui.components.GraphiumEmptyStateCard
import com.graphium.documentui.ui.components.GraphiumFilterPill
import com.graphium.documentui.ui.components.GraphiumSearchInputBar
import com.graphium.documentui.ui.components.GraphiumSectionHeader
import com.graphium.documentui.ui.components.GraphiumSegmentedRow
import com.graphium.documentui.ui.components.GraphiumSubpageTopBar
import com.graphium.documentui.ui.components.GraphiumTopGradientBackdrop

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    viewModel: SearchViewModel,
    navigator: GraphiumNavigator,
) {
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val recentSearches by viewModel.recentSearches.collectAsStateWithLifecycle()
    val indexedCount by viewModel.indexedCount.collectAsStateWithLifecycle()

    var showSortSheet by remember { mutableStateOf(false) }

    val quickExtensions = remember {
        listOf("pdf", "docx", "xlsx", "csv", "apk", "zip", "mp4", "mp3", "kt", "json")
    }

    Box(modifier = Modifier.fillMaxSize()) {
        GraphiumTopGradientBackdrop(height = 200.dp)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            GraphiumSubpageTopBar(
                title = "Search",
                subtitle = "$indexedCount indexed items",
                onBack = {
                    keyboard?.hide()
                    navigator.navigateBack()
                },
                actions = {
                    GraphiumCircularIconButton(
                        icon = Icons.AutoMirrored.Rounded.Sort,
                        contentDescription = "Sort results",
                        onClick = { showSortSheet = true },
                    )
                    GraphiumCircularIconButton(
                        icon = Icons.Rounded.Refresh,
                        contentDescription = "Re-index storage",
                        onClick = {
                            viewModel.triggerReindex()
                            Toast.makeText(context, "Re-indexing storage...", Toast.LENGTH_SHORT).show()
                        },
                    )
                },
            )

            // Search input pill
            GraphiumSearchInputBar(
                query = state.filter.query,
                onQueryChange = { viewModel.updateQuery(it) },
                onSearch = {
                    keyboard?.hide()
                    viewModel.submitQuery()
                },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )

            // Filter Pills row
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    GraphiumFilterPill(
                        label = "Inside text",
                        selected = state.filter.includeContentSearch,
                        onClick = { viewModel.toggleContentSearch() },
                    )
                }
                item {
                    GraphiumFilterPill(
                        label = "PDF",
                        selected = state.filter.extension == "pdf",
                        onClick = { viewModel.selectExtension("pdf") },
                    )
                }
                item {
                    GraphiumFilterPill(
                        label = "> 10 MB",
                        selected = state.filter.minSizeBytes != null,
                        onClick = { viewModel.selectMinSize(10L * 1024L * 1024L) },
                    )
                }
                item {
                    GraphiumFilterPill(
                        label = "Last 7 days",
                        selected = state.filter.modifiedAfterMillis != null,
                        onClick = {
                            viewModel.selectModifiedAfter(System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000)
                        },
                    )
                }
                item {
                    GraphiumFilterPill(
                        label = "Documents",
                        selected = state.filter.category == FileCategory.DOCUMENTS,
                        onClick = { viewModel.selectCategory(FileCategory.DOCUMENTS) },
                    )
                }
                item {
                    GraphiumFilterPill(
                        label = "Images",
                        selected = state.filter.category == FileCategory.IMAGES,
                        onClick = { viewModel.selectCategory(FileCategory.IMAGES) },
                    )
                }
                item {
                    GraphiumFilterPill(
                        label = "Videos",
                        selected = state.filter.category == FileCategory.VIDEOS,
                        onClick = { viewModel.selectCategory(FileCategory.VIDEOS) },
                    )
                }
                item {
                    GraphiumFilterPill(
                        label = "APKs",
                        selected = state.filter.category == FileCategory.APKS,
                        onClick = { viewModel.selectCategory(FileCategory.APKS) },
                    )
                }
                item {
                    GraphiumFilterPill(
                        label = "Hidden",
                        selected = state.filter.includeHidden,
                        onClick = { viewModel.toggleHidden() },
                    )
                }
            }

            if (state.isSearching) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }

            if (!state.hasSearched) {
                // Suggestions & Recent Searches
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    if (recentSearches.isNotEmpty()) {
                        item(key = "recent_searches") {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                GraphiumSectionHeader(
                                    title = "RECENT SEARCHES",
                                    trailing = {
                                        TextButton(onClick = { viewModel.clearRecent() }) {
                                            Text("Clear")
                                        }
                                    },
                                )
                                FlowRow(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    recentSearches.forEach { q ->
                                        GraphiumFilterPill(
                                            label = q,
                                            selected = false,
                                            onClick = {
                                                viewModel.updateQuery(q)
                                                viewModel.submitQuery()
                                            },
                                            onDismiss = { viewModel.deleteRecent(q) },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item(key = "quick_extensions") {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            GraphiumSectionHeader(title = "QUICK FILE FORMATS")
                            FlowRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                quickExtensions.forEach { ext ->
                                    GraphiumFilterPill(
                                        label = ".$ext",
                                        selected = state.filter.extension == ext,
                                        onClick = { viewModel.selectExtension(ext) },
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                // Results header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${state.results.size} matching file(s)",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Surface(
                        onClick = { showSortSheet = true },
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Text(
                            text = "Sort: ${searchSortLabel(state.sortField, state.sortDirection)}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }

                if (state.results.isEmpty() && !state.isSearching) {
                    GraphiumEmptyStateCard(
                        icon = Icons.Rounded.SearchOff,
                        title = "No matching files",
                        subtitle = "Try adjusting your keywords or clearing active filters.",
                        action = {
                            TextButton(onClick = { viewModel.clearFilters() }) {
                                Text("Clear filters")
                            }
                        },
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        itemsIndexed(state.results, key = { _, it -> it.path }) { idx, item ->
                            val visual = remember(item.path, item.mimeType) { DocumentVisuals.forDocument(item) }
                            val showThumb = remember(item.path, item.mimeType) {
                                DocumentVisuals.supportsVisualThumbnail(item)
                            }
                            GraphiumSegmentedRow(
                                title = item.name,
                                subtitle = "${FormatUtils.formatFileSize(item.sizeBytes)} • ${FormatUtils.formatShortDate(item.lastModifiedMillis)}\n${item.parentPath}",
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
                                index = idx,
                                count = state.results.size,
                                onClick = {
                                    keyboard?.hide()
                                    if (item.isDirectory) {
                                        navigator.openDirectory(item.path)
                                    } else {
                                        val siblings = state.results
                                            .filter { !it.isDirectory }
                                            .map { it.path }
                                        navigator.openFile(item, siblings)
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    if (showSortSheet) {
        val sortOptions = remember {
            listOf(
                Triple("Newest first", SortField.DATE, SortDirection.DESCENDING),
                Triple("Oldest first", SortField.DATE, SortDirection.ASCENDING),
                Triple("Name (A → Z)", SortField.NAME, SortDirection.ASCENDING),
                Triple("Name (Z → A)", SortField.NAME, SortDirection.DESCENDING),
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
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Sort search results",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    sortOptions.forEachIndexed { idx, (label, field, dir) ->
                        val isSelected = state.sortField == field && state.sortDirection == dir
                        GraphiumSegmentedRow(
                            title = label,
                            selected = isSelected,
                            trailingContent = if (isSelected) {
                                {
                                    androidx.compose.material3.Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                }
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
            }
        }
    }
}

private fun searchSortLabel(field: SortField, direction: SortDirection): String = when (field) {
    SortField.DATE -> if (direction == SortDirection.DESCENDING) "Newest" else "Oldest"
    SortField.NAME -> if (direction == SortDirection.ASCENDING) "Name A–Z" else "Name Z–A"
    SortField.SIZE -> if (direction == SortDirection.DESCENDING) "Largest" else "Smallest"
    SortField.TYPE -> "Type"
}

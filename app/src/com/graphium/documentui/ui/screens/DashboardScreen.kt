package com.graphium.documentui.ui.screens

import android.os.Environment
import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.graphium.documentui.core.designsystem.GraphiumNavigator
import com.graphium.documentui.core.model.DashboardSection
import com.graphium.documentui.core.model.DocumentItem
import com.graphium.documentui.core.model.FileCategory
import com.graphium.documentui.core.model.FormatUtils
import com.graphium.documentui.core.model.StorageBreakdown
import com.graphium.documentui.core.model.StorageVolumeInfo
import com.graphium.documentui.feature.dashboard.DashboardViewModel
import com.graphium.documentui.ui.components.CoilFileThumbnail
import com.graphium.documentui.ui.components.DocumentVisuals
import com.graphium.documentui.ui.components.GraphiumBrandPill
import com.graphium.documentui.ui.components.GraphiumCircularIconButton
import com.graphium.documentui.ui.components.GraphiumSearchPillButton
import com.graphium.documentui.ui.components.GraphiumSectionHeader
import com.graphium.documentui.ui.components.GraphiumSegmentedRow
import com.graphium.documentui.ui.components.GraphiumSwitchRow
import com.graphium.documentui.ui.components.GraphiumTonalIconBadge
import com.graphium.documentui.ui.components.GraphiumTone
import com.graphium.documentui.ui.components.GraphiumTopGradientBackdrop
import com.graphium.documentui.ui.theme.graphiumPageTitleStyle

@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel,
    navigator: GraphiumNavigator,
    listState: LazyListState = rememberLazyListState(),
    recentRowState: LazyListState = rememberLazyListState(),
    bottomInsetPadding: PaddingValues = PaddingValues(bottom = 96.dp),
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val favorites by viewModel.favorites.collectAsStateWithLifecycle()
    val indexingStatus by viewModel.indexingStatus.collectAsStateWithLifecycle()
    val indexedCount by viewModel.indexedCount.collectAsStateWithLifecycle()

    var showMoreMenu by remember { mutableStateOf(false) }
    var showCustomizeSheet by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.refresh(showSpinner = false)
    }

    val enabledSections = prefs.enabledDashboardSections
    val primaryRoot = remember(state.volumes) {
        state.volumes.firstOrNull { it.isPrimary }?.rootPath
            ?: Environment.getExternalStorageDirectory().absolutePath
    }

    Box(modifier = Modifier.fillMaxSize()) {
        GraphiumTopGradientBackdrop()

        PullToRefreshBox(
            isRefreshing = state.isLoading,
            onRefresh = { viewModel.refresh(showSpinner = true) },
            modifier = Modifier.fillMaxSize(),
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding(),
                contentPadding = PaddingValues(
                    top = 12.dp,
                    bottom = bottomInsetPadding.calculateBottomPadding() + 16.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                // Header
                item(key = "header") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            GraphiumBrandPill(
                                label = if (indexingStatus.isIndexing) {
                                    "Graphium • Indexing ${indexingStatus.scannedFiles}"
                                } else {
                                    "Graphium"
                                }
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                GraphiumCircularIconButton(
                                    icon = Icons.Rounded.Settings,
                                    contentDescription = "Settings",
                                    onClick = { navigator.openSettings() },
                                )
                                Box {
                                    GraphiumCircularIconButton(
                                        icon = Icons.Rounded.MoreVert,
                                        contentDescription = "More",
                                        onClick = { showMoreMenu = true },
                                    )
                                    DropdownMenu(
                                        expanded = showMoreMenu,
                                        onDismissRequest = { showMoreMenu = false },
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text("Customize Dashboard") },
                                            leadingIcon = { Icon(Icons.Rounded.Tune, null) },
                                            onClick = {
                                                showMoreMenu = false
                                                showCustomizeSheet = true
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Rebuild Search Index") },
                                            leadingIcon = { Icon(Icons.Rounded.Refresh, null) },
                                            onClick = {
                                                showMoreMenu = false
                                                viewModel.triggerIndex()
                                                Toast.makeText(
                                                    context,
                                                    "Indexing storage in background...",
                                                    Toast.LENGTH_SHORT,
                                                ).show()
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Settings") },
                                            leadingIcon = { Icon(Icons.Rounded.Settings, null) },
                                            onClick = {
                                                showMoreMenu = false
                                                navigator.openSettings()
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            Text(
                                text = "Files",
                                style = graphiumPageTitleStyle(),
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                            if (indexedCount > 0) {
                                Text(
                                    text = "$indexedCount indexed",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(bottom = 4.dp),
                                )
                            }
                        }

                        GraphiumSearchPillButton(
                            placeholder = "Search files, documents & text...",
                            onClick = { navigator.openSearch() },
                        )
                    }
                }

                // All-files permission banner
                if (!state.permissionState.hasAllFilesAccess) {
                    item(key = "permission_banner") {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            shape = RoundedCornerShape(24.dp),
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                GraphiumTonalIconBadge(
                                    icon = Icons.Rounded.Security,
                                    tone = GraphiumTone.ERROR,
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Storage access required",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                    )
                                    Text(
                                        text = "Grant All-Files access to browse, organize, and inspect every folder.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f),
                                    )
                                }
                                Button(
                                    onClick = { navigator.requestAllFilesPermission() },
                                    shape = RoundedCornerShape(50),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                ) {
                                    Text("Allow")
                                }
                            }
                        }
                    }
                }

                // Hero Internal Storage Card + External Volumes
                item(key = "storage_hero") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        StorageHeroCard(
                            breakdown = state.breakdown,
                            onClick = { navigator.openDirectory(primaryRoot) },
                        )
                        val extraVolumes = state.volumes.filter { !it.isPrimary }
                        if (extraVolumes.isNotEmpty()) {
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                items(extraVolumes, key = { it.id }) { vol ->
                                    ExtraVolumeChipCard(
                                        volume = vol,
                                        onClick = { navigator.openDirectory(vol.rootPath) },
                                    )
                                }
                            }
                        }
                    }
                }

                // Recent Files Horizontal Strip
                if (DashboardSection.RECENT in enabledSections && state.recentFiles.isNotEmpty()) {
                    item(key = "recent_files") {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            GraphiumSectionHeader(
                                title = "RECENT FILES",
                                trailing = {
                                    Surface(
                                        onClick = { navigator.openCategory(FileCategory.RECENT) },
                                        shape = RoundedCornerShape(50),
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    ) {
                                        Text(
                                            text = "See all",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                        )
                                    }
                                },
                            )
                            LazyRow(
                                state = recentRowState,
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                items(state.recentFiles, key = { it.path }) { doc ->
                                    RecentFileCard(
                                        item = doc,
                                        onClick = {
                                            val siblings = state.recentFiles
                                                .filter { !it.isDirectory }
                                                .map { it.path }
                                            navigator.openFile(doc, siblings)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }

                // Smart Categories Grid (3 columns)
                if (DashboardSection.CATEGORIES in enabledSections) {
                    item(key = "categories") {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            GraphiumSectionHeader(title = "SMART CATEGORIES")
                            val categories = FileCategory.entries
                            val rows = remember(categories) { categories.chunked(3) }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                rows.forEach { rowCats ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        rowCats.forEach { cat ->
                                            val count = state.breakdown.countByCategory[cat] ?: 0
                                            CategoryExpressiveTile(
                                                category = cat,
                                                count = count,
                                                onClick = {
                                                    if (cat == FileCategory.DUPLICATES) {
                                                        navigator.openCleaner()
                                                    } else {
                                                        navigator.openCategory(cat)
                                                    }
                                                },
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                        repeat(3 - rowCats.size) {
                                            Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Bookmarks / Favourites
                if (DashboardSection.FAVORITES in enabledSections && favorites.isNotEmpty()) {
                    item(key = "favorites") {
                        val previewFavs = favorites.take(6)
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            GraphiumSectionHeader(
                                title = "BOOKMARKS",
                                trailing = {
                                    Surface(
                                        onClick = { navigator.openFavorites() },
                                        shape = RoundedCornerShape(50),
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    ) {
                                        Text(
                                            text = "${favorites.size} saved",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                        )
                                    }
                                },
                            )
                            Column(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                previewFavs.forEachIndexed { idx, fav ->
                                    val visual = DocumentVisuals.forDocument(fav)
                                    GraphiumSegmentedRow(
                                        title = fav.name,
                                        subtitle = fav.parentPath,
                                        icon = visual.icon,
                                        customIconTint = visual.accent,
                                        showChevron = true,
                                        index = idx,
                                        count = previewFavs.size,
                                        onClick = {
                                            if (fav.isDirectory) navigator.openDirectory(fav.path)
                                            else navigator.openFile(fav)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }

                // Quick Access & Power Tools (2-column grid)
                if (DashboardSection.TOOLS in enabledSections) {
                    item(key = "quick_tools") {
                        val toolEntries = remember(favorites.size, primaryRoot) {
                            listOf(
                                QuickToolEntry(
                                    title = "Internal Storage",
                                    subtitle = "Browse folders",
                                    icon = Icons.Rounded.FolderOpen,
                                    tone = GraphiumTone.PRIMARY,
                                    onClick = { navigator.openDirectory(primaryRoot) },
                                ),
                                QuickToolEntry(
                                    title = "Bookmarks",
                                    subtitle = if (favorites.size == 1) "1 saved" else "${favorites.size} saved",
                                    icon = Icons.Rounded.Bookmark,
                                    tone = GraphiumTone.SECONDARY,
                                    onClick = { navigator.openFavorites() },
                                ),
                                QuickToolEntry(
                                    title = "Storage Cleaner",
                                    subtitle = "Duplicates & junk",
                                    icon = Icons.Rounded.CleaningServices,
                                    tone = GraphiumTone.TERTIARY,
                                    onClick = { navigator.openCleaner() },
                                ),
                                QuickToolEntry(
                                    title = "Encrypted Vault",
                                    subtitle = "AES-256 private",
                                    icon = Icons.Rounded.Lock,
                                    tone = GraphiumTone.PRIMARY,
                                    onClick = { navigator.openVault() },
                                ),
                                QuickToolEntry(
                                    title = "Local Wi-Fi Share",
                                    subtitle = "Offline LAN share",
                                    icon = Icons.Rounded.WifiTethering,
                                    tone = GraphiumTone.SECONDARY,
                                    onClick = { navigator.openLocalShare() },
                                ),
                                QuickToolEntry(
                                    title = "Recycle Bin",
                                    subtitle = "Trashed items",
                                    icon = Icons.Rounded.DeleteOutline,
                                    tone = GraphiumTone.ERROR,
                                    onClick = { navigator.openTrash() },
                                ),
                            )
                        }
                        val toolRows = remember(toolEntries) { toolEntries.chunked(2) }
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            GraphiumSectionHeader(title = "QUICK ACCESS")
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                toolRows.forEach { rowItems ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        rowItems.forEach { entry ->
                                            QuickAccessTile(
                                                entry = entry,
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                        repeat(2 - rowItems.size) {
                                            Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCustomizeSheet) {
        ModalBottomSheet(
            onDismissRequest = { showCustomizeSheet = false },
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Customize Dashboard",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Choose which sections appear on your Files home screen.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    DashboardSection.entries.forEachIndexed { idx, section ->
                        GraphiumSwitchRow(
                            title = section.title,
                            icon = Icons.Rounded.Tune,
                            tone = GraphiumTone.PRIMARY,
                            checked = section in enabledSections,
                            onCheckedChange = { viewModel.toggleSection(section) },
                            index = idx,
                            count = DashboardSection.entries.size,
                        )
                    }
                }
            }
        }
    }
}

private data class QuickToolEntry(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val tone: GraphiumTone,
    val onClick: () -> Unit,
)

@Composable
private fun StorageHeroCard(
    breakdown: StorageBreakdown,
    onClick: () -> Unit,
) {
    val fraction by animateFloatAsState(
        targetValue = breakdown.usedFraction.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 650),
        label = "storageFraction",
    )
    val pct = if (breakdown.totalBytes > 0L) {
        ((breakdown.usedBytes.toDouble() / breakdown.totalBytes.toDouble()) * 100.0)
            .toInt()
            .coerceIn(if (breakdown.usedBytes > 0L) 1 else 0, 100)
    } else 0

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(26.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                GraphiumTonalIconBadge(
                    icon = Icons.Rounded.Storage,
                    tone = GraphiumTone.PRIMARY,
                    size = 48.dp,
                    iconSize = 24.dp,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Internal Storage",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = if (breakdown.totalBytes > 0L) {
                            "${FormatUtils.formatFileSize(breakdown.usedBytes)} of ${FormatUtils.formatFileSize(breakdown.totalBytes)} used"
                        } else {
                            "Tap to browse internal storage"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (breakdown.totalBytes > 0L) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Text(
                            text = "$pct%",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                        )
                    }
                }
            }

            // Segmented category usage bar
            val segColors = remember {
                listOf(
                    FileCategory.IMAGES to Color(0xFF10B981),
                    FileCategory.VIDEOS to Color(0xFFEF4444),
                    FileCategory.DOCUMENTS to Color(0xFF3B82F6),
                    FileCategory.AUDIO to Color(0xFFA855F7),
                    FileCategory.APKS to Color(0xFF22C55E),
                    FileCategory.ARCHIVES to Color(0xFFF59E0B),
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(RoundedCornerShape(50))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            ) {
                val total = breakdown.totalBytes.coerceAtLeast(1L).toFloat()
                val usedSum = breakdown.bytesByCategory.values.sum()
                if (usedSum > 0L && breakdown.totalBytes > 0L) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        var accounted = 0f
                        segColors.forEach { (cat, color) ->
                            val bytes = breakdown.bytesByCategory[cat] ?: 0L
                            val weight = (bytes / total).coerceIn(0f, 1f - accounted)
                            if (weight > 0.008f) {
                                Box(
                                    modifier = Modifier
                                        .weight(weight)
                                        .fillMaxSize()
                                        .background(color),
                                )
                                accounted += weight
                            }
                        }
                        val otherWeight = (fraction - accounted).coerceAtLeast(0f)
                        if (otherWeight > 0.005f) {
                            Box(
                                modifier = Modifier
                                    .weight(otherWeight)
                                    .fillMaxSize()
                                    .background(MaterialTheme.colorScheme.primary),
                            )
                        }
                        val freeWeight = (1f - (accounted + otherWeight)).coerceAtLeast(0.001f)
                        Spacer(modifier = Modifier.weight(freeWeight))
                    }
                } else if (fraction > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(fraction)
                            .fillMaxSize()
                            .clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.primary),
                    )
                }
            }

            if (breakdown.freeBytes > 0L) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${FormatUtils.formatFileSize(breakdown.freeBytes)} available",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Browse root ›",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun ExtraVolumeChipCard(
    volume: StorageVolumeInfo,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            GraphiumTonalIconBadge(
                icon = Icons.Rounded.FolderOpen,
                tone = GraphiumTone.SECONDARY,
                size = 34.dp,
                iconSize = 18.dp,
            )
            Column {
                Text(
                    text = volume.label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                if (volume.totalBytes > 0L) {
                    Text(
                        text = "${FormatUtils.formatFileSize(volume.freeBytes)} free",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun RecentFileCard(
    item: DocumentItem,
    onClick: () -> Unit,
) {
    val visual = remember(item.path, item.mimeType) { DocumentVisuals.forDocument(item) }
    val showThumb = remember(item.path, item.mimeType) { DocumentVisuals.supportsVisualThumbnail(item) }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.width(148.dp),
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            if (showThumb) {
                CoilFileThumbnail(
                    filePath = item.path,
                    fallbackIcon = visual.icon,
                    fallbackTint = visual.accent,
                    sizePx = 280,
                    cornerRadius = 15.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(94.dp),
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(94.dp)
                        .clip(RoundedCornerShape(15.dp))
                        .background(visual.accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = visual.icon,
                        contentDescription = null,
                        tint = visual.accent,
                        modifier = Modifier.size(34.dp),
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = item.name,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "${FormatUtils.formatFileSize(item.sizeBytes)} • ${FormatUtils.formatShortDate(item.lastModifiedMillis)}",
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun CategoryExpressiveTile(
    category: FileCategory,
    count: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val visual = remember(category) { DocumentVisuals.forCategory(category) }
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            GraphiumTonalIconBadge(
                icon = visual.icon,
                customTint = visual.accent,
                size = 42.dp,
                iconSize = 21.dp,
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = category.displayName,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = if (count > 0) "$count files" else "Browse",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun QuickAccessTile(
    entry: QuickToolEntry,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = entry.onClick,
        modifier = modifier,
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            GraphiumTonalIconBadge(
                icon = entry.icon,
                tone = entry.tone,
                size = 40.dp,
                iconSize = 20.dp,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = entry.title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = entry.subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

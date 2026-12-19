package com.graphium.documentui.ui.screens

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DashboardCustomize
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.ManageSearch
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.graphium.documentui.core.data.di.graphiumContainer
import com.graphium.documentui.core.data.storage.StoragePermissionHelper
import com.graphium.documentui.core.designsystem.GraphiumNavigator
import com.graphium.documentui.core.model.DashboardSection
import com.graphium.documentui.core.model.ThemeMode
import com.graphium.documentui.core.model.UserPreferences
import com.graphium.documentui.ui.components.GraphiumFilterPill
import com.graphium.documentui.ui.components.GraphiumSectionHeader
import com.graphium.documentui.ui.components.GraphiumSegmentedRow
import com.graphium.documentui.ui.components.GraphiumSubpageTopBar
import com.graphium.documentui.ui.components.GraphiumSwitchRow
import com.graphium.documentui.ui.components.GraphiumTone
import com.graphium.documentui.ui.components.GraphiumTopGradientBackdrop
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    navigator: GraphiumNavigator,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val container = remember(context) { context.graphiumContainer() }
    val prefsRepo = container.preferencesRepository
    val scope = rememberCoroutineScope()

    val prefs by prefsRepo.preferencesFlow.collectAsStateWithLifecycle(initialValue = UserPreferences())
    var permState by remember { mutableStateOf(StoragePermissionHelper.checkPermissions(context)) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                permState = StoragePermissionHelper.checkPermissions(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val safTreePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
        scope.launch {
            prefsRepo.addSafTreeUri(uri.toString())
            Toast.makeText(context, "Mounted SAF folder!", Toast.LENGTH_SHORT).show()
        }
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
                title = "Settings",
                subtitle = "Graphium Files preferences",
                onBack = { navigator.navigateBack() },
            )

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                // Appearance
                item(key = "appearance") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        GraphiumSectionHeader(title = "APPEARANCE")
                        Column(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Surface(
                                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp, bottomStart = 6.dp, bottomEnd = 6.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(
                                        text = "Theme Mode",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        ThemeMode.entries.forEach { mode ->
                                            GraphiumFilterPill(
                                                label = mode.label,
                                                selected = prefs.themeMode == mode,
                                                onClick = {
                                                    scope.launch { prefsRepo.setThemeMode(mode) }
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                            GraphiumSwitchRow(
                                title = "Dynamic Wallpaper Color",
                                subtitle = "Use Material You colors from your wallpaper (off uses Graphium Sky)",
                                icon = Icons.Rounded.Palette,
                                tone = GraphiumTone.PRIMARY,
                                checked = prefs.dynamicColor,
                                onCheckedChange = { enabled ->
                                    scope.launch { prefsRepo.setDynamicColor(enabled) }
                                },
                                index = 1,
                                count = 2,
                            )
                        }
                    }
                }

                // Browsing & Indexing
                item(key = "browsing") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        GraphiumSectionHeader(title = "BROWSING & SEARCH")
                        Column(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            GraphiumSwitchRow(
                                title = "Show Hidden Files",
                                subtitle = "Display dotfiles and hidden directories",
                                icon = Icons.Rounded.Visibility,
                                tone = GraphiumTone.SECONDARY,
                                checked = prefs.showHiddenFiles,
                                onCheckedChange = { show ->
                                    scope.launch { prefsRepo.setShowHiddenFiles(show) }
                                },
                                index = 0,
                                count = 3,
                            )
                            GraphiumSwitchRow(
                                title = "Full-Text Content Indexing",
                                subtitle = "Index text and code files for instant inside-document search",
                                icon = Icons.Rounded.ManageSearch,
                                tone = GraphiumTone.TERTIARY,
                                checked = prefs.contentIndexingEnabled,
                                onCheckedChange = { enabled ->
                                    scope.launch { prefsRepo.setContentIndexingEnabled(enabled) }
                                },
                                index = 1,
                                count = 3,
                            )
                            GraphiumSegmentedRow(
                                title = "Rebuild Search Index Now",
                                subtitle = "Scan internal storage in the background",
                                icon = Icons.Rounded.Refresh,
                                tone = GraphiumTone.PRIMARY,
                                showChevron = true,
                                index = 2,
                                count = 3,
                                onClick = {
                                    container.triggerBackgroundIndex()
                                    Toast.makeText(context, "Background storage indexing started", Toast.LENGTH_SHORT).show()
                                },
                            )
                        }
                    }
                }

                // Dashboard Sections
                item(key = "dashboard_sections") {
                    val sections = DashboardSection.entries
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        GraphiumSectionHeader(title = "HOME DASHBOARD SECTIONS")
                        Column(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            sections.forEachIndexed { idx, section ->
                                GraphiumSwitchRow(
                                    title = section.title,
                                    icon = Icons.Rounded.DashboardCustomize,
                                    tone = GraphiumTone.PRIMARY,
                                    checked = section in prefs.enabledDashboardSections,
                                    onCheckedChange = {
                                        scope.launch { prefsRepo.toggleDashboardSection(section) }
                                    },
                                    index = idx,
                                    count = sections.size,
                                )
                            }
                        }
                    }
                }

                // Security & Storage Permissions
                item(key = "security_storage") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        GraphiumSectionHeader(title = "SECURITY & STORAGE")
                        Column(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            GraphiumSwitchRow(
                                title = "Biometric Vault Unlock",
                                subtitle = "Allow fingerprint or face unlock for Encrypted Vault",
                                icon = Icons.Rounded.Fingerprint,
                                tone = GraphiumTone.PRIMARY,
                                checked = prefs.vaultBiometricEnabled,
                                onCheckedChange = { enabled ->
                                    scope.launch { prefsRepo.setVaultBiometric(enabled) }
                                },
                                index = 0,
                                count = 3,
                            )
                            GraphiumSegmentedRow(
                                title = "Storage Permissions",
                                subtitle = "All-Files: ${if (permState.hasAllFilesAccess) "Granted" else "Not granted"}  •  Media: ${if (permState.hasMediaAccess) "Granted" else "Not granted"}",
                                icon = Icons.Rounded.Security,
                                tone = if (permState.hasAllFilesAccess) GraphiumTone.TERTIARY else GraphiumTone.ERROR,
                                index = 1,
                                count = 3,
                                onClick = { navigator.requestAllFilesPermission() },
                                trailingContent = {
                                    FilledTonalButton(
                                        onClick = { navigator.requestAllFilesPermission() },
                                        shape = RoundedCornerShape(50),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    ) {
                                        Text(if (permState.hasAllFilesAccess) "Manage" else "Grant")
                                    }
                                },
                            )
                            GraphiumSegmentedRow(
                                title = "Mount External Folder (SAF)",
                                subtitle = "Attach SD card, USB drive, or document provider tree",
                                icon = Icons.Rounded.CreateNewFolder,
                                tone = GraphiumTone.SECONDARY,
                                showChevron = true,
                                index = 2,
                                count = 3,
                                onClick = { safTreePicker.launch(null) },
                            )
                        }
                    }
                }
            }
        }
    }
}

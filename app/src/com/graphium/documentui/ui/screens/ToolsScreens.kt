package com.graphium.documentui.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Environment
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DataObject
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.EnhancedEncryption
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Transform
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.graphium.documentui.core.data.di.graphiumContainer
import com.graphium.documentui.core.data.tools.TargetImageFormat
import com.graphium.documentui.core.designsystem.GraphiumNavigator
import com.graphium.documentui.core.model.CleanupRecommendation
import com.graphium.documentui.core.model.DocumentItem
import com.graphium.documentui.core.model.DuplicateGroup
import com.graphium.documentui.core.model.FormatUtils
import com.graphium.documentui.core.model.VaultItem
import com.graphium.documentui.ui.components.GraphiumBrandPill
import com.graphium.documentui.ui.components.GraphiumCircularIconButton
import com.graphium.documentui.ui.components.GraphiumEmptyStateCard
import com.graphium.documentui.ui.components.GraphiumFilterPill
import com.graphium.documentui.ui.components.GraphiumSectionHeader
import com.graphium.documentui.ui.components.GraphiumSegmentedRow
import com.graphium.documentui.ui.components.GraphiumSubpageTopBar
import com.graphium.documentui.ui.components.GraphiumTonalIconBadge
import com.graphium.documentui.ui.components.GraphiumTone
import com.graphium.documentui.ui.components.GraphiumTopGradientBackdrop
import com.graphium.documentui.ui.theme.graphiumPageTitleStyle
import com.graphium.documentui.ui.util.ComposeUriStagingHelper
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File

// ============================================================================
// 1. TOOLS HUB SCREEN (Root Tab)
// ============================================================================

@Composable
fun ToolsHubScreen(
    navigator: GraphiumNavigator,
    listState: LazyListState = rememberLazyListState(),
    bottomInsetPadding: PaddingValues = PaddingValues(bottom = 96.dp),
) {
    Box(modifier = Modifier.fillMaxSize()) {
        GraphiumTopGradientBackdrop()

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
            item(key = "tools_header") {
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
                        GraphiumBrandPill(label = "Graphium Suite")
                        GraphiumCircularIconButton(
                            icon = Icons.Rounded.Settings,
                            contentDescription = "Settings",
                            onClick = { navigator.openSettings() },
                        )
                    }
                    Text(
                        text = "Tools",
                        style = graphiumPageTitleStyle(),
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = "Offline-first utilities for cleaning, encryption, conversion, and local Wi-Fi transfer.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item(key = "storage_security") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    GraphiumSectionHeader(title = "STORAGE & PRIVACY")
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        GraphiumSegmentedRow(
                            title = "Storage Cleaner",
                            subtitle = "Detect duplicates, large files & reclaimable space",
                            icon = Icons.Rounded.CleaningServices,
                            tone = GraphiumTone.TERTIARY,
                            showChevron = true,
                            index = 0,
                            count = 3,
                            onClick = { navigator.openCleaner() },
                        )
                        GraphiumSegmentedRow(
                            title = "Encrypted Vault",
                            subtitle = "Hardware-backed AES-256-GCM locker with PIN & biometrics",
                            icon = Icons.Rounded.EnhancedEncryption,
                            tone = GraphiumTone.PRIMARY,
                            showChevron = true,
                            index = 1,
                            count = 3,
                            onClick = { navigator.openVault() },
                        )
                        GraphiumSegmentedRow(
                            title = "Recycle Bin",
                            subtitle = "Restore recently deleted items or empty permanently",
                            icon = Icons.Rounded.DeleteOutline,
                            tone = GraphiumTone.ERROR,
                            showChevron = true,
                            index = 2,
                            count = 3,
                            onClick = { navigator.openTrash() },
                        )
                    }
                }
            }

            item(key = "productivity") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    GraphiumSectionHeader(title = "PRODUCTIVITY & SHARING")
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        GraphiumSegmentedRow(
                            title = "Batch Converter",
                            subtitle = "Convert images (JPEG/PNG/WebP), export PDFs & CSV → JSON",
                            icon = Icons.Rounded.Transform,
                            tone = GraphiumTone.SECONDARY,
                            showChevron = true,
                            index = 0,
                            count = 3,
                            onClick = { navigator.openBatchConverter() },
                        )
                        GraphiumSegmentedRow(
                            title = "Local Wi-Fi Share",
                            subtitle = "Host a private LAN HTTP file server with zero internet",
                            icon = Icons.Rounded.WifiTethering,
                            tone = GraphiumTone.PRIMARY,
                            showChevron = true,
                            index = 1,
                            count = 3,
                            onClick = { navigator.openLocalShare() },
                        )
                        GraphiumSegmentedRow(
                            title = "Preferences & Storage",
                            subtitle = "Theme, AMOLED mode, indexing & SAF folder mounts",
                            icon = Icons.Rounded.Settings,
                            tone = GraphiumTone.TERTIARY,
                            showChevron = true,
                            index = 2,
                            count = 3,
                            onClick = { navigator.openSettings() },
                        )
                    }
                }
            }
        }
    }
}

// ============================================================================
// 2. STORAGE ANALYZER & CLEANER SCREEN
// ============================================================================

@Composable
fun StorageAnalyzerScreen(
    navigator: GraphiumNavigator,
) {
    val context = LocalContext.current
    val container = remember(context) { context.graphiumContainer() }
    val scope = rememberCoroutineScope()

    var selectedTab by remember { mutableIntStateOf(0) }
    var isScanning by remember { mutableStateOf(true) }
    var recommendations by remember { mutableStateOf<List<CleanupRecommendation>>(emptyList()) }
    var duplicates by remember { mutableStateOf<List<DuplicateGroup>>(emptyList()) }
    var largeFiles by remember { mutableStateOf<List<DocumentItem>>(emptyList()) }

    var pendingCleanRec by remember { mutableStateOf<CleanupRecommendation?>(null) }
    var pendingDupGroup by remember { mutableStateOf<DuplicateGroup?>(null) }

    fun runScan() {
        scope.launch {
            isScanning = true
            recommendations = container.storageAnalyzer.generateCleanupRecommendations()
            duplicates = container.storageAnalyzer.findDuplicateFiles()
            largeFiles = container.storageAnalyzer.findLargeFiles()
            isScanning = false
        }
    }

    LaunchedEffect(Unit) { runScan() }

    val summaryText = when {
        isScanning -> "Analyzing storage, duplicates & large files..."
        selectedTab == 0 -> "${recommendations.size} cleanup tip(s) • ${FormatUtils.formatFileSize(recommendations.sumOf { it.reclaimableBytes })} reclaimable"
        selectedTab == 1 -> "${duplicates.size} duplicate group(s) • ${FormatUtils.formatFileSize(duplicates.sumOf { it.reclaimableBytes })} wasted"
        else -> "${largeFiles.size} large file(s) • ${FormatUtils.formatFileSize(largeFiles.sumOf { it.sizeBytes })}"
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
                title = "Storage Cleaner",
                subtitle = "Analyze & reclaim device space",
                onBack = { navigator.navigateBack() },
                actions = {
                    GraphiumCircularIconButton(
                        icon = Icons.Rounded.Refresh,
                        contentDescription = "Rescan",
                        onClick = { if (!isScanning) runScan() },
                    )
                },
            )

            // Summary Banner Card
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = summaryText,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (isScanning) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GraphiumFilterPill(
                            label = "Tips (${recommendations.size})",
                            selected = selectedTab == 0,
                            onClick = { selectedTab = 0 },
                        )
                        GraphiumFilterPill(
                            label = "Duplicates (${duplicates.size})",
                            selected = selectedTab == 1,
                            onClick = { selectedTab = 1 },
                        )
                        GraphiumFilterPill(
                            label = "Large (${largeFiles.size})",
                            selected = selectedTab == 2,
                            onClick = { selectedTab = 2 },
                        )
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                when (selectedTab) {
                    0 -> {
                        if (!isScanning && recommendations.isEmpty()) {
                            item {
                                GraphiumEmptyStateCard(
                                    icon = Icons.Rounded.CleaningServices,
                                    title = "Storage looks spotless",
                                    subtitle = "No immediate cleanup recommendations right now.",
                                )
                            }
                        } else {
                            itemsIndexed(recommendations, key = { _, r -> r.id }) { idx, rec ->
                                GraphiumSegmentedRow(
                                    title = rec.title,
                                    subtitle = "${rec.subtitle} (${FormatUtils.formatFileSize(rec.reclaimableBytes)})",
                                    icon = Icons.Rounded.CleaningServices,
                                    tone = GraphiumTone.TERTIARY,
                                    index = idx,
                                    count = recommendations.size,
                                    trailingContent = {
                                        FilledTonalButton(
                                            onClick = { pendingCleanRec = rec },
                                            shape = RoundedCornerShape(50),
                                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                        ) {
                                            Text(if (rec.id == "trash_bin") "Empty" else "Clean")
                                        }
                                    },
                                )
                            }
                        }
                    }
                    1 -> {
                        if (!isScanning && duplicates.isEmpty()) {
                            item {
                                GraphiumEmptyStateCard(
                                    icon = Icons.Rounded.AutoFixHigh,
                                    title = "No duplicate files",
                                    subtitle = "All indexed files have unique SHA-256 content hashes.",
                                )
                            }
                        } else {
                            itemsIndexed(duplicates, key = { _, g -> g.sha256 }) { idx, group ->
                                val keeper = group.files.first()
                                GraphiumSegmentedRow(
                                    title = "${keeper.name} (${group.files.size} copies)",
                                    subtitle = "Each ${FormatUtils.formatFileSize(group.sizeBytes)} • SHA-256 ${group.sha256.take(12)}…",
                                    icon = Icons.Rounded.ContentCopy,
                                    tone = GraphiumTone.SECONDARY,
                                    index = idx,
                                    count = duplicates.size,
                                    onClick = { navigator.openFile(keeper) },
                                    trailingContent = {
                                        FilledTonalButton(
                                            onClick = { pendingDupGroup = group },
                                            shape = RoundedCornerShape(50),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                        ) {
                                            Text("Keep 1")
                                        }
                                    },
                                )
                            }
                        }
                    }
                    else -> {
                        if (!isScanning && largeFiles.isEmpty()) {
                            item {
                                GraphiumEmptyStateCard(
                                    icon = Icons.Rounded.CleaningServices,
                                    title = "No large files found",
                                    subtitle = "You have no oversized files flagged by the analyzer.",
                                )
                            }
                        } else {
                            itemsIndexed(largeFiles, key = { _, f -> f.path }) { idx, file ->
                                GraphiumSegmentedRow(
                                    title = file.name,
                                    subtitle = "${FormatUtils.formatFileSize(file.sizeBytes)} • ${file.parentPath}",
                                    icon = Icons.Rounded.Description,
                                    tone = GraphiumTone.PRIMARY,
                                    index = idx,
                                    count = largeFiles.size,
                                    onClick = { navigator.openFile(file) },
                                    trailingContent = {
                                        FilledTonalButton(
                                            onClick = {
                                                scope.launch {
                                                    container.fileOperations.moveToTrash(listOf(file.path))
                                                        .onSuccess {
                                                            Toast.makeText(context, "Moved to Trash", Toast.LENGTH_SHORT).show()
                                                            runScan()
                                                        }
                                                }
                                            },
                                            shape = RoundedCornerShape(50),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                        ) {
                                            Text("Trash")
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    pendingCleanRec?.let { rec ->
        AlertDialog(
            onDismissRequest = { pendingCleanRec = null },
            shape = RoundedCornerShape(28.dp),
            title = { Text(rec.title, fontWeight = FontWeight.Bold) },
            text = { Text("Proceed to clean ${rec.subtitle}?") },
            confirmButton = {
                Button(
                    onClick = {
                        pendingCleanRec = null
                        scope.launch {
                            val result = when (rec.id) {
                                "trash_bin" -> container.fileOperations.emptyTrash()
                                "empty_folders" -> container.fileOperations.deletePermanently(rec.filePaths)
                                else -> container.fileOperations.moveToTrash(rec.filePaths)
                            }
                            result.onSuccess { count ->
                                Toast.makeText(context, "Cleaned $count item(s)", Toast.LENGTH_SHORT).show()
                                runScan()
                            }.onFailure { err ->
                                Toast.makeText(context, err.message ?: "Cleanup failed", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    shape = RoundedCornerShape(50),
                ) {
                    Text("Clean")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingCleanRec = null }) { Text("Cancel") }
            },
        )
    }

    pendingDupGroup?.let { group ->
        val keeper = group.files.first()
        val extras = group.files.drop(1)
        AlertDialog(
            onDismissRequest = { pendingDupGroup = null },
            shape = RoundedCornerShape(28.dp),
            title = { Text("Remove ${extras.size} duplicate(s)?", fontWeight = FontWeight.Bold) },
            text = {
                Text("Keeps oldest copy (${keeper.path}) and moves ${extras.size} duplicate(s) to Recycle Bin.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDupGroup = null
                        scope.launch {
                            container.fileOperations.moveToTrash(extras.map { it.path })
                                .onSuccess {
                                    Toast.makeText(context, "Moved $it duplicate(s) to Trash", Toast.LENGTH_SHORT).show()
                                    runScan()
                                }
                                .onFailure { Toast.makeText(context, it.message, Toast.LENGTH_SHORT).show() }
                        }
                    },
                    shape = RoundedCornerShape(50),
                ) {
                    Text("Move to Trash")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDupGroup = null }) { Text("Cancel") }
            },
        )
    }
}

// ============================================================================
// 3. ENCRYPTED VAULT SCREEN (AES-256-GCM + PIN + BiometricPrompt)
// ============================================================================

@Composable
fun VaultScreen(
    navigator: GraphiumNavigator,
) {
    val context = LocalContext.current
    val container = remember(context) { context.graphiumContainer() }
    val scope = rememberCoroutineScope()

    val vaultItems by container.vaultManager.vaultItems.collectAsStateWithLifecycle(initialValue = emptyList())
    var isUnlocked by remember { mutableStateOf(false) }
    var hasPin by remember { mutableStateOf(false) }
    var canUseBiometric by remember { mutableStateOf(false) }
    var pinInput by remember { mutableStateOf("") }
    var selectedVaultItem by remember { mutableStateOf<VaultItem?>(null) }

    LaunchedEffect(Unit) {
        hasPin = container.vaultManager.hasPinConfigured()
        val prefs = container.preferencesRepository.preferencesFlow.first()
        val bioAvailable = BiometricManager.from(context).canAuthenticate(
            BiometricManager.Authenticators.BIOMETRIC_WEAK
        ) == BiometricManager.BIOMETRIC_SUCCESS
        canUseBiometric = hasPin && prefs.vaultBiometricEnabled && bioAvailable
    }

    val pickFileToEncrypt = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val staged = ComposeUriStagingHelper.stageUriToCache(context, uri, "vault_import")
            if (staged == null) {
                Toast.makeText(context, "Unable to read selected file", Toast.LENGTH_SHORT).show()
                return@launch
            }
            container.vaultManager.importFileToVault(staged.absolutePath, deleteOriginal = true)
                .onSuccess { Toast.makeText(context, "Encrypted ${it.displayName} into Vault", Toast.LENGTH_SHORT).show() }
                .onFailure { Toast.makeText(context, it.message ?: "Encryption failed", Toast.LENGTH_LONG).show() }
        }
    }

    fun launchBiometric() {
        val activity = context as? FragmentActivity ?: return
        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    isUnlocked = true
                }
            },
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock GraphiumOS Vault")
            .setSubtitle("Authenticate to access AES-256 encrypted files")
            .setNegativeButtonText("Use PIN")
            .build()
        prompt.authenticate(info)
    }

    fun openVaultItem(item: VaultItem) {
        scope.launch {
            container.vaultManager.decryptToTempFile(item)
                .onSuccess { decrypted -> navigator.openFilePath(decrypted.absolutePath) }
                .onFailure { Toast.makeText(context, it.message, Toast.LENGTH_SHORT).show() }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        GraphiumTopGradientBackdrop(height = 220.dp)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            GraphiumSubpageTopBar(
                title = "Encrypted Vault",
                subtitle = if (isUnlocked) "${vaultItems.size} encrypted file(s) • AES-256-GCM" else "Hardware-backed Android Keystore",
                onBack = { navigator.navigateBack() },
                actions = {
                    if (isUnlocked) {
                        FilledTonalButton(
                            onClick = {
                                container.vaultManager.clearPreviewCache()
                                isUnlocked = false
                            },
                            shape = RoundedCornerShape(50),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        ) {
                            Icon(Icons.Rounded.Lock, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Lock")
                        }
                    }
                },
            )

            if (!isUnlocked) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(20.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        shape = RoundedCornerShape(28.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            GraphiumTonalIconBadge(
                                icon = if (hasPin) Icons.Rounded.Lock else Icons.Rounded.EnhancedEncryption,
                                tone = GraphiumTone.PRIMARY,
                                size = 60.dp,
                                iconSize = 30.dp,
                            )
                            Text(
                                text = if (hasPin) "Unlock Encrypted Vault" else "Create Vault PIN",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = if (hasPin) {
                                    "Enter your PIN to decrypt and manage private files."
                                } else {
                                    "Set a PIN of at least 4 digits to protect your AES-256 vault."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedTextField(
                                value = pinInput,
                                onValueChange = { pinInput = it.filter { ch -> ch.isDigit() } },
                                label = { Text("Vault PIN") },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                                shape = RoundedCornerShape(18.dp),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Button(
                                onClick = {
                                    val pin = pinInput.trim()
                                    if (pin.length < 4) {
                                        Toast.makeText(context, "Enter at least 4 digits", Toast.LENGTH_SHORT).show()
                                        return@Button
                                    }
                                    scope.launch {
                                        if (!hasPin) {
                                            container.vaultManager.setupPin(pin)
                                                .onSuccess {
                                                    hasPin = true
                                                    isUnlocked = true
                                                    pinInput = ""
                                                    Toast.makeText(context, "Vault PIN configured", Toast.LENGTH_SHORT).show()
                                                }
                                                .onFailure { Toast.makeText(context, it.message, Toast.LENGTH_SHORT).show() }
                                        } else {
                                            if (container.vaultManager.verifyPin(pin)) {
                                                isUnlocked = true
                                                pinInput = ""
                                            } else {
                                                Toast.makeText(context, "Incorrect Vault PIN", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Rounded.LockOpen, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(if (hasPin) "Unlock Vault" else "Set PIN & Open Vault")
                            }
                            if (canUseBiometric) {
                                FilledTonalButton(
                                    onClick = { launchBiometric() },
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Icon(Icons.Rounded.Fingerprint, null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Unlock with Biometrics")
                                }
                            }
                        }
                    }
                }
            } else {
                if (vaultItems.isEmpty()) {
                    GraphiumEmptyStateCard(
                        icon = Icons.Rounded.EnhancedEncryption,
                        title = "Your Vault is empty",
                        subtitle = "Tap + to encrypt and store sensitive documents inside app-private storage.",
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        itemsIndexed(vaultItems, key = { _, it -> it.id }) { idx, item ->
                            GraphiumSegmentedRow(
                                title = item.displayName,
                                subtitle = "${FormatUtils.formatFileSize(item.sizeBytes)} • AES-256-GCM",
                                icon = Icons.Rounded.Lock,
                                tone = GraphiumTone.PRIMARY,
                                index = idx,
                                count = vaultItems.size,
                                onClick = { openVaultItem(item) },
                                trailingContent = {
                                    IconButton(onClick = { selectedVaultItem = item }) {
                                        Icon(Icons.Rounded.MoreVert, contentDescription = "Options")
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }

        if (isUnlocked) {
            FloatingActionButton(
                onClick = { pickFileToEncrypt.launch(arrayOf("*/*")) },
                shape = RoundedCornerShape(22.dp),
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = 20.dp, bottom = 20.dp),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Import file to vault")
            }
        }
    }

    selectedVaultItem?.let { item ->
        ModalBottomSheet(
            onDismissRequest = { selectedVaultItem = null },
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
                    text = item.displayName,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    GraphiumSegmentedRow(
                        title = "Open Decrypted Preview",
                        icon = Icons.Rounded.Visibility,
                        tone = GraphiumTone.PRIMARY,
                        index = 0,
                        count = 3,
                        onClick = {
                            selectedVaultItem = null
                            openVaultItem(item)
                        },
                    )
                    GraphiumSegmentedRow(
                        title = "Export to Downloads/VaultExport",
                        icon = Icons.Rounded.Download,
                        tone = GraphiumTone.TERTIARY,
                        index = 1,
                        count = 3,
                        onClick = {
                            selectedVaultItem = null
                            scope.launch {
                                val destDir = File(
                                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                                    "VaultExport",
                                )
                                container.vaultManager.exportFromVault(item, destDir, removeFromVault = false)
                                    .onSuccess { Toast.makeText(context, "Exported to ${it.absolutePath}", Toast.LENGTH_LONG).show() }
                                    .onFailure { Toast.makeText(context, it.message, Toast.LENGTH_LONG).show() }
                            }
                        },
                    )
                    GraphiumSegmentedRow(
                        title = "Delete Permanently",
                        icon = Icons.Rounded.DeleteForever,
                        tone = GraphiumTone.ERROR,
                        index = 2,
                        count = 3,
                        onClick = {
                            selectedVaultItem = null
                            scope.launch {
                                container.vaultManager.deleteFromVault(item)
                                    .onSuccess { Toast.makeText(context, "Deleted from Vault", Toast.LENGTH_SHORT).show() }
                            }
                        },
                    )
                }
            }
        }
    }
}

// ============================================================================
// 4. LOCAL WI-FI SHARE SCREEN
// ============================================================================

@Composable
fun LocalShareScreen(
    navigator: GraphiumNavigator,
) {
    val context = LocalContext.current
    val server = remember(context) { context.graphiumContainer().localShareServer }
    val state by server.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val paths = uris.mapNotNull {
                ComposeUriStagingHelper.stageUriToCache(context, it, "lan_share")?.absolutePath
            }
            if (paths.isNotEmpty()) {
                server.addFiles(paths)
                Toast.makeText(context, "Added ${paths.size} file(s) to LAN share", Toast.LENGTH_SHORT).show()
            }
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
                title = "Local Wi-Fi Share",
                subtitle = "Offline HTTP file server on your LAN",
                onBack = { navigator.navigateBack() },
            )

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item(key = "server_card") {
                    Surface(
                        shape = RoundedCornerShape(26.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                GraphiumTonalIconBadge(
                                    icon = Icons.Rounded.WifiTethering,
                                    tone = if (state.isRunning) GraphiumTone.TERTIARY else GraphiumTone.SECONDARY,
                                    size = 48.dp,
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (state.isRunning) "Server Running" else "Server Stopped",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text(
                                        text = if (state.isRunning) {
                                            "${state.servedRequests} request(s) served"
                                        } else {
                                            state.errorMessage ?: "No internet or cloud required"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }

                            if (state.isRunning && state.url.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(modifier = Modifier.padding(14.dp)) {
                                        Text(
                                            text = "Open on any device on the same Wi-Fi:",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            text = state.url,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Button(
                                    onClick = {
                                        if (state.isRunning) server.stop() else server.start()
                                    },
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(
                                        imageVector = if (state.isRunning) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (state.isRunning) "Stop Server" else "Start Server")
                                }
                                FilledTonalButton(
                                    onClick = {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cm.setPrimaryClip(ClipData.newPlainText("GraphiumOS Local Share URL", state.url))
                                        Toast.makeText(context, "Copied ${state.url}", Toast.LENGTH_SHORT).show()
                                    },
                                    enabled = state.isRunning && state.url.isNotBlank(),
                                    shape = RoundedCornerShape(50),
                                ) {
                                    Icon(Icons.Rounded.ContentCopy, null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Copy URL")
                                }
                            }
                        }
                    }
                }

                item(key = "shared_header") {
                    GraphiumSectionHeader(
                        title = "SHARED FILES (${state.sharedFiles.size})",
                        modifier = Modifier.padding(horizontal = 4.dp),
                        trailing = {
                            FilledTonalButton(
                                onClick = { pickFiles.launch(arrayOf("*/*")) },
                                shape = RoundedCornerShape(50),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                            ) {
                                Icon(Icons.Rounded.Add, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Add Files")
                            }
                        },
                    )
                }

                if (state.sharedFiles.isEmpty()) {
                    item(key = "shared_empty") {
                        GraphiumEmptyStateCard(
                            icon = Icons.Rounded.WifiTethering,
                            title = "No files queued",
                            subtitle = "Tap Add Files or select files from Explorer to share them over your Wi-Fi network.",
                        )
                    }
                } else {
                    itemsIndexed(state.sharedFiles, key = { _, f -> f.absolutePath }) { idx, file ->
                        GraphiumSegmentedRow(
                            title = file.name,
                            subtitle = FormatUtils.formatFileSize(file.length()),
                            icon = Icons.Rounded.Description,
                            tone = GraphiumTone.PRIMARY,
                            index = idx,
                            count = state.sharedFiles.size,
                            trailingContent = {
                                TextButton(onClick = { server.removeFile(file.absolutePath) }) {
                                    Text("Remove")
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

// ============================================================================
// 5. BATCH CONVERTER SCREEN
// ============================================================================

private enum class ConvertMode { IMAGES_FORMAT, IMAGES_TO_PDF, TEXT_TO_PDF, CSV_TO_JSON }

@Composable
fun BatchConverterScreen(
    navigator: GraphiumNavigator,
) {
    val context = LocalContext.current
    val container = remember(context) { context.graphiumContainer() }
    val scope = rememberCoroutineScope()

    var selectedFormat by remember { mutableStateOf(TargetImageFormat.WEBP) }
    var pendingMode by remember { mutableStateOf(ConvertMode.IMAGES_FORMAT) }
    var logLines by remember { mutableStateOf(listOf("Ready. Outputs save to Documents/GraphiumConverted.")) }

    fun appendLog(msg: String) {
        logLines = logLines + msg
    }

    fun outputDir(): File {
        val docs = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
        val preferred = File(docs, "GraphiumConverted")
        return if (preferred.exists() || preferred.mkdirs()) {
            preferred
        } else {
            File(context.filesDir, "GraphiumConverted").apply { mkdirs() }
        }
    }

    val pickMultiple = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val outDir = outputDir()
            val staged = uris.mapNotNull { ComposeUriStagingHelper.stageUriToCache(context, it, "convert_in") }
            if (staged.isEmpty()) {
                appendLog("Could not read selected files.")
                return@launch
            }
            when (pendingMode) {
                ConvertMode.IMAGES_FORMAT -> {
                    appendLog("Converting ${staged.size} image(s) to ${selectedFormat.label}...")
                    container.batchConverter.convertImages(staged.map { it.absolutePath }, outDir, selectedFormat)
                        .onSuccess { files ->
                            appendLog("Converted ${files.size} file(s) → ${outDir.absolutePath}")
                            Toast.makeText(context, "Converted ${files.size} image(s)", Toast.LENGTH_SHORT).show()
                        }
                        .onFailure { appendLog("Error: ${it.message}") }
                }
                ConvertMode.IMAGES_TO_PDF -> {
                    val pdfOut = File(outDir, "images_${System.currentTimeMillis()}.pdf")
                    appendLog("Exporting ${staged.size} image(s) to ${pdfOut.name}...")
                    container.batchConverter.imagesToPdf(staged.map { it.absolutePath }, pdfOut)
                        .onSuccess { file ->
                            appendLog("Created PDF → ${file.absolutePath}")
                            Toast.makeText(context, "Saved ${file.name}", Toast.LENGTH_SHORT).show()
                        }
                        .onFailure { appendLog("Error: ${it.message}") }
                }
                else -> Unit
            }
        }
    }

    val pickSingle = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val outDir = outputDir()
            val staged = ComposeUriStagingHelper.stageUriToCache(context, uri, "convert_in")
            if (staged == null) {
                appendLog("Unable to read selected file.")
                return@launch
            }
            when (pendingMode) {
                ConvertMode.TEXT_TO_PDF -> {
                    val pdfOut = File(outDir, "${staged.nameWithoutExtension}.pdf")
                    appendLog("Rendering ${staged.name} to PDF...")
                    container.batchConverter.textFileToPdf(staged, pdfOut)
                        .onSuccess { file ->
                            appendLog("Created PDF → ${file.absolutePath}")
                            Toast.makeText(context, "Saved ${file.name}", Toast.LENGTH_SHORT).show()
                        }
                        .onFailure { appendLog("Error: ${it.message}") }
                }
                ConvertMode.CSV_TO_JSON -> {
                    val jsonOut = File(outDir, "${staged.nameWithoutExtension}.json")
                    appendLog("Converting ${staged.name} to JSON...")
                    container.batchConverter.csvToJson(staged, jsonOut)
                        .onSuccess { file ->
                            appendLog("Created JSON → ${file.absolutePath}")
                            Toast.makeText(context, "Saved ${file.name}", Toast.LENGTH_SHORT).show()
                        }
                        .onFailure { appendLog("Error: ${it.message}") }
                }
                else -> Unit
            }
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
                title = "Batch Converter",
                subtitle = "On-device media & document conversion",
                onBack = { navigator.navigateBack() },
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Image Format Selector
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "Target Image Format",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TargetImageFormat.entries.forEach { fmt ->
                                GraphiumFilterPill(
                                    label = fmt.label,
                                    selected = selectedFormat == fmt,
                                    onClick = { selectedFormat = fmt },
                                )
                            }
                        }
                    }
                }

                // Conversion Actions
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    GraphiumSegmentedRow(
                        title = "Convert Images to ${selectedFormat.label}",
                        subtitle = "Pick one or more images to re-encode",
                        icon = Icons.Rounded.Image,
                        tone = GraphiumTone.PRIMARY,
                        showChevron = true,
                        index = 0,
                        count = 4,
                        onClick = {
                            pendingMode = ConvertMode.IMAGES_FORMAT
                            pickMultiple.launch(arrayOf("image/*"))
                        },
                    )
                    GraphiumSegmentedRow(
                        title = "Combine Images into PDF",
                        subtitle = "Export selected photos as a multi-page A4 PDF",
                        icon = Icons.Rounded.PictureAsPdf,
                        tone = GraphiumTone.ERROR,
                        showChevron = true,
                        index = 1,
                        count = 4,
                        onClick = {
                            pendingMode = ConvertMode.IMAGES_TO_PDF
                            pickMultiple.launch(arrayOf("image/*"))
                        },
                    )
                    GraphiumSegmentedRow(
                        title = "Text / Source Code to PDF",
                        subtitle = "Render plain text or code files as clean PDF pages",
                        icon = Icons.Rounded.Description,
                        tone = GraphiumTone.SECONDARY,
                        showChevron = true,
                        index = 2,
                        count = 4,
                        onClick = {
                            pendingMode = ConvertMode.TEXT_TO_PDF
                            pickSingle.launch(arrayOf("text/*", "*/*"))
                        },
                    )
                    GraphiumSegmentedRow(
                        title = "CSV Spreadsheet to JSON",
                        subtitle = "Convert tabular CSV rows into structured JSON array",
                        icon = Icons.Rounded.DataObject,
                        tone = GraphiumTone.TERTIARY,
                        showChevron = true,
                        index = 3,
                        count = 4,
                        onClick = {
                            pendingMode = ConvertMode.CSV_TO_JSON
                            pickSingle.launch(arrayOf("text/csv", "text/comma-separated-values", "*/*"))
                        },
                    )
                }

                // Activity Log Card
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "ACTIVITY LOG",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        logLines.forEach { line ->
                            Text(
                                text = "• $line",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

// ============================================================================
// 6. RECYCLE BIN (TRASH) SCREEN
// ============================================================================

@Composable
fun TrashScreen(
    navigator: GraphiumNavigator,
) {
    val context = LocalContext.current
    val container = remember(context) { context.graphiumContainer() }
    val scope = rememberCoroutineScope()
    val trashItems by container.fileOperations.trashItems.collectAsStateWithLifecycle(initialValue = emptyList())
    var showEmptyConfirm by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize()) {
        GraphiumTopGradientBackdrop(height = 200.dp)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            GraphiumSubpageTopBar(
                title = "Recycle Bin",
                subtitle = if (trashItems.isEmpty()) "Empty" else "${trashItems.size} trashed item(s)",
                onBack = { navigator.navigateBack() },
                actions = {
                    if (trashItems.isNotEmpty()) {
                        FilledTonalButton(
                            onClick = { showEmptyConfirm = true },
                            shape = RoundedCornerShape(50),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        ) {
                            Icon(Icons.Rounded.DeleteSweep, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Empty")
                        }
                    }
                },
            )

            if (trashItems.isEmpty()) {
                GraphiumEmptyStateCard(
                    icon = Icons.Rounded.DeleteOutline,
                    title = "Recycle Bin is empty",
                    subtitle = "Files you move to trash appear here so you can safely restore them anytime.",
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    itemsIndexed(trashItems, key = { _, it -> it.id }) { idx, item ->
                        GraphiumSegmentedRow(
                            title = item.displayName,
                            subtitle = "${FormatUtils.formatFileSize(item.sizeBytes)} • ${FormatUtils.formatShortDate(item.deletedAtMillis)}\n${item.originalPath}",
                            icon = Icons.Rounded.DeleteOutline,
                            tone = GraphiumTone.ERROR,
                            index = idx,
                            count = trashItems.size,
                            trailingContent = {
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    GraphiumCircularIconButton(
                                        icon = Icons.Rounded.RestoreFromTrash,
                                        contentDescription = "Restore",
                                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                        size = 36.dp,
                                        onClick = {
                                            scope.launch {
                                                container.fileOperations.restoreFromTrash(item)
                                                    .onSuccess {
                                                        Toast.makeText(context, "Restored ${item.displayName}", Toast.LENGTH_SHORT).show()
                                                    }
                                                    .onFailure {
                                                        Toast.makeText(context, it.message ?: "Restore failed", Toast.LENGTH_SHORT).show()
                                                    }
                                            }
                                        },
                                    )
                                    GraphiumCircularIconButton(
                                        icon = Icons.Rounded.DeleteForever,
                                        contentDescription = "Erase permanently",
                                        containerColor = MaterialTheme.colorScheme.errorContainer,
                                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                        size = 36.dp,
                                        onClick = {
                                            scope.launch {
                                                container.fileOperations.deleteTrashItemPermanently(item)
                                                    .onSuccess {
                                                        Toast.makeText(context, "Erased ${item.displayName}", Toast.LENGTH_SHORT).show()
                                                    }
                                            }
                                        },
                                    )
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    if (showEmptyConfirm) {
        AlertDialog(
            onDismissRequest = { showEmptyConfirm = false },
            shape = RoundedCornerShape(28.dp),
            title = { Text("Empty Recycle Bin?", fontWeight = FontWeight.Bold) },
            text = { Text("All trashed files will be permanently erased and cannot be recovered.") },
            confirmButton = {
                Button(
                    onClick = {
                        showEmptyConfirm = false
                        scope.launch {
                            container.fileOperations.emptyTrash()
                                .onSuccess {
                                    Toast.makeText(context, "Removed $it item(s)", Toast.LENGTH_SHORT).show()
                                }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    shape = RoundedCornerShape(50),
                ) {
                    Text("Empty")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEmptyConfirm = false }) { Text("Cancel") }
            },
        )
    }
}

package com.graphium.documentui.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.graphium.documentui.core.data.di.graphiumContainer
import com.graphium.documentui.core.designsystem.GraphiumNavigator
import com.graphium.documentui.core.model.FileCategory
import com.graphium.documentui.core.model.TransferStatus
import com.graphium.documentui.core.model.UserPreferences
import com.graphium.documentui.feature.dashboard.DashboardViewModel
import com.graphium.documentui.feature.explorer.ExplorerViewModel
import com.graphium.documentui.feature.search.SearchViewModel
import com.graphium.documentui.ui.components.GraphiumFloatingNavBar
import com.graphium.documentui.ui.components.RootTab
import com.graphium.documentui.ui.components.TransferProgressBanner
import com.graphium.documentui.ui.screens.BatchConverterScreen
import com.graphium.documentui.ui.screens.DashboardScreen
import com.graphium.documentui.ui.screens.ExplorerScreen
import com.graphium.documentui.ui.screens.LocalShareScreen
import com.graphium.documentui.ui.screens.PickerUiMode
import com.graphium.documentui.ui.screens.SearchScreen
import com.graphium.documentui.ui.screens.SettingsScreen
import com.graphium.documentui.ui.screens.StorageAnalyzerScreen
import com.graphium.documentui.ui.screens.ToolsHubScreen
import com.graphium.documentui.ui.screens.TrashScreen
import com.graphium.documentui.ui.screens.VaultScreen
import com.graphium.documentui.ui.theme.GraphiumDocumentTheme

sealed interface AppScreen {
    data object Root : AppScreen
    data class Explorer(
        val id: Long,
        val initialPath: String? = null,
        val category: FileCategory? = null,
        val favoritesOnly: Boolean = false,
    ) : AppScreen
    data class Search(val id: Long) : AppScreen
    data object Cleaner : AppScreen
    data object Vault : AppScreen
    data object LocalShare : AppScreen
    data object BatchConverter : AppScreen
    data object Trash : AppScreen
    data object Settings : AppScreen
}

private fun AppScreen.stateKey(): String = when (this) {
    AppScreen.Root -> "root"
    is AppScreen.Explorer -> "explorer_$id"
    is AppScreen.Search -> "search_$id"
    AppScreen.Cleaner -> "cleaner"
    AppScreen.Vault -> "vault"
    AppScreen.LocalShare -> "local_share"
    AppScreen.BatchConverter -> "batch_converter"
    AppScreen.Trash -> "trash"
    AppScreen.Settings -> "settings"
}

@Composable
fun GraphiumDocumentApp(
    backStack: List<AppScreen>,
    selectedRootTab: RootTab,
    onSelectRootTab: (RootTab) -> Unit,
    pickerMode: PickerUiMode,
    createDocSuggestedName: String,
    onCurrentDirChanged: (String) -> Unit,
    onCreateDocumentHere: () -> Unit,
    navigator: GraphiumNavigator,
) {
    val context = LocalContext.current
    val container = remember(context) { context.graphiumContainer() }
    val prefs by container.preferencesRepository.preferencesFlow
        .collectAsStateWithLifecycle(initialValue = UserPreferences())
    val transfers by container.fileOperations.transfers.collectAsStateWithLifecycle()
    val activeTransfer = remember(transfers) {
        transfers.firstOrNull { it.status == TransferStatus.RUNNING }
    }

    val dashboardViewModel: DashboardViewModel = viewModel(
        key = "root_dashboard",
        factory = DashboardViewModel.Factory(container),
    )

    val saveableStateHolder = rememberSaveableStateHolder()
    val dashboardListState = rememberLazyListState()
    val dashboardRecentRowState = rememberLazyListState()
    val toolsListState = rememberLazyListState()

    var knownScreenKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    LaunchedEffect(backStack) {
        val activeKeys = backStack.map { it.stateKey() }.toSet()
        val removed = knownScreenKeys - activeKeys
        removed.forEach { key ->
            if (key != "root") {
                saveableStateHolder.removeState(key)
            }
        }
        knownScreenKeys = activeKeys
    }

    val currentScreen = backStack.lastOrNull() ?: AppScreen.Root
    val showBottomNav = pickerMode == PickerUiMode.NONE && currentScreen == AppScreen.Root

    GraphiumDocumentTheme(
        themeMode = prefs.themeMode,
        dynamicColor = prefs.dynamicColor,
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                AnimatedContent(
                    targetState = currentScreen,
                    transitionSpec = {
                        fadeIn(animationSpec = tween(200)) togetherWith fadeOut(animationSpec = tween(160))
                    },
                    label = "screenTransition",
                ) { screen ->
                    saveableStateHolder.SaveableStateProvider(key = screen.stateKey()) {
                        when (screen) {
                            AppScreen.Root -> {
                                AnimatedContent(
                                    targetState = selectedRootTab,
                                    transitionSpec = {
                                        fadeIn(animationSpec = tween(180)) togetherWith fadeOut(animationSpec = tween(140))
                                    },
                                    label = "rootTabTransition",
                                ) { tab ->
                                    when (tab) {
                                        RootTab.HOME -> DashboardScreen(
                                            viewModel = dashboardViewModel,
                                            navigator = navigator,
                                            listState = dashboardListState,
                                            recentRowState = dashboardRecentRowState,
                                            bottomInsetPadding = PaddingValues(bottom = 100.dp),
                                        )
                                        RootTab.TOOLS -> ToolsHubScreen(
                                            navigator = navigator,
                                            listState = toolsListState,
                                            bottomInsetPadding = PaddingValues(bottom = 100.dp),
                                        )
                                    }
                                }
                            }

                            is AppScreen.Explorer -> {
                                val vm: ExplorerViewModel = viewModel(
                                    key = "explorer_${screen.id}",
                                    factory = ExplorerViewModel.Factory(
                                        container = container,
                                        initialPath = screen.initialPath,
                                        initialCategory = screen.category,
                                        initialFavoritesOnly = screen.favoritesOnly,
                                    ),
                                )
                                ExplorerScreen(
                                    viewModel = vm,
                                    navigator = navigator,
                                    pickerMode = pickerMode,
                                    createDocSuggestedName = createDocSuggestedName,
                                    onCurrentDirChanged = onCurrentDirChanged,
                                    onCreateDocumentHere = onCreateDocumentHere,
                                )
                            }

                            is AppScreen.Search -> {
                                val vm: SearchViewModel = viewModel(
                                    key = "search_${screen.id}",
                                    factory = SearchViewModel.Factory(container),
                                )
                                SearchScreen(
                                    viewModel = vm,
                                    navigator = navigator,
                                )
                            }

                            AppScreen.Cleaner -> StorageAnalyzerScreen(navigator = navigator)
                            AppScreen.Vault -> VaultScreen(navigator = navigator)
                            AppScreen.LocalShare -> LocalShareScreen(navigator = navigator)
                            AppScreen.BatchConverter -> BatchConverterScreen(navigator = navigator)
                            AppScreen.Trash -> TrashScreen(navigator = navigator)
                            AppScreen.Settings -> SettingsScreen(navigator = navigator)
                        }
                    }
                }

                // Bottom Overlay: Active Transfer Banner + Floating Pixel Pill Navigation Bar
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .then(if (!showBottomNav) Modifier.navigationBarsPadding().padding(bottom = 12.dp) else Modifier),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    AnimatedVisibility(
                        visible = activeTransfer != null,
                        enter = fadeIn() + slideInVertically { it },
                        exit = fadeOut() + slideOutVertically { it },
                    ) {
                        activeTransfer?.let { task ->
                            TransferProgressBanner(task = task)
                        }
                    }

                    AnimatedVisibility(
                        visible = showBottomNav,
                        enter = fadeIn() + slideInVertically { it },
                        exit = fadeOut() + slideOutVertically { it },
                    ) {
                        GraphiumFloatingNavBar(
                            selectedTab = selectedRootTab,
                            onSelectTab = onSelectRootTab,
                        )
                    }
                }
            }
        }
    }
}

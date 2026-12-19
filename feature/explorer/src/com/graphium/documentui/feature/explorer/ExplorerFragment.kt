package com.graphium.documentui.feature.explorer

import android.content.Intent
import android.os.Bundle
import android.os.Parcelable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import coil3.load
import com.google.android.material.chip.Chip
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.tabs.TabLayoutMediator
import com.graphium.documentui.core.data.di.graphiumContainer
import com.graphium.documentui.core.designsystem.FileVisualHelper
import com.graphium.documentui.core.designsystem.GraphiumNavigator
import com.graphium.documentui.core.designsystem.R as DesignR
import com.graphium.documentui.core.model.BatchRenameSpec
import com.graphium.documentui.core.model.ClipboardOperation
import com.graphium.documentui.core.model.DocumentItem
import com.graphium.documentui.core.model.FileCategory
import com.graphium.documentui.core.model.FileTypeRegistry
import com.graphium.documentui.core.model.FormatUtils
import com.graphium.documentui.core.model.GroupMode
import com.graphium.documentui.core.model.SortDirection
import com.graphium.documentui.core.model.SortField
import com.graphium.documentui.core.model.TransferStatus
import com.graphium.documentui.core.model.ViewMode
import com.graphium.documentui.core.model.ViewerKind
import com.graphium.documentui.feature.explorer.databinding.FragmentExplorerBinding
import com.graphium.documentui.feature.explorer.databinding.ItemDateHeaderBinding
import com.graphium.documentui.feature.explorer.databinding.ItemFileGridBinding
import com.graphium.documentui.feature.explorer.databinding.ItemFileListBinding
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class ExplorerFragment : Fragment() {

    companion object {
        const val ARG_INITIAL_PATH = "arg_initial_path"
        const val ARG_INITIAL_CATEGORY = "arg_initial_category"
        const val ARG_FAVORITES_ONLY = "arg_favorites_only"

        fun newInstance(
            initialPath: String? = null,
            category: FileCategory? = null,
            favoritesOnly: Boolean = false
        ): ExplorerFragment = ExplorerFragment().apply {
            arguments = Bundle().apply {
                initialPath?.let { putString(ARG_INITIAL_PATH, it) }
                category?.let { putString(ARG_INITIAL_CATEGORY, it.name) }
                if (favoritesOnly) putBoolean(ARG_FAVORITES_ONLY, true)
            }
        }
    }

    private var _binding: FragmentExplorerBinding? = null
    private val binding get() = _binding!!

    private val initialPath: String? get() = arguments?.getString(ARG_INITIAL_PATH)
    private val initialCategory: FileCategory?
        get() = arguments?.getString(ARG_INITIAL_CATEGORY)?.let {
            runCatching { FileCategory.valueOf(it) }.getOrNull()
        }
    private val initialFavoritesOnly: Boolean
        get() = arguments?.getBoolean(ARG_FAVORITES_ONLY, false) ?: false

    private val viewModel: ExplorerViewModel by viewModels {
        ExplorerViewModel.Factory(
            requireContext().graphiumContainer(),
            initialPath,
            initialCategory,
            initialFavoritesOnly
        )
    }

    private val navigator: GraphiumNavigator? get() = activity as? GraphiumNavigator
    private lateinit var filesAdapter: ExplorerFilesAdapter
    private lateinit var categoryPagerAdapter: CategoryFolderPagerAdapter
    private var tabLayoutMediator: TabLayoutMediator? = null
    private var pagerCallback: ViewPager2.OnPageChangeCallback? = null
    private var currentViewMode: ViewMode = ViewMode.LIST
    private var lastSelectionMode: Boolean = false
    private var isSyncingPagerPosition: Boolean = false
    private var lastRestoredListKey: String? = null

    private val safTreeLauncher = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                requireContext().contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            viewModel.mountSafTree(uri.toString())
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentExplorerBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // Reset view-scoped tracking flags every time the view is (re)created (e.g. returning from Viewer)
        lastSelectionMode = false
        lastRestoredListKey = null
        currentViewMode = viewModel.preferences.value.defaultViewMode

        val handleItemClick: (DocumentItem, List<DocumentItem>) -> Unit = { item, scopeItems ->
            if (viewModel.uiState.value.isSelectionMode) {
                viewModel.toggleSelection(item.path)
            } else if (item.isDirectory) {
                saveCurrentScrollPositions()
                viewModel.navigateToDirectory(item.path)
            } else {
                saveCurrentScrollPositions()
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
                navigator?.openFile(item, siblingPaths)
            }
        }
        val handleItemLongClick: (DocumentItem) -> Unit = { item ->
            viewModel.toggleSelection(item.path)
        }
        val handleGroupSelectClick: (List<String>) -> Unit = { childPaths ->
            viewModel.toggleGroupSelection(childPaths)
        }
        val handleItemMoreClick: (View, DocumentItem) -> Unit = { anchor, item ->
            showItemMenu(anchor, item)
        }

        filesAdapter = ExplorerFilesAdapter(
            onClick = handleItemClick,
            onLongClick = handleItemLongClick,
            onMoreClick = handleItemMoreClick,
            onGroupSelectClick = handleGroupSelectClick
        )
        applyLayoutManager(binding.filesRecycler, filesAdapter, currentViewMode)
        binding.filesRecycler.adapter = filesAdapter

        categoryPagerAdapter = CategoryFolderPagerAdapter(
            onClick = handleItemClick,
            onLongClick = handleItemLongClick,
            onMoreClick = handleItemMoreClick,
            onGroupSelectClick = handleGroupSelectClick,
            onSaveScrollState = { key, state -> viewModel.saveScrollState(key, state) },
            onGetScrollState = { key -> viewModel.getScrollState(key) }
        )
        binding.categoryPager.adapter = categoryPagerAdapter
        binding.categoryPager.offscreenPageLimit = 1

        tabLayoutMediator = TabLayoutMediator(binding.categoryFolderTabs, binding.categoryPager) { tab, position ->
            val page = categoryPagerAdapter.getPage(position)
            if (page != null) {
                tab.text = "${page.label} (${page.count})"
            }
        }.also { it.attach() }

        pagerCallback = object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                if (isSyncingPagerPosition) return
                val page = categoryPagerAdapter.getPage(position) ?: return
                viewModel.selectCategoryFolder(page.folderPath)
            }

            override fun onPageScrollStateChanged(state: Int) {
                if (_binding != null) {
                    binding.swipeRefresh.isEnabled = state == ViewPager2.SCROLL_STATE_IDLE
                }
            }
        }.also { binding.categoryPager.registerOnPageChangeCallback(it) }

        binding.swipeRefresh.setOnRefreshListener { viewModel.refresh() }
        binding.pasteBtn.setOnClickListener { viewModel.pasteHere() }
        binding.clearClipboardBtn.setOnClickListener { viewModel.clearClipboard() }

        binding.fabCreate.setOnClickListener { anchor ->
            val popup = PopupMenu(requireContext(), anchor)
            popup.menu.add(0, 1, 0, "New Folder")
            popup.menu.add(0, 2, 1, "New File")
            popup.setOnMenuItemClickListener { menuItem ->
                when (menuItem.itemId) {
                    1 -> showInputDialog("Create Folder", "Folder name", "") { viewModel.createFolder(it) }
                    2 -> showInputDialog("Create File", "File name", "notes.txt") { viewModel.createFile(it) }
                }
                true
            }
            popup.show()
        }

        configureNormalToolbar()

        requireActivity().onBackPressedDispatcher.addCallback(
            viewLifecycleOwner,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    when {
                        viewModel.uiState.value.isSelectionMode -> viewModel.clearSelection()
                        viewModel.navigateUp() -> Unit
                        else -> {
                            isEnabled = false
                            requireActivity().onBackPressedDispatcher.onBackPressed()
                        }
                    }
                }
            }
        )

        // Immediately bind cached state before first draw to restore scroll position & active tab seamlessly
        renderUiState(viewModel.uiState.value)
        observeState()
    }

    override fun onPause() {
        saveCurrentScrollPositions()
        super.onPause()
    }

    private fun currentListScrollKey(state: ExplorerUiState): String = when {
        state.isFavoritesMode -> "favorites"
        else -> "dir:${state.currentPath}"
    }

    private fun saveCurrentScrollPositions() {
        val b = _binding ?: return
        val state = viewModel.uiState.value
        if (state.activeCategory != null) {
            categoryPagerAdapter.saveAllScrollStates()
        } else {
            val key = currentListScrollKey(state)
            viewModel.saveScrollState(key, b.filesRecycler.layoutManager?.onSaveInstanceState())
        }
    }

    private fun applyLayoutManager(recycler: RecyclerView, adapter: ExplorerFilesAdapter, mode: ViewMode) {
        recycler.layoutManager = if (mode == ViewMode.GRID) {
            GridLayoutManager(requireContext(), 3).apply {
                spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                    override fun getSpanSize(position: Int): Int =
                        if (adapter.isHeader(position)) 3 else 1
                }
            }
        } else {
            LinearLayoutManager(requireContext())
        }
    }

    private fun configureNormalToolbar() {
        binding.toolbar.menu.clear()
        binding.toolbar.inflateMenu(R.menu.menu_explorer)
        binding.toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_view_mode -> {
                    viewModel.toggleViewMode()
                    true
                }
                R.id.action_sort -> {
                    showSortAndGroupDialog()
                    true
                }
                R.id.action_hidden -> {
                    viewModel.toggleHiddenFiles()
                    true
                }
                else -> false
            }
        }
        binding.toolbar.setNavigationOnClickListener {
            if (!viewModel.navigateUp()) navigator?.navigateBack()
        }
    }

    private fun configureSelectionToolbar() {
        binding.toolbar.menu.clear()
        binding.toolbar.inflateMenu(R.menu.menu_explorer_selection)
        binding.toolbar.setNavigationIcon(DesignR.drawable.ic_back)
        binding.toolbar.setNavigationOnClickListener { viewModel.clearSelection() }
        binding.toolbar.setOnMenuItemClickListener { item ->
            val selected = viewModel.uiState.value.selectedPaths.toList()
            when (item.itemId) {
                R.id.sel_copy -> viewModel.copySelected(selected)
                R.id.sel_move -> viewModel.moveSelected(selected)
                R.id.sel_delete -> showSafeDeleteDialog(selected)
                R.id.sel_select_all -> viewModel.selectAll()
                R.id.sel_rename -> {
                    if (selected.size == 1) {
                        val doc = viewModel.uiState.value.items.firstOrNull { it.path == selected.first() }
                        if (doc != null) {
                            showInputDialog("Rename", "New name", doc.name) { viewModel.renameItem(doc.path, it) }
                        }
                    } else {
                        showBatchRenameDialog(selected.size)
                    }
                }
                R.id.sel_compress -> {
                    showInputDialog("Compress to ZIP", "Archive name", "archive.zip") {
                        viewModel.compressSelected(it)
                    }
                }
                R.id.sel_share -> {
                    val docs = viewModel.uiState.value.items.filter { it.path in selected }
                    viewModel.shareItems(requireContext(), docs)
                }
                R.id.sel_vault -> viewModel.addToVault(selected)
                R.id.sel_local_share -> viewModel.addToLocalShare(selected)
            }
            true
        }
    }

    private fun renderUiState(state: ExplorerUiState) {
        if (_binding == null) return
        binding.swipeRefresh.isRefreshing = state.isLoading

        if (state.isSelectionMode != lastSelectionMode) {
            lastSelectionMode = state.isSelectionMode
            if (state.isSelectionMode) configureSelectionToolbar() else configureNormalToolbar()
        }

        if (state.isSelectionMode) {
            binding.toolbar.title = "${state.selectedPaths.size} selected"
            binding.toolbar.subtitle = null
        } else {
            binding.toolbar.title = when {
                state.isFavoritesMode -> "Favourites"
                state.activeCategory != null -> state.activeCategory.displayName
                else -> {
                    val folderName = File(state.currentPath).name
                    when {
                        folderName == "0" -> "Internal Storage"
                        folderName.isBlank() -> if (state.activeRootLabel == "0") "Internal Storage" else state.activeRootLabel
                        else -> folderName
                    }
                }
            }
            binding.toolbar.subtitle = "${state.items.size} item(s)"
            val showBack = state.isFavoritesMode ||
                state.activeCategory != null ||
                state.currentPath != state.activeRootPath
            if (showBack) {
                binding.toolbar.setNavigationIcon(DesignR.drawable.ic_back)
            } else {
                binding.toolbar.navigationIcon = null
            }
        }

        val isCategoryMode = state.activeCategory != null
        val isDirMode = !isCategoryMode && !state.isFavoritesMode

        binding.volumesScroll.isVisible = isDirMode
        binding.breadcrumbScroll.isVisible = isDirMode && !state.currentPath.startsWith("content://")
        binding.fabCreate.isVisible = isDirMode && !state.currentPath.startsWith("content://")

        val showCategoryPager = isCategoryMode && state.categoryPages.isNotEmpty()
        binding.categoryFolderTabs.isVisible = showCategoryPager
        binding.categoryPager.isVisible = showCategoryPager
        binding.filesRecycler.isVisible = !isCategoryMode

        if (showCategoryPager) {
            categoryPagerAdapter.submitData(
                categoryKey = state.activeCategory.name,
                pages = state.categoryPages,
                selectedPaths = state.selectedPaths,
                viewMode = currentViewMode
            )
            val targetIdx = state.categoryPages
                .indexOfFirst { it.folderPath == state.selectedCategoryFolderPath }
                .coerceAtLeast(0)
            if (binding.categoryPager.currentItem != targetIdx) {
                isSyncingPagerPosition = true
                binding.categoryPager.setCurrentItem(targetIdx, false)
                isSyncingPagerPosition = false
            }
        } else if (!isCategoryMode) {
            // Volumes + SAF chip (Directory mode only)
            if (isDirMode) {
                binding.volumesChipGroup.removeAllViews()
                state.volumes.forEach { vol ->
                    val chip = Chip(requireContext()).apply {
                        text = vol.label
                        isCheckable = true
                        isChecked = state.activeRootPath == vol.rootPath
                        setOnClickListener {
                            saveCurrentScrollPositions()
                            viewModel.navigateToDirectory(vol.rootPath, vol.label)
                        }
                    }
                    binding.volumesChipGroup.addView(chip)
                }
                val mountChip = Chip(requireContext()).apply {
                    text = "+ Mount SAF"
                    setOnClickListener { safTreeLauncher.launch(null) }
                }
                binding.volumesChipGroup.addView(mountChip)
                renderBreadcrumbs(state.activeRootPath, state.currentPath, state.activeRootLabel)
            }

            val groupByDate = viewModel.preferences.value.groupMode == GroupMode.BY_DATE
            filesAdapter.submitState(state.items, state.selectedPaths, currentViewMode, groupByDate)

            val listKey = currentListScrollKey(state)
            if (!state.isLoading && lastRestoredListKey != listKey) {
                lastRestoredListKey = listKey
                val saved = viewModel.getScrollState(listKey)
                if (saved != null) {
                    binding.filesRecycler.layoutManager?.onRestoreInstanceState(saved)
                } else {
                    binding.filesRecycler.scrollToPosition(0)
                }
            }
        }

        val emptyOrError = state.errorMessage ?: if (!state.isLoading && state.items.isEmpty()) {
            when {
                state.isFavoritesMode -> "No favourites yet.\nTap the menu on any file or folder to bookmark it."
                isCategoryMode -> "No files in this category"
                else -> "Folder is empty"
            }
        } else null
        binding.emptyText.isVisible = emptyOrError != null
        binding.emptyText.text = emptyOrError.orEmpty()

        state.statusMessage?.let { msg ->
            Snackbar.make(binding.root, msg, Snackbar.LENGTH_SHORT).show()
            viewModel.clearStatus()
        }

        state.inspectedItem?.let { inspected ->
            if (detailsDialogItemPath != inspected.path) {
                detailsDialogItemPath = inspected.path
                showFileDetailsDialog(inspected)
            }
        } ?: run {
            detailsDialogItemPath = null
        }
    }

    private fun observeState() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.uiState.collect { state ->
                        renderUiState(state)
                    }
                }

                launch {
                    viewModel.preferences.collect { prefs ->
                        if (_binding == null) return@collect
                        val state = viewModel.uiState.value
                        val viewModeChanged = prefs.defaultViewMode != currentViewMode
                        currentViewMode = prefs.defaultViewMode

                        if (state.activeCategory != null) {
                            if (state.categoryPages.isNotEmpty()) {
                                categoryPagerAdapter.submitData(
                                    categoryKey = state.activeCategory.name,
                                    pages = state.categoryPages,
                                    selectedPaths = state.selectedPaths,
                                    viewMode = currentViewMode
                                )
                            }
                        } else {
                            if (viewModeChanged) {
                                saveCurrentScrollPositions()
                                applyLayoutManager(binding.filesRecycler, filesAdapter, currentViewMode)
                                lastRestoredListKey = null
                            }
                            filesAdapter.submitState(
                                state.items,
                                state.selectedPaths,
                                currentViewMode,
                                groupByDate = prefs.groupMode == GroupMode.BY_DATE
                            )
                            val listKey = currentListScrollKey(state)
                            if (!state.isLoading && lastRestoredListKey != listKey) {
                                lastRestoredListKey = listKey
                                viewModel.getScrollState(listKey)?.let { saved ->
                                    binding.filesRecycler.layoutManager?.onRestoreInstanceState(saved)
                                }
                            }
                        }
                    }
                }

                launch {
                    viewModel.clipboard.collect { clip ->
                        if (_binding == null) return@collect
                        val state = viewModel.uiState.value
                        binding.clipboardBar.isVisible = clip.isActive && state.activeCategory == null && !state.isFavoritesMode
                        val verb = if (clip.operation == ClipboardOperation.COPY) "Copy" else "Move"
                        binding.clipboardLabel.text = "$verb ${clip.paths.size} item(s)"
                    }
                }

                launch {
                    viewModel.transfers.collect { list ->
                        if (_binding == null) return@collect
                        val active = list.firstOrNull()
                        binding.transferCard.isVisible = active != null
                        if (active != null) {
                            binding.transferTitle.text = active.title
                            binding.transferSubtitle.text = active.subtitle
                            binding.transferProgress.isVisible = active.status == TransferStatus.RUNNING
                            binding.transferProgress.progress = (active.progress * 100).toInt().coerceIn(0, 100)
                        }
                    }
                }
            }
        }
    }

    private var detailsDialogItemPath: String? = null

    private fun renderBreadcrumbs(rootPath: String, currentPath: String, rootLabel: String) {
        binding.breadcrumbContainer.removeAllViews()
        val relative = currentPath.removePrefix(rootPath).trim('/')
        val segments = if (relative.isEmpty()) emptyList() else relative.split('/')

        fun addCrumb(label: String, target: String, isLast: Boolean) {
            val chip = Chip(requireContext()).apply {
                text = label
                isCheckable = false
                setOnClickListener {
                    saveCurrentScrollPositions()
                    viewModel.navigateToDirectory(target)
                }
            }
            binding.breadcrumbContainer.addView(chip)
            if (!isLast) {
                val sep = TextView(requireContext()).apply {
                    text = " › "
                    textSize = 16f
                }
                binding.breadcrumbContainer.addView(sep)
            }
        }

        val displayRootLabel = if (rootLabel == "0" || File(rootPath).name == "0") "Internal Storage" else rootLabel
        addCrumb(displayRootLabel, rootPath, segments.isEmpty())
        var acc = rootPath.trimEnd('/')
        segments.forEachIndexed { idx, seg ->
            acc = "$acc/$seg"
            val segLabel = if (seg == "0") "Internal Storage" else seg
            addCrumb(segLabel, acc, idx == segments.lastIndex)
        }
        binding.breadcrumbScroll.post {
            _binding?.breadcrumbScroll?.fullScroll(View.FOCUS_RIGHT)
        }
    }

    private fun showItemMenu(anchor: View, item: DocumentItem) {
        val popup = PopupMenu(requireContext(), anchor)
        popup.menu.add(0, 1, 0, "Details & SHA-256")
        popup.menu.add(0, 2, 1, if (item.isFavorite) "Remove Favourite" else "Add to Favourites")
        if (!item.isSafDocument) {
            popup.menu.add(0, 3, 2, "Copy")
            popup.menu.add(0, 4, 3, "Move")
            popup.menu.add(0, 5, 4, "Rename")
            if (!item.isDirectory) {
                popup.menu.add(0, 6, 5, "Share")
                popup.menu.add(0, 7, 6, "Open With External App")
                popup.menu.add(0, 8, 7, "Move to Vault")
                popup.menu.add(0, 10, 8, "Add to LAN Share")
                if (FileTypeRegistry.viewerKindFor(item) == ViewerKind.ARCHIVE) {
                    popup.menu.add(0, 9, 9, "Extract Archive")
                }
            }
            popup.menu.add(0, 11, 10, "Delete")
        }
        popup.setOnMenuItemClickListener { m ->
            when (m.itemId) {
                1 -> viewModel.inspectItem(item)
                2 -> viewModel.toggleFavorite(item)
                3 -> viewModel.copySelected(listOf(item.path))
                4 -> viewModel.moveSelected(listOf(item.path))
                5 -> showInputDialog("Rename", "New name", item.name) { viewModel.renameItem(item.path, it) }
                6 -> viewModel.shareItems(requireContext(), listOf(item))
                7 -> viewModel.openWithExternalApp(requireContext(), item)
                8 -> viewModel.addToVault(listOf(item.path))
                9 -> viewModel.extractArchive(item.path)
                10 -> viewModel.addToLocalShare(listOf(item.path))
                11 -> showSafeDeleteDialog(listOf(item.path))
            }
            true
        }
        popup.show()
    }

    private fun showInputDialog(title: String, hint: String, initial: String, onConfirm: (String) -> Unit) {
        val input = EditText(requireContext()).apply {
            this.hint = hint
            setText(initial)
            setSingleLine(true)
        }
        val pad = (resources.displayMetrics.density * 20).toInt()
        val container = LinearLayout(requireContext()).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(input, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(title)
            .setView(container)
            .setPositiveButton("Confirm") { _, _ ->
                val v = input.text.toString().trim()
                if (v.isNotEmpty()) onConfirm(v)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showBatchRenameDialog(count: Int) {
        val ctx = requireContext()
        val prefix = EditText(ctx).apply { hint = "Prefix" }
        val suffix = EditText(ctx).apply { hint = "Suffix" }
        val find = EditText(ctx).apply { hint = "Find text" }
        val replace = EditText(ctx).apply { hint = "Replace with" }
        val seqCheck = CheckBox(ctx).apply {
            text = "Append sequence (_1, _2...)"
            isChecked = true
        }
        val pad = (resources.displayMetrics.density * 18).toInt()
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
            addView(prefix)
            addView(suffix)
            addView(find)
            addView(replace)
            addView(seqCheck)
        }
        MaterialAlertDialogBuilder(ctx)
            .setTitle("Batch Rename ($count items)")
            .setView(box)
            .setPositiveButton("Rename All") { _, _ ->
                viewModel.batchRenameSelected(
                    BatchRenameSpec(
                        prefix = prefix.text.toString(),
                        suffix = suffix.text.toString(),
                        findText = find.text.toString(),
                        replaceText = replace.text.toString(),
                        appendSequence = seqCheck.isChecked,
                        startIndex = 1
                    )
                )
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showSafeDeleteDialog(paths: List<String>) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Delete ${paths.size} item(s)?")
            .setMessage("Move to Recycle Bin so you can restore later, or permanently erase immediately.")
            .setPositiveButton("Move to Trash") { _, _ -> viewModel.moveToTrash(paths) }
            .setNeutralButton("Erase Forever") { _, _ -> viewModel.deletePermanently(paths) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showSortAndGroupDialog() {
        val prefs = viewModel.preferences.value
        val options = arrayOf(
            "Name (A → Z)", "Name (Z → A)",
            "Newest first", "Oldest first",
            "Largest first", "Smallest first",
            "Type (A → Z)",
            "Group: Folders first", "Group: By type", "Group: By date", "Group: None"
        )
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Sort & Group (${prefs.sortField.label})")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> viewModel.updateSort(SortField.NAME, SortDirection.ASCENDING)
                    1 -> viewModel.updateSort(SortField.NAME, SortDirection.DESCENDING)
                    2 -> viewModel.updateSort(SortField.DATE, SortDirection.DESCENDING)
                    3 -> viewModel.updateSort(SortField.DATE, SortDirection.ASCENDING)
                    4 -> viewModel.updateSort(SortField.SIZE, SortDirection.DESCENDING)
                    5 -> viewModel.updateSort(SortField.SIZE, SortDirection.ASCENDING)
                    6 -> viewModel.updateSort(SortField.TYPE, SortDirection.ASCENDING)
                    7 -> viewModel.updateGroupMode(GroupMode.FOLDERS_FIRST)
                    8 -> viewModel.updateGroupMode(GroupMode.BY_TYPE)
                    9 -> viewModel.updateGroupMode(GroupMode.BY_DATE)
                    10 -> viewModel.updateGroupMode(GroupMode.NONE)
                }
            }
            .show()
    }

    private fun showFileDetailsDialog(item: DocumentItem) {
        val detailsView = TextView(requireContext()).apply {
            val pad = (resources.displayMetrics.density * 20).toInt()
            setPadding(pad, pad, pad, pad)
            setTextIsSelectable(true)
            text = buildDetailsText(item)
        }
        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(item.name)
            .setView(detailsView)
            .setPositiveButton("Close") { _, _ -> viewModel.dismissInspect() }
            .apply {
                if (!item.isDirectory) {
                    setNeutralButton("Compute SHA-256", null)
                }
            }
            .setOnDismissListener { viewModel.dismissInspect() }
            .create()

        dialog.show()

        if (!item.isDirectory) {
            dialog.getButton(android.app.AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
                detailsView.text = buildDetailsText(item) + "\n\nComputing MD5 / SHA-1 / SHA-256..."
                viewLifecycleOwner.lifecycleScope.launch {
                    val hashes = requireContext().graphiumContainer().fileOperations.computeHashes(item.path).getOrNull()
                    val apk = if (item.extension.equals("apk", true)) {
                        requireContext().graphiumContainer().apkInspector.inspect(item.path).getOrNull()
                    } else null
                    val sb = StringBuilder(buildDetailsText(item))
                    if (hashes != null) {
                        sb.append("\n\nSHA-256:\n${hashes.sha256}")
                        sb.append("\n\nSHA-1:\n${hashes.sha1}")
                        sb.append("\n\nMD5:\n${hashes.md5}")
                    }
                    if (apk != null) {
                        sb.append("\n\nAPK Package: ${apk.packageName}")
                        sb.append("\nVersion: ${apk.versionName} (${apk.versionCode})")
                        sb.append("\nSDK: min ${apk.minSdk} / target ${apk.targetSdk}")
                        sb.append("\nDEX: ${apk.dexCount} • Native: ${apk.nativeLibs.joinToString()}")
                    }
                    detailsView.text = sb.toString()
                }
            }
        }
    }

    private fun buildDetailsText(item: DocumentItem): String = buildString {
        appendLine("Location: ${item.parentPath}")
        appendLine("Type: ${if (item.isDirectory) "Folder" else item.mimeType}")
        appendLine("Category: ${item.category.displayName}")
        appendLine("Size: ${if (item.isDirectory) "${item.childCount} item(s)" else FormatUtils.formatFileSize(item.sizeBytes)}")
        appendLine("Modified: ${FormatUtils.formatDate(item.lastModifiedMillis)}")
        append("Permissions: ${FormatUtils.formatPermissions(item.canRead, item.canWrite, item.canExecute)}")
    }

    override fun onDestroyView() {
        saveCurrentScrollPositions()
        pagerCallback?.let { binding.categoryPager.unregisterOnPageChangeCallback(it) }
        pagerCallback = null
        tabLayoutMediator?.detach()
        tabLayoutMediator = null
        _binding = null
        super.onDestroyView()
    }
}

/**
 * Swipeable ViewPager2 adapter where each page corresponds to "All" or a child folder tab
 * inside an opened Category, displaying date-grouped files in either List or Grid mode
 * while preserving each tab's exact scroll position across Viewer transitions.
 */
private class CategoryFolderPagerAdapter(
    private val onClick: (DocumentItem, List<DocumentItem>) -> Unit,
    private val onLongClick: (DocumentItem) -> Unit,
    private val onMoreClick: (View, DocumentItem) -> Unit,
    private val onGroupSelectClick: (List<String>) -> Unit,
    private val onSaveScrollState: (String, Parcelable?) -> Unit,
    private val onGetScrollState: (String) -> Parcelable?
) : RecyclerView.Adapter<CategoryFolderPagerAdapter.PageVH>() {

    private var categoryKey: String = ""
    private var pages: List<CategoryFolderPage> = emptyList()
    private var selectedPaths: Set<String> = emptySet()
    private var viewMode: ViewMode = ViewMode.LIST
    private val attachedHolders = mutableSetOf<PageVH>()

    fun getPage(position: Int): CategoryFolderPage? = pages.getOrNull(position)

    private fun scrollKeyFor(page: CategoryFolderPage): String =
        "cat:$categoryKey:${page.folderPath ?: "ALL"}"

    fun saveAllScrollStates() {
        attachedHolders.forEach { holder ->
            val key = holder.boundPageKey ?: return@forEach
            onSaveScrollState(key, holder.recycler.layoutManager?.onSaveInstanceState())
        }
    }

    fun submitData(
        categoryKey: String,
        pages: List<CategoryFolderPage>,
        selectedPaths: Set<String>,
        viewMode: ViewMode
    ) {
        if (this.categoryKey == categoryKey &&
            this.pages == pages &&
            this.selectedPaths == selectedPaths &&
            this.viewMode == viewMode
        ) {
            return
        }
        val onlySelectionChanged = this.categoryKey == categoryKey &&
            this.pages == pages &&
            this.viewMode == viewMode
        if (onlySelectionChanged) {
            this.selectedPaths = selectedPaths
            attachedHolders.forEach { holder ->
                val pos = holder.bindingAdapterPosition
                val page = pages.getOrNull(pos) ?: return@forEach
                holder.childAdapter.submitState(page.items, selectedPaths, viewMode, groupByDate = true)
            }
            return
        }
        saveAllScrollStates()
        this.categoryKey = categoryKey
        this.pages = pages
        this.selectedPaths = selectedPaths
        this.viewMode = viewMode
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageVH {
        val density = parent.resources.displayMetrics.density
        val padH = (14 * density).toInt()
        val padTop = (6 * density).toInt()
        val padBottom = (88 * density).toInt()
        val recycler = RecyclerView(parent.context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            clipToPadding = false
            setPadding(padH, padTop, padH, padBottom)
        }
        val childAdapter = ExplorerFilesAdapter(onClick, onLongClick, onMoreClick, onGroupSelectClick)
        recycler.adapter = childAdapter
        return PageVH(recycler, childAdapter)
    }

    override fun onBindViewHolder(holder: PageVH, position: Int) {
        val page = pages[position]
        val pageKey = scrollKeyFor(page)
        val modeChanged = holder.boundMode != viewMode
        if (modeChanged) {
            holder.boundMode = viewMode
            holder.restoredScrollKey = null
            holder.recycler.layoutManager = if (viewMode == ViewMode.GRID) {
                GridLayoutManager(holder.recycler.context, 3).apply {
                    spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                        override fun getSpanSize(pos: Int): Int =
                            if (holder.childAdapter.isHeader(pos)) 3 else 1
                    }
                }
            } else {
                LinearLayoutManager(holder.recycler.context)
            }
        }
        holder.boundPageKey = pageKey
        holder.childAdapter.submitState(page.items, selectedPaths, viewMode, groupByDate = true)
        if (page.items.isNotEmpty() && holder.restoredScrollKey != pageKey) {
            holder.restoredScrollKey = pageKey
            onGetScrollState(pageKey)?.let { saved ->
                holder.recycler.layoutManager?.onRestoreInstanceState(saved)
            }
        }
    }

    override fun onViewAttachedToWindow(holder: PageVH) {
        super.onViewAttachedToWindow(holder)
        attachedHolders.add(holder)
    }

    override fun onViewDetachedFromWindow(holder: PageVH) {
        holder.boundPageKey?.let { key ->
            onSaveScrollState(key, holder.recycler.layoutManager?.onSaveInstanceState())
        }
        attachedHolders.remove(holder)
        super.onViewDetachedFromWindow(holder)
    }

    override fun onViewRecycled(holder: PageVH) {
        holder.boundPageKey?.let { key ->
            onSaveScrollState(key, holder.recycler.layoutManager?.onSaveInstanceState())
        }
        attachedHolders.remove(holder)
        holder.boundPageKey = null
        holder.restoredScrollKey = null
        super.onViewRecycled(holder)
    }

    override fun getItemCount(): Int = pages.size

    class PageVH(
        val recycler: RecyclerView,
        val childAdapter: ExplorerFilesAdapter,
        var boundMode: ViewMode? = null,
        var boundPageKey: String? = null,
        var restoredScrollKey: String? = null
    ) : RecyclerView.ViewHolder(recycler)
}

private sealed class ExplorerRow {
    data class DateHeader(val label: String, val childPaths: List<String>) : ExplorerRow()
    data class FileRow(val item: DocumentItem) : ExplorerRow()
}

private class ExplorerFilesAdapter(
    private val onClick: (DocumentItem, List<DocumentItem>) -> Unit,
    private val onLongClick: (DocumentItem) -> Unit,
    private val onMoreClick: (View, DocumentItem) -> Unit,
    private val onGroupSelectClick: (List<String>) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    companion object {
        private const val TYPE_HEADER = 0
        private const val TYPE_LIST = 1
        private const val TYPE_GRID = 2
    }

    init {
        stateRestorationPolicy = StateRestorationPolicy.PREVENT_WHEN_EMPTY
    }

    private var sourceItems: List<DocumentItem> = emptyList()
    private var rows: List<ExplorerRow> = emptyList()
    private var selectedPaths: Set<String> = emptySet()
    private var viewMode: ViewMode = ViewMode.LIST
    private var lastGroupByDate: Boolean? = null

    fun isHeader(position: Int): Boolean = rows.getOrNull(position) is ExplorerRow.DateHeader

    fun submitState(
        newItems: List<DocumentItem>,
        newSelected: Set<String>,
        mode: ViewMode,
        groupByDate: Boolean
    ) {
        if (sourceItems == newItems &&
            selectedPaths == newSelected &&
            viewMode == mode &&
            lastGroupByDate == groupByDate
        ) {
            return
        }
        sourceItems = newItems
        selectedPaths = newSelected
        viewMode = mode
        lastGroupByDate = groupByDate
        rows = if (groupByDate) buildDateGroupedRows(newItems) else newItems.map { ExplorerRow.FileRow(it) }
        notifyDataSetChanged()
    }

    private fun buildDateGroupedRows(items: List<DocumentItem>): List<ExplorerRow> {
        if (items.isEmpty()) return emptyList()
        val nowCal = Calendar.getInstance()
        val todayYear = nowCal.get(Calendar.YEAR)
        val todayDay = nowCal.get(Calendar.DAY_OF_YEAR)

        val yesterdayCal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
        val yestYear = yesterdayCal.get(Calendar.YEAR)
        val yestDay = yesterdayCal.get(Calendar.DAY_OF_YEAR)

        val sameYearFmt = SimpleDateFormat("EEE, d MMM", Locale.getDefault())
        val olderYearFmt = SimpleDateFormat("d MMM yyyy", Locale.getDefault())

        fun labelFor(millis: Long): String {
            if (millis <= 0L) return "Earlier"
            val cal = Calendar.getInstance().apply { timeInMillis = millis }
            val y = cal.get(Calendar.YEAR)
            val d = cal.get(Calendar.DAY_OF_YEAR)
            return when {
                y == todayYear && d == todayDay -> "Today"
                y == yestYear && d == yestDay -> "Yesterday"
                y == todayYear -> sameYearFmt.format(Date(millis))
                else -> olderYearFmt.format(Date(millis))
            }
        }

        val grouped = LinkedHashMap<String, MutableList<DocumentItem>>()
        items.forEach { item ->
            val label = labelFor(item.lastModifiedMillis)
            grouped.getOrPut(label) { mutableListOf() }.add(item)
        }

        val result = ArrayList<ExplorerRow>(items.size + grouped.size)
        grouped.forEach { (label, groupItems) ->
            result.add(ExplorerRow.DateHeader(label, groupItems.map { it.path }))
            groupItems.forEach { result.add(ExplorerRow.FileRow(it)) }
        }
        return result
    }

    override fun getItemViewType(position: Int): Int = when (rows[position]) {
        is ExplorerRow.DateHeader -> TYPE_HEADER
        is ExplorerRow.FileRow -> if (viewMode == ViewMode.GRID) TYPE_GRID else TYPE_LIST
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            TYPE_HEADER -> HeaderVH(ItemDateHeaderBinding.inflate(inflater, parent, false))
            TYPE_GRID -> GridVH(ItemFileGridBinding.inflate(inflater, parent, false))
            else -> ListVH(ItemFileListBinding.inflate(inflater, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val isSelectionMode = selectedPaths.isNotEmpty()
        when (val row = rows[position]) {
            is ExplorerRow.DateHeader -> {
                val h = holder as HeaderVH
                val total = row.childPaths.size
                val selectedInGroup = row.childPaths.count { it in selectedPaths }
                val allSelected = total > 0 && selectedInGroup == total
                val partialSelected = selectedInGroup in 1 until total

                h.binding.dateTitleText.text = row.label
                h.binding.dateCountText.text = when {
                    selectedInGroup > 0 -> "$selectedInGroup / $total selected"
                    total == 1 -> "1 item"
                    else -> "$total items"
                }
                h.binding.groupSelectTick.setImageResource(
                    when {
                        allSelected -> DesignR.drawable.ic_check_circle
                        partialSelected -> DesignR.drawable.ic_check_partial
                        else -> DesignR.drawable.ic_circle_outline
                    }
                )
                h.binding.groupSelectTick.alpha = if (isSelectionMode || selectedInGroup > 0) 1f else 0.6f
                h.binding.groupSelectTick.setOnClickListener { onGroupSelectClick(row.childPaths) }
                h.binding.dateHeaderRoot.setOnClickListener { onGroupSelectClick(row.childPaths) }
                h.binding.dateHeaderRoot.setOnLongClickListener {
                    onGroupSelectClick(row.childPaths)
                    true
                }
                return
            }
            is ExplorerRow.FileRow -> {
                val item = row.item
                val isSelected = item.path in selectedPaths
                val showThumb = !item.isDirectory && !item.isSafDocument && FileTypeRegistry.viewerKindFor(item) == ViewerKind.IMAGE
                val spec = FileVisualHelper.specForDocument(item)

                val normalBg = MaterialColors.getColor(holder.itemView, com.google.android.material.R.attr.colorSurfaceContainer)
                val selectedBg = MaterialColors.getColor(holder.itemView, com.google.android.material.R.attr.colorPrimaryContainer)
                val tickRes = if (isSelected) DesignR.drawable.ic_check_circle else DesignR.drawable.ic_circle_outline

                when (holder) {
                    is ListVH -> {
                        holder.binding.itemCard.setCardBackgroundColor(if (isSelected) selectedBg else normalBg)
                        holder.binding.nameText.text = item.name
                        holder.binding.metaText.text = if (item.isDirectory) {
                            "${item.childCount} items • ${FormatUtils.formatShortDate(item.lastModifiedMillis)}"
                        } else {
                            "${FormatUtils.formatFileSize(item.sizeBytes)} • ${FormatUtils.formatShortDate(item.lastModifiedMillis)} • ${FormatUtils.formatPermissions(item.canRead, item.canWrite, item.canExecute)}"
                        }
                        holder.binding.bookmarkIcon.isVisible = item.isFavorite && !isSelectionMode
                        holder.binding.selectionTick.isVisible = isSelectionMode
                        holder.binding.selectionTick.setImageResource(tickRes)
                        holder.binding.moreButton.isVisible = !isSelectionMode
                        if (showThumb) {
                            holder.binding.thumbImage.isVisible = true
                            holder.binding.iconImage.isVisible = false
                            holder.binding.thumbImage.load(File(item.path))
                        } else {
                            holder.binding.thumbImage.isVisible = false
                            holder.binding.iconImage.isVisible = true
                            FileVisualHelper.applyBadge(holder.itemView.context, holder.binding.iconBadge, holder.binding.iconImage, spec)
                        }
                        holder.binding.moreButton.setOnClickListener { onMoreClick(it, item) }
                    }
                    is GridVH -> {
                        holder.binding.itemCard.setCardBackgroundColor(if (isSelected) selectedBg else normalBg)
                        holder.binding.nameText.text = item.name
                        holder.binding.metaText.text = if (item.isDirectory) "${item.childCount} items" else FormatUtils.formatFileSize(item.sizeBytes)
                        holder.binding.selectionTick.isVisible = isSelectionMode
                        holder.binding.selectionTick.setImageResource(tickRes)
                        if (showThumb) {
                            holder.binding.thumbImage.isVisible = true
                            holder.binding.iconImage.isVisible = false
                            holder.binding.thumbImage.load(File(item.path))
                        } else {
                            holder.binding.thumbImage.isVisible = false
                            holder.binding.iconImage.isVisible = true
                            FileVisualHelper.applyBadge(holder.itemView.context, holder.binding.iconBadge, holder.binding.iconImage, spec)
                        }
                    }
                }

                holder.itemView.setOnClickListener { onClick(item, sourceItems) }
                holder.itemView.setOnLongClickListener {
                    onLongClick(item)
                    true
                }
            }
        }
    }

    override fun getItemCount(): Int = rows.size

    class HeaderVH(val binding: ItemDateHeaderBinding) : RecyclerView.ViewHolder(binding.root)
    class ListVH(val binding: ItemFileListBinding) : RecyclerView.ViewHolder(binding.root)
    class GridVH(val binding: ItemFileGridBinding) : RecyclerView.ViewHolder(binding.root)
}

package com.graphium.documentui.feature.dashboard

import android.os.Bundle
import android.os.Environment
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import coil3.load
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.graphium.documentui.core.data.di.graphiumContainer
import com.graphium.documentui.core.designsystem.FileVisualHelper
import com.graphium.documentui.core.designsystem.GraphiumNavigator
import com.graphium.documentui.core.model.DashboardSection
import com.graphium.documentui.core.model.DocumentItem
import com.graphium.documentui.core.model.FileCategory
import com.graphium.documentui.core.model.FileTypeRegistry
import com.graphium.documentui.core.model.FormatUtils
import com.graphium.documentui.core.model.ViewerKind
import com.graphium.documentui.feature.dashboard.databinding.FragmentDashboardBinding
import com.graphium.documentui.feature.dashboard.databinding.ItemCategoryTileBinding
import com.graphium.documentui.feature.dashboard.databinding.ItemRecentFileBinding
import kotlinx.coroutines.launch
import java.io.File

class DashboardFragment : Fragment() {

    private var _binding: FragmentDashboardBinding? = null
    private val binding get() = _binding!!

    // Activity-scoped so switching tabs or returning to Home keeps cached Recents/Stats without blanking
    private val viewModel: DashboardViewModel by activityViewModels {
        DashboardViewModel.Factory(requireContext().graphiumContainer())
    }

    private val navigator: GraphiumNavigator? get() = activity as? GraphiumNavigator

    private lateinit var categoryAdapter: CategoryGridAdapter
    private lateinit var recentAdapter: RecentFilesAdapter
    private var lastRenderedFavoritesKey: List<String>? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentDashboardBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        lastRenderedFavoritesKey = null

        // Respect status bar inset since top AppBar is removed
        val baseTopPad = (resources.displayMetrics.density * 12).toInt()
        ViewCompat.setOnApplyWindowInsetsListener(binding.dashboardContent) { v, insets ->
            val top = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top
            v.setPadding(v.paddingLeft, top + baseTopPad, v.paddingRight, v.paddingBottom)
            insets
        }

        binding.searchPill.setOnClickListener { navigator?.openSearch() }
        binding.moreMenuBtn.setOnClickListener { anchor -> showMoreMenu(anchor) }
        binding.grantPermissionBtn.setOnClickListener { navigator?.requestAllFilesPermission() }
        binding.seeAllRecentBtn.setOnClickListener { navigator?.openCategory(FileCategory.RECENT) }

        binding.btnToolInternalStorage.setOnClickListener {
            val primaryRoot = viewModel.uiState.value.volumes.firstOrNull { it.isPrimary }?.rootPath
                ?: Environment.getExternalStorageDirectory().absolutePath
            navigator?.openDirectory(primaryRoot)
        }
        binding.btnToolFavorites.setOnClickListener { navigator?.openFavorites() }
        binding.btnToolCleaner.setOnClickListener { navigator?.openCleaner() }
        binding.btnToolVault.setOnClickListener { navigator?.openVault() }
        binding.btnToolShare.setOnClickListener { navigator?.openLocalShare() }
        binding.btnToolTrash.setOnClickListener { navigator?.openTrash() }
        binding.swipeRefresh.setOnRefreshListener { viewModel.refresh(showSpinner = true) }

        categoryAdapter = CategoryGridAdapter { category ->
            if (category == FileCategory.DUPLICATES) navigator?.openCleaner()
            else navigator?.openCategory(category)
        }
        binding.categoriesRecycler.layoutManager = GridLayoutManager(requireContext(), 3)
        binding.categoriesRecycler.adapter = categoryAdapter

        recentAdapter = RecentFilesAdapter { item ->
            saveScrollPositions()
            val recents = viewModel.uiState.value.recentFiles
                .filter { !it.isDirectory }
                .map { it.path }
            navigator?.openFile(item, recents)
        }
        binding.recentRecycler.layoutManager = LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        binding.recentRecycler.adapter = recentAdapter

        // Synchronously render cached state before first draw so Home never blanks when returning
        renderUiState(viewModel.uiState.value, restoreScroll = true)
        if (viewModel.dashboardScrollY > 0) {
            binding.dashboardScroll.post {
                _binding?.dashboardScroll?.scrollTo(0, viewModel.dashboardScrollY)
            }
        }

        observeState()
    }

    override fun onResume() {
        super.onResume()
        // Silent background refresh; ListAdapter DiffUtil smoothly adds/updates changed items without blanking
        viewModel.refresh(showSpinner = false)
    }

    override fun onPause() {
        saveScrollPositions()
        super.onPause()
    }

    private fun saveScrollPositions() {
        val b = _binding ?: return
        viewModel.recentScrollState = b.recentRecycler.layoutManager?.onSaveInstanceState()
        viewModel.dashboardScrollY = b.dashboardScroll.scrollY
    }

    private fun renderUiState(state: DashboardUiState, restoreScroll: Boolean = false) {
        if (_binding == null) return
        binding.swipeRefresh.isRefreshing = state.isLoading
        binding.permissionCard.isVisible = !state.permissionState.hasAllFilesAccess

        val b = state.breakdown
        if (b.totalBytes > 0L) {
            val usedText = FormatUtils.formatFileSize(b.usedBytes)
            val totalText = FormatUtils.formatFileSize(b.totalBytes)
            val pct = ((b.usedBytes.toDouble() / b.totalBytes.toDouble()) * 100.0)
                .toInt()
                .coerceIn(if (b.usedBytes > 0L) 1 else 0, 100)
            binding.internalStorageUsageText.text = "$usedText / $totalText"
            binding.internalStorageProgress.progress = pct
        } else {
            binding.internalStorageUsageText.text = "Tap to browse"
            binding.internalStorageProgress.progress = 0
        }

        categoryAdapter.submitData(FileCategory.entries, b.countByCategory)
        val savedRecentScroll = if (restoreScroll) viewModel.recentScrollState else null
        recentAdapter.submitList(state.recentFiles) {
            if (savedRecentScroll != null && _binding != null) {
                binding.recentRecycler.layoutManager?.onRestoreInstanceState(savedRecentScroll)
            }
        }
    }

    private fun showMoreMenu(anchor: View) {
        val popup = PopupMenu(requireContext(), anchor)
        popup.menu.add(0, 1, 0, "Customize Dashboard")
        popup.menu.add(0, 2, 1, "Rebuild Search Index")
        popup.menu.add(0, 3, 2, "Settings")
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> showCustomizeDialog()
                2 -> {
                    viewModel.triggerIndex()
                    Toast.makeText(requireContext(), "Indexing storage in background...", Toast.LENGTH_SHORT).show()
                }
                3 -> navigator?.openSettings()
            }
            true
        }
        popup.show()
    }

    private fun observeState() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.uiState.collect { state ->
                        renderUiState(state, restoreScroll = false)
                    }
                }

                launch {
                    viewModel.preferences.collect { prefs ->
                        val enabled = prefs.enabledDashboardSections
                        binding.recentSection.isVisible = DashboardSection.RECENT in enabled
                        binding.categoriesSection.isVisible = DashboardSection.CATEGORIES in enabled
                        binding.toolsSection.isVisible = DashboardSection.TOOLS in enabled
                    }
                }

                launch {
                    viewModel.favorites.collect { favs ->
                        binding.favoritesCountText.text = if (favs.size == 1) "1 saved" else "${favs.size} saved"
                        val prefs = viewModel.preferences.value
                        binding.favoritesSection.isVisible =
                            DashboardSection.FAVORITES in prefs.enabledDashboardSections && favs.isNotEmpty()
                        val key = favs.take(6).map { "${it.path}|${it.name}" }
                        if (key == lastRenderedFavoritesKey) return@collect
                        lastRenderedFavoritesKey = key

                        binding.favoritesContainer.removeAllViews()
                        favs.take(6).forEach { fav ->
                            val card = MaterialCardView(requireContext()).apply {
                                radius = resources.displayMetrics.density * 14f
                                cardElevation = 0f
                                layoutParams = LinearLayout.LayoutParams(
                                    LinearLayout.LayoutParams.MATCH_PARENT,
                                    LinearLayout.LayoutParams.WRAP_CONTENT
                                ).apply { bottomMargin = (resources.displayMetrics.density * 8).toInt() }
                                setOnClickListener {
                                    saveScrollPositions()
                                    if (fav.isDirectory) navigator?.openDirectory(fav.path)
                                    else navigator?.openFile(fav)
                                }
                            }
                            val tv = TextView(requireContext()).apply {
                                text = "${fav.name}\n${fav.parentPath}"
                                val pad = (resources.displayMetrics.density * 12).toInt()
                                setPadding(pad, pad, pad, pad)
                            }
                            card.addView(tv)
                            binding.favoritesContainer.addView(card)
                        }
                    }
                }
            }
        }
    }

    private fun showCustomizeDialog() {
        val sections = DashboardSection.entries
        val names = sections.map { it.title }.toTypedArray()
        val enabled = viewModel.preferences.value.enabledDashboardSections
        val checked = BooleanArray(sections.size) { sections[it] in enabled }

        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Customize Dashboard")
            .setMultiChoiceItems(names, checked) { _, which, _ ->
                viewModel.toggleSection(sections[which])
            }
            .setPositiveButton("Done", null)
            .show()
    }

    override fun onDestroyView() {
        saveScrollPositions()
        super.onDestroyView()
        _binding = null
    }
}

private class CategoryGridAdapter(
    private val onClick: (FileCategory) -> Unit
) : RecyclerView.Adapter<CategoryGridAdapter.VH>() {

    private var categories: List<FileCategory> = emptyList()
    private var counts: Map<FileCategory, Int> = emptyMap()

    fun submitData(list: List<FileCategory>, countMap: Map<FileCategory, Int>) {
        if (categories == list) {
            if (counts == countMap) return
            val oldCounts = counts
            counts = countMap
            list.forEachIndexed { idx, cat ->
                if (oldCounts[cat] != countMap[cat]) notifyItemChanged(idx)
            }
            return
        }
        categories = list
        counts = countMap
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemCategoryTileBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val category = categories[position]
        val spec = FileVisualHelper.specForCategory(category)
        FileVisualHelper.applyBadge(holder.itemView.context, holder.binding.iconBadge, holder.binding.iconImage, spec)
        holder.binding.titleText.text = category.displayName
        val count = counts[category] ?: 0
        holder.binding.countText.text = if (count > 0) "$count files" else "Browse"
        holder.itemView.setOnClickListener { onClick(category) }
    }

    override fun getItemCount(): Int = categories.size

    class VH(val binding: ItemCategoryTileBinding) : RecyclerView.ViewHolder(binding.root)
}

private class RecentFilesAdapter(
    private val onClick: (DocumentItem) -> Unit
) : ListAdapter<DocumentItem, RecentFilesAdapter.VH>(DIFF) {

    init {
        stateRestorationPolicy = StateRestorationPolicy.PREVENT_WHEN_EMPTY
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemRecentFileBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        binding.previewContainer.clipToOutline = true
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = getItem(position)
        holder.binding.fileNameText.text = item.name
        holder.binding.fileMetaText.text = "${FormatUtils.formatFileSize(item.sizeBytes)} • ${FormatUtils.formatShortDate(item.lastModifiedMillis)}"
        val isImage = FileTypeRegistry.viewerKindFor(item) == ViewerKind.IMAGE
        if (isImage) {
            holder.binding.thumbImage.isVisible = true
            holder.binding.fileIcon.isVisible = false
            holder.binding.thumbImage.load(File(item.path))
        } else {
            holder.binding.thumbImage.isVisible = false
            holder.binding.fileIcon.isVisible = true
            val spec = FileVisualHelper.specForDocument(item)
            FileVisualHelper.applyBadge(holder.itemView.context, holder.binding.previewContainer, holder.binding.fileIcon, spec)
        }
        holder.itemView.setOnClickListener { onClick(item) }
    }

    class VH(val binding: ItemRecentFileBinding) : RecyclerView.ViewHolder(binding.root)

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<DocumentItem>() {
            override fun areItemsTheSame(oldItem: DocumentItem, newItem: DocumentItem): Boolean =
                oldItem.path == newItem.path

            override fun areContentsTheSame(oldItem: DocumentItem, newItem: DocumentItem): Boolean =
                oldItem.name == newItem.name &&
                    oldItem.sizeBytes == newItem.sizeBytes &&
                    oldItem.lastModifiedMillis == newItem.lastModifiedMillis &&
                    oldItem.mimeType == newItem.mimeType
        }
    }
}

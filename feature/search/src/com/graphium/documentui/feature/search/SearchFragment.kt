package com.graphium.documentui.feature.search

import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.graphium.documentui.core.data.di.graphiumContainer
import com.graphium.documentui.core.designsystem.FileVisualHelper
import com.graphium.documentui.core.designsystem.GraphiumNavigator
import com.graphium.documentui.core.model.DocumentItem
import com.graphium.documentui.core.model.FileCategory
import com.graphium.documentui.core.model.FormatUtils
import com.graphium.documentui.core.model.SortDirection
import com.graphium.documentui.core.model.SortField
import com.graphium.documentui.feature.search.databinding.FragmentSearchBinding
import com.graphium.documentui.feature.search.databinding.ItemSearchResultBinding
import kotlinx.coroutines.launch

class SearchFragment : Fragment() {

    private var _binding: FragmentSearchBinding? = null
    private val binding get() = _binding!!

    private val viewModel: SearchViewModel by viewModels {
        SearchViewModel.Factory(requireContext().graphiumContainer())
    }

    private val navigator: GraphiumNavigator? get() = activity as? GraphiumNavigator
    private lateinit var adapter: SearchResultAdapter

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentSearchBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.toolbar.setNavigationOnClickListener {
            hideKeyboard()
            navigator?.navigateBack()
        }
        binding.toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_sort -> {
                    showSortDialog()
                    true
                }
                R.id.action_reindex -> {
                    viewModel.triggerReindex()
                    Toast.makeText(requireContext(), "Re-indexing storage...", Toast.LENGTH_SHORT).show()
                    true
                }
                else -> false
            }
        }

        binding.searchEditText.doAfterTextChanged { text ->
            if (_binding != null) {
                viewModel.updateQuery(text?.toString().orEmpty())
            }
        }
        binding.searchEditText.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                hideKeyboard()
                viewModel.submitQuery()
                true
            } else false
        }

        binding.sortResultsBtn.setOnClickListener { showSortDialog() }
        binding.chipContent.setOnClickListener { viewModel.toggleContentSearch() }
        binding.chipPdf.setOnClickListener { viewModel.selectExtension("pdf") }
        binding.chipLarge.setOnClickListener { viewModel.selectMinSize(10L * 1024L * 1024L) }
        binding.chipRecent7d.setOnClickListener {
            viewModel.selectModifiedAfter(System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000)
        }
        binding.chipDocuments.setOnClickListener { viewModel.selectCategory(FileCategory.DOCUMENTS) }
        binding.chipImages.setOnClickListener { viewModel.selectCategory(FileCategory.IMAGES) }
        binding.chipVideos.setOnClickListener { viewModel.selectCategory(FileCategory.VIDEOS) }
        binding.chipApks.setOnClickListener { viewModel.selectCategory(FileCategory.APKS) }
        binding.chipHidden.setOnClickListener { viewModel.toggleHidden() }
        binding.clearHistoryBtn.setOnClickListener { viewModel.clearRecent() }

        // Populate quick extension suggestion chips
        binding.suggestionsChipGroup.removeAllViews()
        listOf("pdf", "docx", "xlsx", "csv", "apk", "zip", "mp4", "mp3", "kt", "json").forEach { ext ->
            val chip = Chip(requireContext()).apply {
                text = ".$ext"
                setOnClickListener {
                    binding.searchEditText.setText(".$ext")
                    viewModel.selectExtension(ext)
                }
            }
            binding.suggestionsChipGroup.addView(chip)
        }

        adapter = SearchResultAdapter { item ->
            hideKeyboard()
            if (item.isDirectory) {
                navigator?.openDirectory(item.path)
            } else {
                val resultPaths = viewModel.uiState.value.results
                    .filter { !it.isDirectory }
                    .map { it.path }
                navigator?.openFile(item, resultPaths)
            }
        }
        binding.resultsRecycler.layoutManager = LinearLayoutManager(requireContext())
        binding.resultsRecycler.adapter = adapter

        observeState()
    }

    private fun showSortDialog() {
        val options = arrayOf(
            "Newest first",
            "Oldest first",
            "Name (A → Z)",
            "Name (Z → A)",
            "Largest first",
            "Smallest first",
            "Type (A → Z)"
        )
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Sort search results")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> viewModel.updateSort(SortField.DATE, SortDirection.DESCENDING)
                    1 -> viewModel.updateSort(SortField.DATE, SortDirection.ASCENDING)
                    2 -> viewModel.updateSort(SortField.NAME, SortDirection.ASCENDING)
                    3 -> viewModel.updateSort(SortField.NAME, SortDirection.DESCENDING)
                    4 -> viewModel.updateSort(SortField.SIZE, SortDirection.DESCENDING)
                    5 -> viewModel.updateSort(SortField.SIZE, SortDirection.ASCENDING)
                    6 -> viewModel.updateSort(SortField.TYPE, SortDirection.ASCENDING)
                }
            }
            .show()
    }

    private fun sortLabel(field: SortField, direction: SortDirection): String = when (field) {
        SortField.DATE -> if (direction == SortDirection.DESCENDING) "Newest" else "Oldest"
        SortField.NAME -> if (direction == SortDirection.ASCENDING) "Name A–Z" else "Name Z–A"
        SortField.SIZE -> if (direction == SortDirection.DESCENDING) "Largest" else "Smallest"
        SortField.TYPE -> "Type"
    }

    private fun observeState() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.uiState.collect { state ->
                        if (_binding == null) return@collect
                        binding.progressBar.isVisible = state.isSearching
                        binding.suggestionsContainer.isVisible = !state.hasSearched
                        binding.resultsHeaderRow.isVisible = state.hasSearched
                        binding.resultCountText.text = "${state.results.size} matching file(s)"
                        binding.sortResultsBtn.text = "Sort: ${sortLabel(state.sortField, state.sortDirection)}"
                        binding.emptyResultsText.isVisible = state.hasSearched && state.results.isEmpty() && !state.isSearching
                        adapter.submitList(state.results)

                        binding.chipContent.isChecked = state.filter.includeContentSearch
                        binding.chipPdf.isChecked = state.filter.extension == "pdf"
                        binding.chipLarge.isChecked = state.filter.minSizeBytes != null
                        binding.chipRecent7d.isChecked = state.filter.modifiedAfterMillis != null
                        binding.chipDocuments.isChecked = state.filter.category == FileCategory.DOCUMENTS
                        binding.chipImages.isChecked = state.filter.category == FileCategory.IMAGES
                        binding.chipVideos.isChecked = state.filter.category == FileCategory.VIDEOS
                        binding.chipApks.isChecked = state.filter.category == FileCategory.APKS
                        binding.chipHidden.isChecked = state.filter.includeHidden
                    }
                }
                launch {
                    viewModel.recentSearches.collect { recents ->
                        if (_binding == null) return@collect
                        binding.recentSearchChipGroup.removeAllViews()
                        recents.forEach { q ->
                            val chip = Chip(requireContext()).apply {
                                text = q
                                isCloseIconVisible = true
                                setOnClickListener {
                                    binding.searchEditText.setText(q)
                                    viewModel.submitQuery()
                                }
                                setOnCloseIconClickListener { viewModel.deleteRecent(q) }
                            }
                            binding.recentSearchChipGroup.addView(chip)
                        }
                    }
                }
                launch {
                    viewModel.indexedCount.collect { count ->
                        if (_binding == null) return@collect
                        binding.toolbar.subtitle = "$count indexed items"
                    }
                }
            }
        }
    }

    private fun hideKeyboard() {
        val imm = context?.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
        view?.windowToken?.let { imm.hideSoftInputFromWindow(it, 0) }
    }

    override fun onDestroyView() {
        hideKeyboard()
        super.onDestroyView()
        _binding = null
    }
}

private class SearchResultAdapter(
    private val onClick: (DocumentItem) -> Unit
) : RecyclerView.Adapter<SearchResultAdapter.VH>() {

    private var items: List<DocumentItem> = emptyList()

    fun submitList(list: List<DocumentItem>) {
        items = list
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemSearchResultBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        val spec = FileVisualHelper.specForDocument(item)
        FileVisualHelper.applyBadge(holder.itemView.context, holder.binding.iconBadge, holder.binding.iconImage, spec)
        holder.binding.nameText.text = item.name
        holder.binding.metaText.text = "${FormatUtils.formatFileSize(item.sizeBytes)} • ${FormatUtils.formatShortDate(item.lastModifiedMillis)}"
        holder.binding.pathText.text = item.parentPath
        holder.itemView.setOnClickListener { onClick(item) }
    }

    override fun getItemCount(): Int = items.size

    class VH(val binding: ItemSearchResultBinding) : RecyclerView.ViewHolder(binding.root)
}

package com.graphium.documentui.feature.tools

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.tabs.TabLayout
import com.graphium.documentui.core.data.di.graphiumContainer
import com.graphium.documentui.core.designsystem.GraphiumNavigator
import com.graphium.documentui.core.model.CleanupRecommendation
import com.graphium.documentui.core.model.DocumentItem
import com.graphium.documentui.core.model.DuplicateGroup
import com.graphium.documentui.core.model.FormatUtils
import com.graphium.documentui.feature.tools.databinding.FragmentStorageAnalyzerBinding
import kotlinx.coroutines.launch

class StorageAnalyzerFragment : Fragment() {

    private var _binding: FragmentStorageAnalyzerBinding? = null
    private val binding get() = _binding!!

    private val adapter = ToolRowAdapter()
    private var recommendations: List<CleanupRecommendation> = emptyList()
    private var duplicates: List<DuplicateGroup> = emptyList()
    private var largeFiles: List<DocumentItem> = emptyList()
    private var selectedTab = 0

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentStorageAnalyzerBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val nav = activity as? GraphiumNavigator
        binding.toolbar.setNavigationOnClickListener { nav?.navigateBack() }
        binding.analyzerRecycler.layoutManager = LinearLayoutManager(requireContext())
        binding.analyzerRecycler.adapter = adapter
        binding.rescanBtn.setOnClickListener { runScan() }

        binding.analyzerTabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                selectedTab = tab.position
                renderCurrentTab()
            }
            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })

        runScan()
    }

    private fun runScan() {
        val ctx = context ?: return
        val b = _binding ?: return
        val container = ctx.graphiumContainer()
        b.scanProgress.isVisible = true
        b.rescanBtn.isEnabled = false
        b.statusText.text = "Analyzing storage, duplicates & large files..."

        viewLifecycleOwner.lifecycleScope.launch {
            recommendations = container.storageAnalyzer.generateCleanupRecommendations()
            duplicates = container.storageAnalyzer.findDuplicateFiles()
            largeFiles = container.storageAnalyzer.findLargeFiles()
            val bindingNow = _binding ?: return@launch
            bindingNow.scanProgress.isVisible = false
            bindingNow.rescanBtn.isEnabled = true
            renderCurrentTab()
        }
    }

    private fun renderCurrentTab() {
        val ctx = context ?: return
        val b = _binding ?: return
        val container = ctx.graphiumContainer()
        val nav = activity as? GraphiumNavigator
        val rows: List<ToolRowUi> = when (selectedTab) {
            0 -> {
                val totalReclaim = recommendations.sumOf { it.reclaimableBytes }
                b.statusText.text = "${recommendations.size} cleanup tip(s) • ${FormatUtils.formatFileSize(totalReclaim)} reclaimable"
                recommendations.map { rec ->
                    ToolRowUi(
                        id = rec.id,
                        title = rec.title,
                        subtitle = "${rec.subtitle} (${FormatUtils.formatFileSize(rec.reclaimableBytes)})",
                        actionLabel = if (rec.id == "trash_bin") "Empty" else "Clean",
                        onActionClick = {
                            confirmAndClean(rec)
                        }
                    )
                }
            }
            1 -> {
                val totalReclaim = duplicates.sumOf { it.reclaimableBytes }
                b.statusText.text = "${duplicates.size} duplicate group(s) • ${FormatUtils.formatFileSize(totalReclaim)} wasted"
                duplicates.map { group ->
                    val keeper = group.files.first()
                    val extras = group.files.drop(1)
                    ToolRowUi(
                        id = group.sha256,
                        title = "${keeper.name} (${group.files.size} copies)",
                        subtitle = "Each ${FormatUtils.formatFileSize(group.sizeBytes)} • SHA-256 ${group.sha256.take(12)}…",
                        actionLabel = "Keep 1",
                        onRowClick = { nav?.openFile(keeper) },
                        onActionClick = {
                            val dialogCtx = context ?: return@ToolRowUi
                            MaterialAlertDialogBuilder(dialogCtx)
                                .setTitle("Remove ${extras.size} duplicate(s)?")
                                .setMessage("Keeps oldest copy (${keeper.path}) and moves ${extras.size} duplicate(s) to Trash.")
                                .setPositiveButton("Move to Trash") { _, _ ->
                                    if (!isAdded || _binding == null) return@setPositiveButton
                                    viewLifecycleOwner.lifecycleScope.launch {
                                        container.fileOperations.moveToTrash(extras.map { it.path })
                                            .onSuccess {
                                                context?.let { c -> Toast.makeText(c, "Moved $it duplicate(s) to Trash", Toast.LENGTH_SHORT).show() }
                                                if (_binding != null) runScan()
                                            }
                                            .onFailure {
                                                context?.let { c -> Toast.makeText(c, it.message, Toast.LENGTH_SHORT).show() }
                                            }
                                    }
                                }
                                .setNegativeButton("Cancel", null)
                                .show()
                        }
                    )
                }
            }
            else -> {
                val totalSize = largeFiles.sumOf { it.sizeBytes }
                b.statusText.text = "${largeFiles.size} large file(s) • ${FormatUtils.formatFileSize(totalSize)}"
                largeFiles.map { file ->
                    ToolRowUi(
                        id = file.path,
                        title = file.name,
                        subtitle = "${FormatUtils.formatFileSize(file.sizeBytes)} • ${file.parentPath}",
                        actionLabel = "Trash",
                        onRowClick = { nav?.openFile(file) },
                        onActionClick = {
                            if (!isAdded || _binding == null) return@ToolRowUi
                            viewLifecycleOwner.lifecycleScope.launch {
                                container.fileOperations.moveToTrash(listOf(file.path))
                                    .onSuccess {
                                        context?.let { c -> Toast.makeText(c, "Moved to Trash", Toast.LENGTH_SHORT).show() }
                                        if (_binding != null) runScan()
                                    }
                            }
                        }
                    )
                }
            }
        }

        adapter.submitList(rows)
        b.emptyText.isVisible = rows.isEmpty()
        b.analyzerRecycler.isVisible = rows.isNotEmpty()
    }

    private fun confirmAndClean(rec: CleanupRecommendation) {
        val ctx = context ?: return
        val container = ctx.graphiumContainer()
        MaterialAlertDialogBuilder(ctx)
            .setTitle(rec.title)
            .setMessage("Proceed to clean ${rec.subtitle}?")
            .setPositiveButton("Clean") { _, _ ->
                if (!isAdded || _binding == null) return@setPositiveButton
                viewLifecycleOwner.lifecycleScope.launch {
                    val result = if (rec.id == "trash_bin") {
                        container.fileOperations.emptyTrash()
                    } else if (rec.id == "empty_folders") {
                        container.fileOperations.deletePermanently(rec.filePaths)
                    } else {
                        container.fileOperations.moveToTrash(rec.filePaths)
                    }
                    result.onSuccess { count ->
                        context?.let { c -> Toast.makeText(c, "Cleaned $count item(s)", Toast.LENGTH_SHORT).show() }
                        if (_binding != null) runScan()
                    }.onFailure { err ->
                        context?.let { c -> Toast.makeText(c, err.message ?: "Cleanup failed", Toast.LENGTH_SHORT).show() }
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }
}

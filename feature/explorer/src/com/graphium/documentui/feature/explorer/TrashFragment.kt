package com.graphium.documentui.feature.explorer

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.graphium.documentui.core.data.di.graphiumContainer
import com.graphium.documentui.core.designsystem.GraphiumNavigator
import com.graphium.documentui.core.model.FormatUtils
import com.graphium.documentui.core.model.TrashItem
import com.graphium.documentui.feature.explorer.databinding.FragmentTrashBinding
import com.graphium.documentui.feature.explorer.databinding.ItemTrashBinding
import kotlinx.coroutines.launch

class TrashFragment : Fragment() {

    private var _binding: FragmentTrashBinding? = null
    private val binding get() = _binding!!
    private lateinit var adapter: TrashAdapter

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentTrashBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val container = requireContext().graphiumContainer()

        binding.toolbar.setNavigationOnClickListener {
            (activity as? GraphiumNavigator)?.navigateBack()
        }

        adapter = TrashAdapter(
            onRestore = { item ->
                if (!isAdded || _binding == null) return@TrashAdapter
                viewLifecycleOwner.lifecycleScope.launch {
                    container.fileOperations.restoreFromTrash(item)
                        .onSuccess { _binding?.let { b -> Snackbar.make(b.root, "Restored ${item.displayName}", Snackbar.LENGTH_SHORT).show() } }
                        .onFailure { _binding?.let { b -> Snackbar.make(b.root, it.message ?: "Restore failed", Snackbar.LENGTH_SHORT).show() } }
                }
            },
            onPurge = { item ->
                if (!isAdded || _binding == null) return@TrashAdapter
                viewLifecycleOwner.lifecycleScope.launch {
                    container.fileOperations.deleteTrashItemPermanently(item)
                        .onSuccess { _binding?.let { b -> Snackbar.make(b.root, "Erased ${item.displayName}", Snackbar.LENGTH_SHORT).show() } }
                }
            }
        )

        binding.trashRecycler.layoutManager = LinearLayoutManager(requireContext())
        binding.trashRecycler.adapter = adapter

        binding.emptyTrashBtn.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Empty Recycle Bin?")
                .setMessage("All trashed files will be permanently erased.")
                .setPositiveButton("Empty") { _, _ ->
                    if (!isAdded || _binding == null) return@setPositiveButton
                    viewLifecycleOwner.lifecycleScope.launch {
                        container.fileOperations.emptyTrash()
                            .onSuccess { _binding?.let { b -> Snackbar.make(b.root, "Removed $it item(s)", Snackbar.LENGTH_SHORT).show() } }
                    }
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                container.fileOperations.trashItems.collect { list ->
                    val b = _binding ?: return@collect
                    adapter.submitList(list)
                    b.emptyStateText.isVisible = list.isEmpty()
                    b.emptyTrashBtn.isVisible = list.isNotEmpty()
                }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}

private class TrashAdapter(
    private val onRestore: (TrashItem) -> Unit,
    private val onPurge: (TrashItem) -> Unit
) : RecyclerView.Adapter<TrashAdapter.VH>() {

    private var items: List<TrashItem> = emptyList()

    fun submitList(list: List<TrashItem>) {
        items = list
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        return VH(ItemTrashBinding.inflate(LayoutInflater.from(parent.context), parent, false))
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        holder.binding.nameText.text = item.displayName
        holder.binding.metaText.text = "${FormatUtils.formatFileSize(item.sizeBytes)} • ${FormatUtils.formatShortDate(item.deletedAtMillis)}"
        holder.binding.pathText.text = item.originalPath
        holder.binding.restoreBtn.setOnClickListener { onRestore(item) }
        holder.binding.purgeBtn.setOnClickListener { onPurge(item) }
    }

    override fun getItemCount(): Int = items.size

    class VH(val binding: ItemTrashBinding) : RecyclerView.ViewHolder(binding.root)
}

package com.graphium.documentui.feature.tools

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.graphium.documentui.feature.tools.databinding.ItemToolRowBinding
import java.io.File
import java.io.FileOutputStream

data class ToolRowUi(
    val id: String,
    val title: String,
    val subtitle: String,
    val actionLabel: String? = null,
    val onRowClick: (() -> Unit)? = null,
    val onActionClick: (() -> Unit)? = null
)

internal class ToolRowAdapter : RecyclerView.Adapter<ToolRowAdapter.VH>() {

    private var items: List<ToolRowUi> = emptyList()

    fun submitList(newItems: List<ToolRowUi>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemToolRowBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        holder.binding.rowTitle.text = item.title
        holder.binding.rowSubtitle.text = item.subtitle
        holder.binding.rowActionBtn.isVisible = item.actionLabel != null
        holder.binding.rowActionBtn.text = item.actionLabel.orEmpty()
        holder.binding.rowActionBtn.setOnClickListener { item.onActionClick?.invoke() }
        holder.binding.root.setOnClickListener { item.onRowClick?.invoke() }
    }

    override fun getItemCount(): Int = items.size

    class VH(val binding: ItemToolRowBinding) : RecyclerView.ViewHolder(binding.root)
}

internal object UriStagingHelper {
    fun stageUriToCache(context: Context, uri: Uri, folderName: String): File? {
        val dir = File(context.cacheDir, folderName).apply { mkdirs() }
        val displayName = resolveDisplayName(context, uri) ?: "file_${System.currentTimeMillis()}"
        val dest = File(dir, displayName)
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(dest).use { output -> input.copyTo(output, bufferSize = 32 * 1024) }
            } ?: return null
            dest
        }.getOrNull()
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }
}

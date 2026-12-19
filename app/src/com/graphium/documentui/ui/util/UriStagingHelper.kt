package com.graphium.documentui.ui.util

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

object ComposeUriStagingHelper {
    suspend fun stageUriToCache(context: Context, uri: Uri, folderName: String): File? =
        withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, folderName).apply { mkdirs() }
            val displayName = resolveDisplayName(context, uri) ?: "file_${System.currentTimeMillis()}"
            val sanitized = displayName.replace(Regex("[\\\\/:*?\"<>|]"), "_")
            val dest = File(dir, sanitized)
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(dest).use { output -> input.copyTo(output, bufferSize = 32 * 1024) }
                } ?: return@withContext null
                dest
            }.getOrNull()
        }

    private fun resolveDisplayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()
}

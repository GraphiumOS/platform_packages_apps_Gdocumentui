package com.graphium.documentui.core.data.tools

import android.os.Environment
import com.graphium.documentui.core.data.db.GraphiumDatabase
import com.graphium.documentui.core.data.storage.StorageRepository.Companion.toDocumentItem
import com.graphium.documentui.core.model.CleanupRecommendation
import com.graphium.documentui.core.model.DocumentItem
import com.graphium.documentui.core.model.DuplicateGroup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

class StorageAnalyzer(private val database: GraphiumDatabase) {

    /**
     * Memory-efficient 3-stage duplicate detector:
     * 1. Group files with identical byte size (> 1 KB)
     * 2. Group by quick 8 KB head+tail SHA-256 fingerprint
     * 3. Confirm exact equality with full streaming SHA-256 hash
     */
    suspend fun findDuplicateFiles(maxCandidates: Int = 2500): List<DuplicateGroup> = withContext(Dispatchers.IO) {
        val candidates = collectAllReadableFiles(maxCandidates)
            .filter { it.isFile && it.length() > 1024L }

        val bySize = candidates.groupBy { it.length() }.filterValues { it.size > 1 }
        val byPartialHash = mutableMapOf<String, MutableList<File>>()
        for ((size, group) in bySize) {
            for (file in group) {
                val partial = runCatching { partialHash(file, size) }.getOrNull() ?: continue
                byPartialHash.getOrPut("$size:$partial") { mutableListOf() }.add(file)
            }
        }

        val fullGroups = mutableMapOf<String, MutableList<File>>()
        for (partialGroup in byPartialHash.values) {
            if (partialGroup.size < 2) continue
            for (file in partialGroup) {
                val sha = runCatching { fullSha256(file) }.getOrNull() ?: continue
                fullGroups.getOrPut(sha) { mutableListOf() }.add(file)
            }
        }

        fullGroups.entries
            .filter { it.value.size > 1 }
            .map { (sha, files) ->
                val sorted = files.sortedBy { it.lastModified() }
                DuplicateGroup(
                    sha256 = sha,
                    sizeBytes = sorted.first().length(),
                    files = sorted.map { it.toDocumentItem() }
                )
            }
            .sortedByDescending { it.reclaimableBytes }
    }

    suspend fun findLargeFiles(minSizeBytes: Long = 25L * 1024L * 1024L): List<DocumentItem> =
        withContext(Dispatchers.IO) {
            val fromIndex = database.indexedFileDao().getLargeFiles(minSizeBytes, limit = 150)
                .mapNotNull { entity ->
                    val f = File(entity.path)
                    if (f.exists()) entity.toDocumentItem(false) else null
                }
            if (fromIndex.isNotEmpty()) return@withContext fromIndex

            collectAllReadableFiles(3000)
                .filter { it.isFile && it.length() >= minSizeBytes }
                .sortedByDescending { it.length() }
                .take(150)
                .map { it.toDocumentItem() }
        }

    suspend fun generateCleanupRecommendations(): List<CleanupRecommendation> = withContext(Dispatchers.IO) {
        val recommendations = mutableListOf<CleanupRecommendation>()
        val files = collectAllReadableFiles(3000)

        // 1. Old/temp/log files
        val tempExtensions = setOf("tmp", "temp", "bak", "log", "cache", "dmp")
        val tempFiles = files.filter { it.isFile && it.extension.lowercase() in tempExtensions }
        if (tempFiles.isNotEmpty()) {
            recommendations += CleanupRecommendation(
                id = "temp_logs",
                title = "Temporary & Log Files",
                subtitle = "${tempFiles.size} disposable temp, cache or log files",
                reclaimableBytes = tempFiles.sumOf { it.length() },
                filePaths = tempFiles.map { it.absolutePath }
            )
        }

        // 2. Installer APKs
        val apkFiles = files.filter { it.isFile && it.extension.equals("apk", ignoreCase = true) }
        if (apkFiles.isNotEmpty()) {
            recommendations += CleanupRecommendation(
                id = "apk_installers",
                title = "APK Installers",
                subtitle = "${apkFiles.size} package installers that may no longer be needed",
                reclaimableBytes = apkFiles.sumOf { it.length() },
                filePaths = apkFiles.map { it.absolutePath }
            )
        }

        // 3. Empty directories
        val root = Environment.getExternalStorageDirectory()
        val emptyDirs = mutableListOf<File>()
        if (root.exists() && root.canRead()) {
            val ignored = setOf("Android", "DCIM", "Download", "Documents", "Pictures", "Movies", "Music")
            root.listFiles().orEmpty()
                .filter { it.isDirectory && !it.name.startsWith(".") && it.name !in ignored }
                .forEach { top ->
                    top.walkBottomUp().maxDepth(4).forEach { dir ->
                        if (dir.isDirectory && dir.list()?.isEmpty() == true) {
                            emptyDirs += dir
                        }
                    }
                }
        }
        if (emptyDirs.isNotEmpty()) {
            recommendations += CleanupRecommendation(
                id = "empty_folders",
                title = "Empty Folders",
                subtitle = "${emptyDirs.size} empty directories cluttering storage",
                reclaimableBytes = 0L,
                filePaths = emptyDirs.map { it.absolutePath }
            )
        }

        // 4. Trash items
        val trash = database.trashDao().getAll()
        if (trash.isNotEmpty()) {
            recommendations += CleanupRecommendation(
                id = "trash_bin",
                title = "Recycle Bin Items",
                subtitle = "${trash.size} deleted items waiting in Trash",
                reclaimableBytes = trash.sumOf { it.sizeBytes },
                filePaths = emptyList()
            )
        }

        recommendations.sortedByDescending { it.reclaimableBytes }
    }

    private suspend fun collectAllReadableFiles(limit: Int): List<File> {
        val indexed = database.indexedFileDao().getAllFiles()
        if (indexed.isNotEmpty()) {
            return indexed.asSequence()
                .map { File(it.path) }
                .filter { it.exists() && it.canRead() }
                .take(limit)
                .toList()
        }
        val root = Environment.getExternalStorageDirectory()
        if (!root.exists() || !root.canRead()) return emptyList()
        val collected = mutableListOf<File>()
        fun walk(dir: File, depth: Int) {
            if (depth > 6 || collected.size >= limit) return
            val children = dir.listFiles() ?: return
            for (c in children) {
                if (collected.size >= limit) return
                if (c.isDirectory) {
                    if (c.absolutePath.endsWith("/Android/data") || c.absolutePath.endsWith("/Android/obb")) continue
                    walk(c, depth + 1)
                } else if (c.canRead()) {
                    collected += c
                }
            }
        }
        walk(root, 0)
        return collected
    }

    private fun partialHash(file: File, size: Long): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val chunk = ByteArray(4096)
        FileInputStream(file).use { fis ->
            val headRead = fis.read(chunk)
            if (headRead > 0) digest.update(chunk, 0, headRead)
            val skip = (size - 8192L).coerceAtLeast(0L)
            if (skip > 0) {
                fis.skip(skip)
                val tailRead = fis.read(chunk)
                if (tailRead > 0) digest.update(chunk, 0, tailRead)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun fullSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(32 * 1024)
        FileInputStream(file).use { fis ->
            var read = fis.read(buffer)
            while (read != -1) {
                digest.update(buffer, 0, read)
                read = fis.read(buffer)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

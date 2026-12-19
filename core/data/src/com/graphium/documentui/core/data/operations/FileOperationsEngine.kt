package com.graphium.documentui.core.data.operations

import android.content.Context
import android.media.MediaScannerConnection
import com.graphium.documentui.core.data.db.GraphiumDatabase
import com.graphium.documentui.core.data.db.TrashEntity
import com.graphium.documentui.core.model.BatchRenameSpec
import com.graphium.documentui.core.model.ClipboardOperation
import com.graphium.documentui.core.model.ClipboardState
import com.graphium.documentui.core.model.FileHashes
import com.graphium.documentui.core.model.FileTypeRegistry
import com.graphium.documentui.core.model.TransferStatus
import com.graphium.documentui.core.model.TransferTask
import com.graphium.documentui.core.model.TrashItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.util.UUID

enum class OverwritePolicy {
    RENAME_AUTO,
    OVERWRITE,
    SKIP
}

class FileOperationsEngine(
    private val context: Context,
    private val database: GraphiumDatabase,
    private val archiveEngine: ArchiveEngine,
    private val notificationManager: TransferNotificationManager
) {
    private val _clipboard = MutableStateFlow(ClipboardState())
    val clipboard: StateFlow<ClipboardState> = _clipboard.asStateFlow()

    private val _transfers = MutableStateFlow<List<TransferTask>>(emptyList())
    val transfers: StateFlow<List<TransferTask>> = _transfers.asStateFlow()

    val trashItems: Flow<List<TrashItem>> = database.trashDao().observeAll().map { list ->
        list.map {
            TrashItem(
                id = it.id,
                originalPath = it.originalPath,
                trashPath = it.trashPath,
                displayName = it.displayName,
                sizeBytes = it.sizeBytes,
                deletedAtMillis = it.deletedAtMillis,
                mimeType = it.mimeType,
                isDirectory = it.isDirectory
            )
        }
    }

    private fun trashRoot(): File = File(context.filesDir, "graphium_trash").apply { mkdirs() }

    fun setClipboard(operation: ClipboardOperation, paths: List<String>) {
        _clipboard.value = ClipboardState(operation = operation, paths = paths.distinct())
    }

    fun clearClipboard() {
        _clipboard.value = ClipboardState()
    }

    fun dismissTransfer(taskId: String) {
        _transfers.update { list -> list.filterNot { it.id == taskId } }
        notificationManager.cancel(taskId)
    }

    private fun publishTransfer(task: TransferTask) {
        _transfers.update { current ->
            val filtered = current.filterNot { it.id == task.id }
            listOf(task) + filtered.take(4)
        }
        notificationManager.updateNotification(task)
    }

    suspend fun createFolder(parentPath: String, folderName: String): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanName = folderName.trim()
            require(cleanName.isNotEmpty() && !cleanName.contains('/')) { "Invalid folder name" }
            val target = File(parentPath, cleanName)
            require(!target.exists()) { "A file or folder with that name already exists" }
            require(target.mkdirs()) { "Unable to create folder in this location" }
            target
        }
    }

    suspend fun createFile(parentPath: String, fileName: String, initialContent: String = ""): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val cleanName = fileName.trim()
                require(cleanName.isNotEmpty() && !cleanName.contains('/')) { "Invalid file name" }
                val target = File(parentPath, cleanName)
                require(!target.exists()) { "A file or folder with that name already exists" }
                target.parentFile?.mkdirs()
                target.writeText(initialContent)
                scanMedia(listOf(target.absolutePath))
                target
            }
        }

    suspend fun rename(path: String, newName: String): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val source = File(path)
            require(source.exists()) { "Source does not exist" }
            val clean = newName.trim()
            require(clean.isNotEmpty() && !clean.contains('/')) { "Invalid name" }
            val dest = File(source.parentFile, clean)
            require(!dest.exists()) { "Target name already exists" }
            require(source.renameTo(dest)) { "Rename failed — check folder permissions" }
            database.indexedFileDao().deleteByPath(path)
            scanMedia(listOf(dest.absolutePath))
            dest
        }
    }

    suspend fun batchRename(paths: List<String>, spec: BatchRenameSpec): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            var renamed = 0
            paths.forEachIndexed { index, path ->
                val file = File(path)
                if (!file.exists()) return@forEachIndexed
                val baseName = if (file.isDirectory) file.name else file.nameWithoutExtension
                val ext = if (file.isDirectory || file.extension.isEmpty()) "" else ".${file.extension}"
                var transformed = baseName
                if (spec.findText.isNotEmpty()) {
                    transformed = transformed.replace(spec.findText, spec.replaceText)
                }
                val seq = if (spec.appendSequence) "_${spec.startIndex + index}" else ""
                val newName = "${spec.prefix}$transformed${spec.suffix}$seq$ext".trim()
                if (newName.isNotEmpty() && newName != file.name) {
                    val dest = resolveUniqueTarget(file.parentFile ?: return@forEachIndexed, newName)
                    if (file.renameTo(dest)) {
                        database.indexedFileDao().deleteByPath(path)
                        renamed++
                    }
                }
            }
            renamed
        }
    }

    suspend fun pasteClipboard(
        destinationDirPath: String,
        policy: OverwritePolicy = OverwritePolicy.RENAME_AUTO
    ): Result<Int> {
        val clip = _clipboard.value
        if (!clip.isActive) return Result.success(0)
        val result = when (clip.operation) {
            ClipboardOperation.COPY -> copyItems(clip.paths, destinationDirPath, policy)
            ClipboardOperation.MOVE -> moveItems(clip.paths, destinationDirPath, policy)
        }
        if (result.isSuccess && clip.operation == ClipboardOperation.MOVE) {
            clearClipboard()
        }
        return result
    }

    suspend fun copyItems(
        sourcePaths: List<String>,
        destinationDirPath: String,
        policy: OverwritePolicy = OverwritePolicy.RENAME_AUTO
    ): Result<Int> = withContext(Dispatchers.IO) {
        val taskId = UUID.randomUUID().toString()
        val total = sourcePaths.size.coerceAtLeast(1)
        runCatching {
            val destDir = File(destinationDirPath)
            require(destDir.exists() && destDir.isDirectory) { "Invalid destination folder" }
            var copied = 0
            val scannedPaths = mutableListOf<String>()
            sourcePaths.forEachIndexed { idx, srcPath ->
                val src = File(srcPath)
                if (!src.exists()) return@forEachIndexed
                publishTransfer(
                    TransferTask(
                        id = taskId,
                        title = "Copying ${src.name}",
                        subtitle = "${idx + 1} of $total items",
                        progress = idx.toFloat() / total.toFloat(),
                        processedItems = idx,
                        totalItems = total
                    )
                )
                val target = resolveTarget(destDir, src.name, policy) ?: return@forEachIndexed
                if (src.canonicalPath == target.canonicalPath) return@forEachIndexed
                if (src.isDirectory) {
                    src.copyRecursively(target, overwrite = true)
                } else {
                    src.copyTo(target, overwrite = true)
                }
                scannedPaths += target.absolutePath
                copied++
            }
            scanMedia(scannedPaths)
            publishTransfer(
                TransferTask(
                    id = taskId,
                    title = "Copied $copied item(s)",
                    subtitle = "Saved to ${destDir.name}",
                    progress = 1f,
                    processedItems = copied,
                    totalItems = total,
                    status = TransferStatus.COMPLETED
                )
            )
            copied
        }.onFailure { err ->
            publishTransfer(
                TransferTask(
                    id = taskId,
                    title = "Copy failed",
                    subtitle = err.message ?: "Permission denied",
                    progress = 0f,
                    processedItems = 0,
                    totalItems = total,
                    status = TransferStatus.FAILED
                )
            )
        }
    }

    suspend fun moveItems(
        sourcePaths: List<String>,
        destinationDirPath: String,
        policy: OverwritePolicy = OverwritePolicy.RENAME_AUTO
    ): Result<Int> = withContext(Dispatchers.IO) {
        val taskId = UUID.randomUUID().toString()
        val total = sourcePaths.size.coerceAtLeast(1)
        runCatching {
            val destDir = File(destinationDirPath)
            require(destDir.exists() && destDir.isDirectory) { "Invalid destination folder" }
            var moved = 0
            val scannedPaths = mutableListOf<String>()
            sourcePaths.forEachIndexed { idx, srcPath ->
                val src = File(srcPath)
                if (!src.exists()) return@forEachIndexed
                publishTransfer(
                    TransferTask(
                        id = taskId,
                        title = "Moving ${src.name}",
                        subtitle = "${idx + 1} of $total items",
                        progress = idx.toFloat() / total.toFloat(),
                        processedItems = idx,
                        totalItems = total
                    )
                )
                val target = resolveTarget(destDir, src.name, policy) ?: return@forEachIndexed
                if (src.canonicalPath == target.canonicalPath) return@forEachIndexed
                val fastMoved = if (!target.exists()) src.renameTo(target) else false
                if (!fastMoved) {
                    if (src.isDirectory) {
                        src.copyRecursively(target, overwrite = true)
                        src.deleteRecursively()
                    } else {
                        src.copyTo(target, overwrite = true)
                        src.delete()
                    }
                }
                database.indexedFileDao().deleteByPrefix(srcPath)
                scannedPaths += target.absolutePath
                moved++
            }
            scanMedia(scannedPaths)
            publishTransfer(
                TransferTask(
                    id = taskId,
                    title = "Moved $moved item(s)",
                    subtitle = "Moved to ${destDir.name}",
                    progress = 1f,
                    processedItems = moved,
                    totalItems = total,
                    status = TransferStatus.COMPLETED
                )
            )
            moved
        }.onFailure { err ->
            publishTransfer(
                TransferTask(
                    id = taskId,
                    title = "Move failed",
                    subtitle = err.message ?: "Operation error",
                    progress = 0f,
                    processedItems = 0,
                    totalItems = total,
                    status = TransferStatus.FAILED
                )
            )
        }
    }

    suspend fun moveToTrash(paths: List<String>): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val root = trashRoot()
            var count = 0
            paths.forEach { path ->
                val src = File(path)
                if (!src.exists()) return@forEach
                val uniqueTrashName = "${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}_${src.name}"
                val dest = File(root, uniqueTrashName)
                val size = computeSize(src)
                val isDir = src.isDirectory
                val moved = src.renameTo(dest)
                if (!moved) {
                    if (isDir) {
                        src.copyRecursively(dest, overwrite = true)
                        src.deleteRecursively()
                    } else {
                        src.copyTo(dest, overwrite = true)
                        src.delete()
                    }
                }
                database.trashDao().insert(
                    TrashEntity(
                        originalPath = path,
                        trashPath = dest.absolutePath,
                        displayName = src.name,
                        sizeBytes = size,
                        deletedAtMillis = System.currentTimeMillis(),
                        mimeType = if (isDir) "vnd.android.document/directory"
                        else FileTypeRegistry.mimeTypeForExtension(FileTypeRegistry.extensionFromName(src.name)),
                        isDirectory = isDir
                    )
                )
                database.indexedFileDao().deleteByPrefix(path)
                database.favoriteDao().deleteByPath(path)
                count++
            }
            count
        }
    }

    suspend fun restoreFromTrash(item: TrashItem): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val trashFile = File(item.trashPath)
            require(trashFile.exists()) { "Trash file is no longer available" }
            val original = File(item.originalPath)
            original.parentFile?.mkdirs()
            val target = if (original.exists()) {
                resolveUniqueTarget(original.parentFile ?: trashRoot(), original.name)
            } else {
                original
            }
            val moved = trashFile.renameTo(target)
            if (!moved) {
                if (trashFile.isDirectory) {
                    trashFile.copyRecursively(target, overwrite = true)
                    trashFile.deleteRecursively()
                } else {
                    trashFile.copyTo(target, overwrite = true)
                    trashFile.delete()
                }
            }
            database.trashDao().deleteById(item.id)
            scanMedia(listOf(target.absolutePath))
            target
        }
    }

    suspend fun deleteTrashItemPermanently(item: TrashItem): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            File(item.trashPath).deleteRecursively()
            database.trashDao().deleteById(item.id)
        }
    }

    suspend fun emptyTrash(): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val items = database.trashDao().getAll()
            items.forEach { File(it.trashPath).deleteRecursively() }
            database.trashDao().clearAll()
            items.size
        }
    }

    suspend fun deletePermanently(paths: List<String>): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            var deleted = 0
            paths.forEach { path ->
                val file = File(path)
                if (file.exists() && file.deleteRecursively()) {
                    database.indexedFileDao().deleteByPrefix(path)
                    database.favoriteDao().deleteByPath(path)
                    deleted++
                }
            }
            deleted
        }
    }

    suspend fun compressItems(paths: List<String>, destinationDir: String, archiveName: String): Result<File> {
        val taskId = UUID.randomUUID().toString()
        val cleanName = if (archiveName.endsWith(".zip", ignoreCase = true)) archiveName else "$archiveName.zip"
        val outFile = resolveUniqueTarget(File(destinationDir), cleanName)
        return archiveEngine.compressToZip(
            sources = paths.map { File(it) },
            outputZip = outFile
        ) { progress, currentName ->
            publishTransfer(
                TransferTask(
                    id = taskId,
                    title = "Compressing $cleanName",
                    subtitle = currentName,
                    progress = progress,
                    processedItems = (progress * paths.size).toInt(),
                    totalItems = paths.size
                )
            )
        }.onSuccess { file ->
            scanMedia(listOf(file.absolutePath))
            publishTransfer(
                TransferTask(
                    id = taskId,
                    title = "Archive created",
                    subtitle = file.name,
                    progress = 1f,
                    processedItems = paths.size,
                    totalItems = paths.size,
                    status = TransferStatus.COMPLETED
                )
            )
        }.onFailure { err ->
            publishTransfer(
                TransferTask(
                    id = taskId,
                    title = "Compression failed",
                    subtitle = err.message ?: "Error",
                    progress = 0f,
                    processedItems = 0,
                    totalItems = paths.size,
                    status = TransferStatus.FAILED
                )
            )
        }
    }

    suspend fun extractArchive(archivePath: String, destinationDir: String): Result<File> {
        val taskId = UUID.randomUUID().toString()
        val archiveFile = File(archivePath)
        val folderName = archiveFile.nameWithoutExtension.ifBlank { "extracted" }
        val targetDir = resolveUniqueTarget(File(destinationDir), folderName)
        return archiveEngine.extractArchive(archiveFile, targetDir) { progress, currentEntry ->
            publishTransfer(
                TransferTask(
                    id = taskId,
                    title = "Extracting ${archiveFile.name}",
                    subtitle = currentEntry,
                    progress = progress,
                    processedItems = 0,
                    totalItems = 100
                )
            )
        }.onSuccess { dir ->
            publishTransfer(
                TransferTask(
                    id = taskId,
                    title = "Extracted ${archiveFile.name}",
                    subtitle = "To ${dir.name}",
                    progress = 1f,
                    processedItems = 100,
                    totalItems = 100,
                    status = TransferStatus.COMPLETED
                )
            )
        }.onFailure { err ->
            publishTransfer(
                TransferTask(
                    id = taskId,
                    title = "Extraction failed",
                    subtitle = err.message ?: "Error",
                    progress = 0f,
                    processedItems = 0,
                    totalItems = 1,
                    status = TransferStatus.FAILED
                )
            )
        }
    }

    suspend fun computeHashes(filePath: String): Result<FileHashes> = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(filePath)
            require(file.exists() && file.isFile) { "Cannot hash directory or missing file" }
            val md5 = MessageDigest.getInstance("MD5")
            val sha1 = MessageDigest.getInstance("SHA-1")
            val sha256 = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(32 * 1024)
            FileInputStream(file).use { fis ->
                var read = fis.read(buffer)
                while (read != -1) {
                    md5.update(buffer, 0, read)
                    sha1.update(buffer, 0, read)
                    sha256.update(buffer, 0, read)
                    read = fis.read(buffer)
                }
            }
            FileHashes(
                md5 = md5.digest().toHex(),
                sha1 = sha1.digest().toHex(),
                sha256 = sha256.digest().toHex()
            )
        }
    }

    private fun resolveTarget(destDir: File, name: String, policy: OverwritePolicy): File? {
        val candidate = File(destDir, name)
        if (!candidate.exists()) return candidate
        return when (policy) {
            OverwritePolicy.OVERWRITE -> candidate
            OverwritePolicy.SKIP -> null
            OverwritePolicy.RENAME_AUTO -> resolveUniqueTarget(destDir, name)
        }
    }

    private fun resolveUniqueTarget(destDir: File, name: String): File {
        var candidate = File(destDir, name)
        if (!candidate.exists()) return candidate
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var counter = 1
        while (candidate.exists()) {
            candidate = File(destDir, "$base ($counter)$ext")
            counter++
        }
        return candidate
    }

    private fun computeSize(file: File): Long {
        if (!file.exists()) return 0L
        if (file.isFile) return file.length()
        return file.walkTopDown().maxDepth(8).filter { it.isFile }.sumOf { it.length() }
    }

    private fun scanMedia(paths: List<String>) {
        if (paths.isEmpty()) return
        runCatching {
            MediaScannerConnection.scanFile(context, paths.toTypedArray(), null, null)
        }
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}

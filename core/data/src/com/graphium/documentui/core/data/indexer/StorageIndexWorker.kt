package com.graphium.documentui.core.data.indexer

import android.content.Context
import android.os.Environment
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.graphium.documentui.core.data.db.GraphiumDatabase
import com.graphium.documentui.core.data.db.IndexedFileEntity
import com.graphium.documentui.core.data.preferences.UserPreferencesRepository
import com.graphium.documentui.core.model.FileTypeRegistry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import java.io.File
import java.util.concurrent.TimeUnit

data class IndexingStatus(
    val isIndexing: Boolean = false,
    val scannedFiles: Int = 0,
    val lastCompletedMillis: Long = 0L
)

/**
 * Battery- and memory-efficient incremental storage indexer backed by WorkManager & Room.
 * Respects Android scoped storage restrictions by skipping protected Android/data and Android/obb paths.
 */
class StorageIndexWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val db = GraphiumDatabase.getInstance(applicationContext)
        val prefs = UserPreferencesRepository(applicationContext).preferencesFlow.first()
        val dao = db.indexedFileDao()

        val root = Environment.getExternalStorageDirectory()
        if (!root.exists() || !root.canRead()) {
            return Result.success()
        }

        _status.value = _status.value.copy(isIndexing = true, scannedFiles = 0)
        val batch = ArrayList<IndexedFileEntity>(150)
        var scanned = 0
        val maxFiles = 15_000

        suspend fun flushBatch() {
            if (batch.isNotEmpty()) {
                dao.upsertAll(batch.toList())
                batch.clear()
            }
        }

        suspend fun walk(dir: File, depth: Int) {
            if (isStopped || depth > 9 || scanned >= maxFiles) return
            val children = dir.listFiles() ?: return
            for (child in children) {
                if (isStopped || scanned >= maxFiles) return
                val absPath = child.absolutePath
                if (child.isDirectory && isProtectedDirectory(absPath)) continue

                val isDir = child.isDirectory
                val name = child.name
                val ext = if (isDir) "" else FileTypeRegistry.extensionFromName(name)
                val isHidden = name.startsWith(".")
                val modTime = child.lastModified()
                val size = if (isDir) 0L else child.length()

                // Incremental skip check for unchanged files
                val existing = dao.getByPath(absPath)
                val unchanged = existing != null &&
                    existing.lastModifiedMillis == modTime &&
                    existing.sizeBytes == size

                if (!unchanged) {
                    val snippet = if (!isDir && prefs.contentIndexingEnabled && size in 1..256_000L && FileTypeRegistry.isTextIndexable(ext)) {
                        runCatching {
                            child.bufferedReader().use { reader ->
                                val buf = CharArray(3072)
                                val count = reader.read(buf)
                                if (count > 0) String(buf, 0, count) else ""
                            }
                        }.getOrDefault("")
                    } else {
                        ""
                    }

                    batch += IndexedFileEntity(
                        path = absPath,
                        name = name,
                        parentPath = child.parent.orEmpty(),
                        isDirectory = isDir,
                        sizeBytes = size,
                        lastModifiedMillis = modTime,
                        extension = ext,
                        mimeType = if (isDir) "vnd.android.document/directory" else FileTypeRegistry.mimeTypeForExtension(ext),
                        category = FileTypeRegistry.categoryFor(ext, isHidden).name,
                        isHidden = isHidden,
                        contentSnippet = snippet
                    )
                    if (batch.size >= 150) {
                        flushBatch()
                    }
                }

                scanned++
                if (scanned % 100 == 0) {
                    _status.value = _status.value.copy(scannedFiles = scanned)
                }

                if (isDir) {
                    walk(child, depth + 1)
                }
            }
        }

        return try {
            walk(root, 0)
            flushBatch()
            _status.value = IndexingStatus(
                isIndexing = false,
                scannedFiles = scanned,
                lastCompletedMillis = System.currentTimeMillis()
            )
            Result.success()
        } catch (_: Throwable) {
            _status.value = _status.value.copy(isIndexing = false)
            Result.retry()
        }
    }

    private fun isProtectedDirectory(path: String): Boolean {
        val normalized = path.replace('\\', '/')
        return normalized.endsWith("/Android/data") ||
            normalized.endsWith("/Android/obb") ||
            normalized.contains("/.thumbnails")
    }

    companion object {
        private const val PERIODIC_WORK_NAME = "graphium_periodic_storage_index"
        private const val IMMEDIATE_WORK_NAME = "graphium_immediate_storage_index"

        private val _status = MutableStateFlow(IndexingStatus())
        val status: StateFlow<IndexingStatus> = _status.asStateFlow()

        fun schedulePeriodic(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiresBatteryNotLow(true)
                .build()
            val request = PeriodicWorkRequestBuilder<StorageIndexWorker>(6, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }

        fun enqueueImmediate(context: Context) {
            val request = OneTimeWorkRequestBuilder<StorageIndexWorker>().build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                IMMEDIATE_WORK_NAME,
                ExistingWorkPolicy.KEEP,
                request
            )
        }
    }
}

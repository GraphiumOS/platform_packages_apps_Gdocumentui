package com.graphium.documentui.core.data.storage

import android.app.usage.StorageStatsManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import com.graphium.documentui.core.data.db.FavoriteEntity
import com.graphium.documentui.core.data.db.GraphiumDatabase
import com.graphium.documentui.core.data.db.IndexedFileEntity
import com.graphium.documentui.core.data.db.RecentSearchEntity
import com.graphium.documentui.core.data.preferences.UserPreferencesRepository
import com.graphium.documentui.core.model.DocumentItem
import com.graphium.documentui.core.model.FileCategory
import com.graphium.documentui.core.model.FileTypeRegistry
import com.graphium.documentui.core.model.SearchFilter
import com.graphium.documentui.core.model.StorageBreakdown
import com.graphium.documentui.core.model.StorageVolumeInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File

data class QuickFolderShortcut(
    val id: String,
    val label: String,
    val path: String,
    val exists: Boolean
)

class StorageRepository(
    private val context: Context,
    private val database: GraphiumDatabase,
    private val preferencesRepository: UserPreferencesRepository
) {
    val favoritesFlow: Flow<List<DocumentItem>> = database.favoriteDao().observeAll().map { entities ->
        entities.mapNotNull { fav ->
            val file = File(fav.path)
            if (file.exists()) file.toDocumentItem(isFavorite = true) else null
        }
    }

    val recentSearchesFlow: Flow<List<String>> = database.recentSearchDao().observeRecent().map { list ->
        list.map { it.searchQuery }
    }

    val indexedCountFlow: Flow<Int> = database.indexedFileDao().observeIndexedCount()

    fun getPrimaryStorageRoot(): String = Environment.getExternalStorageDirectory().absolutePath

    suspend fun getStorageVolumes(): List<StorageVolumeInfo> = withContext(Dispatchers.IO) {
        val volumes = mutableListOf<StorageVolumeInfo>()
        val primaryRoot = Environment.getExternalStorageDirectory()
        val primaryStat = getPrimaryStorageSpace()
        volumes += StorageVolumeInfo(
            id = "primary",
            label = "Internal Storage",
            rootPath = primaryRoot.absolutePath,
            totalBytes = primaryStat.first,
            freeBytes = primaryStat.second,
            isRemovable = false,
            isPrimary = true
        )

        val storageManager = context.getSystemService(Context.STORAGE_SERVICE) as StorageManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            storageManager.storageVolumes.forEach { vol ->
                val dir = vol.directory
                if (dir != null && dir.absolutePath != primaryRoot.absolutePath && dir.canRead()) {
                    val stat = safeStatFs(dir.absolutePath)
                    volumes += StorageVolumeInfo(
                        id = vol.uuid ?: dir.absolutePath,
                        label = vol.getDescription(context).ifBlank { dir.name },
                        rootPath = dir.absolutePath,
                        totalBytes = stat.first,
                        freeBytes = stat.second,
                        isRemovable = vol.isRemovable,
                        isPrimary = vol.isPrimary
                    )
                }
            }
        }

        // Mounted SAF trees
        val safUris = preferencesRepository.safTreeUrisFlow.first()
        safUris.forEach { uriStr ->
            val doc = runCatching { DocumentFile.fromTreeUri(context, Uri.parse(uriStr)) }.getOrNull()
            if (doc != null && doc.exists() && doc.canRead()) {
                volumes += StorageVolumeInfo(
                    id = "saf:$uriStr",
                    label = doc.name ?: "External Folder (SAF)",
                    rootPath = uriStr,
                    totalBytes = 0L,
                    freeBytes = 0L,
                    isRemovable = true,
                    isPrimary = false,
                    isSafTree = true,
                    safUri = uriStr
                )
            }
        }

        volumes
    }

    fun getQuickFolders(): List<QuickFolderShortcut> {
        val root = Environment.getExternalStorageDirectory()
        val specs = listOf(
            "downloads" to ("Downloads" to File(root, Environment.DIRECTORY_DOWNLOADS)),
            "documents" to ("Documents" to File(root, Environment.DIRECTORY_DOCUMENTS)),
            "pictures" to ("Pictures" to File(root, Environment.DIRECTORY_PICTURES)),
            "movies" to ("Movies" to File(root, Environment.DIRECTORY_MOVIES)),
            "music" to ("Music" to File(root, Environment.DIRECTORY_MUSIC)),
            "dcim" to ("DCIM" to File(root, Environment.DIRECTORY_DCIM)),
            "android_media" to ("Android/media" to File(root, "Android/media"))
        )
        return specs.map { (id, pair) ->
            QuickFolderShortcut(
                id = id,
                label = pair.first,
                path = pair.second.absolutePath,
                exists = pair.second.exists()
            )
        }
    }

    suspend fun listDirectory(
        directoryPath: String,
        includeHidden: Boolean
    ): Result<List<DocumentItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val favoritePaths = database.favoriteDao().getAllPaths().toHashSet()
            if (directoryPath.startsWith("content://")) {
                listSafDirectory(directoryPath, includeHidden, favoritePaths)
            } else {
                val dir = File(directoryPath)
                if (!dir.exists() || !dir.isDirectory) {
                    return@runCatching emptyList()
                }
                val children = dir.listFiles() ?: return@runCatching emptyList()
                children.asSequence()
                    .filter { includeHidden || !it.name.startsWith(".") }
                    .map { it.toDocumentItem(isFavorite = favoritePaths.contains(it.absolutePath)) }
                    .toList()
            }
        }
    }

    private fun listSafDirectory(
        treeUriString: String,
        includeHidden: Boolean,
        favoritePaths: Set<String>
    ): List<DocumentItem> {
        val rootDoc = DocumentFile.fromTreeUri(context, Uri.parse(treeUriString)) ?: return emptyList()
        return rootDoc.listFiles()
            .asSequence()
            .filter { doc ->
                val name = doc.name.orEmpty()
                name.isNotEmpty() && (includeHidden || !name.startsWith("."))
            }
            .map { doc ->
                val name = doc.name.orEmpty()
                val isDir = doc.isDirectory
                val ext = if (isDir) "" else FileTypeRegistry.extensionFromName(name)
                DocumentItem(
                    path = doc.uri.toString(),
                    name = name,
                    parentPath = treeUriString,
                    isDirectory = isDir,
                    sizeBytes = if (isDir) 0L else doc.length(),
                    lastModifiedMillis = doc.lastModified(),
                    extension = ext,
                    mimeType = doc.type ?: if (isDir) "vnd.android.document/directory" else FileTypeRegistry.mimeTypeForExtension(ext),
                    category = if (isDir) FileCategory.UNKNOWN else FileTypeRegistry.categoryFor(ext, name.startsWith(".")),
                    isHidden = name.startsWith("."),
                    canRead = doc.canRead(),
                    canWrite = doc.canWrite(),
                    canExecute = false,
                    isFavorite = favoritePaths.contains(doc.uri.toString()),
                    uriString = doc.uri.toString(),
                    isSafDocument = true
                )
            }
            .toList()
    }

    suspend fun getFilesByCategory(
        category: FileCategory,
        includeHidden: Boolean
    ): List<DocumentItem> = withContext(Dispatchers.IO) {
        val favoritePaths = database.favoriteDao().getAllPaths().toHashSet()
        val dao = database.indexedFileDao()
        val indexedCount = dao.getIndexedCount()

        if (indexedCount > 0) {
            val entities = when (category) {
                FileCategory.RECENT -> dao.getRecentFiles(includeHidden, limit = 120)
                FileCategory.LARGE -> dao.getLargeFiles(minSizeBytes = 20L * 1024L * 1024L, limit = 200)
                FileCategory.HIDDEN -> dao.getHiddenFiles(limit = 300)
                FileCategory.DOWNLOADS -> dao.getDownloads(limit = 300)
                else -> dao.getByCategory(category.name, includeHidden, limit = 500)
            }
            val liveFiltered = entities.mapNotNull { entity ->
                if (category == FileCategory.RECENT && isInsideAndroidFolder(entity.path)) return@mapNotNull null
                val file = File(entity.path)
                if (file.exists()) entity.toDocumentItem(favoritePaths.contains(entity.path)) else null
            }
            if (liveFiltered.isNotEmpty() || category == FileCategory.HIDDEN) {
                return@withContext liveFiltered
            }
        }

        // Fallback to MediaStore + direct Downloads/Documents scan when index is still empty
        queryCategoryLiveFallback(category, includeHidden, favoritePaths)
    }

    private fun queryCategoryLiveFallback(
        category: FileCategory,
        includeHidden: Boolean,
        favoritePaths: Set<String>
    ): List<DocumentItem> {
        if (category == FileCategory.DOWNLOADS) {
            val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            return dir.listFiles().orEmpty()
                .filter { it.isFile && (includeHidden || !it.name.startsWith(".")) }
                .sortedByDescending { it.lastModified() }
                .map { it.toDocumentItem(favoritePaths.contains(it.absolutePath)) }
        }

        val results = mutableListOf<DocumentItem>()
        val contentUri = when (category) {
            FileCategory.IMAGES -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            FileCategory.VIDEOS -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            FileCategory.AUDIO -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            else -> MediaStore.Files.getContentUri("external")
        }

        val projection = arrayOf(
            MediaStore.MediaColumns.DATA,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.MediaColumns.MIME_TYPE
        )

        runCatching {
            context.contentResolver.query(
                contentUri,
                projection,
                null,
                null,
                "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
            )?.use { cursor ->
                val dataIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
                val nameIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val modIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                val mimeIdx = cursor.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)

                while (cursor.moveToNext() && results.size < 300) {
                    val path = if (dataIdx >= 0) cursor.getString(dataIdx) else null
                    if (path.isNullOrBlank()) continue
                    if (category == FileCategory.RECENT && isInsideAndroidFolder(path)) continue
                    val file = File(path)
                    if (!file.exists() || file.isDirectory) continue
                    val name = (if (nameIdx >= 0) cursor.getString(nameIdx) else null) ?: file.name
                    val isHidden = name.startsWith(".")
                    if (!includeHidden && isHidden && category != FileCategory.HIDDEN) continue
                    val ext = FileTypeRegistry.extensionFromName(name)
                    val resolvedCategory = FileTypeRegistry.categoryFor(ext, isHidden)
                    val size = if (sizeIdx >= 0) cursor.getLong(sizeIdx) else file.length()
                    val modified = if (modIdx >= 0) cursor.getLong(modIdx) * 1000L else file.lastModified()
                    val mime = (if (mimeIdx >= 0) cursor.getString(mimeIdx) else null)
                        ?: FileTypeRegistry.mimeTypeForExtension(ext)

                    val matches = when (category) {
                        FileCategory.RECENT -> true
                        FileCategory.LARGE -> size >= 20L * 1024L * 1024L
                        FileCategory.HIDDEN -> isHidden
                        else -> resolvedCategory == category
                    }
                    if (matches) {
                        results += DocumentItem(
                            path = path,
                            name = name,
                            parentPath = file.parent.orEmpty(),
                            isDirectory = false,
                            sizeBytes = size,
                            lastModifiedMillis = modified,
                            extension = ext,
                            mimeType = mime,
                            category = resolvedCategory,
                            isHidden = isHidden,
                            canRead = file.canRead(),
                            canWrite = file.canWrite(),
                            isFavorite = favoritePaths.contains(path)
                        )
                    }
                }
            }
        }
        return results
    }

    suspend fun search(filter: SearchFilter): List<DocumentItem> = withContext(Dispatchers.IO) {
        val favoritePaths = database.favoriteDao().getAllPaths().toHashSet()
        val dao = database.indexedFileDao()
        val indexedCount = dao.getIndexedCount()

        if (indexedCount > 0) {
            return@withContext dao.search(
                query = filter.query.trim(),
                category = filter.category?.name,
                extension = filter.extension?.trim()?.lowercase()?.removePrefix("."),
                minSize = filter.minSizeBytes,
                maxSize = filter.maxSizeBytes,
                modifiedAfter = filter.modifiedAfterMillis,
                folderPath = filter.folderPath,
                includeContent = filter.includeContentSearch,
                includeHidden = filter.includeHidden
            ).mapNotNull { entity ->
                val f = File(entity.path)
                if (f.exists()) entity.toDocumentItem(favoritePaths.contains(entity.path)) else null
            }
        }

        // Live walk fallback if DB index hasn't completed yet
        val rootDir = File(filter.folderPath ?: getPrimaryStorageRoot())
        if (!rootDir.exists() || !rootDir.canRead()) return@withContext emptyList()
        val q = filter.query.trim().lowercase()
        val extFilter = filter.extension?.trim()?.lowercase()?.removePrefix(".")
        val matches = mutableListOf<DocumentItem>()

        fun walk(dir: File, depth: Int) {
            if (depth > 6 || matches.size >= 150) return
            val children = dir.listFiles() ?: return
            for (child in children) {
                if (matches.size >= 150) return
                val name = child.name
                val isHidden = name.startsWith(".")
                if (!filter.includeHidden && isHidden) continue
                if (child.isDirectory && (child.absolutePath.endsWith("/Android/data") || child.absolutePath.endsWith("/Android/obb"))) {
                    continue
                }
                val item = child.toDocumentItem(favoritePaths.contains(child.absolutePath))
                val nameOk = q.isEmpty() || item.name.lowercase().contains(q) || item.mimeType.lowercase().contains(q)
                val catOk = filter.category == null || item.category == filter.category
                val extOk = extFilter.isNullOrEmpty() || item.extension.equals(extFilter, ignoreCase = true)
                val minOk = filter.minSizeBytes == null || item.sizeBytes >= filter.minSizeBytes!!
                val maxOk = filter.maxSizeBytes == null || item.sizeBytes <= filter.maxSizeBytes!!
                val dateOk = filter.modifiedAfterMillis == null || item.lastModifiedMillis >= filter.modifiedAfterMillis!!

                if (nameOk && catOk && extOk && minOk && maxOk && dateOk) {
                    matches += item
                }
                if (child.isDirectory) {
                    walk(child, depth + 1)
                }
            }
        }
        walk(rootDir, 0)
        matches.sortedByDescending { it.lastModifiedMillis }
    }

    suspend fun getStorageBreakdown(): StorageBreakdown = withContext(Dispatchers.IO) {
        val (total, free) = getPrimaryStorageSpace()
        val used = (total - free).coerceAtLeast(0L)
        val summaries = database.indexedFileDao().getCategorySummaries()
        val bytesMap = mutableMapOf<FileCategory, Long>()
        val countsMap = mutableMapOf<FileCategory, Int>()
        summaries.forEach { row ->
            val cat = runCatching { FileCategory.valueOf(row.category) }.getOrNull() ?: FileCategory.UNKNOWN
            bytesMap[cat] = (bytesMap[cat] ?: 0L) + row.totalBytes
            countsMap[cat] = (countsMap[cat] ?: 0) + row.fileCount
        }
        StorageBreakdown(
            totalBytes = total,
            usedBytes = used,
            freeBytes = free,
            bytesByCategory = bytesMap,
            countByCategory = countsMap
        )
    }

    suspend fun toggleFavorite(item: DocumentItem): Boolean = withContext(Dispatchers.IO) {
        val dao = database.favoriteDao()
        val currentlyFav = dao.isFavorite(item.path)
        if (currentlyFav) {
            dao.deleteByPath(item.path)
            false
        } else {
            dao.insert(
                FavoriteEntity(
                    path = item.path,
                    displayName = item.name,
                    isDirectory = item.isDirectory,
                    addedAtMillis = System.currentTimeMillis()
                )
            )
            true
        }
    }

    suspend fun recordRecentSearch(query: String) = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isNotEmpty()) {
            database.recentSearchDao().upsert(
                RecentSearchEntity(
                    searchQuery = trimmed,
                    timestampMillis = System.currentTimeMillis()
                )
            )
        }
    }

    suspend fun deleteRecentSearch(query: String) = withContext(Dispatchers.IO) {
        database.recentSearchDao().delete(query)
    }

    suspend fun clearRecentSearches() = withContext(Dispatchers.IO) {
        database.recentSearchDao().clearAll()
    }

    suspend fun getDocumentByPath(path: String): DocumentItem? = withContext(Dispatchers.IO) {
        val file = File(path)
        if (!file.exists()) return@withContext null
        val isFav = database.favoriteDao().isFavorite(path)
        file.toDocumentItem(isFavorite = isFav)
    }

    private fun isInsideAndroidFolder(path: String): Boolean {
        val normalized = path.replace('\\', '/').lowercase()
        val rootPrefix = getPrimaryStorageRoot().replace('\\', '/').trimEnd('/').lowercase()
        return normalized == "$rootPrefix/android" ||
            normalized.startsWith("$rootPrefix/android/") ||
            normalized.contains("/android/")
    }

    private fun getPrimaryStorageSpace(): Pair<Long, Long> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ssm = runCatching {
                context.getSystemService(StorageStatsManager::class.java)
            }.getOrNull()
            if (ssm != null) {
                val stats = runCatching {
                    val total = ssm.getTotalBytes(StorageManager.UUID_DEFAULT)
                    val free = ssm.getFreeBytes(StorageManager.UUID_DEFAULT)
                    if (total > 0L) total to free.coerceIn(0L, total) else null
                }.getOrNull()
                if (stats != null && stats.first > 0L) return stats
            }
        }
        val dataStat = safeStatFs(Environment.getDataDirectory().absolutePath)
        if (dataStat.first > 0L) return dataStat
        return safeStatFs(Environment.getExternalStorageDirectory().absolutePath)
    }

    private fun safeStatFs(path: String): Pair<Long, Long> = runCatching {
        val stat = StatFs(path)
        val total = stat.totalBytes
        val avail = stat.availableBytes.coerceIn(0L, total)
        total to avail
    }.getOrDefault(0L to 0L)

    companion object {
        fun File.toDocumentItem(isFavorite: Boolean = false): DocumentItem {
            val isDir = isDirectory
            val fileName = name.ifEmpty { absolutePath }
            val ext = if (isDir) "" else FileTypeRegistry.extensionFromName(fileName)
            val hidden = fileName.startsWith(".")
            return DocumentItem(
                path = absolutePath,
                name = fileName,
                parentPath = parent.orEmpty(),
                isDirectory = isDir,
                sizeBytes = if (isDir) 0L else length(),
                lastModifiedMillis = lastModified(),
                extension = ext,
                mimeType = if (isDir) "vnd.android.document/directory" else FileTypeRegistry.mimeTypeForExtension(ext),
                category = if (isDir) FileCategory.UNKNOWN else FileTypeRegistry.categoryFor(ext, hidden),
                isHidden = hidden,
                canRead = canRead(),
                canWrite = canWrite(),
                canExecute = canExecute(),
                childCount = if (isDir) list()?.size ?: 0 else 0,
                isFavorite = isFavorite
            )
        }

        fun IndexedFileEntity.toDocumentItem(isFavorite: Boolean): DocumentItem {
            val file = File(path)
            return DocumentItem(
                path = path,
                name = name,
                parentPath = parentPath,
                isDirectory = isDirectory,
                sizeBytes = sizeBytes,
                lastModifiedMillis = lastModifiedMillis,
                extension = extension,
                mimeType = mimeType,
                category = runCatching { FileCategory.valueOf(category) }.getOrDefault(FileCategory.UNKNOWN),
                isHidden = isHidden,
                canRead = file.canRead(),
                canWrite = file.canWrite(),
                canExecute = file.canExecute(),
                isFavorite = isFavorite
            )
        }
    }
}

package com.graphium.documentui.core.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

data class CategoryStorageSum(
    val category: String,
    val totalBytes: Long,
    val fileCount: Int
)

@Dao
interface IndexedFileDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<IndexedFileEntity>)

    @Query("DELETE FROM indexed_files WHERE path = :path")
    suspend fun deleteByPath(path: String)

    @Query("DELETE FROM indexed_files WHERE path LIKE :prefix || '%'")
    suspend fun deleteByPrefix(prefix: String)

    @Query("DELETE FROM indexed_files WHERE path NOT IN (:existingPaths)")
    suspend fun deleteMissing(existingPaths: List<String>)

    @Query("SELECT COUNT(*) FROM indexed_files")
    fun observeIndexedCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM indexed_files")
    suspend fun getIndexedCount(): Int

    @Query("SELECT * FROM indexed_files WHERE isDirectory = 0 AND category = :category AND (:includeHidden = 1 OR isHidden = 0) ORDER BY lastModifiedMillis DESC LIMIT :limit")
    suspend fun getByCategory(category: String, includeHidden: Boolean, limit: Int = 500): List<IndexedFileEntity>

    @Query(
        """
        SELECT * FROM indexed_files
        WHERE isDirectory = 0
          AND (:includeHidden = 1 OR isHidden = 0)
          AND LOWER(path) NOT LIKE '%/android/%'
        ORDER BY lastModifiedMillis DESC
        LIMIT :limit
        """
    )
    suspend fun getRecentFiles(includeHidden: Boolean, limit: Int = 100): List<IndexedFileEntity>

    @Query("SELECT * FROM indexed_files WHERE isDirectory = 0 AND sizeBytes >= :minSizeBytes ORDER BY sizeBytes DESC LIMIT :limit")
    suspend fun getLargeFiles(minSizeBytes: Long, limit: Int = 200): List<IndexedFileEntity>

    @Query("SELECT * FROM indexed_files WHERE isHidden = 1 ORDER BY lastModifiedMillis DESC LIMIT :limit")
    suspend fun getHiddenFiles(limit: Int = 300): List<IndexedFileEntity>

    @Query("SELECT * FROM indexed_files WHERE isDirectory = 0 AND LOWER(parentPath) LIKE '%/download%' ORDER BY lastModifiedMillis DESC LIMIT :limit")
    suspend fun getDownloads(limit: Int = 300): List<IndexedFileEntity>

    @Query(
        """
        SELECT * FROM indexed_files
        WHERE (:includeHidden = 1 OR isHidden = 0)
          AND (:category IS NULL OR category = :category)
          AND (:extension IS NULL OR LOWER(extension) = LOWER(:extension))
          AND (:minSize IS NULL OR sizeBytes >= :minSize)
          AND (:maxSize IS NULL OR sizeBytes <= :maxSize)
          AND (:modifiedAfter IS NULL OR lastModifiedMillis >= :modifiedAfter)
          AND (:folderPath IS NULL OR parentPath LIKE :folderPath || '%')
          AND (
              :query = ''
              OR LOWER(name) LIKE '%' || LOWER(:query) || '%'
              OR LOWER(extension) LIKE '%' || LOWER(:query) || '%'
              OR LOWER(mimeType) LIKE '%' || LOWER(:query) || '%'
              OR (:includeContent = 1 AND LOWER(contentSnippet) LIKE '%' || LOWER(:query) || '%')
          )
        ORDER BY lastModifiedMillis DESC
        LIMIT :limit
        """
    )
    suspend fun search(
        query: String,
        category: String?,
        extension: String?,
        minSize: Long?,
        maxSize: Long?,
        modifiedAfter: Long?,
        folderPath: String?,
        includeContent: Boolean,
        includeHidden: Boolean,
        limit: Int = 250
    ): List<IndexedFileEntity>

    @Query("SELECT category, SUM(sizeBytes) AS totalBytes, COUNT(*) AS fileCount FROM indexed_files WHERE isDirectory = 0 GROUP BY category")
    suspend fun getCategorySummaries(): List<CategoryStorageSum>

    @Query("SELECT * FROM indexed_files WHERE isDirectory = 0")
    suspend fun getAllFiles(): List<IndexedFileEntity>

    @Query("SELECT * FROM indexed_files WHERE path = :path LIMIT 1")
    suspend fun getByPath(path: String): IndexedFileEntity?
}

@Dao
interface FavoriteDao {
    @Query("SELECT * FROM favorites ORDER BY addedAtMillis DESC")
    fun observeAll(): Flow<List<FavoriteEntity>>

    @Query("SELECT path FROM favorites")
    suspend fun getAllPaths(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE path = :path")
    suspend fun deleteByPath(path: String)

    @Query("SELECT EXISTS(SELECT 1 FROM favorites WHERE path = :path)")
    suspend fun isFavorite(path: String): Boolean
}

@Dao
interface RecentSearchDao {
    @Query("SELECT * FROM recent_searches ORDER BY timestampMillis DESC LIMIT 15")
    fun observeRecent(): Flow<List<RecentSearchEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: RecentSearchEntity)

    @Query("DELETE FROM recent_searches WHERE searchQuery = :searchQuery")
    suspend fun delete(searchQuery: String)

    @Query("DELETE FROM recent_searches")
    suspend fun clearAll()
}

@Dao
interface TrashDao {
    @Query("SELECT * FROM trash_items ORDER BY deletedAtMillis DESC")
    fun observeAll(): Flow<List<TrashEntity>>

    @Query("SELECT * FROM trash_items")
    suspend fun getAll(): List<TrashEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: TrashEntity): Long

    @Query("DELETE FROM trash_items WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM trash_items")
    suspend fun clearAll()
}

@Dao
interface VaultDao {
    @Query("SELECT * FROM vault_items ORDER BY addedAtMillis DESC")
    fun observeAll(): Flow<List<VaultEntity>>

    @Query("SELECT * FROM vault_items WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): VaultEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: VaultEntity): Long

    @Query("DELETE FROM vault_items WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface PdfAnnotationDao {
    @Query("SELECT * FROM pdf_annotations WHERE filePath = :filePath ORDER BY pageIndex ASC, createdAtMillis ASC")
    fun observeForFile(filePath: String): Flow<List<PdfAnnotationEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: PdfAnnotationEntity): Long

    @Query("DELETE FROM pdf_annotations WHERE id = :id")
    suspend fun deleteById(id: Long)
}

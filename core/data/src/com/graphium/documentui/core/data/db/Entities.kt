package com.graphium.documentui.core.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "indexed_files",
    indices = [
        Index(value = ["name"]),
        Index(value = ["category"]),
        Index(value = ["extension"]),
        Index(value = ["parentPath"]),
        Index(value = ["lastModifiedMillis"]),
        Index(value = ["sizeBytes"])
    ]
)
data class IndexedFileEntity(
    @PrimaryKey val path: String,
    val name: String,
    val parentPath: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModifiedMillis: Long,
    val extension: String,
    val mimeType: String,
    val category: String,
    val isHidden: Boolean,
    val contentSnippet: String = ""
)

@Entity(tableName = "favorites")
data class FavoriteEntity(
    @PrimaryKey val path: String,
    val displayName: String,
    val isDirectory: Boolean,
    val addedAtMillis: Long
)

@Entity(tableName = "recent_searches")
data class RecentSearchEntity(
    @PrimaryKey val searchQuery: String,
    val timestampMillis: Long
)

@Entity(tableName = "trash_items")
data class TrashEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val originalPath: String,
    val trashPath: String,
    val displayName: String,
    val sizeBytes: Long,
    val deletedAtMillis: Long,
    val mimeType: String,
    val isDirectory: Boolean
)

@Entity(tableName = "vault_items")
data class VaultEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val displayName: String,
    val originalPath: String,
    val encryptedFileName: String,
    val sizeBytes: Long,
    val mimeType: String,
    val addedAtMillis: Long
)

@Entity(
    tableName = "pdf_annotations",
    indices = [Index(value = ["filePath"])]
)
data class PdfAnnotationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val filePath: String,
    val pageIndex: Int,
    val noteText: String,
    val highlightColorHex: String,
    val createdAtMillis: Long
)

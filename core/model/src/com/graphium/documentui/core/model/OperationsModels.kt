package com.graphium.documentui.core.model

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.log10
import kotlin.math.pow

enum class SortField(val label: String) {
    NAME("Name"),
    DATE("Date modified"),
    SIZE("Size"),
    TYPE("Type")
}

enum class SortDirection(val label: String) {
    ASCENDING("Ascending"),
    DESCENDING("Descending")
}

enum class GroupMode(val label: String) {
    FOLDERS_FIRST("Folders first"),
    NONE("No grouping"),
    BY_TYPE("By file type"),
    BY_DATE("By date")
}

enum class ViewMode { LIST, GRID }

enum class ThemeMode(val label: String) {
    SYSTEM("Follow system"),
    LIGHT("Light"),
    DARK("Dark"),
    AMOLED("AMOLED Black")
}

enum class DashboardSection(val title: String) {
    RECENT("Recent Files"),
    CATEGORIES("Smart Categories"),
    FAVORITES("Bookmarks"),
    TOOLS("Power Tools")
}

data class UserPreferences(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val showHiddenFiles: Boolean = false,
    val defaultViewMode: ViewMode = ViewMode.LIST,
    val sortField: SortField = SortField.NAME,
    val sortDirection: SortDirection = SortDirection.ASCENDING,
    val groupMode: GroupMode = GroupMode.FOLDERS_FIRST,
    val contentIndexingEnabled: Boolean = true,
    val enabledDashboardSections: Set<DashboardSection> = DashboardSection.entries.toSet(),
    val vaultBiometricEnabled: Boolean = true
)

enum class ClipboardOperation { COPY, MOVE }

data class ClipboardState(
    val operation: ClipboardOperation = ClipboardOperation.COPY,
    val paths: List<String> = emptyList()
) {
    val isActive: Boolean get() = paths.isNotEmpty()
}

enum class TransferStatus { RUNNING, COMPLETED, FAILED, CANCELLED }

data class TransferTask(
    val id: String,
    val title: String,
    val subtitle: String,
    val progress: Float,
    val processedItems: Int,
    val totalItems: Int,
    val status: TransferStatus = TransferStatus.RUNNING
)

data class SearchFilter(
    val query: String = "",
    val category: FileCategory? = null,
    val extension: String? = null,
    val minSizeBytes: Long? = null,
    val maxSizeBytes: Long? = null,
    val modifiedAfterMillis: Long? = null,
    val folderPath: String? = null,
    val includeContentSearch: Boolean = false,
    val includeHidden: Boolean = false
)

data class DuplicateGroup(
    val sha256: String,
    val sizeBytes: Long,
    val files: List<DocumentItem>
) {
    val reclaimableBytes: Long get() = sizeBytes * (files.size - 1).coerceAtLeast(0)
}

data class CleanupRecommendation(
    val id: String,
    val title: String,
    val subtitle: String,
    val reclaimableBytes: Long,
    val filePaths: List<String>
)

data class ApkMetadata(
    val packageName: String,
    val appName: String,
    val versionName: String,
    val versionCode: Long,
    val minSdk: Int,
    val targetSdk: Int,
    val permissions: List<String>,
    val signatureSha256: String,
    val dexCount: Int,
    val nativeLibs: List<String>,
    val fileSizeBytes: Long
)

data class ArchiveEntryItem(
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val compressedSizeBytes: Long,
    val lastModifiedMillis: Long
)

data class FileHashes(
    val md5: String,
    val sha1: String,
    val sha256: String
)

data class TrashItem(
    val id: Long = 0,
    val originalPath: String,
    val trashPath: String,
    val displayName: String,
    val sizeBytes: Long,
    val deletedAtMillis: Long,
    val mimeType: String,
    val isDirectory: Boolean
)

data class VaultItem(
    val id: Long = 0,
    val displayName: String,
    val originalPath: String,
    val encryptedFileName: String,
    val sizeBytes: Long,
    val mimeType: String,
    val addedAtMillis: Long
)

data class PdfAnnotation(
    val id: Long = 0,
    val filePath: String,
    val pageIndex: Int,
    val noteText: String,
    val highlightColorHex: String = "#FFEB3B",
    val createdAtMillis: Long = System.currentTimeMillis()
)

data class BatchRenameSpec(
    val prefix: String = "",
    val suffix: String = "",
    val findText: String = "",
    val replaceText: String = "",
    val appendSequence: Boolean = false,
    val startIndex: Int = 1
)

object FormatUtils {
    private val dateFormatter = ThreadLocal.withInitial {
        SimpleDateFormat("MMM dd, yyyy • HH:mm", Locale.getDefault())
    }
    private val shortDateFormatter = ThreadLocal.withInitial {
        SimpleDateFormat("MMM dd, yyyy", Locale.getDefault())
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        val digitGroups = (log10(bytes.toDouble()) / log10(1024.0)).toInt().coerceIn(0, units.lastIndex)
        val value = bytes / 1024.0.pow(digitGroups.toDouble())
        return if (digitGroups == 0) {
            "$bytes B"
        } else {
            String.format(Locale.US, "%.1f %s", value, units[digitGroups])
        }
    }

    fun formatDate(millis: Long): String {
        if (millis <= 0L) return "Unknown"
        return dateFormatter.get()?.format(Date(millis)) ?: ""
    }

    fun formatShortDate(millis: Long): String {
        if (millis <= 0L) return "Unknown"
        return shortDateFormatter.get()?.format(Date(millis)) ?: ""
    }

    fun formatPermissions(canRead: Boolean, canWrite: Boolean, canExecute: Boolean): String =
        buildString {
            append(if (canRead) 'r' else '-')
            append(if (canWrite) 'w' else '-')
            append(if (canExecute) 'x' else '-')
        }
}

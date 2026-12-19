package com.graphium.documentui.core.model

import java.util.Locale

enum class FileCategory(val displayName: String) {
    DOCUMENTS("Documents"),
    IMAGES("Images"),
    VIDEOS("Videos"),
    AUDIO("Audio"),
    ARCHIVES("Archives(ZIP)"),
    APKS("Apps"),
    DOWNLOADS("Downloads"),
    RECENT("Recent"),
    LARGE("Large Files"),
    DUPLICATES("Duplicates"),
    HIDDEN("Hidden"),
    UNKNOWN("Other")
}

enum class ViewerKind {
    PDF,
    IMAGE,
    VIDEO,
    AUDIO,
    TEXT_CODE,
    MARKDOWN,
    HTML_WEB,
    SPREADSHEET_CSV,
    OFFICE_DOC,
    ARCHIVE,
    APK,
    EXTERNAL_HEX
}

data class FileFormatDescriptor(
    val extension: String,
    val mimeType: String,
    val category: FileCategory,
    val viewerKind: ViewerKind,
    val displayLabel: String,
    val syntaxLanguage: String? = null
)

interface FileTypeHandler {
    val id: String
    val viewerKind: ViewerKind
    val priority: Int get() = 0
    fun canHandle(item: DocumentItem): Boolean
}

object FileTypeRegistry {
    private val descriptors: Map<String, FileFormatDescriptor> = listOf(
        // Documents
        FileFormatDescriptor("pdf", "application/pdf", FileCategory.DOCUMENTS, ViewerKind.PDF, "PDF Document"),
        FileFormatDescriptor("doc", "application/msword", FileCategory.DOCUMENTS, ViewerKind.OFFICE_DOC, "Word Document"),
        FileFormatDescriptor("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", FileCategory.DOCUMENTS, ViewerKind.OFFICE_DOC, "Word Document"),
        FileFormatDescriptor("txt", "text/plain", FileCategory.DOCUMENTS, ViewerKind.TEXT_CODE, "Text File", "text"),
        FileFormatDescriptor("rtf", "application/rtf", FileCategory.DOCUMENTS, ViewerKind.OFFICE_DOC, "Rich Text", "rtf"),
        FileFormatDescriptor("odt", "application/vnd.oasis.opendocument.text", FileCategory.DOCUMENTS, ViewerKind.OFFICE_DOC, "OpenDocument Text"),

        // Spreadsheets
        FileFormatDescriptor("xls", "application/vnd.ms-excel", FileCategory.DOCUMENTS, ViewerKind.OFFICE_DOC, "Excel Spreadsheet"),
        FileFormatDescriptor("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", FileCategory.DOCUMENTS, ViewerKind.OFFICE_DOC, "Excel Spreadsheet"),
        FileFormatDescriptor("csv", "text/csv", FileCategory.DOCUMENTS, ViewerKind.SPREADSHEET_CSV, "CSV Spreadsheet"),
        FileFormatDescriptor("tsv", "text/tab-separated-values", FileCategory.DOCUMENTS, ViewerKind.SPREADSHEET_CSV, "TSV Spreadsheet"),
        FileFormatDescriptor("ods", "application/vnd.oasis.opendocument.spreadsheet", FileCategory.DOCUMENTS, ViewerKind.OFFICE_DOC, "OpenDocument Sheet"),

        // Presentations
        FileFormatDescriptor("ppt", "application/vnd.ms-powerpoint", FileCategory.DOCUMENTS, ViewerKind.OFFICE_DOC, "PowerPoint"),
        FileFormatDescriptor("pptx", "application/vnd.openxmlformats-officedocument.presentationml.presentation", FileCategory.DOCUMENTS, ViewerKind.OFFICE_DOC, "PowerPoint"),
        FileFormatDescriptor("odp", "application/vnd.oasis.opendocument.presentation", FileCategory.DOCUMENTS, ViewerKind.OFFICE_DOC, "OpenDocument Slides"),

        // Images
        FileFormatDescriptor("jpg", "image/jpeg", FileCategory.IMAGES, ViewerKind.IMAGE, "JPEG Image"),
        FileFormatDescriptor("jpeg", "image/jpeg", FileCategory.IMAGES, ViewerKind.IMAGE, "JPEG Image"),
        FileFormatDescriptor("png", "image/png", FileCategory.IMAGES, ViewerKind.IMAGE, "PNG Image"),
        FileFormatDescriptor("webp", "image/webp", FileCategory.IMAGES, ViewerKind.IMAGE, "WebP Image"),
        FileFormatDescriptor("gif", "image/gif", FileCategory.IMAGES, ViewerKind.IMAGE, "GIF Animation"),
        FileFormatDescriptor("svg", "image/svg+xml", FileCategory.IMAGES, ViewerKind.IMAGE, "SVG Vector"),
        FileFormatDescriptor("bmp", "image/bmp", FileCategory.IMAGES, ViewerKind.IMAGE, "Bitmap Image"),
        FileFormatDescriptor("tiff", "image/tiff", FileCategory.IMAGES, ViewerKind.IMAGE, "TIFF Image"),
        FileFormatDescriptor("tif", "image/tiff", FileCategory.IMAGES, ViewerKind.IMAGE, "TIFF Image"),
        FileFormatDescriptor("heic", "image/heic", FileCategory.IMAGES, ViewerKind.IMAGE, "HEIC Image"),
        FileFormatDescriptor("heif", "image/heif", FileCategory.IMAGES, ViewerKind.IMAGE, "HEIF Image"),
        FileFormatDescriptor("ico", "image/x-icon", FileCategory.IMAGES, ViewerKind.IMAGE, "Icon Image"),

        // Audio
        FileFormatDescriptor("mp3", "audio/mpeg", FileCategory.AUDIO, ViewerKind.AUDIO, "MP3 Audio"),
        FileFormatDescriptor("wav", "audio/wav", FileCategory.AUDIO, ViewerKind.AUDIO, "WAV Audio"),
        FileFormatDescriptor("flac", "audio/flac", FileCategory.AUDIO, ViewerKind.AUDIO, "FLAC Audio"),
        FileFormatDescriptor("aac", "audio/aac", FileCategory.AUDIO, ViewerKind.AUDIO, "AAC Audio"),
        FileFormatDescriptor("ogg", "audio/ogg", FileCategory.AUDIO, ViewerKind.AUDIO, "OGG Audio"),
        FileFormatDescriptor("m4a", "audio/mp4", FileCategory.AUDIO, ViewerKind.AUDIO, "M4A Audio"),
        FileFormatDescriptor("opus", "audio/opus", FileCategory.AUDIO, ViewerKind.AUDIO, "Opus Audio"),
        FileFormatDescriptor("wma", "audio/x-ms-wma", FileCategory.AUDIO, ViewerKind.AUDIO, "WMA Audio"),

        // Video
        FileFormatDescriptor("mp4", "video/mp4", FileCategory.VIDEOS, ViewerKind.VIDEO, "MP4 Video"),
        FileFormatDescriptor("mkv", "video/x-matroska", FileCategory.VIDEOS, ViewerKind.VIDEO, "MKV Video"),
        FileFormatDescriptor("mov", "video/quicktime", FileCategory.VIDEOS, ViewerKind.VIDEO, "MOV Video"),
        FileFormatDescriptor("avi", "video/x-msvideo", FileCategory.VIDEOS, ViewerKind.VIDEO, "AVI Video"),
        FileFormatDescriptor("webm", "video/webm", FileCategory.VIDEOS, ViewerKind.VIDEO, "WebM Video"),
        FileFormatDescriptor("3gp", "video/3gpp", FileCategory.VIDEOS, ViewerKind.VIDEO, "3GP Video"),
        FileFormatDescriptor("m4v", "video/x-m4v", FileCategory.VIDEOS, ViewerKind.VIDEO, "M4V Video"),

        // Archives
        FileFormatDescriptor("zip", "application/zip", FileCategory.ARCHIVES, ViewerKind.ARCHIVE, "ZIP Archive"),
        FileFormatDescriptor("rar", "application/vnd.rar", FileCategory.ARCHIVES, ViewerKind.ARCHIVE, "RAR Archive"),
        FileFormatDescriptor("7z", "application/x-7z-compressed", FileCategory.ARCHIVES, ViewerKind.ARCHIVE, "7Z Archive"),
        FileFormatDescriptor("tar", "application/x-tar", FileCategory.ARCHIVES, ViewerKind.ARCHIVE, "TAR Archive"),
        FileFormatDescriptor("gz", "application/gzip", FileCategory.ARCHIVES, ViewerKind.ARCHIVE, "GZIP Archive"),
        FileFormatDescriptor("gzip", "application/gzip", FileCategory.ARCHIVES, ViewerKind.ARCHIVE, "GZIP Archive"),
        FileFormatDescriptor("tgz", "application/gzip", FileCategory.ARCHIVES, ViewerKind.ARCHIVE, "TGZ Archive"),
        FileFormatDescriptor("bz2", "application/x-bzip2", FileCategory.ARCHIVES, ViewerKind.ARCHIVE, "BZip2 Archive"),
        FileFormatDescriptor("xz", "application/x-xz", FileCategory.ARCHIVES, ViewerKind.ARCHIVE, "XZ Archive"),

        // Development
        FileFormatDescriptor("xml", "application/xml", FileCategory.DOCUMENTS, ViewerKind.TEXT_CODE, "XML File", "xml"),
        FileFormatDescriptor("json", "application/json", FileCategory.DOCUMENTS, ViewerKind.TEXT_CODE, "JSON File", "json"),
        FileFormatDescriptor("html", "text/html", FileCategory.DOCUMENTS, ViewerKind.HTML_WEB, "HTML Document", "html"),
        FileFormatDescriptor("htm", "text/html", FileCategory.DOCUMENTS, ViewerKind.HTML_WEB, "HTML Document", "html"),
        FileFormatDescriptor("xhtml", "application/xhtml+xml", FileCategory.DOCUMENTS, ViewerKind.HTML_WEB, "XHTML Document", "html"),
        FileFormatDescriptor("css", "text/css", FileCategory.DOCUMENTS, ViewerKind.TEXT_CODE, "CSS Stylesheet", "css"),
        FileFormatDescriptor("js", "application/javascript", FileCategory.DOCUMENTS, ViewerKind.TEXT_CODE, "JavaScript", "javascript"),
        FileFormatDescriptor("ts", "text/typescript", FileCategory.DOCUMENTS, ViewerKind.TEXT_CODE, "TypeScript", "javascript"),
        FileFormatDescriptor("java", "text/x-java-source", FileCategory.DOCUMENTS, ViewerKind.TEXT_CODE, "Java Source", "java"),
        FileFormatDescriptor("kt", "text/x-kotlin", FileCategory.DOCUMENTS, ViewerKind.TEXT_CODE, "Kotlin Source", "kotlin"),
        FileFormatDescriptor("kts", "text/x-kotlin", FileCategory.DOCUMENTS, ViewerKind.TEXT_CODE, "Kotlin Script", "kotlin"),
        FileFormatDescriptor("py", "text/x-python", FileCategory.DOCUMENTS, ViewerKind.TEXT_CODE, "Python Source", "python"),
        FileFormatDescriptor("cpp", "text/x-c++src", FileCategory.DOCUMENTS, ViewerKind.TEXT_CODE, "C++ Source", "cpp"),
        FileFormatDescriptor("cc", "text/x-c++src", FileCategory.DOCUMENTS, ViewerKind.TEXT_CODE, "C++ Source", "cpp"),
        FileFormatDescriptor("c", "text/x-csrc", FileCategory.DOCUMENTS, ViewerKind.TEXT_CODE, "C Source", "cpp"),
        FileFormatDescriptor("h", "text/x-chdr", FileCategory.DOCUMENTS, ViewerKind.TEXT_CODE, "C/C++ Header", "cpp"),
        FileFormatDescriptor("hpp", "text/x-c++hdr", FileCategory.DOCUMENTS, ViewerKind.TEXT_CODE, "C++ Header", "cpp"),
        FileFormatDescriptor("md", "text/markdown", FileCategory.DOCUMENTS, ViewerKind.MARKDOWN, "Markdown Document", "markdown"),
        FileFormatDescriptor("markdown", "text/markdown", FileCategory.DOCUMENTS, ViewerKind.MARKDOWN, "Markdown Document", "markdown"),
        FileFormatDescriptor("mdown", "text/markdown", FileCategory.DOCUMENTS, ViewerKind.MARKDOWN, "Markdown Document", "markdown"),
        FileFormatDescriptor("mkd", "text/markdown", FileCategory.DOCUMENTS, ViewerKind.MARKDOWN, "Markdown Document", "markdown"),
        FileFormatDescriptor("ics", "text/calendar", FileCategory.DOCUMENTS, ViewerKind.TEXT_CODE, "Calendar File", "ini"),
        FileFormatDescriptor("vcf", "text/vcard", FileCategory.DOCUMENTS, ViewerKind.TEXT_CODE, "Contact Card", "ini"),
        FileFormatDescriptor("srt", "application/x-subrip", FileCategory.DOCUMENTS, ViewerKind.TEXT_CODE, "Subtitles", "text"),
        FileFormatDescriptor("vtt", "text/vtt", FileCategory.DOCUMENTS, ViewerKind.TEXT_CODE, "WebVTT Subtitles", "text"),
        FileFormatDescriptor("org", "text/plain", FileCategory.DOCUMENTS, ViewerKind.TEXT_CODE, "Org Document", "markdown"),
        FileFormatDescriptor("typ", "text/plain", FileCategory.DOCUMENTS, ViewerKind.TEXT_CODE, "Typst Document", "text"),
        FileFormatDescriptor("tex", "application/x-tex", FileCategory.DOCUMENTS, ViewerKind.TEXT_CODE, "LaTeX Document", "text"),
        FileFormatDescriptor("adoc", "text/plain", FileCategory.DOCUMENTS, ViewerKind.TEXT_CODE, "AsciiDoc Document", "markdown"),
        FileFormatDescriptor("asciidoc", "text/plain", FileCategory.DOCUMENTS, ViewerKind.TEXT_CODE, "AsciiDoc Document", "markdown"),
        FileFormatDescriptor("rst", "text/plain", FileCategory.DOCUMENTS, ViewerKind.TEXT_CODE, "reStructuredText", "markdown"),
        FileFormatDescriptor("yaml", "application/x-yaml", FileCategory.DOCUMENTS, ViewerKind.TEXT_CODE, "YAML Config", "yaml"),
        FileFormatDescriptor("yml", "application/x-yaml", FileCategory.DOCUMENTS, ViewerKind.TEXT_CODE, "YAML Config", "yaml"),
        FileFormatDescriptor("toml", "application/toml", FileCategory.DOCUMENTS, ViewerKind.TEXT_CODE, "TOML Config", "ini"),
        FileFormatDescriptor("sh", "application/x-sh", FileCategory.DOCUMENTS, ViewerKind.TEXT_CODE, "Shell Script", "shell"),
        FileFormatDescriptor("sql", "application/sql", FileCategory.DOCUMENTS, ViewerKind.TEXT_CODE, "SQL Script", "sql"),
        FileFormatDescriptor("gradle", "text/plain", FileCategory.DOCUMENTS, ViewerKind.TEXT_CODE, "Gradle Script", "kotlin"),

        // System files
        FileFormatDescriptor("apk", "application/vnd.android.package-archive", FileCategory.APKS, ViewerKind.APK, "Android Package"),
        FileFormatDescriptor("aab", "application/octet-stream", FileCategory.APKS, ViewerKind.ARCHIVE, "Android App Bundle"),
        FileFormatDescriptor("dex", "application/octet-stream", FileCategory.UNKNOWN, ViewerKind.EXTERNAL_HEX, "Dalvik Executable"),
        FileFormatDescriptor("jar", "application/java-archive", FileCategory.ARCHIVES, ViewerKind.ARCHIVE, "Java Archive"),
        FileFormatDescriptor("so", "application/octet-stream", FileCategory.UNKNOWN, ViewerKind.EXTERNAL_HEX, "Shared Library"),
        FileFormatDescriptor("log", "text/plain", FileCategory.DOCUMENTS, ViewerKind.TEXT_CODE, "Log File", "log"),
        FileFormatDescriptor("conf", "text/plain", FileCategory.DOCUMENTS, ViewerKind.TEXT_CODE, "Config File", "ini"),
        FileFormatDescriptor("cfg", "text/plain", FileCategory.DOCUMENTS, ViewerKind.TEXT_CODE, "Config File", "ini"),
        FileFormatDescriptor("ini", "text/plain", FileCategory.DOCUMENTS, ViewerKind.TEXT_CODE, "INI Config", "ini"),
        FileFormatDescriptor("properties", "text/plain", FileCategory.DOCUMENTS, ViewerKind.TEXT_CODE, "Properties", "ini"),
        FileFormatDescriptor("prop", "text/plain", FileCategory.DOCUMENTS, ViewerKind.TEXT_CODE, "System Properties", "ini"),
        FileFormatDescriptor("tar.gz", "application/gzip", FileCategory.ARCHIVES, ViewerKind.ARCHIVE, "GZip Tar Archive"),
        FileFormatDescriptor("tar.bz2", "application/x-bzip2", FileCategory.ARCHIVES, ViewerKind.ARCHIVE, "BZip2 Tar Archive"),
        FileFormatDescriptor("tar.xz", "application/x-xz", FileCategory.ARCHIVES, ViewerKind.ARCHIVE, "XZ Tar Archive")
    ).associateBy { it.extension }

    private val customHandlers = mutableListOf<FileTypeHandler>()

    fun registerHandler(handler: FileTypeHandler) {
        customHandlers.removeAll { it.id == handler.id }
        customHandlers.add(handler)
        customHandlers.sortByDescending { it.priority }
    }

    fun descriptorForExtension(extension: String): FileFormatDescriptor? =
        descriptors[extension.lowercase(Locale.ROOT)]

    fun extensionFromName(name: String): String {
        val lower = name.lowercase(Locale.ROOT)
        for (compound in listOf("tar.gz", "tar.bz2", "tar.xz")) {
            if (lower.endsWith(".$compound") && lower.length > compound.length + 1) {
                return compound
            }
        }
        val dotIndex = lower.lastIndexOf('.')
        if (dotIndex <= 0 || dotIndex == lower.lastIndex) return ""
        return lower.substring(dotIndex + 1)
    }

    fun mimeTypeForExtension(extension: String): String =
        descriptorForExtension(extension)?.mimeType ?: "application/octet-stream"

    fun categoryFor(extension: String, isHidden: Boolean = false): FileCategory {
        if (isHidden) return FileCategory.HIDDEN
        return descriptorForExtension(extension)?.category ?: FileCategory.UNKNOWN
    }

    fun viewerKindFor(item: DocumentItem): ViewerKind {
        customHandlers.firstOrNull { it.canHandle(item) }?.let { return it.viewerKind }
        descriptorForExtension(item.extension)?.let { return it.viewerKind }
        val mime = item.mimeType.substringBefore(';').trim().lowercase(Locale.ROOT)
        return when {
            mime == "application/pdf" -> ViewerKind.PDF
            mime == "text/markdown" || mime == "text/x-markdown" -> ViewerKind.MARKDOWN
            mime == "text/html" || mime == "application/xhtml+xml" -> ViewerKind.HTML_WEB
            mime == "text/csv" || mime == "text/comma-separated-values" ||
                mime == "text/tab-separated-values" || mime == "application/csv" -> ViewerKind.SPREADSHEET_CSV
            mime == "application/rtf" || mime == "text/rtf" ||
                mime == "application/vnd.openxmlformats-officedocument.wordprocessingml.document" ||
                mime == "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" ||
                mime == "application/vnd.openxmlformats-officedocument.presentationml.presentation" ||
                mime == "application/vnd.oasis.opendocument.text" ||
                mime == "application/vnd.oasis.opendocument.spreadsheet" ||
                mime == "application/vnd.oasis.opendocument.presentation" -> ViewerKind.OFFICE_DOC
            mime.startsWith("image/") -> ViewerKind.IMAGE
            mime.startsWith("video/") -> ViewerKind.VIDEO
            mime.startsWith("audio/") -> ViewerKind.AUDIO
            mime.startsWith("text/") || mime in setOf(
                "application/json", "application/xml", "application/yaml",
                "application/x-yaml", "application/toml", "application/x-tex"
            ) -> ViewerKind.TEXT_CODE
            else -> ViewerKind.EXTERNAL_HEX
        }
    }

    fun isTextIndexable(extension: String): Boolean {
        val desc = descriptorForExtension(extension) ?: return false
        return desc.viewerKind == ViewerKind.TEXT_CODE ||
            desc.viewerKind == ViewerKind.MARKDOWN ||
            desc.viewerKind == ViewerKind.HTML_WEB ||
            desc.viewerKind == ViewerKind.SPREADSHEET_CSV
    }

    fun supportedExtensions(): Set<String> = descriptors.keys
}

data class DocumentItem(
    val path: String,
    val name: String,
    val parentPath: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModifiedMillis: Long,
    val extension: String = if (isDirectory) "" else FileTypeRegistry.extensionFromName(name),
    val mimeType: String = if (isDirectory) "vnd.android.document/directory" else FileTypeRegistry.mimeTypeForExtension(
        FileTypeRegistry.extensionFromName(name)
    ),
    val category: FileCategory = if (isDirectory) FileCategory.UNKNOWN else FileTypeRegistry.categoryFor(
        FileTypeRegistry.extensionFromName(name),
        name.startsWith(".")
    ),
    val isHidden: Boolean = name.startsWith("."),
    val canRead: Boolean = true,
    val canWrite: Boolean = false,
    val canExecute: Boolean = false,
    val childCount: Int = 0,
    val isFavorite: Boolean = false,
    val uriString: String? = null,
    val isSafDocument: Boolean = false
)

data class StorageVolumeInfo(
    val id: String,
    val label: String,
    val rootPath: String,
    val totalBytes: Long,
    val freeBytes: Long,
    val usedBytes: Long = (totalBytes - freeBytes).coerceAtLeast(0L),
    val isRemovable: Boolean = false,
    val isPrimary: Boolean = false,
    val isSafTree: Boolean = false,
    val safUri: String? = null
) {
    val usedFraction: Float
        get() = if (totalBytes > 0L) (usedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

data class StorageBreakdown(
    val totalBytes: Long = 0L,
    val usedBytes: Long = 0L,
    val freeBytes: Long = 0L,
    val bytesByCategory: Map<FileCategory, Long> = emptyMap(),
    val countByCategory: Map<FileCategory, Int> = emptyMap()
) {
    val usedFraction: Float
        get() = if (totalBytes > 0L) (usedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

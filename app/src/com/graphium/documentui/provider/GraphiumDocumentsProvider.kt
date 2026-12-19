package com.graphium.documentui.provider

import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import com.graphium.documentui.R
import com.graphium.documentui.core.model.FileTypeRegistry
import java.io.File
import java.io.FileNotFoundException

/**
 * GraphiumOS / Android Storage Access Framework (SAF) DocumentsProvider.
 * Exposes device storage to other apps via standard Android system document pickers.
 */
class GraphiumDocumentsProvider : DocumentsProvider() {

    private val defaultRootProjection = arrayOf(
        Root.COLUMN_ROOT_ID,
        Root.COLUMN_MIME_TYPES,
        Root.COLUMN_FLAGS,
        Root.COLUMN_ICON,
        Root.COLUMN_TITLE,
        Root.COLUMN_SUMMARY,
        Root.COLUMN_DOCUMENT_ID,
        Root.COLUMN_AVAILABLE_BYTES
    )

    private val defaultDocumentProjection = arrayOf(
        Document.COLUMN_DOCUMENT_ID,
        Document.COLUMN_MIME_TYPE,
        Document.COLUMN_DISPLAY_NAME,
        Document.COLUMN_LAST_MODIFIED,
        Document.COLUMN_FLAGS,
        Document.COLUMN_SIZE
    )

    private fun rootDir(): File = Environment.getExternalStorageDirectory()

    override fun onCreate(): Boolean = true

    override fun queryRoots(projection: Array<out String>?): Cursor {
        val result = MatrixCursor(projection ?: defaultRootProjection)
        val root = rootDir()
        if (!root.exists()) return result
        result.newRow().apply {
            add(Root.COLUMN_ROOT_ID, ROOT_ID)
            add(Root.COLUMN_DOCUMENT_ID, root.absolutePath)
            add(Root.COLUMN_TITLE, "GraphiumOS Files")
            add(Root.COLUMN_SUMMARY, "Internal Storage")
            add(
                Root.COLUMN_FLAGS,
                Root.FLAG_SUPPORTS_CREATE or Root.FLAG_SUPPORTS_SEARCH or Root.FLAG_LOCAL_ONLY
            )
            add(Root.COLUMN_MIME_TYPES, "*/*")
            add(Root.COLUMN_AVAILABLE_BYTES, root.usableSpace)
            add(Root.COLUMN_ICON, R.mipmap.ic_launcher)
        }
        return result
    }

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
        val result = MatrixCursor(projection ?: defaultDocumentProjection)
        val file = resolveFile(documentId)
        includeFile(result, file)
        return result
    }

    override fun queryChildDocuments(
        parentDocumentId: String,
        projection: Array<out String>?,
        sortOrder: String?
    ): Cursor {
        val result = MatrixCursor(projection ?: defaultDocumentProjection)
        val parent = resolveFile(parentDocumentId)
        parent.listFiles()
            ?.sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() })
            ?.forEach { includeFile(result, it) }
        return result
    }

    override fun querySearchDocuments(
        rootId: String,
        query: String,
        projection: Array<out String>?
    ): Cursor {
        val result = MatrixCursor(projection ?: defaultDocumentProjection)
        val needle = query.lowercase()
        val matches = mutableListOf<File>()
        fun search(dir: File, depth: Int) {
            if (depth > 5 || matches.size >= 50) return
            dir.listFiles()?.forEach { f ->
                if (matches.size >= 50) return
                if (f.name.lowercase().contains(needle)) {
                    matches += f
                }
                if (f.isDirectory && !f.name.startsWith(".")) {
                    search(f, depth + 1)
                }
            }
        }
        search(rootDir(), 0)
        matches.forEach { includeFile(result, it) }
        return result
    }

    override fun openDocument(
        documentId: String,
        mode: String,
        signal: CancellationSignal?
    ): ParcelFileDescriptor {
        val file = resolveFile(documentId)
        val accessMode = ParcelFileDescriptor.parseMode(mode)
        return ParcelFileDescriptor.open(file, accessMode)
    }

    override fun createDocument(parentDocumentId: String, mimeType: String, displayName: String): String {
        val parent = resolveFile(parentDocumentId)
        val target = File(parent, displayName)
        if (mimeType == Document.MIME_TYPE_DIR) {
            if (!target.mkdirs() && !target.exists()) {
                throw FileNotFoundException("Failed to create folder $displayName")
            }
        } else {
            if (!target.createNewFile() && !target.exists()) {
                throw FileNotFoundException("Failed to create file $displayName")
            }
        }
        return target.absolutePath
    }

    override fun deleteDocument(documentId: String) {
        val file = resolveFile(documentId)
        val deleted = if (file.isDirectory) file.deleteRecursively() else file.delete()
        if (!deleted) {
            throw FileNotFoundException("Failed to delete $documentId")
        }
    }

    override fun renameDocument(documentId: String, displayName: String): String {
        val file = resolveFile(documentId)
        val dest = File(file.parentFile ?: rootDir(), displayName)
        if (!file.renameTo(dest)) {
            throw FileNotFoundException("Failed to rename $documentId to $displayName")
        }
        return dest.absolutePath
    }

    private fun resolveFile(documentId: String): File {
        val file = File(documentId)
        if (!file.exists()) {
            throw FileNotFoundException("Document not found: $documentId")
        }
        return file
    }

    private fun includeFile(result: MatrixCursor, file: File) {
        var flags = 0
        if (file.isDirectory && file.canWrite()) {
            flags = flags or Document.FLAG_DIR_SUPPORTS_CREATE
        } else if (file.canWrite()) {
            flags = flags or Document.FLAG_SUPPORTS_WRITE
        }
        if (file.parentFile?.canWrite() == true) {
            flags = flags or Document.FLAG_SUPPORTS_DELETE or Document.FLAG_SUPPORTS_RENAME
        }
        val mime = if (file.isDirectory) {
            Document.MIME_TYPE_DIR
        } else {
            FileTypeRegistry.mimeTypeForExtension(FileTypeRegistry.extensionFromName(file.name))
        }
        result.newRow().apply {
            add(Document.COLUMN_DOCUMENT_ID, file.absolutePath)
            add(Document.COLUMN_DISPLAY_NAME, file.name)
            add(Document.COLUMN_SIZE, if (file.isDirectory) 0L else file.length())
            add(Document.COLUMN_MIME_TYPE, mime)
            add(Document.COLUMN_LAST_MODIFIED, file.lastModified())
            add(Document.COLUMN_FLAGS, flags)
        }
    }

    companion object {
        private const val ROOT_ID = "graphium_internal_storage"
    }
}

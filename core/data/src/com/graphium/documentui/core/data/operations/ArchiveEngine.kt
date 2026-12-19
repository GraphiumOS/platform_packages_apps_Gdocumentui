package com.graphium.documentui.core.data.operations

import com.graphium.documentui.core.model.ArchiveEntryItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class ArchiveEngine {

    suspend fun listEntries(archiveFile: File): Result<List<ArchiveEntryItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val ext = archiveFile.extension.lowercase(Locale.ROOT)
            val nameLower = archiveFile.name.lowercase(Locale.ROOT)
            when {
                ext in setOf("zip", "jar", "apk", "aab", "docx", "xlsx", "pptx", "odt", "ods", "odp") -> {
                    ZipFile(archiveFile).use { zip ->
                        val items = mutableListOf<ArchiveEntryItem>()
                        val entries = zip.entries()
                        while (entries.hasMoreElements()) {
                            val entry = entries.nextElement()
                            items += ArchiveEntryItem(
                                name = entry.name,
                                isDirectory = entry.isDirectory,
                                sizeBytes = entry.size.coerceAtLeast(0L),
                                compressedSizeBytes = entry.compressedSize.coerceAtLeast(0L),
                                lastModifiedMillis = entry.time.coerceAtLeast(0L)
                            )
                        }
                        items.sortedWith(compareByDescending<ArchiveEntryItem> { it.isDirectory }.thenBy { it.name })
                    }
                }
                nameLower.endsWith(".tar.gz") || ext == "tgz" -> {
                    FileInputStream(archiveFile).use { fis ->
                        GzipCompressorInputStream(BufferedInputStream(fis)).use { gz ->
                            TarArchiveInputStream(gz).use { tar -> readTarEntries(tar) }
                        }
                    }
                }
                ext == "tar" -> {
                    FileInputStream(archiveFile).use { fis ->
                        TarArchiveInputStream(BufferedInputStream(fis)).use { tar -> readTarEntries(tar) }
                    }
                }
                ext in setOf("gz", "gzip") -> {
                    listOf(
                        ArchiveEntryItem(
                            name = archiveFile.nameWithoutExtension.ifBlank { "decompressed_file" },
                            isDirectory = false,
                            sizeBytes = archiveFile.length(),
                            compressedSizeBytes = archiveFile.length(),
                            lastModifiedMillis = archiveFile.lastModified()
                        )
                    )
                }
                else -> error("Archive inspection for .$ext requires an external archive handler")
            }
        }
    }

    private fun readTarEntries(tar: TarArchiveInputStream): List<ArchiveEntryItem> {
        val list = mutableListOf<ArchiveEntryItem>()
        var entry = tar.nextEntry
        while (entry != null) {
            list += ArchiveEntryItem(
                name = entry.name,
                isDirectory = entry.isDirectory,
                sizeBytes = entry.size.coerceAtLeast(0L),
                compressedSizeBytes = entry.size.coerceAtLeast(0L),
                lastModifiedMillis = entry.lastModifiedDate?.time ?: 0L
            )
            entry = tar.nextEntry
        }
        return list.sortedWith(compareByDescending<ArchiveEntryItem> { it.isDirectory }.thenBy { it.name })
    }

    suspend fun compressToZip(
        sources: List<File>,
        outputZip: File,
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val allFiles = mutableListOf<Pair<File, String>>()
            sources.forEach { src ->
                if (src.isDirectory) {
                    collectDirectoryFiles(src, src.name, allFiles)
                } else if (src.exists()) {
                    allFiles += src to src.name
                }
            }
            val total = allFiles.size.coerceAtLeast(1)
            outputZip.parentFile?.mkdirs()
            ZipOutputStream(BufferedOutputStream(FileOutputStream(outputZip))).use { zos ->
                val buffer = ByteArray(16 * 1024)
                allFiles.forEachIndexed { index, (file, entryName) ->
                    onProgress(index.toFloat() / total.toFloat(), file.name)
                    if (file.isDirectory) {
                        zos.putNextEntry(ZipEntry("${entryName.trimEnd('/')}/"))
                        zos.closeEntry()
                    } else {
                        zos.putNextEntry(ZipEntry(entryName))
                        FileInputStream(file).use { fis ->
                            var read = fis.read(buffer)
                            while (read != -1) {
                                zos.write(buffer, 0, read)
                                read = fis.read(buffer)
                            }
                        }
                        zos.closeEntry()
                    }
                }
            }
            onProgress(1f, outputZip.name)
            outputZip
        }
    }

    private fun collectDirectoryFiles(
        dir: File,
        baseName: String,
        target: MutableList<Pair<File, String>>
    ) {
        val children = dir.listFiles().orEmpty()
        if (children.isEmpty()) {
            target += dir to baseName
            return
        }
        children.forEach { child ->
            val relative = "$baseName/${child.name}"
            if (child.isDirectory) {
                collectDirectoryFiles(child, relative, target)
            } else {
                target += child to relative
            }
        }
    }

    suspend fun extractArchive(
        archiveFile: File,
        destinationDir: File,
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            destinationDir.mkdirs()
            val canonicalDest = destinationDir.canonicalPath
            val ext = archiveFile.extension.lowercase(Locale.ROOT)
            val nameLower = archiveFile.name.lowercase(Locale.ROOT)

            when {
                ext in setOf("zip", "jar", "apk", "aab") -> {
                    ZipInputStream(BufferedInputStream(FileInputStream(archiveFile))).use { zis ->
                        val buffer = ByteArray(16 * 1024)
                        var entry = zis.nextEntry
                        var count = 0
                        while (entry != null) {
                            val outFile = safeResolve(destinationDir, canonicalDest, entry.name)
                            if (entry.isDirectory) {
                                outFile.mkdirs()
                            } else {
                                outFile.parentFile?.mkdirs()
                                FileOutputStream(outFile).use { fos ->
                                    var len = zis.read(buffer)
                                    while (len != -1) {
                                        fos.write(buffer, 0, len)
                                        len = zis.read(buffer)
                                    }
                                }
                            }
                            count++
                            onProgress((count % 100) / 100f, entry.name)
                            zis.closeEntry()
                            entry = zis.nextEntry
                        }
                    }
                }
                nameLower.endsWith(".tar.gz") || ext == "tgz" -> {
                    FileInputStream(archiveFile).use { fis ->
                        GzipCompressorInputStream(BufferedInputStream(fis)).use { gz ->
                            TarArchiveInputStream(gz).use { tar ->
                                extractTar(tar, destinationDir, canonicalDest, onProgress)
                            }
                        }
                    }
                }
                ext == "tar" -> {
                    FileInputStream(archiveFile).use { fis ->
                        TarArchiveInputStream(BufferedInputStream(fis)).use { tar ->
                            extractTar(tar, destinationDir, canonicalDest, onProgress)
                        }
                    }
                }
                ext in setOf("gz", "gzip") -> {
                    val outName = archiveFile.nameWithoutExtension.ifBlank { "extracted_file" }
                    val outFile = safeResolve(destinationDir, canonicalDest, outName)
                    FileInputStream(archiveFile).use { fis ->
                        GzipCompressorInputStream(BufferedInputStream(fis)).use { gz ->
                            FileOutputStream(outFile).use { fos -> gz.copyTo(fos) }
                        }
                    }
                }
                else -> error("Extraction for .$ext archives is not natively supported")
            }
            onProgress(1f, destinationDir.name)
            destinationDir
        }
    }

    private fun extractTar(
        tar: TarArchiveInputStream,
        destinationDir: File,
        canonicalDest: String,
        onProgress: (Float, String) -> Unit
    ) {
        val buffer = ByteArray(16 * 1024)
        var entry = tar.nextEntry
        var count = 0
        while (entry != null) {
            val outFile = safeResolve(destinationDir, canonicalDest, entry.name)
            if (entry.isDirectory) {
                outFile.mkdirs()
            } else {
                outFile.parentFile?.mkdirs()
                FileOutputStream(outFile).use { fos ->
                    var len = tar.read(buffer)
                    while (len != -1) {
                        fos.write(buffer, 0, len)
                        len = tar.read(buffer)
                    }
                }
            }
            count++
            onProgress((count % 100) / 100f, entry.name)
            entry = tar.nextEntry
        }
    }

    private fun safeResolve(destDir: File, canonicalDest: String, entryName: String): File {
        val candidate = File(destDir, entryName)
        val canonicalCandidate = candidate.canonicalPath
        if (!canonicalCandidate.startsWith(canonicalDest + File.separator) && canonicalCandidate != canonicalDest) {
            throw SecurityException("Blocked unsafe archive entry path: $entryName")
        }
        return candidate
    }
}

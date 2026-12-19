package com.graphium.documentui.core.data.tools

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

enum class TargetImageFormat(val label: String, val extension: String) {
    JPEG("JPEG", "jpg"),
    PNG("PNG", "png"),
    WEBP("WebP", "webp")
}

class BatchConverter {

    suspend fun convertImages(
        sourcePaths: List<String>,
        outputDir: File,
        format: TargetImageFormat,
        quality: Int = 90
    ): Result<List<File>> = withContext(Dispatchers.IO) {
        runCatching {
            outputDir.mkdirs()
            val outputs = mutableListOf<File>()
            val compressFormat = when (format) {
                TargetImageFormat.JPEG -> Bitmap.CompressFormat.JPEG
                TargetImageFormat.PNG -> Bitmap.CompressFormat.PNG
                TargetImageFormat.WEBP -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Bitmap.CompressFormat.WEBP_LOSSY
                } else {
                    @Suppress("DEPRECATION")
                    Bitmap.CompressFormat.WEBP
                }
            }
            sourcePaths.forEach { path ->
                val src = File(path)
                if (!src.exists()) return@forEach
                val bitmap = BitmapFactory.decodeFile(src.absolutePath) ?: return@forEach
                try {
                    val dest = File(outputDir, "${src.nameWithoutExtension}_converted.${format.extension}")
                    FileOutputStream(dest).use { fos ->
                        bitmap.compress(compressFormat, quality.coerceIn(10, 100), fos)
                    }
                    outputs += dest
                } finally {
                    bitmap.recycle()
                }
            }
            require(outputs.isNotEmpty()) { "No valid image files could be decoded" }
            outputs
        }
    }

    suspend fun imagesToPdf(
        imagePaths: List<String>,
        outputPdf: File
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            outputPdf.parentFile?.mkdirs()
            val pdf = PdfDocument()
            var pageCount = 0
            try {
                imagePaths.forEach { path ->
                    val bitmap = BitmapFactory.decodeFile(path) ?: return@forEach
                    try {
                        val pageWidth = 595 // A4 @ 72dpi
                        val pageHeight = 842
                        val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, ++pageCount).create()
                        val page = pdf.startPage(pageInfo)
                        val canvas: Canvas = page.canvas
                        canvas.drawColor(Color.WHITE)
                        val scale = minOf(
                            (pageWidth - 48f) / bitmap.width.coerceAtLeast(1),
                            (pageHeight - 48f) / bitmap.height.coerceAtLeast(1)
                        )
                        val drawW = bitmap.width * scale
                        val drawH = bitmap.height * scale
                        val left = (pageWidth - drawW) / 2f
                        val top = (pageHeight - drawH) / 2f
                        val scaled = Bitmap.createScaledBitmap(bitmap, drawW.toInt().coerceAtLeast(1), drawH.toInt().coerceAtLeast(1), true)
                        canvas.drawBitmap(scaled, left, top, null)
                        scaled.recycle()
                        pdf.finishPage(page)
                    } finally {
                        bitmap.recycle()
                    }
                }
                require(pageCount > 0) { "No decodable images provided for PDF export" }
                FileOutputStream(outputPdf).use { fos -> pdf.writeTo(fos) }
            } finally {
                pdf.close()
            }
            outputPdf
        }
    }

    suspend fun textFileToPdf(
        sourceFile: File,
        outputPdf: File
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            require(sourceFile.exists() && sourceFile.isFile) { "Source file missing" }
            val lines = sourceFile.readLines().take(2000)
            outputPdf.parentFile?.mkdirs()
            val pdf = PdfDocument()
            val paint = Paint().apply {
                color = Color.BLACK
                textSize = 11f
                isAntiAlias = true
            }
            val pageWidth = 595
            val pageHeight = 842
            val margin = 36f
            val lineHeight = 16f
            val maxLinesPerPage = ((pageHeight - margin * 2) / lineHeight).toInt().coerceAtLeast(1)
            try {
                val chunks = lines.chunked(maxLinesPerPage).ifEmpty { listOf(listOf("")) }
                chunks.forEachIndexed { pageIndex, pageLines ->
                    val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageIndex + 1).create()
                    val page = pdf.startPage(pageInfo)
                    page.canvas.drawColor(Color.WHITE)
                    var y = margin + lineHeight
                    pageLines.forEach { line ->
                        page.canvas.drawText(line.take(92), margin, y, paint)
                        y += lineHeight
                    }
                    pdf.finishPage(page)
                }
                FileOutputStream(outputPdf).use { fos -> pdf.writeTo(fos) }
            } finally {
                pdf.close()
            }
            outputPdf
        }
    }

    suspend fun csvToJson(
        csvFile: File,
        outputJson: File
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val rows = OfficeDocumentParser.parseDelimitedFile(csvFile)
            require(rows.size >= 2) { "CSV needs a header row and at least one data row" }
            val headers = rows.first()
            val array = JSONArray()
            rows.drop(1).forEach { row ->
                val obj = JSONObject()
                headers.forEachIndexed { index, header ->
                    obj.put(header.ifBlank { "col_$index" }, row.getOrElse(index) { "" })
                }
                array.put(obj)
            }
            outputJson.parentFile?.mkdirs()
            outputJson.writeText(array.toString(2))
            outputJson
        }
    }
}

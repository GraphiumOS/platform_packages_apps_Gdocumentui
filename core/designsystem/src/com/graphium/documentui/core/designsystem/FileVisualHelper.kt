package com.graphium.documentui.core.designsystem

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.view.View
import android.widget.ImageView
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import com.graphium.documentui.core.model.DocumentItem
import com.graphium.documentui.core.model.FileCategory
import com.graphium.documentui.core.model.FileTypeRegistry
import com.graphium.documentui.core.model.ViewerKind

data class VisualSpec(
    @DrawableRes val iconRes: Int,
    @ColorRes val colorRes: Int
)

object FileVisualHelper {

    fun specForCategory(category: FileCategory): VisualSpec = when (category) {
        FileCategory.DOCUMENTS -> VisualSpec(R.drawable.ic_document, R.color.cat_documents)
        FileCategory.IMAGES -> VisualSpec(R.drawable.ic_image, R.color.cat_images)
        FileCategory.VIDEOS -> VisualSpec(R.drawable.ic_video, R.color.cat_videos)
        FileCategory.AUDIO -> VisualSpec(R.drawable.ic_audio, R.color.cat_audio)
        FileCategory.ARCHIVES -> VisualSpec(R.drawable.ic_archive, R.color.cat_archives)
        FileCategory.APKS -> VisualSpec(R.drawable.ic_apk, R.color.cat_apks)
        FileCategory.DOWNLOADS -> VisualSpec(R.drawable.ic_download, R.color.cat_downloads)
        FileCategory.RECENT -> VisualSpec(R.drawable.ic_history, R.color.cat_recent)
        FileCategory.LARGE -> VisualSpec(R.drawable.ic_storage, R.color.cat_large)
        FileCategory.DUPLICATES -> VisualSpec(R.drawable.ic_clean, R.color.cat_duplicates)
        FileCategory.HIDDEN -> VisualSpec(R.drawable.ic_hidden, R.color.cat_hidden)
        FileCategory.UNKNOWN -> VisualSpec(R.drawable.ic_file_generic, R.color.cat_unknown)
    }

    fun specForDocument(item: DocumentItem): VisualSpec {
        if (item.isDirectory) return VisualSpec(R.drawable.ic_folder, R.color.cat_folder)
        val ext = item.extension.lowercase()
        return when {
            ext == "pdf" -> VisualSpec(R.drawable.ic_pdf, R.color.cat_pdf)
            ext in setOf("xls", "xlsx", "csv", "tsv", "ods") -> VisualSpec(R.drawable.ic_spreadsheet, R.color.cat_spreadsheet)
            ext in setOf("ppt", "pptx", "odp") -> VisualSpec(R.drawable.ic_presentation, R.color.cat_presentation)
            ext in setOf("kt", "kts", "java", "py", "cpp", "c", "h", "js", "ts", "html", "css", "xml", "json", "md", "yaml", "yml", "sh", "sql") ->
                VisualSpec(R.drawable.ic_code, R.color.cat_code)
            else -> when (FileTypeRegistry.viewerKindFor(item)) {
                ViewerKind.IMAGE -> VisualSpec(R.drawable.ic_image, R.color.cat_images)
                ViewerKind.VIDEO -> VisualSpec(R.drawable.ic_video, R.color.cat_videos)
                ViewerKind.AUDIO -> VisualSpec(R.drawable.ic_audio, R.color.cat_audio)
                ViewerKind.ARCHIVE -> VisualSpec(R.drawable.ic_archive, R.color.cat_archives)
                ViewerKind.APK -> VisualSpec(R.drawable.ic_apk, R.color.cat_apks)
                ViewerKind.TEXT_CODE, ViewerKind.OFFICE_DOC -> VisualSpec(R.drawable.ic_document, R.color.cat_documents)
                else -> VisualSpec(R.drawable.ic_file_generic, R.color.cat_unknown)
            }
        }
    }

    fun applyBadge(context: Context, badgeContainer: View, iconView: ImageView, spec: VisualSpec) {
        val color = ContextCompat.getColor(context, spec.colorRes)
        val bgTint = ColorUtils.setAlphaComponent(color, 36)
        badgeContainer.setBackgroundResource(R.drawable.bg_icon_badge)
        badgeContainer.backgroundTintList = ColorStateList.valueOf(bgTint)
        iconView.setImageResource(spec.iconRes)
        iconView.imageTintList = ColorStateList.valueOf(color)
        iconView.setBackgroundColor(Color.TRANSPARENT)
    }
}

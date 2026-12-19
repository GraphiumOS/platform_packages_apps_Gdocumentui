package com.graphium.documentui.core.designsystem

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.graphium.documentui.core.model.FileCategory
import com.graphium.documentui.core.model.StorageBreakdown

/**
 * Animated-ready segmented rounded pill bar displaying storage utilization by file category.
 */
class StorageUsageBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var breakdown: StorageBreakdown = StorageBreakdown()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clipPath = Path()
    private val boundsRect = RectF()
    private val segmentGapPx = resources.displayMetrics.density * 2f

    private val orderedCategories = listOf(
        FileCategory.DOCUMENTS to R.color.cat_documents,
        FileCategory.IMAGES to R.color.cat_images,
        FileCategory.VIDEOS to R.color.cat_videos,
        FileCategory.AUDIO to R.color.cat_audio,
        FileCategory.ARCHIVES to R.color.cat_archives,
        FileCategory.APKS to R.color.cat_apks
    )

    fun setBreakdown(newBreakdown: StorageBreakdown) {
        breakdown = newBreakdown
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val radius = h / 2f
        boundsRect.set(0f, 0f, w, h)
        clipPath.reset()
        clipPath.addRoundRect(boundsRect, radius, radius, Path.Direction.CW)

        canvas.save()
        canvas.clipPath(clipPath)

        // Track background
        paint.color = 0x22808080
        canvas.drawRect(boundsRect, paint)

        val total = breakdown.totalBytes.coerceAtLeast(1L).toFloat()
        var currentX = 0f
        var accounted = 0L

        for ((cat, colorRes) in orderedCategories) {
            val bytes = breakdown.bytesByCategory[cat] ?: 0L
            accounted += bytes
            val segW = (bytes / total) * w
            if (segW >= 4f) {
                paint.color = ContextCompat.getColor(context, colorRes)
                canvas.drawRect(currentX, 0f, (currentX + segW - segmentGapPx).coerceAtLeast(currentX + 2f), h, paint)
                currentX += segW
            }
        }

        val otherUsed = (breakdown.usedBytes - accounted).coerceAtLeast(0L)
        val otherW = (otherUsed / total) * w
        if (otherW >= 4f) {
            paint.color = ContextCompat.getColor(context, R.color.cat_unknown)
            canvas.drawRect(currentX, 0f, (currentX + otherW).coerceAtMost(w), h, paint)
        }

        canvas.restore()
    }
}

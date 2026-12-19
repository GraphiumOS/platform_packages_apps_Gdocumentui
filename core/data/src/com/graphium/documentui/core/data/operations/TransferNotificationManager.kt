package com.graphium.documentui.core.data.operations

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.graphium.documentui.core.model.TransferStatus
import com.graphium.documentui.core.model.TransferTask

/**
 * Publishes ongoing file-transfer notifications using Android's live-progress notification APIs
 * plus GraphiumOS Dynamic Island metadata extras so ongoing copy/move/compress/extract tasks
 * surface natively in the status pill / Dynamic Island.
 */
class TransferNotificationManager(private val context: Context) {

    companion object {
        const val CHANNEL_ID = "graphium_transfers_live"
        private const val CHANNEL_NAME = "File Transfers & Dynamic Island"
        private const val EXTRA_DYNAMIC_ISLAND_ENABLED = "graphium.dynamic_island.enabled"
        private const val EXTRA_DYNAMIC_ISLAND_CATEGORY = "graphium.dynamic_island.category"
        private const val EXTRA_DYNAMIC_ISLAND_PROGRESS = "graphium.dynamic_island.progress"
    }

    init {
        ensureChannel()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val existing = manager.getNotificationChannel(CHANNEL_ID)
            if (existing == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    CHANNEL_NAME,
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Ongoing file transfers, indexing, and GraphiumOS Dynamic Island live status"
                    setShowBadge(false)
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    @android.annotation.SuppressLint("MissingPermission")
    fun updateNotification(task: TransferTask) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val notifId = task.id.hashCode()
        val progressPercent = (task.progress * 100).toInt().coerceIn(0, 100)
        val islandExtras = Bundle().apply {
            putBoolean(EXTRA_DYNAMIC_ISLAND_ENABLED, true)
            putString(EXTRA_DYNAMIC_ISLAND_CATEGORY, "file_transfer")
            putInt(EXTRA_DYNAMIC_ISLAND_PROGRESS, progressPercent)
        }

        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val contentPendingIntent = launchIntent?.let {
            PendingIntent.getActivity(
                context,
                notifId,
                it,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(task.title)
            .setContentText(task.subtitle)
            .setOnlyAlertOnce(true)
            .setOngoing(task.status == TransferStatus.RUNNING)
            .setRequestPromotedOngoing(task.status == TransferStatus.RUNNING)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .addExtras(islandExtras)
        if (contentPendingIntent != null) {
            builder.setContentIntent(contentPendingIntent)
        }

        if (task.status == TransferStatus.RUNNING) {
            builder.setProgress(100, progressPercent, task.totalItems <= 0)
        } else {
            builder.setSmallIcon(
                if (task.status == TransferStatus.COMPLETED) {
                    android.R.drawable.stat_sys_download_done
                } else {
                    android.R.drawable.stat_notify_error
                }
            )
            builder.setProgress(0, 0, false)
            builder.setAutoCancel(true)
        }

        runCatching {
            NotificationManagerCompat.from(context).notify(notifId, builder.build())
        }
    }

    fun cancel(taskId: String) {
        runCatching {
            NotificationManagerCompat.from(context).cancel(taskId.hashCode())
        }
    }
}

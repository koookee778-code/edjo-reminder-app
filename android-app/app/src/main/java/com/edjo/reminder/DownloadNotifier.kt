package com.edjo.reminder

import android.app.DownloadManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The download notification that comes down over whatever he is doing, with live progress —
 * same idea as the payment card. The number comes from the phone's own download manager.
 */
object DownloadNotifier {
    const val CH_DOWNLOADS = "edjo_downloads"
    private const val ID = 9100
    private var watcher: Job? = null

    fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CH_DOWNLOADS, "تحميلات إدجو", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "تقدم التحميل لحظة بلحظة"
                setShowBadge(true)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            }
        )
    }

    fun start(ctx: Context, record: DownloadRecord, dmId: Long) {
        ensureChannel(ctx)
        post(ctx, record.fileName, 0, 0, "بدأ التنزيل")
        watch(ctx, record, dmId)
    }

    fun post(ctx: Context, title: String, done: Long, total: Long, text: String) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val open = PendingIntent.getActivity(
            ctx, ID,
            Intent(ctx, MainActivity::class.java).putExtra("tab", "downloads"),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(ctx, CH_DOWNLOADS)
            .setSmallIcon(R.drawable.ic_stat_edjo)
            .setColor(0xFF20FAFD.toInt())
            .setColorized(false)
            .setLargeIcon(android.graphics.BitmapFactory.decodeResource(ctx.resources, R.drawable.edjo_face))
            .setContentTitle(title.ifBlank { "تنزيل من إدجو" })
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
            .setOngoing(total <= 0 || done < total)
        if (total > 0) {
            builder.setProgress(100, ((done * 100) / total).toInt().coerceIn(0, 100), false)
            builder.setSubText(StorageAdvisor.humanSize(done) + " من " + StorageAdvisor.humanSize(total))
        } else {
            builder.setProgress(0, 0, true)
        }
        nm.notify(ID, builder.build())
    }

    private fun watch(ctx: Context, record: DownloadRecord, dmId: Long) {
        watcher?.cancel()
        watcher = CoroutineScope(Dispatchers.IO).launch {
            val dm = ctx.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            var tries = 0
            while (tries < 3600) {
                delay(1000)
                tries++
                var finished = false
                val q = dm.query(DownloadManager.Query().setFilterById(dmId))
                q.use { c ->
                    if (c.moveToFirst()) {
                        val status = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                        val done = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                        val total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                        DownloadStore.upsert(
                            ctx,
                            record.copy(
                                id = "dm_" + dmId,
                                status = when (status) {
                                    DownloadManager.STATUS_SUCCESSFUL -> "done"
                                    DownloadManager.STATUS_FAILED -> "failed"
                                    else -> "running"
                                },
                                bytes = done,
                                totalBytes = total
                            )
                        )
                        post(
                            ctx, record.fileName, done, total,
                            when (status) {
                                DownloadManager.STATUS_SUCCESSFUL -> "خلص ✓"
                                DownloadManager.STATUS_FAILED -> "فشل"
                                else -> "بينزل…"
                            }
                        )
                        finished = status == DownloadManager.STATUS_SUCCESSFUL || status == DownloadManager.STATUS_FAILED
                    } else {
                        finished = true
                    }
                }
                if (finished) break
            }
        }
    }

    fun cancel(ctx: Context) {
        watcher?.cancel()
        watcher = null
        runCatching {
            (ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(ID)
        }
    }
}

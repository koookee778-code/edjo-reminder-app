package com.edjo.reminder

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.webkit.URLUtil

/**
 * Edjo says "نزّل لي الملف ده" and it lands in the phone's Downloads folder, not on the
 * computer. Android's DownloadManager does the transfer, so it keeps going when the app
 * is closed and it survives a dropped connection.
 */
object FileDownloader {
    /** Why the last attempt failed, for the in-app report. Empty when it worked. */
    var lastError: String = ""
        private set

    /** Starts a record from the store (used for retries and alternative sources). */
    fun startRecord(ctx: Context, record: DownloadRecord): Long {
        val item = ReminderItem(
            id = record.id, kind = "download", title = record.fileName,
            body = "", url = record.url, fileName = record.fileName
        )
        val dmId = start(ctx, item)
        if (dmId != 0L) {
            DownloadStore.upsert(ctx, record.copy(id = "dm_" + dmId, status = "running", startedAtMs = System.currentTimeMillis()))
        }
        return dmId
    }

    /** Queues the download and returns its id, or 0 when the request makes no sense. */
    fun start(ctx: Context, item: ReminderItem): Long {
        val url = item.url.trim()
        if (url.isBlank() || !url.startsWith("http")) return 0L
        val guessed = URLUtil.guessFileName(url, null, null)
        val name = item.fileName.trim().ifBlank { guessed }.replace('/', '_').replace('\\', '_')
        lastError = ""
        return runCatching {
            val request = DownloadManager.Request(Uri.parse(url))
                .setTitle(item.title.ifBlank { name })
                .setDescription(item.body.ifBlank { "تنزيل من إدجو" })
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
                .setAllowedOverMetered(true)
                .setAllowedOverRoaming(true)
            val dmId = (ctx.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
            if (dmId != 0L) {
                DownloadNotifier.start(
                    ctx,
                    DownloadRecord(id = "dm_" + dmId, url = url, fileName = name),
                    dmId
                )
            }
            dmId
        }.onFailure { lastError = it.toString() }.getOrDefault(0L)
    }

    fun folderPath(): String = Environment.DIRECTORY_DOWNLOADS
}

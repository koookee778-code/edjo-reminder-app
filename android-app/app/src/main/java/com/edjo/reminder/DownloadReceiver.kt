package com.edjo.reminder

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * Finishes the story for a download: when Android's download manager reports back, the record
 * gets the real result (size, file, error) instead of staying "running".
 */
class DownloadReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != DownloadManager.ACTION_DOWNLOAD_COMPLETE) return
        val dmId = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
        if (dmId <= 0L) return
        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val record = DownloadStore.all(context).firstOrNull { it.id == "dm_" + dmId } ?: return

        val cursor = runCatching { dm.query(DownloadManager.Query().setFilterById(dmId)) }.getOrNull()
        cursor?.use { c ->
            if (!c.moveToFirst()) return@use
            val status = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            val bytes = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
            val total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
            val reasonIdx = c.getColumnIndex(DownloadManager.COLUMN_REASON)
            val reason = if (reasonIdx >= 0) c.getInt(reasonIdx) else 0
            val localUri = c.getString(c.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_URI)).orEmpty()

            when (status) {
                DownloadManager.STATUS_SUCCESSFUL -> DownloadStore.upsert(
                    context,
                    record.copy(status = "done", bytes = if (total > 0) total else bytes, totalBytes = total, localPath = localUri)
                )
                DownloadManager.STATUS_FAILED -> {
                    val next = DownloadPolicy.next(record.copy(bytes = bytes, totalBytes = total), "فشل من المصدر (" + reason + ")")
                    DownloadStore.upsert(context, next)
                    if (next.status == "running" && next.url != record.url) {
                        FileDownloader.startRecord(context, next)
                    }
                }
                else -> DownloadStore.upsert(context, record.copy(status = "running", bytes = bytes, totalBytes = total))
            }
        }
    }

    companion object {
        fun openFile(ctx: Context, record: DownloadRecord) {
            val uri = record.localPath
            if (uri.isBlank()) return
            runCatching {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }
}

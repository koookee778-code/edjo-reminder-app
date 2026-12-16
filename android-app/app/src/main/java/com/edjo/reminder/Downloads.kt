package com.edjo.reminder

import android.content.Context
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** Where a download should land: this phone, or Edjo's own computer. */
enum class DownloadTarget { PHONE, COMPUTER }

/** One download Edjo asked for, with everything the tab and the retry logic need. */
data class DownloadRecord(
    val id: String,
    val url: String,
    val fileName: String,
    val target: DownloadTarget = DownloadTarget.PHONE,
    val status: String = "queued",
    val bytes: Long = 0L,
    val totalBytes: Long = 0L,
    val attempts: Int = 0,
    val lastError: String = "",
    val alternativeUrl: String = "",
    val startedAtMs: Long = 0L,
    val localPath: String = "",
    val deviceLabel: String = ""
) {
    val progress: Int
        get() = if (totalBytes <= 0L) 0 else ((bytes * 100) / totalBytes).toInt().coerceIn(0, 100)
}

/** Remembers every download so the tab shows history, not just what is running now. */
object DownloadStore {
    private const val KEY = "downloads_json"
    private const val MAX = 60

    fun all(ctx: Context): List<DownloadRecord> {
        val raw = Prefs.sp(ctx).getString(KEY, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { fromJson(it) } }
        }.getOrDefault(emptyList())
    }

    fun save(ctx: Context, records: List<DownloadRecord>) {
        val arr = JSONArray()
        records.take(MAX).forEach { arr.put(toJson(it)) }
        Prefs.sp(ctx).edit().putString(KEY, arr.toString()).apply()
    }

    fun upsert(ctx: Context, record: DownloadRecord): List<DownloadRecord> {
        val current = all(ctx).toMutableList()
        val idx = current.indexOfFirst { it.id == record.id }
        if (idx >= 0) current[idx] = record else current.add(0, record)
        save(ctx, current)
        return current
    }

    fun find(ctx: Context, id: String): DownloadRecord? = all(ctx).firstOrNull { it.id == id }

    private fun toJson(r: DownloadRecord) = JSONObject()
        .put("id", r.id).put("url", r.url).put("fileName", r.fileName)
        .put("target", r.target.name).put("status", r.status)
        .put("bytes", r.bytes).put("totalBytes", r.totalBytes)
        .put("attempts", r.attempts).put("lastError", r.lastError)
        .put("alternativeUrl", r.alternativeUrl).put("startedAtMs", r.startedAtMs)
        .put("localPath", r.localPath).put("deviceLabel", r.deviceLabel)

    private fun fromJson(o: JSONObject) = DownloadRecord(
        id = o.optString("id"),
        url = o.optString("url"),
        fileName = o.optString("fileName"),
        target = runCatching { DownloadTarget.valueOf(o.optString("target", "PHONE")) }.getOrDefault(DownloadTarget.PHONE),
        status = o.optString("status", "queued"),
        bytes = o.optLong("bytes"),
        totalBytes = o.optLong("totalBytes"),
        attempts = o.optInt("attempts"),
        lastError = o.optString("lastError"),
        alternativeUrl = o.optString("alternativeUrl"),
        startedAtMs = o.optLong("startedAtMs"),
        localPath = o.optString("localPath"),
        deviceLabel = o.optString("deviceLabel")
    )
}

/**
 * Retry rules, kept as a pure decision so they can be tested without a real download.
 * A failure is retried a few times; if Edjo offered another source we switch to it instead
 * of hammering the same broken link.
 */
object DownloadPolicy {
    const val MAX_ATTEMPTS = 3

    fun next(record: DownloadRecord, failedWith: String): DownloadRecord {
        val attempts = record.attempts + 1
        val alt = record.alternativeUrl
        return when {
            alt.isNotBlank() -> record.copy(
                url = alt, alternativeUrl = "", attempts = attempts,
                status = "running", lastError = failedWith
            )
            attempts < MAX_ATTEMPTS -> record.copy(attempts = attempts, status = "running", lastError = failedWith)
            else -> record.copy(attempts = attempts, status = "failed", lastError = failedWith)
        }
    }

    fun isSourceProblem(httpCode: Int): Boolean = httpCode >= 400
}

/** What Edjo needs to pick the right file for this phone. Read from the device, never guessed. */
object DeviceInfo {
    fun summary(): String {
        val abis = runCatching { Build.SUPPORTED_ABIS.joinToString(",") }.getOrDefault("")
        return listOf(
            "manufacturer=" + Build.MANUFACTURER,
            "model=" + Build.MODEL,
            "android=" + Build.VERSION.RELEASE,
            "sdk=" + Build.VERSION.SDK_INT,
            "abi=" + abis
        ).joinToString(";")
    }

    fun density(ctx: Context): String = runCatching {
        String.format(Locale.US, "%.0f", ctx.resources.displayMetrics.densityDpi.toFloat())
    }.getOrDefault("")
}

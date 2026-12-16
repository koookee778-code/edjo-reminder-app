package com.edjo.reminder

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

/**
 * A file Edjo sent into the chat: what the server said it is, and nothing more.
 *
 * The app never opens a path it was handed. The only thing it trusts from the server is an
 * https URL it fetches itself, and the file it writes lands under the app's own folder with a
 * name built here — so a message can never point the app at a path on the phone.
 */
data class ChatAttachment(
    val id: String,
    val name: String,
    val mime: String,
    val size: Long,
    val url: String
) {
    /** the size as a person reads it */
    fun sizeText(): String = when {
        size <= 0L -> "حجم غير معروف"
        size < 1024L -> "$size بايت"
        size < 1024L * 1024L -> "${size / 1024} كيلو"
        else -> String.format(Locale.US, "%.1f ميجا", size / 1024.0 / 1024.0)
    }

    /** a big file asks before it eats the data plan */
    fun isBig(): Boolean = size > 5L * 1024L * 1024L

    companion object {
        /**
         * Reads one attachment from the server's JSON. Returns null when the entry is not usable:
         * a missing id, a missing name, or a link that is not http(s). A rejected entry is not
         * shown at all rather than shown and failing later.
         */
        fun from(o: JSONObject): ChatAttachment? {
            val id = o.optString("id").trim()
            val name = o.optString("name").trim().ifBlank { o.optString("filename").trim() }
            val url = o.optString("url").trim()
            if (id.isBlank() || name.isBlank()) return null
            if (!(url.startsWith("https://") || url.startsWith("http://"))) return null
            return ChatAttachment(
                id = id,
                name = name,
                mime = o.optString("mime").ifBlank { "application/octet-stream" },
                size = o.optLong("size", 0L),
                url = url
            )
        }

        fun list(a: JSONArray?): List<ChatAttachment> {
            if (a == null) return emptyList()
            return (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { from(it) } }
        }

        fun toJson(a: ChatAttachment): JSONObject = JSONObject()
            .put("id", a.id).put("name", a.name).put("mime", a.mime)
            .put("size", a.size).put("url", a.url)

        fun array(list: List<ChatAttachment>): JSONArray {
            val arr = JSONArray()
            list.forEach { arr.put(toJson(it)) }
            return arr
        }
    }
}

/** Where a downloaded attachment stands. */
enum class AttachmentState { REMOTE, DOWNLOADING, READY, FAILED }

data class AttachmentFile(val state: AttachmentState, val path: String = "", val error: String = "")

/**
 * Downloads chat attachments into the app's own folder and opens them through a FileProvider.
 *
 * The name on disk is built here from the attachment id and a sanitised file name, so the server
 * cannot choose where anything is written. State is kept in preferences, so a file downloaded
 * once stays downloaded across restarts.
 */
object ChatAttachmentStore {
    private const val KEY = "chat_attachments_json"

    private fun dir(ctx: Context): File =
        File(ctx.filesDir, "chat_files").apply { mkdirs() }

    private fun stateMap(ctx: Context): MutableMap<String, AttachmentFile> {
        val raw = Prefs.sp(ctx).getString(KEY, null) ?: return mutableMapOf()
        return runCatching {
            val o = JSONObject(raw)
            val out = mutableMapOf<String, AttachmentFile>()
            o.keys().forEach { k ->
                val e = o.optJSONObject(k) ?: return@forEach
                val st = runCatching { AttachmentState.valueOf(e.optString("state")) }
                    .getOrDefault(AttachmentState.REMOTE)
                out[k] = AttachmentFile(st, e.optString("path"), e.optString("error"))
            }
            out
        }.getOrDefault(mutableMapOf())
    }

    private fun saveMap(ctx: Context, map: Map<String, AttachmentFile>) {
        val o = JSONObject()
        map.forEach { (k, v) ->
            o.put(k, JSONObject().put("state", v.state.name).put("path", v.path).put("error", v.error))
        }
        Prefs.sp(ctx).edit().putString(KEY, o.toString()).apply()
    }

    fun state(ctx: Context, attachment: ChatAttachment): AttachmentFile {
        val s = stateMap(ctx)[attachment.id] ?: return AttachmentFile(AttachmentState.REMOTE)
        if (s.state == AttachmentState.READY && !File(s.path).exists()) {
            return AttachmentFile(AttachmentState.REMOTE)
        }
        return s
    }

    /** A file name that cannot escape the app's folder, whatever the server called it. */
    fun safeName(attachment: ChatAttachment): String {
        val cleaned = attachment.name
            .replace('/', '_').replace('\\', '_').replace("..", "_")
            .filter { !it.isISOControl() }
            .take(80)
            .ifBlank { "file" }
        return attachment.id.replace(Regex("[^A-Za-z0-9_-]"), "_").take(24) + "-" + cleaned
    }

    /**
     * Fetches the file into the app folder. [onState] is called on the caller's thread with
     * DOWNLOADING first and then READY or FAILED.
     */
    fun download(
        ctx: Context,
        attachment: ChatAttachment,
        onState: (AttachmentFile) -> Unit = {}
    ) {
        val map = stateMap(ctx)
        map[attachment.id] = AttachmentFile(AttachmentState.DOWNLOADING)
        saveMap(ctx, map)
        onState(AttachmentFile(AttachmentState.DOWNLOADING))

        val target = File(dir(ctx), safeName(attachment))
        val result = runCatching {
            val req = Request.Builder().url(attachment.url).get().build()
            ApiClient.http.newCall(req).execute().use { res ->
                if (!res.isSuccessful) error("السيرفر رد بـ" + res.code)
                val body = res.body ?: error("مفيش ملف في الرد")
                target.outputStream().use { out -> body.byteStream().copyTo(out) }
            }
            AttachmentFile(AttachmentState.READY, target.absolutePath)
        }.getOrElse { t ->
            runCatching { target.delete() }
            AttachmentFile(AttachmentState.FAILED, error = t.message.orEmpty().take(120))
        }

        val after = stateMap(ctx)
        after[attachment.id] = result
        saveMap(ctx, after)
        onState(result)
    }

    /** Opens a downloaded file with whatever app handles its type. */
    fun openIntent(ctx: Context, attachment: ChatAttachment, file: AttachmentFile): Intent? {
        if (file.state != AttachmentState.READY) return null
        val f = File(file.path)
        if (!f.exists()) return null
        return runCatching {
            val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, attachment.mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }.getOrNull()
    }
}

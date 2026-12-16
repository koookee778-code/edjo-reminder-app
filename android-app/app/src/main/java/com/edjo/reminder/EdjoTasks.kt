package com.edjo.reminder

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * One piece of work Edjo is doing while he keeps talking.
 *
 * The server is the source of truth for tasks it starts; the app mirrors them here so the chat can
 * show one line and a cancel button without asking the server on every frame. Tasks the app runs
 * itself (a download, for example) use the same shape.
 */
data class EdjoTask(
    val id: String,
    val title: String,
    val state: String,           // queued | running | done | failed | cancelled
    val step: Int = 0,
    val total: Int = 0,
    val label: String = "",
    val spokenSummary: String = "",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val cancellable: Boolean = true
) {
    val isActive: Boolean get() = state == "queued" || state == "running"

    /** "١ من ٢" style progress, empty when the task has no steps */
    fun progressText(): String = if (total > 0) "$step من $total" else ""
}

/**
 * The task mirror: a small in-memory map, written to one JSON file so a restart does not lose
 * what the user was promised. Nothing here blocks the voice path — it is all bookkeeping.
 */
object EdjoTasks {
    private const val FILE_NAME = "edjo-tasks.json"
    private val tasks = LinkedHashMap<String, EdjoTask>()
    private var loaded = false

    @Synchronized
    fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        val file = File(ctx.filesDir, FILE_NAME)
        if (!file.exists()) return
        runCatching {
            val arr = JSONArray(file.readText())
            for (i in 0 until arr.length()) {
                val t = fromJson(arr.getJSONObject(i))
                tasks[t.id] = t
            }
        }
    }

    @Synchronized
    fun save(ctx: Context) {
        runCatching {
            val arr = JSONArray()
            tasks.values.toList().takeLast(50).forEach { arr.put(toJson(it)) }
            File(ctx.filesDir, FILE_NAME).writeText(arr.toString())
        }
    }

    /** Adds or replaces a task. Returns the stored copy. */
    @Synchronized
    fun upsert(ctx: Context, task: EdjoTask): EdjoTask {
        val now = System.currentTimeMillis()
        val stored = task.copy(
            createdAt = if (task.createdAt > 0L) task.createdAt else now,
            updatedAt = now
        )
        tasks[stored.id] = stored
        save(ctx)
        return stored
    }

    @Synchronized
    fun get(id: String): EdjoTask? = tasks[id]

    /** Everything worth showing, newest first: active tasks first, then the last finished ones. */
    @Synchronized
    fun list(): List<EdjoTask> =
        tasks.values.sortedWith(
            compareByDescending<EdjoTask> { it.isActive }.thenByDescending { it.updatedAt }
        )

    @Synchronized
    fun active(): List<EdjoTask> = tasks.values.filter { it.isActive }.sortedBy { it.createdAt }

    /** Only a task the server said can be cancelled, and only while it is still active. */
    @Synchronized
    fun cancel(ctx: Context, id: String): Boolean {
        val t = tasks[id] ?: return false
        if (!t.isActive || !t.cancellable) return false
        tasks[id] = t.copy(state = "cancelled", updatedAt = System.currentTimeMillis())
        save(ctx)
        return true
    }

    /** The one line the chat shows above the input, or null when nothing is running. */
    @Synchronized
    fun headline(): String? {
        val running = active()
        if (running.isEmpty()) return null
        val first = running.first()
        val progress = first.progressText()
        val suffix = if (running.size > 1) " (و${running.size - 1} كمان)" else ""
        val label = first.label.ifBlank { first.title }
        return if (progress.isBlank()) "$label$suffix" else "$label — $progress$suffix"
    }

    /**
     * The downloads the app is running right now, as tasks. A download is the one long job the app
     * already does itself, so the chat line has something real to show before the server sends
     * its own tasks. Nothing here touches the download code: it reads the store it already keeps.
     */
    @Synchronized
    fun syncFromDownloads(ctx: Context) {
        val records = runCatching { DownloadStore.all(ctx) }.getOrDefault(emptyList())
        val live = HashSet<String>()
        records.forEach { r ->
            val id = "download:" + r.id
            val active = r.status == "queued" || r.status == "downloading" || r.status == "running"
            if (active) {
                live.add(id)
                // the download already knows its own percent, so the label carries it and the
                // step/total pair stays empty (a byte count would read as a fake 37 of 100)
                val label = if (r.progress > 0) "بنزّل ${r.fileName} (${r.progress}%)" else "بنزّل ${r.fileName}"
                val stored = tasks[id]
                if (stored == null || stored.state != "running" || stored.label != label) {
                    tasks[id] = EdjoTask(
                        id = id,
                        title = r.fileName,
                        state = "running",
                        step = 0,
                        total = 0,
                        label = label,
                        createdAt = if (r.startedAtMs > 0) r.startedAtMs else System.currentTimeMillis(),
                        updatedAt = System.currentTimeMillis(),
                        cancellable = true
                    )
                }
            } else {
                val stored = tasks[id] ?: return@forEach
                if (stored.isActive) {
                    tasks[id] = stored.copy(
                        state = if (r.status == "done") "done" else "failed",
                        label = if (r.status == "done") "خلص تنزيل ${r.fileName}" else "فشل تنزيل ${r.fileName}",
                        updatedAt = System.currentTimeMillis()
                    )
                }
            }
        }
        // a mirror entry whose download vanished from the store is stale
        val stale = tasks.keys.filter { it.startsWith("download:") && it !in live && tasks[it]?.isActive == true }
        stale.forEach { tasks[it] = tasks.getValue(it).copy(state = "cancelled", updatedAt = System.currentTimeMillis()) }
    }

    /** Test seam: the mirror is a singleton, so tests start from empty. */
    @Synchronized
    internal fun resetForTests() {
        tasks.clear()
        loaded = true
    }

    fun toJson(t: EdjoTask): JSONObject = JSONObject()
        .put("id", t.id)
        .put("title", t.title)
        .put("state", t.state)
        .put("step", t.step)
        .put("total", t.total)
        .put("label", t.label)
        .put("spokenSummary", t.spokenSummary)
        .put("createdAt", t.createdAt)
        .put("updatedAt", t.updatedAt)
        .put("cancellable", t.cancellable)

    fun fromJson(o: JSONObject): EdjoTask = EdjoTask(
        id = o.optString("id"),
        title = o.optString("title"),
        state = o.optString("state", "queued"),
        step = o.optInt("step", 0),
        total = o.optInt("total", 0),
        label = o.optString("label"),
        spokenSummary = o.optString("spokenSummary"),
        createdAt = o.optLong("createdAt", 0L),
        updatedAt = o.optLong("updatedAt", 0L),
        cancellable = o.optBoolean("cancellable", true)
    )
}

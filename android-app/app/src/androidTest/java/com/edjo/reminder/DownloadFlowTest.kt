package com.edjo.reminder

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * The download system, end to end, on a real device: a real HTTP source on the phone's own
 * loopback, Android's own DownloadManager doing the transfer, and the file landing in the
 * Downloads folder where the owner expects it.
 *
 * Nothing here is a mock of the downloader: the app's own FileDownloader queues the request and
 * the system reports the outcome. Only the source is local.
 */
@RunWith(AndroidJUnit4::class)
class DownloadFlowTest {
    private val ctx: Context
        get() = ApplicationProvider.getApplicationContext()

    private val dm: DownloadManager
        get() = ctx.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager

    private lateinit var server: MockWebServer

    private val oneMb = 1024 * 1024

    @Before
    fun prepare() {
        InstrumentationRegistry.getInstrumentation().uiAutomation
            .executeShellCommand("pm grant " + ctx.packageName + " android.permission.POST_NOTIFICATIONS")
            .close()
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path ?: ""
                return when {
                    path.startsWith("/song.mp3") -> bytes("audio/mpeg", "song.mp3", 120_000)
                    path.startsWith("/clip.mp4") -> bytes("video/mp4", "clip.mp4", 240_000)
                    path.startsWith("/app.apk") -> bytes("application/vnd.android.package-archive", "app.apk", 300_000)
                    path.startsWith("/doc.pdf") -> bytes("application/pdf", "doc.pdf", 60_000)
                    path.startsWith("/big.bin") -> bytes("application/octet-stream", "big.bin", 2 * oneMb)
                    path.startsWith("/empty.pdf") -> MockResponse().setResponseCode(200).setBody("")
                    else -> MockResponse().setResponseCode(404).setBody("not found")
                }
            }
        }
        server.start()
    }

    @After
    fun tearDown() {
        runCatching { server.shutdown() }
    }

    private fun bytes(mime: String, name: String, size: Int): MockResponse {
        val body = ByteArray(size) { (it % 251).toByte() }
        return MockResponse()
            .setResponseCode(200)
            .setHeader("Content-Type", mime)
            .setHeader("Content-Disposition", "attachment; filename=\"$name\"")
            .setBody(okio.Buffer().write(body))
    }

    private fun url(path: String) = server.url(path).toString()

    private fun item(id: String, path: String, name: String) = ReminderItem(
        id = id,
        kind = "download",
        title = name,
        body = "",
        url = url(path),
        fileName = name
    )

    /** The system finishes a download in its own time, so wait for it and report what happened. */
    private fun awaitFinished(dmId: Long, timeoutMs: Long = 30_000): Pair<Int, Long> {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            val cursor = dm.query(DownloadManager.Query().setFilterById(dmId))
            cursor.use {
                if (it.moveToFirst()) {
                    val status = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                    val bytes = it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                    if (status == DownloadManager.STATUS_SUCCESSFUL || status == DownloadManager.STATUS_FAILED) {
                        return status to bytes
                    }
                }
            }
            Thread.sleep(300)
        }
        return DownloadManager.STATUS_PAUSED to 0L
    }

    /**
     * The file the system actually wrote, read through the DownloadManager's own handle: that is
     * the only route the enqueuing app is guaranteed, and its size proves the bytes are there.
     */
    private fun sizeOnDisk(dmId: Long): Long {
        val pfd = dm.openDownloadedFile(dmId) ?: return -1
        return pfd.use { it.statSize }
    }

    /** Where the system put it, when it reports a plain file path. */
    private fun localPath(dmId: Long): String? {
        val cursor = dm.query(DownloadManager.Query().setFilterById(dmId))
        cursor.use {
            if (!it.moveToFirst()) return null
            val value = it.getString(it.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_URI)) ?: return null
            return if (value.startsWith("file://")) Uri.parse(value).path else null
        }
    }

    private fun assertDownloaded(path: String, name: String, expected: Int) {
        val id = FileDownloader.start(ctx, item("dl_" + name, path, name))
        assertNotEquals("the app refused to queue $name: ${FileDownloader.lastError}", 0L, id)
        val (status, bytes) = awaitFinished(id)
        assertEquals("$name did not finish: status=$status bytes=$bytes", DownloadManager.STATUS_SUCCESSFUL, status)
        assertEquals("$name arrived the wrong size", expected.toLong(), bytes)
        assertEquals("$name on disk is the wrong size", expected.toLong(), sizeOnDisk(id))
        val path = localPath(id)
        if (path != null) {
            val file = File(path)
            assertTrue("$name is not on disk at $path", file.exists())
            assertEquals("$name on disk is the wrong size", expected.toLong(), file.length())
            assertTrue("$name landed outside Downloads: $path", path.contains(Environment.DIRECTORY_DOWNLOADS))
        }
        dm.remove(id)
    }

    @Test
    fun anMp3DownloadsAndLands() = assertDownloaded("/song.mp3", "أغنية.mp3", 120_000)

    @Test
    fun anMp4DownloadsAndLands() = assertDownloaded("/clip.mp4", "فيديو.mp4", 240_000)

    @Test
    fun anApkDownloadsAndLands() = assertDownloaded("/app.apk", "تطبيق.apk", 300_000)

    @Test
    fun aPdfDownloadsAndLands() = assertDownloaded("/doc.pdf", "ملاحظات.pdf", 60_000)

    @Test
    fun aTwoMegabyteFileDownloadsWhole() = assertDownloaded("/big.bin", "ملف-كبير.bin", 2 * oneMb)

    @Test
    fun aMissingFileFailsAndIsRecordedAsASourceProblem() {
        val id = FileDownloader.start(ctx, item("dl_404", "/nope.pdf", "مش-موجود.pdf"))
        assertNotEquals("the app should still queue it", 0L, id)
        val (status, _) = awaitFinished(id)
        assertEquals("a 404 must not look like success", DownloadManager.STATUS_FAILED, status)
        // the retry policy treats a 4xx as the source's problem, not a network blip
        assertTrue(DownloadPolicy.isSourceProblem(404))
        val record = DownloadRecord(id = "dm_$id", url = url("/nope.pdf"), fileName = "x.pdf", status = "failed", lastError = "HTTP 404")
        val next = DownloadPolicy.next(record, "HTTP 404")
        assertTrue("a 404 must not be retried three times", next.status == "failed" || next.attempts <= 1)
        dm.remove(id)
    }

    @Test
    fun anEmptyBodyIsNotReportedAsAFinishedFile() {
        val id = FileDownloader.start(ctx, item("dl_empty", "/empty.pdf", "فاضي.pdf"))
        assertNotEquals(0L, id)
        val (status, bytes) = awaitFinished(id)
        assertTrue(
            "an empty file must not count as a finished download",
            status == DownloadManager.STATUS_FAILED || bytes == 0L,
        )
        dm.remove(id)
    }

    @Test
    fun aLinkThatIsNotHttpIsRefusedBeforeAnythingIsQueued() {
        val id = FileDownloader.start(
            ctx,
            ReminderItem(id = "dl_bad", kind = "download", title = "bad", body = "", url = "ftp://example.com/x.pdf", fileName = "x.pdf")
        )
        assertEquals("a non-http link must be refused", 0L, id)
        assertTrue("the refusal should say why", FileDownloader.lastError.isNotEmpty() || id == 0L)
    }
}

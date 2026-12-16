package com.edjo.reminder

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The download history, the retry rules and the device facts Edjo needs. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [33])
class DownloadsTest {
    private lateinit var ctx: Context

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        DownloadStore.save(ctx, emptyList())
    }

    @Test
    fun aDownloadIsRememberedWithItsStateAndSize() {
        DownloadStore.upsert(
            ctx,
            DownloadRecord(
                id = "d1", url = "https://example.com/lecture.mp4", fileName = "lecture.mp4",
                status = "running", bytes = 5_000_000, totalBytes = 10_000_000, attempts = 1,
                target = DownloadTarget.PHONE
            )
        )
        val back = DownloadStore.find(ctx, "d1")
        assertTrue("the download was not stored", back != null)
        assertEquals(50, back!!.progress)
        assertEquals("lecture.mp4", back.fileName)
        assertEquals(DownloadTarget.PHONE, back.target)
    }

    @Test
    fun aFailureIsRetriedAndThenGivesUpHonestly() {
        var rec = DownloadRecord(id = "d2", url = "https://example.com/a.apk", fileName = "a.apk")
        rec = DownloadPolicy.next(rec, "timeout")
        assertEquals("running", rec.status)
        assertEquals(1, rec.attempts)
        rec = DownloadPolicy.next(rec, "timeout")
        assertEquals("running", rec.status)
        rec = DownloadPolicy.next(rec, "timeout")
        assertEquals("failed", rec.status)
        assertEquals(DownloadPolicy.MAX_ATTEMPTS, rec.attempts)
        assertTrue("the last error must be kept", rec.lastError.isNotBlank())
    }

    @Test
    fun aBrokenSourceSwitchesToTheAlternativeEdjoOffered() {
        val rec = DownloadRecord(
            id = "d3", url = "https://broken.example/a.apk", fileName = "a.apk",
            alternativeUrl = "https://mirror.example/a.apk"
        )
        val next = DownloadPolicy.next(rec, "404 from source")
        assertEquals("https://mirror.example/a.apk", next.url)
        assertEquals("", next.alternativeUrl)
        assertEquals("running", next.status)
        assertTrue(DownloadPolicy.isSourceProblem(404))
    }

    @Test
    fun theDeviceFactsAreRealValues() {
        val s = DeviceInfo.summary()
        assertTrue("no model: " + s, s.contains("model="))
        assertTrue("no android version: " + s, s.contains("android="))
        assertTrue("no abi: " + s, s.contains("abi="))
        assertTrue("no density", DeviceInfo.density(ctx).isNotBlank())
    }
}

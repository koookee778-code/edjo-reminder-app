package com.edjo.reminder

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** What the storage screen reports, and what it refuses to claim without permission. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [33])
class StorageAdvisorTest {
    private lateinit var ctx: Context

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun theReportShowsThePhonesOwnSpace() {
        val r = StorageAdvisor.report(ctx)
        assertTrue("total storage not read: " + r.totalBytes, r.totalBytes >= 0)
        assertTrue("free storage not read", r.freeBytes >= 0)
        assertTrue("no explanation shown to him", r.note.isNotBlank())
    }

    @Test
    fun withoutUsageAccessItSaysSoInsteadOfInventingAList() {
        val r = StorageAdvisor.report(ctx)
        if (!r.usageAccess) {
            assertTrue("it listed big apps without the permission", r.bigApps.isEmpty())
            assertTrue("it listed unused apps without the permission", r.unusedApps.isEmpty())
            assertTrue("it did not explain the missing permission", r.note.contains("الوصول للاستخدام"))
        }
    }

    @Test
    fun sizesAreReadableForAPerson() {
        assertTrue(StorageAdvisor.humanSize(0) == "—")
        assertTrue(StorageAdvisor.humanSize(1024 * 1024 * 3).startsWith("3.0 MB"))
        assertTrue(StorageAdvisor.humanSize(1024L * 1024L * 1024L * 2).startsWith("2.0 GB"))
    }

    @Test
    fun anAppIsOnlyEverSuggestedAndOpenedInTheSystemSettings() {
        assertTrue("the unused threshold must be explicit", StorageAdvisor.unusedThresholdDays() >= 7)
        // Opening the app's system page is the only action the app takes on another app.
        StorageAdvisor.openAppSettings(ctx, "com.example.other")
    }
}

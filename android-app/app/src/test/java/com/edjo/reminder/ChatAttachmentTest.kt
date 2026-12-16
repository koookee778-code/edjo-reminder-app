package com.edjo.reminder

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** A file from the server is untrusted input: the rules that make it safe are the ones tested. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [33])
class ChatAttachmentTest {

    private fun json(
        id: String = "a1",
        name: String = "تقرير.pdf",
        mime: String = "application/pdf",
        size: Long = 1200,
        url: String = "https://edjo.example/files/a1"
    ) = JSONObject()
        .put("id", id).put("name", name).put("mime", mime).put("size", size).put("url", url)

    @Test
    fun aGoodAttachmentIsRead() {
        val a = ChatAttachment.from(json())!!
        assertEquals("a1", a.id)
        assertEquals("تقرير.pdf", a.name)
        assertEquals("application/pdf", a.mime)
        assertEquals(1200L, a.size)
    }

    @Test
    fun aLinkThatIsNotHttpIsRefused() {
        assertNull("a file:// link must never be accepted", ChatAttachment.from(json(url = "file:///data/local/tmp/x")))
        assertNull(ChatAttachment.from(json(url = "javascript:alert(1)")))
        assertNull(ChatAttachment.from(json(url = "/sdcard/x.pdf")))
    }

    @Test
    fun anEntryWithoutIdOrNameIsDropped() {
        assertNull(ChatAttachment.from(json(id = "")))
        assertNull(ChatAttachment.from(json(name = "  ")))
    }

    @Test
    fun theNameOnDiskCannotEscapeTheAppFolder() {
        val a = ChatAttachment.from(json(name = "../../../data/data/com.edjo.reminder/shared_prefs/x.xml"))!!
        val safe = ChatAttachmentStore.safeName(a)
        assertFalse("no traversal may survive: $safe", safe.contains(".."))
        assertFalse("no slashes may survive: $safe", safe.contains("/"))
        assertTrue(safe.startsWith("a1-"))
    }

    @Test
    fun aBigFileAsksFirst() {
        val small = ChatAttachment.from(json(size = 1024))!!
        val big = ChatAttachment.from(json(size = 9L * 1024 * 1024))!!
        assertFalse(small.isBig())
        assertTrue(big.isBig())
        assertTrue("the size must read like a person wrote it: " + big.sizeText(), big.sizeText().contains("ميجا"))
    }
}

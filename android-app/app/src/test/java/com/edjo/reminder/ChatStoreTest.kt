package com.edjo.reminder

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The one conversation: what the client asks the server for and what it does with the answer. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [33])
class ChatStoreTest {
    private lateinit var ctx: Context
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        ChatStore.saveCache(ctx, emptyList())
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun theChatIsFetchedWithBothChannelsInOneList() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                """{"messages":[
                  {"id":"m1","ts":1000,"role":"user","channel":"whatsapp","text":"صباح الخير"},
                  {"id":"m2","ts":2000,"role":"edjo","channel":"app","text":"صباح النور يا ميدو"}
                ],"nextCursor":"2000"}"""
            )
        )
        val page = ApiClient.fetchChat(server.url("/").toString(), "tok")
        assertTrue("the chat page did not load", page.ok)
        assertEquals(2, page.messages.size)
        assertEquals("whatsapp", page.messages[0].channel)
        assertEquals("edjo", page.messages[1].role)
        assertEquals("2000", page.nextCursor)
        val recorded = server.takeRequest()
        assertTrue("wrong path: " + recorded.path, recorded.path!!.startsWith("/companion/chat"))
        assertEquals("Bearer tok", recorded.getHeader("Authorization"))
    }

    @Test
    fun aMissingChatEndpointLeavesTheCacheAlone() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(404))
        ChatStore.saveCache(ctx, listOf(ChatMessage("old1", 1, "edjo", "app", "رسالة قديمة")))
        val page = ApiClient.fetchChat(server.url("/").toString(), "tok")
        assertTrue("a 404 must not look like success", !page.ok)
        assertEquals(1, ChatStore.cached(ctx).size)
    }

    @Test
    fun sendingPostsTheTextAndTakesBackTheServersMessage() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                """{"message":{"id":"srv9","ts":3000,"role":"user","channel":"app","text":"نزّل لي الأغنية"}}"""
            )
        )
        val sent = ApiClient.sendChat(server.url("/").toString(), "tok", "نزّل لي الأغنية", "local_1")
        assertNotNull("no message came back", sent)
        assertEquals("srv9", sent!!.id)
        val recorded = server.takeRequest()
        assertEquals("POST", recorded.method)
        assertTrue(recorded.body.readUtf8().contains("نزّل لي الأغنية"))
    }

    @Test
    fun mergeKeepsOneCopyPerMessageInTimeOrder() {
        val existing = listOf(
            ChatMessage("a", 1, "user", "app", "أول"),
            ChatMessage("b", 3, "edjo", "app", "تالت")
        )
        val incoming = listOf(
            ChatMessage("b", 3, "edjo", "app", "تالت"),
            ChatMessage("c", 2, "user", "whatsapp", "تاني")
        )
        val merged = ChatStore.merge(existing, incoming)
        assertEquals(listOf("a", "c", "b"), merged.map { it.id })
    }

    @Test
    fun aTypedMessageShowsImmediatelyEvenBeforeItIsSent() {
        ChatStore.addLocal(
            ctx,
            ChatMessage("local_5", 5, "user", "app", "هتسمعني؟", pending = true)
        )
        assertEquals(1, ChatStore.cached(ctx).size)
        assertTrue("the message is not marked as still sending", ChatStore.cached(ctx).first().pending)
    }

    @Test
    fun syncWithoutPairingSaysSoInsteadOfPretending() = runBlocking {
        Prefs.savePairing(ctx, "", "", "إدجو")
        val res = ChatStore.sync(ctx)
        assertTrue("sync should not claim success when not paired", !res.ok)
        assertTrue("no honest message", res.message.isNotBlank())
    }
}

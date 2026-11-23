package com.geoiphub.traffic.internal.transport

import com.geoiphub.traffic.internal.Json
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class HttpLinkTest {
    private val server = MockWebServer()
    private val sched = Executors.newSingleThreadScheduledExecutor()
    private val sid = "6f1c2a4e-9b3d-4c5e-8a7f-0123456789ab"

    @After
    fun tearDown() {
        server.shutdown()
        sched.shutdownNow()
    }

    private class Recorder : LinkListener {
        val events = LinkedBlockingQueue<String>()
        override fun onOpen(link: Link) {
            events.add("open")
        }
        override fun onMessage(link: Link, msg: Map<String, Any?>) {
            events.add("msg:" + msg["t"])
        }
        override fun onFailure(link: Link, opened: Boolean, status: Int) {
            events.add("fail")
        }
        override fun onClosed(link: Link) {
            events.add("closed")
        }
        override fun onBatch(link: Link, poll: Boolean) {
            events.add(if (poll) "batch:poll" else "batch")
        }
        fun next(): String? = events.poll(5, TimeUnit.SECONDS)
    }

    @Test
    fun pollGoesInItsOwnBatchBesideNormalTraffic() {
        val bodies = Collections.synchronizedList(ArrayList<String>())
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val body = request.body.readUtf8()
                bodies.add(body)
                return when {
                    body.contains("\"hello\"") -> MockResponse().setBody("""{"msgs":[{"t":"welcome","sid":"$sid","nonce":"q3Xb9LmT2vRk8sPz0aYc1w","st":1}]}""")
                    body.contains("\"poll\"") -> MockResponse().setBodyDelay(400, TimeUnit.MILLISECONDS).setBody("""{"msgs":[{"t":"decision","a":"allow","da":"allow","m":"monitor","v":"allow"}]}""")
                    else -> MockResponse().setBody("""{"msgs":[]}""")
                }
            }
        }
        server.start()
        val base = server.url("/").toString().trimEnd('/').replaceFirst("http://", "ws://")
        val f = OkLinkFactory(lazy { OkHttpClient() }, base, "ak_test", PinCheck(emptyList()) { emptyList() }, { 0L }, sched)
        val r = Recorder()
        val link = f.http(r, null)
        assertEquals("open", r.next())
        assertTrue(link.send(Json.write(Json.obj("t" to "hello", "v" to 1))))
        assertEquals("msg:welcome", r.next())
        assertEquals("batch", r.next())
        val poll = Json.write(Json.obj("t" to "poll", "w" to 2000))
        assertTrue(link.poll(poll))
        assertFalse(link.poll(poll))
        assertTrue(link.send(Json.write(Json.obj("t" to "ev", "k" to "fg", "at" to 1))))
        assertEquals("batch", r.next())
        assertEquals("msg:decision", r.next())
        assertEquals("batch:poll", r.next())
        val pollBody = bodies.first { it.contains("\"poll\"") }
        assertEquals("""{"sid":"$sid","msgs":[$poll]}""", pollBody)
        assertTrue(link.poll(poll))
        link.close()
    }
}

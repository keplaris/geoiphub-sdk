package com.geoiphub.traffic.internal.transport

import com.geoiphub.traffic.internal.Json
import com.geoiphub.traffic.internal.Log
import com.geoiphub.traffic.internal.long
import com.geoiphub.traffic.internal.str
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Handshake
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.IOException
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

internal class OkLinkFactory(
    clientProvider: Lazy<OkHttpClient>,
    private val base: String,
    private val appKey: String,
    private val pins: PinCheck,
    private val clock: () -> Long,
    private val scheduler: ScheduledExecutorService,
) : LinkFactory {

    private val client: OkHttpClient by clientProvider

    private fun wsUrl(): String = "$base/v1/c?k=$appKey&v=1"

    private fun httpUrl(): String = base.replaceFirst("wss://", "https://").replaceFirst("ws://", "http://") + "/v1/e?k=$appKey&v=1"

    override fun webSocket(listener: LinkListener): Link = WsLink(listener).also { it.open() }

    override fun http(listener: LinkListener, sid: String?): Link = HttpLink(listener, sid).also { l ->
        scheduler.execute { listener.onOpen(l) }
    }

    private inner class WsLink(private val listener: LinkListener) : Link {
        @Volatile
        private var ws: WebSocket? = null

        @Volatile
        private var opened = false

        @Volatile
        private var closed = false

        @Volatile
        override var pin: String? = null

        override val http: Boolean = false

        fun open() {
            val req = Request.Builder().url(wsUrl()).build()
            ws = client.newWebSocket(req, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    pin = pins.evaluate(response.handshake, req.url.host)
                    opened = true
                    listener.onOpen(this@WsLink)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    if (text.length > MAX_MESSAGE) return
                    val m = Json.parseObject(text) ?: return
                    if (m.str("t") == "ping") {
                        val n = m.long("n") ?: return
                        webSocket.send(Json.write(Json.obj("t" to "pong", "n" to n, "ct" to clock())))
                        return
                    }
                    listener.onMessage(this@WsLink, m)
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (!closed) listener.onClosed(this@WsLink)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    Log.d { "socket failure " + t.javaClass.simpleName }
                    if (!closed) listener.onFailure(this@WsLink, opened, response?.code ?: 0)
                }
            })
        }

        override fun send(text: String): Boolean = ws?.send(text) ?: false

        override fun close() {
            closed = true
            ws?.close(1000, null)
        }
    }

    private inner class HttpLink(private val listener: LinkListener, private var sid: String?) : Link {
        private val lock = Any()
        private val buffer = ArrayList<String>()
        private var scheduled = false
        private var inFlight = false
        private var pollInFlight = false

        @Volatile
        private var closed = false

        @Volatile
        override var pin: String? = null

        override val http: Boolean = true

        override fun send(text: String): Boolean {
            if (closed) return false
            synchronized(lock) {
                buffer.add(text)
                if (!scheduled && !inFlight) {
                    scheduled = true
                    scheduler.schedule({ flush() }, FLUSH_DELAY_MS, TimeUnit.MILLISECONDS)
                }
            }
            return true
        }

        override fun poll(text: String): Boolean {
            if (closed) return false
            synchronized(lock) {
                if (pollInFlight) return false
                pollInFlight = true
            }
            post(listOf(text), true)
            return true
        }

        private fun flush() {
            val batch = ArrayList<String>()
            synchronized(lock) {
                scheduled = false
                if (inFlight || buffer.isEmpty()) return
                var bytes = 16
                while (buffer.isNotEmpty() && batch.size < MAX_BATCH) {
                    val next = buffer[0]
                    if (batch.isNotEmpty() && bytes + next.length + 1 > MAX_BATCH_BYTES) break
                    batch.add(buffer.removeAt(0))
                    bytes += next.length + 1
                }
                inFlight = true
            }
            post(batch, false)
        }

        private fun post(batch: List<String>, poll: Boolean) {
            val body = StringBuilder(64 + batch.sumOf { it.length + 1 })
            body.append('{')
            sid?.let { body.append("\"sid\":").append(Json.write(it)).append(',') }
            body.append("\"msgs\":[")
            batch.forEachIndexed { i, s ->
                if (i > 0) body.append(',')
                body.append(s)
            }
            body.append("]}")
            val req = Request.Builder().url(httpUrl())
                .post(body.toString().toRequestBody(JSON))
                .build()
            client.newCall(req).enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    done(poll)
                    if (!closed) listener.onFailure(this@HttpLink, false, 0)
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        if (pin == null) pin = pins.evaluate(response.handshake, req.url.host)
                        val text = response.body?.string()
                        val m = text?.takeIf { it.length <= MAX_BATCH_BYTES }?.let { Json.parseObject(it) }
                        @Suppress("UNCHECKED_CAST")
                        val msgs = m?.get("msgs") as? List<Any?>
                        if (msgs == null) {
                            done(poll)
                            if (!closed) listener.onFailure(this@HttpLink, true, response.code)
                            return
                        }
                        for (x in msgs) {
                            @Suppress("UNCHECKED_CAST")
                            val msg = x as? Map<String, Any?> ?: continue
                            if (msg.str("t") == "welcome") sid = msg.str("sid") ?: sid
                            if (!closed) listener.onMessage(this@HttpLink, msg)
                        }
                        done(poll)
                        if (!closed) listener.onBatch(this@HttpLink, poll)
                    } catch (t: Throwable) {
                        done(poll)
                        if (!closed) listener.onFailure(this@HttpLink, true, response.code)
                    } finally {
                        response.close()
                    }
                }
            })
        }

        private fun done(poll: Boolean) {
            synchronized(lock) {
                if (poll) {
                    pollInFlight = false
                    return
                }
                inFlight = false
                if (buffer.isNotEmpty() && !scheduled) {
                    scheduled = true
                    scheduler.schedule({ flush() }, FLUSH_DELAY_MS, TimeUnit.MILLISECONDS)
                }
            }
        }

        override fun close() {
            closed = true
            synchronized(lock) {
                if (buffer.isNotEmpty() && !scheduled && !inFlight) {
                    scheduled = true
                    scheduler.execute { flush() }
                }
            }
        }
    }

    companion object {
        private val JSON = "application/json".toMediaType()
        const val MAX_MESSAGE = 65536
        const val MAX_BATCH = 32
        const val MAX_BATCH_BYTES = 262144
        const val FLUSH_DELAY_MS = 30L
    }
}

internal fun Handshake?.peerChain(): List<java.security.cert.X509Certificate> =
    this?.peerCertificates?.mapNotNull { it as? java.security.cert.X509Certificate } ?: emptyList()

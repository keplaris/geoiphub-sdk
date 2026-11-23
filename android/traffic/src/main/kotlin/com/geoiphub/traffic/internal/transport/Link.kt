package com.geoiphub.traffic.internal.transport

internal interface Link {
    val http: Boolean
    val pin: String?
    fun send(text: String): Boolean
    fun poll(text: String): Boolean = send(text)
    fun close()
}

internal interface LinkListener {
    fun onOpen(link: Link)
    fun onMessage(link: Link, msg: Map<String, Any?>)
    fun onFailure(link: Link, opened: Boolean, status: Int)
    fun onClosed(link: Link)
    fun onBatch(link: Link, poll: Boolean) {}
}

internal interface LinkFactory {
    fun webSocket(listener: LinkListener): Link
    fun http(listener: LinkListener, sid: String?): Link
}

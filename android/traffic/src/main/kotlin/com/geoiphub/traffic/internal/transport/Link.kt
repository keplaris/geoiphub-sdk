package com.geoiphub.traffic.internal.transport

internal interface Link {
    val http: Boolean
    val pin: String?
    fun send(text: String): Boolean
    fun close()
}

internal interface LinkListener {
    fun onOpen(link: Link)
    fun onMessage(link: Link, msg: Map<String, Any?>)
    fun onFailure(link: Link, opened: Boolean, status: Int)
    fun onClosed(link: Link)
}

internal interface LinkFactory {
    fun webSocket(listener: LinkListener): Link
    fun http(listener: LinkListener, sid: String?): Link
}

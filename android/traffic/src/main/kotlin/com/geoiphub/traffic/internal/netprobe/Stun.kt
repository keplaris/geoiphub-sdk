package com.geoiphub.traffic.internal.netprobe

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.PortUnreachableException
import java.net.SocketTimeoutException

internal object Stun {
    const val MAGIC = 0x2112A442
    private const val BINDING_REQUEST = 0x0001
    private const val BINDING_SUCCESS = 0x0101
    private const val ATTR_MAPPED = 0x0001
    private const val ATTR_XOR_MAPPED = 0x0020

    class Mapped(val address: InetAddress, val port: Int)

    fun request(txn: ByteArray): ByteArray {
        require(txn.size == 12)
        val b = ByteArray(20)
        b[0] = (BINDING_REQUEST shr 8).toByte()
        b[1] = BINDING_REQUEST.toByte()
        b[4] = (MAGIC ushr 24).toByte()
        b[5] = (MAGIC ushr 16).toByte()
        b[6] = (MAGIC ushr 8).toByte()
        b[7] = MAGIC.toByte()
        System.arraycopy(txn, 0, b, 8, 12)
        return b
    }

    fun parse(data: ByteArray, len: Int, txn: ByteArray): Mapped? {
        if (len < 20) return null
        val type = ((data[0].toInt() and 0xff) shl 8) or (data[1].toInt() and 0xff)
        if (type != BINDING_SUCCESS) return null
        val mlen = ((data[2].toInt() and 0xff) shl 8) or (data[3].toInt() and 0xff)
        if (20 + mlen > len) return null
        val cookie = u32(data, 4)
        if (cookie != MAGIC) return null
        for (i in 0 until 12) if (data[8 + i] != txn[i]) return null
        var i = 20
        var plain: Mapped? = null
        while (i + 4 <= 20 + mlen) {
            val at = ((data[i].toInt() and 0xff) shl 8) or (data[i + 1].toInt() and 0xff)
            val al = ((data[i + 2].toInt() and 0xff) shl 8) or (data[i + 3].toInt() and 0xff)
            val v = i + 4
            if (v + al > len) return null
            if (at == ATTR_XOR_MAPPED || at == ATTR_MAPPED) {
                val fam = data[v + 1].toInt() and 0xff
                var port = ((data[v + 2].toInt() and 0xff) shl 8) or (data[v + 3].toInt() and 0xff)
                val alen = if (fam == 1) 4 else if (fam == 2) 16 else 0
                if (alen == 0 || al < 4 + alen) return null
                val addr = data.copyOfRange(v + 4, v + 4 + alen)
                if (at == ATTR_XOR_MAPPED) {
                    port = port xor (MAGIC ushr 16)
                    val key = ByteArray(16)
                    key[0] = (MAGIC ushr 24).toByte()
                    key[1] = (MAGIC ushr 16).toByte()
                    key[2] = (MAGIC ushr 8).toByte()
                    key[3] = MAGIC.toByte()
                    System.arraycopy(txn, 0, key, 4, 12)
                    for (k in addr.indices) addr[k] = (addr[k].toInt() xor key[k].toInt()).toByte()
                    return Mapped(InetAddress.getByAddress(addr), port)
                }
                plain = Mapped(InetAddress.getByAddress(addr), port)
            }
            i = v + ((al + 3) and 3.inv())
        }
        return plain
    }

    private fun u32(b: ByteArray, o: Int): Int =
        ((b[o].toInt() and 0xff) shl 24) or ((b[o + 1].toInt() and 0xff) shl 16) or ((b[o + 2].toInt() and 0xff) shl 8) or (b[o + 3].toInt() and 0xff)

    fun bind(host: String, port: Int, txn: ByteArray, timeoutMs: Int, resolve: (String) -> InetAddress?): Map<String, Any?> {
        val start = android.os.SystemClock.elapsedRealtime()
        val target = try {
            resolve(host)
        } catch (t: Throwable) {
            null
        } ?: return fail("no_network")
        var sock: DatagramSocket? = null
        return try {
            sock = DatagramSocket()
            sock.soTimeout = timeoutMs / 2
            val req = request(txn)
            val buf = ByteArray(576)
            var mapped: Mapped? = null
            var tries = 0
            while (mapped == null && tries < 2) {
                tries++
                sock.send(DatagramPacket(req, req.size, InetSocketAddress(target, port)))
                try {
                    val p = DatagramPacket(buf, buf.size)
                    sock.receive(p)
                    mapped = parse(buf, p.length, txn) ?: return fail("parse")
                } catch (e: SocketTimeoutException) {
                    if (tries >= 2) return fail("timeout")
                }
            }
            val m = mapped ?: return fail("timeout")
            val ms = (android.os.SystemClock.elapsedRealtime() - start).coerceIn(0, 30000)
            linkedMapOf(
                "ok" to true,
                "addr" to (m.address.hostAddress ?: return fail("parse")).substringBefore('%'),
                "port" to m.port.coerceIn(1, 65535),
                "fam" to if (m.address is Inet4Address) 4 else 6,
                "ms" to ms,
            )
        } catch (e: PortUnreachableException) {
            fail("blocked")
        } catch (e: SecurityException) {
            fail("blocked")
        } catch (e: java.net.SocketException) {
            fail("no_network")
        } catch (t: Throwable) {
            fail("other")
        } finally {
            try {
                sock?.close()
            } catch (t: Throwable) {
            }
        }
    }

    private fun fail(err: String): Map<String, Any?> = linkedMapOf("ok" to false, "err" to err)
}

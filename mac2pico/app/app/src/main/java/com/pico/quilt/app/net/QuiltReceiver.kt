package com.pico.quilt.app.net

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.Socket
import java.security.MessageDigest

/**
 * QuiltReceiver — M1.1 PICO-side receiver for the quilt-sender protocol.
 *
 * Wire protocol (mirror of mac2pico/sender/main.swift; truth table in
 * mac2pico/README.md): every frame is [u32be len][1 type byte][payload].
 *   app → sender: REQUEST {"list":true} | {"name":X} | {"index":k}
 *   sender → app: HELLO, MANIFEST, DATA×N (256 KiB), DONE | ERROR, LIST
 *   app → sender: ACK {"ok":true|false} after sha256 verification
 *
 * Pure JVM Kotlin (java.net.Socket + java.security) — runs on Android and in
 * unit tests. Verified against the Swift sender via golden vectors of the
 * protocol itself (see ProtocolTest).
 */

/** Message type bytes (must match quilt-sender's MsgType). */
object QuiltMsgType {
    const val REQUEST: Byte = 0x00
    const val HELLO: Byte = 0x01
    const val MANIFEST: Byte = 0x02
    const val DATA: Byte = 0x03
    const val DONE: Byte = 0x04
    const val ERROR: Byte = 0x05
    const val ACK: Byte = 0x06
    const val LIST: Byte = 0x07
}

/** One album entry from a sender LIST frame (M1.3, sender album mode). */
data class AlbumItem(
    val name: String,
    val cols: Int,
    val rows: Int,
    val tileWidth: Int,
    val tileHeight: Int,
    val byteLength: Long,
) {
    companion object {
        fun fromMap(o: Map<String, Any?>): AlbumItem? {
            val name = o["name"] as? String ?: return null
            fun int(k: String): Int = (o[k] as? Number)?.toInt() ?: 0
            return AlbumItem(
                name = name,
                cols = int("cols"),
                rows = int("rows"),
                tileWidth = int("tileWidth"),
                tileHeight = int("tileHeight"),
                byteLength = (o["byteLength"] as? Number)?.toLong() ?: 0L,
            )
        }
    }
}

/** MANIFEST payload (fields per mac2pico/PLAN.md §2). */
data class QuiltManifest(
    val name: String,
    val cols: Int,
    val rows: Int,
    val tileWidth: Int,
    val tileHeight: Int,
    val aspect: Double,
    val nMax: Int,
    val byteLength: Long,
    val sha256: String,
    val viewsOrder: String,
) {
    fun toMap(): Map<String, Any?> = linkedMapOf(
        "name" to name,
        "cols" to cols,
        "rows" to rows,
        "tileWidth" to tileWidth,
        "tileHeight" to tileHeight,
        "aspect" to aspect,
        "nMax" to nMax,
        "byteLength" to byteLength,
        "sha256" to sha256,
        "viewsOrder" to viewsOrder,
    )

    companion object {
        fun fromJson(text: String): QuiltManifest {
            val o = MiniJson.parseObject(text)
            fun str(k: String): String = o[k] as? String ?: throw IllegalArgumentException("manifest.$k missing")
            fun num(k: String): Double = (o[k] as? Number)?.toDouble() ?: throw IllegalArgumentException("manifest.$k missing")
            fun int(k: String): Int = num(k).toInt()
            return QuiltManifest(
                name = str("name"),
                cols = int("cols"),
                rows = int("rows"),
                tileWidth = int("tileWidth"),
                tileHeight = int("tileHeight"),
                aspect = num("aspect"),
                nMax = int("nMax"),
                byteLength = num("byteLength").toLong(),
                sha256 = str("sha256"),
                viewsOrder = str("viewsOrder"),
            )
        }

        fun toJsonString(m: QuiltManifest): String = MiniJson.stringify(m.toMap())
    }
}

/** One received frame. */
data class QuiltFrame(val type: Byte, val payload: ByteArray) {
    override fun equals(other: Any?): Boolean =
        other is QuiltFrame && other.type == type && payload.contentEquals(other.payload)

    override fun hashCode(): Int = 31 * type + payload.contentHashCode()
}

/**
 * Length-prefixed frame parser over an InputStream.
 * Frame layout: [u32be len][type byte][payload]; len counts type+payload.
 */
class FrameStream(input: InputStream) {
    private val din = DataInputStream(BufferedInputStream(input, 1 shl 16))

    /** Read one frame, or null on clean EOF. */
    fun readFrame(): QuiltFrame? {
        // First byte distinguishes clean EOF (null) from a truncated header.
        // The remaining 3 bytes + body MUST use readFully-style loops: a single
        // read() can return fewer bytes than requested when TCP splits the
        // frame header across segments (caught on the emulator, M1.1).
        val first = din.read()
        if (first == -1) return null
        val lenBytes = ByteArray(4)
        lenBytes[0] = first.toByte()
        try {
            din.readFully(lenBytes, 1, 3)
        } catch (e: java.io.EOFException) {
            throw IOException("truncated frame length", e)
        }
        var len = 0
        for (b in lenBytes) len = (len shl 8) or (b.toInt() and 0xFF)
        if (len < 1) throw IOException("invalid frame length $len")
        val body = ByteArray(len)
        try {
            din.readFully(body)
        } catch (e: java.io.EOFException) {
            throw IOException("truncated frame body", e)
        }
        return QuiltFrame(body[0], body.copyOfRange(1, body.size))
    }
}

/** Result of a successful transfer. */
data class ReceivedQuilt(
    val manifest: QuiltManifest,
    val file: File,
    val bytesReceived: Long,
    val sha256Verified: Boolean,
)

/**
 * TCP client transport: connect → read HELLO/MANIFEST/DATA×N/DONE →
 * verify sha256 → cache → ACK. One connection = one quilt.
 */
class QuiltTransport(
    private val host: String,
    private val port: Int,
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 60_000,
) {

    interface Listener {
        fun onHello(json: String) {}
        fun onManifest(manifest: QuiltManifest) {}
        fun onProgress(receivedBytes: Long, totalBytes: Long) {}
        fun onDone(received: ReceivedQuilt) {}
        fun onError(stage: String, message: String) {}
    }

    /**
     * @param requestJson optional REQUEST payload sent right after connect
     *   (M1.3 album mode: {"name":X} or {"list":true}); null = legacy
     *   auto-send behaviour of a --file sender.
     */
    fun receive(cacheDir: File, listener: Listener, requestJson: String? = null): ReceivedQuilt? {
        Socket().use { socket ->
            socket.tcpNoDelay = true
            socket.connect(java.net.InetSocketAddress(host, port), connectTimeoutMs)
            socket.soTimeout = readTimeoutMs
            val frames = FrameStream(socket.getInputStream())
            val out = socket.getOutputStream()
            if (requestJson != null) {
                sendFrame(out, QuiltMsgType.REQUEST, requestJson.toByteArray(Charsets.UTF_8))
            }

            var manifest: QuiltManifest? = null
            var received = 0L
            val digest = MessageDigest.getInstance("SHA-256")
            val tmpDir = File(cacheDir, "tmp").apply { mkdirs() }
            val tmp = File(tmpDir, "quilt-${System.currentTimeMillis()}.part")

            try {
                tmp.outputStream().buffered().use { fileOut ->
                    while (true) {
                        val frame = frames.readFrame() ?: break // EOF before DONE
                        when (frame.type) {
                            QuiltMsgType.HELLO -> {
                                val json = frame.payload.toString(Charsets.UTF_8)
                                listener.onHello(json)
                            }
                            QuiltMsgType.MANIFEST -> {
                                val m = QuiltManifest.fromJson(frame.payload.toString(Charsets.UTF_8))
                                manifest = m
                                listener.onManifest(m)
                            }
                            QuiltMsgType.DATA -> {
                                if (manifest == null) throw IOException("DATA before MANIFEST")
                                fileOut.write(frame.payload)
                                digest.update(frame.payload)
                                received += frame.payload.size
                                listener.onProgress(received, manifest!!.byteLength)
                            }
                            QuiltMsgType.DONE -> {
                                val m = manifest ?: throw IOException("DONE before MANIFEST")
                                if (received != m.byteLength) {
                                    throw IOException("byte length mismatch: got $received want ${m.byteLength}")
                                }
                                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                                val ok = actual.equals(m.sha256, ignoreCase = true)
                                val dest = File(cacheDir, "quilts").apply { mkdirs() }
                                    .resolve(m.name)
                                if (ok) {
                                    if (!tmp.renameTo(dest)) {
                                        dest.outputStream().use { tmp.inputStream().copyTo(it) }
                                        tmp.delete()
                                    }
                                    val rq = ReceivedQuilt(m, dest, received, true)
                                    sendAck(out, true, null)
                                    listener.onDone(rq)
                                    return rq
                                } else {
                                    tmp.delete()
                                    sendAck(out, false, "sha256 mismatch: got $actual")
                                    throw IOException("sha256 mismatch: manifest ${m.sha256}, actual $actual")
                                }
                            }
                            QuiltMsgType.ERROR -> {
                                val msg = frame.payload.toString(Charsets.UTF_8)
                                throw IOException("sender ERROR: $msg")
                            }
                            else -> throw IOException("unexpected frame type 0x%02x".format(frame.type))
                        }
                    }
                    throw IOException("connection closed before DONE (received $received bytes)")
                }
            } catch (e: IOException) {
                tmp.delete()
                listener.onError("receive", e.message ?: "io error")
                throw e
            }
        }
    }

    private fun sendAck(out: java.io.OutputStream, ok: Boolean, error: String?) {
        sendFrame(out, QuiltMsgType.ACK, MiniJson.stringify(
            if (ok) mapOf("ok" to true) else mapOf("ok" to false, "error" to (error ?: "unknown")),
        ).toByteArray(Charsets.UTF_8))
    }

    private fun sendFrame(out: java.io.OutputStream, type: Byte, payload: ByteArray) {
        val frame = ByteArray(payload.size + 5)
        val len = payload.size + 1
        frame[0] = ((len shr 24) and 0xFF).toByte()
        frame[1] = ((len shr 16) and 0xFF).toByte()
        frame[2] = ((len shr 8) and 0xFF).toByte()
        frame[3] = (len and 0xFF).toByte()
        frame[4] = type
        payload.copyInto(frame, 5)
        out.write(frame)
        out.flush()
    }

    /**
     * Album probe (M1.3): connect → REQUEST {"list":true} → read LIST →
     * close. Returns the sender's album entries; throws on any protocol or
     * socket error (the watchdog treats a throw as "sender down").
     */
    fun requestAlbum(): List<AlbumItem> {
        val socket = Socket()
        try {
            socket.tcpNoDelay = true
            socket.connect(java.net.InetSocketAddress(host, port), connectTimeoutMs)
            socket.soTimeout = readTimeoutMs
            val out = socket.getOutputStream()
            sendFrame(out, QuiltMsgType.REQUEST, MiniJson.stringify(mapOf("list" to true)).toByteArray(Charsets.UTF_8))
            val frames = FrameStream(socket.getInputStream())
            var result: List<AlbumItem>? = null
            while (result == null) {
                val frame = frames.readFrame() ?: break
                when (frame.type) {
                    QuiltMsgType.LIST -> {
                        val o = MiniJson.parseObject(frame.payload.toString(Charsets.UTF_8))
                        val entries = o["entries"] as? List<*> ?: emptyList<Any?>()
                        result = entries.mapNotNull { e ->
                            (e as? Map<*, *>)?.let { AlbumItem.fromMap(it as Map<String, Any?>) }
                        }
                    }
                    QuiltMsgType.HELLO, QuiltMsgType.ACK -> Unit
                    else -> throw IOException(
                        "expected LIST, got frame type 0x%02x (sender not in album mode?)".format(frame.type),
                    )
                }
            }
            return result ?: throw IOException("connection closed before LIST")
        } finally {
            socket.close()
        }
    }
}

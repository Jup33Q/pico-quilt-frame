package com.pico.quilt.app.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * ProtocolTest — JVM-side verification of the receiver half of the M1.1
 * wire protocol (mirror of mac2pico/sender/main.swift). Includes a full
 * loopback transfer against an in-test TCP "sender".
 */
class ProtocolTest {

    // ── MiniJson ─────────────────────────────────────────────────────────────

    @Test
    fun miniJsonRoundTrip() {
        val obj = linkedMapOf<String, Any?>(
            "name" to "style-contract_qs7x8a0.56.jpg",
            "cols" to 7,
            "rows" to 8,
            "aspect" to 0.56,
            "nMax" to 55,
            "byteLength" to 11482975L,
            "ok" to true,
            "nested" to listOf(1, 2.5, "x", null),
        )
        val text = MiniJson.stringify(obj)
        val back = MiniJson.parseObject(text)
        assertEquals("style-contract_qs7x8a0.56.jpg", back["name"])
        assertEquals(7, (back["cols"] as Number).toInt())
        assertEquals(0.56, (back["aspect"] as Number).toDouble(), 1e-12)
        assertEquals(55, (back["nMax"] as Number).toInt())
        assertEquals(11482975L, (back["byteLength"] as Number).toLong())
        assertEquals(true, back["ok"])
        @Suppress("UNCHECKED_CAST")
        val nested = back["nested"] as List<Any?>
        assertEquals(1, (nested[0] as Number).toInt())
        assertEquals(2.5, (nested[1] as Number).toDouble(), 1e-12)
        assertEquals("x", nested[2])
        assertEquals(null, nested[3])
        // integral doubles render without trailing .0 (JS-like)
        assertTrue(MiniJson.formatNumber(55.0) == "55")
        assertTrue(MiniJson.formatNumber(0.56) == "0.56")
    }

    @Test
    fun miniJsonEscapes() {
        val s = "a\"b\\c\nd\te\u0001"
        val text = MiniJson.stringify(mapOf("k" to s))
        val back = MiniJson.parseObject(text)
        assertEquals(s, back["k"])
    }

    // ── QuiltManifest ────────────────────────────────────────────────────────

    @Test
    fun manifestRoundTripWithRealSampleManifest() {
        val m = QuiltManifest(
            name = "style-contract_qs7x8a0.56.jpg",
            cols = 7,
            rows = 8,
            tileWidth = 576,
            tileHeight = 1024,
            aspect = 0.56,
            nMax = 55,
            byteLength = 11482975,
            sha256 = "239cdbe1f116a6ca31ef8f99d9561bbaae8ab6d7934502961fced449559e9453",
            viewsOrder = "canonical-row-major-bottom-first",
        )
        val text = QuiltManifest.toJsonString(m)
        val back = QuiltManifest.fromJson(text)
        assertEquals(m, back)
        // nMax must equal cols*rows-1 (M0.1 dynamic rule)
        assertEquals(m.cols * m.rows - 1, back.nMax)
    }

    // ── FrameStream ──────────────────────────────────────────────────────────

    private fun frame(type: Byte, payload: ByteArray): ByteArray {
        val len = payload.size + 1
        return byteArrayOf(
            ((len shr 24) and 0xFF).toByte(),
            ((len shr 16) and 0xFF).toByte(),
            ((len shr 8) and 0xFF).toByte(),
            (len and 0xFF).toByte(),
            type,
        ) + payload
    }

    @Test
    fun frameStreamParsesMultipleFrames() {
        val hello = frame(QuiltMsgType.HELLO, """{"protocol":1,"sender":"quilt-sender"}""".toByteArray())
        val data = frame(QuiltMsgType.DATA, byteArrayOf(1, 2, 3))
        val done = frame(QuiltMsgType.DONE, "{}".toByteArray())
        val stream = FrameStream(ByteArrayInputStream(hello + data + done))
        val f1 = stream.readFrame()!!
        assertEquals(QuiltMsgType.HELLO, f1.type)
        assertEquals("""{"protocol":1,"sender":"quilt-sender"}""", String(f1.payload))
        val f2 = stream.readFrame()!!
        assertEquals(QuiltMsgType.DATA, f2.type)
        assertArrayEquals(byteArrayOf(1, 2, 3), f2.payload)
        val f3 = stream.readFrame()!!
        assertEquals(QuiltMsgType.DONE, f3.type)
        assertEquals(null, stream.readFrame()) // clean EOF
    }

    // ── end-to-end loopback transfer ─────────────────────────────────────────

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    /**
     * In-test "sender": accepts one connection, writes the given frames, then
     * reads the ACK and records it.
     */
    private fun runFakeSender(
        server: ServerSocket,
        frames: List<ByteArray>,
        ackOut: AtomicReference<String>,
        done: CountDownLatch,
    ) {
        val t = Thread {
            try {
                server.soTimeout = 10_000
                val sock = server.accept()
                sock.use { s ->
                    val out = s.getOutputStream()
                    for (f in frames) {
                        out.write(f)
                    }
                    out.flush()
                    // read ACK frame
                    val din = java.io.DataInputStream(s.getInputStream())
                    val lenBytes = ByteArray(4)
                    din.readFully(lenBytes)
                    var len = 0
                    for (b in lenBytes) len = (len shl 8) or (b.toInt() and 0xFF)
                    val body = ByteArray(len)
                    din.readFully(body)
                    ackOut.set(String(body.copyOfRange(1, body.size), Charsets.UTF_8))
                }
            } catch (e: Exception) {
                ackOut.set("EXCEPTION: ${e.message}")
            } finally {
                done.countDown()
            }
        }
        t.isDaemon = true
        t.start()
    }

    @Test
    fun endToEndTransferVerifiesSha256AndCaches() {
        val cacheDir = createTempDir("quilt-cache")
        // synthetic quilt payload: 300 KiB → two DATA chunks (256 KiB + 44 KiB)
        val payload = ByteArray(300 * 1024) { (it * 31 % 251).toByte() }
        val sha = sha256Hex(payload)
        val manifest = QuiltManifest(
            name = "synthetic_qs7x8a0.56.jpg",
            cols = 7, rows = 8, tileWidth = 100, tileHeight = 100,
            aspect = 0.56, nMax = 55,
            byteLength = payload.size.toLong(), sha256 = sha,
            viewsOrder = "canonical-row-major-bottom-first",
        )

        val server = ServerSocket(0)
        val ackOut = AtomicReference<String>("")
        val done = CountDownLatch(1)
        val frames = listOf(
            frame(QuiltMsgType.HELLO, """{"protocol":1,"sender":"quilt-sender"}""".toByteArray()),
            frame(QuiltMsgType.MANIFEST, QuiltManifest.toJsonString(manifest).toByteArray()),
            frame(QuiltMsgType.DATA, payload.copyOfRange(0, 256 * 1024)),
            frame(QuiltMsgType.DATA, payload.copyOfRange(256 * 1024, payload.size)),
            frame(QuiltMsgType.DONE, """{"sent":2,"byteLength":${payload.size}}""".toByteArray()),
        )
        runFakeSender(server, frames, ackOut, done)

        val receivedRef = AtomicReference<ReceivedQuilt>()
        val progressMax = java.util.concurrent.atomic.AtomicLong(0)
        val transport = QuiltTransport("127.0.0.1", server.localPort)
        transport.receive(cacheDir, object : QuiltTransport.Listener {
            override fun onManifest(manifest: QuiltManifest) {}
            override fun onProgress(receivedBytes: Long, totalBytes: Long) {
                progressMax.accumulateAndGet(receivedBytes) { a, b -> maxOf(a, b) }
            }
            override fun onDone(rq: ReceivedQuilt) {
                receivedRef.set(rq)
            }
        })

        assertTrue("transfer completed within 10s", done.await(10, TimeUnit.SECONDS))
        server.close()

        val rq = receivedRef.get() ?: error("onDone not called")
        assertTrue(rq.sha256Verified)
        assertEquals(payload.size.toLong(), rq.bytesReceived)
        assertEquals(manifest.name, rq.manifest.name)
        assertArrayEquals(payload, rq.file.readBytes())
        assertTrue(rq.file.name == manifest.name)
        assertEquals(300 * 1024L, progressMax.get())
        assertTrue("ACK ok: ${ackOut.get()}", ackOut.get().contains("\"ok\":true"))
    }

    @Test
    fun endToEndTransferRejectsBadSha256() {
        val cacheDir = createTempDir("quilt-cache")
        val payload = ByteArray(1024) { it.toByte() }
        val manifest = QuiltManifest(
            name = "bad_qs1x1a1.0.jpg",
            cols = 1, rows = 1, tileWidth = 32, tileHeight = 32,
            aspect = 1.0, nMax = 0,
            byteLength = payload.size.toLong(),
            sha256 = "0".repeat(64), // deliberately wrong
            viewsOrder = "canonical-row-major-bottom-first",
        )

        val server = ServerSocket(0)
        val ackOut = AtomicReference<String>("")
        val done = CountDownLatch(1)
        val frames = listOf(
            frame(QuiltMsgType.HELLO, """{"protocol":1}""".toByteArray()),
            frame(QuiltMsgType.MANIFEST, QuiltManifest.toJsonString(manifest).toByteArray()),
            frame(QuiltMsgType.DATA, payload),
            frame(QuiltMsgType.DONE, "{}".toByteArray()),
        )
        runFakeSender(server, frames, ackOut, done)

        val transport = QuiltTransport("127.0.0.1", server.localPort)
        var caught: Exception? = null
        try {
            transport.receive(cacheDir, object : QuiltTransport.Listener {})
        } catch (e: Exception) {
            caught = e
        }
        assertTrue("transfer completed within 10s", done.await(10, TimeUnit.SECONDS))
        server.close()

        assertTrue("receive should throw on sha256 mismatch", caught != null)
        assertTrue(caught!!.message!!.contains("sha256 mismatch"))
        assertTrue("ACK ok=false sent: ${ackOut.get()}", ackOut.get().contains("\"ok\":false"))
        // no partial file left behind
        val quiltsDir = File(cacheDir, "quilts")
        assertTrue(!quiltsDir.exists() || quiltsDir.listFiles().all { it.name != manifest.name })
    }

    private fun createTempDir(prefix: String): File =
        File.createTempFile(prefix, "").apply { delete(); mkdirs() }
}

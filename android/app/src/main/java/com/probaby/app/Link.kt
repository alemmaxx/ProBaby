package com.probaby.app

import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.InputStream
import java.net.Socket
import java.util.concurrent.Executors

/* One locked line between the two phones: carries the video set-up, commands and the constant "I am alive" messages.
   Silence for 8 seconds means the line is dead. */
class Link(private val sock: Socket, private val server: Boolean, private val key: ByteArray,
           private val onReady: (Link, JSONObject) -> Unit, private val onMsg: (Link, JSONObject) -> Unit, private val onEnd: (Link) -> Unit, private val role: String = "live") : Line {
    private val out = Executors.newSingleThreadExecutor()
    private var wire: Wire? = null
    @Volatile override var closed = false; private set

    fun start() = Thread({ run() }, "pb-link").apply { isDaemon = true; start() }

    private fun raw(s: String) { val o = sock.getOutputStream(); o.write((s + "\n").toByteArray()); o.flush() }

    private fun run() {
        try {
            sock.tcpNoDelay = true; sock.soTimeout = 8000
            val inp = BufferedInputStream(sock.getInputStream())
            val mine = Wire.random(16); raw("PB1 $mine")
            val hello = line(inp, 100) ?: return
            if (!hello.startsWith("PB1 ")) return
            val theirs = hello.substring(4)
            val w = if (server) Wire(key, mine, theirs, true) else Wire(key, theirs, mine, false)
            wire = w
            send(JSONObject().put("t", "hi").put("r", role))
            var ready = false
            while (!closed) {
                val j = JSONObject(w.open(line(inp, 200_000) ?: break))   // a wrong key fails here and ends the line
                if (!ready) { ready = true; onReady(this, j) } else onMsg(this, j)
            }
        } catch (e: Exception) {
        } finally { close(); onEnd(this) }
    }

    private fun line(i: InputStream, max: Int): String? {
        val b = java.io.ByteArrayOutputStream()
        while (true) { val c = i.read(); if (c < 0) return null; if (c == 10) return b.toString("UTF-8"); if (b.size() >= max) return null; b.write(c) }
    }

    override fun send(j: JSONObject) {
        if (closed) return
        try { out.execute { try { raw((wire ?: return@execute).seal(j.toString())) } catch (e: Exception) { close() } } } catch (e: Exception) {}
    }

    override fun close() { if (closed) return; closed = true; try { sock.close() } catch (e: Exception) {}; out.shutdownNow() }
}

package com.probaby.app

import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/* Where recordings of one baby phone are kept on the parent phone */
object Shelf {
    const val MAX = 1_000_000_000L
    fun tag(id: String?) = Integer.toHexString((id ?: "").hashCode())
    fun base(n: String) = n.replace("-k.mp4", "").replace(".mp4", "")
    fun dir(c: android.content.Context, id: String?) = File(c.filesDir, "rec/${tag(id)}").apply { mkdirs() }
    fun thumbs(c: android.content.Context, id: String?) = File(c.filesDir, "th/${tag(id)}").apply { mkdirs() }
    fun book(c: android.content.Context, id: String?) = File(c.filesDir, "list-${tag(id)}.json")
}

/* At home, every finished recording is copied to this phone by itself: it plays at once, also when the baby phone is off */
class Copier(private val s: ParentService, private val prefs: Prefs) {
    companion object { @Volatile var off = false; @Volatile var polite = true; private const val PIECE = 60_000_000L }
    @Volatile private var run = true; private var done = ""; private var again = 0L
    init { Thread({ while (run) { SystemClock.sleep(2500); try { if (ready() && (s.newest != done || SystemClock.elapsedRealtime() > again)) session() } catch (e: Exception) {} } }, "pb-copy").apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() } }
    fun close() { run = false }
    private fun ready() = run && !off && !(polite && s.tight) && s.on && !s.isFar && s.newest.isNotEmpty()
    private fun session() {
        val p = prefs.pair ?: return; val now = s.newest; again = SystemClock.elapsedRealtime() + 600_000
        val k = Socket(); try { k.connect(InetSocketAddress(p.ip, p.port), 3000) } catch (e: Exception) { try { k.close() } catch (x: Exception) {}; return }
        val q = LinkedBlockingQueue<JSONObject>(); val end = JSONObject().put("t", "end")
        val l = Link(k, false, Wire.unb64(p.key), { x, _ -> x.send(JSONObject().put("t", "list")) }, { _, j -> q.put(j) }, { q.put(end) }, "file"); l.start()
        try {
            var a: JSONArray? = null; while (a == null) { val j = q.poll(8, TimeUnit.SECONDS) ?: return; if (j === end) return; if (j.optString("t") == "list") a = j.getJSONArray("a") }
            val dir = Shelf.dir(s, p.id); val all = (0 until a.length()).map { a.getJSONObject(it) }.filter { Clips.ok(it.optString("n")) }; val live = all.map { Shelf.base(it.optString("n")) }.toSet()
            dir.listFiles()?.forEach { if (it.name.endsWith(".copy") || it.name.substringBefore(".") !in live) it.delete() }
            try { Shelf.book(s, p.id).writeText(JSONObject().put("m", s.recMode).put("g", s.recGb).put("a", a).toString()) } catch (e: Exception) {}
            var sum = 0L; var ok = true
            for (j in all) {
                val n = j.optString("n"); val z = j.optLong("s"); sum += z; if (sum > Shelf.MAX * 8 / 10) break
                val f = File(dir, Shelf.base(n) + ".mp4"); if (f.exists() || z !in 1..PIECE * 2) continue
                if (dir.usableSpace < 1_500_000_000L + z) break
                if (!ready() || !one(l, q, end, n, z, f)) { ok = false; break }
                val th = Shelf.thumbs(s, p.id); if (th.list()?.none { it.startsWith(Shelf.base(n) + ".") } != false) { val (b, sec) = Clips.look(f); if (b.isNotEmpty()) File(th, Shelf.base(n) + ".$sec.jpg").writeBytes(b) }
            }
            if (ok) done = now else again = SystemClock.elapsedRealtime() + 5000
        } finally { l.close() }
    }
    private fun one(l: Link, q: LinkedBlockingQueue<JSONObject>, end: JSONObject, n: String, z: Long, to: File): Boolean {
        val tmp = File(to.path.removeSuffix(".mp4") + ".copy"); tmp.delete()
        val c = Chunks(tmp, z, 3, Chunks.now()) { o -> l.send(JSONObject().put("t", "get").put("n", n).put("o", o).put("m", Chunks.SIZE)) }
        try {
            c.pump(Chunks.now())
            while (!c.done()) {
                if (!ready()) return false
                val j = q.poll(3, TimeUnit.SECONDS); if (j == null) { if (Chunks.now() - c.lastAt() > 15_000) return false; c.pump(Chunks.now()); continue }
                if (j === end) return false
                if (j.optString("t") == "gone" && j.optString("n") == n) return true
                if (j.optString("t") == "chunk" && j.optString("n") == n) c.got(j.optLong("o"), java.util.Base64.getDecoder().decode(j.optString("d")), Chunks.now())
            }
        } finally { val good = c.done(); c.close(); if (!good || !tmp.renameTo(to)) tmp.delete() }
        return true
    }
}

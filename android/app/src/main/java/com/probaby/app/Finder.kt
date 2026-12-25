package com.probaby.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/* Which saved baby phones answer right now. Only asks while the list is open. */
class Finder(c: Context, private val changed: () -> Unit) {
    enum class On { ASKING, WIFI, DATA, NO }
    private val app = c.applicationContext; private val main = Handler(Looper.getMainLooper()); @Volatile private var run = true
    val state = HashMap<String, On>()
    fun start(l: List<Prefs.Cam>) { l.forEach { cam -> state[cam.pair.id] = On.ASKING; Thread({
        var n = 0
        while (run) {
            val r = if (!ParentService.farOnly && wifi(app, cam.pair)) On.WIFI else if (run && Prefs(app).data && Pro.ok(app) && data(app, cam.pair)) On.DATA else On.NO
            if (r != On.NO) { Prefs(app).last(cam.pair.id, System.currentTimeMillis()); n = 0 } else n++
            main.post { if (run && state[cam.pair.id] != r) { state[cam.pair.id] = r; changed() } }
            for (i in 1..(40 * maxOf(1, minOf(n, 6)))) if (run)      // away: ask less and less
                Thread.sleep(500)
        } }, "pb-find").apply { isDaemon = true; start() } } }
    fun stop() { run = false }
    companion object {
        /* the right key must answer, not just any phone at that address */
        private fun hello(ip: String, port: Int, key: String): Boolean {
            val s = Socket(); Net.pin(s); try { s.connect(InetSocketAddress(ip, port), 1500) } catch (e: Exception) { try { s.close() } catch (x: Exception) {}; return false }
            val w = CountDownLatch(1); var ok = false
            val l = Link(s, false, Wire.unb64(key), { _, _ -> ok = true; w.countDown() }, { _, _ -> }, { w.countDown() }, "file"); l.start(); w.await(4, TimeUnit.SECONDS); l.close(); return ok
        }
        fun wifi(c: Context, p: Pair): Boolean {
            if (Net.wifiIp() == null) return false
            if (p.ip != Net.NONE && hello(p.ip, p.port, p.key)) return true
            val (ip, port) = Net.find(c, p.id) ?: return false
            return hello(ip, port, p.key)
        }
        fun data(c: Context, p: Pair): Boolean {
            if (!Meet.ready(c)) return false
            val w = CountDownLatch(1); var ok = false; val h = Handler(Looper.getMainLooper()); var m: Meet? = null
            h.post { try { m = Meet(c, p.key).also { it.ping({ at -> Prefs(c).last(p.id, at) }) { ok = true; w.countDown() } } } catch (e: Exception) { w.countDown() } }
            w.await(12, TimeUnit.SECONDS); h.post { m?.stop() }; return ok
        }
    }
}

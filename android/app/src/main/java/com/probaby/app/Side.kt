package com.probaby.app

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import org.json.JSONObject
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/* One more baby phone, watched next to the main one: its alarms ring here too, its sound stays off */
class Side(private val s: ParentService, private val prefs: Prefs, var pair: Pair) {
    private val main = Handler(Looper.getMainLooper()); @Volatile private var run = true; @Volatile private var link: Line? = null; private var peer: Peer? = null
    var on = false; private set; private var wasOn = false; private var downSince = 0L; private val tries = Tries(); private var watcher: Watcher? = null
    var level = 0; private set; var bat = -1; private set; var crying = false; private set; val isFar get() = link is Far
    val video = Tap(); val name get() = prefs.cams().firstOrNull { it.pair.id == pair.id }?.name ?: ""
    var watching = false; set(v) { if (field != v) { field = v; tell(JSONObject().put("t", "video").put("on", v)) } }
    private fun tell(j: JSONObject) { link?.send(j) }

    init { Thread({ loop() }, "pb-side").apply { isDaemon = true; start() } }
    private fun loop() { while (run) {
        val sock = if (Net.wifiIp() == null) null else lan()
        if (sock != null) {
            tries.clear(); val end = CountDownLatch(1)
            val l = Link(sock, false, Wire.unb64(pair.key), { l, _ -> main.post { if (run && !l.closed) { peer?.close(); peer = Peer(Rtc.parent, l, { track(it) }, { ok -> if (ok) live() else l.close() }); hello() } } }, { l, j -> main.post { msg(l, j) } }, { l -> main.post { ended(l) }; end.countDown() })
            link = l; if (!run) l.close(); l.start(); end.await()
        } else if (run && prefs.data && Pro.ok(s) && Meet.ready(s) && tries.due) far()
        if (run) tries.nap()
    } }
    private fun lan(): Socket? { if (ParentService.farOnly) return null
        fun dial(ip: String, port: Int): Socket? { val k = Socket(); Net.pin(k); return try { k.connect(InetSocketAddress(ip, port), 3000); k } catch (e: Exception) { try { k.close() } catch (x: Exception) {}; null } }
        if (pair.ip != Net.NONE) dial(pair.ip, pair.port)?.let { return it }
        if (!run) return null
        val (h, p) = Net.find(s, pair.id) ?: return null; val k = dial(h, p) ?: return null
        if (h != pair.ip || p != pair.port) { pair = pair.copy(ip = h, port = p); prefs.moved(pair) }; return k }
    private fun far() {
        val end = CountDownLatch(1); val meet = Meet(s, pair.key); var up = false; var reply = false
        main.post { if (!run) { end.countDown(); return@post }
            val f = Far(Rtc.parent, { track(it) }, { up = true; meet.stop(); hello(); live() }, { f, j -> msg(f, j) }, { f -> ended(f); end.countDown() }); link = f; val id = Wire.random(12)
            f.offer { sdp -> meet.ask(id, sdp) { a -> reply = true; f.accept(a) } }; main.postDelayed({ if (!reply && !up) f.close() }, 25_000) }
        while (!end.await(10, TimeUnit.SECONDS)) { if (!run) break; if (Net.wifiIp() != null) lan()?.let { try { it.close() } catch (e: Exception) {}; link?.close() } }
        main.post { meet.stop() }
        if (up) tries.clear() else tries.failed()
    }
    private fun track(tr: org.webrtc.MediaStreamTrack) { if (tr is org.webrtc.VideoTrack) tr.addSink(video); if (tr is org.webrtc.AudioTrack) tr.setEnabled(false) }
    private fun hello() { tell(JSONObject().put("t", "video").put("on", watching)); if (prefs.data) tell(JSONObject().put("t", "data").put("on", true)) }
    fun retry() = tries.wake(); fun once() = tries.once(); val away get() = if (on) 0L else tries.away
    private fun line() { val want = run && !on && tries.fails > 0 && prefs.data && Pro.ok(s); if (want && watcher == null) watcher = Watcher(s, prefs, pair) { retry() } else if (!want) { watcher?.stop(); watcher = null } }
    private var beats = 0; private var looked: Boolean? = null; private var babyFree = false; val free get() = babyFree
    private fun live() { on = true; wasOn = true; looked = null; prefs.last(pair.id, System.currentTimeMillis()); s.sideBack(this) }
    private fun ended(l: Line) { if (link !== l) return; link = null; peer?.close(); peer = null; if (on) { downSince = SystemClock.elapsedRealtime(); tries.wake(); prefs.last(pair.id, System.currentTimeMillis()) }; on = false; level = 0; crying = false }
    private fun msg(l: Line, j: JSONObject) {
        if (link !== l || peer?.take(j) == true) return
        if (j.optString("t") == "bye") { prefs.last(pair.id, System.currentTimeMillis()); tries.wake(); on = false; wasOn = false; s.ring(ParentService.Alarm.STOPPED, name); return }
        if (j.optString("t") != "st") return
        babyFree = j.optBoolean("fr"); level = j.optInt("lv"); bat = j.optInt("bat", -1); crying = j.optBoolean("cry"); prefs.name(pair.id, j.optString("nm"), false)
        if (crying && !prefs.quiet) s.ring(ParentService.Alarm.CRY, name)
        if (!j.optBoolean("mic", true)) s.ring(ParentService.Alarm.MIC, name)
        if (bat in 0..20 && !j.optBoolean("ch")) s.ring(ParentService.Alarm.BATTERY, name)
    }
    /* called every 2 seconds */
    fun beat() { line(); (s.eyes || watching).let { if (on && looked != it) { looked = it; tell(JSONObject().put("t", "look").put("on", it)) } }; if (on && ++beats % 30 == 0) prefs.last(pair.id, System.currentTimeMillis()); tell(JSONObject().put("t", "ping")); if (!on && wasOn && SystemClock.elapsedRealtime() - downSince > (if (Net.wifiIp() == null) 45_000 else 12_000)) s.ring(ParentService.Alarm.LOST, name) }
    fun close(bye: Boolean) { if (on) prefs.last(pair.id, System.currentTimeMillis()); run = false; watcher?.stop(); watcher = null; tries.once(); if (bye) tell(JSONObject().put("t", "bye")); val l = link; main.postDelayed({ l?.close(); peer?.close(); peer = null }, if (bye) 300 else 0) }
}

/* Every baby camera on one screen. Tap one to open it. */
class AllActivity : androidx.appcompat.app.AppCompatActivity() {
    private class Tile(val side: Side?, val view: SurfaceViewRenderer, val label: TextView, val wait: View, val box: FrameLayout, val look: NightDrawer) { var frames = -1L; var at = 0L }
    private val tiles = ArrayList<Tile>(); private var visible = false; private var since = 0L; private lateinit var root: FrameLayout
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); val prefs = Prefs(this); Lang.en = prefs.en; val s = ParentService.inst; if (s == null) { finish(); return }
        Rtc.init(this); s.together(true); since = SystemClock.elapsedRealtime(); window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val page = col().apply { background = Sky(context, false); setPadding(dp(14), dp(14), dp(14), dp(14)); addView(titleBar(t("Semua kamera", "All cameras")), lp(FILL, WRAP, b = dp(10))) }
        val all: List<Side?> = listOf<Side?>(null) + s.sides
        val across = if (all.size > 2) 2 else 1
        all.chunked(across).forEach { line -> page.addView(row().apply { line.forEach { addView(tile(it, prefs, s), lp(0, FILL, 1f, l = dp(4), r = dp(4))) }; if (line.size < across) addView(View(context), lp(0, FILL, 1f)) }, lp(FILL, 0, 1f, b = dp(8))) }
        root = FrameLayout(this).apply { addView(page, FrameLayout.LayoutParams(FILL, FILL)) }; setContentView(root)
    }
    private fun tile(side: Side?, prefs: Prefs, s: ParentService): View {
        val look = NightDrawer(); val v = SurfaceViewRenderer(this).apply { init(Rtc.egl.eglBaseContext, null, org.webrtc.EglBase.CONFIG_PLAIN, look); setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT); setEnableHardwareScaler(true) }
        val label = txt("", 14, C.CREAM, true).apply { background = box(0x99131A2B.toInt(), 10); setPadding(dp(10), dp(5), dp(10), dp(5)); maxLines = 1 }
        val wait = txt(t("Menyambung…", "Connecting…"), 14, C.SOFT).apply { gravity = Gravity.CENTER }; val box = FrameLayout(this).apply { background = box(C.NIGHT, 14); setPadding(dp(3), dp(3), dp(3), dp(3)) }
        box.addView(v, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER)); box.addView(wait, FrameLayout.LayoutParams(FILL, FILL)); box.addView(label, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.START).apply { setMargins(dp(6), 0, dp(6), dp(6)) })
        box.contentDescription = t("Buka", "Open") + " " + (side?.name ?: s.mainName)
        box.setOnClickListener { if (side != null) { prefs.pair = side.pair; stopService(Intent(this, ParentService::class.java)); ParentService.inst = null }; startActivity(Intent(this, ParentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)); finish() }
        tiles.add(Tile(side, v, label, wait, box, look)); return box
    }
    private val poll = object : Runnable { override fun run() { if (!visible) return
        val s = ParentService.inst; if (s == null || s.alarm != null) { finish(); return }       // the alarm is shown on the main page
        s.eyes = true
        if (((s.isFar && !s.free) || s.sides.any { it.isFar && !(it.free && Net.free(this@AllActivity)) }) && SystemClock.elapsedRealtime() - since > 120_000) { finish(); return }     // mobile data: closes by itself
        tiles.forEach { x -> val tap = x.side?.video ?: s.video; if (tap.to !== x.view) tap.to = x.view
            if (x.side != null) x.side.watching = true else if (!s.watching) s.watching = true
            val now = SystemClock.elapsedRealtime(); if (tap.frames != x.frames) { x.frames = tap.frames; x.at = now }; val on = x.side?.on ?: s.on; val cry = x.side?.crying ?: s.soothing
            x.wait.visibility = if (on && now - x.at < 4000) View.GONE else View.VISIBLE; x.view.visibility = if (on) View.VISIBLE else View.INVISIBLE
            val lv = x.side?.level ?: s.level; x.label.text = (x.side?.name ?: s.mainName) + "  " + (if (!on) "○" else "▂▄▆█".take(1 + minOf(3, lv / 25))) + (x.side?.bat ?: s.babyBat).let { if (on && it >= 0) "  $it%" else "" }
            x.box.background = box(if (cry) C.ROSE else C.NIGHT, 14) }
        root.postDelayed(this, 400) } }
    override fun onStart() { super.onStart(); visible = true; if (::root.isInitialized) root.post(poll) }
    override fun onStop() { super.onStop(); visible = false; tiles.forEach { x -> x.side?.watching = false; val tap = x.side?.video ?: ParentService.inst?.video; if (tap?.to === x.view) tap.to = null }; ParentService.inst?.let { it.watching = false; it.eyes = false }; if (!isFinishing) finish() }
    override fun onDestroy() { tiles.forEach { it.view.release() }; super.onDestroy() }
}

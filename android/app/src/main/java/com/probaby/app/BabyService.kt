package com.probaby.app

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import org.json.JSONObject
import org.webrtc.*
import java.net.InetSocketAddress
import java.net.ServerSocket

/* Runs on the phone next to the baby */
class BabyService : Service() {
    companion object { @Volatile var inst: BabyService? = null; const val PORT = 47815 }
    private val main = Handler(Looper.getMainLooper())
    private lateinit var prefs: Prefs; private lateinit var awake: Awake; private lateinit var hold: Net.Hold
    private var server: ServerSocket? = null; private var announce: Net.Announce? = null
    @Volatile private var port = 0; private var servedIp: String? = null
    private class Client(val link: Line) { var peer: Peer? = null; var video = false; val since = SystemClock.elapsedRealtime() }
    private val clients = LinkedHashMap<Line, Client>(); private var meet: Meet? = null; private val calls = HashSet<Far>()
    val cry = CryDetector()
    @Volatile private var lastPcm = 0L; @Volatile private var lastReal = 0L; private var micSince = 0L
    var checkSilence = true   // the automatic test has no real microphone

    private var capturer: CameraVideoCapturer? = null; private var helper: SurfaceTextureHelper? = null
    private lateinit var vSource: VideoSource; private lateinit var vTrack: VideoTrack; private lateinit var aTrack: AudioTrack
    private var capturing = false
    val preview = Tap(); var wantPreview = false; set(v) { field = v; camera() }
    val mirrored get() = prefs.front
    var onChange: (() -> Unit)? = null

    val parents get() = clients.size
    fun qr(): String? { val ip = Net.wifiIp() ?: return null; if (port == 0) return null; return Pair(prefs.babyId, prefs.babyKey, ip, port).text() }

    override fun onBind(i: Intent?): IBinder? = null
    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this); Lang.en = prefs.en; Notes.channels(this)
        val n = Notes.running(this, BabyActivity::class.java, t("Telefon bayi aktif", "Baby phone is on"))
        try {
            if (Build.VERSION.SDK_INT >= 30) startForeground(Notes.ON, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) else startForeground(Notes.ON, n)
        } catch (e: Exception) { stopSelf() }
        awake = Awake(this); Rtc.init(this)
        vSource = Rtc.factory.createVideoSource(false); vTrack = Rtc.factory.createVideoTrack("pb-v", vSource); vTrack.addSink(preview)
        aTrack = Rtc.mic()
        Rtc.onPcm = { a, n1, r, c ->
            val now = SystemClock.elapsedRealtime(); lastPcm = now
            if (!checkSilence || a.any { it.toInt() != 0 }) lastReal = now
            cry.feed(a, n1, r, c)
        }
        inst = this
        hold = Net.Hold(this) { main.post { serve() } }
        serve(); main.post(tick); meeting()
    }
    override fun onStartCommand(i: Intent?, f: Int, id: Int) = START_NOT_STICKY

    /* listen for parent phones; start again when the WiFi changes */
    private fun serve() {
        if (inst !== this) return
        val ip = Net.wifiIp()
        if (server != null && ip == servedIp) return
        try { server?.close() } catch (e: Exception) {}
        announce?.stop(); announce = null; server = null; port = 0; servedIp = ip
        if (ip != null) try {
            val s = ServerSocket().apply { reuseAddress = true; try { bind(InetSocketAddress(PORT)) } catch (e: Exception) { close(); throw e } }
            use(s)
        } catch (e: Exception) { try { use(ServerSocket(0)) } catch (e2: Exception) { servedIp = null } }
        onChange?.invoke()
    }
    private fun use(s: ServerSocket) {
        server = s; port = s.localPort; announce = Net.Announce(this, prefs.babyId, port)
        val key = Wire.unb64(prefs.babyKey); val open = java.util.concurrent.atomic.AtomicInteger()
        Thread({
            while (!s.isClosed) try {
                val c = s.accept()
                if (open.incrementAndGet() > 8) { open.decrementAndGet(); c.close(); continue }
                Link(c, true, key, { l -> main.post { joined(l) } }, { l, j -> main.post { msg(l, j) } }, { l -> open.decrementAndGet(); main.post { left(l) } }).start()
            } catch (e: Exception) { SystemClock.sleep(100) }
        }, "pb-serve").apply { isDaemon = true; start() }
    }

    /* wait for the parent on the internet too, if the parent switched data on */
    private fun meeting() {
        meet?.stop(); meet = null
        if (inst !== this || !prefs.data) return
        meet = Meet(this, prefs.babyKey).also { m -> m.listen { id, sdp ->
            if (inst !== this || calls.size >= 4) return@listen
            val f = Far({}, { f -> joined(f) }, { f, j -> msg(f, j) }, { f -> calls.remove(f); left(f) }); calls.add(f)
            f.answer(sdp, listOf(vTrack, aTrack)) { a -> m.answer(id, a) }
        } }
    }

    private fun joined(l: Line) {
        if (inst !== this || l.closed) { l.close(); return }
        if (clients.size >= 4) { l.close(); return }
        if (clients.isEmpty()) { cry.reset(); val now = SystemClock.elapsedRealtime(); micSince = now; lastPcm = now; lastReal = now }
        val c = Client(l); clients[l] = c
        if (l is Link) c.peer = Peer(l, {}, { ok -> if (!ok) l.close() }).apply { pc.addTrack(vTrack, listOf("pb")); pc.addTrack(aTrack, listOf("pb")); offer() }
        onChange?.invoke()
    }
    private fun left(l: Line) { val c = clients.remove(l) ?: return; c.peer?.close(); camera(); onChange?.invoke() }
    private fun msg(l: Line, j: JSONObject) {
        val c = clients[l] ?: return
        if (c.peer?.take(j) == true) return
        when (j.optString("t")) {
            "video" -> { c.video = j.optBoolean("on"); camera() }
            "flip" -> flip()
            "data" -> if ((meet != null) != j.optBoolean("on")) { prefs.data = j.optBoolean("on"); meeting() }
            "sens" -> cry.setSensitivity(j.optInt("v", 1))
        }
    }

    /* alive message + loudness + battery, 3 times a second */
    private val tick = object : Runnable { override fun run() {
        if (inst !== this@BabyService) return
        if (clients.isNotEmpty()) {
            val (b, ch) = battery(this@BabyService); val now = SystemClock.elapsedRealtime()
            val mic = now - lastPcm < 8000 + (if (now - micSince < 15000) 15000 else 0) && now - lastReal < 60000
            val j = JSONObject().put("t", "st").put("lv", cry.level()).put("cry", cry.isCrying()).put("bat", b).put("ch", ch).put("mic", mic).put("cam", capturer != null || !capturing)
            clients.keys.toList().forEach { it.send(j) }
        }
        main.postDelayed(this, 350)
    } }

    /* the camera only runs when somebody is watching */
    private fun camera() {
        val want = inst === this && (wantPreview || clients.values.any { it.video })
        if (want == capturing) return
        capturing = want
        if (want) startCam() else stopCam()
    }
    private fun startCam() {
        try {
            val en = Camera2Enumerator(this)
            val name = en.deviceNames.firstOrNull { en.isFrontFacing(it) == prefs.front } ?: en.deviceNames.firstOrNull() ?: return
            val cap = en.createCapturer(name, null) ?: return
            val h = SurfaceTextureHelper.create("pb-cam", Rtc.egl.eglBaseContext)
            cap.initialize(h, applicationContext, vSource.capturerObserver)
            cap.startCapture(1280, 720, 15)   // 15 a second lets the camera take in more light in a dark room
            capturer = cap; helper = h
        } catch (e: Exception) { stopCam() }
    }
    private fun stopCam() { try { capturer?.stopCapture() } catch (e: Exception) {}; try { capturer?.dispose() } catch (e: Exception) {}; try { helper?.dispose() } catch (e: Exception) {}; capturer = null; helper = null }
    fun flip() { prefs.front = !prefs.front; if (capturing) { stopCam(); startCam() }; onChange?.invoke() }

    override fun onDestroy() {
        inst = null; main.removeCallbacksAndMessages(null); Rtc.onPcm = null
        try { server?.close() } catch (e: Exception) {}; announce?.stop(); meet?.stop(); calls.toList().forEach { it.close() }
        clients.values.toList().forEach { it.link.close(); it.peer?.close() }; clients.clear()
        stopCam(); hold.release(); awake.release()
        onChange?.invoke(); super.onDestroy()
    }
}

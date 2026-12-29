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
    private class Client(val link: Line) { var peer: Peer? = null; var video = false; var look = true; val since = SystemClock.elapsedRealtime() }
    private val clients = LinkedHashMap<Line, Client>(); private var meet: Meet? = null; private val calls = HashSet<Far>()
    val cry = CryDetector(); val motion = MotionDetector(); private val motionTap = MotionTap(motion)
    lateinit var songs: Songs; private set; lateinit var clips: Clips; private set; lateinit var recorder: Recorder; private set
    private var mic: RoomMic? = null; private var hot = false; private var beat = 0
    lateinit var sound: SoundPlayer; private set; lateinit var log: CryLog; private set
    private var light = false; private var lightEnd = 0L; @Volatile private var talkEnd = 0L; private var lastCry = -1_000_000L
    val cameraOn get() = capturing
    /* how many sound packets with a voice in them came from the parents (for the automatic test) */
    fun heardFromParents(): Long { var n = 0L; for (c in clients.values.toList()) { val w = java.util.concurrent.CountDownLatch(1)
        (c.peer?.pc ?: (c.link as? Far)?.pc)?.getStats { r -> r.statsMap.values.filter { it.type == "inbound-rtp" && it.members["kind"] == "audio" }.forEach { n += (it.members["packetsReceived"] as? Long) ?: 0L }; w.countDown() } ?: w.countDown()
        w.await(3, java.util.concurrent.TimeUnit.SECONDS) }; return n }
    /* everything sets itself: HD and smooth while someone watches, calmer when nobody does, small when the phone gets hot */
    private val level get() = if (prefs.cool) 0 else if (prefs.hd > 2) 1 else prefs.hd
    /* how the video goes out: height, pictures a second and what holds it back */
    @Volatile private var vh = 0; @Volatile private var vf = 0; @Volatile private var why = ""
    private val pace = Pace(); private var cap = Pace.TOP
    private fun thinner() { val c = pace.step(SystemClock.elapsedRealtime(), vh, why == "bandwidth"); if (c != cap) { cap = c; tune() } }
    private fun measure() { thinner(); val c = clients.values.firstOrNull { it.video }; val pc = c?.let { it.peer?.pc ?: (it.link as? Far)?.pc }; if (pc == null) { vh = 0; vf = 0; why = ""; return }
        try { pc.getStats { r -> r.statsMap.values.firstOrNull { it.type == "outbound-rtp" && it.members["kind"] == "video" }?.let { x -> val a = (x.members["frameHeight"] as? Number)?.toInt() ?: 0; val b = (x.members["frameWidth"] as? Number)?.toInt() ?: 0
            vh = minOf(a, b); vf = (x.members["framesPerSecond"] as? Number)?.toInt() ?: 0; why = x.members["qualityLimitationReason"] as? String ?: "" } } } catch (e: Exception) {} }
    /* recording started by hand on the parent phone, 10 minutes at most */
    private var byHand = 0L; private val recMode get() = if (byHand > 0) 3 else prefs.rec
    private var warm = false; private var autoCool = false; private var shot = 0
    private fun tune() = clients.values.forEach { c -> (c.peer?.pc ?: (c.link as? Far)?.pc)?.let { Rtc.quality(it, level, c.link is Far, cap) } }
    /* the parents' voices, turned down at once if the two phones start to howl */
    private val voice = ArrayList<org.webrtc.AudioTrack>(); private val howl = VoiceTools.Howl(); private var voiceVol = 1.0; private var howlAt = 0L
    private fun voices(t: MediaStreamTrack) { if (t is org.webrtc.AudioTrack) { voice.add(t); vol() } }
    private fun vol() { val i = voice.iterator(); while (i.hasNext()) try { i.next().setVolume(voiceVol) } catch (e: Exception) { i.remove() } }
    private fun howling() { val now = SystemClock.elapsedRealtime(); if (now - howlAt < 350) return; howlAt = now; voiceVol = maxOf(0.05, voiceVol * 0.4); vol() }
    val lit get() = light; val talking get() = SystemClock.elapsedRealtime() < talkEnd
    private fun hear(a: ShortArray, n: Int, r: Int, c: Int) {
        val h = howl.feed(a, n, r, c); if (talking) { if (h) main.post { howling() }; return }
        cry.feed(a, n, r, c); val fx = Rtc.baby.fx ?: return; val crying = cry.isCrying(); fx.crying = crying
        // phones in the same room hear each other and start to howl: turn the line down, then slowly up again
        val now = SystemClock.elapsedRealtime()
        if (crying) fx.duck = 1f else if (h && ++loopRun > 40) { if (now - loopAt > 300) { loopAt = now; fx.duck = maxOf(0.03f, fx.duck * 0.4f) } } else if (fx.duck < 1f && now - loopAt > 4000) fx.duck = minOf(1f, fx.duck * 1.003f)
        if (!h) loopRun = 0      // a short steady tone inside a cry is not a howl
    }
    private var loopRun = 0
    @Volatile private var loopAt = 0L
    @Volatile private var lastPcm = 0L; @Volatile private var lastReal = 0L; private var micSince = 0L
    var checkSilence = true   // the automatic test has no real microphone

    private var capturer: CameraVideoCapturer? = null; private var helper: SurfaceTextureHelper? = null
    private lateinit var vSource: VideoSource; private lateinit var vTrack: VideoTrack; private lateinit var aTrack: AudioTrack
    private var capturing = false
    val preview = Tap(); var wantPreview = false; set(v) { field = v; camera() }
    val mirrored get() = prefs.front
    var onChange: (() -> Unit)? = null

    val parents get() = clients.size
    /* always a QR: with WiFi it holds the address at home, without it the phones meet over the internet */
    fun qr(): String { val ip = if (port == 0) null else Net.wifiIp(); return Pair(prefs.babyId, prefs.babyKey, ip ?: Net.NONE, if (ip == null) PORT else port).text() }
    /* a new QR: every phone that had the old one is locked out */
    fun renew() { prefs.newBaby(); clients.keys.toList().forEach { it.close() }; calls.toList().forEach { it.close() }; synchronized(lines) { lines.toList() }.forEach { it.close() }; try { server?.close() } catch (e: Exception) {}; server = null; servedIp = null; prefs.paired = false; serve(); meeting(); onChange?.invoke() }

    override fun onBind(i: Intent?): IBinder? = null
    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this); Lang.en = prefs.en; Notes.channels(this); Notes.hide(this, Notes.AGAIN)
        val n = Notes.running(this, BabyActivity::class.java, t("Telefon bayi aktif", "Baby phone is on"), BabyService::class.java)
        try {
            if (Build.VERSION.SDK_INT >= 30) startForeground(Notes.ON, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) else startForeground(Notes.ON, n)
        } catch (e: Exception) { again(); return }
        val why = if (!prefs.babyOn) 4 else if (prefs.runBoot != 0 && prefs.runBoot != Boot.count(this)) 1 else 2
        up = true; prefs.babyOn = true; prefs.runBoot = Boot.count(this); Boot.guard(this)
        awake = Awake(this); Rtc.init(this)
        vSource = Rtc.baby.factory.createVideoSource(false); vTrack = Rtc.baby.factory.createVideoTrack("pb-v", vSource); vTrack.addSink(preview)
        aTrack = Rtc.mic()
        prefs.cool = false; prefs.hd = 3
        songs = Songs(this); clips = Clips(this); recorder = Recorder(clips); recorder.last = clips.list().firstOrNull()?.name ?: ""; recorder.small = prefs.cool; vTrack.addSink(recorder); log = CryLog(this); log.next = why; sound = SoundPlayer(this) { cry.setOwnSound(false) }; vTrack.addSink(motionTap); applyZone()
        Rtc.baby.onPcm = { a, n1, r, c ->
            val now = SystemClock.elapsedRealtime(); lastPcm = now
            if (!checkSilence || a.any { it.toInt() != 0 }) lastReal = now
            hear(a, n1, r, c)
        }
        Rtc.baby.onClean = { a, n1, r, c -> recorder.pcm(a, n1, r, c) }
        inst = this
        hold = Net.Hold(this) { main.post { serve(); main.removeCallbacks(moved); main.postDelayed(moved, 1500) } }; hold.away(true)
        serve(); main.post(tick); main.post(renewMeet); recording()
    }
    private var up = false
    /* Android may close us to free memory and start us again without the camera and microphone.
       It must never look as if it works while it cannot hear: ask for one tap instead (the parent phone rings meanwhile). */
    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int { if (i?.action == "stop") { if (up) halt() else { Prefs(this).babyOn = false; stopSelf() }; return START_NOT_STICKY }; if (up && i == null && Build.VERSION.SDK_INT >= 30) again(); return START_STICKY }
    /* "back" or swiped away: once a parent phone has been paired, waiting for it is the work. Only "Stop" ends it. */
    val busy get() = clients.isNotEmpty() || prefs.paired || prefs.rec > 0
    override fun onTaskRemoved(i: Intent?) { if (up && !busy) stopSelf() }
    /* "Henti" pressed: tell the parent phones it was on purpose, then stop */
    fun halt(asked: Line? = null) { prefs.babyOn = false; Boot.unguard(this); if (prefs.glow) glow(false); clients.keys.filter { it !== asked }.forEach { it.send(JSONObject().put("t", "bye")) }; main.postDelayed({ stopSelf() }, 500) }
    private fun again() { Boot.resume(this); stopSelf() }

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
    /* every open line, also one that is still connecting or only fetches recordings */
    private val lines = java.util.Collections.synchronizedSet(HashSet<Link>())
    private fun use(s: ServerSocket) {
        server = s; port = s.localPort; announce = Net.Announce(this, prefs.babyId, port)
        val files = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<Link, Boolean>())
        val k = prefs.babyKey; val key = Wire.unb64(k); val open = java.util.concurrent.atomic.AtomicInteger()
        Thread({
            while (!s.isClosed) try {
                val c = s.accept()
                if (open.incrementAndGet() > 8) { open.decrementAndGet(); c.close(); continue }
                Link(c, true, key, { l, hi -> if (k != prefs.babyKey) l.close() else if (hi.optString("r") != "file") main.post { if (k == prefs.babyKey) joined(l) else l.close() } else files.add(l) }, { l, j -> if (l in files) (songs.answer(j) ?: clips.answer(j))?.let { l.send(it) } else main.post { msg(l, j) } }, { l -> lines.remove(l); files.remove(l); open.decrementAndGet(); main.post { left(l) } }).also { lines.add(it) }.start()
            } catch (e: Exception) { SystemClock.sleep(100) }
        }, "pb-serve").apply { isDaemon = true; start() }
    }

    /* wait for the parent on the internet too */
    private var online = false; private var offAt = 0L
    /* the parents cannot reach this phone from outside the home */
    val unreachable get() = !online && offAt > 0 && SystemClock.elapsedRealtime() - offAt > 20_000
    private val moved = Runnable { if (inst === this) { Meet.fresh(); meeting() } }
    /* a fresh listener now and then, in case the old one has died without a word */
    private val renewMeet = object : Runnable { override fun run() { if (inst !== this@BabyService) return; if (calls.isEmpty()) meeting(); main.postDelayed(this, 1_800_000) } }
    /* leaves the time for "last online" on the parent phone: when the line opens, every 30 minutes and when a parent leaves */
    private var told: Meet? = null; private var hereAt = -100_000L
    private fun here(m: Meet?) { val now = SystemClock.elapsedRealtime(); if (m == null || now - hereAt < 5_000) return; hereAt = now; m.here() }
    private fun meeting() {
        meet?.stop(); meet = null
        if (inst !== this || !Meet.ready(this)) return
        val k = prefs.babyKey; meet = Meet(this, k).also { m -> m.listen({ ok -> if (ok) { if (!online || told !== m) { told = m; here(m) }; online = true; offAt = 0 } else if (online || offAt == 0L) { online = false; offAt = SystemClock.elapsedRealtime() } }) { id, sdp ->
            if (inst !== this || calls.size >= 4 || k != prefs.babyKey) return@listen
            val f = Far(Rtc.baby, { t -> voices(t) }, { f -> if (k == prefs.babyKey) joined(f) else f.close() }, { f, j -> msg(f, j) }, { f -> calls.remove(f); left(f); recording() }); calls.add(f); recording()
            f.answer(sdp, listOf(vTrack, aTrack)) { a -> Rtc.quality(f.pc, level, true); m.answer(id, a) }
        } }
    }

    private fun joined(l: Line) {
        if (inst !== this || l.closed) { l.close(); return }
        if (clients.size >= 4) { l.close(); return }
        if (clients.isEmpty()) { cry.reset(); val now = SystemClock.elapsedRealtime(); micSince = now; lastPcm = now; lastReal = now }
        if (l is Link) hold.away(false)     // a phone in the same home: stay on the WiFi, even one without internet
        val c = Client(l); clients[l] = c; if (!prefs.paired) prefs.paired = true; recording()   // the connection takes over the microphone
        if (l is Link) c.peer = Peer(Rtc.baby, l, { t -> voices(t) }, { ok -> if (!ok) l.close() }).apply { pc.addTrack(vTrack, listOf("pb")); pc.addTrack(aTrack, listOf("pb")); offer(); main.postDelayed({ tune() }, 1500) }
        onChange?.invoke()
    }
    private fun left(l: Line) { val c = clients.remove(l) ?: return; if (inst === this && online) here(meet); if (inst === this) hold.away(clients.keys.none { it is Link }); c.peer?.close(); camera(); main.postDelayed({ recording() }, 700); onChange?.invoke() }
    private fun msg(l: Line, j: JSONObject) {
        val c = clients[l] ?: return
        if (c.peer?.take(j) == true) return
        when (j.optString("t")) {
            "video" -> { c.video = j.optBoolean("on"); camera() }
            "look" -> c.look = j.optBoolean("on", true)      // somebody has the page open
            "flip" -> flip()
            "glow" -> glow(j.optBoolean("on"))
            "recnow" -> { byHand = if (j.optBoolean("on")) SystemClock.elapsedRealtime() + 600_000 else 0; recording(); camera() }
            "soothe" -> { prefs.soothe = j.optBoolean("on"); soothe.reset(); if (singing) { singing = false; sound.play(0, 0); cry.setOwnSound(false) } }
            "list", "get", "thumb", "del", "keep" -> filer.execute { try { clips.answer(j)?.let { l.send(it) } } catch (e: Exception) {} }   // recordings over mobile data
            "focus" -> Light.focus(capturer, fps, level > 0, if (j.has("x")) floatArrayOf(j.optDouble("x").toFloat().coerceIn(0f, 1f), j.optDouble("y").toFloat().coerceIn(0f, 1f)) else null)
            "off" -> halt(l)      // a parent phone switches this camera off
            "bye" -> {}
            "rec" -> { prefs.rec = j.optInt("m"); prefs.recGb = j.optInt("gb", 5); recording() }
            "cool" -> { autoCool = false; cool(j.optBoolean("on")) }
            "light" -> light(j.optBoolean("on"))
            "hd" -> { prefs.hd = j.optInt("v", 1); restartCam(); tune() }
            "talk" -> { // nothing goes back while the parent speaks: no echo
                if (j.optBoolean("on")) { howl.reset(); aTrack.setEnabled(false) }
                talkEnd = SystemClock.elapsedRealtime() + if (j.optBoolean("on")) 60_000 else 800; if (j.optBoolean("on")) SoundPlayer.audible(this) }
            "sound" -> { singing = false; val f = songs.file(j.optString("n")); val k = j.optInt("k").let { if (it == 5 && f == null) 0 else it.coerceIn(0, 5) }; cry.setOwnSound(k != 0); sound.vol = j.optInt("v"); if (k == 5) sound.play(f!!, j.optInt("m")) else sound.play(k, j.optInt("m")) }
            "log" -> l.send(JSONObject().put("t", "log").put("a", log.json()).put("w", log.watched()))
            "zone" -> { prefs.zone = j.optString("z"); applyZone() }
            "sens" -> cry.setSensitivity(j.optInt("v", 1))
        }
    }

    /* turns the camera, recorder and room microphone on or off to match the choice */
    private fun recording() {
        if (inst !== this) return
        val on = recMode > 0 && !hot
        motionTap.on = recMode >= 2 && on && !prefs.cool; if (!motionTap.on) motion.reset()
        if (on) recorder.start() else recorder.stop()
        val need = on && clients.isEmpty() && calls.isEmpty()
        if (need && mic == null) { val fx = arrayOfNulls<VoiceFx>(1); mic = RoomMic { a, n, r, c -> hear(a, n, r, c); if (c == 1) { val b = a.copyOf(); (fx[0] ?: VoiceFx(r, true).also { fx[0] = it }).run(b, n); recorder.pcm(b, n, r, c) } else recorder.pcm(a, n, r, c) } } else if (!need) { mic?.stop(); mic = null }
        camera()
    }
    private fun applyZone() {
        val z = prefs.zone.split(",").mapNotNull { it.toFloatOrNull() }.filter { it.isFinite() }.map { it.coerceIn(0f, 1f) }
        if (z.size == 4 && z[2] - z[0] > 0.05f && z[3] - z[1] > 0.05f) motion.setZone(z[0], z[1], z[2], z[3]) else motion.setZone(0f, 0f, 1f, 1f)
    }
    private fun heat() {
        val c = (registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.getIntExtra(android.os.BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10
        val th = if (Build.VERSION.SDK_INT >= 29) getSystemService(android.os.PowerManager::class.java).currentThermalStatus else 0
        val h = if (hot) c > 42 || th >= 2 else c >= 46 || th >= 3
        if (h != hot) { hot = h; recording() }
        val w = if (warm) c > 37 || th >= 1 else c >= 40 || th >= 2
        if (w != warm) { warm = w; camera() }
        if (!prefs.cool && (c >= 43 || th >= 2)) { autoCool = true; cool(true) } else if (prefs.cool && autoCool && c <= 38 && th == 0) { autoCool = false; cool(false) }
    }
    val recState get() = if (recMode == 0) "OFF" else if (hot) "HOT" else recorder.state.name

    private val model = (if (Build.MODEL.startsWith(Build.MANUFACTURER, true)) Build.MODEL else Build.MANUFACTURER + " " + Build.MODEL).replaceFirstChar { it.uppercase() }.take(24)

    /* the phone had put us to sleep: take the lock again, and open the lines anew so the parent phone can come back at once */
    private var tickAt = 0L
    private fun slept(ms: Long) { android.util.Log.i("pbfar", "baby: slept ${ms / 1000} s"); log.next = 3; if (ms > 900_000) prefs.sleepOff = false; if (ms > 900_000 && !prefs.napped) { prefs.napped = true; Boot.guard(this) }; awake.renew(); val now = SystemClock.elapsedRealtime(); lastPcm = now; lastReal = now; Meet.fresh(); if (calls.isEmpty()) meeting(); serve() }
    /* the 10 minute alarm */
    fun nudge() { awake.renew(); main.removeCallbacks(tick); main.post(tick) }
    /* alive message + loudness + battery, 3 times a second */
    private val tick = object : Runnable { override fun run() {
        if (inst !== this@BabyService) return
        val heard = cry.isCrying(); val nowMs = SystemClock.elapsedRealtime()
        if (tickAt > 0 && nowMs - tickAt > 45_000) slept(nowMs - tickAt); tickAt = nowMs
        if (prefs.soothe) when (soothe.step(nowMs, heard, sound.kind != 0 && !singing)) {
            Soothe.SONG -> { singing = true; cry.setOwnSound(true); sound.vol = 1; sound.play(4, 10) }
            Soothe.HUSH -> { if (singing) sound.play(0, 0); singing = false; cry.setOwnSound(false); cry.reset() }
        }
        val crying = heard || (prefs.soothe && soothe.soothing()); val tell = if (prefs.soothe) soothe.alarm(heard) else heard
        if (capturing && beat % 6 == 0) { val d = if (Light.dark) motionTap.luma < 95 else motionTap.luma < 40; if (d != Light.dark) Light.dark(d, capturer, fps, level > 0) }
        log.alive(); log.tick(crying); if (crying) { lastCry = SystemClock.elapsedRealtime() }
        if (prefs.cool && prefs.rec in 1..2) camera()
        if (!talking && !aTrack.enabled()) aTrack.setEnabled(true)
        if (voiceVol < 1.0 && SystemClock.elapsedRealtime() - howlAt > 3000) { voiceVol = minOf(1.0, voiceVol * 1.15); vol() }
        if (light && SystemClock.elapsedRealtime() > lightEnd) light(false)
        if (byHand > 0 && SystemClock.elapsedRealtime() > byHand) { byHand = 0; recording() }
        if (beat % 6 == 0) measure()
        if (recMode > 0) { recorder.tick(recMode, prefs.recGb * 1_000_000_000L, crying, motion.isMoving()); if (beat % 30 == 0) heat() }; beat++
        val seen = SystemClock.elapsedRealtime(); if (clients.isNotEmpty() || calls.isNotEmpty()) usedAt = seen; awake.wifi(seen - usedAt < 120_000)
        // nobody looks: one message in 2 seconds is enough. Crying, a silent microphone or a new phone: at once and 3 times a second, as always
        val micBad = seen - lastPcm > 7000 || seen - lastReal > 50_000
        if (clients.isNotEmpty() && (heard || tell != wasTell || micBad || seen - saidAt >= 1900 || clients.values.any { it.look || seen - it.since < 15_000 })) {
            wasTell = tell; saidAt = seen; said++
            val (b, ch) = battery(this@BabyService); val now = SystemClock.elapsedRealtime()
            val mic = now - lastPcm < 8000 + (if (now - micSince < 15000) 15000 else 0) && now - lastReal < 60000
            if (beat % 15 == 0 || said == 1L) net = Net.free(this@BabyService)
            val j = JSONObject().put("t", "st").put("lv", cry.level()).put("cry", tell).put("vh", vh).put("vf", vf).put("vw", why).put("rn", recorder.last).put("rx", byHand > 0).put("so", prefs.soothe).put("sg", prefs.soothe && soothe.soothing()).put("lu", motionTap.luma.toInt()).put("bk", motionTap.back).put("bg", Stay.risk(this@BabyService)).put("gl", if (!prefs.glow) 0 else if (glowing) 1 else 2).put("bat", b).put("ch", ch).put("fr", net).put("mic", mic).put("v", Update.code(this@BabyService)).put("nm", model).put("rm", prefs.rec).put("gb", prefs.recGb).put("rs", recState).put("mv", motion.isMoving()).put("z", prefs.zone).put("cl", prefs.cool).put("hd", prefs.hd).put("tp", batteryHeat(this@BabyService)).put("sn", sound.kind).put("sm", if (sound.kind == 5) sound.song else "").put("lt", if (light) 1 else if (Light.has(this@BabyService)) 0 else -1)
            clients.keys.toList().forEach { it.send(j) }
        }
        main.postDelayed(this, if (clients.isEmpty() && calls.isEmpty() && recMode == 0 && !capturing) 1000 else 350)      // nobody here and nothing to record: slower
    } }

    private var wasTell = false; private var saidAt = 0L; private var usedAt = SystemClock.elapsedRealtime(); private var net = false
    var said = 0L; private set

    /* the camera only runs when somebody is watching */
    private fun camera() {
        val want = inst === this && (wantPreview || (recMode > 0 && !hot && (!prefs.cool || recMode == 3 || SystemClock.elapsedRealtime() - lastCry < Recorder.CRY_TAIL)) || clients.values.any { it.video })
        if (want == capturing) { if (want && shot != fps) { motion.reset(); restartCam() }; return }
        capturing = want
        if (want) startCam() else stopCam()
        relight()
    }
    private fun startCam() {
        try {
            val en = Camera2Enumerator(this)
            val name = en.deviceNames.firstOrNull { en.isFrontFacing(it) == prefs.front } ?: en.deviceNames.firstOrNull() ?: return
            val cap = en.createCapturer(name, null) ?: return
            val h = SurfaceTextureHelper.create("pb-cam", Rtc.egl.eglBaseContext)
            cap.initialize(h, applicationContext, vSource.capturerObserver)
            shot = fps; when (level) { 0 -> cap.startCapture(640, 480, shot); 2 -> cap.startCapture(1920, 1080, shot); else -> cap.startCapture(1280, 720, shot) }
            capturer = cap; helper = h
        } catch (e: Exception) { stopCam() }
    }
    private fun stopCam() { try { capturer?.stopCapture() } catch (e: Exception) {}; try { capturer?.dispose() } catch (e: Exception) {}; try { helper?.dispose() } catch (e: Exception) {}; capturer = null; helper = null }
    private fun restartCam() { if (capturing) { stopCam(); startCam() }; relight() }
    /* opening or closing the camera switches the light off, so switch it on again */
    private val soothe = Soothe(); private var singing = false
    private val filer = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val fps get() = if (prefs.cool) 10 else if (level > 0 && !warm && clients.values.any { it.video }) 30 else 15
    private fun cool(v: Boolean) { prefs.cool = v; recorder.small = v; motion.reset(); restartCam(); tune(); recording() }
    private fun relight() { if (!light && (Light.at != null || Light.dark)) main.postDelayed({ Light.focus(capturer, fps, level > 0, Light.at) }, 1500); if (light) for (d in longArrayOf(600, 1500, 3000)) main.postDelayed({ if (light) Light.set(this, capturer, fps, true, level > 0) }, d) }
    private fun light(on: Boolean) { light = on && Light.has(this); lightEnd = SystemClock.elapsedRealtime() + 600_000; Light.set(this, capturer, fps, light, level > 0) }
    /* night light: the baby phone's own screen glows orange, and the camera on that side is used. Only after a parent switches it on. */
    @Volatile var glowing = false; private set
    fun glow(on: Boolean) { prefs.glow = on; if (!on) glows(false); onChange?.invoke()
        // the screen may be asleep: wake it once the page has been told
        if (on) main.postDelayed({ if (inst === this && prefs.glow && !glowing) try { @Suppress("DEPRECATION") getSystemService(android.os.PowerManager::class.java).newWakeLock(android.os.PowerManager.SCREEN_BRIGHT_WAKE_LOCK or android.os.PowerManager.ACQUIRE_CAUSES_WAKEUP, "probaby:glow").acquire(3000) } catch (e: Exception) {} }, 1500) }
    /* told by the page: the glow is really on the screen */
    fun glows(on: Boolean) { glowing = on
        if (on && !prefs.front) { prefs.glowBack = "z" + prefs.zone; flip() }
        else if (!on && !prefs.glow && prefs.glowBack.isNotEmpty()) { val z = prefs.glowBack.drop(1); prefs.glowBack = ""; if (prefs.front) { flip(); prefs.zone = z; applyZone() } } }
    fun flip() { Light.at = null; prefs.front = !prefs.front; prefs.zone = ""; applyZone(); motion.reset(); restartCam(); onChange?.invoke() }

    override fun onDestroy() {
        filer.shutdown()
        if (!up) { super.onDestroy(); return }
        inst = null; main.removeCallbacksAndMessages(null); Rtc.baby.onPcm = null
        try { server?.close() } catch (e: Exception) {}; announce?.stop(); if (online) here(meet); meet?.stop(); calls.toList().forEach { it.close() }
        clients.values.toList().forEach { it.link.close(); it.peer?.close() }; clients.clear()
        sound.play(0, 0); if (light) light(false)
        mic?.stop(); recorder.close(); stopCam(); hold.release(); awake.release()
        onChange?.invoke(); super.onDestroy()
    }
}

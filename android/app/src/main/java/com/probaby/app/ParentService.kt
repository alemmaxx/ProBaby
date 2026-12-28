package com.probaby.app

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import org.json.JSONObject
import org.webrtc.AudioTrack
import org.webrtc.VideoTrack
import java.net.InetSocketAddress
import java.net.Socket

/* Runs on the parent's phone: plays the baby's sound and rings when something needs attention */
class ParentService : Service() {
    companion object { @Volatile var inst: ParentService? = null; private const val LOST_MS = 12_000L; private const val LOST_DATA_MS = 45_000L; var farOnly = false; var restAfter = 600_000L; var plugged: Boolean? = null; private const val CRY_AGAIN_MS = 120_000L }
    enum class Alarm { CRY, LOST, STOPPED, MIC, BATTERY, MY_BATTERY, TEST }
    enum class Trouble { NONE, OFFLINE, NO_WIFI, OTHER_WIFI, BLOCKED, DATA, PRO, AWAY }
    private val main = Handler(Looper.getMainLooper())
    private lateinit var prefs: Prefs; private lateinit var awake: Awake; private lateinit var hold: Net.Hold
    @Volatile private var run = true; @Volatile private var link: Line? = null; private var peer: Peer? = null
    var on = false; private set                // picture and sound are flowing
    private var wasOn = false; private var downSince = SystemClock.elapsedRealtime()
    @Volatile var trouble = Trouble.NONE; private set
    var level = 0; private set; var babyBat = -1; private set; var babyCharging = false; private set; var micOk = true; private set
    var hd = 1; private set; var cool = false; private set; var heat = 0; private set; var sound = 0; private set; var light = 0; private set; var log: org.json.JSONArray? = null; private set; var watch: org.json.JSONArray? = null; private set
    /* sending quality as measured by the baby phone, its newest recording, recording by hand */
    /* the video is being watched on a line that is too narrow, now or in the last minute: nothing else may use that line */
    @Volatile private var weakAt = -100_000L; val tight get() = watching && android.os.SystemClock.elapsedRealtime() - weakAt < 60_000
    var vh = 0; private set; var vf = 0; private set; var vw = ""; private set; @Volatile var newest = ""; private set; var recNow = false; private set
    private var copier: Copier? = null
    fun recNow(v: Boolean) { recNow = v; tell(JSONObject().put("t", "recnow").put("on", v)) }
    var song = ""; private set; var soothe = false; private set; var soothing = false; private set; var luma = 128; private set
    private var pcNow: org.webrtc.PeerConnection? = null; private var voice: org.webrtc.AudioTrack? = null; var talking = false; private set
    var recMode = 0; private set; var recGb = 5; private set; var recState = "OFF"; private set; var moving = false; private set; var zone = ""; private set; var babyVersion = 0; private set; private var named: Line? = null
    private val tries = Tries(); private var watcher: Watcher? = null
    val video = Tap(); private var audio: AudioTrack? = null
    var alarm: Alarm? = null; private set
    private val quietUntil = HashMap<String, Long>(); private var who = ""
    private var player: MediaPlayer? = null
    var watching = false; set(v) { field = v; tell(JSONObject().put("t", "video").put("on", v)) }
    var onChange: (() -> Unit)? = null

    override fun onBind(i: Intent?): IBinder? = null
    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this); Lang.en = prefs.en; Notes.channels(this)
        val n = Notes.running(this, ParentActivity::class.java, t("Mendengar bayi", "Listening to baby"))
        try { if (Build.VERSION.SDK_INT >= 29) startForeground(Notes.ON, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) else startForeground(Notes.ON, n) } catch (e: Exception) {}
        awake = Awake(this); Rtc.init(this); inst = this
        hold = Net.Hold(this) { retry(); main.removeCallbacks(moved); main.postDelayed(moved, 1500) }
        Thread({ loop() }, "pb-parent").apply { isDaemon = true; start() }
        androidx.core.content.ContextCompat.registerReceiver(this, look, android.content.IntentFilter(LOOK), androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        copier = Copier(this, prefs); main.post(tick); if (prefs.together) together(true)
    }
    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        if (i == null) wasOn = true          // Android restarted us in the night: a failed connection must ring
        if (i?.action == "ok") ok()
        return START_STICKY
    }

    /* keeps trying for as long as the parent wants to listen */
    private fun loop() {
        while (run) {
            val p = prefs.pair ?: break; cur = p.id
            val ip = Net.wifiIp()
            val sock = if (ip == null) null else lan(p)
            if (sock != null) {
                trouble = Trouble.NONE; tries.clear(); farTrouble = Trouble.NONE
                val end = java.util.concurrent.CountDownLatch(1)
                val l = Link(sock, false, Wire.unb64(p.key), { l, _ -> main.post { opened(l) } }, { l, j -> main.post { msg(l, j) } }, { l -> main.post { ended(l) }; end.countDown() })
                link = l; if (!run) l.close(); l.start(); end.await()
            } else if (run) {
                val pro = Pro.ok(this)
                trouble = if (prefs.data && pro) farTrouble else if (prefs.data) Trouble.PRO else if (ip == null) Trouble.NO_WIFI else if (ip.substringBeforeLast('.') == p.ip.substringBeforeLast('.')) Trouble.BLOCKED else Trouble.OTHER_WIFI
                if (prefs.data && pro && Meet.ready(this) && tries.due) { hold.away(true); try { far(p) } finally { hold.away(false) } }
            }
            if (run) tries.nap()
        }
    }
    @Volatile private var farTrouble = Trouble.NONE
    /* at home: the last known address, then by name */
    private fun lan(p: Pair): Socket? {
        if (farOnly) return null
        if (p.ip != Net.NONE) dial(p.ip, p.port)?.let { return it }
        if (!run) return null
        val (h, pt) = Net.find(this, p.id) ?: return null; val s = dial(h, pt) ?: return null
        if ((h != p.ip || pt != p.port) && prefs.pair?.id == p.id) prefs.pair = p.copy(ip = h, port = pt)
        return s
    }
    /* over the internet, until it breaks or the home WiFi is back */
    private fun far(p: Pair) {
        val end = java.util.concurrent.CountDownLatch(1); val meet = Meet(this, p.key); var up = false; var reply = false; var sent = false
        main.post {
            if (!run) { end.countDown(); return@post }
            val f = Far(Rtc.parent, { tr -> track(tr) }, { f -> up = true; meet.stop(); trouble = Trouble.NONE; farTrouble = Trouble.NONE; if (!Pro.paid(this)) Pro.startTrial(this); if (link === f) { hello(); live() } }, { f, j -> msg(f, j) }, { f -> ended(f); end.countDown() })
            link = f; pcNow = f.pc; val id = Wire.random(12)
            android.util.Log.i("pbfar", "parent: try ${tries.fails + 1}")
            f.offer { sdp -> android.util.Log.i("pbfar", "parent: note left"); meet.ask(id, sdp, { sent = true; android.util.Log.i("pbfar", "parent: note arrived") }) { a -> if (!reply) android.util.Log.i("pbfar", "parent: reply"); reply = true; f.accept(a) } }
            main.postDelayed({ if (!reply && !up) f.close() }, 25_000)      // nobody answered: do not wait for the full time
        }
        while (!end.await(10, java.util.concurrent.TimeUnit.SECONDS)) {
            if (!run) break
            if (Net.wifiIp() != null) lan(p)?.let { s -> try { s.close() } catch (e: Exception) {}; link?.close() }
        }
        main.post { meet.stop() }
        // three quick tries, then each failure waits longer (15 s up to 15 min): saves battery, data and cost
        if (up) tries.clear() else if (run) { farTrouble = if (reply) Trouble.DATA else if (sent) Trouble.AWAY else Trouble.OFFLINE; trouble = farTrouble; tries.failed() }
    }
    private fun dial(ip: String, port: Int): Socket? { val s = Socket(); Net.pin(s); return try { s.connect(InetSocketAddress(ip, port), 3000); s } catch (e: Exception) { try { s.close() } catch (x: Exception) {}; null } }

    private fun opened(l: Link) {
        if (l.closed || !run) return
        peer?.close(); audio = null
        peer = Peer(Rtc.parent, l, { tr ->
            track(tr)
        }, { ok -> if (ok) live() else l.close() })
        pcNow = peer?.pc; hello()
    }
    private fun track(tr: org.webrtc.MediaStreamTrack) { if (tr is VideoTrack) tr.addSink(video); if (tr is AudioTrack) { audio = tr; applySound() } }
    private fun hello() {
        if (isFar) watching = false        // on data the video starts only when asked for
        tell(JSONObject().put("t", "sens").put("v", prefs.sens)); tell(JSONObject().put("t", "video").put("on", watching))
        if (prefs.data) tell(JSONObject().put("t", "data").put("on", true))
    }
    fun retry() { farTrouble = Trouble.NONE; tries.wake(); sides.forEach { it.retry() } }
    /* the baby phone is away: listen on one quiet line for its return */
    private fun line() { val p = prefs.pair; val want = run && !on && tries.fails > 0 && p != null && prefs.data && Meet.ready(this) && Pro.ok(this)
        if (want && watcher == null) watcher = Watcher(this, prefs, p!!) { android.util.Log.i("pbfar", "parent: baby phone is back"); farTrouble = Trouble.NONE; tries.wake() } else if (!want) { watcher?.stop(); watcher = null } }
    /* Away for more than 10 minutes and this phone runs on battery: let it sleep, and look every 10 minutes. On the charger it stays awake. */
    var resting = false; private set; private var upUntil = 0L
    private val LOOK = "com.probaby.app.LOOK"
    private val look = object : android.content.BroadcastReceiver() { override fun onReceive(c: android.content.Context, i: Intent) { if (!run || !resting) return
        upUntil = SystemClock.elapsedRealtime() + 40_000; awake.hold(true); tries.once(); sides.forEach { it.once() }; lookLater() } }
    private fun lookLater() { try { getSystemService(android.app.AlarmManager::class.java).setAndAllowWhileIdle(android.app.AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + 600_000, lookAt()) } catch (e: Exception) { resting = false; awake.hold(true) } }
    private fun lookAt() = android.app.PendingIntent.getBroadcast(this, 7, Intent(LOOK).setPackage(packageName), android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE)
    private fun rest() {
        val v = !on && alarm == null && tries.away > restAfter && sides.none { it.on || it.away < restAfter } && !(plugged ?: battery(this).second)
        if (v && !resting) { resting = true; lookLater(); if (!resting) return }
        if (!v && resting) { resting = false; getSystemService(android.app.AlarmManager::class.java).cancel(lookAt()) }
        awake.hold(!resting || SystemClock.elapsedRealtime() < upUntil)
    }
    /* swiped away: go on only while there is a baby phone to listen to. A lost line still counts until the parent has pressed OK. */
    private var seenLost = false
    override fun onTaskRemoved(i: Intent?) { if (!on && alarm == null && (!wasOn || seenLost)) stopSelf() }
    val busy get() = on || wasOn || alarm != null
    fun halt() { sides.forEach { it.close(true) }; sides = emptyList(); tell(JSONObject().put("t", "bye")); main.postDelayed({ stopSelf() }, 500) }
    /* disconnect and switch the baby phone's camera off too */
    private var leaving = false
    fun babyOff() { leaving = true; sides.forEach { it.close(true) }; sides = emptyList(); tell(JSONObject().put("t", "off")); main.postDelayed({ stopSelf() }, 700) }
    fun hangUp() { link?.close() }
    val isFar get() = link is Far
    /* our own floating window */
    var box: FloatBox? = null; private set
    fun float(shape: Float, lift: Float): Boolean { unfloat(); box = try { FloatBox(this, shape, lift) } catch (e: Exception) { null }; return box != null }
    fun unfloat() { val b = box ?: return; box = null; b.close(); watching = false }
    private fun live() { on = true; wasOn = true; looked = null; look(); line(); rest(); mark(); told = null; for (a in arrayOf(Alarm.LOST, Alarm.STOPPED)) Notes.hide(this, Notes.noticeId(a, "")); seenLost = false; quietUntil.remove(Alarm.LOST.name); status() }
    fun data(v: Boolean) { prefs.data = v; tell(JSONObject().put("t", "data").put("on", v)); if (!v && isFar) main.postDelayed({ if (isFar) link?.close() }, 500); onChange?.invoke() }
    private fun ended(l: Line) {
        if (link !== l) return
        link = null; talking = false; locked = false; speaking = false; Rtc.parent.onPcm = null; pcNow = null; peer?.close(); peer = null; audio = null; level = 0
        if (on) { downSince = SystemClock.elapsedRealtime(); tries.wake(); mark() }
        on = false; status()
    }
    private fun msg(l: Line, j: JSONObject) {
        if (leaving || link !== l || peer?.take(j) == true) return
        if (j.optString("t") == "bye") { mark(); tries.wake(); on = false; wasOn = false; ring(Alarm.STOPPED); status(); return }
        if (j.optString("t") == "log") { log = j.optJSONArray("a"); watch = j.optJSONArray("w"); return }
        if (j.optString("t") in FILE) { onFile?.invoke(j); return }
        if (j.optString("t") != "st") return
        cool = j.optBoolean("cl"); hd = j.optInt("hd", 1); heat = j.optInt("tp"); sound = j.optInt("sn"); if (sound == 5) song = j.optString("sm"); light = j.optInt("lt", -1)
        vh = j.optInt("vh"); vf = j.optInt("vf"); vw = j.optString("vw"); if (watching && vw == "bandwidth" && vh in 1..400) weakAt = android.os.SystemClock.elapsedRealtime(); newest = j.optString("rn"); recNow = j.optBoolean("rx"); soothe = j.optBoolean("so"); soothing = j.optBoolean("sg"); luma = j.optInt("lu", 128); back = j.optInt("bk"); glow = j.optInt("gl", -1); babyRisk = j.optBoolean("bg"); level = j.optInt("lv"); babyBat = j.optInt("bat", -1); babyCharging = j.optBoolean("ch"); micOk = j.optBoolean("mic", true)
        babyFree = j.optBoolean("fr"); babyVersion = j.optInt("v"); if (named != l) { named = l; prefs.pair?.let { prefs.name(it.id, j.optString("nm"), false) } }; recMode = j.optInt("rm"); recGb = j.optInt("gb", 5); recState = j.optString("rs", "OFF"); moving = j.optBoolean("mv"); zone = j.optString("z")
        if (j.optBoolean("cry") && !prefs.quiet) ring(Alarm.CRY)
        if (!micOk) ring(Alarm.MIC)
        gauge()
        if (babyBat in 0..20 && !babyCharging) ring(Alarm.BATTERY)
        onChange?.invoke()
    }

    /* how long the baby phone's battery will last, measured here from what it already tells us */
    private var fuel: Fuel? = null; private var fuelAt = 0L; var hoursLeft = -1; private set
    private fun gauge() { val id = cur; if (id == "" || babyBat < 0) return; val e = SystemClock.elapsedRealtime(); if (fuel != null && e - fuelAt < 5_000) return; fuelAt = e
        val f = fuel ?: Fuel(prefs.fuel(id)).also { fuel = it }; val now = System.currentTimeMillis()
        if (f.add(now, babyBat, babyCharging)) prefs.fuel(id, f.save()); hoursLeft = if (babyCharging) -1 else f.hours(now, babyBat) }
    @Volatile private var cur = ""       // the saved choice may already be another camera
    private fun mark() = prefs.last(cur, System.currentTimeMillis())
    /* the page is open: the baby phone then reports 3 times a second, otherwise once in 2 seconds */
    var eyes = false; set(v) { if (field != v) { field = v; look() } }
    private var looked: Boolean? = null
    private fun look() { val v = eyes || watching || box != null || talking; if (on && looked != v) { looked = v; tell(JSONObject().put("t", "look").put("on", v)) } }
    /* both phones on a WiFi that costs nothing: no time limit for the video */
    private var babyFree = false; private var myFree = false; val free get() = babyFree && myFree
    private val moved = Runnable { if (!isFar) Meet.fresh() }
    private var beats = 0
    private val tick = object : Runnable { override fun run() {
        if (!run) return
        if (++beats % 2 == 0) { tell(JSONObject().put("t", "ping")); sides.forEach { it.beat() } }
        if (!on && wasOn && SystemClock.elapsedRealtime() - downSince > (if (prefs.data && Pro.ok(this@ParentService) && Net.wifiIp() == null) LOST_DATA_MS else LOST_MS)) ring(Alarm.LOST)
        look(); if (beats % 5 == 1) myFree = Net.free(this@ParentService)
        if (beats % 2 == 0) line(); if (beats % 5 == 0) rest(); if (on && beats % 60 == 0) mark()
        if (beats % 30 == 0) { val (b, c) = battery(this@ParentService); if (b <= 15 && !c) ring(Alarm.MY_BATTERY) }
        if (speaking && ++keep % 20 == 0) tell(JSONObject().put("t", "talk").put("on", true))   // long talks: the baby phone gives up after 60 s of silence
        onChange?.invoke(); main.postDelayed(this, 1000)
    } }
    private fun tell(j: JSONObject) { link?.send(j) }

    /* ---- commands from the screen ---- */
    /* recordings over mobile data travel on the same line */
    var onFile: ((JSONObject) -> Unit)? = null; private val FILE = setOf("list", "chunk", "thumb", "gone")
    fun file(j: JSONObject) = tell(j)
    fun soothe(v: Boolean) { soothe = v; tell(JSONObject().put("t", "soothe").put("on", v)) }
    /* night light on the baby phone: 0 off, 1 on, 2 wanted but its page is not open, -1 old version */
    var babyRisk = false; private set       // the baby phone may close the app
    var glow = -1; private set; var back = 0; private set
    fun glow(v: Boolean) { glow = if (v) 1 else 0; tell(JSONObject().put("t", "glow").put("on", v)) }
    fun flip() = tell(JSONObject().put("t", "flip"))
    fun focus(x: Float, y: Float) = tell(JSONObject().put("t", "focus").put("x", x.toDouble()).put("y", y.toDouble()))
    fun autoFocus() = tell(JSONObject().put("t", "focus"))
    fun quiet(v: Boolean) { prefs.quiet = v; if (v && alarm == Alarm.CRY) ok(); status() }
    fun sens(v: Int) { prefs.sens = v; tell(JSONObject().put("t", "sens").put("v", v)) }
    /* Hold: talks while the button is down. Tap: stays on, hands-free. While the parent speaks the baby's room is muted,
       in every pause it is heard again. The two never run together, so nothing echoes. */
    private var keep = 0
    private val gate = VoiceTools.Gate(); var speaking = false; private set; var locked = false; private set
    fun talk(v: Boolean) {
        if (v == talking || (v && !on)) return
        val s = pcNow?.let { Rtc.talkSender(it) }; if (v && s == null) return
        talking = v; locked = false; Rtc.parent.onPcm = null
        if (v) { val t = voice ?: Rtc.voice().also { voice = it }; try { s?.setTrack(t, false) } catch (e: Exception) {}; speak(true) }
        else { speak(false); try { s?.setTrack(null, false) } catch (e: Exception) {} }
        onChange?.invoke()
    }
    fun lock() {
        if (!talking) talk(true); if (!talking) return
        locked = true; gate.reset(); speak(false); Rtc.parent.onPcm = { a, n, r, c -> hear(a, n, r, c) }; onChange?.invoke()
    }
    fun hear(a: ShortArray, n: Int, r: Int, c: Int) { gate.setBabyLoud(prefs.sound && level > 45); if (gate.feed(a, n, r, c)) { val v = gate.isSpeaking; main.post { if (locked) speak(v) } } }
    private fun speak(v: Boolean) {
        try { voice?.setEnabled(v) } catch (e: Exception) {}
        if (v == speaking) return
        speaking = v; tell(JSONObject().put("t", "talk").put("on", v))
        if (v) applySound() else main.postDelayed({ if (!speaking) applySound() }, 500); onChange?.invoke()
    }
    fun hd(v: Int) { hd = v; tell(JSONObject().put("t", "hd").put("v", v)) }
    fun cool(v: Boolean) { cool = v; tell(JSONObject().put("t", "cool").put("on", v)) }
    fun light(v: Boolean) { light = if (v) 1 else 0; tell(JSONObject().put("t", "light").put("on", v)) }
    fun play(n: String) { sound = 5; song = n; tell(JSONObject().put("t", "sound").put("k", 5).put("n", n).put("v", prefs.sndVol).put("m", prefs.sndMin)) }
    fun sleep(k: Int) { if (k == 5) { play(song); return }; sound = k; tell(JSONObject().put("t", "sound").put("k", k).put("v", prefs.sndVol).put("m", prefs.sndMin)) }
    fun askLog() { tell(JSONObject().put("t", "log")) }
    fun rec(m: Int, gb: Int) { recMode = m; recGb = gb; tell(JSONObject().put("t", "rec").put("m", m).put("gb", gb)) }
    fun area(z: String) { zone = z; tell(JSONObject().put("t", "zone").put("z", z)) }
    fun sound(v: Boolean) { prefs.sound = v; applySound(); onChange?.invoke() }
    private fun applySound() { try { audio?.setEnabled(true); audio?.setVolume(if (prefs.sound && alarm == null && !speaking) (if (locked) 0.6 else 1.0) else 0.0) } catch (e: Exception) {} }

    /* ---- alarm ---- */
    /* more baby phones next to the main one */
    var sides: List<Side> = emptyList(); private set
    val mainName get() = prefs.pair?.let { p -> prefs.cams().firstOrNull { it.pair.id == p.id }?.name } ?: ""
    fun together(v: Boolean) {
        prefs.together = v; val me = prefs.pair?.id
        if (!v) { sides.forEach { it.close(true) }; sides = emptyList() }
        else if (sides.isEmpty()) sides = prefs.cams().filter { it.pair.id != me }.take(3).map { Side(this, prefs, it.pair) }
        onChange?.invoke()
    }
    fun sideBack(x: Side) { quietUntil.remove(Alarm.LOST.name + x.name); for (a in arrayOf(Alarm.LOST, Alarm.STOPPED)) Notes.hide(this, Notes.noticeId(a, x.name)) }

    /* the last notice about the main baby phone; cleared when it is back */
    var told: Alarm? = null; private set
    /* the parent has seen on the screen that the line is lost */
    fun seen() { if (!on && told == Alarm.LOST) seenLost = true }
    /* from: the name of another baby phone, empty for the main one */
    fun ring(a: Alarm, from: String = "") {
        val now = SystemClock.elapsedRealtime()
        val cur = alarm
        // only a crying baby rings; everything else is told once with an ordinary notification
        if (a != Alarm.CRY && a != Alarm.TEST) {
            if (now < (quietUntil[a.name + from] ?: 0L)) return
            quietUntil[a.name + from] = when (a) { Alarm.LOST -> Long.MAX_VALUE; Alarm.STOPPED -> 0L; else -> now + 1_800_000L }
            if (from.isEmpty()) told = a; Notes.show(this, Notes.noticeId(a, from), Notes.notice(this, named(a, from))); onChange?.invoke(); return
        }
        if (cur == a || now < (quietUntil[a.name + from] ?: 0L)) return
        if (cur != null && a.ordinal > cur.ordinal) return      // the more serious one stays
        if (talking) talk(false)
        alarm = a; who = from; applySound(); Notes.show(this, Notes.ALERT, Notes.alert(this, alarmText(a)))
        if (player == null) {
            val am = getSystemService(AudioManager::class.java); val max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            try { if (am.getStreamVolume(AudioManager.STREAM_ALARM) < max * 0.6) am.setStreamVolume(AudioManager.STREAM_ALARM, (max * 0.7).toInt(), 0) } catch (e: Exception) {}
            val at = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
            for (type in intArrayOf(RingtoneManager.TYPE_ALARM, RingtoneManager.TYPE_RINGTONE, RingtoneManager.TYPE_NOTIFICATION)) {
                val u = RingtoneManager.getActualDefaultRingtoneUri(this, type) ?: RingtoneManager.getDefaultUri(type) ?: continue
                val m = MediaPlayer()
                try { m.setAudioAttributes(at); m.setDataSource(this, u); m.isLooping = true; m.prepare(); m.start(); player = m; break } catch (e: Exception) { m.release() }
            }
            @Suppress("DEPRECATION")
            try { getSystemService(Vibrator::class.java).vibrate(VibrationEffect.createWaveform(longArrayOf(0, 600, 400), 0), at) } catch (e: Exception) {}
        }
        onChange?.invoke()
    }
    fun ok() {
        val a = alarm ?: return
        quietUntil[a.name + who] = SystemClock.elapsedRealtime() + if (a == Alarm.CRY) CRY_AGAIN_MS else 0
        alarm = null; who = ""; applySound(); Notes.hide(this, Notes.ALERT)
        try { player?.stop() } catch (e: Exception) {}; player?.release(); player = null
        try { @Suppress("DEPRECATION") getSystemService(Vibrator::class.java).cancel() } catch (e: Exception) {}
        onChange?.invoke()
    }
    fun alarmText(a: Alarm) = named(a, who)
    private fun named(a: Alarm, from: String) = what(a) + (if (sides.isEmpty() || a == Alarm.TEST || a == Alarm.MY_BATTERY) "" else "\n" + from.ifEmpty { mainName })
    private fun what(a: Alarm) = when (a) {
        Alarm.CRY -> t("Bayi menangis", "Baby is crying"); Alarm.LOST -> t("Sambungan terputus", "Connection lost")
        Alarm.STOPPED -> t("Telefon bayi ditutup", "Baby phone was stopped")
        Alarm.MIC -> t("Mikrofon bayi rosak?", "Baby mic problem"); Alarm.BATTERY -> t("Bateri telefon bayi lemah", "Baby phone battery low")
        Alarm.MY_BATTERY -> t("Bateri telefon ini lemah", "This phone's battery is low"); Alarm.TEST -> t("Ujian penggera", "Alarm test")
    }
    /* the running note is never posted again: once swiped away it stays away */
    private fun status() { onChange?.invoke() }

    override fun onDestroy() {
        if (on) mark(); run = false; watcher?.stop(); watcher = null; tries.once(); try { unregisterReceiver(look) } catch (e: Exception) {}; getSystemService(android.app.AlarmManager::class.java).cancel(lookAt()); copier?.close(); box?.close(); box = null; inst = null; main.removeCallbacksAndMessages(null); ok()
        sides.forEach { it.close(false) }; link?.close(); peer?.close(); hold.release(); awake.release(); Notes.hide(this, Notes.ALERT)
        onChange?.invoke(); super.onDestroy()
    }
}

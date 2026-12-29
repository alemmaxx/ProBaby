package com.probaby.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Handler
import android.util.Range
import android.view.Surface
import android.view.View
import org.json.JSONArray
import org.webrtc.CameraVideoCapturer
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/* Sleep sounds in the baby's room; comes in slowly and fades away at the end */
class SoundPlayer(private val c: Context, private val done: () -> Unit) {
    @Volatile var kind = 0; private set
    @Volatile var vol = 1; @Volatile private var until = Long.MAX_VALUE; private var gen = 0
    /* a song file added by the parent, over and over */
    @Volatile var song = ""; private set
    @Synchronized fun play(f: java.io.File, minutes: Int) {
        until = if (minutes <= 0) Long.MAX_VALUE else android.os.SystemClock.elapsedRealtime() + minutes * 60_000L
        if (kind == 5 && song == f.name) return
        kind = 5; song = f.name; val my = ++gen; audible(c)
        Thread({
            val m = android.media.MediaPlayer()
            try {
                m.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                m.setDataSource(f.path); m.isLooping = true; m.prepare(); m.setVolume(0f, 0f); m.start(); var g = 0f
                while (gen == my) { val left = until - android.os.SystemClock.elapsedRealtime(); if (left <= 0) break
                    val want = floatArrayOf(0.08f, 0.22f, 0.6f)[vol.coerceIn(0, 2)] * minOf(1f, left / 30_000f); g += (want - g).coerceIn(-0.04f, 0.015f); m.setVolume(g, g); Thread.sleep(150) }
            } catch (e: Exception) {} finally { try { m.release() } catch (e: Exception) {}; finish(my) }
        }, "pb-song").start()
    }
    @Synchronized fun play(k: Int, minutes: Int) {
        until = if (minutes <= 0) Long.MAX_VALUE else android.os.SystemClock.elapsedRealtime() + minutes * 60_000L
        if (k == kind) return
        kind = k; val my = ++gen; if (k == 0) return
        audible(c)
        Thread({
            val r = SleepSound.RATE; val size = maxOf(AudioTrack.getMinBufferSize(r, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT), r)
            val t = try { AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(r).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build()).setBufferSizeInBytes(size).build() } catch (e: Exception) { finish(my); return@Thread }
            try {
                val s = SleepSound(k); val b = ShortArray(r / 10); var g = 0f; t.setVolume(0f); t.play()
                while (gen == my) {
                    val left = until - android.os.SystemClock.elapsedRealtime(); if (left <= 0) break
                    val want = floatArrayOf(0.12f, 0.3f, 0.7f)[vol.coerceIn(0, 2)] * minOf(1f, left / 30_000f)
                    g += (want - g).coerceIn(-0.02f, if (k == 4) 0.01f else 0.004f); t.setVolume(g); s.fill(b, b.size); if (t.write(b, 0, b.size) < 0) break
                }
                t.pause(); t.flush()
            } catch (e: Exception) {} finally { t.release(); finish(my) }
        }, "pb-sleep").start()
    }
    @Synchronized private fun finish(my: Int) { if (gen == my && kind != 0) { kind = 0; done() } }
    companion object {
        /* a phone on silent media volume would play nothing */
        fun audible(c: Context) { val a = c.getSystemService(AudioManager::class.java); val m = a.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            try { if (a.getStreamVolume(AudioManager.STREAM_MUSIC) < m * 0.5) a.setStreamVolume(AudioManager.STREAM_MUSIC, (m * 0.6).toInt(), 0) } catch (e: Exception) {} }
        fun name(k: Int) = when (k) { 1 -> t("Bunyi putih", "White noise"); 2 -> t("Hujan", "Rain"); 3 -> t("Degup jantung", "Heartbeat"); 4 -> t("Lagu tidur", "Lullaby"); else -> t("Tutup", "Off") }
    }
}

/* Flash and tap-to-focus. While the camera is running both belong to the camera session,
   otherwise the phone's own torch switch is used. (Focus as in ProMultiCam.) */
object Light {
    /* the chosen point, 0..1 of the upright picture; null = automatic */
    @Volatile var at: FloatArray? = null; @Volatile var focused = 0; @Volatile private var lit = false; @Volatile var dark = false; private set
    /* a dark room: let the camera collect light for longer */
    fun dark(v: Boolean, cap: CameraVideoCapturer?, fps: Int, wide: Boolean) { dark = v; cap?.let { session(it, fps, wide, false, false) } }
    fun has(c: Context) = c.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_CAMERA_FLASH)
    fun set(c: Context, cap: CameraVideoCapturer?, fps: Int, on: Boolean, wide: Boolean) {
        lit = on; if (cap != null && session(cap, fps, wide, false, true) != null) return
        try { val m = c.getSystemService(CameraManager::class.java); val id = m.cameraIdList.firstOrNull { m.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true } ?: return; m.setTorchMode(id, on) } catch (e: Exception) {}
    }
    /* sharp and well lit at that point; after 3 seconds it keeps following that spot by itself */
    fun focus(cap: CameraVideoCapturer?, fps: Int, wide: Boolean, p: FloatArray?): Boolean {
        at = p; cap ?: return false
        val h = session(cap, fps, wide, p != null, false) ?: return false
        if (p != null) h.postDelayed({ if (at === p) session(cap, fps, wide, false, false) }, 3000)
        return true
    }
    private fun <T> field(o: Any, type: Class<T>): T? { for (f in o.javaClass.declaredFields) try { f.isAccessible = true; val v = f.get(o); if (type.isInstance(v)) return type.cast(v) } catch (e: Exception) {}; return null }
    private fun session(cap: Any, fps: Int, wide: Boolean, now: Boolean, torch: Boolean): Handler? {
        var k: Class<*>? = cap.javaClass; var s: Any? = null
        while (k != null && k != Any::class.java && s == null) { for (f in k.declaredFields) try { f.isAccessible = true; val v = f.get(cap); if (v != null && v.javaClass.simpleName == "Camera2Session") s = v } catch (e: Exception) {}; k = k.superclass }
        s ?: return null
        val dev = field(s, CameraDevice::class.java) ?: return null; val cs = field(s, CameraCaptureSession::class.java) ?: return null; val sf = field(s, Surface::class.java) ?: return null
        val h = field(s, Handler::class.java) ?: return null; val ch = field(s, CameraCharacteristics::class.java) ?: return null
        val flash = ch.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true; val p = at
        if (torch && !flash) return null
        h.post { try {
            val rb = dev.createCaptureRequest(CameraDevice.TEMPLATE_RECORD); rb.addTarget(sf)
            @Suppress("UNCHECKED_CAST")
            ch.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)?.minByOrNull { if (dark) it.lower * 10 + Math.abs(it.upper - 15) else Math.abs(it.upper - fps) * 10 + it.lower }?.let { rb.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, it as Range<Int>) }
            rb.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO); rb.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_ON)
            if (ch.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_ANTIBANDING_MODES)?.contains(CameraMetadata.CONTROL_AE_ANTIBANDING_MODE_AUTO) == true) rb.set(CaptureRequest.CONTROL_AE_ANTIBANDING_MODE, CameraMetadata.CONTROL_AE_ANTIBANDING_MODE_AUTO)
            if (dark) ch.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)?.let { q -> val st = ch.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)?.toFloat() ?: 0.33f; rb.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, Math.round(1.5f / maxOf(0.05f, st)).coerceIn(q.lower, q.upper)) }
            val af = ch.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES) ?: intArrayOf()
            if (af.contains(CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO)) rb.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
            if (flash) rb.set(CaptureRequest.FLASH_MODE, if (lit) CameraMetadata.FLASH_MODE_TORCH else CameraMetadata.FLASH_MODE_OFF)
            if (p != null) {
                val a = ch.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: android.graphics.Rect(0, 0, 4000, 3000)
                val (sx, sy) = spot(p[0], p[1], ch.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90, a.width() / a.height().toFloat(), if (wide) 16f / 9 else 4f / 3)
                val half = (minOf(a.width(), a.height()) * 0.09f).toInt(); val cx = (a.left + sx * a.width()).toInt(); val cy = (a.top + sy * a.height()).toInt()
                val m = arrayOf(android.hardware.camera2.params.MeteringRectangle(android.graphics.Rect((cx - half).coerceIn(a.left, a.right - 2), (cy - half).coerceIn(a.top, a.bottom - 2), (cx + half).coerceIn(a.left + 1, a.right - 1), (cy + half).coerceIn(a.top + 1, a.bottom - 1)), android.hardware.camera2.params.MeteringRectangle.METERING_WEIGHT_MAX - 1))
                if ((ch.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE) ?: 0) > 0) rb.set(CaptureRequest.CONTROL_AE_REGIONS, m)
                if ((ch.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF) ?: 0) > 0) { rb.set(CaptureRequest.CONTROL_AF_REGIONS, m)
                    if (now && af.contains(CameraMetadata.CONTROL_AF_MODE_AUTO)) { rb.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_AUTO)
                        rb.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_CANCEL); cs.capture(rb.build(), null, h)
                        rb.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_IDLE); cs.setRepeatingRequest(rb.build(), null, h)
                        rb.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_START); cs.capture(rb.build(), null, h); focused++; return@post } }
            }
            cs.setRepeatingRequest(rb.build(), null, h); if (now) focused++
        } catch (e: Exception) {} }
        return h
    }
    /* upright picture -> camera sensor; the video may be a cut-out of the full sensor picture */
    fun spot(u: Float, v: Float, turn: Int, sensor: Float, video: Float): kotlin.Pair<Float, Float> {
        val (x, y) = when (turn) { 90 -> v to 1 - u; 270 -> 1 - v to u; 180 -> 1 - u to 1 - v; else -> u to v }
        return if (video > sensor) x to 0.5f + (y - 0.5f) * sensor / video else 0.5f + (x - 0.5f) * video / sensor to y
    }
}

/* When the baby cried: start (seconds since 1970) and length in seconds, kept for 14 days on the baby phone */
class CryLog(c: Context) {
    private val f = File(c.filesDir, "cry.json"); private val l = ArrayList<LongArray>(); private var open = false
    init { try { val a = JSONArray(f.readText()); for (i in 0 until a.length()) a.getJSONArray(i).let { l.add(longArrayOf(it.getLong(0), it.getLong(1))) } } catch (e: Exception) {} }
    /* called 3 times a second; pauses under 2 minutes belong to the same cry */
    fun tick(crying: Boolean, now: Long = System.currentTimeMillis() / 1000) {
        val e = l.lastOrNull()
        if (crying) {
            if (e != null && now >= e[0] && now - (e[0] + e[1]) < 120) { if (now - e[0] != e[1]) e[1] = now - e[0] } else l.add(longArrayOf(now - 2, 2))
            open = true
        } else if (open) { open = false; save(now) }
    }
    private fun save(now: Long) { l.removeAll { it[0] < now - 14 * 86400 || it[0] > now + 86400 }; while (l.size > 400) l.removeAt(0); val s = json().toString(); Thread { synchronized(f) { try { f.writeText(s) } catch (e: Exception) {} } }.start() }
    /* when the camera was on, so the report knows what it can tell about */
    private val f2 = File(c.filesDir, "watch.json"); private val w = ArrayList<LongArray>(); private var saved = 0L
    init { try { val a = JSONArray(f2.readText()); for (i in 0 until a.length()) a.getJSONArray(i).let { w.add(longArrayOf(it.getLong(0), it.getLong(1), it.optLong(2))) } } catch (e: Exception) {} }
    /* why it was not on before the next stretch: 1 phone off, 2 app closed by the phone, 3 app put to sleep by the phone, 4 Stop was pressed */
    var next = 0
    fun alive(now: Long = System.currentTimeMillis() / 1000) {
        val e = w.lastOrNull(); if (e != null && now >= e[0] && now - (e[0] + e[1]) < 180) e[1] = now - e[0] else w.add(longArrayOf(now, 0, if (e == null) 0 else next.toLong())); next = 3
        if (now - saved > 120 || now < saved) { saved = now; w.removeAll { it[0] < now - 14 * 86400 || it[0] > now + 86400 }; while (w.size > 300) w.removeAt(0); val s = watched().toString(); Thread { synchronized(f2) { try { f2.writeText(s) } catch (e: Exception) {} } }.start() }
    }
    fun watched() = JSONArray().apply { w.forEach { put(JSONArray().put(it[0]).put(it[1]).put(it[2])) } }
    fun json() = JSONArray().apply { l.takeLast(400).forEach { put(JSONArray().put(it[0]).put(it[1])) } }
}

/* one day as a strip, midnight to midnight */
class DayStrip(c: Context, private val marks: List<LongArray>, private val from: Long) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(g: Canvas) {
        val h = height.toFloat(); val r = h / 2; p.color = C.NIGHT; g.drawRoundRect(0f, 0f, width.toFloat(), h, r, r, p)
        p.color = C.CARD2; for (q in 1..3) g.drawRect(width * q / 4f - 1, 0f, width * q / 4f + 1, h, p)
        p.color = C.LAMP; marks.forEach { val x = width * (it[0] - from) / 86400f; g.drawRoundRect(x, 0f, maxOf(x + context.dp(4), width * (it[0] + it[1] - from) / 86400f), h, 6f, 6f, p) }
    }
}
class LogActivity : androidx.appcompat.app.AppCompatActivity() {
    private lateinit var list: android.widget.LinearLayout; private var drawn = ""
    override fun onCreate(b: android.os.Bundle?) {
        super.onCreate(b); Lang.en = Prefs(this).en
        list = col(); setContentView(col().apply { setPadding(dp(18), dp(16), dp(18), 0)
            addView(titleBar(t("Laporan", "Report")), lp(FILL, WRAP, b = dp(12))); addView(android.widget.ScrollView(context).apply { addView(list) }, lp(FILL, 0, 1f)) })
        list.post(poll)
    }
    private val poll = object : Runnable { override fun run() { if (isDestroyed) return; ParentService.inst?.askLog(); draw(); list.postDelayed(this, 1500) } }
    private fun long(s: Long) = if (s < 3600) "${s / 60} min" else "${s / 3600}" + t("j", "h") + " ${s % 3600 / 60}m"
    /* the reason the baby phone itself gave for a stop; an older one gives none */
    private fun why(w: JSONArray?, end: Long, i: Int) = when ((0 until (w?.length() ?: 0)).map { w!!.getJSONArray(it) }.firstOrNull { it.getLong(0) >= end }?.optInt(2) ?: 0) {
        1 -> t("Telefon padam", "Phone was off"); 2 -> t("App ditutup telefon", "Closed by phone"); 3 -> t("App ditidurkan telefon", "Put to sleep by phone"); 4 -> t("Henti ditekan", "Stop was pressed"); else -> if (i == 0) t("Terhenti", "Stopped") else "" }
    /* recordings known on this phone, to play the one of a cry */
    private val clips by lazy { RecActivity.known(this) }
    private fun len(s: Long) = if (s < 60) "$s " + t("saat", "sec") else "${(s + 30) / 60} " + t("minit", "min")
    private fun draw() {
        val s = ParentService.inst; val a = s?.log; val key = a?.toString()?.plus(s.watch?.length()) ?: "-${s?.on}"; if (key == drawn) return; drawn = key; list.removeAllViews()
        if (a == null) { list.addView(txt(if (s?.on == true) t("Membuka…", "Opening…") else t("Tidak bersambung", "Not connected"), 16, C.SOFT)); return }
        val e = (0 until a.length()).map { a.getJSONArray(it) }.map { longArrayOf(it.getLong(0), it.getLong(1)) }
        // last night: 7 in the evening to 9 in the morning
        val o = s.watch?.let { x -> (0 until x.length()).map { x.getJSONArray(it) }.map { longArrayOf(it.getLong(0), it.getLong(1)) } } ?: emptyList()
        val c0 = java.util.Calendar.getInstance().apply { if (get(java.util.Calendar.HOUR_OF_DAY) < 19) add(java.util.Calendar.DAY_OF_MONTH, -1); set(java.util.Calendar.HOUR_OF_DAY, 19); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0) }
        val n0 = c0.timeInMillis / 1000; val night = Night.of(e, o, n0, n0 + 14 * 3600)
        if (night.watched > 600) list.addView(col().apply { background = box(C.CARD2, 18); setPadding(dp(16), dp(14), dp(16), dp(16))
            addView(txt(if (System.currentTimeMillis() / 1000 < n0 + 14 * 3600) t("Malam ini", "Tonight") else t("Malam tadi", "Last night"), 18, C.CREAM, true))
            fun line(ic: Int, a: String, b: String) = addView(row().apply { addView(icon(ic, C.LAMP), lp(dp(22), dp(22))); addView(txt(a, 15, C.SOFT), lp(0, WRAP, 1f, l = dp(12))); addView(txt(b, 16, C.CREAM, true)) }, lp(FILL, WRAP, t = dp(12)))
            line(R.drawable.ic_moon, t("Senyap paling lama", "Longest quiet time"), long(night.quiet)); line(R.drawable.ic_ear, t("Menangis", "Crying"), if (night.cries == 0) t("Tiada", "None") else "${night.cries} " + t("kali", "times") + " · " + len(night.crying)); line(R.drawable.ic_video, t("Dipantau", "Watched"), long(night.watched))
            val hm = SimpleDateFormat("HH:mm", Locale.US); val gaps = Night.gaps(o, n0, n0 + 14 * 3600)
            gaps.sortedByDescending { it[1] - it[0] }.take(4).sortedBy { it[0] }.forEachIndexed { i, x -> line(R.drawable.ic_stop, why(s.watch, x[1], i), hm.format(Date(x[0] * 1000)) + "–" + hm.format(Date(x[1] * 1000))) }
        }, lp(FILL, WRAP, b = dp(12)))
        if (e.isEmpty()) { list.addView(txt(t("Belum ada tangisan", "No crying yet"), 16, C.SOFT)); return }
        val day = SimpleDateFormat("yyyyMMdd", Locale.US); val hm = SimpleDateFormat("HH:mm", Locale.US); val today = day.format(Date())
        e.groupBy { day.format(Date(it[0] * 1000)) }.toSortedMap(reverseOrder()).forEach { (d, v) ->
            list.addView(col().apply { background = box(C.CARD, 18); setPadding(dp(16), dp(14), dp(16), dp(14))
                val date = day.parse(d)!!
                addView(txt((if (d == today) t("Hari ini", "Today") else SimpleDateFormat("d/M", Locale.US).format(date)), 18, C.CREAM, true))
                addView(txt("${v.size} " + t("kali", "times") + " · " + len(v.sumOf { it[1] }), 14, C.SOFT))
                addView(DayStrip(context, v, date.time / 1000), lp(FILL, dp(14), t = dp(10)))
                addView(row().apply { listOf("00", "06", "12", "18", "24").forEachIndexed { i, x -> addView(txt(x, 11, C.SOFT).apply { gravity = if (i == 0) android.view.Gravity.START else if (i == 4) android.view.Gravity.END else android.view.Gravity.CENTER }, lp(0, WRAP, if (i == 0 || i == 4) .5f else 1f)) } }, lp(FILL, WRAP, b = dp(6)))
                v.reversed().take(12).forEach { x -> val clip = clips.filter { it.second in x[0] - 200..x[0] + x[1] }.maxByOrNull { it.second }?.first
                    addView(row().apply { addView(txt(hm.format(Date(x[0] * 1000)) + "   " + len(x[1]), 15, C.CREAM), lp(0, WRAP, 1f))
                        if (clip != null) { minimumHeight = dp(44); background = tapBox(C.CARD, 12); contentDescription = t("Main", "Play") + " " + hm.format(Date(x[0] * 1000)); addView(icon(R.drawable.ic_play, C.LAMP), lp(dp(24), dp(24))); setOnClickListener { startActivity(android.content.Intent(context, RecActivity::class.java).putExtra("play", clip)) } } }, lp(FILL, WRAP, t = dp(4))) }
            }, lp(FILL, WRAP, b = dp(12)))
        }
    }
}

package com.probaby.app

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.Surface
import org.webrtc.EglBase
import org.webrtc.EglRenderer
import org.webrtc.GlRectDrawer
import org.webrtc.VideoFrame
import org.webrtc.VideoSink
import java.io.File
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/* Always keeps the last seconds in memory, so a recording starts 10 seconds BEFORE the cry.
   Only writes to the phone when something happens (or all the time, if chosen). */
class Recorder(private val clips: Clips) : VideoSink {
    companion object { var CRY_TAIL = 60_000L; var MOVE_TAIL = 15_000L; var MAX = 180_000_000L; private const val BEFORE = 10_000_000L }
    enum class State { OFF, READY, WRITING, FULL }
    @Volatile var state = State.OFF; private set
    /* the newest finished recording */
    @Volatile var last = ""
    /* cool mode: small picture */
    @Volatile var small = false; private var made = false
    /* kind: 0 picture, 1 sound, 2 light picture */
    private class Pkt(val kind: Int, val data: ByteArray, val pts: Long, val flags: Int) { private val k get() = flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0; val key get() = kind == 0 && k; val lkey get() = kind == 2 && k }
    private val th = HandlerThread("pb-rec").apply { start() }; private val h = Handler(th.looper)
    private val ring = ArrayDeque<Pkt>()
    @Volatile private var on = false; @Volatile private var pic: Enc? = null; @Volatile private var lite: Enc? = null; @Volatile private var wide = false; @Volatile private var making = false
    private var aenc: MediaCodec? = null; private var aFmt: MediaFormat? = null; private var aRate = 0; private var aBase = 0L; private var aCount = 0L; private var aLast = 0L
    private var mux: MediaMuxer? = null; private var file: File? = null; private var vt = -1; private var at = -1; private var t0 = 0L; private var lv = -1L; private var la = -1L
    private var mux2: MediaMuxer? = null; private var file2: File? = null; private var vt2 = -1; private var at2 = -1; private var t2 = 0L; private var lv2 = -1L; private var la2 = -1L
    private var hadCry = false; private var hadMove = false; private var stamp = ""
    private var lastCry = Long.MIN_VALUE / 2; private var lastMove = Long.MIN_VALUE / 2; private var fullUntil = 0L

    fun start() { if (on) return; on = true; state = State.READY }
    fun stop() { if (!on) return; on = false; h.post { finish(); dropVideo(); dropAudio(); ring.clear(); state = State.OFF } }
    fun close() { stop(); h.post { th.quitSafely() } }

    /* ---- picture ---- */
    override fun onFrame(f: VideoFrame) {
        if (!on) return
        val w = f.rotatedWidth > f.rotatedHeight
        if (pic == null || w != wide || made != small) { if (!making) { making = true; h.post { if (on) try { finish(); dropVideo(); ring.clear(); makeVideo(w) } catch (e: Exception) { dropVideo() }; h.postDelayed({ making = false }, if (pic == null) 5000 else 0) } }; return }
        pic?.paint?.onFrame(f); lite?.paint?.onFrame(f)
    }
    /* one picture size with its own encoder */
    private inner class Enc(val kind: Int, w: Int, hh: Int, bits: Int, fps: Int) {
        val codec: MediaCodec = MediaCodec.createEncoderByType("video/avc"); private var surf: Surface? = null; @Volatile var paint: EglRenderer? = null; var fmt: MediaFormat? = null; var dead = false
        init {
            try {
                val steady = try { codec.codecInfo.getCapabilitiesForType("video/avc").encoderCapabilities.isBitrateModeSupported(MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR) } catch (e: Exception) { false }
                try { setup(w, hh, bits, fps, steady) } catch (e: Exception) { if (!steady) throw e; codec.reset(); setup(w, hh, bits, fps, false) }
                val s = codec.createInputSurface(); surf = s; codec.start()
                val r = EglRenderer("pb-rec$kind"); r.init(Rtc.egl.eglBaseContext, EglBase.CONFIG_RECORDABLE, GlRectDrawer()); r.createEglSurface(s)
                r.setFpsReduction(fps.toFloat()); paint = r       // the camera may give 30 a second: that would double the size
            } catch (e: Exception) { drop(); throw e }
        }
        private fun setup(w: Int, hh: Int, bits: Int, fps: Int, steady: Boolean) {
            codec.setCallback(object : MediaCodec.Callback() {
                override fun onInputBufferAvailable(c: MediaCodec, i: Int) {}
                override fun onOutputFormatChanged(c: MediaCodec, x: MediaFormat) { if (!dead) fmt = x }
                override fun onError(c: MediaCodec, e: MediaCodec.CodecException) { if (dead) return; if (kind == 0) { finish(); dropVideo(); ring.clear() } else { finishLite(false); drop(); lite = null; ring.removeAll { it.kind == 2 } } }
                override fun onOutputBufferAvailable(c: MediaCodec, i: Int, b: MediaCodec.BufferInfo) {
                    if (dead) return
                    try { val o = c.getOutputBuffer(i)
                        if (o != null && b.size > 0 && b.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) { o.position(b.offset); val d = ByteArray(b.size); o.get(d); put(Pkt(kind, d, b.presentationTimeUs, b.flags)) }
                        c.releaseOutputBuffer(i, false) } catch (e: IllegalStateException) {}
                }
            }, h)
            codec.configure(MediaFormat.createVideoFormat("video/avc", w, hh).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, bits); setInteger(MediaFormat.KEY_FRAME_RATE, fps); setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
                if (steady) setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR) }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        }
        fun drop() { dead = true; val r = paint; paint = null
            try { r?.release() } catch (e: Exception) {}; try { codec.stop() } catch (e: Exception) {}; try { codec.release() } catch (e: Exception) {}; try { surf?.release() } catch (e: Exception) {} }
    }
    private fun makeVideo(w: Boolean) {
        made = small; val a = if (small) 640 else 1280; val b = if (small) 480 else 720
        val p = Enc(0, if (w) a else b, if (w) b else a, if (small) 450_000 else 1_200_000, if (small) 10 else 15)
        // a light copy as well (about 2 MB a minute), so a recording plays at once over mobile data
        lite = try { if (small) Enc(2, if (w) 480 else 352, if (w) 352 else 480, 220_000, 10) else Enc(2, if (w) 640 else 368, if (w) 368 else 640, 250_000, 10) } catch (e: Exception) { null }
        wide = w; pic = p
    }
    private fun dropVideo() { val a = pic; val b = lite; pic = null; lite = null; a?.drop(); b?.drop() }

    /* ---- sound ---- */
    fun pcm(a: ShortArray, n: Int, rate: Int, ch: Int) {
        if (!on) return
        val m = if (ch == 1) a.copyOf(n) else ShortArray(n / ch) { a[it * ch] }; val now = System.nanoTime() / 1000
        h.post { if (on) try { sound(m, rate, now) } catch (e: Exception) { dropAudio() } }
    }
    private fun sound(m: ShortArray, rate: Int, now: Long) {
        if (rate != aRate) { finish(); dropAudio(); aRate = rate }
        val c = aenc ?: MediaCodec.createEncoderByType("audio/mp4a-latm").also { x ->
            x.configure(MediaFormat.createAudioFormat("audio/mp4a-latm", rate, 1).apply { setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC); setInteger(MediaFormat.KEY_BIT_RATE, 64_000); setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384) }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            x.start(); aenc = x; aBase = 0 }
        val start = now - m.size * 1_000_000L / rate; var pts = aBase + aCount * 1_000_000L / rate
        if (aBase == 0L || kotlin.math.abs(pts - start) > 200_000) { aBase = maxOf(start, aLast + 1000); aCount = 0; pts = aBase }   // a gap in the sound: catch up
        val i = c.dequeueInputBuffer(5000)
        if (i >= 0) { val b = c.getInputBuffer(i)!!; b.clear(); val k = minOf(m.size, b.capacity() / 2); b.order(java.nio.ByteOrder.nativeOrder()).asShortBuffer().put(m, 0, k); c.queueInputBuffer(i, 0, k * 2, pts, 0); aCount += k; aLast = pts }
        val inf = MediaCodec.BufferInfo()
        while (true) {
            val o = c.dequeueOutputBuffer(inf, 0)
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { aFmt = c.outputFormat; continue }
            if (o < 0) break
            val b = c.getOutputBuffer(o)!!
            if (inf.size > 0 && inf.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) { b.position(inf.offset); val d = ByteArray(inf.size); b.get(d); put(Pkt(1, d, inf.presentationTimeUs, 0)) }
            c.releaseOutputBuffer(o, false)
        }
    }
    private fun dropAudio() { try { aenc?.stop() } catch (e: Exception) {}; try { aenc?.release() } catch (e: Exception) {}; aenc = null; aFmt = null; aRate = 0; ring.removeAll { it.kind == 1 } }

    /* ---- file ---- */
    private fun put(p: Pkt) {
        ring.addLast(p); while (ring.isNotEmpty() && p.pts - ring.first().pts > BEFORE + 4_000_000L) ring.removeFirst()
        if (mux != null) { if (p.key && p.pts - t0 > MAX) { finish(); begin(p.pts) } else { write(p); writeLite(p) } }
    }
    /* called about 3 times a second. mode: 1 sound, 2 sound + movement, 3 always */
    fun tick(mode: Int, limit: Long, cry: Boolean, move: Boolean) { h.post {
        if (!on) return@post
        val now = SystemClock.elapsedRealtime(); if (cry) lastCry = now; if (move) lastMove = now
        val want = mode == 3 || (mode >= 1 && now - lastCry < CRY_TAIL) || (mode == 2 && now - lastMove < MOVE_TAIL)
        lim = limit
        if (want && mux == null && now > fullUntil) begin((ring.lastOrNull { it.kind == 0 }?.pts ?: return@post) - BEFORE)
        if (!want && mux != null) finish()
        if (mux != null) { hadCry = hadCry || cry; hadMove = hadMove || move }
        state = if (mux != null) State.WRITING else if (now < fullUntil) State.FULL else State.READY
    } }
    private var lim = 5_000_000_000L
    private fun begin(from: Long) {
        val vf = pic?.fmt ?: return
        val k = ring.lastOrNull { it.key && it.pts <= from } ?: ring.firstOrNull { it.key } ?: return
        if (!clips.room(lim)) { fullUntil = SystemClock.elapsedRealtime() + 60_000; return }
        val start = Date(System.currentTimeMillis() - (ring.last().pts - k.pts) / 1000)
        stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(start)
        val f = File(clips.dir, "$stamp.part")
        try {
            val m = MediaMuxer(f.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            vt = m.addTrack(vf); at = aFmt?.let { m.addTrack(it) } ?: -1; m.start(); mux = m; file = f; t0 = k.pts; lv = -1; la = -1; hadCry = false; hadMove = false
            val i = ring.indexOf(k); for (x in i until ring.size) write(ring[x])
            beginLite(k.pts)
        } catch (e: Exception) { mux = null; f.delete(); fullUntil = SystemClock.elapsedRealtime() + 10_000 }
    }
    private fun write(p: Pkt) {
        val m = mux ?: return; val t = p.pts - t0; if (t < 0 || p.kind == 2 || (p.kind == 1 && at < 0)) return
        if (t <= (if (p.kind == 0) lv else la)) return
        try { m.writeSampleData(if (p.kind == 0) vt else at, ByteBuffer.wrap(p.data), MediaCodec.BufferInfo().apply { set(0, p.data.size, t, p.flags) }); if (p.kind == 0) lv = t else la = t }
        catch (e: Exception) { finish(); fullUntil = SystemClock.elapsedRealtime() + 10_000 }
    }
    /* the light copy: its own picture, the same sound; if it fails the recording itself goes on */
    private fun beginLite(from: Long) {
        val vf = lite?.fmt ?: return; val k = ring.lastOrNull { it.lkey && it.pts <= from } ?: ring.firstOrNull { it.lkey } ?: return; val f = File(clips.dir, "$stamp.lite.part")
        try { val m = MediaMuxer(f.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4); vt2 = m.addTrack(vf); at2 = aFmt?.let { m.addTrack(it) } ?: -1; m.start(); mux2 = m; file2 = f; t2 = k.pts; lv2 = -1; la2 = -1
            for (x in ring.indexOf(k) until ring.size) writeLite(ring[x]) } catch (e: Exception) { mux2 = null; f.delete() }
    }
    private fun writeLite(p: Pkt) {
        val m = mux2 ?: return; val t = p.pts - t2; if (t < 0 || p.kind == 0 || (p.kind == 1 && at2 < 0)) return
        if (t <= (if (p.kind == 2) lv2 else la2)) return
        try { m.writeSampleData(if (p.kind == 2) vt2 else at2, ByteBuffer.wrap(p.data), MediaCodec.BufferInfo().apply { set(0, p.data.size, t, p.flags) }); if (p.kind == 2) lv2 = t else la2 = t } catch (e: Exception) { finishLite(false) }
    }
    private fun finishLite(keep: Boolean) {
        val m = mux2 ?: return; mux2 = null; val f = file2!!; val good = try { m.stop(); true } catch (e: Exception) { false }; try { m.release() } catch (e: Exception) {}
        if (!(keep && good && lv2 > 1_000_000 && f.renameTo(File(clips.dir, "$stamp.lite")))) f.delete()
    }
    private fun finish() {
        finishLite(mux != null && lv > 1_000_000)
        val m = mux ?: return; mux = null; val f = file!!
        val good = try { m.stop(); true } catch (e: Exception) { false }; try { m.release() } catch (e: Exception) {}
        val n = "$stamp-${if (hadCry) "cry" else if (hadMove) "move" else "all"}.mp4"
        if (good && lv > 1_000_000) { if (f.renameTo(File(clips.dir, n))) last = n } else f.delete()
    }
}

/* Listens with the microphone while no parent phone is connected (the connection does it otherwise) */
class RoomMic(private val out: (ShortArray, Int, Int, Int) -> Unit) {
    @Volatile private var run = true
    private val t = Thread({
        try {
            val r = android.media.AudioRecord(android.media.MediaRecorder.AudioSource.MIC, 48000, android.media.AudioFormat.CHANNEL_IN_MONO, android.media.AudioFormat.ENCODING_PCM_16BIT, maxOf(19200, android.media.AudioRecord.getMinBufferSize(48000, 16, 2) * 2))
            try { r.startRecording(); val b = ShortArray(960); while (run) { val n = r.read(b, 0, b.size); if (n > 0) out(b.copyOf(n), n, 48000, 1) else if (n < 0) break } } finally { try { r.stop() } catch (e: Exception) {}; r.release() }
        } catch (e: SecurityException) {} catch (e: Exception) {}
    }, "pb-mic").apply { start() }
    fun stop() { run = false; try { t.join(500) } catch (e: Exception) {} }
}

/* Small grey pictures for the movement check */
class MotionTap(val m: MotionDetector) : VideoSink {
    @Volatile var on = false; private var last = 0L
    /* how light the room is, 0-255 */
    @Volatile var luma = 128f; private set
    /* a bright window behind a dark face, 0-100 */
    @Volatile var back = 0; private set
    override fun onFrame(f: VideoFrame) {
        val now = SystemClock.elapsedRealtime(); if (now - last < (if (on) 400 else 1000)) return
        last = now; val S = MotionDetector.S
        try {
            val s = f.buffer.cropAndScale(0, 0, f.buffer.width, f.buffer.height, S, S); val i = s.toI420(); s.release(); i ?: return
            val y = i.dataY; val st = i.strideY; val g = ByteArray(S * S)
            for (r in 0 until S) for (c in 0 until S) { val v = y.get(r * st + c)
                when (f.rotation) { 90 -> g[c * S + (S - 1 - r)] = v; 180 -> g[(S - 1 - r) * S + (S - 1 - c)] = v; 270 -> g[(S - 1 - c) * S + r] = v; else -> g[r * S + c] = v } }
            i.release(); var sum = 0L; var lo = 0; var hi = 0; for (b in g) { val v = b.toInt() and 255; sum += v; if (v < 80) lo++ else if (v > 215) hi++ }; back = ((minOf(lo, hi) / g.size.toFloat() - 0.08f) / 0.1f * 100).toInt().coerceIn(0, 100); luma = 0.6f * luma + 0.4f * (sum / g.size.toFloat()); if (on) m.feed(g)
        } catch (e: Exception) {}
    }
}

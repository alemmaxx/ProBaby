package com.probaby.app

import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer

/* Our own small video window, for phones where the built-in one (picture-in-picture) does not work.
   Drag to move, tap to open the page, x to close. */
class FloatBox(private val s: ParentService, shape: Float, lift: Float) {
    private val wm = s.getSystemService(WindowManager::class.java); private val main = Handler(Looper.getMainLooper())
    private val look = NightDrawer().also { it.lift = lift }
    private val view = SurfaceViewRenderer(s).apply { init(Rtc.egl.eglBaseContext, null, org.webrtc.EglBase.CONFIG_PLAIN, look); setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT); setEnableHardwareScaler(true) }
    private val lost = s.txt("", 13, C.CREAM, true).apply { gravity = Gravity.CENTER; setBackgroundColor(C.NIGHT); visibility = View.GONE }
    private val w = s.dp(if (shape < 1f) 150 else 230); private val h = (w / shape.coerceIn(0.4f, 2.4f)).toInt()
    private val at = WindowManager.LayoutParams(w, h, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.TRANSLUCENT)
        .apply { gravity = Gravity.TOP or Gravity.START; x = s.resources.displayMetrics.widthPixels - w - s.dp(12); y = s.dp(90) }
    private val root = FrameLayout(s).apply { setBackgroundColor(Color.BLACK); contentDescription = t("Video terapung", "Floating video")
        addView(view, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER)); addView(lost, FrameLayout.LayoutParams(-1, -1))
        addView(s.txt("\u2715", 16, C.CREAM, true).apply { gravity = Gravity.CENTER; background = s.tapBox(0x99131A2B.toInt(), 12); contentDescription = t("Tutup video terapung", "Close floating video"); setOnClickListener { s.unfloat() } }, FrameLayout.LayoutParams(s.dp(40), s.dp(40), Gravity.TOP or Gravity.END)) }
    private val began = SystemClock.elapsedRealtime(); private var seen = -1L; private var seenAt = began; private var closed = false
    private val tick = object : Runnable { override fun run() { if (closed) return
        val now = SystemClock.elapsedRealtime()
        if (s.isFar && !s.free && now - began > 900_000) { s.unfloat(); return }       // mobile data: closes by itself
        if (s.on && !s.watching) s.watching = true
        if (s.video.to !== view) s.video.to = view
        if (s.video.frames != seen) { seen = s.video.frames; seenAt = now }
        val old = now - seenAt > 4000; lost.text = if (s.on) t("Menunggu video…", "Waiting for video…") else t("Terputus", "Lost"); lost.visibility = if (old) View.VISIBLE else View.GONE      // never a frozen picture
        main.postDelayed(this, 500) } }

    init {
        var x0 = 0; var y0 = 0; var dx = 0f; var dy = 0f; var moved = false
        root.setOnClickListener { s.startActivity(Intent(s, ParentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        root.setOnTouchListener { v, e -> when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { x0 = at.x; y0 = at.y; dx = e.rawX; dy = e.rawY; moved = false }
            MotionEvent.ACTION_MOVE -> { if (Math.abs(e.rawX - dx) + Math.abs(e.rawY - dy) > s.dp(8)) moved = true
                if (moved) { val m = s.resources.displayMetrics; at.x = (x0 + e.rawX - dx).toInt().coerceIn(0, maxOf(0, m.widthPixels - w)); at.y = (y0 + e.rawY - dy).toInt().coerceIn(0, maxOf(0, m.heightPixels - h)); try { wm.updateViewLayout(root, at) } catch (x: Exception) {} } }
            MotionEvent.ACTION_UP -> if (!moved) v.performClick() }; true }
        try { wm.addView(root, at) } catch (x: Exception) { view.release(); throw x }
        main.post(tick)
    }
    fun close() { if (closed) return; closed = true; main.removeCallbacks(tick); if (s.video.to === view) s.video.to = null; try { wm.removeView(root) } catch (x: Exception) {}; view.release() }
}

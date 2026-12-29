package com.probaby.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer

class ParentActivity : AppCompatActivity() {
    private lateinit var prefs: Prefs
    internal var view: SurfaceViewRenderer? = null
    private lateinit var status: TextView; private lateinit var bat: TextView; private lateinit var cover: TextView; private lateinit var bar: SoundBar
    private lateinit var bVideo: IconBtn; private lateinit var bSound: IconBtn;
    private lateinit var old: TextView; private lateinit var bRec: IconBtn; private lateinit var bTalk: IconBtn; private lateinit var bLight: IconBtn; private lateinit var bSleep: IconBtn; private lateinit var root: FrameLayout; private var sheet: View? = null; private var full = false; private lateinit var adder: View; private lateinit var cam: TextView; private lateinit var plan: TextView; private var finder: Finder? = null; private var videoAt = 0L; private var zoneBox: View? = null; private lateinit var stage: FrameLayout; private var wasFar = false; private lateinit var alarm: LinearLayout; private lateinit var alarmText: TextView
    val look = NightDrawer(); private var pip = false; private lateinit var pipBtn: View; private lateinit var fullBtn: LinearLayout; private lateinit var recBtn: LinearLayout; private lateinit var netTx: TextView; private lateinit var zoomTx: TextView; private lateinit var page: LinearLayout
    private var video = true; private var built = false; private var visible = false; private var liveAt = 0L      // the first seconds are not judged
    private val note = registerForActivityResult(ActivityResultContracts.RequestPermission()) { stayAwake() }
    private val mic = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
    private val scan = registerForActivityResult(ScanContract()) { r ->
        val s = r.contents ?: return@registerForActivityResult
        val p = Pair.parse(s)
        if (p == null) Toast.makeText(this, t("Bukan QR ProBaby", "Not a ProBaby QR"), Toast.LENGTH_LONG).show()
        else { prefs.pair = p; begin(true) }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b); prefs = Prefs(this); Lang.en = prefs.en
        if (empty) { build(); built = true } else begin(false)
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) { override fun handleOnBackPressed() { if (sheet != null) close() else if (full) screen(false) else leave() } })
    }
    private fun scanNow() = scan.launch(ScanOptions().setCaptureActivity(ScanActivity::class.java).setDesiredBarcodeFormats(ScanOptions.QR_CODE).setBeepEnabled(false).setOrientationLocked(true).setPrompt(t("Imbas QR telefon bayi", "Scan baby phone QR")))

    /* no baby camera yet: the whole page can be looked at, nothing runs */
    private val empty get() = prefs.pair == null
    private fun ready(f: (ParentService) -> Unit) { val s = ParentService.inst; if (s?.on == true) f(s) else Toast.makeText(this, if (empty) t("Tambah kamera dulu", "Add a camera first") else t("Tidak bersambung", "Not connected"), Toast.LENGTH_SHORT).show() }

    private fun begin(fresh: Boolean) {
        if (fresh) { stopService(Intent(this, ParentService::class.java)); ParentService.inst = null }
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != 0) note.launch(Manifest.permission.POST_NOTIFICATIONS) else stayAwake()
        if (ParentService.inst == null) window.decorView.post { ContextCompat.startForegroundService(this, Intent(this, ParentService::class.java)) }
        if (!built) build()
        built = true
    }
    /* listening goes on; if nothing ever connected, stop looking */
    private fun leave() { val s = ParentService.inst; if (s != null && !s.busy) stopService(Intent(this, ParentService::class.java)); goHome() }
    private fun build() {
        val f = FrameLayout(this); val r = col().apply { background = Sky(context, false); setPadding(dp(18), dp(14), dp(18), dp(16)) }
        val top = row(); status = txt("", 19, C.CREAM, true); bat = txt("", 14, C.SOFT).apply { gravity = Gravity.END }; top.addView(backArrow { leave() }); status.maxLines = 1; status.ellipsize = android.text.TextUtils.TruncateAt.END; top.addView(status, lp(0, WRAP, 1f)); top.addView(bat, lp(WRAP, WRAP, l = dp(8))); r.addView(top); cam = txt("", 14, C.CREAM, true).apply { background = tapBox(C.CARD, 12); setPadding(dp(14), dp(9), dp(14), dp(9)); contentDescription = t("Pilih kamera", "Choose camera"); setOnClickListener { camSheet() } }; plan = planChip(); r.addView(row().apply { addView(cam, lp(WRAP, WRAP, r = dp(8))); addView(plan) }, lp(FILL, WRAP, t = dp(8))); old = txt("", 13, C.LAMP).apply { visibility = View.GONE }; r.addView(old)
        warn = txt("", 15, C.ROSE, true).apply { setPadding(0, dp(8), 0, 0); visibility = View.GONE; setOnClickListener { if (Stay.risk(context)) Stay.fix(this@ParentActivity) else Toast.makeText(context, t("Baiki di telefon bayi", "Fix it on the baby phone"), Toast.LENGTH_LONG).show() } }; r.addView(warn, lp(WRAP, WRAP))
        stage = FrameLayout(this).apply { background = box(Color.BLACK, 4) }; r.addView(stage, lp(FILL, 0, 1f, t = dp(12)))
        Rtc.init(this)
        view = SurfaceViewRenderer(this).apply { init(Rtc.egl.eglBaseContext, object : RendererCommon.RendererEvents { override fun onFirstFrameRendered() {}
            override fun onFrameResolutionChanged(w: Int, h: Int, turn: Int) { post { shape = if (turn % 180 == 0) w / h.toFloat() else h / w.toFloat(); fit() } } }, org.webrtc.EglBase.CONFIG_PLAIN, look); setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT); setEnableHardwareScaler(true) }
        stage.addView(view, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
        stage.addOnLayoutChangeListener { _, l, u, r2, d, l0, u0, r0, d0 -> if (r2 - l != r0 - l0 || d - u != d0 - u0) stage.post { fit() } }
        stage.contentDescription = t("Skrin penuh", "Full screen"); page = r; stage.setOnClickListener { if (full) screen(false) else if (ParentService.inst?.on == true && zoneBox == null) screen(true) }
        // tap = focus there, double tap = whole screen, hold = automatic again
        val touch = android.view.GestureDetector(this, object : android.view.GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: android.view.MotionEvent) = true
            override fun onDoubleTap(e: android.view.MotionEvent): Boolean { if (look.zoom > 1f) zoom(1f, 0.5f, 0.5f) else stage.performClick(); return true }
            override fun onScroll(a: android.view.MotionEvent?, e: android.view.MotionEvent, dx: Float, dy: Float): Boolean { val v = view ?: return true; val z = look.zoom; if (z > 1f && v.width > 0) zoom(z, look.cx + dx / v.width / z, look.cy + dy / v.height / z); return true }
            override fun onSingleTapConfirmed(e: android.view.MotionEvent): Boolean { val v = view ?: return true; val p = ParentService.inst ?: return true
                if (!p.on || !video || v.width == 0) return true
                val x = (e.x - v.x) / v.width; val y = (e.y - v.y) / v.height
                if (x in 0f..1f && y in 0f..1f) { val z = look.zoom; p.focus(look.cx + (x - 0.5f) / z, look.cy + (y - 0.5f) / z); ring(e.x, e.y) }; return true }
            override fun onLongPress(e: android.view.MotionEvent) { if (pinching) return; val p = ParentService.inst; if (p?.on == true && video) { p.autoFocus(); Toast.makeText(this@ParentActivity, t("Fokus auto", "Auto focus"), Toast.LENGTH_SHORT).show() } } })
        // two fingers = zoom; one finger moves the zoomed picture
        val pinch = android.view.ScaleGestureDetector(this, object : android.view.ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: android.view.ScaleGestureDetector): Boolean { zoom(look.zoom * d.scaleFactor, look.cx, look.cy); return true } })
        stage.setOnTouchListener { _, e -> if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN) pinching = false; if (e.pointerCount > 1) pinching = true; pinch.onTouchEvent(e); touch.onTouchEvent(e); true }
        fun tool(ic: Int, label: String, about: String, f: () -> Unit) = col().apply { gravity = Gravity.CENTER; background = tapBox(0x99131A2B.toInt(), 12); contentDescription = about; setOnClickListener { f() }; addView(icon(ic, C.CREAM), lp(dp(22), dp(22))); addView(txt(label, 10, C.CREAM).apply { maxLines = 1; gravity = Gravity.CENTER }, lp(FILL, WRAP)) }
        pipBtn = tool(R.drawable.ic_pip, t("Kecilkan", "Float"), t("Video terapung", "Floating video")) { floating() }
        stage.addView(pipBtn, FrameLayout.LayoutParams(dp(56), dp(50), Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(70), dp(8)) })
        fullBtn = tool(R.drawable.ic_full, t("Penuh", "Full"), t("Penuhkan skrin", "Fill the screen")) { stage.performClick() }
        stage.addView(fullBtn, FrameLayout.LayoutParams(dp(56), dp(50), Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(132), dp(8)) })
        recBtn = tool(R.drawable.ic_rec, t("Rakam", "Rec"), t("Rakam sekarang", "Record now")) { ready { p -> val v = !p.recNow; p.recNow(v); refresh(); Toast.makeText(this, if (v) t("Merakam…", "Recording…") else t("Disimpan dalam Rakaman", "Saved in Record"), Toast.LENGTH_SHORT).show() } }
        stage.addView(recBtn, FrameLayout.LayoutParams(dp(56), dp(50), Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(8), dp(8)) })
        netTx = txt("", 11, C.CREAM).apply { background = box(0x99131A2B.toInt(), 8); setPadding(dp(8), dp(3), dp(8), dp(3)); visibility = View.GONE }
        stage.addView(netTx, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.START).apply { setMargins(dp(8), dp(8), 0, 0) })
        zoomTx = txt("", 14, C.CREAM, true).apply { background = box(0x99131A2B.toInt(), 12); setPadding(dp(10), dp(6), dp(10), dp(6)); visibility = View.GONE; setOnClickListener { zoom(1f, 0.5f, 0.5f) } }
        stage.addView(zoomTx, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.END).apply { setMargins(0, dp(8), dp(8), 0) })
        cover = txt("", 16, C.SOFT).apply { gravity = Gravity.CENTER; background = box(C.CARD, 4); setPadding(dp(30), 0, dp(30), 0); setLineSpacing(dp(6).toFloat(), 1f) }
        stage.addView(cover, FrameLayout.LayoutParams(FILL, FILL))
        adder = col().apply { gravity = Gravity.CENTER; background = box(0xFF252B52.toInt(), 22); setPadding(dp(26), dp(10), dp(26), dp(10)); isClickable = true; visibility = View.GONE
            addView(icon(R.drawable.ic_fg).apply { imageTintList = null }, lp(dp(120), dp(120)))
            addView(big(t("+ Tambah kamera bayi", "+ Add baby camera"), C.LAMP, C.NIGHT) { scanNow() }, lp(FILL, WRAP, t = dp(4)))
            addView(txt(t("Telefon kedua: buka ProBaby, pilih Bayi, imbas QR", "Second phone: open ProBaby, choose Baby, scan the QR"), 14, C.SOFT).apply { gravity = Gravity.CENTER }, lp(FILL, WRAP, t = dp(12))) }
        stage.addView(adder, FrameLayout.LayoutParams(FILL, FILL))
        bar = SoundBar(this); r.addView(bar, lp(FILL, dp(56), t = dp(10), b = dp(10)))
        fun line(vararg v: View) { val a = row(); v.forEach { a.addView(it, lp(0, WRAP, 1f, l = dp(3), r = dp(3))) }; r.addView(a, lp(FILL, WRAP, b = dp(8))) }
        bVideo = IconBtn(this, R.drawable.ic_video, "Video") { if (empty) { ready {}; return@IconBtn }; video = !video; videoAt = android.os.SystemClock.elapsedRealtime(); refresh() }
        bSound = IconBtn(this, R.drawable.ic_sound, t("Suara", "Sound")) { ready { it.sound(!prefs.sound) } }
        bTalk = IconBtn(this, R.drawable.ic_mic, t("Cakap", "Talk")) { if (micOk()) { val p = ParentService.inst; if (p?.talking == true) p.talk(false) else ready { it.lock() }; refresh() } }
        // hold = talk while down, short tap = stays on until tapped again
        var down = 0L; var ending = false
        bTalk.setOnTouchListener { v, e -> val p = ParentService.inst; when (e.action) {
            android.view.MotionEvent.ACTION_DOWN -> { v.isPressed = true; ending = false; down = 0; if (empty || p?.on != true) ready {} else if (micOk()) { down = android.os.SystemClock.elapsedRealtime(); if (p.talking) ending = true else p.talk(true); refresh() } }
            android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> { v.isPressed = false
                if (down > 0) { if (ending) p?.talk(false) else if (e.action == android.view.MotionEvent.ACTION_UP && android.os.SystemClock.elapsedRealtime() - down < 400) { p?.lock(); Toast.makeText(this, t("Cakap dikunci", "Talk locked"), Toast.LENGTH_SHORT).show() } else p?.talk(false); refresh() } } }; true }
        bLight = IconBtn(this, R.drawable.ic_lamp, t("Lampu", "Light")) { val s = ParentService.inst
            if (s?.on != true) ready {}
            else if (s.light == -1) Toast.makeText(this, t("Tiada lampu", "No light"), Toast.LENGTH_SHORT).show()
            else if (s.light == 1) { s.light(false); refresh() } else ask(t("Jangan hala ke mata bayi", "Keep away from baby's eyes"), t("Hidupkan", "Turn on")) { s.light(true); refresh() } }
        bSleep = IconBtn(this, R.drawable.ic_note, t("Bunyi tidur", "Sleep")) { sleepSheet() }
        bRec = IconBtn(this, R.drawable.ic_rec, t("Rakaman", "Record")) { startActivity(Intent(this, RecActivity::class.java)) }
        line(bVideo, bSound, bTalk, bLight)
        line(bSleep, bRec, IconBtn(this, R.drawable.ic_more, t("Lagi", "More")) { moreSheet() },
            IconBtn(this, R.drawable.ic_stop, t("Henti", "Stop")) { if (empty) finish() else stopAsk() })
        f.addView(r, FrameLayout.LayoutParams(FILL, FILL)); root = f
        alarm = col().apply { gravity = Gravity.CENTER; setBackgroundColor(C.ROSE); setPadding(dp(28), 0, dp(28), 0); isClickable = true; visibility = View.GONE
            addView(icon(R.drawable.ic_bell, C.NIGHT), lp(dp(96), dp(96)))
            alarmText = txt("", 30, C.NIGHT, true).apply { gravity = Gravity.CENTER }; addView(alarmText, lp(FILL, WRAP, t = dp(20), b = dp(36)))
            addView(big("OK", C.NIGHT, C.CREAM) { ParentService.inst?.ok() }, lp(FILL, dp(72))) }
        f.addView(alarm, FrameLayout.LayoutParams(FILL, FILL)); setContentView(f)
    }

    internal lateinit var warn: TextView; private var pinching = false; internal var shape = 0f; private set
    /* always the whole picture, the same view as on the baby phone. Bigger: double tap (whole screen) or two fingers */
    private fun fit() { val v = view ?: return; val w = stage.width; val h = stage.height; if (w == 0 || h == 0 || shape <= 0f) return
        var a = w; var b = (w / shape).toInt(); if (b > h) { b = h; a = (h * shape).toInt() }
        val p = v.layoutParams; if (p.width != a || p.height != b) { p.width = a; p.height = b; v.layoutParams = p }
        // no black sides: the page itself shows next to an upright picture, and the buttons stay on the picture
        val big = full || pip; if (big != dark) { dark = big; stage.background = if (big) box(Color.BLACK, 0) else null }
        val side = (w - a) / 2f; recBtn.translationX = -side; pipBtn.translationX = -side; fullBtn.translationX = -side; netTx.translationX = side; zoomTx.translationX = -side }
    private var dark: Boolean? = null
    /* only the picture */
    private fun whole(hide: Boolean) { full = hide; for (i in 0 until page.childCount) page.getChildAt(i).let { if (it !== stage && it !== old && (it !== warn || hide)) it.visibility = if (hide) View.GONE else View.VISIBLE } }
    /* the picture over the whole phone: no bars, no edges; a wide picture turns the phone's screen on its side */
    private fun screen(on: Boolean) { whole(on); edges(on)
        // also over the strip next to the front camera
        window.decorView.setOnApplyWindowInsetsListener { v, i -> @Suppress("DEPRECATION") v.onApplyWindowInsets(if (full && !pip) i.consumeSystemWindowInsets().let { if (Build.VERSION.SDK_INT >= 28) it.consumeDisplayCutout() else it } else i) }; androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, !on)
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS) else window.clearFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS); window.decorView.requestApplyInsets()
        (fullBtn.getChildAt(1) as TextView).text = if (on) t("Keluar", "Exit") else t("Penuh", "Full")
        val w = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView); w.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        val all = androidx.core.view.WindowInsetsCompat.Type.systemBars(); if (on) w.hide(all) else w.show(all)
        if (Build.VERSION.SDK_INT >= 28) window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = if (on) WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT }
        requestedOrientation = if (on && shape > 1.05f) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
    private fun edges(none: Boolean) { page.setPadding(dp(if (none) 0 else 18), dp(if (none) 0 else 14), dp(if (none) 0 else 18), dp(if (none) 0 else 16)); (stage.layoutParams as LinearLayout.LayoutParams).topMargin = dp(if (none) 0 else 12); stage.requestLayout() }
    private fun zoom(z: Float, x: Float, y: Float) { val k = if (z < 1.06f) 1f else z.coerceAtMost(5f); val h = 0.5f / k; look.zoom = k; look.cx = x.coerceIn(h, 1 - h); look.cy = y.coerceIn(h, 1 - h)
        zoomTx.text = "%.1f×".format(java.util.Locale.US, k); zoomTx.visibility = if (k > 1f && !pip) View.VISIBLE else View.GONE }
    /* the video in a small window above other apps; no extra permission is needed */
    private val canFloat get() = packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)
    private fun floating() { val v = view ?: return; val s = ParentService.inst; if (s?.on != true || !video || v.width == 0) { ready {}; return }
        close(); videoAt = android.os.SystemClock.elapsedRealtime()
        floatAt = android.os.SystemClock.elapsedRealtime()
        if (prefs.noPip) { boxed(); return }
        val wide = v.width; val high = v.height; pipOk = false
        val ok = try { enterPictureInPictureMode(android.app.PictureInPictureParams.Builder().setAspectRatio(android.util.Rational(wide, high)).build()) } catch (e: Exception) { false }
        // some phones refuse, or say yes and do nothing: then our own window, from now on
        if (!ok) { floatAt = 0; prefs.noPip = true; boxed() }
        else window.decorView.postDelayed({ if (!pipOk && !isInPictureInPictureMode && !isFinishing) { floatAt = 0; prefs.noPip = true; if (visible) boxed() } }, 3500) }
    private var pipOk = false; private var wantBox = false
    private fun boxed() { val v = view ?: return; val s = ParentService.inst ?: return
        if (!android.provider.Settings.canDrawOverlays(this)) { wantBox = true; Toast.makeText(this, t("Hidupkan ProBaby, kemudian kembali", "Switch on ProBaby, then go back"), Toast.LENGTH_LONG).show()
            try { startActivity(Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:$packageName"))) } catch (e: Exception) { wantBox = false }; return }
        wantBox = false; if (v.width > 0 && v.height > 0 && s.float(v.width / v.height.toFloat(), look.lift)) moveTaskToBack(true) }
    companion object { private var floatAt = 0L
        /* true once, right after the video went into the small window */
        fun justFloated(): Boolean { val y = floatAt > 0 && android.os.SystemClock.elapsedRealtime() - floatAt < 5000; floatAt = 0; return y } }
    override fun onPictureInPictureModeChanged(on: Boolean, c: android.content.res.Configuration) { super.onPictureInPictureModeChanged(on, c); if (!built) return
        pip = on; if (on) { pipOk = true; close(); if (full) screen(false) }; whole(on); edges(on)
        zoom(look.zoom, look.cx, look.cy); refresh() }

    /* ---- sheets from the bottom ---- */
    private fun close() { finder?.stop(); finder = null; sheet?.let { root.removeView(it) }; sheet = null }
    private fun open(title: String, fill: LinearLayout.() -> Unit) {
        close(); val shade = FrameLayout(this).apply { setBackgroundColor(0x99000000.toInt()); setOnClickListener { close() } }
        val c = col().apply { background = box(C.CARD, 26); setPadding(dp(20), dp(20), dp(20), dp(20)); isClickable = true; addView(txt(title, 20, C.CREAM, true), lp(FILL, WRAP, b = dp(10))); fill() }
        shade.addView(c, FrameLayout.LayoutParams(FILL, WRAP, Gravity.BOTTOM).apply { setMargins(dp(10), 0, dp(10), dp(10)) }); root.addView(shade, FrameLayout.LayoutParams(FILL, FILL)); sheet = shade
    }
    private fun LinearLayout.item(a: String, b: String, on: () -> Unit) = addView(row().apply { minimumHeight = dp(54); contentDescription = a; background = tapBox(C.CARD, 12); setOnClickListener { on() }
        addView(txt(a, 17, C.CREAM), lp(0, WRAP, 1f)); addView(txt(b, 15, C.LAMP, true)) }, lp(FILL, WRAP))
    private fun LinearLayout.chips(names: List<String>, at: Int, on: (Int) -> Unit) = addView(row().apply { names.forEachIndexed { i, x -> addView(txt(x, 14, if (i == at) C.NIGHT else C.CREAM, true).apply { gravity = Gravity.CENTER; background = tapBox(if (i == at) C.LAMP else C.CARD2, 14); minHeight = dp(46); setOnClickListener { on(i) } }, lp(0, WRAP, 1f, l = dp(3), r = dp(3))) } }, lp(FILL, WRAP, t = dp(8)))

    private val camName get() = prefs.pair?.let { p -> prefs.cams().firstOrNull { it.pair.id == p.id }?.name } ?: ""
    /* saved baby phones: tap one to listen to it */
    /* two ways to stop: only this phone, or the baby phone's camera as well */
    private fun stopAsk() {
        val s = ParentService.inst; fun out() { startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra("home", true)); finish() }
        val b = androidx.appcompat.app.AlertDialog.Builder(this, androidx.appcompat.R.style.Theme_AppCompat_Dialog_Alert).setTitle(t("Putuskan kamera?", "Disconnect camera?"))
            .setPositiveButton(t("Putus", "Disconnect")) { _, _ -> ParentService.inst?.halt(); out() }.setNegativeButton(t("Batal", "Cancel"), null)
        if (s?.on == true) b.setNeutralButton(t("Putus & matikan kamera", "Disconnect & camera off")) { _, _ -> ParentService.inst?.babyOff(); out() }
        b.show()
    }
    private fun ring(x: Float, y: Float) {
        val z = dp(76); val v = View(this).apply { background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = dp(8).toFloat(); setStroke(dp(2), C.LAMP) }; scaleX = 1.5f; scaleY = 1.5f; alpha = 0f }
        stage.addView(v, FrameLayout.LayoutParams(z, z).apply { leftMargin = (x - z / 2).toInt(); topMargin = (y - z / 2).toInt() })
        v.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(200).start(); v.postDelayed({ stage.removeView(v) }, 1800)   // also right when the phone has animations switched off
    }
    private fun camSheet() {
        val cams = prefs.cams(); val rows = HashMap<String, TextView>(); val find = Finder(this) { paintCams(rows) }
        open(t("Kamera bayi", "Baby cameras")) {
            cams.forEach { k -> val id = k.pair.id
                addView(row().apply { minimumHeight = dp(64); background = tapBox(if (id == prefs.pair?.id) C.CARD2 else C.CARD, 16); setPadding(dp(14), 0, dp(4), 0); contentDescription = k.name; setOnClickListener { pick(k) }
                    addView(col().apply { addView(txt(k.name, 17, C.CREAM, true)); val s = txt("", 14, C.SOFT); rows[id] = s; addView(s) }, lp(0, WRAP, 1f))
                    addView(icon(R.drawable.ic_more, C.SOFT).apply { setPadding(dp(12), dp(12), dp(12), dp(12)); contentDescription = t("Ubah", "Edit") + " " + k.name; setOnClickListener { editCam(k) } }, lp(dp(48), dp(48))) }, lp(FILL, WRAP, b = dp(6))) }
            if (cams.isEmpty()) addView(txt(t("Belum ada kamera", "No camera yet"), 16, C.SOFT), lp(FILL, WRAP, b = dp(6)))
            if (cams.size > 1 && ParentService.inst != null) {
                item(t("Pantau semua", "Watch all"), if (prefs.together) t("Hidup", "On") else t("Tutup", "Off")) { ParentService.inst?.together(!prefs.together); camSheet() }
                addView(big(t("Tengok semua", "See all"), C.CARD2, C.CREAM) { close(); startActivity(Intent(context, AllActivity::class.java)) }, lp(FILL, WRAP, t = dp(8))) }
            addView(big(t("+ Tambah kamera", "+ Add camera"), C.LAMP, C.NIGHT) { close(); scanNow() }, lp(FILL, WRAP, t = dp(8)))
            if (ParentService.inst != null) addView(big(t("Putuskan", "Disconnect"), C.CARD2, C.CREAM) { close(); stopAsk() }, lp(FILL, WRAP, t = dp(8)))
        }
        finder = find; find.start(cams.filter { it.pair.id != prefs.pair?.id || ParentService.inst?.on != true }); paintCams(rows)
    }
    private fun paintCams(rows: Map<String, TextView>) = rows.forEach { (id, v) -> val s = ParentService.inst; val at = prefs.last(id)
        val o = if (id == prefs.pair?.id && s?.on == true) (if (s.isFar) Finder.On.DATA else Finder.On.WIFI) else finder?.state?.get(id) ?: Finder.On.ASKING
        v.text = when (o) { Finder.On.WIFI -> "● Online · WiFi"; Finder.On.DATA -> "● Online · Data"; Finder.On.NO -> t("○ Tak online", "○ Offline") + if (at > 0) t(" · terakhir ", " · last ") + clock(at) else ""; else -> t("Menyemak…", "Checking…") }
        v.setTextColor(if (o == Finder.On.WIFI || o == Finder.On.DATA) C.MINT else C.SOFT) }
    private fun pick(k: Prefs.Cam) { close(); if (k.pair.id == prefs.pair?.id && ParentService.inst != null) return
        fun go() { prefs.pair = k.pair; video = true; wasFar = false; begin(true); refresh() }
        if (ParentService.inst?.on == true) ask(t("Tukar ke ${k.name}?", "Switch to ${k.name}?"), t("Tukar", "Switch")) { go() } else go() }
    private fun editCam(k: Prefs.Cam) {
        val e = android.widget.EditText(this).apply { setText(k.name); setSelection(text.length); isSingleLine = true }
        androidx.appcompat.app.AlertDialog.Builder(this, androidx.appcompat.R.style.Theme_AppCompat_Dialog_Alert).setTitle(t("Nama kamera", "Camera name")).setView(e)
            .setPositiveButton(t("Simpan", "Save")) { _, _ -> prefs.name(k.pair.id, e.text.toString(), true); camSheet() }
            .setNeutralButton(t("Padam", "Delete")) { _, _ -> if (k.pair.id == prefs.pair?.id) { ParentService.inst?.halt() }; prefs.forget(k.pair.id); refresh(); camSheet() }
            .setNegativeButton(t("Batal", "Cancel"), null).show()
    }

    private fun micOk(): Boolean { if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == 0) return true; mic.launch(Manifest.permission.RECORD_AUDIO); return false }

    private fun sleepSheet() { val s = ParentService.inst; val now = if (s?.on == true) s.sound else 0
        open(t("Bunyi tidur", "Sleep sound")) {
            item(t("Pujuk auto", "Auto soothe"), if (s?.on == true && s.soothe) t("Hidup", "On") else t("Tutup", "Off")) { ready { p ->
                if (p.soothe) { p.soothe(false); sleepSheet() } else ask(t("Bayi menangis: lagu main dulu. Masih menangis lepas 1 minit, alarm berbunyi.", "Baby cries: a song plays first. Still crying after 1 minute, the alarm rings."), t("Hidupkan", "Turn on")) { p.soothe(true); sleepSheet() } } }
            for (k in 1..4) item(SoundPlayer.name(k), if (now == k) t("Main", "Playing") else "") { ready { it.sleep(if (now == k) 0 else k); sleepSheet() } }
            item(t("Lagu saya", "My songs"), if (now == 5) (s?.song ?: "").substringBeforeLast('.').take(18) else "+") { close(); startActivity(Intent(context, SongsActivity::class.java)) }
            if (now == 5) item(t("Tutup lagu", "Stop song"), "") { ready { it.sleep(0); sleepSheet() } }
            chips(listOf(t("Perlahan", "Soft"), t("Sederhana", "Medium"), t("Kuat", "Loud")), prefs.sndVol) { prefs.sndVol = it; if (now > 0) s?.sleep(now); sleepSheet() }
            val m = listOf(15, 30, 60, 0); chips(listOf("15 min", "30 min", "60 min", t("Terus", "No end")), m.indexOf(prefs.sndMin)) { prefs.sndMin = m[it]; if (now > 0) s?.sleep(now); sleepSheet() }
            addView(txt(t("Jarak 2 meter dari bayi", "Keep 2 m from baby"), 13, C.SOFT), lp(FILL, WRAP, t = dp(12)))
        } }
    private fun moreSheet() { val s = ParentService.inst; fun st(b: Boolean) = if (b) t("Hidup", "On") else t("Tutup", "Off")
        fun need(f: (ParentService) -> Unit) { ready(f) }
        val levels = arrayOf(t("Rendah", "Low"), "Auto", t("Tinggi", "High"))
        open(t("Lagi", "More")) {
            item(t("Video", "Video"), if (s?.on != true) "Auto · HD" else if (s.cool) t("Auto · Jimat (panas)", "Auto · Saver (hot)") else "Auto · HD") {}
            item(t("Kepekaan alarm", "Alarm sensitivity"), if (prefs.quiet) t("Tutup", "Off") else levels[prefs.sens]) {
                androidx.appcompat.app.AlertDialog.Builder(this@ParentActivity, androidx.appcompat.R.style.Theme_AppCompat_Dialog_Alert).setTitle(t("Alarm tangisan", "Crying alarm"))
                    .setSingleChoiceItems(arrayOf("Auto", t("Tinggi", "High"), t("Rendah", "Low"), t("Tutup", "Off")), if (prefs.quiet) 3 else intArrayOf(2, 0, 1)[prefs.sens]) { d, w ->
                        val p = ParentService.inst; if (p != null) p.quiet(w == 3) else prefs.quiet = w == 3
                        if (w < 3) { val v = intArrayOf(1, 2, 0)[w]; if (p != null) p.sens(v) else prefs.sens = v }; d.dismiss(); moreSheet(); refresh() }.show() }
            if (!Notes.hidden(context)) item(t("Sembunyi notification", "Hide notification"), "") { close(); Toast.makeText(context, t("Tutup suis · alarm tetap keluar", "Switch it off · alarms still show"), Toast.LENGTH_LONG).show(); try { startActivity(Notes.hidePage(context)) } catch (e: Exception) {} }
            item(t("Kawasan katil", "Bed area"), if (s?.zone.isNullOrEmpty()) t("Semua", "All") else t("Dipilih", "Chosen")) { need { close(); pickZone() } }
            item(t("Lampu malam", "Night light"), when (s?.glow) { 1 -> st(true); 2 -> t("Buka app di telefon bayi", "Open app on baby phone"); else -> st(false) }) { need { p -> if (p.glow < 0) Toast.makeText(context, t("Kemas kini telefon bayi", "Update the baby phone"), Toast.LENGTH_LONG).show() else { val on = p.glow == 0; p.glow(on); moreSheet()
                if (on) stage.postDelayed({ if (visible && p.glow == 2) Toast.makeText(this@ParentActivity, t("Buka app di telefon bayi", "Open app on baby phone"), Toast.LENGTH_LONG).show() }, 6000) } } }
            item(t("Tukar kamera", "Switch camera"), "") { need { it.flip(); close() } }
            item(t("Laporan", "Report"), "") { close(); startActivity(Intent(context, LogActivity::class.java)) }
            item("Data", st(prefs.data)) {
                if (prefs.data) { if (s != null) s.data(false) else prefs.data = false; moreSheet() }
                else if (!Pro.ok(context)) { close(); startActivity(Intent(context, ProActivity::class.java)) }
                else { if (s != null) s.data(true) else prefs.data = true; moreSheet() } }
            item("Pro", if (Pro.paid(context)) t("Aktif", "Active") else "RM${Pro.PRICE}") { close(); startActivity(Intent(context, ProActivity::class.java)) }
            item(t("Uji penggera", "Test alarm"), "") { if (s == null) ready {} else { close(); s.ring(ParentService.Alarm.TEST) } }
            item(t("Kamera bayi", "Baby cameras"), "") { camSheet() }
        } }

    /* choose the bed area on the live picture */
    private fun pickZone() {
        if (!built || zoneBox != null) return
        video = true; videoAt = android.os.SystemClock.elapsedRealtime(); val pic = view ?: return
        zoom(1f, 0.5f, 0.5f); val z = ZoneView(this, pic); ParentService.inst?.zone?.split(",")?.mapNotNull { it.toFloatOrNull() }?.let { if (it.size == 4) z.z = it.toFloatArray() }
        val box = FrameLayout(this); box.addView(z, FrameLayout.LayoutParams(FILL, FILL))
        box.addView(txt(t("Seret kotak pada katil", "Drag a box over the bed"), 15, C.CREAM, true).apply { background = box(C.CARD, 12); setPadding(dp(14), dp(8), dp(14), dp(8)) }, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(10) })
        fun done(v: String) { ParentService.inst?.area(v); stage.removeView(box); zoneBox = null }
        box.addView(row().apply {
            addView(big(t("Semua", "All"), C.CARD2, C.CREAM) { done("") }, lp(0, WRAP, 1f, r = dp(8)))
            addView(big(t("Simpan", "Save"), C.LAMP, C.NIGHT) { val q = z.z; done(if (q[2] - q[0] < 0.08f || q[3] - q[1] < 0.08f) "" else q.joinToString(",") { "%.3f".format(java.util.Locale.US, it) }) }, lp(0, WRAP, 1f)) },
            FrameLayout.LayoutParams(FILL, WRAP, Gravity.BOTTOM).apply { setMargins(dp(12), 0, dp(12), dp(12)) })
        stage.addView(box, FrameLayout.LayoutParams(FILL, FILL)); zoneBox = box
    }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); if (i.getBooleanExtra("zone", false)) pickZone() }

    private var seen = 0L; private var seenAt = 0L; private var revived = 0L
    private fun refresh() {
        if (!built) return
        plan.text = if (Pro.paid(this)) t("★ Pro aktif", "★ Pro active") else "★ Plan"
        val myRisk = Stay.risk(this); val theirs = ParentService.inst?.let { it.on && it.babyRisk } == true
        warn.visibility = if (!full && !pip && (myRisk || theirs)) View.VISIBLE else View.GONE; warn.text = if (myRisk) t("App boleh terhenti · Baiki", "App may stop · Fix") + " ›" else t("App di telefon bayi boleh terhenti", "App on baby phone may stop")
        val cams = if (empty) prefs.cams() else emptyList(); cam.visibility = if (empty && cams.isEmpty()) View.GONE else View.VISIBLE
        cam.text = (if (empty) t("Pilih kamera", "Choose camera") else camName + (ParentService.inst?.sides?.size?.let { if (it > 0) " +$it" else "" } ?: "")) + "  ▾"
        adder.visibility = if (empty) View.VISIBLE else View.GONE
        if (empty) { status.text = t("Belum ada kamera", "No camera yet"); status.setTextColor(C.LAMP); bVideo.set(false); bSound.set(false); view?.visibility = View.INVISIBLE; return }
        val s = ParentService.inst
        if (s == null) { status.text = t("Menyambung…", "Connecting…"); alarm.visibility = View.GONE; bat.text = ""
            // the listening service was closed while this page stayed: start it again
            val now = android.os.SystemClock.elapsedRealtime(); if (visible && !isFinishing && now - revived > 5000) { if (revived > 0) begin(false); revived = now }; return }
        revived = 0
        if (s.on && s.isFar != wasFar) { wasFar = s.isFar; video = !wasFar }
        bTalk.set(s.talking, if (s.locked) t("Tamat", "End") else t("Cakap", "Talk")); bLight.set(s.on && s.light == 1); bSleep.set(s.on && s.sound > 0); bRec.set(s.on && s.recMode > 0)
        // on data the video closes by itself after 2 minutes
        if (s.eyes != visible) s.eyes = visible
        if (s.isFar && !s.free && video && zoneBox == null && android.os.SystemClock.elapsedRealtime() - videoAt > (if (pip) 900_000 else 120_000)) video = false
        if (s.box != null) return      // the small window has the picture
        val want = visible && video; if (s.watching != want) s.watching = want
        if (s.video.to !== view) s.video.to = view
        status.text = if (s.on) (if (prefs.sound) t("Mendengar", "Listening") else t("Suara ditutup", "Sound off")) + (if (s.isFar) " · Data" else "") + (if (prefs.quiet) t(" · Alarm tutup", " · Alarm off") else "") + (if (s.moving) t(" · Bergerak", " · Moving") else "") else when (s.told) { ParentService.Alarm.LOST -> t("Terputus · menyambung…", "Lost · connecting…"); ParentService.Alarm.STOPPED -> t("Telefon bayi ditutup", "Baby phone is off"); else -> t("Menyambung…", "Connecting…") }
        if (visible) s.seen()
        if (s.soothing) status.text = t("Menangis · pujuk…", "Crying · soothing…")
        val dim = ((75 - s.luma) / 45f).coerceIn(0f, 1f); look.lift += ((if (s.on) dim else 0f) - look.lift) * 0.25f      // a dark room is shown brighter
        look.back += ((if (s.on) s.back / 100f else 0f) - look.back) * 0.15f       // a window behind the baby: the face is opened up
        if (s.speaking) status.text = t("Bercakap…", "Talking…"); status.textSize = if (status.text.length > 20) 14f else 19f
        status.setTextColor(if (s.on && !prefs.quiet) C.MINT else C.LAMP)
        bat.text = if (s.on && s.babyBat >= 0) t("Bayi", "Baby") + " ${s.babyBat}%" + (if (s.babyCharging) " ⚡" else "") + (if (s.heat > 0) "  ${s.heat}°C" else "") + s.hoursLeft.let { h -> if (h < 0) "" else "\n" + (if (h >= 48) t("~${h / 24} hari lagi", "~${h / 24} days left") else if (h >= 1) t("~$h jam lagi", "~$h h left") else t("<1 jam lagi", "<1 h left")) } else ""
        bat.setTextColor(if (s.heat >= 43 || s.babyBat in 0..20 && !s.babyCharging) C.ROSE else C.SOFT)
        val mine = Update.code(this); val differs = s.on && s.babyVersion != mine
        old.visibility = if (differs) View.VISIBLE else View.GONE
        if (differs) old.text = if (s.babyVersion < mine) t("Kemas kini telefon bayi", "Update the baby phone") else t("Kemas kini telefon ini", "Update this phone")
        val now = android.os.SystemClock.elapsedRealtime(); if (s.video.frames != seen) { seen = s.video.frames; seenAt = now }
        val live = s.on && video && now - seenAt < 4000; if (!live) liveAt = 0 else if (liveAt == 0L) liveAt = now; val warm = now - liveAt < 6000; fit()
        cover.visibility = if (live) View.GONE else View.VISIBLE; pipBtn.visibility = if (live && !pip && zoneBox == null && canFloat) View.VISIBLE else View.GONE
        fullBtn.visibility = if (full && !pip || live && !pip && zoneBox == null) View.VISIBLE else View.GONE
        recBtn.visibility = if (live && !pip && zoneBox == null) View.VISIBLE else View.GONE; if (recBtn.isSelected != s.recNow) { recBtn.isSelected = s.recNow; recBtn.background = tapBox(if (s.recNow) 0xFFE5484D.toInt() else 0x99131A2B.toInt(), 12); (recBtn.getChildAt(1) as TextView).text = if (s.recNow) t("Henti", "Stop") else t("Rakam", "Rec") }
        // tells a weak line from a busy phone
        val slow = !warm && (s.vf in 1..9 || s.vh in 1..300); netTx.visibility = if (live && !pip && s.vh > 0) View.VISIBLE else View.GONE
        netTx.text = (if (slow && s.vw == "cpu") t("Telefon bayi sibuk · ", "Baby phone busy · ") else if (slow && s.vw == "bandwidth") t("Isyarat lemah · ", "Weak signal · ") else "") + "${s.vh}p" + (if (warm && s.vf < 10) "" else " · ${s.vf} fps"); netTx.setTextColor(if (slow) C.LAMP else C.CREAM)
        cover.text = when {
            s.on && !video -> if (prefs.quiet) t("Video tutup\nAlarm tutup", "Video off\nAlarm off") else t("Video tutup\nPenggera aktif", "Video off\nAlarm on")
            s.on -> t("Membuka video…", "Opening video…")
            else -> when (s.trouble) {
                ParentService.Trouble.PRO -> t("Data perlu Pro", "Data needs Pro")
                ParentService.Trouble.DATA -> t("Rangkaian menyekat data\nCuba WiFi atau telco lain", "The network blocks data\nTry WiFi or another telco")
                ParentService.Trouble.AWAY -> t("Telefon bayi tidak menjawab\nSemak ProBaby dan WiFi di telefon bayi", "Baby phone does not answer\nCheck ProBaby and WiFi on the baby phone")
                ParentService.Trouble.OFFLINE -> t("Telefon ini tiada internet\nSemak data", "This phone has no internet\nCheck mobile data")
                ParentService.Trouble.NO_WIFI -> t("Sambung WiFi dulu", "Connect to WiFi first")
                ParentService.Trouble.OTHER_WIFI -> t("Telefon bayi tiada\nGuna WiFi sama", "Baby phone not found\nUse the same WiFi")
                ParentService.Trouble.BLOCKED -> t("Buka ProBaby di telefon bayi\nMasih gagal? Cuba WiFi lain", "Open ProBaby on baby phone\nStill failing? Try another WiFi")
                else -> t("Mencari telefon bayi…", "Looking for the baby phone…")
            } + (if (s.trouble == ParentService.Trouble.NONE || s.trouble == ParentService.Trouble.PRO) 0L else prefs.pair?.let { prefs.last(it.id) } ?: 0L).let { if (it > 0) t("\nTerakhir online ", "\nLast online ") + clock(it) else "" }
        }
        bVideo.set(video); bSound.set(prefs.sound)
        val a = s.alarm; if (a != null) close(); alarm.visibility = if (a == null) View.GONE else View.VISIBLE; if (a != null) alarmText.text = s.alarmText(a)
        if (a != null && full && !pip) screen(false)
        if (a != null) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // the big alarm must sit above the video
        view?.visibility = if (a == null) View.VISIBLE else View.INVISIBLE
    }
    private val poll = object : Runnable { override fun run() { if (!visible) return; if (built) { refresh(); ParentService.inst?.let { bar.push(if (it.on) it.level else 0) } }; window.decorView.postDelayed(this, 400) } }
    override fun onStart() { super.onStart(); visible = true; Pro.sweep(this) { ParentService.inst?.retry() }; ParentService.inst?.unfloat(); if (wantBox) window.decorView.postDelayed({ if (wantBox && visible) { if (android.provider.Settings.canDrawOverlays(this)) boxed() else wantBox = false } }, 1200); ParentService.inst?.retry(); window.decorView.post(poll) }
    override fun onStop() { super.onStop(); visible = false; if (finder != null) close(); ParentService.inst?.talk(false); window.decorView.removeCallbacks(poll); ParentService.inst?.let { if (it.box == null) it.watching = false; it.eyes = false } }
    override fun onDestroy() { ParentService.inst?.video?.let { if (it.to === view) it.to = null }; view?.release(); super.onDestroy() }
}

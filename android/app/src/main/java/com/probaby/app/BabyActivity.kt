package com.probaby.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer

class BabyActivity : AppCompatActivity() {
    private val main = Handler(Looper.getMainLooper())
    private var view: SurfaceViewRenderer? = null
    private lateinit var status: TextView; private lateinit var hint: TextView; private lateinit var qr: ImageView; private lateinit var dark: LinearLayout; private lateinit var qrBtn: IconBtn
    private lateinit var lamp: LinearLayout; private var glow = false
    private lateinit var qrBox: LinearLayout; private lateinit var mute: TextView; private lateinit var warn: TextView; private lateinit var auton: TextView
    private var showQr = true; private var dim = false; private var shown: String? = null; private var had = 0; private var built = false; private var front = false
    private val need = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
    private val ask = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { if (granted()) begin() else denied() }
    private fun granted() = need.all { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b); Lang.en = Prefs(this).en
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        boots(intent); if (granted()) begin() else ask.launch(need)     // no notifications on the baby phone, so that permission is never asked
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) { override fun handleOnBackPressed() { if (dim) wake() else leave() } })
    }
    /* opened by the phone itself after a restart: works from the lock screen, then lets the screen go off */
    private var boot = false
    private fun boots(i: Intent) { if (!i.getBooleanExtra("boot", false)) return
        i.removeExtra("boot"); boot = true; showQr = false; if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        main.postDelayed({ if (boot) { rest = true; light() } }, 20_000) }
    /* dark page: the screen may go off completely, the camera goes on. Not for the night light, and not when the phone could stop the app */
    private var rest = false; var lit = true; private set
    private fun light() { val v = glow || (!rest && (!dim || Stay.risk(this))); if (v == lit) return; lit = v; if (v) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    override fun onUserInteraction() { super.onUserInteraction(); rest = false; if (boot) { boot = false; if (Build.VERSION.SDK_INT >= 27) setTurnScreenOn(false) }; light() }
    private fun denied() = setContentView(col().apply {
        gravity = Gravity.CENTER; setPadding(dp(28), 0, dp(28), 0)
        addView(txt(t("Benarkan kamera & mik", "Allow camera & mic"), 20, C.CREAM, true).apply { gravity = Gravity.CENTER })
        addView(big(t("Buka Tetapan", "Open Settings"), C.LAMP, C.NIGHT) { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }, lp(FILL, WRAP, t = dp(22)))
    })

    private fun begin() {
        if (built) return
        built = true
        if (BabyService.inst == null) ContextCompat.startForegroundService(this, Intent(this, BabyService::class.java))
        build(); main.post(poll); stayAwake()
    }
    private fun build() {
        val f = FrameLayout(this); val r = col().apply { background = Sky(context, false); setPadding(dp(18), dp(14), dp(18), dp(16)) }
        status = txt("", 19, C.CREAM, true); r.addView(row().apply { addView(backArrow { leave() }); addView(status, lp(0, WRAP, 1f)) })
        hint = txt("", 14, C.SOFT); r.addView(hint, lp(FILL, WRAP, t = dp(2)))
        warn = txt(t("App boleh terhenti · Baiki", "App may stop · Fix") + " ›", 15, C.ROSE, true).apply { setPadding(0, dp(8), 0, dp(8)); visibility = View.GONE; setOnClickListener { setup() } }; r.addView(warn, lp(WRAP, WRAP))
        auton = txt("", 14, C.LAMP, true).apply { setPadding(0, dp(8), 0, dp(8)); visibility = View.GONE; setOnClickListener { setup() } }; r.addView(auton, lp(WRAP, WRAP))
        mute = txt(t("Buang notification", "Remove notification") + " ›", 14, C.LAMP, true).apply { setPadding(0, dp(8), 0, dp(8)); visibility = View.GONE; setOnClickListener { android.widget.Toast.makeText(context, t("Tutup suis ini", "Switch this off"), android.widget.Toast.LENGTH_LONG).show(); try { startActivity(Notes.hidePage(context)) } catch (e: Exception) {} } }; r.addView(mute, lp(WRAP, WRAP))
        val stage = FrameLayout(this).apply { background = box(Color.BLACK, 4) }
        r.addView(stage, lp(FILL, 0, 1f, t = dp(12), b = dp(12)))
        Rtc.init(this)
        view = SurfaceViewRenderer(this).apply { init(Rtc.egl.eglBaseContext, null); setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT); setEnableHardwareScaler(true) }
        stage.addView(view, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
        qr = ImageView(this)
        qrBox = col().apply { gravity = Gravity.CENTER; background = box(Color.WHITE, 20); setPadding(dp(8), dp(8), dp(8), dp(12))
            addView(qr, lp(dp(230), dp(230))); addView(txt(t("Imbas di main phone", "Scan on parent phone"), 14, C.NIGHT, true).apply { gravity = Gravity.CENTER })
            addView(txt(t("Tukar QR", "New QR"), 13, 0xFF5A648A.toInt(), true).apply { gravity = Gravity.CENTER; setPadding(dp(16), dp(8), dp(16), dp(4)); setOnClickListener { ask(t("Tukar QR? Telefon lama perlu imbas semula", "New QR? Old phones must scan again"), t("Tukar", "Change")) { BabyService.inst?.renew(); refresh() } } }) }
        stage.addView(qrBox, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
        val bar = row(); fun add(v: View) = bar.addView(v, lp(0, WRAP, 1f, l = dp(4), r = dp(4)))
        add(IconBtn(this, R.drawable.ic_flip, t("Kamera", "Camera")) { BabyService.inst?.flip() })
        qrBtn = IconBtn(this, R.drawable.ic_qr, "QR") { showQr = !showQr; refresh() }; add(qrBtn)
        add(IconBtn(this, R.drawable.ic_moon, t("Malap", "Dim")) { sleep() })
        add(IconBtn(this, R.drawable.ic_stop, t("Henti", "Stop")) { stop() })
        r.addView(bar); f.addView(r, FrameLayout.LayoutParams(FILL, FILL))
        dark = col().apply { gravity = Gravity.CENTER; setBackgroundColor(Color.BLACK); visibility = View.GONE; isClickable = true; setOnClickListener { wake() }
            addView(icon(R.drawable.ic_moon, 0xFF5A4630.toInt()), lp(dp(40), dp(40))) ; addView(txt(t("Aktif · sentuh", "On · tap"), 13, 0xFF5A5A66.toInt()), lp(WRAP, WRAP, t = dp(12))) }
        f.addView(dark, FrameLayout.LayoutParams(FILL, FILL))
        lamp = col().apply { gravity = Gravity.CENTER; setBackgroundColor(0xFFFF7A2E.toInt()); visibility = View.GONE; isClickable = true; contentDescription = t("Tutup lampu malam", "Night light off"); setOnClickListener { BabyService.inst?.glow(false); refresh() }
            addView(txt(t("Sentuh untuk tutup", "Tap to switch off"), 13, 0xFFB8501A.toInt()).apply { gravity = Gravity.CENTER }, lp(FILL, WRAP)) }
        f.addView(lamp, FrameLayout.LayoutParams(FILL, FILL)); setContentView(f)
    }
    private val poll = object : Runnable { override fun run() { refresh(); main.postDelayed(this, 1000) } }
    private fun refresh() {
        warn.visibility = if (Stay.risk(this)) View.VISIBLE else View.GONE; auton.visibility = if (!Stay.risk(this) && Prefs(this).paired && Boot.missing(this)) View.VISIBLE else View.GONE; if (auton.visibility == View.VISIBLE) Boot.steps(this).let { n -> auton.text = t("Sediakan telefon · $n langkah ›", "Set up phone · $n " + (if (n == 1) "step" else "steps") + " ›") }; mute.visibility = if (Notes.shows(this) && !Stay.risk(this) && auton.visibility == View.GONE) View.VISIBLE else View.GONE
        val s = BabyService.inst ?: run { status.text = t("Memulakan…", "Starting…"); if (ran && visible && ++gone > 2) off(); return }
        ran = true; gone = 0; glow(s); light()
        s.preview.to = view; (visible && !dim && !glow).let { if (s.wantPreview != it) s.wantPreview = it }
        if (front != s.mirrored) { front = s.mirrored; view?.setMirror(front) }
        val code = s.qr(); val n = s.parents; val kind = Net.kind(this)
        if (n > had) { showQr = false; main.postDelayed(auto, 30_000) } else if (n == 0 && had > 0) { showQr = true }
        had = n
        status.text = when { kind == null -> t("Tiada internet", "No internet"); n > 0 -> t("Bersambung", "Connected") + " · $n"; else -> t("Sedia", "Ready") + " · $kind" }
        status.setTextColor(if (kind == null) C.ROSE else if (n > 0) C.MINT else C.CREAM)
        if (kind != null && s.unreachable) { status.append(t(" · Tiada internet", " · No internet")); status.setTextColor(C.ROSE) }
        if (s.recState == "WRITING") status.append(t(" · Merakam", " · Recording"))
        val (b, ch) = battery(this)
        hint.text = if (!ch) t("Bateri $b% · Cas", "Battery $b% · Charge") else if (n > 0 && android.os.SystemClock.elapsedRealtime() / 6000 % 2 == 0L) t("App boleh ditutup", "App can be closed") else t("Jauhkan wayar dari bayi", "Keep cable away from baby")
        hint.setTextColor(if (!ch) C.LAMP else C.SOFT)
        if (code != shown) { shown = code; qr.setImageBitmap(qrImage(code, dp(230))) }
        qrBox.visibility = if (showQr) View.VISIBLE else View.GONE; qrBtn.set(showQr)
    }
    private var visible = false
    private val auto = Runnable { if (had > 0 && !showQr) sleep() }
    private fun bright(v: Float) { window.attributes = window.attributes.apply { screenBrightness = v } }
    /* night light, only when it was switched on */
    private fun glow(s: BabyService) { val want = Prefs(this).glow
        if (Build.VERSION.SDK_INT >= 27) setShowWhenLocked(want || boot)
        if (want != glow) { glow = want; lamp.visibility = if (want) View.VISIBLE else View.GONE
            if (want) { view?.visibility = View.INVISIBLE; bright(0.5f) } else if (dim) bright(0.01f) else { view?.visibility = View.VISIBLE; bright(-1f); main.removeCallbacks(auto); main.postDelayed(auto, 60_000) } }
        val lit = glow && visible; if (s.glowing != lit) s.glows(lit) }
    private fun sleep() { if (glow) return; dim = true; dark.visibility = View.VISIBLE; view?.visibility = View.INVISIBLE; bright(0.01f); refresh() }
    private fun wake() { dim = false; dark.visibility = View.GONE; view?.visibility = View.VISIBLE; bright(-1f); main.removeCallbacks(auto); main.postDelayed(auto, 60_000); refresh() }
    /* a camera that is in use keeps running; one that nobody used is switched off */
    private fun leave() { val s = BabyService.inst; if (s != null && !s.busy) { main.removeCallbacks(poll); stopService(Intent(this, BabyService::class.java)); goHome(); return }
        if (s == null) { goHome(); return }
        androidx.appcompat.app.AlertDialog.Builder(this, androidx.appcompat.R.style.Theme_AppCompat_Dialog_Alert).setTitle(t("Kamera masih jalan", "Camera is still on"))
            .setPositiveButton(t("Henti", "Stop")) { _, _ -> off() }.setNegativeButton(t("Biar jalan", "Keep on")) { _, _ -> goHome() }.show() }
    private fun off() { BabyService.inst?.halt(); main.removeCallbacks(poll); startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra("home", true)); finish() }
    /* switched off from the parent phone or the notification: back to the first page */
    private var ran = false; private var gone = 0
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); boots(i); gone = 0; if (built && BabyService.inst == null && granted()) { ran = false; ContextCompat.startForegroundService(this, Intent(this, BabyService::class.java)) } }
    private fun setup() = startActivity(Intent(this, SetupActivity::class.java))
    private fun stop() { ask(t("Henti kamera?", "Stop camera?"), t("Henti", "Stop")) { off() } }
    override fun onStart() { super.onStart(); visible = true; if (built) refresh() else if (granted()) begin() }
    override fun onStop() { super.onStop(); visible = false; BabyService.inst?.let { it.wantPreview = false; if (it.glowing) it.glows(false) } }
    override fun onDestroy() { main.removeCallbacksAndMessages(null); BabyService.inst?.preview?.let { if (it.to === view) it.to = null }; view?.release(); super.onDestroy() }
}

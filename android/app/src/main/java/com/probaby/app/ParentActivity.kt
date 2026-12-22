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
    private var view: SurfaceViewRenderer? = null
    private lateinit var status: TextView; private lateinit var bat: TextView; private lateinit var cover: TextView; private lateinit var bar: SoundBar
    private lateinit var bVideo: IconBtn; private lateinit var bSound: IconBtn; private lateinit var bSens: IconBtn
    private lateinit var dataBtn: TextView; private var wasFar = false; private lateinit var alarm: LinearLayout; private lateinit var alarmText: TextView
    private var video = true; private var built = false; private var visible = false
    private val note = registerForActivityResult(ActivityResultContracts.RequestPermission()) { power() }
    private val scan = registerForActivityResult(ScanContract()) { r ->
        val s = r.contents ?: return@registerForActivityResult
        val p = Pair.parse(s)
        if (p == null) Toast.makeText(this, t("Bukan QR ProBaby", "Not a ProBaby QR"), Toast.LENGTH_LONG).show()
        else { prefs.pair = p; begin(true) }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b); prefs = Prefs(this); Lang.en = prefs.en
        if (prefs.pair == null) welcome() else begin(false)
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) { override fun handleOnBackPressed() { if (built) moveTaskToBack(true) else finish() } })
    }
    private fun scanNow() = scan.launch(ScanOptions().setCaptureActivity(ScanActivity::class.java).setDesiredBarcodeFormats(ScanOptions.QR_CODE).setBeepEnabled(false).setOrientationLocked(true).setPrompt(t("Imbas QR pada telefon bayi", "Scan the QR on the baby phone")))

    private fun welcome() = setContentView(col().apply {
        setPadding(dp(26), dp(26), dp(26), dp(26)); gravity = Gravity.CENTER
        addView(icon(R.drawable.ic_qr, C.LAMP), lp(dp(84), dp(84)))
        addView(txt(t("Sambung telefon bayi", "Connect the baby phone"), 24, C.CREAM, true).apply { gravity = Gravity.CENTER }, lp(FILL, WRAP, t = dp(22)))
        val steps = t("1. Dua-dua telefon guna WiFi sama\n2. Di telefon bayi, pilih Bayi\n3. Imbas QR yang keluar", "1. Put both phones on the same WiFi\n2. On the baby phone, choose Baby\n3. Scan the QR it shows")
        addView(txt(steps, 16, C.SOFT).apply { setLineSpacing(dp(8).toFloat(), 1f) }, lp(WRAP, WRAP, t = dp(18)))
        addView(big(t("Imbas QR", "Scan QR"), C.LAMP, C.NIGHT) { scanNow() }, lp(FILL, WRAP, t = dp(30)))
    })

    private fun begin(fresh: Boolean) {
        if (fresh) { stopService(Intent(this, ParentService::class.java)); ParentService.inst = null }
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != 0) note.launch(Manifest.permission.POST_NOTIFICATIONS) else power()
        if (ParentService.inst == null) window.decorView.post { ContextCompat.startForegroundService(this, Intent(this, ParentService::class.java)) }
        if (!built) build()
        built = true
    }
    /* Android would otherwise put the app to sleep during the night */
    @SuppressLint("BatteryLife")
    private fun power() {
        if (getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)) return
        try { startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))) } catch (e: Exception) {}
    }

    private fun build() {
        val f = FrameLayout(this); val r = col().apply { setPadding(dp(18), dp(14), dp(18), dp(16)) }
        val top = row(); status = txt("", 19, C.CREAM, true); bat = txt("", 14, C.SOFT); top.addView(status, lp(0, WRAP, 1f)); top.addView(bat); r.addView(top)
        val stage = FrameLayout(this).apply { background = box(Color.BLACK, 4) }; r.addView(stage, lp(FILL, 0, 1f, t = dp(12)))
        Rtc.init(this)
        view = SurfaceViewRenderer(this).apply { init(Rtc.egl.eglBaseContext, null); setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT); setEnableHardwareScaler(true) }
        stage.addView(view, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
        cover = txt("", 16, C.SOFT).apply { gravity = Gravity.CENTER; background = box(C.CARD, 4); setPadding(dp(30), 0, dp(30), 0); setLineSpacing(dp(6).toFloat(), 1f) }
        stage.addView(cover, FrameLayout.LayoutParams(FILL, FILL))
        bar = SoundBar(this); r.addView(bar, lp(FILL, dp(56), t = dp(10), b = dp(10)))
        val a = row(); fun add(v: View) = a.addView(v, lp(0, WRAP, 1f, l = dp(4), r = dp(4)))
        bVideo = IconBtn(this, R.drawable.ic_video, "Video") { video = !video; refresh() }; add(bVideo)
        bSound = IconBtn(this, R.drawable.ic_sound, t("Suara", "Sound")) { ParentService.inst?.sound(!prefs.sound) }; add(bSound)
        add(IconBtn(this, R.drawable.ic_flip, t("Kamera", "Camera")) { ParentService.inst?.flip() })
        bSens = IconBtn(this, R.drawable.ic_ear, "") { ParentService.inst?.sens((prefs.sens + 1) % 3); refresh() }; add(bSens)
        r.addView(a)
        val b = row(); fun small(s: String, on: () -> Unit) = b.addView(txt(s, 13, C.SOFT, true).apply { gravity = Gravity.CENTER; setPadding(0, dp(16), 0, dp(10)); setOnClickListener { on() } }, lp(0, WRAP, 1f))
        small(t("Uji penggera", "Test alarm")) { ParentService.inst?.ring(ParentService.Alarm.TEST) }
        small("Data") { val s = ParentService.inst
            if (prefs.data) { s?.data(false); refresh() }
            else if (s?.on != true) Toast.makeText(this, t("Sambung di WiFi rumah dulu", "Connect on home WiFi first"), Toast.LENGTH_LONG).show()
            else ask(t("Guna data bila di luar rumah?", "Use data when away from home?"), t("Hidupkan", "Turn on")) { s.data(true); refresh() } }
        dataBtn = b.getChildAt(1) as TextView
        small(t("Tukar telefon", "Change phone")) { scanNow() }
        small(t("Henti", "Stop")) { ask(t("Henti mendengar bayi?", "Stop listening to baby?"), t("Henti", "Stop")) { stopService(Intent(this, ParentService::class.java)); ParentService.inst = null; finish() } }
        r.addView(b); f.addView(r, FrameLayout.LayoutParams(FILL, FILL))
        alarm = col().apply { gravity = Gravity.CENTER; setBackgroundColor(C.ROSE); setPadding(dp(28), 0, dp(28), 0); isClickable = true; visibility = View.GONE
            addView(icon(R.drawable.ic_bell, C.NIGHT), lp(dp(96), dp(96)))
            alarmText = txt("", 30, C.NIGHT, true).apply { gravity = Gravity.CENTER }; addView(alarmText, lp(FILL, WRAP, t = dp(20), b = dp(36)))
            addView(big("OK", C.NIGHT, C.CREAM) { ParentService.inst?.ok() }, lp(FILL, dp(72))) }
        f.addView(alarm, FrameLayout.LayoutParams(FILL, FILL)); setContentView(f)
    }

    private var seen = 0L; private var seenAt = 0L
    private fun refresh() {
        if (!built) return
        val s = ParentService.inst
        if (s == null) { status.text = t("Menyambung…", "Connecting…"); return }
        if (s.on && s.isFar != wasFar) { wasFar = s.isFar; video = !wasFar }
        dataBtn.text = "Data: " + if (prefs.data) t("Buka", "On") else t("Tutup", "Off"); dataBtn.setTextColor(if (prefs.data) C.MINT else C.SOFT)
        val want = visible && video; if (s.watching != want) s.watching = want
        if (s.video.to !== view) s.video.to = view
        status.text = if (s.on) (if (prefs.sound) t("Mendengar", "Listening") else t("Suara ditutup", "Sound off")) + (if (s.isFar) " · Data" else "") else t("Menyambung…", "Connecting…")
        status.setTextColor(if (s.on) C.MINT else C.LAMP)
        bat.text = if (s.on && s.babyBat >= 0) t("Bayi", "Baby") + " ${s.babyBat}%" + (if (s.babyCharging) " ⚡" else "") else ""
        bat.setTextColor(if (s.babyBat in 0..20 && !s.babyCharging) C.ROSE else C.SOFT)
        val now = android.os.SystemClock.elapsedRealtime(); if (s.video.frames != seen) { seen = s.video.frames; seenAt = now }
        val live = s.on && video && now - seenAt < 4000
        cover.visibility = if (live) View.GONE else View.VISIBLE
        cover.text = when {
            s.on && !video -> t("Video ditutup\nSuara & amaran masih aktif", "Video off\nSound & alerts still on")
            s.on -> t("Membuka video…", "Opening video…")
            else -> when (s.trouble) {
                ParentService.Trouble.DATA -> t("Rangkaian ini tidak disokong\nGuna WiFi yang sama", "This network is not supported\nUse the same WiFi")
                ParentService.Trouble.NO_WIFI -> t("Sambung WiFi dulu", "Connect to WiFi first")
                ParentService.Trouble.OTHER_WIFI -> t("Telefon bayi tak dijumpai\nGuna WiFi yang sama", "Baby phone not found\nUse the same WiFi")
                ParentService.Trouble.BLOCKED -> t("Buka ProBaby di telefon bayi\n\nMasih gagal? Router mungkin menyekat. Cuba WiFi lain.", "Open ProBaby on the baby phone\n\nStill failing? The router may be blocking it. Try another WiFi.")
                else -> t("Mencari telefon bayi…", "Looking for the baby phone…")
            }
        }
        bVideo.set(video); bSound.set(prefs.sound)
        bSens.set(false, arrayOf(t("Rendah", "Low"), t("Sederhana", "Medium"), t("Tinggi", "High"))[prefs.sens])
        val a = s.alarm; alarm.visibility = if (a == null) View.GONE else View.VISIBLE; if (a != null) alarmText.text = s.alarmText(a)
        if (a != null) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // the big alarm must sit above the video
        view?.visibility = if (a == null) View.VISIBLE else View.INVISIBLE
    }
    private val poll = object : Runnable { override fun run() { if (!visible) return; if (built) { refresh(); ParentService.inst?.let { bar.push(if (it.on) it.level else 0) } }; window.decorView.postDelayed(this, 400) } }
    override fun onStart() { super.onStart(); visible = true; window.decorView.post(poll) }
    override fun onStop() { super.onStop(); visible = false; window.decorView.removeCallbacks(poll); ParentService.inst?.watching = false }
    override fun onDestroy() { ParentService.inst?.video?.let { if (it.to === view) it.to = null }; view?.release(); super.onDestroy() }
}

package com.probaby.app

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

object C {
    const val NIGHT = 0xFF131A2B.toInt(); const val CARD = 0xFF1F2940.toInt(); const val CARD2 = 0xFF2B3757.toInt()
    const val CREAM = 0xFFFFF3E4.toInt(); const val SOFT = 0xFFAAB4CF.toInt(); const val LAMP = 0xFFFFC38A.toInt()
    const val MINT = 0xFF8FD9B6.toInt(); const val ROSE = 0xFFFF8E8A.toInt()
}
fun Context.dp(v: Number) = (v.toFloat() * resources.displayMetrics.density + 0.5f).toInt()
fun Context.box(color: Int, r: Int = 22): GradientDrawable = GradientDrawable().apply { setColor(color); cornerRadius = dp(r).toFloat() }
fun Context.tapBox(color: Int, r: Int = 22) = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), box(color, r), box(Color.WHITE, r))
fun Context.txt(s: String, size: Int, color: Int = C.CREAM, bold: Boolean = false) = TextView(this).apply {
    text = s; textSize = size.toFloat(); setTextColor(color); typeface = if (bold) Typeface.create("sans-serif-medium", Typeface.NORMAL) else Typeface.DEFAULT }
fun Context.col() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
fun Context.row() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
fun Context.icon(res: Int, color: Int = C.CREAM) = ImageView(this).apply { setImageResource(res); imageTintList = ColorStateList.valueOf(color) }
fun lp(w: Int, h: Int, weight: Float = 0f, l: Int = 0, t: Int = 0, r: Int = 0, b: Int = 0) = LinearLayout.LayoutParams(w, h, weight).apply { setMargins(l, t, r, b) }
const val FILL = -1; const val WRAP = -2
fun Context.big(s: String, bg: Int, fg: Int, on: () -> Unit) = txt(s, 17, fg, true).apply { gravity = Gravity.CENTER; background = tapBox(bg, 18); minHeight = dp(54); setPadding(dp(16), 0, dp(16), 0); setOnClickListener { on() } }

/* square button: picture + one short word */
class IconBtn(c: Context, res: Int, label: String, on: () -> Unit) : LinearLayout(c) {
    private val im = c.icon(res); private val tx = c.txt(label, 13, C.CREAM)
    init {
        orientation = VERTICAL; gravity = Gravity.CENTER; minimumHeight = c.dp(68); background = c.tapBox(C.CARD, 18); contentDescription = label
        addView(im, LayoutParams(c.dp(26), c.dp(26))); addView(tx, lp(WRAP, WRAP, t = c.dp(6))); tx.maxLines = 1; setOnClickListener { on() }
    }
    fun set(active: Boolean, label: String? = null) {
        background = context.tapBox(if (active) C.LAMP else C.CARD, 18); val f = if (active) C.NIGHT else C.CREAM
        im.imageTintList = ColorStateList.valueOf(f); tx.setTextColor(f); if (label != null) { tx.text = label; contentDescription = label }
    }
}

/* drag a box over the bed */
class ZoneView(c: Context, private val pic: View) : View(c) {
    var z = floatArrayOf(0f, 0f, 1f, 1f); private var sx = 0f; private var sy = 0f
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = c.dp(3).toFloat(); color = C.LAMP }; private val d = Paint().apply { color = 0x99000000.toInt() }
    override fun onDraw(g: Canvas) {
        val l = pic.left + z[0] * pic.width; val t = pic.top + z[1] * pic.height; val r = pic.left + z[2] * pic.width; val b = pic.top + z[3] * pic.height
        g.drawRect(0f, 0f, width.toFloat(), t, d); g.drawRect(0f, b, width.toFloat(), height.toFloat(), d); g.drawRect(0f, t, l, b, d); g.drawRect(r, t, width.toFloat(), b, d); g.drawRect(l, t, r, b, p)
    }
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: android.view.MotionEvent): Boolean {
        if (pic.width == 0 || pic.height == 0) return true
        val x = ((e.x - pic.left) / pic.width).coerceIn(0f, 1f); val y = ((e.y - pic.top) / pic.height).coerceIn(0f, 1f)
        if (e.action == android.view.MotionEvent.ACTION_DOWN) { sx = x; sy = y }
        z = floatArrayOf(minOf(sx, x), minOf(sy, y), maxOf(sx, x), maxOf(sy, y)); invalidate(); return true
    }
}

/* the room's sound, last 20 seconds */
class SoundBar(c: Context) : View(c) {
    private val v = IntArray(48); private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    fun push(x: Int) { System.arraycopy(v, 1, v, 0, v.size - 1); v[v.size - 1] = x; invalidate() }
    override fun onDraw(g: Canvas) {
        val s = width / v.size.toFloat(); p.strokeWidth = s * 0.5f
        for (i in v.indices) { val h = (height - s) * (0.05f + 0.95f * v[i] / 100f); p.color = if (v[i] > 60) C.LAMP else C.MINT; p.alpha = 90 + 165 * i / v.size
            g.drawLine(s * (i + .5f), height / 2f - h / 2, s * (i + .5f), height / 2f + h / 2, p) }
    }
}

fun qrImage(s: String, size: Int): Bitmap {
    val m = QRCodeWriter().encode(s, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 2))
    val px = IntArray(size * size) { if (m.get(it % size, it / size)) C.NIGHT else Color.WHITE }
    return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
}
fun Activity.ask(title: String, yes: String, on: () -> Unit) = androidx.appcompat.app.AlertDialog.Builder(this, androidx.appcompat.R.style.Theme_AppCompat_Dialog_Alert)
    .setTitle(title).setPositiveButton(yes) { _, _ -> on() }.setNegativeButton(t("Batal", "Cancel"), null).show()

/* May the phone put this app to sleep or close it? No app can change that setting itself: it can only notice and lead the way. */
object Stay {
    private var at = 0L; private var last = false; private var tries = 0
    private fun allowed(c: android.content.Context) = c.getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName)
    private fun held(c: android.content.Context) = android.os.Build.VERSION.SDK_INT >= 28 && c.getSystemService(android.app.ActivityManager::class.java).isBackgroundRestricted
    fun risk(c: android.content.Context): Boolean { val n = android.os.SystemClock.elapsedRealtime(); if (at == 0L || n - at > 2000) { at = n; last = held(c) || !allowed(c) }; return last }
    fun again() { at = 0L }
    /* first the phone's own question; when that is not enough, the app's settings page */
    fun fix(a: Activity) { at = 0L
        android.widget.Toast.makeText(a, if (android.os.Build.MANUFACTURER.equals("vivo", true)) t("Pilih \u201cAllow background power usage\u201d", "Choose \u201cAllow background power usage\u201d") else t("Pilih Benarkan / Tanpa had", "Choose Allow / Unrestricted"), android.widget.Toast.LENGTH_LONG).show()
        if (!allowed(a) && tries++ % 2 == 0) { a.stayAwake(); return }
        try { a.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:${a.packageName}"))) } catch (e: Exception) {} }
}
/* Android would otherwise put the app to sleep during the night, or when it is closed */
@android.annotation.SuppressLint("BatteryLife")
fun Activity.stayAwake() {
    if (getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)) return
    try { startActivity(android.content.Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, android.net.Uri.parse("package:$packageName"))) } catch (e: Exception) {}
}

/* straight to the plan page: pay or type a promo code */
fun Activity.planChip() = txt(if (Pro.paid(this)) t("★ Pro aktif", "★ Pro active") else t("★ Plan", "★ Plan"), 14, C.NIGHT, true).apply { background = tapBox(C.LAMP, 12); setPadding(dp(14), dp(9), dp(14), dp(9)); contentDescription = "Plan"; setOnClickListener { startActivity(android.content.Intent(this@planChip, ProActivity::class.java)) } }

fun Activity.backArrow(on: () -> Unit) = icon(R.drawable.ic_back).apply { background = tapBox(C.CARD, 14); setPadding(dp(11), dp(11), dp(11), dp(11)); contentDescription = t("Kembali", "Back"); layoutParams = lp(dp(46), dp(46), r = dp(12)); setOnClickListener { on() } }
fun Activity.titleBar(s: String) = row().apply { addView(backArrow { finish() }); addView(txt(s, 24, C.CREAM, true)) }
/* the start page, while the camera or the listening goes on */
fun Activity.goHome() { startActivity(android.content.Intent(this, MainActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra("home", true)); finish() }

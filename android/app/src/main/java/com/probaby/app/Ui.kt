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
        orientation = VERTICAL; gravity = Gravity.CENTER; minimumHeight = c.dp(76); background = c.tapBox(C.CARD, 18); contentDescription = label
        addView(im, LayoutParams(c.dp(26), c.dp(26))); addView(tx, lp(WRAP, WRAP, t = c.dp(6))); tx.maxLines = 1; setOnClickListener { on() }
    }
    fun set(active: Boolean, label: String? = null) {
        background = context.tapBox(if (active) C.LAMP else C.CARD, 18); val f = if (active) C.NIGHT else C.CREAM
        im.imageTintList = ColorStateList.valueOf(f); tx.setTextColor(f); if (label != null) { tx.text = label; contentDescription = label }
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

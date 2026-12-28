package com.probaby.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/* Pro = the data mode. 3 free days first, so people know their network works before paying. */
object Pro {
    const val PRICE = 12; private const val DAYS = 3
    @Volatile var base = "https://asia-southeast1-kukusanmy.cloudfunctions.net/"
    private val main = Handler(Looper.getMainLooper())
    private fun p(c: Context) = c.getSharedPreferences("pro", Context.MODE_PRIVATE)
    fun paid(c: Context) = p(c).getBoolean("paid", false)
    fun code(c: Context) = p(c).getString("code", "") ?: ""
    /* bills opened but not seen paid yet, newest last: whichever of them is paid counts */
    fun waits(c: Context) = (p(c).getString("wait", "") ?: "").split(",").filter { it.isNotEmpty() }
    fun waiting(c: Context) = waits(c).lastOrNull() ?: ""
    @Volatile private var sweeping = false
    fun sweep(c: Context, done: () -> Unit) { val app = c.applicationContext; val all = waits(app); if (all.isEmpty() || paid(app) || sweeping) return; sweeping = true
        fun next(i: Int) { if (i >= all.size) { sweeping = false; return }; check(app, all[i]) { s -> if (s == "paid") { sweeping = false; done() } else next(i + 1) } }
        next(0) }
    fun started(c: Context) = p(c).getLong("trial", 0) != 0L
    fun startTrial(c: Context) { if (!started(c)) p(c).edit().putLong("trial", System.currentTimeMillis()).apply() }
    fun daysLeft(c: Context): Int { val t = p(c).getLong("trial", 0); if (t == 0L) return DAYS; val ms = t + DAYS * 86_400_000L - System.currentTimeMillis(); return if (ms <= 0) 0 else ((ms + 86_399_999L) / 86_400_000L).toInt().coerceAtMost(DAYS) }
    fun ok(c: Context) = paid(c) || daysLeft(c) > 0
    fun testTrial(c: Context, at: Long) { p(c).edit().clear().putLong("trial", at).commit() }
    private fun dev(c: Context) = p(c).getString("dev", null) ?: Wire.random(12).also { p(c).edit().putString("dev", it).apply() }

    /* this phone, and when it agreed to the terms */
    private fun yes(c: Context) = Prefs(c).let { JSONObject().put("dev", dev(c)).put("tv", it.terms).put("ta", it.termsAt) }
    /* agreed again after a change of the terms: the purchase keeps the new date. Tried until it has arrived once */
    fun again(c: Context) { val at = Prefs(c).termsAt; if (Terms.ok(c) && at > 0 && paid(c) && code(c).isNotEmpty() && p(c).getLong("yes", 0) != at) check(c, code(c)) {} }
    private fun post(path: String, j: JSONObject): JSONObject? = try {
        val h = URL(base + path).openConnection() as HttpURLConnection; h.connectTimeout = 10_000; h.readTimeout = 25_000; h.requestMethod = "POST"; h.doOutput = true; h.setRequestProperty("Content-Type", "application/json")
        h.outputStream.use { it.write(j.toString().toByteArray()) }
        JSONObject((if (h.responseCode < 400) h.inputStream else h.errorStream).use { it.readBytes().decodeToString() })
    } catch (e: Exception) { null }

    fun buy(c: Context, email: String, done: (String?, String?) -> Unit) { val app = c.applicationContext
        Thread { val r = post("pb_buy", yes(app).put("email", email)); val code = r?.optString("code") ?: ""; val url = r?.optString("url") ?: ""
            if (code.isNotEmpty()) p(app).edit().putString("wait", (waits(app) + code).takeLast(5).joinToString(",")).apply()
            main.post { if (code.isNotEmpty() && url.isNotEmpty()) done(url, null) else done(null, r?.optString("error") ?: "net") } }.start() }
    /* paid, pending, none, full, or net */
    fun check(c: Context, code: String, done: (String) -> Unit) { val app = c.applicationContext
        Thread { val s = post("pb_check", yes(app).put("code", code))?.optString("status")?.ifEmpty { null } ?: "net"
            if (s == "paid") p(app).edit().putBoolean("paid", true).putLong("yes", Prefs(app).termsAt).putString("code", code.trim().uppercase()).remove("wait").apply()
            main.post { done(s) } }.start() }
}

class ProActivity : AppCompatActivity() {
    private lateinit var body: LinearLayout; private val main = Handler(Looper.getMainLooper()); private var busy = false; private var visible = false; private var note: TextView? = null
    override fun onCreate(b: Bundle?) { super.onCreate(b); Lang.en = Prefs(this).en
        body = col().apply { setPadding(dp(24), dp(24), dp(24), dp(24)) }; setContentView(ScrollView(this).apply { isFillViewport = true; background = Sky(context, false); addView(body) }); draw() }

    private fun field(hint: String, type: Int) = EditText(this).apply { this.hint = hint; contentDescription = hint; inputType = type; setTextColor(C.CREAM); setHintTextColor(C.SOFT); textSize = 17f; background = box(C.CARD, 16); setPadding(dp(16), dp(15), dp(16), dp(15)); isSingleLine = true }
    private fun say(s: String) { note?.text = s }
    private fun draw() {
        body.removeAllViews(); val paid = Pro.paid(this)
        body.addView(backArrow { finish() })
        body.addView(icon(R.drawable.ic_fg).apply { imageTintList = null }, lp(dp(110), dp(110)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        body.addView(txt("ProBaby Pro", 28, C.CREAM, true).apply { gravity = Gravity.CENTER }, lp(FILL, WRAP))
        if (paid) {
            body.addView(txt(t("Pro aktif", "Pro is active"), 18, C.MINT, true).apply { gravity = Gravity.CENTER }, lp(FILL, WRAP, t = dp(8)))
            // a bought code is needed for the other phones; a promo code is not shown
            if (Pro.code(this).startsWith("PB-")) {
            body.addView(txt(Pro.code(this), 20, C.LAMP, true).apply { gravity = Gravity.CENTER; background = tapBox(C.CARD, 18); setPadding(0, dp(18), 0, dp(18)); setOnClickListener {
                getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("ProBaby", text)); Toast.makeText(context, t("Disalin", "Copied"), Toast.LENGTH_SHORT).show() } }, lp(FILL, WRAP, t = dp(24)))
            body.addView(txt(t("Simpan kod · 3 telefon", "Keep this code · 3 phones"), 14, C.SOFT).apply { gravity = Gravity.CENTER }, lp(FILL, WRAP, t = dp(8)))
            }
            return
        }
        body.addView(txt(t("Dengar bayi di luar rumah", "Hear your baby away from home"), 16, C.SOFT).apply { gravity = Gravity.CENTER }, lp(FILL, WRAP, t = dp(4)))
        body.addView(txt("RM${Pro.PRICE}", 40, C.LAMP, true).apply { gravity = Gravity.CENTER }, lp(FILL, WRAP, t = dp(18)))
        val d = Pro.daysLeft(this)
        body.addView(txt(t("Sekali bayar · 3 telefon", "Pay once · 3 phones"), 15, C.CREAM).apply { gravity = Gravity.CENTER }, lp(FILL, WRAP))
        body.addView(txt(if (Pro.started(this) && d == 0) t("Percubaan tamat", "Trial ended") else t("Percuma: $d hari lagi", "Free: $d days left"), 14, C.MINT).apply { gravity = Gravity.CENTER }, lp(FILL, WRAP, t = dp(4)))
        val em = field(t("Email", "Email"), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS); body.addView(em, lp(FILL, WRAP, t = dp(24)))
        body.addView(big(t("Bayar", "Pay") + " RM${Pro.PRICE}", C.LAMP, C.NIGHT) {
            if (busy) return@big
            val e = em.text.toString().trim(); if (!android.util.Patterns.EMAIL_ADDRESS.matcher(e).matches()) { say(t("Semak email", "Check the email")); return@big }
            busy = true; hide(em); say(t("Sekejap…", "One moment…"))
            Pro.buy(this, e) { url, err -> busy = false; if (url != null) { say(t("Menunggu bayaran…", "Waiting for payment…")); try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (x: Exception) { say(t("Tiada pelayar", "No browser")) } } else say(fail(err ?: "")) }
        }, lp(FILL, WRAP, t = dp(12)))
        note = txt(if (Pro.waiting(this).isNotEmpty()) t("Menunggu bayaran…", "Waiting for payment…") else "", 15, C.LAMP).apply { gravity = Gravity.CENTER }; body.addView(note, lp(FILL, WRAP, t = dp(12)))
        body.addView(View(this), lp(1, 0, 1f))
        val co = field(t("Kod Pro / Promo", "Pro / promo code"), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS); body.addView(co, lp(FILL, WRAP, t = dp(24)))
        body.addView(big(t("Guna kod", "Use code"), C.CARD2, C.CREAM) {
            if (busy) return@big
            busy = true; hide(co); say(t("Sekejap…", "One moment…")); Pro.check(this, co.text.toString()) { s -> busy = false; if (s == "paid") draw() else say(fail(s)) }
        }, lp(FILL, WRAP, t = dp(12)))
    }
    private fun fail(s: String) = when (s) { "none", "email" -> if (s == "none") t("Kod salah", "Wrong code") else t("Semak email", "Check the email"); "pending" -> t("Belum dibayar", "Not paid yet"); "full" -> t("Kod sudah penuh", "Code is used up"); "many" -> t("Cuba esok", "Try tomorrow"); "net" -> t("Tiada internet", "No internet"); else -> t("Gagal · Cuba lagi", "Failed · Try again") }
    private fun hide(v: View) { getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(v.windowToken, 0) }
    /* back from the payment page: ask until it is paid */
    private val poll = object : Runnable { override fun run() { if (!visible) return; if (!busy) Pro.sweep(this@ProActivity) { if (!isFinishing) draw() }
        main.postDelayed(this, 5000) } }
    override fun onStart() { super.onStart(); visible = true; main.post(poll) }
    override fun onStop() { super.onStop(); visible = false; main.removeCallbacks(poll) }
}

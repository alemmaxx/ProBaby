package com.probaby.app

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {
    override fun onResume() {
        super.onResume()
        // the video has just become the small window: this page was only uncovered, not opened by anyone
        if (ParentActivity.justFloated()) { moveTaskToBack(true); return }
        if (intent.getBooleanExtra("home", false)) { intent.removeExtra("home"); draw(); return }
        // already running: go straight back to it
        if (BabyService.inst != null) { startActivity(Intent(this, BabyActivity::class.java)); return }
        if (ParentService.inst != null) { startActivity(Intent(this, ParentActivity::class.java)); return }
        if (Boot.behind(this)) { startActivity(Intent(this, BabyActivity::class.java)); return }
        draw(); Pro.again(this)
    }
    override fun onCreate(b: Bundle?) { super.onCreate(b); Lang.en = Prefs(this).en; draw(); Pro.sweep(this) { if (!isFinishing) draw() }; if (BabyService.inst == null && ParentService.inst == null) Update.check(this) { n -> fresh = n; if (!isFinishing) draw() } }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); setIntent(i) }
    private var fresh: Update.New? = null; private var busy = false

    /* one job at a time: a running page is opened again instead of starting the other */
    private fun page(a: Class<*>) = startActivity(Intent(this, if (BabyService.inst != null) BabyActivity::class.java else if (ParentService.inst != null) ParentActivity::class.java else a))
    private fun draw() {
        val p = Prefs(this); val r = col().apply { setPadding(dp(24), dp(16), dp(24), dp(20)) }
        r.background = Sky(this, true); window.statusBarColor = Sky.TOP; window.navigationBarColor = Sky.CLOUD
        val lang = txt("BM | EN", 14, C.CREAM, true).apply { text = if (p.en) "BM  |  [EN]" else "[BM]  |  EN"; setPadding(dp(14), dp(12), dp(14), dp(12)); setOnClickListener { p.en = !p.en; draw() } }
        r.addView(row().apply { addView(planChip().apply { setOnClickListener { agreed(ProActivity::class.java) { startActivity(Intent(context, ProActivity::class.java)) } } }); addView(View(context), lp(0, 1, 1f)); addView(lang) }, lp(FILL, WRAP))
        r.addView(View(this), lp(1, 0, 0.6f))
        r.addView(icon(R.drawable.ic_fg).apply { imageTintList = null; scaleX = 1.5f; scaleY = 1.5f }, lp(dp(110), dp(110)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        r.addView(txt("ProBaby", 34, C.CREAM, true).apply { gravity = Gravity.CENTER }, lp(FILL, WRAP))
        r.addView(txt(t("Telefon ini untuk?", "This phone is for?"), 16, C.CREAM).apply { gravity = Gravity.CENTER }, lp(FILL, WRAP, t = dp(6)))
        r.addView(View(this), lp(1, 0, 0.5f))
        r.addView(card(R.drawable.ic_baby, t("Bayi", "Baby"), t("Letak di bilik bayi", "Stays in the baby's room"), C.LAMP, C.NIGHT) { agreed(BabyActivity::class.java) { page(SetupActivity.baby(this)) } }, lp(FILL, WRAP))
        r.addView(card(R.drawable.ic_parent, t("Ibu Bapa", "Parent"), t("Bersama anda", "Stays with you"), C.CARD2, C.CREAM) { agreed(ParentActivity::class.java) { page(ParentActivity::class.java) } }, lp(FILL, WRAP, t = dp(14)))
        if (BabyService.inst == null && ParentService.inst == null) fresh?.let { n ->
            lateinit var b: android.widget.TextView
            b = big(t("Kemas kini", "Update") + " (${n.mb} MB)", C.MINT, C.NIGHT) { if (!busy) { busy = true
                Update.get(this, n, { p -> b.text = t("Memuat turun…", "Downloading…") + " $p%" }, { ok -> busy = false; b.text = if (ok) t("Tekan Install", "Tap Install") else t("Gagal · Cuba lagi", "Failed · Try again") }) } }
            r.addView(b, lp(FILL, WRAP, t = dp(18)))
        }
        r.addView(View(this), lp(1, 0, 1.5f))
        r.addView(txt(t("Tetap jenguk bayi anda", "Keep checking on your baby"), 13, Sky.INK, true).apply { gravity = Gravity.CENTER }, lp(FILL, WRAP))
        r.addView(txt(t("Terma & Privasi", "Terms & Privacy"), 13, Sky.INK, true).apply { gravity = Gravity.CENTER; setPadding(dp(12), dp(8), dp(12), dp(4)); paintFlags = paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG; setOnClickListener { startActivity(Intent(context, TermsActivity::class.java)) } }, lp(WRAP, WRAP).apply { gravity = Gravity.CENTER_HORIZONTAL })
        r.addView(txt("v" + packageManager.getPackageInfo(packageName, 0).versionName, 12, Sky.INK).apply { gravity = Gravity.CENTER }, lp(FILL, WRAP, t = dp(6)))
        setContentView(r)
        androidx.core.view.WindowCompat.getInsetsController(window, r).isAppearanceLightNavigationBars = true   // only after the page exists
    }
    private fun card(ic: Int, a: String, b: String, bg: Int, fg: Int, on: () -> Unit): LinearLayout = row().apply {
        background = tapBox(bg, 26); setPadding(dp(22), dp(22), dp(22), dp(22)); setOnClickListener { on() }
        addView(icon(ic, fg), lp(dp(44), dp(44)))
        addView(col().apply { addView(txt(a, 22, fg, true)); addView(txt(b, 14, fg).apply { alpha = .8f }) }, lp(0, WRAP, 1f, l = dp(18)))
    }
}

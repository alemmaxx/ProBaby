package com.probaby.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

/* Before the baby phone starts: the few things the phone must allow. One button opens each page in turn; once per phone. */
class SetupActivity : AppCompatActivity() {
    private class Step(val name: String, val ok: () -> Boolean, val open: () -> Unit)
    private val tried = HashSet<Int>(); private var at = -1; private var asked = 0
    private val steps by lazy { ArrayList<Step>().apply {
        add(Step(t("Kamera & mikrofon", "Camera & microphone"), { seesAndHears(this@SetupActivity) }) { if (asked++ < 2) requestPermissions(NEED, 1) else try { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) } catch (e: Exception) {} })
        add(Step(t("Jalan sepanjang malam", "Runs all night"), { !Stay.risk(this@SetupActivity) }) { Stay.fix(this@SetupActivity) })
        add(Step(t("Hidup semula sendiri", "Restarts by itself"), { Boot.allowed(this@SetupActivity) }) { Boot.fix(this@SetupActivity) })
        if (Boot.maker(this@SetupActivity)) add(Step("Autostart", { !Boot.maker(this@SetupActivity) }) { Boot.fix(this@SetupActivity) })
        if (Boot.sleeper(this@SetupActivity)) add(Step(t("Jangan bekukan app", "Don't freeze the app"), { !Boot.sleeper(this@SetupActivity) }) { sleep() })
    } }
    /* stays open behind the settings, so the words are there again on the way back */
    private fun sleep() { val d = androidx.appcompat.app.AlertDialog.Builder(this, androidx.appcompat.R.style.Theme_AppCompat_Dialog_Alert).setTitle(t("Matikan satu suis", "Turn off one switch"))
            .setMessage("Settings › Battery › Power saving management\n\nSleep standby optimisation → Off").setPositiveButton(t("Dah Off", "It's off")) { _, _ -> Prefs(this).sleepOff = true; draw(); next() }
            .setNeutralButton(t("Buka tetapan", "Open settings"), null).show()
        d.getButton(android.content.DialogInterface.BUTTON_NEUTRAL).setOnClickListener { Boot.power(this) } }
    override fun onCreate(b: Bundle?) { super.onCreate(b); Lang.en = Prefs(this).en; tried.addAll(b?.getIntegerArrayList("tried") ?: emptyList()) }
    override fun onSaveInstanceState(o: Bundle) { super.onSaveInstanceState(o); o.putIntegerArrayList("tried", ArrayList(tried)) }
    private fun next() { val i = steps.indexOfFirst { !it.ok() }; if (i < 0) { done(); return }; at = i; tried.add(i); Stay.again(); steps[i].open() }
    private fun done() { if (BabyService.inst == null) startActivity(Intent(this, BabyActivity::class.java)); finish() }
    /* back from a page with its switch on: the next one opens by itself */
    override fun onResume() { super.onResume(); Stay.again(); val was = at; at = -1; draw()
        if (was >= 0 && steps[was].ok()) page.postDelayed({ if (!isFinishing && hasWindowFocus()) next() }, 700) }
    private lateinit var page: View
    private fun draw() {
        val r = col().apply { background = Sky(context, false); setPadding(dp(22), dp(16), dp(22), dp(20)) }; page = r; window.statusBarColor = Sky.TOP
        r.addView(row().apply { addView(backArrow { finish() }); addView(txt(t("Sediakan telefon", "Set up phone"), 22, C.CREAM, true)) }, lp(FILL, WRAP))
        r.addView(txt(t("Sekali saja, supaya kamera tak terhenti", "Just once, so the camera never stops"), 15, C.SOFT), lp(FILL, WRAP, t = dp(14), b = dp(8)))
        steps.forEachIndexed { i, s -> val ok = s.ok(); r.addView(row().apply { background = box(C.CARD, 16); setPadding(dp(16), dp(16), dp(16), dp(16)); alpha = if (ok) 0.75f else 1f
            addView(txt(if (ok) "✓" else "${i + 1}", 18, if (ok) C.MINT else C.LAMP, true).apply { gravity = Gravity.CENTER }, lp(dp(30), WRAP)); addView(txt(s.name, 17, C.CREAM, true), lp(0, WRAP, 1f, l = dp(8))) }, lp(FILL, WRAP, t = dp(10))) }
        r.addView(View(this), lp(1, 0, 1f))
        val left = steps.count { !it.ok() }
        r.addView(big(if (left == 0) t("Mula kamera", "Start camera") else t("Hidupkan", "Switch on") + " (${steps.size - left + 1}/${steps.size})", C.LAMP, C.NIGHT) { next() }, lp(FILL, WRAP))
        // a phone that will not let a switch be turned on must not lock anybody out; the camera itself is always needed
        if (left > 0 && seesAndHears(this) && steps.indices.all { steps[it].ok() || it in tried }) r.addView(txt(t("Teruskan juga", "Continue anyway"), 14, C.SOFT).apply { gravity = Gravity.CENTER; setPadding(0, dp(14), 0, dp(4)); setOnClickListener { done() } }, lp(FILL, WRAP))
        setContentView(r)
    }
    companion object {
        private val NEED = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
        fun seesAndHears(c: Context) = NEED.all { ContextCompat.checkSelfPermission(c, it) == PackageManager.PERMISSION_GRANTED }
        /* where "Baby" leads: first here, and only when all is allowed to the camera */
        fun baby(c: Context): Class<*> = if (BabyService.inst == null && (!seesAndHears(c) || Boot.steps(c) > 0)) SetupActivity::class.java else BabyActivity::class.java
    }
}

package com.probaby.app

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.MediaController
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.widget.VideoView
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/* On the parent's phone: recording choices and the list of recordings kept on the baby phone */
class RecActivity : AppCompatActivity() {
    private lateinit var modes: LinearLayout; private lateinit var sizes: LinearLayout; private lateinit var zone: TextView; private lateinit var info: TextView; private lateinit var list: LinearLayout; private lateinit var root: FrameLayout
    private var link: Link? = null; private var clips: List<kotlin.Pair<String, Long>>? = null; private var limit = 60
    private var getting: String? = null; private var out: FileOutputStream? = null; private var got = 0L; private var player: View? = null; private var visible = false; private var dialing = false
    private val cache get() = File(cacheDir, "clip.mp4")

    override fun onCreate(b: Bundle?) {
        super.onCreate(b); Lang.en = Prefs(this).en
        root = FrameLayout(this); val r = col().apply { setPadding(dp(18), dp(16), dp(18), 0) }
        r.addView(txt(t("Rakaman", "Recordings"), 24, C.CREAM, true))
        r.addView(txt(t("Penggera: suara bayi sahaja", "Alarm: baby's voice only"), 14, C.SOFT), lp(FILL, WRAP, t = dp(2), b = dp(12)))
        modes = row(); r.addView(modes, lp(FILL, WRAP)); sizes = row(); r.addView(sizes, lp(FILL, WRAP, t = dp(8)))
        zone = txt(t("Pilih kawasan katil", "Choose the bed area"), 15, C.LAMP, true).apply { gravity = Gravity.CENTER; background = tapBox(C.CARD, 14); minHeight = dp(48); setOnClickListener { startActivity(Intent(this@RecActivity, ParentActivity::class.java).putExtra("zone", true).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)) } }
        r.addView(zone, lp(FILL, WRAP, t = dp(8)))
        info = txt("", 14, C.SOFT); r.addView(info, lp(FILL, WRAP, t = dp(14), b = dp(8)))
        list = col(); r.addView(ScrollView(this).apply { addView(list) }, lp(FILL, 0, 1f))
        root.addView(r); setContentView(root)
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) { override fun handleOnBackPressed() { if (player != null) shut() else finish() } })
    }
    private fun chip(row: LinearLayout, s: String, on: Boolean, f: () -> Unit) = row.addView(txt(s, 13, if (on) C.NIGHT else C.CREAM, true).apply { gravity = Gravity.CENTER; background = tapBox(if (on) C.LAMP else C.CARD, 14); minHeight = dp(46); isSelected = on; setOnClickListener { f() } }, lp(0, FILL, 1f, l = dp(3), r = dp(3)))

    private fun change(m: Int, g: Int) { val s = ParentService.inst; if (s?.on == true) { s.rec(m, g); draw() } else Toast.makeText(this, if (Prefs(this).pair == null) t("Tambah kamera dulu", "Add a camera first") else t("Tidak bersambung", "Not connected"), Toast.LENGTH_SHORT).show() }
    private var drawn = ""
    private fun draw() {
        val s = ParentService.inst; val m = s?.recMode ?: 0; val g = s?.recGb ?: 5; val key = "$m $g ${s?.cool}"
        if (key != drawn) {
            drawn = key; modes.removeAllViews(); sizes.removeAllViews()
            listOf(t("Tutup", "Off"), t("Bunyi", "Sound"), t("Bunyi+Gerak", "Sound+Move"), t("Sentiasa", "Always")).forEachIndexed { i, x -> chip(modes, x, m == i) { change(i, g) } }
            for (x in intArrayOf(2, 5, 10)) chip(sizes, "$x GB", g == x) { change(m, x) }
            sizes.visibility = if (m == 0) View.GONE else View.VISIBLE; zone.visibility = if (m == 2 && s?.cool != true) View.VISIBLE else View.GONE
        }
        val c = clips
        val st = when (s?.recState ?: "") { "WRITING" -> t("Sedang merakam", "Recording now"); "FULL" -> t("Storan penuh", "Storage full"); "HOT" -> t("Panas · rakaman berhenti", "Hot · recording paused"); else -> "" }
        info.text = when {
            getting != null -> t("Memuat turun…", "Loading…") + " " + pct + "%"
            s == null || !s.on -> t("Tidak bersambung", "Not connected")
            s.isFar -> t("WiFi rumah sahaja", "Home WiFi only")
            c == null -> t("Membuka…", "Opening…")
            st.isNotEmpty() -> st
            m == 2 && s.cool -> t("Mod Sejuk · gerak tidak dirakam", "Cool mode · no movement")
            c.isEmpty() -> t("Belum ada rakaman", "No recordings yet")
            else -> "${c.size} " + t("rakaman", "recordings")
        }
    }
    private var pct = 0
    private fun rows() {
        list.removeAllViews(); val c = clips ?: return
        val inp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US); val day = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
        c.take(limit).forEach { (n, z) ->
            val d = try { inp.parse(n.take(15)) } catch (e: Exception) { null } ?: Date()
            val time = (if (n.startsWith(day)) t("Hari ini", "Today") else SimpleDateFormat("d/M", Locale.US).format(d)) + " " + SimpleDateFormat("HH:mm", Locale.US).format(d)
            val (ic, what) = when { "-cry" in n -> R.drawable.ic_ear to t("Menangis", "Crying"); "-move" in n -> R.drawable.ic_baby to t("Bergerak", "Moving"); else -> R.drawable.ic_rec to t("Rakaman", "Recording") }
            list.addView(row().apply { background = tapBox(C.CARD, 16); setPadding(dp(14), dp(12), dp(14), dp(12)); contentDescription = "$what $time"; setOnClickListener { fetch(n) }
                addView(icon(ic, if ("-cry" in n) C.LAMP else C.MINT), lp(dp(24), dp(24)))
                addView(col().apply { addView(txt(what, 16, C.CREAM, true)); addView(txt("$time · ${"%.1f".format(z / 1e6)} MB", 13, C.SOFT)) }, lp(0, WRAP, 1f, l = dp(14)))
                if (Clips.kept(n)) addView(icon(R.drawable.ic_star, C.LAMP), lp(dp(20), dp(20))) }, lp(FILL, WRAP, b = dp(8)))
        }
        if (c.size > limit) list.addView(big(t("Lagi", "More"), C.CARD2, C.CREAM) { limit += 60; rows() }, lp(FILL, WRAP, b = dp(16)))
    }

    /* its own line to the baby phone, so the live sound is not disturbed */
    private fun dial() {
        val s = ParentService.inst ?: return; val p = Prefs(this).pair ?: return
        if (link != null || dialing || !s.on || s.isFar) return
        dialing = true
        Thread({
            val k = Socket(); try { k.connect(InetSocketAddress(p.ip, p.port), 3000) } catch (e: Exception) { runOnUiThread { dialing = false }; return@Thread }
            val l = Link(k, false, Wire.unb64(p.key), { l, _ -> l.send(JSONObject().put("t", "list")) }, { l, j -> runOnUiThread { msg(l, j) } }, { l -> runOnUiThread { if (link === l) { link = null; stopGet() } } }, "file")
            runOnUiThread { dialing = false; if (visible) { link = l; l.start() } else l.close() }
        }, "pb-files").start()
    }
    private fun msg(l: Link, j: JSONObject) {
        if (link !== l) return
        when (j.optString("t")) {
            "list" -> { val a = j.getJSONArray("a"); clips = (0 until a.length()).map { a.getJSONObject(it) }.map { it.optString("n") to it.optLong("s") }.filter { Clips.ok(it.first) }; rows(); draw() }
            "gone" -> { stopGet(); l.send(JSONObject().put("t", "list")) }
            "chunk" -> { val n = j.optString("n"); if (n != getting || j.optLong("o") != got) return
                val d = java.util.Base64.getDecoder().decode(j.optString("d")); try { out?.write(d) } catch (e: Exception) { stopGet(); return }
                got += d.size; val z = j.optLong("z"); pct = if (z > 0) (got * 100 / z).toInt() else 100
                if (got >= z || d.isEmpty()) { stopGet(); play(n) } else l.send(JSONObject().put("t", "get").put("n", n).put("o", got)); draw() }
        }
    }
    private fun fetch(n: String) {
        val l = link; if (getting != null) return
        if (l == null) { Toast.makeText(this, t("Tidak bersambung", "Not connected"), Toast.LENGTH_SHORT).show(); return }
        out = FileOutputStream(cache); got = 0; pct = 0; getting = n; l.send(JSONObject().put("t", "get").put("n", n).put("o", 0)); draw()
    }
    private fun stopGet() { try { out?.close() } catch (e: Exception) {}; out = null; getting = null }
    private fun play(n: String) {
        shut()
        val v = VideoView(this); val box = FrameLayout(this)
        val p = col().apply { setBackgroundColor(C.NIGHT); setPadding(dp(14), dp(14), dp(14), dp(14)); isClickable = true; addView(box, lp(FILL, 0, 1f)) }
        box.addView(v, FrameLayout.LayoutParams(FILL, WRAP, Gravity.CENTER))
        val b = row(); fun add(i: Int, s: String, f: () -> Unit) = b.addView(IconBtn(this, i, s, f), lp(0, WRAP, 1f, l = dp(4), r = dp(4)))
        add(R.drawable.ic_star, if (Clips.kept(n)) t("Lepas", "Unkeep") else t("Simpan", "Keep")) { link?.send(JSONObject().put("t", "keep").put("n", n)); Toast.makeText(this, if (Clips.kept(n)) t("Auto padam", "Auto delete") else t("Tidak akan dipadam", "Will not be removed"), Toast.LENGTH_SHORT).show(); shut() }
        add(R.drawable.ic_stop, t("Padam", "Delete")) { ask(t("Padam rakaman ini?", "Delete this recording?"), t("Padam", "Delete")) { link?.send(JSONObject().put("t", "del").put("n", n)); shut() } }
        add(R.drawable.ic_moon, t("Tutup", "Close")) { shut() }
        p.addView(b, lp(FILL, WRAP, t = dp(12))); root.addView(p, FrameLayout.LayoutParams(FILL, FILL)); player = p
        v.setMediaController(MediaController(this).apply { setAnchorView(box) }); v.setOnErrorListener { _, _, _ -> Toast.makeText(this, t("Rakaman rosak", "Recording is damaged"), Toast.LENGTH_SHORT).show(); shut(); true }
        v.setVideoPath(cache.path); v.start()
    }
    private fun shut() { player?.let { root.removeView(it) }; player = null }
    private var n = 0
    private val poll = object : Runnable { override fun run() { if (!visible) return; draw(); dial(); link?.send(JSONObject().put("t", "ping")); if (++n % 5 == 0 && getting == null) link?.send(JSONObject().put("t", "list")); root.postDelayed(this, 1500) } }
    override fun onStart() { super.onStart(); visible = true; root.post(poll) }
    override fun onStop() { super.onStop(); visible = false; root.removeCallbacks(poll); link?.close(); link = null; stopGet(); shut(); cache.delete() }
}

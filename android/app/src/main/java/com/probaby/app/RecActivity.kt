package com.probaby.app

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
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
        r.addView(titleBar(t("Rakaman", "Recordings")))
        info = txt("", 14, C.SOFT); r.addView(info, lp(FILL, WRAP, t = dp(2), b = dp(10)))
        val all = col(); modes = row(); all.addView(modes, lp(FILL, WRAP)); sizes = row(); all.addView(sizes, lp(FILL, WRAP, t = dp(8)))
        zone = txt(t("Pilih kawasan katil", "Choose the bed area"), 15, C.LAMP, true).apply { gravity = Gravity.CENTER; background = tapBox(C.CARD, 14); minHeight = dp(48); setOnClickListener { startActivity(Intent(this@RecActivity, ParentActivity::class.java).putExtra("zone", true).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)) } }
        all.addView(zone, lp(FILL, WRAP, t = dp(8)))
        list = col(); all.addView(list, lp(FILL, WRAP, t = dp(14), b = dp(16))); r.addView(ScrollView(this).apply { addView(all); isVerticalScrollBarEnabled = false }, lp(FILL, 0, 1f))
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
            getting != null -> (if (getting in saves) t("Menyimpan…", "Saving…") else t("Memuat turun…", "Loading…")) + " " + pct + "%"
            s == null || !s.on -> t("Tidak bersambung", "Not connected")
            c == null && s.babyVersion in 1 until Update.code(this) -> t("Kemas kini telefon bayi", "Update the baby phone")
            c == null -> t("Membuka…", "Opening…")
            st.isNotEmpty() -> st
            m == 2 && s.cool -> t("Mod Sejuk · gerak tidak dirakam", "Cool mode · no movement")
            c.isEmpty() -> t("Belum ada rakaman", "No recordings yet")
            else -> "${c.size} " + t("rakaman", "recordings")
        }
    }
    private var pct = 0
    /* the gallery: two in a row, tap to watch, arrow to save on this phone */
    private fun rows() {
        list.removeAllViews(); pics.clear(); val c = clips ?: return
        val inp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US); val day = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
        val h = ((resources.displayMetrics.widthPixels - dp(46)) / 2 * 1.15f).toInt()
        c.take(limit).chunked(2).forEach { two ->
            val line = row()
            two.forEachIndexed { at, (n, z) ->
                val d = try { inp.parse(n.take(15)) } catch (e: Exception) { null } ?: Date()
                val time = (if (n.startsWith(day)) t("Hari ini", "Today") else SimpleDateFormat("d/M", Locale.US).format(d)) + " " + SimpleDateFormat("HH:mm", Locale.US).format(d)
                val (ic, what) = when { "-cry" in n -> R.drawable.ic_ear to t("Menangis", "Crying"); "-move" in n -> R.drawable.ic_baby to t("Bergerak", "Moving"); else -> R.drawable.ic_rec to t("Rakaman", "Recording") }
                val im = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }; val len = txt("", 12, C.CREAM, true).apply { background = box(0xAA000000.toInt(), 6); setPadding(dp(6), dp(2), dp(6), dp(2)); visibility = View.GONE }
                val top = FrameLayout(this).apply { background = box(C.NIGHT, 12); clipToOutline = true
                    addView(icon(ic, if ("-cry" in n) C.LAMP else C.MINT), FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER)); addView(im, FrameLayout.LayoutParams(FILL, FILL))
                    addView(len, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(6), dp(6)) })
                    if (Clips.kept(n)) addView(icon(R.drawable.ic_star, C.LAMP), FrameLayout.LayoutParams(dp(22), dp(22), Gravity.TOP or Gravity.END).apply { setMargins(0, dp(6), dp(6), 0) }) }
                val done = base(n) in saved
                val save = icon(if (done) R.drawable.ic_ok else R.drawable.ic_save, if (done) C.MINT else C.LAMP).apply { setPadding(dp(12), dp(12), dp(12), dp(12)); isClickable = true; contentDescription = t("Simpan", "Save") + " $what $time"; setOnClickListener { save(n) } }
                line.addView(col().apply { background = tapBox(C.CARD, 16); setPadding(dp(6), dp(6), dp(6), 0); contentDescription = "$what $time"; setOnClickListener { fetch(n) }
                    addView(top, lp(FILL, h))
                    addView(row().apply { gravity = Gravity.CENTER_VERTICAL; addView(col().apply { addView(txt(what, 14, C.CREAM, true).apply { maxLines = 1 }); addView(txt("$time · ${"%.1f".format(z / 1e6)} MB", 11, C.SOFT).apply { maxLines = 1 }) }, lp(0, WRAP, 1f, l = dp(6))); addView(save, lp(dp(46), dp(46))) }) },
                    lp(0, WRAP, 1f, l = if (at == 1) dp(5) else 0, r = if (at == 0) dp(5) else 0))
                pics[n] = im to len; thumbFile(n)?.let { show(n, it) }
            }
            if (two.size == 1) line.addView(View(this), lp(0, dp(1), 1f, l = dp(5)))
            list.addView(line, lp(FILL, WRAP, b = dp(10)))
        }
        if (c.size > limit) list.addView(big(t("Lagi", "More"), C.CARD2, C.CREAM) { limit += 60; rows() }, lp(FILL, WRAP, b = dp(16)))
        nextThumb()
    }
    private val pics = HashMap<String, kotlin.Pair<ImageView, TextView>>(); private var asked: String? = null; private var askedAt = 0L; private val noThumb = HashSet<String>()
    private fun base(n: String) = n.replace("-k.mp4", "").replace(".mp4", "")
    /* small pictures are kept on this phone, so each is fetched only once */
    private val thumbs by lazy { File(cacheDir, "th/" + Integer.toHexString((Prefs(this).pair?.id ?: "").hashCode())).apply { mkdirs() } }
    private fun thumbFile(n: String) = thumbs.list()?.firstOrNull { it.startsWith(base(n) + ".") }?.let { File(thumbs, it) }
    private fun show(n: String, f: File) { val (im, len) = pics[n] ?: return; val sec = f.name.split(".").getOrNull(1)?.toLongOrNull() ?: 0
        im.setImageBitmap(android.graphics.BitmapFactory.decodeFile(f.path)); len.text = "%d:%02d".format(Locale.US, sec / 60, sec % 60); len.visibility = View.VISIBLE }
    private fun nextThumb() {
        val now = android.os.SystemClock.elapsedRealtime(); if (getting != null || !can) return
        asked?.let { if (now - askedAt < 6000) return; noThumb.add(it); asked = null }
        val n = clips?.take(limit)?.map { it.first }?.firstOrNull { it !in noThumb && thumbFile(it) == null } ?: return
        asked = n; askedAt = now; tell(JSONObject().put("t", "thumb").put("n", n))
    }

    /* ---- save in this phone's gallery ---- */
    private val saves = LinkedHashSet<String>(); private val sp by lazy { getSharedPreferences("saved", 0) }; private val saved get() = sp.all.keys
    private val perm = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok -> if (ok) wish?.let { save(it) } }; private var wish: String? = null
    private fun save(n: String) {
        if (android.os.Build.VERSION.SDK_INT < 29 && androidx.core.content.ContextCompat.checkSelfPermission(this, android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != 0) { wish = n; perm.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE); return }
        if (have == n && getting == null) { store(n); return }
        if (!can) { Toast.makeText(this, t("Tidak bersambung", "Not connected"), Toast.LENGTH_SHORT).show(); return }
        saves.add(n); if (getting == null) load(n)
    }
    private fun store(n: String) {
        saves.remove(n); val name = "ProBaby-" + base(n).take(15) + ".mp4"; val src = File(cacheDir, "save.mp4")
        try { cache.copyTo(src, true) } catch (e: Exception) { failed(); return }
        Thread({
            val ok = try {
                if (android.os.Build.VERSION.SDK_INT >= 29) {
                    val v = android.content.ContentValues().apply { put(android.provider.MediaStore.Video.Media.DISPLAY_NAME, name); put(android.provider.MediaStore.Video.Media.MIME_TYPE, "video/mp4"); put(android.provider.MediaStore.Video.Media.RELATIVE_PATH, "Movies/ProBaby"); put(android.provider.MediaStore.Video.Media.IS_PENDING, 1) }
                    val u = contentResolver.insert(android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v)!!
                    try { contentResolver.openOutputStream(u)!!.use { o -> src.inputStream().use { it.copyTo(o) } }; v.clear(); v.put(android.provider.MediaStore.Video.Media.IS_PENDING, 0); contentResolver.update(u, v, null, null); true } catch (e: Exception) { contentResolver.delete(u, null, null); false }
                } else { @Suppress("DEPRECATION") val f = File(File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_MOVIES), "ProBaby").apply { mkdirs() }, name); src.copyTo(f, true); android.media.MediaScannerConnection.scanFile(this, arrayOf(f.path), null, null); true }
            } catch (e: Exception) { false }
            src.delete(); runOnUiThread { if (ok) { sp.edit().putBoolean(base(n), true).apply(); Toast.makeText(this, t("Disimpan dalam Galeri", "Saved to Gallery"), Toast.LENGTH_SHORT).show(); if (!isDestroyed) rows() } else failed() }
        }, "pb-save").start()
    }
    private fun failed() = Toast.makeText(this, t("Gagal simpan", "Could not save"), Toast.LENGTH_SHORT).show()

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
    /* at home a line of its own; on mobile data the live line */
    private val far get() = ParentService.inst?.let { it.on && it.isFar } == true
    private val can get() = link != null || far
    private fun tell(j: JSONObject) { val l = link; if (l != null) l.send(j) else if (far) ParentService.inst?.file(j) }
    private fun msg(l: Link?, j: JSONObject) {
        if (link !== l || !visible) return
        when (j.optString("t")) {
            "list" -> { val a = j.getJSONArray("a"); val new = (0 until a.length()).map { a.getJSONObject(it) }.map { it.optString("n") to it.optLong("s") }.filter { Clips.ok(it.first) }
                if (new != clips) { clips = new; val live = new.map { base(it.first) }.toSet(); thumbs.listFiles()?.forEach { if (it.name.substringBefore(".") !in live) it.delete() }; rows() }; draw() }
            "gone" -> { saves.remove(j.optString("n")); if (asked == j.optString("n")) asked = null; if (getting == j.optString("n")) stopGet(); tell(JSONObject().put("t", "list")) }
            "thumb" -> { val n = j.optString("n"); if (n != asked) return; asked = null
                val d = try { java.util.Base64.getDecoder().decode(j.optString("d")) } catch (e: Exception) { ByteArray(0) }
                if (d.isEmpty()) noThumb.add(n) else { val f = File(thumbs, base(n) + "." + j.optLong("s") + ".jpg"); try { f.writeBytes(d); show(n, f) } catch (e: Exception) { noThumb.add(n) } }; nextThumb() }
            "chunk" -> { val n = j.optString("n"); if (n != getting || j.optLong("o") != got) return
                val d = java.util.Base64.getDecoder().decode(j.optString("d")); try { out?.write(d) } catch (e: Exception) { stopGet(); return }
                got += d.size; heardAt = android.os.SystemClock.elapsedRealtime(); val z = j.optLong("z"); pct = if (z > 0) (got * 100 / z).toInt() else 100
                if (got >= z || d.isEmpty()) { stopGet(); have = n; if (n in saves) store(n) else play(n); saves.firstOrNull()?.let { load(it) } ?: nextThumb() } else more(n); draw() }
        }
    }
    private var have: String? = null; private var heardAt = 0L
    private fun more(n: String) = tell(JSONObject().put("t", "get").put("n", n).put("o", got).put("m", if (link != null) 90_000 else 40_000))
    private fun fetch(n: String) {
        if (getting != null) return
        if (have == n) { play(n); return }
        if (!can) { Toast.makeText(this, t("Tidak bersambung", "Not connected"), Toast.LENGTH_SHORT).show(); return }
        load(n)
    }
    private fun load(n: String) { have = null; out = FileOutputStream(cache); got = 0; pct = 0; getting = n; heardAt = android.os.SystemClock.elapsedRealtime(); more(n); draw() }
    private fun stopGet() { try { out?.close() } catch (e: Exception) {}; out = null; getting = null }
    private fun play(n: String) {
        shut()
        val v = VideoView(this); val box = FrameLayout(this)
        val p = col().apply { setBackgroundColor(C.NIGHT); setPadding(dp(14), dp(14), dp(14), dp(14)); isClickable = true; addView(box, lp(FILL, 0, 1f)) }
        box.addView(v, FrameLayout.LayoutParams(FILL, WRAP, Gravity.CENTER))
        val b = row(); fun add(i: Int, s: String, f: () -> Unit) = b.addView(IconBtn(this, i, s, f), lp(0, WRAP, 1f, l = dp(4), r = dp(4)))
        add(R.drawable.ic_save, t("Simpan", "Save")) { save(n) }
        add(R.drawable.ic_star, if (Clips.kept(n)) t("Lepas", "Unkeep") else t("Kekal", "Keep")) { tell(JSONObject().put("t", "keep").put("n", n)); Toast.makeText(this, if (Clips.kept(n)) t("Auto padam", "Auto delete") else t("Tidak akan dipadam", "Will not be removed"), Toast.LENGTH_SHORT).show(); shut() }
        add(R.drawable.ic_bin, t("Padam", "Delete")) { ask(t("Padam rakaman ini?", "Delete this recording?"), t("Padam", "Delete")) { tell(JSONObject().put("t", "del").put("n", n)); shut() } }
        add(R.drawable.ic_moon, t("Tutup", "Close")) { shut() }
        p.addView(b, lp(FILL, WRAP, t = dp(12))); root.addView(p, FrameLayout.LayoutParams(FILL, FILL)); player = p
        v.setMediaController(MediaController(this).apply { setAnchorView(box) }); v.setOnErrorListener { _, _, _ -> Toast.makeText(this, t("Rakaman rosak", "Recording is damaged"), Toast.LENGTH_SHORT).show(); shut(); true }
        v.setVideoPath(cache.path); v.start()
    }
    private fun shut() { player?.let { root.removeView(it) }; player = null }
    private var n = 0
    private val poll = object : Runnable { override fun run() { if (!visible) return
        ParentService.inst?.let { it.onFile = { j -> if (link == null) msg(null, j) } }
        if (getting != null && android.os.SystemClock.elapsedRealtime() - heardAt > 20_000) { stopGet(); saves.clear(); Toast.makeText(this@RecActivity, t("Talian putus", "Connection lost"), Toast.LENGTH_SHORT).show() }
        draw(); dial(); link?.send(JSONObject().put("t", "ping"))
        if (getting == null) { if (++n % (if (link != null) 5 else 20) == 0 || clips == null) tell(JSONObject().put("t", "list")); nextThumb() }   // on data: ask less often
        root.postDelayed(this, 1500) } }
    override fun onStart() { super.onStart(); visible = true; root.post(poll) }
    override fun onStop() { super.onStop(); visible = false; root.removeCallbacks(poll); ParentService.inst?.onFile = null; link?.close(); link = null; stopGet(); saves.clear(); asked = null; have = null; shut(); cache.delete() }
}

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
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/* On the parent's phone: recording choices and the list of recordings kept on the baby phone */
class RecActivity : AppCompatActivity() {
    private lateinit var modes: LinearLayout; private lateinit var sizes: LinearLayout; private lateinit var info: TextView; private lateinit var list: LinearLayout; private lateinit var root: FrameLayout
    private lateinit var bar: LinearLayout
    private var link: Link? = null; private var clips: List<kotlin.Pair<String, Long>>? = null; private var limit = 60
    /* the list stays on this phone, so it can be seen (and what is copied here can be played) without the baby phone */
    private fun tag(id: String?) = Integer.toHexString((id ?: "").hashCode())
    private val tag by lazy { tag(Prefs(this).pair?.id) }; private val book by lazy { File(filesDir, "list-$tag.json") }
    private var fresh = false; private var lastMode = 0; private var lastGb = 5; private var quietGet = false
    private fun remember() { try { val s = ParentService.inst; if (s?.on == true) { lastMode = s.recMode; lastGb = s.recGb }
        book.writeText(JSONObject().put("m", lastMode).put("g", lastGb).put("a", org.json.JSONArray().apply { clips?.forEach { (n, z) -> put(JSONObject().put("n", n).put("s", z).put("l", lites[n] ?: 0)) } }).toString()) } catch (e: Exception) {} }
    private fun recall() {
        val mine = Prefs(this).cams().map { tag(it.pair.id) }.toSet() + tag        // cameras that were deleted leave nothing behind
        for (d in arrayOf("rec", "th")) File(filesDir, d).listFiles()?.forEach { if (it.name !in mine) it.deleteRecursively() }
        filesDir.listFiles()?.forEach { if (it.name.startsWith("list-") && it.name.removePrefix("list-").removeSuffix(".json") !in mine) it.delete() }
        try { val j = JSONObject(book.readText()); lastMode = j.optInt("m"); lastGb = j.optInt("g", 5); val a = j.getJSONArray("a"); clips = (0 until a.length()).map { a.getJSONObject(it) }.filter { Clips.ok(it.optString("n")) }.map { if (it.optLong("l") > 0) lites[it.optString("n")] = it.optLong("l"); it.optString("n") to it.optLong("s") } } catch (e: Exception) {}
        if (clips != null) rows()
    }
    private val lites = HashMap<String, Long>()       // recordings with a light copy, for mobile data
    private var getting: String? = null; private var part: Chunks? = null; private var player: View? = null; private var visible = false; private var dialing = false

    override fun onCreate(b: Bundle?) {
        super.onCreate(b); Lang.en = Prefs(this).en
        root = FrameLayout(this); val r = col().apply { setPadding(dp(18), dp(16), dp(18), 0) }
        r.addView(titleBar(t("Rakaman", "Recordings")))
        info = txt("", 14, C.SOFT); r.addView(info, lp(FILL, WRAP, t = dp(2), b = dp(10)))
        val all = col(); modes = row(); all.addView(modes, lp(FILL, WRAP)); sizes = row(); all.addView(sizes, lp(FILL, WRAP, t = dp(8)))
        bar = row(); all.addView(bar, lp(FILL, WRAP, t = dp(14)))
        list = col(); all.addView(list, lp(FILL, WRAP, t = dp(8), b = dp(16))); r.addView(ScrollView(this).apply { addView(all); isVerticalScrollBarEnabled = false }, lp(FILL, 0, 1f))
        root.addView(r); setContentView(root)
        recall()
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) { override fun handleOnBackPressed() { if (player != null) shut() else finish() } })
    }
    private fun chip(row: LinearLayout, s: String, on: Boolean, f: () -> Unit) = row.addView(txt(s, 12, if (on) C.NIGHT else C.CREAM, true).apply { gravity = Gravity.CENTER; background = tapBox(if (on) C.LAMP else C.CARD, 14); minHeight = dp(46); isSelected = on; setOnClickListener { f() } }, lp(0, FILL, 1f, l = dp(3), r = dp(3)))

    private fun change(m: Int, g: Int) { val s = ParentService.inst; if (s?.on == true) { s.rec(m, g); draw() } else Toast.makeText(this, if (Prefs(this).pair == null) t("Tambah kamera dulu", "Add a camera first") else t("Tidak bersambung", "Not connected"), Toast.LENGTH_SHORT).show() }
    private var drawn = ""
    private fun draw() {
        val s = ParentService.inst; val up = s?.on == true; if (up && s!!.recGb > 0) { if (s.recMode != lastMode || s.recGb != lastGb) { lastMode = s.recMode; lastGb = s.recGb; if (clips != null) remember() } }; val m = lastMode; val g = lastGb; val key = "$m $g $up"
        if (key != drawn) {
            drawn = key; modes.alpha = if (up) 1f else 0.45f; sizes.alpha = modes.alpha; modes.removeAllViews(); sizes.removeAllViews()
            // on = sound and movement; the phone does the rest
            chip(modes, t("Tutup", "Off"), m == 0) { change(0, g) }; chip(modes, t("Rakam auto", "Auto record"), m > 0) { change(2, g) }
            for (x in intArrayOf(2, 5, 10)) chip(sizes, "$x GB", g == x) { change(m, x) }
            sizes.visibility = if (m == 0) View.GONE else View.VISIBLE
        }
        waitTx?.text = part?.let { t("Memuatkan…", "Loading…") + " ${it.percent()}%" + if (far && getting?.let { g -> isLite(g) } == false) t("\nVideo besar · WiFi lebih laju", "\nBig video · faster on WiFi") else "" } ?: ""
        val c = clips
        val st = when (s?.recState ?: "") { "WRITING" -> t("Sedang merakam", "Recording now"); "FULL" -> t("Storan penuh", "Storage full"); "HOT" -> t("Panas · rakaman berhenti", "Hot · recording paused"); else -> "" }
        info.text = when {
            getting != null && !quietGet -> (if (getting in saves) t("Menyimpan…", "Saving…") else t("Memuat turun…", "Loading…")) + " " + (part?.percent() ?: 0) + "%"
            s == null || !s.on -> t("Tidak bersambung", "Not connected") + if (c.isNullOrEmpty()) "" else " · ${c.size} " + t("rakaman di telefon bayi", "recordings on the baby phone")
            c == null && s.babyVersion in 1 until Update.code(this) -> t("Kemas kini telefon bayi", "Update the baby phone")
            c == null -> t("Membuka…", "Opening…")
            st.isNotEmpty() -> st
            m == 2 && s.cool -> t("Panas · rakam tangisan sahaja", "Hot · records crying only")
            c.isEmpty() -> t("Belum ada rakaman", "No recordings yet")
            else -> "${c.size} " + t("rakaman", "recordings") + " · %.1f / $g GB".format(Locale.US, c.sumOf { it.second } / 1e9) + if (m > 0) t(" · yang lama dipadam auto", " · oldest auto-deleted") else ""
        }
    }
    /* the list, as in ProMultiCam: tick, picture, then Play, Save and Delete */
    private val ticked = LinkedHashSet<String>(); private val ticks = HashMap<String, android.widget.CheckBox>()
    private fun mini(ic: Int, label: String, about: String, color: Int, f: () -> Unit) = col().apply { gravity = Gravity.CENTER; background = tapBox(C.CARD2, 12); contentDescription = "$label $about"; setOnClickListener { f() }
        addView(icon(ic, color), lp(dp(20), dp(20))); addView(txt(label, 10, color).apply { maxLines = 1 }, lp(WRAP, WRAP, t = dp(2))) }
    private fun tools() {
        bar.removeAllViews(); val c = clips; bar.visibility = if (c.isNullOrEmpty()) View.GONE else View.VISIBLE; if (c.isNullOrEmpty()) return
        val every = ticked.size == c.size
        bar.addView(android.widget.CheckBox(this).apply { buttonTintList = android.content.res.ColorStateList.valueOf(C.LAMP); text = t("Semua", "All"); textSize = 15f; setTextColor(C.CREAM); minHeight = dp(46); isChecked = every
            contentDescription = t("Pilih semua", "Select all"); setOnClickListener { if (every) ticked.clear() else c.forEach { ticked.add(it.first) }; ticks.forEach { (n, b) -> b.isChecked = n in ticked }; tools() } }, lp(0, WRAP, 1f))
        if (ticked.isNotEmpty()) {
            fun b(s: String, col: Int, f: () -> Unit) = bar.addView(txt(s, 14, col, true).apply { gravity = Gravity.CENTER; background = tapBox(C.CARD2, 14); setPadding(dp(16), 0, dp(16), 0); setOnClickListener { f() } }, lp(WRAP, dp(46), l = dp(8)))
            b(t("Simpan", "Save") + " (${ticked.size})", C.LAMP) { val l = ticked.toList(); ticked.clear(); ticks.values.forEach { it.isChecked = false }; tools(); l.forEach { save(it) } }
            b(t("Padam", "Delete") + " (${ticked.size})", C.ROSE) { remove(ticked.toList()) }
        }
    }
    private fun remove(l: List<String>) {
        val k = l.count { Clips.kept(it) }
        ask((if (l.size == 1) t("Padam rakaman ini?", "Delete this recording?") else t("Padam ${l.size} rakaman?", "Delete ${l.size} recordings?")) + (if (k > 0) t(" ($k ditanda Kekal)", " ($k marked Keep)") else ""), t("Padam", "Delete")) {
            if (!can) { Toast.makeText(this, t("Tidak bersambung", "Not connected"), Toast.LENGTH_SHORT).show(); return@ask }
            saves.removeAll(l.toSet()); shut(); if (getting?.let { nm(it) } in l) stopGet(); wiped = -1; going.addAll(l); ticked.removeAll(l.toSet()); clips = clips?.filter { it.first !in going }; rows(); draw(); wipe(); if (getting == null) saves.firstOrNull()?.let { load(it) } }
    }
    private val going = LinkedHashSet<String>()
    private fun wipe() { if (going.isNotEmpty()) tell(JSONObject().put("t", "del").put("n", going.first()).put("a", org.json.JSONArray(going.toList()))) }
    private fun rows() {
        list.removeAllViews(); pics.clear(); ticks.clear(); val c = clips ?: return
        ticked.retainAll(c.map { it.first }.toSet()); tools()
        val inp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US); val day = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
        c.take(limit).forEach { (n, z) ->
            val d = try { inp.parse(n.take(15)) } catch (e: Exception) { null } ?: Date()
            val time = (if (n.startsWith(day)) t("Hari ini", "Today") else SimpleDateFormat("d/M", Locale.US).format(d)) + " " + SimpleDateFormat("HH:mm", Locale.US).format(d)
            val (ic, what) = when { "-cry" in n -> R.drawable.ic_ear to t("Menangis", "Crying"); "-move" in n -> R.drawable.ic_baby to t("Bergerak", "Moving"); else -> R.drawable.ic_rec to t("Rakaman", "Recording") }
            val about = "$what $time"
            val im = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }; val len = txt("", 10, C.CREAM, true).apply { background = box(0xAA000000.toInt(), 5); setPadding(dp(4), 0, dp(4), 0); visibility = View.GONE }
            val top = FrameLayout(this).apply { background = box(C.NIGHT, 10); clipToOutline = true
                addView(icon(ic, if ("-cry" in n) C.LAMP else C.MINT), FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER)); addView(im, FrameLayout.LayoutParams(FILL, FILL))
                addView(len, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(3), dp(3)) })
                if (Clips.kept(n)) addView(icon(R.drawable.ic_star, C.LAMP), FrameLayout.LayoutParams(dp(16), dp(16), Gravity.TOP or Gravity.START).apply { setMargins(dp(3), dp(3), 0, 0) }) }
            val tick = android.widget.CheckBox(this).apply { buttonTintList = android.content.res.ColorStateList.valueOf(C.LAMP); isChecked = n in ticked; contentDescription = t("Pilih", "Select") + " " + about; setOnClickListener { if (isChecked) ticked.add(n) else ticked.remove(n); tools() } }
            ticks[n] = tick; val done = base(n) in saved
            list.addView(row().apply { gravity = Gravity.CENTER_VERTICAL; background = tapBox(C.CARD, 16); setPadding(0, dp(8), dp(8), dp(8)); contentDescription = about; setOnClickListener { fetch(n) }
                addView(tick, lp(dp(36), dp(48))); addView(top, lp(dp(54), dp(66)))
                addView(col().apply { addView(txt(what, 14, C.CREAM, true).apply { maxLines = 1 }); addView(txt(time, 11, C.SOFT).apply { maxLines = 1 }); val here = whole(n).exists(); addView(txt("%.1f MB".format(Locale.US, z / 1e6) + if (here) t(" · sedia", " · ready") else "", 11, if (here) C.MINT else C.SOFT).apply { maxLines = 1 }) }, lp(0, WRAP, 1f, l = dp(8)))
                addView(mini(R.drawable.ic_play, t("Main", "Play"), about, C.CREAM) { fetch(n) }, lp(dp(46), dp(50), l = dp(4)))
                addView(mini(if (done) R.drawable.ic_ok else R.drawable.ic_save, t("Simpan", "Save"), about, if (done) C.MINT else C.LAMP) { save(n) }, lp(dp(46), dp(50), l = dp(4)))
                addView(mini(R.drawable.ic_bin, t("Padam", "Delete"), about, C.ROSE) { remove(listOf(n)) }, lp(dp(46), dp(50), l = dp(4))) }, lp(FILL, WRAP, b = dp(8)))
            pics[n] = im to len; thumbFile(n)?.let { show(n, it) }
        }
        if (c.size > limit) list.addView(big(t("Lagi", "More"), C.CARD2, C.CREAM) { limit += 60; rows() }, lp(FILL, WRAP, b = dp(16)))
        nextThumb()
    }
    private val pics = HashMap<String, kotlin.Pair<ImageView, TextView>>(); private var asked: String? = null; private var askedAt = 0L; private val noThumb = HashSet<String>()
    private fun base(n: String) = n.replace("-k.mp4", "").replace(".mp4", "")
    /* small pictures are kept on this phone, so each is fetched only once */
    private val thumbs by lazy { File(filesDir, "th/$tag").apply { mkdirs() } }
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
    /* watched or saved recordings stay on this phone for a while (up to 1 GB), so they open at once the next time */
    private val shelf by lazy { File(filesDir, "rec/$tag").apply { mkdirs(); listFiles()?.forEach { if (it.name.endsWith(".part")) it.delete() } } }
    private val storing = HashSet<String>()
    /* "name#" = the light copy of a recording */
    private fun nm(k: String) = k.removeSuffix("#"); private fun isLite(k: String) = k.endsWith("#")
    private fun whole(k: String, end: String = ".mp4") = File(shelf, base(nm(k)) + (if (isLite(k)) ".lite" else "") + end)
    private fun trim() { var sum = 0L; File(filesDir, "rec").walkTopDown().filter { it.isFile && it.name.endsWith(".mp4") }.sortedByDescending { it.lastModified() }.forEach { sum += it.length(); if (sum > Shelf.MAX && it.name !in storing) it.delete() } }
    private val saves = LinkedHashSet<String>(); private val sp by lazy { getSharedPreferences("saved", 0) }; private val saved get() = sp.all.keys
    private val perm = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok -> if (ok) wish?.let { save(it) } }; private var wish: String? = null
    private fun save(n: String) {
        if (android.os.Build.VERSION.SDK_INT < 29 && androidx.core.content.ContextCompat.checkSelfPermission(this, android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != 0) { wish = n; perm.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE); return }
        if (whole(n).exists()) { store(n); return }
        if (!can) { Toast.makeText(this, t("Tidak bersambung", "Not connected"), Toast.LENGTH_SHORT).show(); return }
        saves.add(n); if (getting == null || quietGet) load(n); draw()
    }
    private fun store(n: String) {
        saves.remove(n); val name = "ProBaby-" + base(n).take(15) + ".mp4"; val src = whole(n); storing.add(src.name)
        Thread({
            val ok = try {
                if (android.os.Build.VERSION.SDK_INT >= 29) {
                    val v = android.content.ContentValues().apply { put(android.provider.MediaStore.Video.Media.DISPLAY_NAME, name); put(android.provider.MediaStore.Video.Media.MIME_TYPE, "video/mp4"); put(android.provider.MediaStore.Video.Media.RELATIVE_PATH, "Movies/ProBaby"); put(android.provider.MediaStore.Video.Media.IS_PENDING, 1) }
                    val u = contentResolver.insert(android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v)!!
                    try { contentResolver.openOutputStream(u)!!.use { o -> src.inputStream().use { it.copyTo(o) } }; v.clear(); v.put(android.provider.MediaStore.Video.Media.IS_PENDING, 0); contentResolver.update(u, v, null, null); true } catch (e: Exception) { contentResolver.delete(u, null, null); false }
                } else { @Suppress("DEPRECATION") val f = File(File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_MOVIES), "ProBaby").apply { mkdirs() }, name); src.copyTo(f, true); android.media.MediaScannerConnection.scanFile(this, arrayOf(f.path), null, null); true }
            } catch (e: Exception) { false }
            runOnUiThread { storing.remove(src.name); if (ok) { sp.edit().putBoolean(base(n), true).apply(); Toast.makeText(this, t("Disimpan dalam Galeri", "Saved to Gallery"), Toast.LENGTH_SHORT).show(); if (!isDestroyed) rows() } else failed() }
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
            val l = Link(k, false, Wire.unb64(p.key), { l, _ -> l.send(JSONObject().put("t", "list")) }, { l, j -> runOnUiThread { msg(l, j) } }, { l -> runOnUiThread { if (link === l) link = null } }, "file")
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
                lites.clear(); for (i in 0 until a.length()) a.getJSONObject(i).let { if (it.optLong("l") > 0) lites[it.optString("n")] = it.optLong("l") }
                going.retainAll(new.map { it.first }.toSet()); if (going.isNotEmpty()) { val left = going.size; if (left != wiped) { wiped = left; wipe() } else { going.clear(); wiped = -1 } } else wiped = -1
                val seen = new.filter { it.first !in going }
                val first = !fresh; fresh = true; val same = seen == clips; if (!same) clips = seen; if (first || !same) remember()
                if (!same) { val live = new.map { base(it.first) }.toSet(); thumbs.listFiles()?.forEach { if (it.name.substringBefore(".") !in live) it.delete() }; shelf.listFiles()?.forEach { if (it.name.substringBefore(".") !in live && it.name !in storing) it.delete() }; rows() }; draw() }
            "gone" -> { saves.remove(j.optString("n")); if (asked == j.optString("n")) asked = null; if (getting?.let { nm(it) } == j.optString("n")) { lost(t("Rakaman tiada", "Recording is gone")) }; tell(JSONObject().put("t", "list")) }
            "thumb" -> { val n = j.optString("n"); if (n != asked) return; asked = null
                val d = try { java.util.Base64.getDecoder().decode(j.optString("d")) } catch (e: Exception) { ByteArray(0) }
                if (d.isEmpty()) noThumb.add(n) else { val f = File(thumbs, base(n) + "." + j.optLong("s") + ".jpg"); try { f.writeBytes(d); show(n, f) } catch (e: Exception) { noThumb.add(n) } }; nextThumb() }
            "chunk" -> { val n = j.optString("n") + if (j.optInt("l") == 1) "#" else ""; val p = part; if (n != getting || p == null) return
                try { p.got(j.optLong("o"), java.util.Base64.getDecoder().decode(j.optString("d")), Chunks.now()) } catch (e: Exception) { lost(t("Storan penuh", "Storage full")); return }
                if (p.done()) { whole(n, ".part").renameTo(whole(n)); getting = null; part = null; if (playing !== p) p.close(); trim(); if (n in saves) store(n); if (whenDone == n && player != null) play(nm(n), n, null); saves.firstOrNull()?.let { load(it) } ?: nextThumb() }
                draw() }
        }
    }
    private var wiped = -1; private var playing: Chunks? = null
    private fun lost(s: String) { if (quietGet) { stopGet(); return }; saves.clear(); shut(); stopGet(); draw(); Toast.makeText(this, s, Toast.LENGTH_SHORT).show() }
    private fun fetch(n: String) {
        for (k in arrayOf(n, "$n#")) if (whole(k).exists() && (k == n || far || !can)) { whole(k).setLastModified(System.currentTimeMillis()); play(n, k, null); return }
        if (!can) { Toast.makeText(this, t("Buka telefon bayi untuk main", "Turn on the baby phone to play"), Toast.LENGTH_SHORT).show(); return }
        val k = if (link == null && lites[n] != null) "$n#" else n      // mobile data: the light copy starts at once
        if (getting != k) load(k); part?.let { play(n, k, it) }
    }
    /* fetches one recording; a player can start on it at once */
    private fun load(n: String) {
        stopGet(); val z = (if (isLite(n)) lites[nm(n)] else clips?.firstOrNull { it.first == n }?.second) ?: 0; if (z <= 0) { saves.remove(n); return }
        if (cacheDir.usableSpace < z + 50_000_000) { saves.clear(); Toast.makeText(this, t("Storan penuh", "Storage full"), Toast.LENGTH_SHORT).show(); return }
        try { val f = whole(n, ".part"); f.delete(); getting = n; quietGet = false
            part = Chunks(f, z, if (link != null) 8 else 4, Chunks.now()) { o -> tell(JSONObject().put("t", "get").put("n", nm(n)).put("l", if (isLite(n)) 1 else 0).put("o", o).put("m", Chunks.SIZE)) }.also { it.pump(Chunks.now()) } } catch (e: Exception) { stopGet() }
        draw()
    }
    private fun stopGet() { part?.close(); part = null; getting?.let { whole(it, ".part").delete() }; getting = null }
    /* plays while it is still arriving */
    private var mp: android.media.MediaPlayer? = null; private var reader: Chunks.Reader? = null; private var ctl: MediaController? = null
    private var waitTx: TextView? = null; private var whenDone: String? = null
    private fun play(n: String, key: String, c: Chunks?) {
        shut(true); val rd = c?.Reader(); reader = rd; playing = c
        val m = android.media.MediaPlayer(); mp = m; var ready = false; val box = FrameLayout(this)
        val v = android.view.SurfaceView(this); val wait = android.widget.ProgressBar(this).apply { indeterminateTintList = android.content.res.ColorStateList.valueOf(C.LAMP) }
        val p = col().apply { setBackgroundColor(C.NIGHT); setPadding(dp(14), dp(14), dp(14), dp(14)); isClickable = true; addView(box, lp(FILL, 0, 1f)) }
        box.addView(v, FrameLayout.LayoutParams(FILL, FILL, Gravity.CENTER)); box.addView(wait, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.CENTER))
        val tx = txt("", 14, C.SOFT).apply { gravity = Gravity.CENTER }; box.addView(tx, FrameLayout.LayoutParams(FILL, WRAP, Gravity.CENTER).apply { topMargin = dp(56) }); if (c != null) waitTx = tx
        fun busy(b: Boolean) { wait.visibility = if (b) View.VISIBLE else View.GONE; tx.visibility = wait.visibility }
        val ctrl = object : MediaController(this, false) { override fun dispatchKeyEvent(e: android.view.KeyEvent): Boolean { if (e.keyCode == android.view.KeyEvent.KEYCODE_BACK) { if (e.action == android.view.KeyEvent.ACTION_UP) shut(); return true }; return super.dispatchKeyEvent(e) } }; ctl = ctrl
        ctrl.setMediaPlayer(object : MediaController.MediaPlayerControl {
            private fun ok() = ready && mp === m
            override fun start() { if (ok()) m.start() }
            override fun pause() { if (ok()) m.pause() }
            override fun getDuration() = if (ok()) m.duration else 0
            override fun getCurrentPosition() = if (ok()) m.currentPosition else 0
            override fun seekTo(x: Int) { if (ok()) m.seekTo(x) }
            override fun isPlaying() = ok() && m.isPlaying
            override fun getBufferPercentage() = if (c == null) 100 else c.percent()
            override fun canPause() = true; override fun canSeekBackward() = true; override fun canSeekForward() = true; override fun getAudioSessionId() = 0 })
        ctrl.setAnchorView(box); box.setOnClickListener { if (ready && mp === m) { if (ctrl.isShowing) ctrl.hide() else ctrl.show() } }
        m.setOnVideoSizeChangedListener { _, w, h -> if (w > 0 && h > 0 && box.width > 0) { val k = minOf(box.width / w.toFloat(), box.height / h.toFloat()); v.layoutParams = FrameLayout.LayoutParams((w * k).toInt(), (h * k).toInt(), Gravity.CENTER) } }
        m.setOnInfoListener { _, w, _ -> if (w == android.media.MediaPlayer.MEDIA_INFO_BUFFERING_START) busy(true) else if (w == android.media.MediaPlayer.MEDIA_INFO_BUFFERING_END || w == android.media.MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) busy(false); false }
        m.setOnPreparedListener { if (mp === m) { ready = true; played = key; busy(false); m.start(); ctrl.isEnabled = true; if (visible) ctrl.show(2500) } }
        // some phones cannot play a video that is still arriving: then it starts by itself when all of it is here
        fun wholeFirst(): Boolean { if (mp !== m || ready || c == null) return false
            if (c.done()) { play(n, key, null); return true }
            if (part !== c) return false
            reader?.stop(); reader = null; mp = null; Thread({ try { m.release() } catch (e: Exception) {} }, "pb-play").start(); whenDone = key; busy(true); return true }
        m.setOnErrorListener { _, w, x -> if (mp === m && !wholeFirst()) { Toast.makeText(this, t("Tak boleh main", "Cannot play") + " ($w/$x)", Toast.LENGTH_LONG).show(); shut() }; true }
        box.postDelayed({ wholeFirst() }, 12_000)
        var begun = false
        v.holder.addCallback(object : android.view.SurfaceHolder.Callback {
            override fun surfaceCreated(h: android.view.SurfaceHolder) { if (mp !== m) return
                try { m.setDisplay(h); if (begun) return; begun = true
                    if (rd == null) m.setDataSource(whole(key).path) else m.setDataSource(object : android.media.MediaDataSource() {
                        override fun readAt(x: Long, b: ByteArray, o: Int, l: Int) = rd.read(x, b, o, l)
                        override fun getSize() = rd.size()
                        override fun close() { rd.stop() } })
                    m.prepareAsync() } catch (e: Exception) { shut() } }
            override fun surfaceChanged(h: android.view.SurfaceHolder, a: Int, b: Int, d: Int) {}
            override fun surfaceDestroyed(h: android.view.SurfaceHolder) { if (mp === m) try { m.setDisplay(null) } catch (e: Exception) {} } })
        val b = row(); fun add(i: Int, s: String, f: () -> Unit) = b.addView(IconBtn(this, i, s, f), lp(0, WRAP, 1f, l = dp(4), r = dp(4)))
        add(R.drawable.ic_save, t("Simpan", "Save")) { save(n) }
        add(R.drawable.ic_star, if (Clips.kept(n)) t("Lepas", "Unkeep") else t("Kekal", "Keep")) { tell(JSONObject().put("t", "keep").put("n", n)); Toast.makeText(this, if (Clips.kept(n)) t("Auto padam", "Auto delete") else t("Tidak akan dipadam", "Will not be removed"), Toast.LENGTH_SHORT).show(); shut() }
        add(R.drawable.ic_bin, t("Padam", "Delete")) { remove(listOf(n)) }
        add(R.drawable.ic_moon, t("Tutup", "Close")) { shut() }
        p.addView(b, lp(FILL, WRAP, t = dp(12))); root.addView(p, FrameLayout.LayoutParams(FILL, FILL)); player = p; draw()
    }
    companion object { @Volatile var played: String? = null
        /* recordings of the current camera as last seen: name and start (seconds) */
        fun known(c: android.content.Context): List<kotlin.Pair<String, Long>> = try { val a = JSONObject(File(c.filesDir, "list-" + Integer.toHexString((Prefs(c).pair?.id ?: "").hashCode()) + ".json").readText()).getJSONArray("a"); val f = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)
            (0 until a.length()).map { a.getJSONObject(it).optString("n") }.filter { Clips.ok(it) }.map { it to (f.parse(it.take(15))?.time ?: 0) / 1000 } } catch (e: Exception) { emptyList() } }   // the last recording that really started playing (for the test)
    private fun shut(next: Boolean = false) {
        whenDone = null; waitTx = null; reader?.stop(); reader = null; ctl?.let { try { it.hide() } catch (e: Exception) {} }; ctl = null
        val m = mp; mp = null; if (m != null) Thread({ try { m.release() } catch (e: Exception) {} }, "pb-play").start()
        player?.let { root.removeView(it) }; player = null; playing?.let { if (it !== part) it.close() }; playing = null
        if (!next && getting != null && getting !in saves) { stopGet(); saves.firstOrNull()?.let { load(it) } }      // closed early: no more data is used
    }
    private var n = 0; private var here = -1
    private val poll = object : Runnable { override fun run() { if (!visible) return
        ParentService.inst?.let { it.onFile = { j -> if (link == null) msg(null, j) } }
        part?.let { if (Chunks.now() - it.lastAt() > 25_000) lost(t("Talian putus", "Connection lost")) else it.pump(Chunks.now()) }
        // opened from the report: play that one as soon as there is a line
        intent.getStringExtra("play")?.let { w -> val g = clips?.firstOrNull { base(it.first) == base(w) }?.first; if (g != null && (link != null || far || whole(g).exists() || whole("$g#").exists())) { intent.removeExtra("play"); fetch(g) } else if (fresh) intent.removeExtra("play") }
        draw(); dial(); link?.send(JSONObject().put("t", "ping"))
        val h = clips?.count { whole(it.first).exists() } ?: 0; if (h != here) { here = h; if (clips != null && player == null) rows() }
        if (getting == null) { if (++n % (if (link != null) 5 else 20) == 0 || !fresh) tell(JSONObject().put("t", "list")); nextThumb() }   // on data: ask less often
        root.postDelayed(this, 1500) } }
    override fun onStart() { super.onStart(); visible = true; fresh = false; root.post(poll) }
    override fun onStop() { super.onStop(); visible = false; root.removeCallbacks(poll); ParentService.inst?.onFile = null; link?.close(); link = null; saves.clear(); shut(); stopGet(); asked = null }
}

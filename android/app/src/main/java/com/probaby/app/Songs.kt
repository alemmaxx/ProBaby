package com.probaby.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Base64

/* Songs the parent added. They live on the baby phone, so they play without the main phone. */
class Songs(c: Context) {
    private val dir = File(c.filesDir, "songs").apply { mkdirs(); listFiles()?.filter { it.name.endsWith(".part") }?.forEach { it.delete() } }
    companion object {
        const val MAX = 20_000_000L; const val COUNT = 10
        fun clean(n: String) = n.replace(Regex("[^\\p{L}\\p{N} ._()-]"), " ").replace(Regex("\\s+"), " ").trim().trimStart('.').takeLast(60).trim().ifEmpty { "Lagu" }
    }
    fun list(): List<File> = dir.listFiles()?.filter { !it.name.endsWith(".part") }?.sortedBy { it.name.lowercase() } ?: emptyList()
    fun file(n: String): File? = list().firstOrNull { it.name == n }
    private fun names() = JSONObject().put("t", "songs").put("a", JSONArray().apply { list().forEach { put(JSONObject().put("n", it.name).put("s", it.length())) } })
    @Synchronized fun answer(j: JSONObject): JSONObject? = when (j.optString("t")) {
        "songs" -> names()
        "sdel" -> { file(j.optString("n"))?.delete(); names() }
        "sput" -> {
            val n = clean(j.optString("n")); val z = j.optLong("z"); val o = j.optLong("o"); val f = File(dir, "$n.part"); fun no(w: String): JSONObject { f.delete(); return JSONObject().put("t", "sno").put("w", w) }
            if (z !in 1..MAX) no("big") else if (o == 0L && file(n) == null && list().size >= COUNT) no("many") else if (o == 0L && dir.usableSpace < z + 500_000_000L) no("space")
            else {
                if (o == 0L) f.delete()
                if (o != f.length()) no("lost") else {
                    val b = Base64.getDecoder().decode(j.optString("d"))
                    if (b.isEmpty() || o + b.size > z) no("lost") else {
                        RandomAccessFile(f, "rw").use { it.seek(o); it.write(b) }
                        if (f.length() == z) { f.renameTo(File(dir, n)); names().put("done", n) } else JSONObject().put("t", "sok").put("o", f.length())
                    } } }
        }
        else -> null
    }
}

class SongsActivity : AppCompatActivity() {
    companion object { var testPick: File? = null }
    private lateinit var list: LinearLayout; private lateinit var info: TextView; private var link: Link? = null; private var dialing = false; private var visible = false
    private var songs: List<kotlin.Pair<String, Long>>? = null; private var name = ""; private var size = 0L; private var up: RandomAccessFile? = null; private var pct = 0; private var drawn = ""
    private val pick = registerForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) load(u) }
    private val temp get() = File(cacheDir, "song.tmp")

    override fun onCreate(b: Bundle?) { super.onCreate(b); Lang.en = Prefs(this).en
        list = col(); info = txt("", 14, C.SOFT)
        setContentView(col().apply { background = Sky(context, false); setPadding(dp(18), dp(16), dp(18), dp(16))
            addView(titleBar(t("Lagu saya", "My songs"))); addView(txt(t("Disimpan dalam telefon bayi", "Kept on the baby phone"), 14, C.SOFT), lp(FILL, WRAP, t = dp(8))); addView(info, lp(FILL, WRAP, t = dp(12), b = dp(8)))
            addView(ScrollView(context).apply { addView(list) }, lp(FILL, 0, 1f))
            addView(txt(t("Lagu bersuara boleh cetus penggera", "Songs with singing may set off the alarm"), 13, C.SOFT).apply { gravity = Gravity.CENTER }, lp(FILL, WRAP, t = dp(8), b = dp(10)))
            addView(big(t("+ Tambah lagu", "+ Add song"), C.LAMP, C.NIGHT) { add() }, lp(FILL, WRAP)) }) }

    private fun say(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
    private fun add() { if (up != null) return
        if (link == null) { say(if (Prefs(this).pair == null) t("Tambah kamera dulu", "Add a camera first") else t("WiFi rumah sahaja", "Home WiFi only")); return }
        testPick?.let { load(Uri.fromFile(it)); return }
        try { pick.launch(arrayOf("audio/*")) } catch (e: Exception) { say(t("Gagal", "Failed")) } }
    /* copy it first: the song may be in an online folder */
    private fun load(u: Uri) { info.text = t("Membuka…", "Opening…"); drawn = ""
        Thread { var n = u.lastPathSegment?.substringAfterLast('/') ?: "Lagu"; var ok = false
            try { contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0)?.let { x -> n = x } } } catch (e: Exception) {}
            try { contentResolver.openInputStream(u)!!.use { i -> temp.outputStream().use { o -> val b = ByteArray(65536); var s = 0L; while (true) { val r = i.read(b); if (r < 0) break; s += r; if (s > Songs.MAX) break; o.write(b, 0, r) }; ok = s in 1..Songs.MAX; if (s > Songs.MAX) runOnUiThread { say(t("Lagu melebihi 20 MB", "Song is over 20 MB")) } else if (!ok) runOnUiThread { say(t("Gagal", "Failed")) } } } } catch (e: Exception) { runOnUiThread { say(t("Gagal", "Failed")) } }
            runOnUiThread { if (ok && visible.or(link != null)) { name = Songs.clean(n); size = temp.length(); up = RandomAccessFile(temp, "r"); pct = 0; if (link != null) send(0) }; drawn = ""; draw() } }.start() }
    private fun send(o: Long) { val f = up ?: return; f.seek(o); val b = ByteArray(minOf(90_000L, size - o).toInt()); f.readFully(b); pct = (o * 100 / size).toInt()
        link?.send(JSONObject().put("t", "sput").put("n", name).put("z", size).put("o", o).put("d", Base64.getEncoder().encodeToString(b))); draw() }
    private fun end() { try { up?.close() } catch (e: Exception) {}; up = null; temp.delete() }

    private fun dial() { val s = ParentService.inst ?: return; val p = Prefs(this).pair ?: return
        if (link != null || dialing || !s.on || s.isFar) return
        dialing = true
        Thread({ val k = Socket(); try { k.connect(InetSocketAddress(p.ip, p.port), 3000) } catch (e: Exception) { runOnUiThread { dialing = false }; return@Thread }
            val l = Link(k, false, Wire.unb64(p.key), { l, _ -> l.send(JSONObject().put("t", "songs")); runOnUiThread { if (up != null) send(0) } }, { l, j -> runOnUiThread { if (link === l) msg(j) } }, { l -> runOnUiThread { if (link === l) link = null } }, "file")
            runOnUiThread { dialing = false; if (visible) { link = l; l.start() } else l.close() } }, "pb-songs").start() }
    private fun msg(j: JSONObject) { when (j.optString("t")) {
        "songs" -> { if (j.has("done")) { end(); say(t("Lagu ditambah", "Song added")) }; val a = j.getJSONArray("a"); songs = (0 until a.length()).map { a.getJSONObject(it) }.map { it.optString("n") to it.optLong("s") } }
        "sok" -> send(j.optLong("o"))
        "sno" -> { end(); say(when (j.optString("w")) { "many" -> t("Penuh · 10 lagu", "Full · 10 songs"); "space" -> t("Storan penuh", "Storage full"); else -> t("Gagal · Cuba lagi", "Failed · Try again") }) }
    }; drawn = ""; draw() }
    private fun draw() { val s = ParentService.inst; val a = songs; val now = if (s?.on == true && s.sound == 5) s.song else null
        val key = "$a|$now|${up != null}$pct|${s?.on}${s?.isFar}"; if (key == drawn) return; drawn = key
        info.text = when { up != null -> t("Menghantar…", "Sending…") + " $pct%"; s?.on != true -> t("Tidak bersambung", "Not connected"); s.isFar -> t("WiFi rumah sahaja", "Home WiFi only"); a == null -> t("Membuka…", "Opening…"); a.isEmpty() -> t("Belum ada lagu", "No songs yet"); else -> "${a.size}/${Songs.COUNT}" }
        list.removeAllViews()
        a?.forEach { (n, z) -> val on = n == now
            list.addView(row().apply { minimumHeight = dp(64); background = tapBox(if (on) C.CARD2 else C.CARD, 16); setPadding(dp(14), 0, dp(4), 0); contentDescription = n; setOnClickListener { ParentService.inst?.let { p -> if (p.on) { if (on) p.sleep(0) else p.play(n) } }; draw() }
                addView(icon(if (on) R.drawable.ic_sound else R.drawable.ic_note, if (on) C.LAMP else C.CREAM), lp(dp(24), dp(24)))
                addView(col().apply { addView(txt(n.substringBeforeLast('.'), 16, C.CREAM, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }); addView(txt(if (on) t("Main", "Playing") else "%.1f MB".format(z / 1e6), 13, if (on) C.LAMP else C.SOFT)) }, lp(0, WRAP, 1f, l = dp(14)))
                addView(icon(R.drawable.ic_bin, C.SOFT).apply { setPadding(dp(12), dp(12), dp(12), dp(12)); contentDescription = t("Padam", "Delete") + " " + n; setOnClickListener { ask(t("Padam lagu ini?", "Delete this song?"), t("Padam", "Delete")) { if (on) ParentService.inst?.sleep(0); link?.send(JSONObject().put("t", "sdel").put("n", n)) } } }, lp(dp(48), dp(48))) }, lp(FILL, WRAP, b = dp(8))) } }
    private val poll = object : Runnable { override fun run() { if (!visible) return; draw(); dial(); link?.send(JSONObject().put("t", "ping")); list.postDelayed(this, 1000) } }
    override fun onStart() { super.onStart(); visible = true; list.post(poll) }
    override fun onStop() { super.onStop(); visible = false; list.removeCallbacks(poll); link?.close(); link = null }
    override fun onDestroy() { end(); super.onDestroy() }
}

package com.probaby.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile

/* The recordings on the baby phone: private to the app, oldest removed first, kept ones never */
class Clips(c: Context) {
    val dir = File(c.filesDir, "clips").apply { mkdirs(); val have = (list() ?: arrayOf()).filter { ok(it) }.map { it.take(15) }.toSet(); listFiles()?.filter { it.name.endsWith(".part") || (it.name.endsWith(".lite") && it.name.take(15) !in have) }?.forEach { it.delete() } }
    /* the light copy for mobile data */
    fun lite(f: File) = File(dir, f.name.take(15) + ".lite")
    private fun size(f: File) = f.length() + lite(f).length()
    private fun kill(f: File): Boolean { lite(f).delete(); return f.delete() }
    companion object {
        @Volatile var slow = 0L           // for the test: a slow phone line
        const val FREE = 2_000_000_000L   // always leave the phone 2 GB
        private val NAME = Regex("^\\d{8}-\\d{6}-(cry|move|all)(-k)?\\.mp4$")
        fun ok(n: String) = NAME.matches(n)
        fun kept(n: String) = n.endsWith("-k.mp4")
        /* a small picture and the length in seconds, for the gallery */
        fun look(f: File): kotlin.Pair<ByteArray, Long> {
            val m = android.media.MediaMetadataRetriever()
            return try {
                m.setDataSource(f.path); val ms = m.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
                val b = m.getFrameAtTime(minOf(ms / 2, 5000) * 1000); val o = java.io.ByteArrayOutputStream()
                if (b != null) { val w = 320; android.graphics.Bitmap.createScaledBitmap(b, w, maxOf(1, b.height * w / b.width), true).compress(android.graphics.Bitmap.CompressFormat.JPEG, 65, o) }
                o.toByteArray() to ms / 1000
            } catch (e: Exception) { ByteArray(0) to 0L } finally { try { m.release() } catch (e: Exception) {} }
        }
    }
    fun list(): List<File> = dir.listFiles()?.filter { ok(it.name) }?.sortedByDescending { it.name } ?: emptyList()
    /* makes room; false = no room even after removing old ones */
    @Synchronized fun room(limit: Long, need: Long = 30_000_000L, free: Long = FREE): Boolean {
        val l = list().toMutableList(); var sum = l.sumOf { size(it) }
        while (sum + need > limit || dir.usableSpace < free + need) {
            val f = l.lastOrNull { !kept(it.name) } ?: return false
            l.remove(f); sum -= size(f); if (!kill(f)) return false
        }
        return true
    }
    private fun look(f: File) = Clips.look(f)
    /* questions from the parent phone; runs on the line's own thread */
    @Synchronized fun answer(j: JSONObject): JSONObject? {
        val n = j.optString("n")
        when (j.optString("t")) {
            "ping" -> return JSONObject().put("t", "pong")
            "list" -> return JSONObject().put("t", "list").put("a", JSONArray().apply { list().take(500).forEach { put(JSONObject().put("n", it.name).put("s", it.length()).put("l", lite(it).length())) } })
        }
        if (j.optString("t") == "del" && j.has("a")) { val a = j.getJSONArray("a"); for (i in 0 until a.length()) a.optString(i).let { if (ok(it)) kill(File(dir, it)) }; return answer(JSONObject().put("t", "list")) }
        if (!ok(n)) return null
        val f = File(dir, n); if (!f.exists()) return JSONObject().put("t", "gone").put("n", n)
        val src = if (j.optInt("l") == 1) lite(f) else f; if (!src.exists()) return JSONObject().put("t", "gone").put("n", n)
        return when (j.optString("t")) {
            "get" -> RandomAccessFile(src, "r").use { r ->
                if (slow > 0) Thread.sleep(slow)
                val o = j.optLong("o").coerceIn(0, r.length()); r.seek(o)
                val b = ByteArray(minOf(j.optLong("m", 90_000L).coerceIn(1000L, 90_000L), r.length() - o).toInt()); r.readFully(b)
                JSONObject().put("t", "chunk").put("n", n).put("l", j.optInt("l")).put("o", o).put("z", r.length()).put("d", java.util.Base64.getEncoder().encodeToString(b))
            }
            "thumb" -> { val (b, sec) = look(f); JSONObject().put("t", "thumb").put("n", n).put("s", sec).put("d", java.util.Base64.getEncoder().encodeToString(b)) }
            "del" -> { kill(f); answer(JSONObject().put("t", "list")) }
            "keep" -> { f.renameTo(File(dir, if (kept(n)) n.replace("-k.mp4", ".mp4") else n.replace(".mp4", "-k.mp4"))); answer(JSONObject().put("t", "list")) }
            else -> null
        }
    }
}

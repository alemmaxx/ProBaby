package com.probaby.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile

/* The recordings on the baby phone: private to the app, oldest removed first, kept ones never */
class Clips(c: Context) {
    val dir = File(c.filesDir, "clips").apply { mkdirs(); listFiles()?.filter { it.name.endsWith(".part") }?.forEach { it.delete() } }
    companion object {
        const val FREE = 2_000_000_000L   // always leave the phone 2 GB
        private val NAME = Regex("^\\d{8}-\\d{6}-(cry|move|all)(-k)?\\.mp4$")
        fun ok(n: String) = NAME.matches(n)
        fun kept(n: String) = n.endsWith("-k.mp4")
    }
    fun list(): List<File> = dir.listFiles()?.filter { ok(it.name) }?.sortedByDescending { it.name } ?: emptyList()
    /* makes room; false = no room even after removing old ones */
    @Synchronized fun room(limit: Long, need: Long = 30_000_000L, free: Long = FREE): Boolean {
        val l = list().toMutableList(); var sum = l.sumOf { it.length() }
        while (sum + need > limit || dir.usableSpace < free + need) {
            val f = l.lastOrNull { !kept(it.name) } ?: return false
            l.remove(f); sum -= f.length(); if (!f.delete()) return false
        }
        return true
    }
    /* questions from the parent phone; runs on the line's own thread */
    @Synchronized fun answer(j: JSONObject): JSONObject? {
        val n = j.optString("n")
        when (j.optString("t")) {
            "ping" -> return JSONObject().put("t", "pong")
            "list" -> return JSONObject().put("t", "list").put("a", JSONArray().apply { list().take(500).forEach { put(JSONObject().put("n", it.name).put("s", it.length())) } })
        }
        if (!ok(n)) return null
        val f = File(dir, n); if (!f.exists()) return JSONObject().put("t", "gone").put("n", n)
        return when (j.optString("t")) {
            "get" -> RandomAccessFile(f, "r").use { r ->
                val o = j.optLong("o").coerceIn(0, r.length()); r.seek(o)
                val b = ByteArray(minOf(90_000L, r.length() - o).toInt()); r.readFully(b)
                JSONObject().put("t", "chunk").put("n", n).put("o", o).put("z", r.length()).put("d", java.util.Base64.getEncoder().encodeToString(b))
            }
            "del" -> { f.delete(); answer(JSONObject().put("t", "list")) }
            "keep" -> { f.renameTo(File(dir, if (kept(n)) n.replace("-k.mp4", ".mp4") else n.replace(".mp4", "-k.mp4"))); answer(JSONObject().put("t", "list")) }
            else -> null
        }
    }
}

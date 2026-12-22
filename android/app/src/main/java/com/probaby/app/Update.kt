package com.probaby.app

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/* Looks for a newer version (home screen only, never while watching a baby). No internet = nothing happens. */
object Update {
    class New(val code: Int, val mb: String, val sha: String, val url: String)
    var testFeed: String? = null
    private val main = Handler(Looper.getMainLooper())
    fun code(c: Context) = c.packageManager.getPackageInfo(c.packageName, 0).let { androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(it).toInt() }
    private fun feed(c: Context) = testFeed ?: ("https://github.com/alemmaxx/ProBaby/releases/" + if (c.packageName.endsWith(".data")) "download/data-test/" else "latest/download/")
    private fun open(u: String) = (URL(u).openConnection() as HttpURLConnection).apply { connectTimeout = 8000; readTimeout = 20000; useCaches = false }

    fun check(c: Context, found: (New) -> Unit) { val app = c.applicationContext
        Thread { try {
            val base = feed(app); val j = JSONObject(open(base + "version.json").inputStream.use { it.readBytes().decodeToString() })
            val n = New(j.getInt("code"), j.getString("mb"), j.getString("sha256"), base + j.getString("file"))
            if (n.code > code(app)) main.post { found(n) }
        } catch (e: Exception) {} }.start() }

    /* downloads, checks the file is complete and correct, then opens Android's own install screen */
    fun get(c: Context, n: New, progress: (Int) -> Unit, done: (Boolean) -> Unit) { val app = c.applicationContext
        Thread {
            val f = File(File(app.cacheDir, "update").apply { mkdirs() }, "ProBaby.apk")
            val ok = try {
                val con = open(n.url); val total = con.contentLengthLong; val md = MessageDigest.getInstance("SHA-256"); var got = 0L; var last = -1
                con.inputStream.use { i -> f.outputStream().use { o -> val b = ByteArray(65536)
                    while (true) { val r = i.read(b); if (r < 0) break; o.write(b, 0, r); md.update(b, 0, r); got += r
                        val p = if (total > 0) (got * 100 / total).toInt() else 0; if (p != last) { last = p; main.post { progress(p) } } } } }
                md.digest().joinToString("") { "%02x".format(it) } == n.sha
            } catch (e: Exception) { false }
            if (!ok) f.delete()
            main.post { done(ok); if (ok) install(c, f) }
        }.start() }
    private fun install(c: Context, f: File) = try {
        c.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(FileProvider.getUriForFile(c, c.packageName + ".files", f), "application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {}
}

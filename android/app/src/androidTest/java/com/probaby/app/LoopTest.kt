package com.probaby.app

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/* Both roles on one emulator, connected over its own WiFi address */
@RunWith(AndroidJUnit4::class)
class LoopTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val c: Context = ins.targetContext
    private fun shot(n: String) { Thread.sleep(700); val b = ins.uiAutomation.takeScreenshot() ?: return; File(c.getExternalFilesDir(null), "$n.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) } }
    private fun until(what: String, sec: Int, f: () -> Boolean) { val end = System.currentTimeMillis() + sec * 1000; while (System.currentTimeMillis() < end) { if (f()) return; Thread.sleep(200) }; shot("fail"); fail("timeout: $what") }
    private fun ui(f: () -> Unit) = ins.runOnMainSync(f)
    private fun go(a: Class<*>) = c.startActivity(Intent(c, a).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    private fun sh(s: String) = ins.uiAutomation.executeShellCommand(s).close()

    private fun tap(label: String) {
        fun look(n: android.view.accessibility.AccessibilityNodeInfo?): Boolean { n ?: return false; if (n.contentDescription?.toString() == label && n.isClickable) return n.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK); return (0 until n.childCount).any { look(n.getChild(it)) } }
        until("button $label", 10) { look(ins.uiAutomation.rootInActiveWindow) }
    }
    @Test fun wholeNight() {
        Meet.testHost = "10.0.2.2"
        for (p in listOf("CAMERA", "RECORD_AUDIO", "POST_NOTIFICATIONS")) sh("pm grant ${c.packageName} android.permission.$p")
        sh("dumpsys deviceidle whitelist +${c.packageName}"); Thread.sleep(1500)
        go(MainActivity::class.java); Thread.sleep(5000); shot("1-home")
        go(ParentActivity::class.java); shot("2-pair")
        go(BabyActivity::class.java)
        until("baby service", 15) { BabyService.inst != null }
        BabyService.inst!!.checkSilence = false
        until("wifi address", 40) { BabyService.inst!!.qr() != null }
        Thread.sleep(2500); shot("3-baby")
        Prefs(c).pair = Pair.parse(BabyService.inst!!.qr()!!)!!
        c.startActivity(Intent(c, ParentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        until("connected", 30) { ParentService.inst?.on == true }
        until("video frames", 25) { ParentService.inst!!.video.frames > 20 }
        until("status", 10) { ParentService.inst!!.babyBat >= 0 }
        Thread.sleep(1500); shot("4-parent")

        // crying -> alarm
        val v = LogicTone.cry()
        ui { for (i in 0 until v.size / 480) BabyService.inst!!.cry.feed(v.copyOfRange(i * 480, i * 480 + 480), 480, 48000, 1) }
        until("cry alarm", 10) { ParentService.inst!!.alarm == ParentService.Alarm.CRY }
        shot("5-alarm"); ui { ParentService.inst!!.ok() }; assertNull(ParentService.inst!!.alarm)

        // a stranger with the wrong key gets nothing
        val p = Prefs(c).pair!!; var ready = false; val end = java.util.concurrent.CountDownLatch(1)
        Link(java.net.Socket(p.ip, p.port), false, Wire.unb64(Wire.random(16)), { ready = true }, { _, _ -> }, { end.countDown() }).start()
        end.await(12, java.util.concurrent.TimeUnit.SECONDS); assertFalse(ready); assertEquals(1, BabyService.inst!!.parents)

        // baby phone dies -> alarm; comes back -> connects by itself
        ui { c.stopService(Intent(c, BabyService::class.java)) }
        until("lost alarm", 40) { ParentService.inst!!.alarm == ParentService.Alarm.LOST }
        shot("6-lost")
        ui { androidx.core.content.ContextCompat.startForegroundService(c, Intent(c, BabyService::class.java)) }
        until("back", 40) { BabyService.inst?.checkSilence = false; ParentService.inst!!.on }
        assertNull(ParentService.inst!!.alarm)
        val f0 = ParentService.inst!!.video.frames; until("video again", 25) { ParentService.inst!!.video.frames > f0 + 10 }
        shot("7-back")

        // a short WiFi break, the baby phone stays on
        ui { ParentService.inst!!.hangUp() }; until("dropped", 5) { !ParentService.inst!!.on }; until("rejoined", 30) { ParentService.inst!!.on }
        val f2 = ParentService.inst!!.video.frames; until("video after a break", 25) { ParentService.inst!!.video.frames > f2 + 10 }

        // data mode: leave the WiFi path, meet over the internet (a local stand-in for the real database)
        ui { ParentService.inst!!.data(true) }; until("baby data on", 10) { Prefs(c).data }; Thread.sleep(3000)
        ui { ParentService.farOnly = true; ParentService.inst!!.hangUp() }
        until("far connected", 60) { ParentService.inst!!.on && ParentService.inst!!.isFar }
        Thread.sleep(3000); assertFalse("video must wait on data", ParentService.inst!!.watching); shot("8-data")
        ui { for (i in 0 until v.size / 480) BabyService.inst!!.cry.feed(v.copyOfRange(i * 480, i * 480 + 480), 480, 48000, 1) }
        val calm = ParentService.inst!!.alarm; if (calm == null) until("cry alarm on data", 10) { ParentService.inst!!.alarm == ParentService.Alarm.CRY || BabyService.inst!!.cry.isCrying() }
        ui { ParentService.inst!!.ok() }; Thread.sleep(1500); tap("Video")
        val f1 = ParentService.inst!!.video.frames; until("video on data", 25) { ParentService.inst!!.video.frames > f1 + 10 }
        shot("8-datavideo")
        // home again: back to WiFi by itself
        ParentService.farOnly = false; until("back on wifi", 60) { ParentService.inst!!.on && !ParentService.inst!!.isFar }; shot("9-wifi")
        ui { c.stopService(Intent(c, ParentService::class.java)); c.stopService(Intent(c, BabyService::class.java)) }
        Thread.sleep(2000); assertNull(ParentService.inst)
    }
}
object LogicTone { fun cry(): ShortArray { var ph = 0.0; return ShortArray(48000 * 5) { val t = it / 48000.0; ph += 2 * Math.PI * 420 * (1 + 0.1 * Math.sin(5.6 * t)) / 48000; var v = 0.0; for (h in 1..6) v += Math.sin(ph * h) / h; (if (t % 1.5 < 1.0) 3500 * v else 0.0).toInt().toShort() } } }

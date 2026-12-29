package com.probaby.app

import android.os.Looper
import android.os.SystemClock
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
    private fun act(): ParentActivity? { var a: ParentActivity? = null; val f = { a = androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance().let { m -> androidx.test.runner.lifecycle.Stage.values().flatMap { m.getActivitiesInStage(it) } }.filterIsInstance<ParentActivity>().firstOrNull { !it.isDestroyed } }; if (Looper.myLooper() == Looper.getMainLooper()) f() else ins.runOnMainSync(f); return a }
    /* a cry goes in alone: the emulator's own silent microphone must not be mixed into it */
    private fun weep(v: ShortArray) { val mic = Rtc.baby.onPcm; Rtc.baby.onPcm = null; Thread.sleep(60); for (i in 0 until v.size / 480) BabyService.inst!!.cry.feed(v.copyOfRange(i * 480, i * 480 + 480), 480, 48000, 1); Rtc.baby.onPcm = mic }
    private fun ui(f: () -> Unit) = ins.runOnMainSync(f)
    private fun go(a: Class<*>) = c.startActivity(Intent(c, a).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    private fun sh(s: String) = ins.uiAutomation.executeShellCommand(s).close()

    private fun press(n: android.view.accessibility.AccessibilityNodeInfo?, f: (String) -> Boolean): Boolean { n ?: return false; if (n.isClickable && f(n.contentDescription?.toString() ?: "")) return n.performAction(16); return (0 until n.childCount).any { press(n.getChild(it), f) } }
    private fun pressText(n: android.view.accessibility.AccessibilityNodeInfo?, s: String): Boolean { n ?: return false; if (n.isClickable && n.text?.toString() == s) return n.performAction(16); return (0 until n.childCount).any { pressText(n.getChild(it), s) } }
    private fun find(n: android.view.accessibility.AccessibilityNodeInfo?, s: String): Boolean { n ?: return false; return n.text?.toString() == s || (0 until n.childCount).any { find(n.getChild(it), s) } }
    private fun tap(label: String) {
        fun look(n: android.view.accessibility.AccessibilityNodeInfo?): Boolean { n ?: return false; if (n.contentDescription?.toString() == label && n.isClickable) return n.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK); return (0 until n.childCount).any { look(n.getChild(it)) } }
        until("button $label", 10) { look(ins.uiAutomation.rootInActiveWindow) }
    }
    @Test fun wholeNight() {
        Pro.base = "http://10.0.2.2:5001/kukusanmy/asia-southeast1/"; Meet.testHost = "10.0.2.2"; Update.testFeed = "http://10.0.2.2:8090/"
        for (p in listOf("CAMERA", "RECORD_AUDIO", "POST_NOTIFICATIONS")) sh("pm grant ${c.packageName} android.permission.$p")
        sh("dumpsys deviceidle whitelist +${c.packageName}"); Thread.sleep(1500)
        go(MainActivity::class.java); Thread.sleep(5000); shot("1-home")
        until("update button", 10) { pressText(ins.uiAutomation.rootInActiveWindow, "Kemas kini (3 MB)") }
        until("damaged file refused", 20) { find(ins.uiAutomation.rootInActiveWindow, "Gagal · Cuba lagi") }; assertFalse(File(c.cacheDir, "update/ProBaby.apk").exists())
        // nothing on the first page opens before the terms are read to the end, ticked and agreed to
        val rt = { ins.uiAutomation.rootInActiveWindow }
        tap("Plan"); until("terms first", 10) { find(rt(), "Baca sampai habis dulu") }; shot("1a-terms"); assertFalse(Terms.ok(c)); pressText(rt(), "Teruskan"); Thread.sleep(500); assertFalse(Terms.ok(c))
        fun down(n: android.view.accessibility.AccessibilityNodeInfo?): Boolean { n ?: return false; if (n.isScrollable) return n.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD); return (0 until n.childCount).any { down(n.getChild(it)) } }
        until("read to the end", 40) { down(rt()); Thread.sleep(500); find(rt(), "Saya dah baca dan setuju") }; pressText(rt(), "Teruskan"); Thread.sleep(500); assertFalse("not ticked yet", Terms.ok(c))
        until("tick", 10) { pressText(rt(), "Saya dah baca dan setuju") }; Thread.sleep(500); shot("1a-terms-end"); until("continue", 10) { pressText(rt(), "Teruskan"); Thread.sleep(400); Terms.ok(c) }
        until("plan page", 10) { find(ins.uiAutomation.rootInActiveWindow, "Guna kod") }; shot("1b-plan"); ins.uiAutomation.performGlobalAction(1); Thread.sleep(800)
        // later the page shows when this phone agreed
        assertTrue(System.currentTimeMillis() - Prefs(c).termsAt < 600_000); go(TermsActivity::class.java); until("date of agreeing", 10) { find(rt(), "✓ Anda setuju pada " + java.text.SimpleDateFormat("dd.MM.yyyy, HH:mm", java.util.Locale.US).format(java.util.Date(Prefs(c).termsAt))) }; shot("1c-agreed"); ins.uiAutomation.performGlobalAction(1); Thread.sleep(800)
        go(ParentActivity::class.java); until("look inside without a camera", 10) { find(ins.uiAutomation.rootInActiveWindow, "+ Tambah kamera bayi") }; shot("2-pair"); assertNull(ParentService.inst)
        for (b in listOf("Video", "Suara", "Lampu")) tap(b); tap("Bunyi tidur"); tap("Hujan"); shot("2b-sleep"); ins.uiAutomation.performGlobalAction(1); Thread.sleep(600); tap("Lagi"); shot("2c-more"); ins.uiAutomation.performGlobalAction(1); Thread.sleep(600)
        tap("Rakaman"); Thread.sleep(1500); shot("2d-rec"); ins.uiAutomation.performGlobalAction(1); Thread.sleep(800); assertNull(ParentService.inst)
        go(BabyActivity::class.java)
        until("baby service", 15) { BabyService.inst != null }
        BabyService.inst!!.checkSilence = false
        until("wifi address", 40) { !BabyService.inst!!.qr().contains("|0.0.0.0|") }
        Thread.sleep(2500); shot("3-baby")
        // dark page: the screen may go off; touched again it stays on
        fun page(): BabyActivity? { var a: BabyActivity? = null; ins.runOnMainSync { a = androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED).filterIsInstance<BabyActivity>().firstOrNull() }; return a }
        assertTrue(page()!!.lit); tap("Malap"); until("screen may go off", 6) { page()?.lit == false }; ins.uiAutomation.performGlobalAction(1); until("screen stays on", 6) { page()?.lit == true }
        // a switch went off later: the baby page says so
        Prefs(c).paired = true; sh("appops set ${c.packageName} SYSTEM_ALERT_WINDOW ignore"); until("one step left", 10) { Boot.steps(c) == 1 && find(ins.uiAutomation.rootInActiveWindow, "Sediakan telefon · 1 langkah ›") }; shot("3s-line"); sh("appops set ${c.packageName} SYSTEM_ALERT_WINDOW allow"); until("line gone", 10) { !find(ins.uiAutomation.rootInActiveWindow, "Sediakan telefon · 1 langkah ›") }; Prefs(c).paired = false
        // the log remembers why the camera was not on
        val box = java.io.File(c.cacheDir, "logtest").apply { deleteRecursively(); mkdirs() }; val cw = object : android.content.ContextWrapper(c) { override fun getFilesDir() = box }
        val b0 = System.currentTimeMillis() / 1000 - 50_000; CryLog(cw).apply { next = 2; alive(b0); alive(b0 + 100); alive(b0 + 1000); next = 1; alive(b0 + 5000); alive(b0 + 5060) }.watched().let { assertEquals("[[$b0,100,0],[${b0 + 1000},0,3],[${b0 + 5000},60,1]]", it.toString()) }
        // sound line: only the opus line changes, once
        val sd = "a=rtpmap:111 opus/48000/2\r\na=fmtp:111 minptime=10;useinbandfec=1\r\na=fmtp:96 x=1\r\n"; assertEquals(sd.replace("fec=1", "fec=1;usedtx=1"), Rtc.quietLine(sd)); assertEquals(Rtc.quietLine(sd), Rtc.quietLine(Rtc.quietLine(sd))); assertEquals("x", Rtc.quietLine("x"))
        // night light: off until asked for, then orange and with the camera on the screen side; afterwards everything as before
        assertFalse(BabyService.inst!!.glowing); ui { BabyService.inst!!.glow(true) }; until("glowing", 8) { BabyService.inst!!.glowing && Prefs(c).front }; shot("3d-glow"); ui { BabyService.inst!!.glow(false) }; until("glow off", 8) { !BabyService.inst!!.glowing && !Prefs(c).front }; Thread.sleep(1500)
        // no WiFi, only mobile data: the QR is there at once, and it is enough to connect
        sh("svc wifi disable"); until("data QR", 20) { BabyService.inst!!.qr().contains("|0.0.0.0|") && find(ins.uiAutomation.rootInActiveWindow, "Sedia · Data") }; shot("3b-data")
        Prefs(c).pair = Pair.parse(BabyService.inst!!.qr())!!; assertFalse(Pro.started(c)); go(ParentActivity::class.java)
        until("connected with data on both phones", 70) { ParentService.inst?.let { it.on && it.isFar } == true }; assertTrue("free days start now", Pro.started(c)); assertFalse(ParentService.inst!!.watching)
        // the back arrow keeps listening
        tap("Kembali"); Thread.sleep(1500); assertTrue(find(ins.uiAutomation.rootInActiveWindow, "Telefon ini untuk?")); assertTrue(ParentService.inst!!.on); shot("3c-home")
        // page closed: few messages and hardly any sound packets while the room is silent; crying is still told at once
        fun packets(): Long { val pc = ParentService::class.java.getDeclaredField("pcNow").apply { isAccessible = true }.get(ParentService.inst) as org.webrtc.PeerConnection; val l = java.util.concurrent.CountDownLatch(1); var n = -1L
            pc.getStats { r -> n = r.statsMap.values.firstOrNull { it.type == "inbound-rtp" && it.members["kind"] == "audio" }?.members?.get("packetsReceived")?.toString()?.toLong() ?: -1L; l.countDown() }; l.await(5, java.util.concurrent.TimeUnit.SECONDS); return n }
        Thread.sleep(16_000); val w0 = BabyService.inst!!.said; val q0 = packets(); Thread.sleep(10_000); val w1 = BabyService.inst!!.said - w0; val q1 = packets() - q0; android.util.Log.i("pbfar", "closed page: $w1 messages, $q1 sound packets in 10 s")
        assertTrue("messages $w1", w1 in 3..8); assertTrue("sound $q1", q0 > 0 && q1 < 350)
        ui { ParentService.inst!!.quiet(true); weep(LogicTone.cry()) }; until("cry", 20) { BabyService.inst!!.cry.isCrying() || run { ui { weep(LogicTone.cry()) }; BabyService.inst!!.cry.isCrying() } }; val w2 = BabyService.inst!!.said; Thread.sleep(2500); assertTrue("fast while crying", BabyService.inst!!.said - w2 >= 4)
        until("calm", 40) { !BabyService.inst!!.cry.isCrying() }; ui { ParentService.inst!!.quiet(false) }; assertNull(ParentService.inst!!.alarm)
        // home WiFi is back: changes over by itself, and the saved address is learned
        sh("svc wifi enable"); until("over to WiFi", 90) { ParentService.inst!!.let { it.on && !it.isFar } }; assertFalse(Prefs(c).pair!!.ip == Net.NONE)
        // leaving home while connected: the WiFi goes away, the phones find each other over data by themselves
        val gone0 = SystemClock.elapsedRealtime(); sh("svc wifi disable"); until("left home, back over data", 90) { ParentService.inst!!.let { it.on && it.isFar } }; android.util.Log.i("pbfar", "left home: back after ${(SystemClock.elapsedRealtime() - gone0) / 1000} s")
        sh("svc wifi enable"); until("home again", 90) { ParentService.inst!!.let { it.on && !it.isFar } }
        // a new QR locks the old phone out
        val oldKey = Prefs(c).pair!!
        val fr = java.util.concurrent.CountDownLatch(1); val fe = java.util.concurrent.CountDownLatch(1); Link(java.net.Socket(oldKey.ip, oldKey.port), false, Wire.unb64(oldKey.key), { _, _ -> fr.countDown() }, { _, _ -> }, { fe.countDown() }, "file").start(); assertTrue("recordings line", fr.await(8, java.util.concurrent.TimeUnit.SECONDS))
        ui { BabyService.inst!!.renew() }; assertTrue("recordings line closed too", fe.await(3, java.util.concurrent.TimeUnit.SECONDS)); Thread.sleep(6000); assertFalse(ParentService.inst!!.on); assertFalse(Finder.wifi(c, oldKey)); assertFalse(BabyService.inst!!.qr().contains(oldKey.key))
        ui { ParentService.inst!!.ok(); c.stopService(Intent(c, ParentService::class.java)) }; ui { Prefs(c).forget(oldKey.id) }; Thread.sleep(1500); go(BabyActivity::class.java); Thread.sleep(1500)
        Prefs(c).pair = Pair.parse(BabyService.inst!!.qr())!!
        c.startActivity(Intent(c, ParentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        until("connected", 30) { ParentService.inst?.on == true }
        until("video frames", 25) { ParentService.inst!!.video.frames > 20 }
        until("status", 10) { ParentService.inst!!.babyBat >= 0 }
        Thread.sleep(1500); shot("4-parent")
        // the phone is allowed to stop the app: say so, and stop saying it once that is put right
        assertFalse(act()!!.warn.visibility == android.view.View.VISIBLE)
        sh("dumpsys deviceidle whitelist -${c.packageName}"); until("warns that it may stop", 12) { act()!!.warn.visibility == android.view.View.VISIBLE && ParentService.inst!!.babyRisk }; shot("4w-warn")
        sh("dumpsys deviceidle whitelist +${c.packageName}"); until("warning gone", 12) { act()!!.warn.visibility != android.view.View.VISIBLE && !ParentService.inst!!.babyRisk }

        // crying -> alarm
        ui { ParentService.inst!!.quiet(true) }
        val v = LogicTone.cry()
        ui { weep(v) }
        // alarm switched off: hears the cry but stays silent, and says so on the screen; the baby still cries when it is switched on again
        until("baby heard", 25) { BabyService.inst!!.cry.isCrying() || run { ui { weep(v) }; BabyService.inst!!.cry.isCrying() } }; Thread.sleep(1500); assertNull(ParentService.inst!!.alarm); shot("4c-off"); ui { ParentService.inst!!.quiet(false); weep(v) }
        until("cry alarm", 10) { ParentService.inst!!.alarm == ParentService.Alarm.CRY }
        shot("5-alarm"); ui { ParentService.inst!!.ok() }; assertNull(ParentService.inst!!.alarm)

        // a stranger with the wrong key gets nothing
        val p = Prefs(c).pair!!; var ready = false; val end = java.util.concurrent.CountDownLatch(1)
        Link(java.net.Socket(p.ip, p.port), false, Wire.unb64(Wire.random(16)), { _, _ -> ready = true }, { _, _ -> }, { end.countDown() }).start()
        end.await(12, java.util.concurrent.TimeUnit.SECONDS); assertFalse(ready); assertEquals(1, BabyService.inst!!.parents)

        // baby phone dies -> alarm; comes back -> connects by itself
        ui { c.stopService(Intent(c, BabyService::class.java)) }
        until("lost notice", 40) { ParentService.inst!!.told == ParentService.Alarm.LOST }; assertNull(ParentService.inst!!.alarm)      // a notification, not an alarm
        shot("6-lost")
        ui { androidx.core.content.ContextCompat.startForegroundService(c, Intent(c, BabyService::class.java)) }
        until("back", 40) { BabyService.inst?.checkSilence = false; ParentService.inst!!.on }
        assertNull(ParentService.inst!!.alarm)
        val f0 = ParentService.inst!!.video.frames; until("video again", 25) { ParentService.inst!!.video.frames > f0 + 10 }
        shot("7-back")

        // a short WiFi break, the baby phone stays on
        ui { ParentService.inst!!.hangUp() }; until("dropped", 5) { !ParentService.inst!!.on }; until("rejoined", 30) { ParentService.inst!!.on }
        val f2 = ParentService.inst!!.video.frames; until("video after a break", 25) { ParentService.inst!!.video.frames > f2 + 10 }

        // saved cameras: online or not, and switching without a scan
        val real = Prefs(c).pair!!; val gone = Pair("goneCam1", Wire.random(16), "10.0.2.99", 47815); Prefs(c).pair = gone; Prefs(c).name(gone.id, "Bilik lama", true); Prefs(c).pair = real
        assertEquals(2, Prefs(c).cams().size); assertTrue(Prefs(c).cams().any { it.pair.id == real.id && !it.name.startsWith("Kamera") }); val rn = Prefs(c).cams().first { it.pair.id == real.id }.name
        tap("Pilih kamera"); until("list shows both", 20) { find(ins.uiAutomation.rootInActiveWindow, "● Online · WiFi") && find(ins.uiAutomation.rootInActiveWindow, "○ Tak online") }; shot("4b-cams")
        tap("Bilik lama"); until("confirm", 5) { pressText(ins.uiAutomation.rootInActiveWindow, "Tukar") || pressText(ins.uiAutomation.rootInActiveWindow, "TUKAR") }; until("other camera chosen", 15) { Prefs(c).pair?.id == gone.id && ParentService.inst?.on == false }; Thread.sleep(1500)
        val yest = System.currentTimeMillis() - 86_400_000; Prefs(c).last(gone.id, yest); assertTrue("last online of the real one", System.currentTimeMillis() - Prefs(c).last(real.id) < 120_000)
        assertTrue(clock(yest).contains("/")); assertEquals(5, clock(System.currentTimeMillis()).length); assertEquals(1500L, Tries.pause(1000)); assertEquals(30_000L, Tries.pause(900_000))
        tap("Pilih kamera"); until("real one seen online from the list", 45) { find(ins.uiAutomation.rootInActiveWindow, "● Online · WiFi") && find(ins.uiAutomation.rootInActiveWindow, "○ Tak online · terakhir " + clock(yest)) }; shot("4c-last"); tap(rn); until("back without a scan", 40) { ParentService.inst?.on == true }
        assertTrue(Finder.wifi(c, real)); assertFalse("wrong key is not online", Finder.wifi(c, real.copy(key = Wire.random(16))))
        ui { Prefs(c).forget(gone.id) }; assertEquals(1, Prefs(c).cams().size)

        // recording: starts by itself on a cry, with the seconds before it; the parent can fetch it
        Copier.off = true; Recorder.CRY_TAIL = 4000; ui { ParentService.inst!!.rec(1, 2) }; until("camera for recording", 15) { BabyService.inst!!.recState == "READY" }; Thread.sleep(9000)
        assertEquals(0, BabyService.inst!!.clips.list().size)
        ui { BabyService.inst!!.cry.reset(); weep(v) }
        until("recording", 10) { BabyService.inst!!.recState == "WRITING" }
        until("clip saved", 25) { BabyService.inst!!.clips.list().isNotEmpty() }; ui { ParentService.inst!!.ok() }
        val clip = BabyService.inst!!.clips.list().first(); assertTrue(clip.name, "-cry" in clip.name)
        val lite = BabyService.inst!!.clips.lite(clip); android.util.Log.i("pb", "sizes ${clip.length()} light ${lite.length()}"); assertTrue("light copy", lite.length() > 5000)
        android.media.MediaMetadataRetriever().let { q -> q.setDataSource(lite.path); assertTrue("light length " + q.extractMetadata(9), q.extractMetadata(9)!!.toLong() > 8000); assertEquals("yes", q.extractMetadata(17)); assertEquals("yes", q.extractMetadata(16)); assertEquals(640, maxOf(q.extractMetadata(18)!!.toInt(), q.extractMetadata(19)!!.toInt())) }
        val mr = android.media.MediaMetadataRetriever(); mr.setDataSource(clip.path)
        assertTrue("length " + mr.extractMetadata(9), mr.extractMetadata(9)!!.toLong() > 8000); assertEquals("yes", mr.extractMetadata(17)); assertEquals("yes", mr.extractMetadata(16))
        mr.getFrameAtTime(3_000_000)!!.let { b -> File(c.getExternalFilesDir(null), "clip.png").outputStream().use { o -> b.compress(Bitmap.CompressFormat.PNG, 90, o) } }
        ui { ParentService.inst!!.rec(2, 2) }; Thread.sleep(1500)
        go(RecActivity::class.java); Thread.sleep(5000); shot("10-rec")
        until("open clip", 15) { press(ins.uiAutomation.rootInActiveWindow) { it.startsWith("Menangis") } }; until("plays", 20) { RecActivity.played != null }; Thread.sleep(1500); shot("11-play")
        // save: a copy in this phone's gallery
        fun inGallery(): Int = c.contentResolver.query(android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI, null, "_display_name LIKE 'ProBaby-%'", null, null)?.use { it.count } ?: 0
        val g0 = inGallery(); tap("Simpan"); until("in the gallery", 15) { inGallery() == g0 + 1 }; Thread.sleep(500)
        tap("Kekal"); until("kept", 10) { BabyService.inst!!.clips.list().any { Clips.kept(it.name) } }
        // the oldest go first, kept ones stay
        val cl = BabyService.inst!!.clips; for (i in 1..5) File(cl.dir, "2020010$i-000000-all.mp4").writeBytes(ByteArray(1_000_000))
        assertTrue(cl.room(cl.list().sumOf { it.length() } - 1_500_000, 0, 0)); val left = cl.list().map { it.name }
        assertFalse("20200101-000000-all.mp4" in left); assertFalse("20200102-000000-all.mp4" in left); assertTrue("20200103-000000-all.mp4" in left); assertTrue(left.any { Clips.kept(it) })
        assertNull(cl.answer(org.json.JSONObject().put("t", "get").put("n", "../shared_prefs/pb.xml")))
        c.startActivity(Intent(c, ParentActivity::class.java).putExtra("zone", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)); Thread.sleep(3500); shot("12-zone")
        until("save area", 10) { pressText(ins.uiAutomation.rootInActiveWindow, "Simpan") }
        // recording goes on with no parent connected (its own microphone), and movement never rings
        ui { ParentService.inst!!.rec(3, 2) }; until("always on", 10) { BabyService.inst!!.recState == "WRITING" }; assertNull(ParentService.inst!!.alarm)
        ui { ParentService.inst!!.rec(0, 2) }; until("off", 10) { BabyService.inst!!.recState == "OFF" }

        // talk: the baby phone really receives the parent's voice, and only while held
        fun heard() = BabyService.inst!!.heardFromParents()
        val h0 = heard(); Thread.sleep(2000); val idle = heard() - h0
        ui { ParentService.inst!!.talk(true) }; until("talking", 5) { BabyService.inst!!.talking }; Thread.sleep(3000); val h1 = heard(); shot("13-talk"); ui { ParentService.inst!!.talk(false) }
        assertTrue("voice $idle -> ${h1 - h0}", h1 - h0 > idle + 50); Thread.sleep(1500); val h2 = heard(); Thread.sleep(1500); assertTrue("mic closed", heard() - h2 < 20); assertFalse(BabyService.inst!!.talking)
        // tap = locked, hands-free: the baby is heard in the pauses and muted while the parent speaks
        tap("Cakap"); until("locked", 5) { ParentService.inst!!.locked }; Thread.sleep(1500); assertFalse(ParentService.inst!!.speaking); assertFalse(BabyService.inst!!.talking)
        fun say(loud: Boolean) { val q = ShortArray(480) { if (loud) (5000 * Math.sin(it * 0.05)).toInt().toShort() else 0 }; for (i in 1..120) { ParentService.inst!!.hear(q, 480, 48000, 1); Thread.sleep(10) } }
        say(true); until("speaking", 5) { ParentService.inst!!.speaking && BabyService.inst!!.talking }; shot("13b-lock"); say(false); say(false); until("listening again", 8) { !ParentService.inst!!.speaking && !BabyService.inst!!.talking }; assertTrue(ParentService.inst!!.locked)
        tap("Tamat"); until("unlocked", 5) { !ParentService.inst!!.talking }
        // the whole picture, nothing cut off
        act()!!.let { a -> val v = a.view!!; val st = v.parent as android.view.View; android.util.Log.i("pb", "picture ${v.width}x${v.height} in ${st.width}x${st.height}, shape ${a.shape}"); assertTrue(a.shape > 0f && v.height <= st.height && v.width <= st.width && Math.abs(v.width / v.height.toFloat() - a.shape) < 0.02f) }
        // battery: with a measured fall of 0.7 % an hour, 80 % lasts about 4 days
        ui { ParentService::class.java.getDeclaredField("fuel").apply { isAccessible = true }.set(ParentService.inst, Fuel("0.7;" + System.currentTimeMillis())) }
        sh("dumpsys battery unplug"); sh("dumpsys battery set level 80"); until("days left", 20) { ParentService.inst!!.hoursLeft in 100..115 }; Thread.sleep(1500); shot("13a-battery"); sh("dumpsys battery reset"); until("charging: no answer needed", 20) { ParentService.inst!!.hoursLeft == -1 }
        // tap on the picture: a square here, focus on the baby phone
        val foc0 = Light.focused; sh("input tap 540 1000"); Thread.sleep(700); shot("13d-focus"); until("focus on the baby phone", 6) { Light.focused > foc0 && Light.at != null }; android.util.Log.i("pb", "focus " + Light.at!!.joinToString()); assertTrue(Light.at!!.all { it in 0.2f..0.8f })
        ui { ParentService.inst!!.autoFocus() }; until("auto focus", 5) { Light.at == null }
        assertEquals(0.5f, Light.spot(0.5f, 0.5f, 90, 4f / 3, 16f / 9).first, 0.001f); Light.spot(0f, 0f, 90, 4f / 3, 16f / 9).let { assertEquals(0f, it.first, 0.001f); assertEquals(0.875f, it.second, 0.001f) }
        // the video keeps moving and is measured; recording by hand; every recording comes to this phone by itself
        until("measured", 15) { ParentService.inst!!.vh > 0 && ParentService.inst!!.vf > 0 }; android.util.Log.i("pb", "video ${ParentService.inst!!.vh}p ${ParentService.inst!!.vf} fps ${ParentService.inst!!.vw}")
        val nr = BabyService.inst!!.clips.list().size; tap("Rakam sekarang"); until("by hand", 10) { ParentService.inst!!.recNow && BabyService.inst!!.recState == "WRITING" }; Thread.sleep(6000); shot("13k-recnow"); tap("Rakam sekarang"); until("hand clip", 10) { BabyService.inst!!.clips.list().size == nr + 1 }
        val hc = BabyService.inst!!.clips.list().first(); Copier.off = false; Copier.polite = false; val copy = File(Shelf.dir(c, Prefs(c).pair!!.id), Shelf.base(hc.name) + ".mp4"); until("copied by itself", 40) { copy.exists() }; assertEquals(hc.length(), copy.length()); assertTrue(copy.readBytes().contentEquals(hc.readBytes())); Copier.off = true
        RecActivity.played = null; go(RecActivity::class.java); Thread.sleep(3500); shot("13l-ready"); until("play own copy", 10) { press(ins.uiAutomation.rootInActiveWindow) { it.startsWith("Main Rakaman Hari ini") } }; until("plays own copy", 8) { RecActivity.played == hc.name }; until("back to the camera", 20) { act()?.hasWindowFocus() == true || run { ins.uiAutomation.performGlobalAction(1); Thread.sleep(1800); false } }
        hc.delete(); BabyService.inst!!.clips.lite(hc).delete(); copy.delete()
        // a dark room is lifted, zoom, floating window
        ui { act()!!.look.lift = 1f; act()!!.look.back = 1f; act()!!.look.zoom = 2f; act()!!.look.cx = 0.6f }; Thread.sleep(250); shot("13e-zoom"); ui { act()!!.look.zoom = 1f; act()!!.look.cx = 0.5f }
        // the way people come in: through the first page, which then lies under the video
        c.startActivity(Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK).putExtra("home", true)); Thread.sleep(2500); go(ParentActivity::class.java); until("camera page over the first page", 15) { act()?.hasWindowFocus() == true }; until("video there", 15) { val n = ParentService.inst!!.video.frames; Thread.sleep(500); ParentService.inst!!.video.frames > n + 2 }
        tap("Video terapung"); until("floating", 8) { act()?.isInPictureInPictureMode == true }; Thread.sleep(4000); shot("13f-pip"); assertTrue("stays small", act()?.isInPictureInPictureMode == true); val fp = ParentService.inst!!.video.frames; until("floating video moves", 8) { ParentService.inst!!.video.frames > fp + 10 }
        go(ParentActivity::class.java); until("whole again", 12) { act()?.isInPictureInPictureMode == false }; Thread.sleep(1500); shot("13g-back")
        // a phone without a working picture-in-picture: our own window
        sh("appops set ${c.packageName} SYSTEM_ALERT_WINDOW allow"); Thread.sleep(1500); Prefs(c).noPip = true; tap("Video terapung"); until("own window", 8) { ParentService.inst!!.box != null }; Thread.sleep(3500); assertTrue(ParentService.inst!!.watching); shot("13m-box")
        val fb = ParentService.inst!!.video.frames; until("own window moves", 8) { ParentService.inst!!.video.frames > fb + 10 }
        go(ParentActivity::class.java); until("own window gone", 12) { ParentService.inst!!.box == null && ParentService.inst!!.watching }; Prefs(c).noPip = false; Thread.sleep(1500)
        // soothing: a cry starts the song and does not ring yet
        ui { ParentService.inst!!.ok(); ParentService.inst!!.soothe(true) }; Thread.sleep(800); ui { BabyService.inst!!.cry.reset(); weep(v) }
        until("soothing", 5) { ParentService.inst!!.soothing && BabyService.inst!!.sound.kind == 4 }; Thread.sleep(1500); assertNull(ParentService.inst!!.alarm); shot("13h-soothe"); ui { BabyService.inst!!.cry.reset(); ParentService.inst!!.soothe(false) }; until("song off", 5) { BabyService.inst!!.sound.kind == 0 }; Thread.sleep(1200); ui { ParentService.inst!!.ok() }
        // two baby cameras at once (here both are the same phone): pictures, alarm with the name, and off again
        val mainPair = Prefs(c).pair!!; Prefs(c).apply { pair = mainPair.copy(id = "zzzzzzzz"); name("zzzzzzzz", "Bilik dua", true); pair = mainPair }
        go(AllActivity::class.java); until("second camera", 30) { ParentService.inst!!.sides.firstOrNull()?.let { it.on && it.video.frames > 20 } == true && ParentService.inst!!.video.frames > 20 }; Thread.sleep(1500); shot("13i-all")
        assertNull(ParentService.inst!!.alarm); ui { ParentService.inst!!.ring(ParentService.Alarm.CRY, "Bilik dua") }; Thread.sleep(1500); shot("13j-allalarm"); ui { ParentService.inst!!.ok() }
        ui { ParentService.inst!!.together(false) }; until("one parent again", 15) { BabyService.inst!!.parents == 1 }; Prefs(c).forget("zzzzzzzz"); assertEquals(mainPair.id, Prefs(c).pair!!.id); go(ParentActivity::class.java); Thread.sleep(1500)
        // picture quality really arrives, and the whole-screen view
        ui { ParentService.inst!!.hd(1) }; until("HD arrives", 40) { ParentService.inst!!.video.size > 500_000 }; ui { ParentService.inst!!.hd(0) }; until("saver arrives", 30) { ParentService.inst!!.video.size in 1..(480 * 640) }; ui { ParentService.inst!!.hd(1) }; until("HD again", 40) { ParentService.inst!!.video.size > 500_000 }
        shot("13c-button")
        fun pa(): ParentActivity? { var a: ParentActivity? = null; ins.runOnMainSync { a = androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED).filterIsInstance<ParentActivity>().firstOrNull() }; return a }
        val glass = android.graphics.Point().also { @Suppress("DEPRECATION") (c.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager).defaultDisplay.getRealSize(it) }; val small = pa()!!.view!!.width
        sh("settings put secure immersive_mode_confirmations confirmed")      // Android's own one-time explanation would cover the page
        tap("Penuhkan skrin"); until("picture as wide as the phone", 8) { pa()?.view?.width == glass.x }; Thread.sleep(2000); shot("13c-full"); run { val st = pa()!!.view!!.parent as android.view.View; val sb = StringBuilder(); var x: android.view.View? = st; while (x != null) { val o = IntArray(2); x.getLocationOnScreen(o); sb.append("${x.javaClass.simpleName} y${o[1]} h${x.height} pad${x.paddingTop} top${x.top}; "); x = x.parent as? android.view.View }; sb.append("cut ${pa()!!.window.attributes.layoutInDisplayCutoutMode} ${st.rootWindowInsets}"); android.util.Log.i("pbfar", "full: $sb"); assertEquals("full: $sb", glass.y, st.height) }
        tap("Penuhkan skrin"); until("small again", 8) { pa()?.view?.width == small }; tap("Penuhkan skrin"); until("full again", 8) { pa()?.view?.width == glass.x }; ins.uiAutomation.performGlobalAction(1); until("back leaves full screen only", 8) { pa()?.view?.width == small }; Thread.sleep(800); shot("13c-after")
        // sleep sound, light answer, cry log
        tap("Bunyi tidur"); tap("Lagu tidur"); until("lullaby", 5) { BabyService.inst!!.sound.kind == 4 }; shot("14-sleep"); tap("Lagu tidur"); until("quiet", 5) { BabyService.inst!!.sound.kind == 0 }; Thread.sleep(500)
        // the parent's own song: sent to the baby phone, plays there, can be removed
        val wav = File(c.cacheDir, "Lagu Ujian.wav"); wav.outputStream().use { o -> val n = 44100 * 2 * 20; val h = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN); h.put("RIFF".toByteArray()).putInt(36 + n).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(44100).putInt(88200).putShort(2).putShort(16).put("data".toByteArray()).putInt(n); o.write(h.array())
            val b = java.nio.ByteBuffer.allocate(n).order(java.nio.ByteOrder.LITTLE_ENDIAN); for (i in 0 until n / 2) b.putShort((3000 * Math.sin(i * 0.2)).toInt().toShort()); o.write(b.array()) }
        SongsActivity.testPick = wav; tap("Bunyi tidur"); tap("Lagu saya"); until("song page ready", 20) { find(ins.uiAutomation.rootInActiveWindow, "Belum ada lagu") }
        until("add", 5) { pressText(ins.uiAutomation.rootInActiveWindow, "+ Tambah lagu") }; until("song arrived", 40) { BabyService.inst!!.songs.file("Lagu Ujian.wav") != null }
        assertArrayEquals(wav.readBytes(), BabyService.inst!!.songs.file("Lagu Ujian.wav")!!.readBytes()); Thread.sleep(1500); tap("Lagu Ujian.wav"); until("song plays", 10) { BabyService.inst!!.sound.kind == 5 }; Thread.sleep(3000); assertEquals("still playing", 5, BabyService.inst!!.sound.kind); shot("14b-songs")
        tap("Lagu Ujian.wav"); until("song stops", 10) { BabyService.inst!!.sound.kind == 0 }
        val sg = BabyService.inst!!.songs; val evil = sg.answer(org.json.JSONObject().put("t", "sput").put("n", "../../shared_prefs/pb.xml").put("z", 3).put("o", 0).put("d", "AAAA"))!!; assertFalse(evil.optString("done").contains("/")); assertTrue(sg.list().all { it.parentFile!!.name == "songs" })
        assertEquals("big", sg.answer(org.json.JSONObject().put("t", "sput").put("n", "x").put("z", 90_000_000).put("o", 0).put("d", "AAAA"))!!.optString("w")); ins.uiAutomation.performGlobalAction(1); Thread.sleep(1500)
        ui { ParentService.inst!!.light(true) }; Thread.sleep(1500); ui { ParentService.inst!!.light(false) }; until("light off", 5) { !BabyService.inst!!.lit }
        go(LogActivity::class.java); until("log", 10) { (ParentService.inst!!.log?.length() ?: 0) > 0 }; Thread.sleep(2500); shot("15-log")
        c.startActivity(Intent(c, ParentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)); Thread.sleep(1500)
        tap("Lagi"); shot("16-more")
        // cool mode: small video still arrives; the recording camera sleeps until a cry, then records
        ui { ParentService.inst!!.cool(true) }; Thread.sleep(3000); val f3 = ParentService.inst!!.video.frames; until("video in cool mode", 20) { ParentService.inst!!.video.frames > f3 + 10 }
        val n0 = BabyService.inst!!.clips.list().size; ins.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME); ui { ParentService.inst!!.rec(1, 2) }
        until("camera asleep", 25) { !BabyService.inst!!.cameraOn }
        ui { BabyService.inst!!.cry.reset(); weep(v) }
        until("camera woke", 5) { BabyService.inst!!.cameraOn }; Recorder.CRY_TAIL = 8000; until("cool clip", 40) { BabyService.inst!!.clips.list().size > n0 }; Recorder.CRY_TAIL = 4000
        ui { ParentService.inst!!.ok(); ParentService.inst!!.rec(0, 2); ParentService.inst!!.cool(false) }
        c.startActivity(Intent(c, ParentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)); Thread.sleep(2000)
        // three parent phones at once
        val more = (1..2).map { val seen = Tap(); var pr: Peer? = null; val h = android.os.Handler(android.os.Looper.getMainLooper())
            val l = Link(java.net.Socket(p.ip, p.port), false, Wire.unb64(p.key), { l, _ -> h.post { pr = Peer(Rtc.parent, l, { tr -> if (tr is org.webrtc.VideoTrack) tr.addSink(seen) }, {}); l.send(org.json.JSONObject().put("t", "video").put("on", true)) } }, { l, j -> h.post { pr?.take(j) } }, { })
            l.start(); Thread { while (!l.closed) { l.send(org.json.JSONObject().put("t", "ping")); Thread.sleep(2000) } }.start(); Triple(l, seen) { pr?.close() } }
        until("three parents", 15) { BabyService.inst!!.parents == 3 }; until("all see video", 30) { more.all { it.second.frames > 10 } }
        val f4 = ParentService.inst!!.video.frames; until("first still sees", 15) { ParentService.inst!!.video.frames > f4 + 5 }
        more.forEach { it.first.close(); ui { it.third() } }; until("one parent", 15) { BabyService.inst!!.parents == 1 }

        // data mode: leave the WiFi path, meet over the internet (a local stand-in for the real database)
        ui { ParentService.inst!!.data(true) }; until("baby data on", 10) { Prefs(c).data }; Thread.sleep(3000)
        // trial over: data stays shut and says why; paying opens it
        Pro.testTrial(c, 1000L); assertFalse(Pro.ok(c))
        ui { ParentService.farOnly = true; ParentService.inst!!.hangUp() }
        until("asks for Pro", 20) { ParentService.inst!!.trouble == ParentService.Trouble.PRO && !ParentService.inst!!.on }; Thread.sleep(3000); assertFalse(ParentService.inst!!.on)
        fun web(u: String) = java.net.URL(u).readText()
        go(ProActivity::class.java); Thread.sleep(2000); shot("17-pro")
        var r1 = ""; val done = java.util.concurrent.CountDownLatch(1); ui { Pro.buy(c, "ujian@contoh.com") { u, e -> r1 = u ?: "err $e"; done.countDown() } }; done.await(60, java.util.concurrent.TimeUnit.SECONDS)
        assertTrue(r1, r1.endsWith("/bill1")); val bill = org.json.JSONObject(web("http://10.0.2.2:8091/last"))
        assertEquals("1200", bill.getString("billAmount")); assertEquals("wiwi8nve", bill.getString("categoryCode")); assertEquals("1", bill.getString("enableDuitNowQR")); assertEquals("0", bill.getString("chargeDuitNowQR")); assertEquals(Pro.waiting(c), bill.getString("billExternalReferenceNo"))
        Thread.sleep(8000); assertFalse("not paid yet", Pro.paid(c))
        // the buttons themselves: no email, a wrong code, and a second bill opened by mistake
        fun type(n: android.view.accessibility.AccessibilityNodeInfo?, label: String, v: String): Boolean { n ?: return false; if (n.isEditable && n.contentDescription?.toString() == label) return n.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SET_TEXT, android.os.Bundle().apply { putCharSequence(android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, v) }); return (0 until n.childCount).any { type(n.getChild(it), label, v) } }
        val root = { ins.uiAutomation.rootInActiveWindow }; val first = Pro.waiting(c)
        until("pay button", 10) { pressText(root(), "Bayar RM12") }; until("asks for the email", 10) { find(root(), "Semak email") }
        until("code field", 10) { type(root(), "Kod Pro / Promo", "SALAH2026") }; until("code button", 10) { pressText(root(), "Guna kod") }; until("wrong code", 30) { find(root(), "Kod salah") }; shot("17b-code")
        web("http://10.0.2.2:8091/noqr"); until("email field", 10) { type(root(), "Email", "ujian@contoh.com") }; until("pay button again", 10) { pressText(root(), "Bayar RM12") }; until("second bill, without QR", 40) { Pro.waits(c).size == 2 }; Thread.sleep(4000); shot("17c-bill"); go(ProActivity::class.java); Thread.sleep(1500)
        // a forged "I paid" callback changes nothing
        try { web(Pro.base + "pb_callback?order_id=" + Pro.waiting(c) + "&status_id=1") } catch (e: Exception) {}; Thread.sleep(6000); assertFalse("forged", Pro.paid(c))
        web("http://10.0.2.2:8091/pay"); until("Pro active", 30) { Pro.paid(c) }; assertEquals("the first bill was the one paid", first, Pro.code(c)); Thread.sleep(1000); assertTrue(find(ins.uiAutomation.rootInActiveWindow, Pro.code(c))); shot("18-pro-on")
        // other phones: 3 in all, the 4th is refused, a made-up code too
        fun ask(code: String, dev: String): String { val h = java.net.URL(Pro.base + "pb_check").openConnection() as java.net.HttpURLConnection; h.requestMethod = "POST"; h.doOutput = true; h.setRequestProperty("Content-Type", "application/json"); h.outputStream.use { it.write("{\"code\":\"$code\",\"dev\":\"$dev\"}".toByteArray()) }; return org.json.JSONObject(h.inputStream.readBytes().decodeToString()).getString("status") }
        assertEquals("paid", ask(Pro.code(c), "phone-two-2")); assertEquals("paid", ask(Pro.code(c), "phone-three")); assertEquals("full", ask(Pro.code(c), "phone-four4")); assertEquals("paid", ask(Pro.code(c), "phone-two-2")); assertEquals("none", ask("PB-AAAA-AAAA-AAAA", "phone-two-2"))
        // a promo code for 2 phones, typed in small letters
        java.net.HttpURLConnection::class.java.let { val h = java.net.URL("http://10.0.2.2:8080/v1/projects/kukusanmy/databases/probaby/documents/promos?documentId=UJIAN2026").openConnection() as java.net.HttpURLConnection
            h.requestMethod = "POST"; h.doOutput = true; h.setRequestProperty("Content-Type", "application/json"); h.setRequestProperty("Authorization", "Bearer owner"); h.outputStream.use { it.write("{\"fields\":{\"max\":{\"integerValue\":\"2\"}}}".toByteArray()) }; assertEquals(200, h.responseCode) }
        assertEquals("paid", ask("ujian2026", "promo-one1")); assertEquals("paid", ask("UJIAN2026", "promo-two2")); assertEquals("full", ask("UJIAN2026", "promo-three")); assertEquals("paid", ask("UJIAN2026", "promo-one1")); assertEquals("none", ask("SALAH2026", "promo-one1"))
        c.startActivity(Intent(c, ParentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)); ui { ParentService.inst!!.ok() }
        until("far connected", 60) { ParentService.inst!!.on && ParentService.inst!!.isFar }
        Thread.sleep(3000); assertFalse("video must wait on data", ParentService.inst!!.watching); shot("8-data")
        ui { weep(v) }
        val calm = ParentService.inst!!.alarm; if (calm == null) until("cry alarm on data", 10) { ParentService.inst!!.alarm == ParentService.Alarm.CRY || BabyService.inst!!.cry.isCrying() }
        ui { ParentService.inst!!.ok() }; Thread.sleep(1500); tap("Video")
        val f1 = ParentService.inst!!.video.frames; until("video on data", 25) { ParentService.inst!!.video.frames > f1 + 10 }
        shot("8-datavideo")
        // recordings over mobile data: list, pictures and saving
        ui { ParentService.inst!!.rec(0, 2) }; go(RecActivity::class.java); until("gallery on data", 30) { find(ins.uiAutomation.rootInActiveWindow, "Menangis") }; Thread.sleep(4000); shot("8b-datarec")
        val g1 = inGallery(); until("save on data", 10) { press(ins.uiAutomation.rootInActiveWindow) { it.startsWith("Simpan Menangis") } }; until("saved over data", 60) { inGallery() == g1 + 1 }; RecActivity.played = null
        // an unseen recording starts while it is still arriving over data; then all are ticked and deleted
        // forget copies made earlier at home, so this one really comes over data
        Shelf.dir(c, Prefs(c).pair!!.id).listFiles()?.forEach { if (it.name.endsWith(".mp4") && BabyService.inst!!.clips.list().any { q -> "-cry" !in q.name && it.name.startsWith(q.name.take(15)) }) it.delete() }
        Clips.slow = 400; until("play on data", 10) { press(ins.uiAutomation.rootInActiveWindow) { it.startsWith("Main Rakaman Hari ini") || it.startsWith("Main Bergerak Hari ini") } }; until("plays on data", 15) { RecActivity.played?.endsWith("#") == true }; Clips.slow = 0; Thread.sleep(1500); shot("8c-dataplay"); ins.uiAutomation.performGlobalAction(1); Thread.sleep(1200)
        // the baby phone is out of reach: the list is still here
        ins.uiAutomation.performGlobalAction(1); Thread.sleep(800); ui { c.stopService(Intent(c, ParentService::class.java)) }; until("parent off", 5) { ParentService.inst == null }
        go(RecActivity::class.java); until("list without the baby phone", 10) { find(ins.uiAutomation.rootInActiveWindow, "Menangis") }; Thread.sleep(800); shot("8e-offline"); ins.uiAutomation.performGlobalAction(1); Thread.sleep(800)
        go(ParentActivity::class.java); val fa = System.currentTimeMillis(); until("far again", 60) { ParentService.inst?.on == true }; android.util.Log.i("pbfar", "again after ${System.currentTimeMillis() - fa} ms"); ui { ParentService.inst!!.ok() }; go(RecActivity::class.java); Thread.sleep(5000)
        until("tick all", 5) { press(ins.uiAutomation.rootInActiveWindow) { it == "Pilih semua" } }; Thread.sleep(500); shot("8d-all"); val cnt = BabyService.inst!!.clips.list().size
        until("delete all", 5) { pressText(ins.uiAutomation.rootInActiveWindow, "Padam ($cnt)") }; Thread.sleep(1000); until("sure", 5) { pressText(ins.uiAutomation.rootInActiveWindow, "Padam") || pressText(ins.uiAutomation.rootInActiveWindow, "PADAM") }
        until("light copies deleted", 15) { BabyService.inst!!.clips.dir.listFiles()!!.isEmpty() }
        until("all deleted", 15) { BabyService.inst!!.clips.list().isEmpty() && find(ins.uiAutomation.rootInActiveWindow, "Belum ada rakaman") }
        ins.uiAutomation.performGlobalAction(1); Thread.sleep(1500)
        assertTrue("seen online over data", Finder.data(c, real)); assertFalse(Finder.data(c, gone))
        // the baby phone itself left the time at the meeting place
        val twin = real.copy(id = "twinCam1"); Prefs(c).pair = twin; Prefs(c).pair = real; assertEquals(0L, Prefs(c).last(twin.id)); assertTrue(Finder.data(c, twin)); assertTrue("time from the baby phone", Prefs(c).last(twin.id) > System.currentTimeMillis() - 3_600_000); Prefs(c).forget(twin.id)
        // away: last online is shown, this phone may sleep on battery, and it is back at once when the baby phone returns
        go(ParentActivity::class.java); ui { c.stopService(Intent(c, BabyService::class.java)) }; until("lost", 40) { !ParentService.inst!!.on }; Thread.sleep(2000)
        until("away with the time", 60) { ParentService.inst!!.trouble == ParentService.Trouble.AWAY }; Thread.sleep(1500); shot("8f-away"); ui { ParentService.inst!!.ok() }
        ParentService.plugged = true; ParentService.restAfter = 0; Thread.sleep(6500); assertFalse("on the charger it stays awake", ParentService.inst!!.resting)
        ParentService.plugged = false; until("rests on battery", 40) { ParentService.inst!!.resting }
        Thread.sleep(75_000)     // the quick tries are over
        val fz = System.currentTimeMillis(); go(BabyActivity::class.java); until("baby returns", 15) { BabyService.inst != null }; BabyService.inst!!.checkSilence = false
        until("back by itself", 50) { ParentService.inst!!.on }; android.util.Log.i("pbfar", "returned after ${System.currentTimeMillis() - fz} ms"); until("awake again", 8) { !ParentService.inst!!.resting }; ParentService.plugged = null; ParentService.restAfter = 600_000L; go(ParentActivity::class.java); ui { ParentService.inst!!.ok() }
        // home again: back to WiFi by itself
        ParentService.farOnly = false; until("back on wifi", 60) { ParentService.inst!!.on && !ParentService.inst!!.isFar }; shot("9-wifi")
        // swiped away while working: both go on
        ui { ParentService.inst!!.onTaskRemoved(null); BabyService.inst!!.onTaskRemoved(null) }; Thread.sleep(1500); assertNotNull(ParentService.inst); assertNotNull(BabyService.inst)
        // baby phone stopped on purpose: rings once, and after OK a swipe closes the parent phone too
        // even when another alarm is ringing at that moment
        ui { ParentService.inst!!.ok(); ParentService.inst!!.ring(ParentService.Alarm.LOST) }
        ui { BabyService.inst!!.halt() }; Thread.sleep(1500); ui { ParentService.inst!!.ok() }; until("told it was stopped", 10) { ParentService.inst!!.told == ParentService.Alarm.STOPPED }; assertNull(ParentService.inst!!.alarm)
        ui { ParentService.inst!!.ok() }; Thread.sleep(16000); assertNull(ParentService.inst!!.alarm); assertNull(BabyService.inst)
        ui { ParentService.inst!!.onTaskRemoved(null) }; until("closed", 5) { ParentService.inst == null }
        // disconnect from the parent phone and switch the baby camera off with it
        go(BabyActivity::class.java); until("baby again", 15) { BabyService.inst != null }; BabyService.inst!!.checkSilence = false; until("wifi again", 40) { !BabyService.inst!!.qr().contains("|0.0.0.0|") }
        Prefs(c).pair = Pair.parse(BabyService.inst!!.qr())!!; go(ParentActivity::class.java); until("connected again", 60) { ParentService.inst?.on == true }; Thread.sleep(2000)
        tap("Henti"); Thread.sleep(1500); shot("19-stop")
        until("camera off pressed", 5) { pressText(ins.uiAutomation.rootInActiveWindow, "Putus & matikan kamera") || pressText(ins.uiAutomation.rootInActiveWindow, "PUTUS & MATIKAN KAMERA") }
        until("both off", 10) { ParentService.inst == null && BabyService.inst == null }
        // and with the Stop button of the notification on the baby phone
        // "Baby" on a phone that is not ready: first the set up page, one switch after the other, then the camera starts
        sh("dumpsys deviceidle whitelist -${c.packageName}"); sh("appops set ${c.packageName} SYSTEM_ALERT_WINDOW ignore"); Thread.sleep(2500); assertEquals(2, Boot.steps(c)); assertEquals(SetupActivity::class.java, SetupActivity.baby(c))
        go(SetupActivity::class.java); until("set up page", 10) { find(rt(), "Hidupkan (2/3)") }; shot("2s-setup"); assertNull(BabyService.inst); assertFalse(find(rt(), "Teruskan juga"))
        pressText(rt(), "Hidupkan (2/3)"); Thread.sleep(3000); shot("2t-ask"); sh("dumpsys deviceidle whitelist +${c.packageName}"); Thread.sleep(1000); ins.uiAutomation.performGlobalAction(1)
        until("the next page opens by itself", 15) { rt()?.packageName?.toString()?.contains("settings") == true }; Thread.sleep(1500); shot("2u-switch"); assertNull(BabyService.inst); sh("appops set ${c.packageName} SYSTEM_ALERT_WINDOW allow"); Thread.sleep(1000); ins.uiAutomation.performGlobalAction(1)
        until("camera starts by itself", 20) { BabyService.inst != null }; assertEquals(0, Boot.steps(c)); assertEquals(BabyActivity::class.java, SetupActivity.baby(c))
        go(BabyActivity::class.java); until("baby on", 15) { BabyService.inst != null }; Thread.sleep(2500); assertTrue(Prefs(c).babyOn); c.startService(Intent(c, BabyService::class.java).setAction("stop")); until("baby off", 8) { BabyService.inst == null }; assertFalse("stopped on purpose stays off", Prefs(c).babyOn)
        // Vivo only: one more step, done when the owner says the switch is off
        assertFalse(Boot.sleeper(c)); Boot.brand = "vivo"; Prefs(c).autoSeen = true; assertEquals(1, Boot.steps(c)); assertEquals(SetupActivity::class.java, SetupActivity.baby(c)); go(SetupActivity::class.java); until("vivo step", 10) { find(rt(), "Jangan bekukan app") }; shot("2v-vivo")
        pressText(rt(), "Hidupkan (4/4)"); until("vivo words", 10) { find(rt(), "Matikan satu suis") }; shot("2w-vivo"); assertNull(BabyService.inst)
        until("open settings", 5) { pressText(rt(), "Buka tetapan") || pressText(rt(), "BUKA TETAPAN") }; until("in settings", 15) { rt()?.packageName?.toString()?.contains("settings") == true }; Thread.sleep(1500); ins.uiAutomation.performGlobalAction(1); until("words still there", 10) { find(rt(), "Matikan satu suis") }
        until("it is off", 5) { pressText(rt(), "Dah Off") || pressText(rt(), "DAH OFF") }; until("vivo camera starts", 20) { BabyService.inst != null }; assertEquals(0, Boot.steps(c)); Boot.brand = "google"
        Thread.sleep(2000); c.startService(Intent(c, BabyService::class.java).setAction("stop")); until("vivo off", 8) { BabyService.inst == null }
    }
}
object LogicTone { fun cry(): ShortArray { var ph = 0.0; return ShortArray(48000 * 5) { val t = it / 48000.0; ph += 2 * Math.PI * 420 * (1 + 0.1 * Math.sin(5.6 * t)) / 48000; var v = 0.0; for (h in 1..6) v += Math.sin(ph * h) / h; (if (t % 1.5 < 1.0) 3500 * v else 0.0).toInt().toShort() } } }

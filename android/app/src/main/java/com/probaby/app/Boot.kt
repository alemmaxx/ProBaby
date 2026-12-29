package com.probaby.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.ContextCompat

/* Android opens nothing while the screen is off, except a page like this one: it lights the screen for a moment, starts the baby phone and goes away */
class WakeActivity : android.app.Activity() {
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private fun begin() { val p = Prefs(this); val ok = listOf(android.Manifest.permission.CAMERA, android.Manifest.permission.RECORD_AUDIO).all { ContextCompat.checkSelfPermission(this, it) == android.content.pm.PackageManager.PERMISSION_GRANTED }
        if (ok && p.babyOn && p.paired && BabyService.inst == null) try { ContextCompat.startForegroundService(this, Intent(this, BabyService::class.java)) } catch (e: Exception) { android.util.Log.i("pbfar", "wake: $e") } }
    override fun onCreate(b: android.os.Bundle?) { super.onCreate(b); if (!Prefs(this).babyOn) { finish(); return }
        main.postDelayed({ begin() }, 700); main.postDelayed({ begin() }, 2500)
        main.postDelayed({ if (Prefs(this).babyOn) startActivity(Intent(this, BabyActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("boot", true)); finish() }, 4000) }
    override fun onDestroy() { main.removeCallbacksAndMessages(null); super.onDestroy() }
}

/* The baby phone went off (empty battery, restart, app update): when it is on again, it goes back to work by itself. */
class Boot : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action == GUARD) { val p = Prefs(c); if (!p.babyOn) return; guard(c); val s = BabyService.inst; if (s != null) s.nudge() else if (p.paired && allowed(c)) resume(c); return }
        if (i.action !in setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, "android.intent.action.QUICKBOOT_POWERON")) return
        val p = Prefs(c); if (i.action != Intent.ACTION_MY_PACKAGE_REPLACED) { p.seenBoot = count(c); if (p.why == 1) p.why = 0; if (p.babyOn) guard(c, 70_000) }      // some phones are not ready yet: once more after a minute, then every 10
        if (p.babyOn && p.paired && BabyService.inst == null) resume(c)
    }
    companion object {
        private var at = -100_000L
        fun count(c: Context) = try { Settings.Global.getInt(c.contentResolver, Settings.Global.BOOT_COUNT) } catch (e: Exception) { 0 }
        /* opened by hand although it should have been running: go on by itself, and remember what the phone blocked */
        private var tried = false
        fun behind(c: Context): Boolean { val p = Prefs(c); if (tried || !p.babyOn || !p.paired || BabyService.inst != null || ParentService.inst != null) return false; tried = true
            val n = count(c); if (p.runBoot != 0 && n != p.runBoot) p.why = if (p.seenBoot == n) 2 else 1; return true }
        /* Some phones put an app to sleep although it asked to stay awake. An alarm every 10 minutes wakes the baby phone again */
        const val GUARD = "com.probaby.app.GUARD"
        private fun bell(c: Context) = android.app.PendingIntent.getBroadcast(c, 8, Intent(c, Boot::class.java).setAction(GUARD), android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE)
        /* phones known to do this, or caught doing it: a wake-up clock alarm every 5 minutes, which no phone holds back */
        private fun strong(c: Context) = page() != null || Prefs(c).napped
        fun guard(c: Context, ms: Long = if (strong(c)) 300_000 else 600_000) {
            if (strong(c)) try { val m = c.getSystemService(android.app.AlarmManager::class.java)
                m.setAlarmClock(android.app.AlarmManager.AlarmClockInfo(System.currentTimeMillis() + ms, android.app.PendingIntent.getActivity(c, 9, Intent(c, MainActivity::class.java), android.app.PendingIntent.FLAG_IMMUTABLE)), bell(c)); return } catch (e: Exception) { android.util.Log.i("pbfar", "guard: $e") }
            try { c.getSystemService(android.app.AlarmManager::class.java).setAndAllowWhileIdle(android.app.AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + ms, bell(c)) } catch (e: Exception) {} }
        fun unguard(c: Context) { try { c.getSystemService(android.app.AlarmManager::class.java).cancel(bell(c)) } catch (e: Exception) {} }
        fun allowed(c: Context) = Build.VERSION.SDK_INT < 29 || Settings.canDrawOverlays(c)
        /* Android gives camera and microphone only to an app that is on the screen, so open the baby page. Not allowed, or it did not help: ask for one tap */
        fun resume(c: Context) {
            Lang.en = Prefs(c).en; val now = SystemClock.elapsedRealtime(); val again = now - at < 60_000; at = now
            if (!again && allowed(c)) try { c.startActivity(Intent(c, WakeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)); return } catch (e: Exception) {}
            Notes.channels(c); Notes.show(c, Notes.AGAIN, Notes.again(c))
        }
        /* pages where some makers keep their own autostart switch */
        private val pages = mapOf("vivo" to listOf("com.vivo.permissionmanager/com.vivo.permissionmanager.activity.BgStartUpManagerActivity", "com.iqoo.secure/com.iqoo.secure.ui.phoneoptimize.BgStartUpManager"),
            "xiaomi" to listOf("com.miui.securitycenter/com.miui.permcenter.autostart.AutoStartManagementActivity"),
            "oppo" to listOf("com.coloros.safecenter/com.coloros.safecenter.startupapp.StartupAppListActivity", "com.coloros.safecenter/com.coloros.safecenter.permission.startup.StartupAppListActivity"),
            "realme" to listOf("com.coloros.safecenter/com.coloros.safecenter.startupapp.StartupAppListActivity"),
            "huawei" to listOf("com.huawei.systemmanager/com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
            "honor" to listOf("com.hihonor.systemmanager/com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"))
        var brand = Build.MANUFACTURER.lowercase()
        private fun page() = pages[brand]
        /* Vivo freezes apps at night with a switch of its own; an app can neither see nor change it, so the owner says when it is off */
        fun sleeper(c: Context) = brand == "vivo" && !Prefs(c).sleepOff
        fun power(a: android.app.Activity) {
            for (i in listOf(Intent().setClassName("com.iqoo.powersaving", "com.iqoo.powersaving.PowerSavingManagerActivity"), Intent(Intent.ACTION_POWER_USAGE_SUMMARY), Intent(Settings.ACTION_SETTINGS))) try { a.startActivity(i); return } catch (e: Exception) {}
        }
        /* something is still to be allowed */
        fun missing(c: Context) = !allowed(c) || maker(c) || sleeper(c)
        fun maker(c: Context) = Prefs(c).why > 0 || (page() != null && !Prefs(c).autoSeen)
        /* how many switches are left */
        fun steps(c: Context) = (if (Stay.risk(c)) 1 else 0) + (if (!allowed(c)) 1 else 0) + (if (maker(c)) 1 else 0) + (if (sleeper(c)) 1 else 0)
        fun fix(a: android.app.Activity) {
            val w = Prefs(a).why; android.widget.Toast.makeText(a, if (allowed(a) && w == 2) t("Benarkan semua untuk ProBaby, kemudian kembali", "Allow all for ProBaby, then go back") else t("Hidupkan ProBaby, kemudian kembali", "Switch on ProBaby, then go back"), android.widget.Toast.LENGTH_LONG).show()
            val app = android.net.Uri.parse("package:${a.packageName}")
            if (!allowed(a)) { try { a.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, app)) } catch (e: Exception) {}; return }
            Prefs(a).autoSeen = true; Prefs(a).why = 0
            if (w == 2 && page() == pages["vivo"]) try { a.startActivity(Intent().setClassName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.SoftPermissionDetailActivity").putExtra("packagename", a.packageName)); return } catch (e: Exception) {}
            if (w != 2) for (x in page() ?: emptyList()) try { a.startActivity(Intent().setComponent(android.content.ComponentName.unflattenFromString(x))); return } catch (e: Exception) {}
            try { a.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app)) } catch (e: Exception) {}
        }
    }
}

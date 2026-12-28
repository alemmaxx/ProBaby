package com.probaby.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.ContextCompat

/* The baby phone went off (empty battery, restart, app update): when it is on again, it goes back to work by itself. */
class Boot : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action == GUARD) { val p = Prefs(c); if (!p.babyOn) return; guard(c); val s = BabyService.inst; if (s != null) s.nudge() else if (p.paired && allowed(c)) resume(c); return }
        if (i.action !in setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, "android.intent.action.QUICKBOOT_POWERON")) return
        val p = Prefs(c); if (p.babyOn && p.paired && BabyService.inst == null) resume(c)
    }
    companion object {
        private var at = -100_000L
        /* Some phones put an app to sleep although it asked to stay awake. An alarm every 10 minutes wakes the baby phone again */
        const val GUARD = "com.probaby.app.GUARD"
        private fun bell(c: Context) = android.app.PendingIntent.getBroadcast(c, 8, Intent(c, Boot::class.java).setAction(GUARD), android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE)
        fun guard(c: Context) { try { c.getSystemService(android.app.AlarmManager::class.java).setAndAllowWhileIdle(android.app.AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + 600_000, bell(c)) } catch (e: Exception) {} }
        fun unguard(c: Context) { try { c.getSystemService(android.app.AlarmManager::class.java).cancel(bell(c)) } catch (e: Exception) {} }
        fun allowed(c: Context) = Build.VERSION.SDK_INT < 29 || Settings.canDrawOverlays(c)
        /* Android gives camera and microphone only to an app that is on the screen, so open the baby page. Not allowed, or it did not help: ask for one tap */
        fun resume(c: Context) {
            Lang.en = Prefs(c).en; val now = SystemClock.elapsedRealtime(); val again = now - at < 60_000; at = now
            if (!again && allowed(c)) try { c.startActivity(Intent(c, BabyActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("boot", true)); return } catch (e: Exception) {}
            Notes.channels(c); Notes.show(c, Notes.AGAIN, Notes.again(c))
        }
        /* pages where some makers keep their own autostart switch */
        private val pages = mapOf("vivo" to listOf("com.vivo.permissionmanager/com.vivo.permissionmanager.activity.BgStartUpManagerActivity", "com.iqoo.secure/com.iqoo.secure.ui.phoneoptimize.BgStartUpManager"),
            "xiaomi" to listOf("com.miui.securitycenter/com.miui.permcenter.autostart.AutoStartManagementActivity"),
            "oppo" to listOf("com.coloros.safecenter/com.coloros.safecenter.startupapp.StartupAppListActivity", "com.coloros.safecenter/com.coloros.safecenter.permission.startup.StartupAppListActivity"),
            "realme" to listOf("com.coloros.safecenter/com.coloros.safecenter.startupapp.StartupAppListActivity"),
            "huawei" to listOf("com.huawei.systemmanager/com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
            "honor" to listOf("com.hihonor.systemmanager/com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"))
        private fun page() = pages[Build.MANUFACTURER.lowercase()]
        /* something is still to be allowed */
        fun missing(c: Context) = !allowed(c) || (page() != null && !Prefs(c).autoSeen)
        fun fix(a: android.app.Activity) {
            android.widget.Toast.makeText(a, t("Hidupkan ProBaby, kemudian kembali", "Switch on ProBaby, then go back"), android.widget.Toast.LENGTH_LONG).show()
            val app = android.net.Uri.parse("package:${a.packageName}")
            if (!allowed(a)) { try { a.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, app)) } catch (e: Exception) {}; return }
            Prefs(a).autoSeen = true
            for (x in page() ?: return) try { a.startActivity(Intent().setComponent(android.content.ComponentName.unflattenFromString(x))); return } catch (e: Exception) {}
            try { a.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app)) } catch (e: Exception) {}
        }
    }
}

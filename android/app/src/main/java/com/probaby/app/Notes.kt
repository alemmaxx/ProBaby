package com.probaby.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat

object Notes {
    const val ON = 1; const val ALERT = 2; const val AGAIN = 3
    fun channels(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("on", t("Aktif", "Running"), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false); lockscreenVisibility = Notification.VISIBILITY_SECRET })
        nm.createNotificationChannel(NotificationChannel("info", t("Notis", "Notices"), NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel("alert", t("Amaran", "Alerts"), NotificationManager.IMPORTANCE_HIGH).apply { setSound(null, null); enableVibration(false); lockscreenVisibility = Notification.VISIBILITY_PUBLIC })
    }
    /* Android demands a "running" note for an app that works in the background; only the person can switch it off, once, on this settings page. Alarms have their own channel. */
    fun hidden(c: Context) = c.getSystemService(NotificationManager::class.java).getNotificationChannel("on")?.importance == NotificationManager.IMPORTANCE_NONE
    fun shows(c: Context) = !hidden(c) && c.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
    fun hidePage(c: Context) = Intent(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, c.packageName).putExtra(android.provider.Settings.EXTRA_CHANNEL_ID, "on")
    private fun open(c: Context, a: Class<*>) = PendingIntent.getActivity(c, 0, Intent(c, a).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE)
    fun running(c: Context, a: Class<*>, text: String, stop: Class<*>? = null): Notification = NotificationCompat.Builder(c, "on").setSmallIcon(R.drawable.ic_moon)
        .setContentTitle("ProBaby").setContentText(text).setOngoing(false).setOnlyAlertOnce(true).setSilent(true).setShowWhen(false).setPriority(NotificationCompat.PRIORITY_MIN).setVisibility(NotificationCompat.VISIBILITY_SECRET).setContentIntent(open(c, a))
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        .apply { if (stop != null) addAction(0, t("Henti", "Stop"), PendingIntent.getService(c, 2, Intent(c, stop).setAction("stop"), PendingIntent.FLAG_IMMUTABLE)) }.build()
    fun again(c: Context): Notification = NotificationCompat.Builder(c, "alert").setSmallIcon(R.drawable.ic_bell)
        .setContentTitle(t("Kamera bayi terhenti", "Baby camera stopped")).setContentText(t("Sentuh untuk sambung", "Tap to resume")).setPriority(NotificationCompat.PRIORITY_MAX)
        .setAutoCancel(true).setContentIntent(open(c, BabyActivity::class.java)).build()
    fun alert(c: Context, text: String): Notification = NotificationCompat.Builder(c, "alert").setSmallIcon(R.drawable.ic_bell)
        .setContentTitle(text).setContentText("ProBaby").setPriority(NotificationCompat.PRIORITY_MAX).setCategory(NotificationCompat.CATEGORY_ALARM)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC).setContentIntent(open(c, ParentActivity::class.java))
        .addAction(0, "OK", PendingIntent.getService(c, 1, Intent(c, ParentService::class.java).setAction("ok"), PendingIntent.FLAG_IMMUTABLE)).build()
    /* line lost, battery, microphone: one ordinary notification, no alarm */
    fun notice(c: Context, text: String): Notification = NotificationCompat.Builder(c, "info").setSmallIcon(R.drawable.ic_moon).setContentTitle(text.replace("\n", " · ")).setContentText("ProBaby").setAutoCancel(true).setContentIntent(open(c, ParentActivity::class.java)).build()
    fun noticeId(a: Enum<*>, from: String) = if (from.isEmpty()) 10 + a.ordinal else 1000 + Math.floorMod((a.name + from).hashCode(), 100_000)
    fun show(c: Context, id: Int, n: Notification) { try { c.getSystemService(NotificationManager::class.java).notify(id, n) } catch (e: Exception) {} }
    fun hide(c: Context, id: Int) = c.getSystemService(NotificationManager::class.java).cancel(id)
}

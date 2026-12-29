package com.probaby.app

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.content.IntentFilter
import android.os.PowerManager
import java.net.Inet4Address
import java.net.NetworkInterface

/* Two languages: every text is written as t("BM", "EN") */
object Lang { @Volatile var en = false }
fun t(bm: String, en: String) = if (Lang.en) en else bm

/* What the app remembers on this phone */
class Prefs(c: Context) {
    private val p = c.getSharedPreferences("pb", Context.MODE_PRIVATE)
    var en get() = p.getBoolean("en", false); set(v) { p.edit().putBoolean("en", v).apply(); Lang.en = v }
    /* baby phone: its own name and key */
    val babyId: String get() = p.getString("id", null) ?: Wire.random(6).also { p.edit().putString("id", it).apply() }
    fun newBaby() { p.edit().remove("id").remove("key").apply() }
    val babyKey: String get() = p.getString("key", null) ?: Wire.random(16).also { p.edit().putString("key", it).apply() }
    var front get() = p.getBoolean("front", false); set(v) { p.edit().putBoolean("front", v).apply() }
    /* parent phone: the baby phone it is paired with */
    var pair: Pair? get() = Pair.parse(p.getString("pair", "") ?: ""); set(v) { p.edit().putString("pair", v?.text() ?: "").apply(); if (v != null) keep(v) }
    /* every baby phone this parent phone has connected to; no need to scan again */
    class Cam(val pair: Pair, val name: String, val last: Long = 0)
    private fun raw() = try { org.json.JSONArray(p.getString("cams", "[]")) } catch (e: Exception) { org.json.JSONArray() }
    private fun all(): List<org.json.JSONObject> { val a = raw(); return (0 until a.length()).map { a.getJSONObject(it) } }
    private fun save(l: List<org.json.JSONObject>) { p.edit().putString("cams", org.json.JSONArray(l).toString()).apply() }
    private fun idOf(j: org.json.JSONObject) = Pair.parse(j.optString("p"))?.id
    @Synchronized private fun keep(v: Pair) { val l = all(); val o = l.firstOrNull { idOf(it) == v.id }; if (o != null) { if (o.optString("p") != v.text()) { o.put("p", v.text()); save(l) } } else save(l + org.json.JSONObject().put("p", v.text())) }
    fun cams(): List<Cam> { pair?.let { keep(it) }; return all().mapIndexedNotNull { i, j -> Pair.parse(j.optString("p"))?.let { Cam(it, j.optString("n").ifEmpty { t("Kamera", "Camera") + " ${i + 1}" }, j.optLong("l")) } } }
    /* when this baby phone was last online */
    @Synchronized fun last(id: String, at: Long) { val l = all(); val o = l.firstOrNull { idOf(it) == id } ?: return; if (at > o.optLong("l")) { o.put("l", at); save(l) } }
    /* measured battery fall of this baby phone, see Fuel */
    fun fuel(id: String): String = all().firstOrNull { idOf(it) == id }?.optString("f") ?: ""
    @Synchronized fun fuel(id: String, s: String) { val l = all(); val o = l.firstOrNull { idOf(it) == id } ?: return; o.put("f", s); save(l) }
    fun last(id: String): Long = all().firstOrNull { idOf(it) == id }?.optLong("l") ?: 0
    /* the phone's own model name, until the parent types a better one */
    @Synchronized fun name(id: String, n: String, typed: Boolean) { val l = all(); val o = l.firstOrNull { idOf(it) == id } ?: return; val x = n.trim().take(24); if (x.isEmpty() || (!typed && o.optBoolean("c")) || (o.optString("n") == x && o.optBoolean("c") == typed)) return; o.put("n", x).put("c", typed); save(l) }
    @Synchronized fun forget(id: String) { save(all().filter { idOf(it) != id }); if (pair?.id == id) pair = null }
    @Synchronized fun moved(v: Pair) { if (all().any { idOf(it) == v.id }) keep(v) }
    /* listen to every saved baby phone at the same time */
    var together get() = p.getBoolean("together", false); set(v) { p.edit().putBoolean("together", v).apply() }
    /* also connect over the internet when away from home */
    var data get() = p.getBoolean("data", true); set(v) { p.edit().putBoolean("data", v).apply() }
    /* baby phone: recording. 0 off, 1 sound, 2 sound + movement, 3 always */
    var rec get() = p.getInt("rec", 0); set(v) { p.edit().putInt("rec", v.coerceIn(0, 3)).apply() }
    var recGb get() = p.getInt("recGb", 5); set(v) { p.edit().putInt("recGb", v.coerceIn(1, 50)).apply() }
    /* picture: 0 saver, 1 HD, 2 Full HD, 3 automatic */
    var hd get() = p.getInt("hd", 3); set(v) { p.edit().putInt("hd", v.coerceIn(0, 3)).apply() }
    var cool get() = p.getBoolean("cool", false); set(v) { p.edit().putBoolean("cool", v).apply() }
    /* parent phone: last sleep sound choices */
    var sndVol get() = p.getInt("sndVol", 0); set(v) { p.edit().putInt("sndVol", v).apply() }
    var sndMin get() = p.getInt("sndMin", 30); set(v) { p.edit().putInt("sndMin", v).apply() }
    /* baby phone: sing first, ring after a minute */
    var soothe get() = p.getBoolean("soothe", false); set(v) { p.edit().putBoolean("soothe", v).apply() }
    var zone get() = p.getString("zone", "") ?: ""; set(v) { p.edit().putString("zone", v).apply() }
    /* the crying alarm on this phone; warnings (line lost, battery, microphone) always ring */
    var quiet get() = p.getBoolean("quiet", false); set(v) { p.edit().putBoolean("quiet", v).apply() }
    /* this phone's picture-in-picture does not work: use our own window */
    var noPip get() = p.getBoolean("nopip", false); set(v) { p.edit().putBoolean("nopip", v).apply() }
    /* baby phone: night light wanted, and the bed area of the back camera while the front one is used ("" = not switched) */
    var glow get() = p.getBoolean("glow", false); set(v) { p.edit().putBoolean("glow", v).apply() }
    var glowBack: String get() = p.getString("glowback", "") ?: ""; set(v) { p.edit().putString("glowback", v).apply() }
    /* baby phone: a parent phone has connected with this QR before */
    /* baby phone: switched on and not stopped. After a restart of the phone it goes on by itself */
    var babyOn get() = p.getBoolean("babyOn", false); set(v) { p.edit().putBoolean("babyOn", v).commit() }
    /* baby phone: the maker's own autostart page has been opened */
    /* Vivo: the owner said "Sleep standby optimisation" is off */
    var sleepOff get() = p.getBoolean("sleepOff", false); set(v) { p.edit().putBoolean("sleepOff", v).apply() }
    var autoSeen get() = p.getBoolean("autoSeen", false); set(v) { p.edit().putBoolean("autoSeen", v).apply() }
    /* restarts of the phone: the last one the baby phone worked in, the last one Android told us about, and what blocked us (1 autostart, 2 opening from the background) */
    var runBoot get() = p.getInt("runBoot", 0); set(v) { p.edit().putInt("runBoot", v).apply() }
    var seenBoot get() = p.getInt("seenBoot", 0); set(v) { p.edit().putInt("seenBoot", v).commit() }
    var why get() = p.getInt("why", 0); set(v) { p.edit().putInt("why", v).apply() }
    /* this phone has put the app to sleep before: the guard then uses the kind of alarm a wake-up clock uses */
    var napped get() = p.getBoolean("napped", false); set(v) { p.edit().putBoolean("napped", v).apply() }
    var paired get() = p.getBoolean("paired", false); set(v) { p.edit().putBoolean("paired", v).apply() }
    /* which terms were agreed to, and when */
    var terms get() = p.getInt("terms", 0); set(v) { p.edit().putInt("terms", v).apply() }
    var termsAt get() = p.getLong("termsat", 0); set(v) { p.edit().putLong("termsat", v).apply() }
    var sens get() = p.getInt("sens", 1); set(v) { p.edit().putInt("sens", v).apply() }
    var sound get() = p.getBoolean("sound", true); set(v) { p.edit().putBoolean("sound", v).apply() }
}

/* The content of the QR code */
data class Pair(val id: String, val key: String, val ip: String, val port: Int) {
    fun text() = "PROBABY1|$id|$key|$ip|$port"
    companion object {
        fun parse(s: String): Pair? {
            val a = s.trim().split("|"); if (a.size != 5 || a[0] != "PROBABY1") return null
            val port = a[4].toIntOrNull() ?: return null
            if (!Regex("[A-Za-z0-9_-]{4,20}").matches(a[1]) || !Regex("\\d{1,3}(\\.\\d{1,3}){3}").matches(a[3]) || port !in 1..65535) return null
            val k = try { Wire.unb64(a[2]) } catch (e: Exception) { return null }
            return if (k.size == 16) Pair(a[1], a[2], a[3], port) else null
        }
    }
}

object Net {
    const val NONE = "0.0.0.0"   // in the QR: this baby phone has no WiFi, meet over the internet
    /* "WiFi", "Data" or null */
    fun kind(c: Context): String? = if (wifiIp() != null) "WiFi" else { val m = c.getSystemService(ConnectivityManager::class.java); if (m.getNetworkCapabilities(m.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true) "Data" else null }
    /* this phone is on a WiFi that costs nothing (not a SIM, not a hotspot) */
    fun free(c: Context): Boolean = try { val m = c.getSystemService(ConnectivityManager::class.java); m.getNetworkCapabilities(m.activeNetwork)?.let { it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && it.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) } == true } catch (e: Exception) { false }
    fun wifiIp(): String? = try {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback && Regex("^(wlan|swlan|wifi|ap|softap).*").matches(it.name) }
            .flatMap { it.inetAddresses.toList() }.firstOrNull { it is Inet4Address && !it.isLinkLocalAddress }?.hostAddress
    } catch (e: Exception) { null }

    /* The WiFi network this phone is on. Android prefers mobile data when the WiFi has no internet; at home the app must
       stay on the WiFi anyway, but on the way out it must let go of it at once, or it hangs on a WiFi that is already gone. */
    @Volatile var wifi: Network? = null; private set
    fun pin(s: java.net.Socket) { try { wifi?.bindSocket(s) } catch (e: Exception) {} }
    class Hold(c: Context, private val onChange: () -> Unit) {
        private val cm = c.getSystemService(ConnectivityManager::class.java); @Volatile private var good = false; @Volatile private var away = false; private var bound: Network? = null; private var addr = ""
        private val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(n: Network) { wifi = n; good = false; use(); onChange() }
            override fun onLost(n: Network) { if (wifi == n) { wifi = null; good = false }; use(); onChange() }
            override fun onCapabilitiesChanged(n: Network, c: NetworkCapabilities) { if (n == wifi) { val g = c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED); if (g != good) { good = g; use(); onChange() } } }
            override fun onLinkPropertiesChanged(n: Network, l: android.net.LinkProperties) { val a = l.linkAddresses.map { it.address }.filterIsInstance<java.net.Inet4Address>().toString(); if (a != addr) { addr = a; onChange() } }
        }
        /* true while meeting over the internet: a WiFi without internet is then left alone */
        fun away(v: Boolean) { if (away != v) { away = v; use() } }
        @Synchronized private fun use() { val n = if (away && !good) null else wifi; if (n != bound) { bound = n; try { cm.bindProcessToNetwork(n) } catch (e: Exception) {} } }
        init { try { cm.requestNetwork(NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), cb) } catch (e: Exception) {} }
        fun release() { try { cm.unregisterNetworkCallback(cb) } catch (e: Exception) {}; wifi = null; cm.bindProcessToNetwork(null) }
    }

    private const val TYPE = "_probaby._tcp."
    class Announce(c: Context, id: String, port: Int) {
        private val nsd = c.getSystemService(NsdManager::class.java)
        private val l = object : NsdManager.RegistrationListener {
            override fun onRegistrationFailed(i: NsdServiceInfo?, e: Int) {}
            override fun onUnregistrationFailed(i: NsdServiceInfo?, e: Int) {}
            override fun onServiceRegistered(i: NsdServiceInfo?) {}
            override fun onServiceUnregistered(i: NsdServiceInfo?) {}
        }
        init { try { nsd.registerService(NsdServiceInfo().apply { serviceName = "ProBaby-$id"; serviceType = TYPE; setPort(port) }, NsdManager.PROTOCOL_DNS_SD, l) } catch (e: Exception) {} }
        fun stop() { try { nsd.unregisterService(l) } catch (e: Exception) {} }
    }

    /* The baby phone's address can change (router restart): look for it by name. Waits up to 5 seconds. */
    fun find(c: Context, id: String): kotlin.Pair<String, Int>? {
        val nsd = c.getSystemService(NsdManager::class.java)
        val done = java.util.concurrent.CountDownLatch(1); var res: kotlin.Pair<String, Int>? = null
        val l = object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(s: String?, e: Int) { done.countDown() }
            override fun onStopDiscoveryFailed(s: String?, e: Int) {}
            override fun onDiscoveryStarted(s: String?) {}
            override fun onDiscoveryStopped(s: String?) {}
            override fun onServiceLost(i: NsdServiceInfo?) {}
            override fun onServiceFound(i: NsdServiceInfo) {
                if (!i.serviceName.startsWith("ProBaby-$id")) return
                @Suppress("DEPRECATION")
                try { nsd.resolveService(i, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(i: NsdServiceInfo?, e: Int) {}
                    override fun onServiceResolved(i: NsdServiceInfo) { val h = i.host; if (h is Inet4Address) { res = kotlin.Pair(h.hostAddress!!, i.port); done.countDown() } }
                }) } catch (e: Exception) {}
            }
        }
        try { nsd.discoverServices(TYPE, NsdManager.PROTOCOL_DNS_SD, l) } catch (e: Exception) { return null }
        try { done.await(5, java.util.concurrent.TimeUnit.SECONDS) } finally { try { nsd.stopServiceDiscovery(l) } catch (e: Exception) {} }
        return res
    }
}

/* Keeps the phone and its WiFi awake while the screen is off */
class Awake(c: Context) {
    private val w = c.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "probaby:on").apply { setReferenceCounted(false); acquire() }
    private var held = true
    /* false lets the phone sleep */
    fun hold(v: Boolean) { if (held == v) return; held = v; try { if (v) { w.acquire(); f.acquire() } else { w.release(); f.release() } } catch (e: Exception) {} }
    /* ask again: some phones quietly take it away */
    fun renew() { if (held) try { w.release(); w.acquire(); if (quick) { f.release(); f.acquire() } } catch (e: Exception) {} }
    /* the fast WiFi mode is only needed while phones are connected */
    private var quick = true
    fun wifi(v: Boolean) { if (quick == v) return; quick = v; try { if (v) f.acquire() else f.release() } catch (e: Exception) {} }
    @Suppress("DEPRECATION")
    private val f = (c.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "probaby:wifi").apply { setReferenceCounted(false); acquire() }
    fun release() { try { w.release() } catch (e: Exception) {}; try { f.release() } catch (e: Exception) {} }
}

/* "06:10", or with the day when it was not today */
fun clock(at: Long, now: Long = System.currentTimeMillis()): String { val a = java.util.Calendar.getInstance().apply { timeInMillis = at }; val b = java.util.Calendar.getInstance().apply { timeInMillis = now }
    val same = a.get(java.util.Calendar.YEAR) == b.get(java.util.Calendar.YEAR) && a.get(java.util.Calendar.DAY_OF_YEAR) == b.get(java.util.Calendar.DAY_OF_YEAR)
    return java.text.SimpleDateFormat(if (same) "HH:mm" else "d/M HH:mm", java.util.Locale.US).format(java.util.Date(at)) }

fun batteryHeat(c: Context) = (c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10
fun battery(c: Context): kotlin.Pair<Int, Boolean> {
    val i = c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return kotlin.Pair(100, true)
    val pct = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 100) * 100 / i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
    return kotlin.Pair(pct, i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0)
}

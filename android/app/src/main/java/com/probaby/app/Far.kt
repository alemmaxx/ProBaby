package com.probaby.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MemoryCacheSettings
import com.google.firebase.firestore.SetOptions
import org.json.JSONObject
import org.webrtc.*
import java.nio.ByteBuffer
import java.security.MessageDigest

/* A line to the other phone, over the WiFi (Link) or over the internet (Far) */
interface Line { val closed: Boolean; fun send(j: JSONObject); fun close() }

/* The meeting place on the internet. It only carries two short notes per connection, both locked with
   the QR key; picture and sound never pass through it. The room name cannot be guessed. */
class Meet(c: Context, private val key: String) {
    companion object { @Volatile var testHost: String? = null
        /* a test build never touches the real meeting place */
        fun ready(c: Context) = testHost != null || c.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE == 0
        private var db: FirebaseFirestore? = null
        @Synchronized private fun open(c: Context): FirebaseFirestore = db ?: run {
            val app = FirebaseApp.getApps(c).firstOrNull { it.name == "meet" } ?: FirebaseApp.initializeApp(c.applicationContext, FirebaseOptions.Builder()
                .setProjectId("kukusanmy").setApplicationId("1:710803283811:web:4ceb3dbabf376b7a39fd56").setApiKey("AIzaSyDIncQ3Nt6v6_WbMCs42t81DZVg6f35Hwc").build(), "meet")   // public by design; the rules protect the data
            val f = FirebaseFirestore.getInstance(app, "probaby")
            testHost?.let { f.useEmulator(it, 8080) }
            f.firestoreSettings = FirebaseFirestoreSettings.Builder(f.firestoreSettings).setLocalCacheSettings(MemoryCacheSettings.newBuilder().build()).build()
            f.also { db = it }
        }
        /* the network changed: drop the old connection to the meeting place now, instead of waiting up to a minute for it to die */
        fun fresh() { val f = db ?: return; f.disableNetwork().addOnCompleteListener { f.enableNetwork() } }
    }
    private val room = MessageDigest.getInstance("SHA-256").digest("room|$key".toByteArray()).joinToString("") { "%02x".format(it) }.take(40)
    private val doc = open(c).collection("rooms").document(room)
    private var reg: ListenerRegistration? = null
    private fun box(from: Boolean, id: String) = Wire(Wire.unb64(key), "meet", id, from)

    private val main = Handler(Looper.getMainLooper()); private var stopped = false
    /* a listener that ends with an error is dead for good, so start a new one */
    private fun follow(state: ((Boolean) -> Unit)? = null, on: (com.google.firebase.firestore.DocumentSnapshot) -> Unit) {
        if (stopped) return
        reg?.remove(); reg = doc.addSnapshotListener(com.google.firebase.firestore.MetadataChanges.INCLUDE) { s, e ->
            if (stopped) return@addSnapshotListener
            if (e != null) { android.util.Log.i("pbfar", "meet error ${e.code}"); state?.invoke(false); main.postDelayed({ follow(state, on) }, 5000) }
            else if (s != null) { state?.invoke(!s.metadata.isFromCache); on(s) } }
    }
    /* parent: leave a note, wait for the reply. sent = the note has really reached the meeting place */
    fun ask(id: String, sdp: String, sent: () -> Unit = {}, reply: (String) -> Unit) {
        doc.set(mapOf("o" to box(false, id).seal(sdp), "oi" to id, "at" to FieldValue.serverTimestamp()), SetOptions.merge()).addOnSuccessListener { sent() }
        var got = false
        follow { s -> if (!got && s.getString("ai") == id) try { val a = box(false, id).open(s.getString("a")!!); got = true; reply(a) } catch (e: Exception) {} }
    }
    /* baby: wait for notes; state tells whether the meeting place can be reached */
    fun listen(state: (Boolean) -> Unit, on: (String, String) -> Unit) {
        var last = ""; var asked = ""
        follow(state) { s ->
            // "are you there?" from the parent's camera list
            val q = s.getString("p"); if (q != null && q != asked && s.getString("pa") != q) { asked = q; doc.set(mapOf("pa" to q, "at" to FieldValue.serverTimestamp()), SetOptions.merge()) }
            val id = s.getString("oi")
            if (id != null && id != last && s.getString("ai") != id) { last = id; android.util.Log.i("pbfar", "baby: note found"); try { on(id, box(true, id).open(s.getString("o")!!)) } catch (e: Exception) {} }
        }
    }
    /* parent: is this baby phone reachable over the internet? */
    fun ping(seen: (Long) -> Unit = {}, yes: () -> Unit) { val id = Wire.random(9); reg = doc.addSnapshotListener { s, _ -> s?.getTimestamp("s")?.let { seen(it.toDate().time) }; if (s?.getString("pa") == id) yes() }; doc.set(mapOf("p" to id, "at" to FieldValue.serverTimestamp()), SetOptions.merge()) }
    /* baby: "I am here now" */
    fun here() { doc.set(mapOf("s" to FieldValue.serverTimestamp(), "at" to FieldValue.serverTimestamp()), SetOptions.merge()) }
    /* parent, while the baby phone is away: one quiet line that tells when it was last here, and the moment it comes back. No asking again and again. */
    fun watch(state: (Boolean) -> Unit, seen: (Long) -> Unit) = follow(state) { s -> s.getTimestamp("s")?.let { seen(it.toDate().time) } }
    fun answer(id: String, sdp: String) { doc.set(mapOf("a" to box(true, id).seal(sdp), "ai" to id, "at" to FieldValue.serverTimestamp()), SetOptions.merge()) }
    fun stop() { stopped = true; reg?.remove(); reg = null }
}

/* When to try again. Eager at first, then calm: a phone that has been away for long is not called every second. */
class Tries {
    @Volatile private var since = SystemClock.elapsedRealtime(); private val bell = java.util.concurrent.Semaphore(0)
    @Volatile var fails = 0; private set; @Volatile private var next = 0L
    val away get() = SystemClock.elapsedRealtime() - since
    val due get() = SystemClock.elapsedRealtime() >= next
    /* something changed: start eagerly again, now */
    fun wake() { clear(); bell.release() }
    fun clear() { fails = 0; next = 0; since = SystemClock.elapsedRealtime() }
    /* one try now, without becoming eager */
    fun once() { next = 0; bell.release() }
    /* 3 quick ones, then 15 s, 30 s ... up to 15 minutes; the quiet line tells at once when the baby phone is back */
    fun failed() { val n = fails++; next = SystemClock.elapsedRealtime() + if (n < 3) 2_000L else minOf(900_000L, 15_000L shl minOf(n - 3, 6)) }
    fun nap() { bell.drainPermits().let { if (it > 0) return }; bell.tryAcquire(pause(away), java.util.concurrent.TimeUnit.MILLISECONDS) }
    companion object { fun pause(away: Long) = if (away < 60_000) 1_500L else if (away < 300_000) 5_000L else 30_000L }
}
/* the quiet line of one baby phone: keeps "last online" and calls back when it returns */
class Watcher(private val c: Context, private val prefs: Prefs, private val p: Pair, private val back: () -> Unit) {
    private var base = -1L; private var lost = false; private val meet = Meet(c, p.key).also { m -> m.watch({ ok -> if (!ok) lost = true else if (lost) { lost = false; if (base >= 0) back() } }) { at -> seen(at) } }
    private fun seen(at: Long) { prefs.last(p.id, at); val b = base; base = at; if (b in 0 until at) back() }
    fun stop() = meet.stop()
}

/* Picture, sound and commands straight between the phones over the internet. Use on the main thread. */
class Far(engine: Rtc.Engine, private val onTrack: (MediaStreamTrack) -> Unit, private val onReady: (Far) -> Unit, private val onMsg: (Far, JSONObject) -> Unit, private val onEnd: (Far) -> Unit) : Line {
    private val main = Handler(Looper.getMainLooper())
    @Volatile override var closed = false; private set
    private var dc: DataChannel? = null; private var ready = false; private var heard = SystemClock.elapsedRealtime(); private var gathered: (() -> Unit)? = null
    private val cfg = PeerConnection.RTCConfiguration(listOf("stun:stun.l.google.com:19302", "stun:stun.cloudflare.com:3478").map { PeerConnection.IceServer.builder(it).createIceServer() })
        .apply { sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN }
    val pc: PeerConnection = engine.factory.createPeerConnection(cfg, object : PeerConnection.Observer {
        override fun onSignalingChange(s: PeerConnection.SignalingState?) {}
        override fun onIceConnectionChange(s: PeerConnection.IceConnectionState?) { android.util.Log.i("pbfar", "ice $s"); if (s == PeerConnection.IceConnectionState.FAILED) main.post { close() } }
        override fun onIceConnectionReceivingChange(b: Boolean) {}
        override fun onIceGatheringChange(s: PeerConnection.IceGatheringState?) { if (s == PeerConnection.IceGatheringState.COMPLETE) main.post { done() } }
        override fun onIceCandidate(c: IceCandidate) {}
        override fun onIceCandidatesRemoved(c: Array<out IceCandidate>?) {}
        override fun onAddStream(s: MediaStream?) {}
        override fun onRemoveStream(s: MediaStream?) {}
        override fun onDataChannel(d: DataChannel) { main.post { channel(d) } }
        override fun onRenegotiationNeeded() {}
        override fun onAddTrack(r: RtpReceiver?, s: Array<out MediaStream>?) {}
        override fun onTrack(x: RtpTransceiver) { val tr = x.receiver.track() ?: return; main.post { if (!closed) onTrack(tr) } }
    })!!
    /* gives up after 30 s without a connection, or 12 s of silence later */
    private val watch = object : Runnable { override fun run() { if (closed) return
        if (SystemClock.elapsedRealtime() - heard > (if (ready) 12_000 else 30_000)) close() else main.postDelayed(this, 1000) } }
    init { main.postDelayed(watch, 1000) }

    private fun done() { val g = gathered; gathered = null; if (!closed) g?.invoke() }
    /* the note is sent once, with every address in it */
    private fun local(d: SessionDescription, cb: (String) -> Unit) = main.post {
        if (closed) return@post
        gathered = { cb(pc.localDescription.description) }
        pc.setLocalDescription(Rtc.Sdp(), d); main.postDelayed({ done() }, 2500)
    }
    fun offer(cb: (String) -> Unit) {
        val rx = RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.RECV_ONLY)
        pc.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO, rx); pc.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO, RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.SEND_RECV))
        channel(pc.createDataChannel("pb", DataChannel.Init()))
        pc.createOffer(object : Rtc.Sdp() { override fun onCreateSuccess(d: SessionDescription) { local(d, cb) } }, MediaConstraints())
    }
    fun accept(sdp: String) { if (!closed && pc.signalingState() == PeerConnection.SignalingState.HAVE_LOCAL_OFFER) pc.setRemoteDescription(Rtc.Sdp(), SessionDescription(SessionDescription.Type.ANSWER, sdp)) }
    fun answer(sdp: String, tracks: List<MediaStreamTrack>, cb: (String) -> Unit) = pc.setRemoteDescription(object : Rtc.Sdp() {
        override fun onSetSuccess() { main.post {
            if (closed) return@post
            tracks.forEach { tr -> pc.addTrack(tr, listOf("pb")) }
            pc.createAnswer(object : Rtc.Sdp() { override fun onCreateSuccess(d: SessionDescription) { local(d, cb) } }, MediaConstraints())
        } }
        override fun onSetFailure(e: String?) { main.post { close() } }
    }, SessionDescription(SessionDescription.Type.OFFER, Rtc.quietLine(sdp)))

    private fun channel(d: DataChannel) {
        if (closed) return
        dc = d
        d.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(p: Long) {}
            override fun onStateChange() { main.post { state() } }
            override fun onMessage(b: DataChannel.Buffer) {
                val a = ByteArray(b.data.remaining()); b.data.get(a)
                val j = try { JSONObject(String(a)) } catch (e: Exception) { return }
                main.post { if (!closed) { state(); heard = SystemClock.elapsedRealtime(); onMsg(this@Far, j) } }
            }
        }); state()
    }
    private fun state() {
        if (closed) return
        when (dc?.state()) {
            DataChannel.State.OPEN -> if (!ready) { ready = true; heard = SystemClock.elapsedRealtime(); onReady(this) }
            DataChannel.State.CLOSED -> close()
            else -> {}
        }
    }
    override fun send(j: JSONObject) { main.post { val d = dc; if (!closed && d != null && d.state() == DataChannel.State.OPEN) d.send(DataChannel.Buffer(ByteBuffer.wrap(j.toString().toByteArray()), false)) } }
    override fun close() { if (Looper.myLooper() != Looper.getMainLooper()) { main.post { close() }; return }
        if (closed) return
        closed = true; main.removeCallbacks(watch)
        main.post { try { dc?.unregisterObserver(); dc?.dispose() } catch (e: Exception) {}; try { pc.dispose() } catch (e: Exception) {} }
        onEnd(this)
    }
}

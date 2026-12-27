package com.probaby.app

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import org.webrtc.*
import org.webrtc.audio.JavaAudioDeviceModule

/* The video and sound engine, shared by the whole app */
object Rtc {
    lateinit var egl: EglBase; private set
    /* one engine for each job. onPcm: the microphone as it is (cry check, hands-free check); onClean: after the clear-voice chain, as it is sent */
    class Engine(val factory: PeerConnectionFactory) { @Volatile var fx: VoiceFx? = null; @Volatile var onPcm: ((ShortArray, Int, Int, Int) -> Unit)? = null; @Volatile var onClean: ((ShortArray, Int, Int, Int) -> Unit)? = null }
    lateinit var baby: Engine; private set
    lateinit var parent: Engine; private set
    private var ready = false

    fun init(c: Context) {
        if (ready) return
        PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(c.applicationContext).createInitializationOptions())
        egl = EglBase.create()
        val app = c.applicationContext
        baby = lazyEngine(app, false); parent = lazyEngine(app, true); ready = true
    }
    private fun lazyEngine(c: Context, call: Boolean): Engine {
        var e: Engine? = null; var fx: VoiceFx? = null; var fxRate = 0
        val adm = JavaAudioDeviceModule.builder(c)
            .setAudioSource(MediaRecorder.AudioSource.MIC)      // natural sound, like ProMultiCam: no telephone voice
            .setUseHardwareAcousticEchoCanceler(call && JavaAudioDeviceModule.isBuiltInAcousticEchoCancelerSupported())
            .setUseHardwareNoiseSuppressor(false)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioRecordDataCallback { _, ch, rate, buf ->
                val b = buf.duplicate().apply { clear() }.order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer(); val n = b.remaining(); val a = ShortArray(n); b.get(a)
                e?.onPcm?.invoke(a.copyOf(), n, rate, ch)
                if (ch == 1) { if (fx == null || fxRate != rate) { fx = VoiceFx(rate, !call); fxRate = rate; e?.fx = fx }; fx!!.run(a, n); b.position(0); b.put(a) }
                e?.onClean?.invoke(a, n, rate, ch)
            }.createAudioDeviceModule()
        return Engine(PeerConnectionFactory.builder().setAudioDeviceModule(adm)
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(egl.eglBaseContext, true, true))
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl.eglBaseContext)).createPeerConnectionFactory()).also { e = it }
    }

    private fun sound(e: Engine, id: String, vararg on: kotlin.Pair<String, Boolean>) = e.factory.createAudioTrack(id, e.factory.createAudioSource(MediaConstraints().apply { on.forEach { mandatory.add(MediaConstraints.KeyValuePair(it.first, "${it.second}")) } }))
    /* cleaned by our own chain (VoiceFx) before it gets here, so the call-style processing stays off */
    private fun plain(e: Engine, id: String) = sound(e, id, "googEchoCancellation" to false, "googNoiseSuppression" to false, "googAutoGainControl" to false, "googHighpassFilter" to false)
    fun mic(): AudioTrack = plain(baby, "pb-a")
    fun voice(): AudioTrack = plain(parent, "pb-t")
    /* picture quality: 0 saver, 1 HD, 2 Full HD */
    fun quality(pc: PeerConnection, q: Int, far: Boolean, cap: Int = 24) {
        val max = (if (far) intArrayOf(500_000, 1_500_000, 2_500_000) else intArrayOf(900_000, 3_000_000, 6_000_000))[q]
        try { pc.setBitrate(if (far) 150_000 else 600_000, if (far) max / 2 else max * 2 / 3, max + 100_000) } catch (e: Exception) {}
        pc.senders.forEach { s -> try { val p = s.parameters
            if (s.track()?.kind() == "video") { p.degradationPreference = RtpParameters.DegradationPreference.MAINTAIN_FRAMERATE      // smooth first: on a weak line the picture gets softer, it never freezes to 2 a second
                p.encodings.forEach { it.maxBitrateBps = max; it.maxFramerate = minOf(cap, if (q == 0) 15 else 24) } } else p.encodings.forEach { it.maxBitrateBps = 64_000 }
            s.parameters = p } catch (e: Exception) {} }
    }
    /* a silent room sends almost nothing: saves battery and data on both phones. Any sound goes out as before. */
    fun quietLine(sdp: String): String { val pt = Regex("a=rtpmap:(\\d+) opus/", RegexOption.IGNORE_CASE).find(sdp)?.groupValues?.get(1) ?: return sdp
        return sdp.split("\r\n").joinToString("\r\n") { if (it.startsWith("a=fmtp:$pt ") && "usedtx" !in it) "$it;usedtx=1" else it } }
    fun talkSender(pc: PeerConnection): RtpSender? = try { pc.transceivers.firstOrNull { it.mediaType == MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO }?.sender } catch (e: Exception) { null }

    open class Sdp : SdpObserver {
        override fun onCreateSuccess(d: SessionDescription) {}
        override fun onSetSuccess() {}
        override fun onCreateFailure(e: String?) {}
        override fun onSetFailure(e: String?) {}
    }
}

/* Lets a screen come and go while the video keeps running */
class Tap : VideoSink {
    @Volatile var to: VideoSink? = null
    @Volatile var frames = 0L
    @Volatile var size = 0
    override fun onFrame(f: VideoFrame) { frames++; size = f.buffer.width * f.buffer.height; to?.onFrame(f) }
}

/* One video + sound connection, set up over the locked line. No outside servers: phone to phone on the WiFi. */
class Peer(engine: Rtc.Engine, private val link: Link, private val onTrack: (MediaStreamTrack) -> Unit, private val onState: (Boolean) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private val waiting = ArrayList<IceCandidate>(); private var remote = false; private var closed = false
    private val cfg = PeerConnection.RTCConfiguration(emptyList()).apply {
        sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
        candidateNetworkPolicy = PeerConnection.CandidateNetworkPolicy.LOW_COST   // never mobile data
        continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
    }
    val pc: PeerConnection = engine.factory.createPeerConnection(cfg, object : PeerConnection.Observer {
        override fun onSignalingChange(s: PeerConnection.SignalingState?) {}
        override fun onIceConnectionChange(s: PeerConnection.IceConnectionState?) {
            main.post { if (!closed) when (s) {
                PeerConnection.IceConnectionState.CONNECTED, PeerConnection.IceConnectionState.COMPLETED -> onState(true)
                PeerConnection.IceConnectionState.FAILED -> onState(false)
                else -> {} } }
        }
        override fun onIceConnectionReceivingChange(b: Boolean) {}
        override fun onIceGatheringChange(s: PeerConnection.IceGatheringState?) {}
        override fun onIceCandidate(c: IceCandidate) { link.send(JSONObject().put("t", "ice").put("m", c.sdpMid).put("i", c.sdpMLineIndex).put("c", c.sdp)) }
        override fun onIceCandidatesRemoved(c: Array<out IceCandidate>?) {}
        override fun onAddStream(s: MediaStream?) {}
        override fun onRemoveStream(s: MediaStream?) {}
        override fun onDataChannel(d: DataChannel?) {}
        override fun onRenegotiationNeeded() {}
        override fun onAddTrack(r: RtpReceiver?, s: Array<out MediaStream>?) {}
        override fun onTrack(x: RtpTransceiver) { val tr = x.receiver.track() ?: return; main.post { if (!closed) onTrack(tr) } }
    })!!

    fun offer() = pc.createOffer(object : Rtc.Sdp() {
        override fun onCreateSuccess(d: SessionDescription) { pc.setLocalDescription(Rtc.Sdp(), d); link.send(JSONObject().put("t", "offer").put("s", d.description)) }
    }, MediaConstraints())

    /* handles the set-up messages; call on the main thread */
    fun take(j: JSONObject): Boolean {
        if (closed) return true
        when (j.optString("t")) {
            "offer" -> pc.setRemoteDescription(object : Rtc.Sdp() {
                override fun onSetSuccess() {
                    main.post { flush() }
                    pc.transceivers.forEach { if (it.mediaType == MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO) it.setDirection(RtpTransceiver.RtpTransceiverDirection.SEND_RECV) }
                    pc.createAnswer(object : Rtc.Sdp() {
                        override fun onCreateSuccess(d: SessionDescription) { pc.setLocalDescription(Rtc.Sdp(), d); link.send(JSONObject().put("t", "answer").put("s", d.description)) }
                    }, MediaConstraints())
                }
            }, SessionDescription(SessionDescription.Type.OFFER, j.optString("s")))
            "answer" -> pc.setRemoteDescription(object : Rtc.Sdp() { override fun onSetSuccess() { main.post { flush() } } }, SessionDescription(SessionDescription.Type.ANSWER, Rtc.quietLine(j.optString("s"))))
            "ice" -> { val c = IceCandidate(j.optString("m"), j.optInt("i"), j.optString("c")); if (remote) pc.addIceCandidate(c) else waiting.add(c) }
            else -> return false
        }
        return true
    }
    private fun flush() { if (closed) return; remote = true; waiting.forEach { pc.addIceCandidate(it) }; waiting.clear() }
    fun close() { if (closed) return; closed = true; try { pc.dispose() } catch (e: Exception) {} }
}

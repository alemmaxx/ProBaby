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
    /* one engine for each job: the baby phone hears the room as it is, the parent phone uses its call microphone (echo and noise removed by the phone) */
    class Engine(val factory: PeerConnectionFactory) { @Volatile var onPcm: ((ShortArray, Int, Int, Int) -> Unit)? = null }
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
        var e: Engine? = null
        val adm = JavaAudioDeviceModule.builder(c)
            .setAudioSource(if (call) MediaRecorder.AudioSource.VOICE_COMMUNICATION else MediaRecorder.AudioSource.MIC)
            .setUseHardwareAcousticEchoCanceler(call && JavaAudioDeviceModule.isBuiltInAcousticEchoCancelerSupported())
            .setUseHardwareNoiseSuppressor(call && JavaAudioDeviceModule.isBuiltInNoiseSuppressorSupported())
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setSamplesReadyCallback { s ->
                val d = s.data; val n = d.size / 2; val a = ShortArray(n)
                java.nio.ByteBuffer.wrap(d).order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(a)
                e?.onPcm?.invoke(a, n, s.sampleRate, s.channelCount)
            }.createAudioDeviceModule()
        return Engine(PeerConnectionFactory.builder().setAudioDeviceModule(adm)
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(egl.eglBaseContext, true, true))
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl.eglBaseContext)).createPeerConnectionFactory()).also { e = it }
    }

    private fun sound(e: Engine, id: String, vararg on: kotlin.Pair<String, Boolean>) = e.factory.createAudioTrack(id, e.factory.createAudioSource(MediaConstraints().apply { on.forEach { mandatory.add(MediaConstraints.KeyValuePair(it.first, "${it.second}")) } }))
    /* what the parent hears: hiss and hum removed. The cry check still gets the untouched microphone. */
    fun mic(): AudioTrack = sound(baby, "pb-a", "googEchoCancellation" to false, "googNoiseSuppression" to true, "googAutoGainControl" to false, "googHighpassFilter" to true)
    /* parent's voice: clean, and never made louder by itself, because that is what starts a howl */
    fun voice(): AudioTrack = sound(parent, "pb-t", "googEchoCancellation" to true, "googNoiseSuppression" to true, "googAutoGainControl" to false, "googHighpassFilter" to true)
    /* picture quality: 0 saver, 1 HD, 2 Full HD */
    fun quality(pc: PeerConnection, q: Int, far: Boolean) {
        val max = (if (far) intArrayOf(500_000, 1_500_000, 2_500_000) else intArrayOf(900_000, 3_000_000, 6_000_000))[q]
        try { pc.setBitrate(150_000, if (far) max / 2 else max * 2 / 3, max + 100_000) } catch (e: Exception) {}
        pc.senders.forEach { s -> try { val p = s.parameters
            if (s.track()?.kind() == "video") { p.degradationPreference = if (q == 0) RtpParameters.DegradationPreference.BALANCED else RtpParameters.DegradationPreference.MAINTAIN_RESOLUTION; p.encodings.forEach { it.maxBitrateBps = max } } else p.encodings.forEach { it.maxBitrateBps = 48_000 }
            s.parameters = p } catch (e: Exception) {} }
    }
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
            "answer" -> pc.setRemoteDescription(object : Rtc.Sdp() { override fun onSetSuccess() { main.post { flush() } } }, SessionDescription(SessionDescription.Type.ANSWER, j.optString("s")))
            "ice" -> { val c = IceCandidate(j.optString("m"), j.optInt("i"), j.optString("c")); if (remote) pc.addIceCandidate(c) else waiting.add(c) }
            else -> return false
        }
        return true
    }
    private fun flush() { if (closed) return; remote = true; waiting.forEach { pc.addIceCandidate(it) }; waiting.clear() }
    fun close() { if (closed) return; closed = true; try { pc.dispose() } catch (e: Exception) {} }
}

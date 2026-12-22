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
    lateinit var factory: PeerConnectionFactory; private set
    private var ready = false
    @Volatile var onPcm: ((ShortArray, Int, Int, Int) -> Unit)? = null

    fun init(c: Context) {
        if (ready) return
        PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(c.applicationContext).createInitializationOptions())
        egl = EglBase.create()
        val adm = JavaAudioDeviceModule.builder(c.applicationContext)
            .setAudioSource(MediaRecorder.AudioSource.MIC)
            .setUseHardwareAcousticEchoCanceler(false).setUseHardwareNoiseSuppressor(false)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setSamplesReadyCallback { s ->
                val d = s.data; val n = d.size / 2; val a = ShortArray(n)
                java.nio.ByteBuffer.wrap(d).order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(a)
                onPcm?.invoke(a, n, s.sampleRate, s.channelCount)
            }.createAudioDeviceModule()
        factory = PeerConnectionFactory.builder().setAudioDeviceModule(adm)
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(egl.eglBaseContext, true, true))
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl.eglBaseContext)).createPeerConnectionFactory()
        ready = true
    }

    /* baby microphone: keep the room as it really sounds, so quiet sounds are not removed */
    fun mic(): AudioTrack {
        val mc = MediaConstraints()
        for (k in listOf("googEchoCancellation", "googNoiseSuppression", "googAutoGainControl", "googHighpassFilter"))
            mc.mandatory.add(MediaConstraints.KeyValuePair(k, "false"))
        return factory.createAudioTrack("pb-a", factory.createAudioSource(mc))
    }

    /* parent's voice: normal call clean-up */
    fun voice(): AudioTrack = factory.createAudioTrack("pb-t", factory.createAudioSource(MediaConstraints().apply { for (k in listOf("googNoiseSuppression", "googAutoGainControl", "googHighpassFilter")) mandatory.add(MediaConstraints.KeyValuePair(k, "true")) }))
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
    override fun onFrame(f: VideoFrame) { frames++; to?.onFrame(f) }
}

/* One video + sound connection, set up over the locked line. No outside servers: phone to phone on the WiFi. */
class Peer(private val link: Link, private val onTrack: (MediaStreamTrack) -> Unit, private val onState: (Boolean) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private val waiting = ArrayList<IceCandidate>(); private var remote = false; private var closed = false
    private val cfg = PeerConnection.RTCConfiguration(emptyList()).apply {
        sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
        candidateNetworkPolicy = PeerConnection.CandidateNetworkPolicy.LOW_COST   // never mobile data
        continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
    }
    val pc: PeerConnection = Rtc.factory.createPeerConnection(cfg, object : PeerConnection.Observer {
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

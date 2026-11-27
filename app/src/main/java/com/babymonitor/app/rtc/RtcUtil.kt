package com.babymonitor.app.rtc

import android.content.Context
import org.json.JSONObject
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

object RtcUtil {
    private var initialized = false

    @Synchronized
    fun createFactory(context: Context, egl: EglBase): PeerConnectionFactory {
        if (!initialized) {
            PeerConnectionFactory.initialize(
                PeerConnectionFactory.InitializationOptions.builder(context.applicationContext)
                    .createInitializationOptions()
            )
            initialized = true
        }
        return PeerConnectionFactory.builder()
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(egl.eglBaseContext, true, true))
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl.eglBaseContext))
            .createPeerConnectionFactory()
    }

    /** Same-Wi-Fi only: no STUN/TURN servers, host candidates are enough. */
    fun rtcConfig(): PeerConnection.RTCConfiguration =
        PeerConnection.RTCConfiguration(emptyList<PeerConnection.IceServer>()).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }

    // ---- Signaling message helpers (JSON over WebSocket) ----

    fun sdpMsg(type: String, desc: SessionDescription): String =
        JSONObject().put("type", type).put("sdp", desc.description).toString()

    fun iceMsg(c: IceCandidate): String =
        JSONObject()
            .put("type", "ice")
            .put("sdpMid", c.sdpMid ?: "")
            .put("sdpMLineIndex", c.sdpMLineIndex)
            .put("candidate", c.sdp)
            .toString()

    fun parseIce(o: JSONObject): IceCandidate =
        IceCandidate(o.optString("sdpMid"), o.getInt("sdpMLineIndex"), o.getString("candidate"))
}

/** PIN check without sending the PIN: parent answers a random challenge with HMAC-SHA256(pin, nonce). */
object Auth {
    fun newNonce(): String {
        val b = ByteArray(16)
        SecureRandom().nextBytes(b)
        return hex(b)
    }

    fun mac(pin: String, nonce: String): String {
        val m = Mac.getInstance("HmacSHA256")
        m.init(SecretKeySpec(pin.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return hex(m.doFinal(nonce.toByteArray(Charsets.UTF_8)))
    }

    fun constantTimeEquals(a: String, b: String): Boolean =
        MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
}

/** Holds ICE candidates that arrive before the remote description is set, then flushes them. */
class IceQueue(private val pc: PeerConnection) {
    private val pending = mutableListOf<IceCandidate>()
    private var remoteSet = false

    @Synchronized
    fun add(c: IceCandidate) {
        if (remoteSet) pc.addIceCandidate(c) else pending.add(c)
    }

    @Synchronized
    fun markRemoteSet() {
        remoteSet = true
        pending.forEach { pc.addIceCandidate(it) }
        pending.clear()
    }
}

/** No-op SdpObserver so call sites only override what they need. */
open class SdpAdapter : SdpObserver {
    override fun onCreateSuccess(desc: SessionDescription?) {}
    override fun onSetSuccess() {}
    override fun onCreateFailure(error: String?) {}
    override fun onSetFailure(error: String?) {}
}

/** No-op PeerConnection.Observer so call sites only override what they need. */
open class PcObserverAdapter : PeerConnection.Observer {
    override fun onSignalingChange(state: PeerConnection.SignalingState?) {}
    override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {}
    override fun onIceConnectionReceivingChange(receiving: Boolean) {}
    override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) {}
    override fun onIceCandidate(candidate: IceCandidate?) {}
    override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) {}
    override fun onAddStream(stream: MediaStream?) {}
    override fun onRemoveStream(stream: MediaStream?) {}
    override fun onDataChannel(channel: DataChannel?) {}
    override fun onRenegotiationNeeded() {}
    override fun onConnectionChange(newState: PeerConnection.PeerConnectionState?) {}
    override fun onTrack(transceiver: RtpTransceiver?) {}
}

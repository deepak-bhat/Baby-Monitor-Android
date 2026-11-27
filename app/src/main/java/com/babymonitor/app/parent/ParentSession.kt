package com.babymonitor.app.parent

import android.util.Log
import com.babymonitor.app.rtc.Auth
import com.babymonitor.app.rtc.IceQueue
import com.babymonitor.app.rtc.PcObserverAdapter
import com.babymonitor.app.rtc.RtcUtil
import com.babymonitor.app.rtc.SdpAdapter
import org.java_websocket.client.WebSocketClient
import org.java_websocket.handshake.ServerHandshake
import org.json.JSONObject
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpTransceiver
import org.webrtc.SessionDescription
import org.webrtc.VideoTrack
import java.net.URI
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit

/**
 * One attempt to view the baby phone: connect, prove the PIN, receive the offer, answer, show video.
 * When it ends for any reason it calls [Listener.onEnded] exactly once (unless closed on purpose).
 * Callbacks arrive on a background thread.
 */
class ParentSession(
    private val host: String,
    private val port: Int,
    private val pin: String,
    private val factoryProvider: () -> PeerConnectionFactory,
    private val listener: Listener,
) {
    interface Listener {
        fun onStatus(text: String)
        fun onLive()
        fun onVideo(track: VideoTrack?)
        fun onEnded(authFailed: Boolean, reason: String)
    }

    private val tag = "ParentSession"
    private val exec = Executors.newSingleThreadExecutor()
    private var ws: WebSocketClient? = null
    private var pc: PeerConnection? = null
    private var ice: IceQueue? = null

    @Volatile
    private var ended = false

    fun start() {
        post { connect() }
    }

    /** Ends the session without calling [Listener.onEnded]. */
    fun close() {
        post { finish(false, "", notify = false) }
    }

    /** Like [close] but waits until the peer connection is really disposed (used before disposing the factory). */
    fun closeAndWait() {
        val latch = CountDownLatch(1)
        val queued = post {
            finish(false, "", notify = false)
            latch.countDown()
        }
        if (queued) latch.await(3, TimeUnit.SECONDS)
    }

    private fun post(block: () -> Unit): Boolean {
        return try {
            exec.execute {
                try {
                    block()
                } catch (t: Throwable) {
                    Log.e(tag, "task failed", t)
                }
            }
            true
        } catch (e: RejectedExecutionException) {
            false
        }
    }

    // ------------------------------------------------------------------

    private fun connect() {
        listener.onStatus("Connecting…")
        val uri = try {
            URI("ws://$host:$port")
        } catch (e: Exception) {
            finish(false, "That address doesn't look right")
            return
        }
        val client = object : WebSocketClient(uri) {
            override fun onOpen(handshakedata: ServerHandshake?) {
                listener.onStatus("Connected, checking PIN…")
            }

            override fun onMessage(message: String?) {
                post { handleMessage(message) }
            }

            override fun onClose(code: Int, reason: String?, remote: Boolean) {
                post { finish(false, "Lost connection to the baby phone") }
            }

            override fun onError(ex: Exception?) {
                Log.w(tag, "websocket error", ex)
            }
        }
        client.connectionLostTimeout = 8
        ws = client
        val ok = try {
            client.connectBlocking(6, TimeUnit.SECONDS)
        } catch (e: Exception) {
            false
        }
        if (!ok) finish(false, "Couldn't reach the baby phone")
    }

    private fun handleMessage(message: String?) {
        if (ended || message == null) return
        val o = try {
            JSONObject(message)
        } catch (e: Exception) {
            return
        }
        when (o.optString("type")) {
            "challenge" -> send(
                JSONObject()
                    .put("type", "hello")
                    .put("mac", Auth.mac(pin, o.getString("nonce")))
                    .toString()
            )
            "auth" -> {
                if (o.optBoolean("ok")) listener.onStatus("PIN accepted, starting video…")
                else finish(true, "Wrong PIN")
            }
            "offer" -> handleOffer(o.getString("sdp"))
            "ice" -> ice?.add(RtcUtil.parseIce(o))
        }
    }

    private fun handleOffer(sdp: String) {
        val factory = factoryProvider()
        val p = factory.createPeerConnection(RtcUtil.rtcConfig(), object : PcObserverAdapter() {
            override fun onIceCandidate(candidate: IceCandidate?) {
                if (candidate != null) send(RtcUtil.iceMsg(candidate))
            }

            override fun onTrack(transceiver: RtpTransceiver?) {
                val track = transceiver?.receiver?.track()
                if (track is VideoTrack) listener.onVideo(track)
            }

            override fun onConnectionChange(newState: PeerConnection.PeerConnectionState?) {
                when (newState) {
                    PeerConnection.PeerConnectionState.CONNECTED -> listener.onLive()
                    PeerConnection.PeerConnectionState.DISCONNECTED ->
                        listener.onStatus("Connection unstable…")
                    PeerConnection.PeerConnectionState.FAILED ->
                        post { finish(false, "Connection failed") }
                    else -> {}
                }
            }
        })
        if (p == null) {
            finish(false, "Could not set up the video connection")
            return
        }
        pc = p
        val queue = IceQueue(p)
        ice = queue

        p.setRemoteDescription(object : SdpAdapter() {
            override fun onSetSuccess() {
                queue.markRemoteSet()
                p.createAnswer(object : SdpAdapter() {
                    override fun onCreateSuccess(desc: SessionDescription?) {
                        if (desc == null) return
                        p.setLocalDescription(object : SdpAdapter() {
                            override fun onSetSuccess() {
                                send(RtcUtil.sdpMsg("answer", desc))
                            }
                        }, desc)
                    }

                    override fun onCreateFailure(error: String?) {
                        Log.w(tag, "createAnswer failed: $error")
                        post { finish(false, "Video setup failed") }
                    }
                }, MediaConstraints())
            }

            override fun onSetFailure(error: String?) {
                Log.w(tag, "setRemoteDescription failed: $error")
                post { finish(false, "Video setup failed") }
            }
        }, SessionDescription(SessionDescription.Type.OFFER, sdp))
    }

    private fun send(text: String) {
        try {
            ws?.send(text)
        } catch (e: Exception) {
            Log.w(tag, "send failed: ${e.message}")
        }
    }

    private fun finish(authFailed: Boolean, reason: String, notify: Boolean = true) {
        if (ended) return
        ended = true
        listener.onVideo(null)
        runCatching { ws?.close() }
        pc?.let {
            runCatching { it.close() }
            runCatching { it.dispose() }
        }
        pc = null
        ice = null
        if (notify) listener.onEnded(authFailed, reason)
        exec.shutdown()
    }
}

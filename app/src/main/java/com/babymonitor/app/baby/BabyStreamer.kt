package com.babymonitor.app.baby

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import com.babymonitor.app.rtc.Auth
import com.babymonitor.app.rtc.IceQueue
import com.babymonitor.app.rtc.PcObserverAdapter
import com.babymonitor.app.rtc.RtcUtil
import com.babymonitor.app.rtc.SdpAdapter
import org.java_websocket.WebSocket
import org.java_websocket.handshake.ClientHandshake
import org.java_websocket.server.WebSocketServer
import org.json.JSONObject
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/**
 * Everything the baby phone does: captures camera + mic, runs a WebSocket signaling server,
 * announces itself on the Wi-Fi (mDNS/NSD), and streams to one authenticated parent at a time.
 *
 * All state is touched only on [exec] (a single thread), so no locking is needed.
 */
class BabyStreamer(
    private val context: Context,
    private val pin: String,
    private val useFront: Boolean,
    private val onStatus: (text: String, viewerConnected: Boolean) -> Unit,
    private val onFatal: (message: String) -> Unit,
) {
    companion object {
        private const val TAG = "BabyStreamer"
        const val PORT = 8765
        const val SERVICE_TYPE = "_babymon._tcp."
    }

    private val exec = Executors.newSingleThreadExecutor()
    private val nsd = context.getSystemService(Context.NSD_SERVICE) as NsdManager

    // Media (created once, shared by every viewer session)
    private var egl: EglBase? = null
    private var factory: PeerConnectionFactory? = null
    private var capturer: CameraVideoCapturer? = null
    private var surfaceHelper: SurfaceTextureHelper? = null
    private var videoSource: VideoSource? = null
    private var audioSource: AudioSource? = null
    private var videoTrack: VideoTrack? = null
    private var audioTrack: AudioTrack? = null

    // Networking
    private var server: WebSocketServer? = null
    private var regListener: NsdManager.RegistrationListener? = null

    // Connections that have connected but not yet proven they know the PIN
    private val pendingNonces = HashMap<WebSocket, String>()

    // The one authenticated viewer
    private var viewer: WebSocket? = null
    private var pc: PeerConnection? = null
    private var ice: IceQueue? = null

    private fun post(block: () -> Unit) {
        try {
            exec.execute {
                try {
                    block()
                } catch (t: Throwable) {
                    Log.e(TAG, "task failed", t)
                }
            }
        } catch (e: RejectedExecutionException) {
            // already stopped
        }
    }

    fun start() {
        post {
            try {
                startMedia()
                startServer()
            } catch (t: Throwable) {
                Log.e(TAG, "start failed", t)
                onFatal(t.message ?: t.javaClass.simpleName)
            }
        }
    }

    fun stop() {
        post { teardown() }
        exec.shutdown() // lets the queued teardown finish
    }

    // ---------------------------------------------------------------- media

    private fun startMedia() {
        val eglBase = EglBase.create()
        egl = eglBase
        val f = RtcUtil.createFactory(context, eglBase)
        factory = f

        val enumerator = Camera2Enumerator(context)
        val names = enumerator.deviceNames
        val cameraName = names.firstOrNull {
            if (useFront) enumerator.isFrontFacing(it) else enumerator.isBackFacing(it)
        } ?: names.firstOrNull() ?: error("No camera found on this phone")

        val cap = enumerator.createCapturer(cameraName, null)
            ?: error("Could not open the camera")
        capturer = cap

        val helper = SurfaceTextureHelper.create("CaptureThread", eglBase.eglBaseContext)
        surfaceHelper = helper
        val vs = f.createVideoSource(false)
        videoSource = vs
        cap.initialize(helper, context, vs.capturerObserver)
        cap.startCapture(1280, 720, 15)

        val aSource = f.createAudioSource(MediaConstraints())
        audioSource = aSource

        videoTrack = f.createVideoTrack("video0", vs)
        audioTrack = f.createAudioTrack("audio0", aSource)
    }

    // ---------------------------------------------------------------- server

    private fun startServer() {
        val s = object : WebSocketServer(InetSocketAddress(PORT)) {
            override fun onStart() {
                registerNsd()
                onStatus("Waiting for the parent phone…", false)
            }

            override fun onOpen(conn: WebSocket?, handshake: ClientHandshake?) {
                if (conn != null) post { handleOpen(conn) }
            }

            override fun onClose(conn: WebSocket?, code: Int, reason: String?, remote: Boolean) {
                if (conn != null) post { handleClose(conn) }
            }

            override fun onMessage(conn: WebSocket?, message: String?) {
                if (conn != null) post { handleMessage(conn, message) }
            }

            override fun onError(conn: WebSocket?, ex: Exception?) {
                Log.w(TAG, "server error", ex)
                if (conn == null) onFatal("Could not start the server: ${ex?.message}")
            }
        }
        s.isReuseAddr = true
        s.connectionLostTimeout = 8
        server = s
        s.start()
    }

    private fun handleOpen(conn: WebSocket) {
        // Cap how many half-open connections we keep around.
        if (pendingNonces.size > 8) {
            pendingNonces.keys.forEach { runCatching { it.close() } }
            pendingNonces.clear()
        }
        val nonce = Auth.newNonce()
        pendingNonces[conn] = nonce
        safeSend(conn, JSONObject().put("type", "challenge").put("nonce", nonce).toString())
    }

    private fun handleClose(conn: WebSocket) {
        pendingNonces.remove(conn)
        if (conn === viewer) {
            closePeer()
            viewer = null
            onStatus("Waiting for the parent phone…", false)
        }
    }

    private fun handleMessage(conn: WebSocket, message: String?) {
        if (message == null) return
        val o = try {
            JSONObject(message)
        } catch (e: Exception) {
            conn.close()
            return
        }
        when (o.optString("type")) {
            "hello" -> {
                val nonce = pendingNonces[conn]
                val expected = nonce?.let { Auth.mac(pin, it) }
                if (expected == null || !Auth.constantTimeEquals(expected, o.optString("mac"))) {
                    safeSend(conn, JSONObject().put("type", "auth").put("ok", false).toString())
                    pendingNonces.remove(conn)
                    conn.close()
                    return
                }
                pendingNonces.remove(conn)
                startViewer(conn)
            }
            "answer" -> if (conn === viewer) {
                val p = pc ?: return
                p.setRemoteDescription(object : SdpAdapter() {
                    override fun onSetSuccess() {
                        ice?.markRemoteSet()
                    }

                    override fun onSetFailure(error: String?) {
                        Log.w(TAG, "setRemoteDescription failed: $error")
                    }
                }, SessionDescription(SessionDescription.Type.ANSWER, o.getString("sdp")))
            }
            "ice" -> if (conn === viewer) {
                ice?.add(RtcUtil.parseIce(o))
            }
        }
    }

    // ---------------------------------------------------------------- one viewer

    /** A parent just proved it knows the PIN. Kick any previous viewer and start streaming to this one. */
    private fun startViewer(conn: WebSocket) {
        closePeer()
        viewer?.let { old -> if (old !== conn) runCatching { old.close() } }
        viewer = conn
        safeSend(conn, JSONObject().put("type", "auth").put("ok", true).toString())
        onStatus("Parent connecting…", false)

        val f = factory ?: return
        val p = f.createPeerConnection(RtcUtil.rtcConfig(), object : PcObserverAdapter() {
            override fun onIceCandidate(candidate: IceCandidate?) {
                if (candidate != null) safeSend(conn, RtcUtil.iceMsg(candidate))
            }

            override fun onConnectionChange(newState: PeerConnection.PeerConnectionState?) {
                post {
                    if (viewer === conn) {
                        when (newState) {
                            PeerConnection.PeerConnectionState.CONNECTED ->
                                onStatus("Streaming to the parent phone", true)
                            PeerConnection.PeerConnectionState.DISCONNECTED ->
                                onStatus("Connection unstable…", true)
                            PeerConnection.PeerConnectionState.FAILED -> {
                                closePeer()
                                viewer = null
                                runCatching { conn.close() }
                                onStatus("Waiting for the parent phone…", false)
                            }
                            else -> {}
                        }
                    }
                }
            }
        })
        if (p == null) {
            onStatus("Could not create the connection", false)
            return
        }
        pc = p
        ice = IceQueue(p)

        val vt = videoTrack
        val at = audioTrack
        if (vt == null || at == null) {
            onStatus("Camera or microphone is not ready", false)
            return
        }
        p.addTrack(vt, listOf("babystream"))
        p.addTrack(at, listOf("babystream"))

        p.createOffer(object : SdpAdapter() {
            override fun onCreateSuccess(desc: SessionDescription?) {
                if (desc == null) return
                p.setLocalDescription(object : SdpAdapter() {
                    override fun onSetSuccess() {
                        safeSend(conn, RtcUtil.sdpMsg("offer", desc))
                    }
                }, desc)
            }

            override fun onCreateFailure(error: String?) {
                Log.w(TAG, "createOffer failed: $error")
            }
        }, MediaConstraints())
    }

    private fun closePeer() {
        pc?.let {
            runCatching { it.close() }
            runCatching { it.dispose() }
        }
        pc = null
        ice = null
    }

    private fun safeSend(conn: WebSocket, text: String) {
        try {
            conn.send(text)
        } catch (e: Exception) {
            Log.w(TAG, "send failed: ${e.message}")
        }
    }

    // ---------------------------------------------------------------- discovery (NSD / mDNS)

    private fun registerNsd() {
        val info = NsdServiceInfo().apply {
            serviceName = "BabyMonitor"
            serviceType = SERVICE_TYPE
            port = PORT
        }
        val l = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {}
            override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) {
                Log.w(TAG, "NSD registration failed: $errorCode")
            }

            override fun onServiceUnregistered(info: NsdServiceInfo) {}
            override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) {}
        }
        regListener = l
        runCatching { nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, l) }
            .onFailure { Log.w(TAG, "NSD register threw", it) }
    }

    // ---------------------------------------------------------------- teardown

    private fun teardown() {
        regListener?.let { runCatching { nsd.unregisterService(it) } }
        regListener = null

        closePeer()
        viewer?.let { runCatching { it.close() } }
        viewer = null
        runCatching { server?.stop(500) }
        server = null

        runCatching { capturer?.stopCapture() }
        runCatching { videoTrack?.dispose() }
        runCatching { audioTrack?.dispose() }
        runCatching { videoSource?.dispose() }
        runCatching { audioSource?.dispose() }
        runCatching { capturer?.dispose() }
        runCatching { surfaceHelper?.dispose() }
        runCatching { factory?.dispose() }
        runCatching { egl?.release() }
        videoTrack = null
        audioTrack = null
        videoSource = null
        audioSource = null
        capturer = null
        surfaceHelper = null
        factory = null
        egl = null
    }
}

package com.babymonitor.app.parent

import android.app.Application
import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.AndroidViewModel
import com.babymonitor.app.Prefs
import com.babymonitor.app.baby.BabyStreamer
import com.babymonitor.app.rtc.RtcUtil
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import org.webrtc.EglBase
import org.webrtc.PeerConnectionFactory
import org.webrtc.VideoTrack

/**
 * Drives the parent screen. All logic here runs on the main thread; background callbacks are
 * bounced through [main]. Handles auto-connect to the last baby phone and auto-reconnect.
 */
class ParentViewModel(app: Application) : AndroidViewModel(app) {

    enum class Phase { IDLE, CONNECTING, LIVE }

    data class Target(val name: String?, val host: String, val port: Int)

    data class Ui(
        val devices: List<BabyDevice> = emptyList(),
        val phase: Phase = Phase.IDLE,
        val status: String = "Looking for the baby phone…",
        val video: VideoTrack? = null,
        val message: String? = null,
    )

    private val appCtx: Context = app.applicationContext
    private val main = Handler(Looper.getMainLooper())

    private val _ui = MutableStateFlow(Ui())
    val ui: StateFlow<Ui> = _ui

    /** Shared by the video decoder and the on-screen renderer. */
    val eglBase: EglBase = EglBase.create()

    private var factoryInstance: PeerConnectionFactory? = null
    private val discovery = NsdDiscovery(app) { list -> main.post { onDevices(list) } }

    private var session: ParentSession? = null
    private var sessionId = 0
    private var target: Target? = null
    private var pin = ""
    private var userStopped = false
    private var autoConnect = false

    private var audioRouted = false
    private var savedAudioMode = AudioManager.MODE_NORMAL
    private var savedSpeaker = false

    private val retry = Runnable {
        val t = target ?: return@Runnable
        // The baby phone's IP can change; prefer the freshly discovered address if we know the name.
        val fresh = t.name?.let { n -> _ui.value.devices.firstOrNull { it.name == n } }
        val use = if (fresh != null) Target(t.name, fresh.host, fresh.port) else t
        target = use
        startSession(use)
    }

    // ---------------------------------------------------------------- screen lifecycle

    fun enter() {
        userStopped = false
        autoConnect = Prefs.lastDevice(appCtx) != null && Prefs.parentPin(appCtx).isNotBlank()
        discovery.start()
    }

    fun leave() {
        disconnect()
        discovery.stop()
        _ui.update { it.copy(devices = emptyList()) }
    }

    // ---------------------------------------------------------------- actions

    fun connect(t: Target, pin: String) {
        if (pin.isBlank()) {
            _ui.update { it.copy(message = "Enter the PIN shown on the baby phone.") }
            return
        }
        this.pin = pin
        target = t
        userStopped = false
        Prefs.setParentPin(appCtx, pin)
        if (t.name != null) Prefs.setLastDevice(appCtx, t.name) else Prefs.setLastManualHost(appCtx, t.host)
        routeAudio(true)
        startSession(t)
    }

    fun connectTo(device: BabyDevice, pin: String) =
        connect(Target(device.name, device.host, device.port), pin)

    fun connectManual(host: String, pin: String) {
        val h = host.trim()
        if (h.isEmpty()) {
            _ui.update { it.copy(message = "Enter the baby phone's address.") }
            return
        }
        connect(Target(null, h, BabyStreamer.PORT), pin)
    }

    fun disconnect() {
        userStopped = true
        autoConnect = false
        main.removeCallbacks(retry)
        sessionId++ // anything still in flight from the old session is ignored
        session?.close()
        session = null
        routeAudio(false)
        _ui.update { it.copy(phase = Phase.IDLE, video = null, status = "Disconnected") }
    }

    // ---------------------------------------------------------------- internals

    private fun onDevices(list: List<BabyDevice>) {
        _ui.update { it.copy(devices = list) }
        if (autoConnect && !userStopped && _ui.value.phase == Phase.IDLE) {
            val last = Prefs.lastDevice(appCtx)
            val match = list.firstOrNull { it.name == last }
            if (match != null) {
                connect(Target(match.name, match.host, match.port), Prefs.parentPin(appCtx))
            }
        }
    }

    private fun startSession(t: Target) {
        main.removeCallbacks(retry)
        session?.close()
        val id = ++sessionId
        _ui.update { it.copy(phase = Phase.CONNECTING, status = "Connecting…", video = null, message = null) }

        val s = ParentSession(t.host, t.port, pin, ::factory, object : ParentSession.Listener {
            override fun onStatus(text: String) {
                main.post { if (id == sessionId) _ui.update { it.copy(status = text) } }
            }

            override fun onLive() {
                main.post {
                    if (id == sessionId) _ui.update { it.copy(phase = Phase.LIVE, status = "Live") }
                }
            }

            override fun onVideo(track: VideoTrack?) {
                main.post { if (id == sessionId) _ui.update { it.copy(video = track) } }
            }

            override fun onEnded(authFailed: Boolean, reason: String) {
                main.post { if (id == sessionId) handleEnded(authFailed, reason) }
            }
        })
        session = s
        s.start()
    }

    private fun handleEnded(authFailed: Boolean, reason: String) {
        session = null
        if (authFailed) {
            autoConnect = false
            routeAudio(false)
            _ui.update {
                it.copy(
                    phase = Phase.IDLE, video = null, status = "Wrong PIN",
                    message = "Wrong PIN. Check the number shown on the baby phone."
                )
            }
            return
        }
        if (userStopped) {
            _ui.update { it.copy(phase = Phase.IDLE, video = null) }
            return
        }
        _ui.update { it.copy(phase = Phase.CONNECTING, video = null, status = "$reason. Retrying…") }
        main.postDelayed(retry, 3000)
    }

    @Synchronized
    private fun factory(): PeerConnectionFactory =
        factoryInstance ?: RtcUtil.createFactory(appCtx, eglBase).also { factoryInstance = it }

    /** Plays the baby's audio through the loudspeaker instead of the earpiece. */
    @Suppress("DEPRECATION")
    private fun routeAudio(on: Boolean) {
        val am = appCtx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (on && !audioRouted) {
            savedAudioMode = am.mode
            savedSpeaker = am.isSpeakerphoneOn
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            am.isSpeakerphoneOn = true
            audioRouted = true
        } else if (!on && audioRouted) {
            am.isSpeakerphoneOn = savedSpeaker
            am.mode = savedAudioMode
            audioRouted = false
        }
    }

    override fun onCleared() {
        main.removeCallbacks(retry)
        discovery.stop()
        routeAudio(false)
        val s = session
        session = null
        val f = factoryInstance
        val e = eglBase
        // Dispose in order (session, then factory, then EGL) off the main thread.
        Thread {
            s?.closeAndWait()
            runCatching { f?.dispose() }
            runCatching { e.release() }
        }.start()
        super.onCleared()
    }
}

package com.babymonitor.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import org.webrtc.EglBase
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack

/** Shows a WebRTC [VideoTrack] inside Compose. */
@Composable
fun VideoView(track: VideoTrack?, eglBase: EglBase, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val renderer = remember {
        SurfaceViewRenderer(ctx).apply {
            init(eglBase.eglBaseContext, null)
            setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
            setEnableHardwareScaler(true)
            setMirror(false)
        }
    }

    // Declared first so it is disposed last: release the renderer only after the sink is removed.
    DisposableEffect(renderer) {
        onDispose { runCatching { renderer.release() } }
    }

    DisposableEffect(track, renderer) {
        track?.addSink(renderer)
        onDispose { track?.let { runCatching { it.removeSink(renderer) } } }
    }

    AndroidView(factory = { renderer }, modifier = modifier)
}

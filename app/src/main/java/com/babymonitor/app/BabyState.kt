package com.babymonitor.app

import kotlinx.coroutines.flow.MutableStateFlow

data class BabyUiState(
    val running: Boolean = false,
    val status: String = "Stopped",
    val viewerConnected: Boolean = false,
    val error: String? = null,
)

/** Shared between BabyService (writer) and the baby screen (reader). Same process, so a plain object works. */
object BabyState {
    val state = MutableStateFlow(BabyUiState())
}

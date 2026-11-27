package com.babymonitor.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.babymonitor.app.Prefs
import com.babymonitor.app.parent.ParentViewModel
import com.babymonitor.app.parent.ParentViewModel.Phase

@Composable
fun ParentScreen(onBack: () -> Unit, vm: ParentViewModel = viewModel()) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val ui by vm.ui.collectAsStateWithLifecycle()
    var pin by remember { mutableStateOf(Prefs.parentPin(ctx)) }
    var manualHost by remember { mutableStateOf(Prefs.lastManualHost(ctx)) }

    DisposableEffect(Unit) {
        vm.enter()
        view.keepScreenOn = true
        onDispose {
            view.keepScreenOn = false
            vm.leave()
        }
    }
    BackHandler { onBack() }

    if (ui.phase == Phase.IDLE) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            TextButton(onClick = onBack) { Text("← Back") }
            Text("Parent phone", style = MaterialTheme.typography.headlineMedium)

            OutlinedTextField(
                value = pin,
                onValueChange = { v -> pin = v.filter { it.isDigit() }.take(6) },
                label = { Text("PIN from the baby phone") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )

            ui.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }

            Text("Baby phones on this Wi-Fi", style = MaterialTheme.typography.titleMedium)
            if (ui.devices.isEmpty()) {
                Text(
                    "Searching… make sure the baby phone is on the same Wi-Fi and monitoring is started.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                ui.devices.forEach { d ->
                    Button(
                        onClick = { vm.connectTo(d, pin) },
                        modifier = Modifier.fillMaxWidth().height(56.dp),
                    ) { Text("Connect to ${d.name} (${d.host})") }
                }
            }

            Spacer(Modifier.height(8.dp))
            Text("Not showing up? Enter its address", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = manualHost,
                onValueChange = { manualHost = it },
                label = { Text("e.g. 192.168.1.23") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedButton(
                onClick = { vm.connectManual(manualHost, pin) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Connect by address") }
        }
    } else {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(Color.Black),
                contentAlignment = Alignment.Center,
            ) {
                val track = ui.video
                if (track != null) {
                    VideoView(track = track, eglBase = vm.eglBase, modifier = Modifier.fillMaxSize())
                } else {
                    Text(ui.status, color = Color.White, modifier = Modifier.padding(16.dp))
                }
            }
            Text(
                if (ui.phase == Phase.LIVE) "● Live" else ui.status,
                style = MaterialTheme.typography.titleMedium,
                color = if (ui.phase == Phase.LIVE) MaterialTheme.colorScheme.secondary
                else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = { vm.disconnect() },
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text("Disconnect") }
        }
    }
}

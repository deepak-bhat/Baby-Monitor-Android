package com.babymonitor.app.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.babymonitor.app.BabyState
import com.babymonitor.app.NetUtil
import com.babymonitor.app.Prefs
import com.babymonitor.app.baby.BabyService

@Composable
fun BabyScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val state by BabyState.state.collectAsStateWithLifecycle()
    var useFront by remember { mutableStateOf(Prefs.useFront(ctx)) }
    var pin by remember { mutableStateOf(Prefs.babyPin(ctx)) }
    val ip = remember { NetUtil.localIpv4() }
    var permissionMessage by remember { mutableStateOf<String?>(null) }

    val permissions = remember {
        buildList {
            add(Manifest.permission.CAMERA)
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.toTypedArray()
    }

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val ok = result[Manifest.permission.CAMERA] == true &&
            result[Manifest.permission.RECORD_AUDIO] == true
        if (ok) {
            permissionMessage = null
            Prefs.setUseFront(ctx, useFront)
            ContextCompat.startForegroundService(ctx, Intent(ctx, BabyService::class.java))
        } else {
            permissionMessage = "Camera and microphone permissions are needed. " +
                "Allow them in the phone's Settings → Apps → Baby Monitor → Permissions."
        }
    }

    Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        TextButton(onClick = onBack) { Text("← Back") }
        Text("Baby phone", style = MaterialTheme.typography.headlineMedium)

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Status", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(state.status, style = MaterialTheme.typography.titleMedium)
                state.error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error)
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("PIN to enter on the parent phone", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(pin, style = MaterialTheme.typography.displaySmall)
                if (ip != null) {
                    Spacer(Modifier.height(4.dp))
                    Text("Address (only needed if auto-discovery fails): $ip",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(
                    onClick = { pin = Prefs.newBabyPin(ctx) },
                    enabled = !state.running,
                ) { Text("Generate a new PIN") }
            }
        }

        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("Use the front camera")
            Switch(checked = useFront, onCheckedChange = { useFront = it }, enabled = !state.running)
        }

        if (state.running) {
            Button(
                onClick = { ctx.stopService(Intent(ctx, BabyService::class.java)) },
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text("Stop monitoring") }
        } else {
            Button(
                onClick = { launcher.launch(permissions) },
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text("Start monitoring") }
        }

        permissionMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        Text(
            "Tips: keep this phone plugged in and propped up facing the baby. " +
                "You can turn the screen off; monitoring keeps running. " +
                "If it stops after a while, set Battery to \"Unrestricted\" for this app.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(
            onClick = {
                ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            },
        ) { Text("Open battery settings") }
    }
}

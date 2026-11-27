package com.babymonitor.app

import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.babymonitor.app.ui.BabyMonitorTheme
import com.babymonitor.app.ui.BabyScreen
import com.babymonitor.app.ui.HomeScreen
import com.babymonitor.app.ui.ParentScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )
        setContent {
            BabyMonitorTheme {
                App()
            }
        }
    }
}

private enum class Screen { HOME, BABY, PARENT }

@Composable
private fun App() {
    var screen by rememberSaveable { mutableStateOf(Screen.HOME) }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Box(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
            when (screen) {
                Screen.HOME -> HomeScreen(
                    onBaby = { screen = Screen.BABY },
                    onParent = { screen = Screen.PARENT },
                )
                Screen.BABY -> {
                    BackHandler { screen = Screen.HOME }
                    BabyScreen(onBack = { screen = Screen.HOME })
                }
                Screen.PARENT -> ParentScreen(onBack = { screen = Screen.HOME })
            }
        }
    }
}

package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.game.CameraArBackground
import com.example.game.GameEngine
import com.example.game.GameHudLayer
import com.example.game.Tactical3DViewport
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.theme.ObsidianBg

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

    val controller = WindowCompat.getInsetsController(window, window.decorView)
    controller.systemBarsBehavior =
      WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    controller.hide(WindowInsetsCompat.Type.systemBars())

    setContent {
      MyApplicationTheme {
        StrikeArGameScreen()
      }
    }
  }

  override fun onWindowFocusChanged(hasFocus: Boolean) {
    super.onWindowFocusChanged(hasFocus)
    if (hasFocus) {
      val controller = WindowCompat.getInsetsController(window, window.decorView)
      controller.hide(WindowInsetsCompat.Type.systemBars())
    }
  }
}

@Composable
private fun StrikeArGameScreen(engine: GameEngine = viewModel()) {
  val context = LocalContext.current
  val ui by engine.ui.collectAsStateWithLifecycle()
  var timeSec by remember { mutableFloatStateOf(0f) }

  val camLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      engine.setCameraPermission(granted)
    }

  LaunchedEffect(Unit) {
    val granted =
      ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
        PackageManager.PERMISSION_GRANTED
    engine.setCameraPermission(granted)
  }

  LaunchedEffect(Unit) {
    val startNs = System.nanoTime()
    while (true) {
      withFrameNanos { frameNs ->
        timeSec = (frameNs - startNs) / 1_000_000_000f
      }
    }
  }

  BackHandler(enabled = ui.inGame && !ui.showLobbyOverlay) {
    engine.toggleLobbyOverlay(true)
  }

  Box(modifier = Modifier.fillMaxSize().background(ObsidianBg)) {
    CameraArBackground(
      enabled = ui.cameraEnabled,
      hasPermission = ui.hasCameraPermission,
      onBlobScore = { engine.updateCameraBlobScore(it) },
    )

    Tactical3DViewport(
      engine = engine,
      ui = ui,
      timeSec = timeSec,
    )

    GameHudLayer(
      engine = engine,
      ui = ui,
      onRequestCamera = { camLauncher.launch(Manifest.permission.CAMERA) },
    )
  }
}

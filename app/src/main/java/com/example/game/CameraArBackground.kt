package com.example.game

import android.view.ViewGroup
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.min

@Composable
fun CameraArBackground(
  enabled: Boolean,
  hasPermission: Boolean,
  onBlobScore: (Float) -> Unit,
  modifier: Modifier = Modifier,
) {
  if (!enabled || !hasPermission) return

  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val analysisExecutor = remember { Executors.newSingleThreadExecutor() }

  DisposableEffect(Unit) {
    onDispose { analysisExecutor.shutdown() }
  }

  AndroidView(
    modifier = modifier.fillMaxSize(),
    factory = { ctx ->
      val previewView =
        PreviewView(ctx).apply {
          layoutParams =
            ViewGroup.LayoutParams(
              ViewGroup.LayoutParams.MATCH_PARENT,
              ViewGroup.LayoutParams.MATCH_PARENT,
            )
          // COMPATIBLE uses TextureView so Compose 3D Canvas & HUD layer seamlessly on top
          implementationMode = PreviewView.ImplementationMode.COMPATIBLE
          scaleType = PreviewView.ScaleType.FILL_CENTER
        }

      val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
      cameraProviderFuture.addListener(
        {
          try {
            val provider = cameraProviderFuture.get()
            val preview =
              Preview.Builder().build().also {
                it.surfaceProvider = previewView.surfaceProvider
              }

            var prevCenterLuma: IntArray? = null
            var lastSampleMs = 0L

            val analysis =
              ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .apply {
                  setAnalyzer(analysisExecutor) { image ->
                    val now = System.currentTimeMillis()
                    if (now - lastSampleMs >= 140L) {
                      lastSampleMs = now
                      try {
                        val yPlane = image.planes[0]
                        val buf = yPlane.buffer
                        val rowStride = yPlane.rowStride
                        val w = image.width
                        val h = image.height
                        val x0 = (w * 0.38f).toInt()
                        val x1 = (w * 0.62f).toInt()
                        val y0 = (h * 0.30f).toInt()
                        val y1 = (h * 0.70f).toInt()
                        val step = 4
                        val cols = ((x1 - x0) / step).coerceAtLeast(1)
                        val rows = ((y1 - y0) / step).coerceAtLeast(1)
                        val lumaArr = IntArray(cols * rows)
                        var edgeSum = 0
                        var motionSum = 0
                        var idx = 0
                        for (r in 0 until rows) {
                          val py = y0 + r * step
                          val rowOffset = py * rowStride
                          for (c in 0 until cols) {
                            val px = x0 + c * step
                            val pos = (rowOffset + px).coerceIn(0, buf.limit() - 1)
                            val yVal = buf.get(pos).toInt() and 0xFF
                            lumaArr[idx] = yVal
                            if (c > 0) edgeSum += abs(yVal - lumaArr[idx - 1])
                            prevCenterLuma?.let { prev ->
                              if (idx < prev.size) motionSum += abs(yVal - prev[idx])
                            }
                            idx++
                          }
                        }
                        prevCenterLuma = lumaArr
                        val count = (cols * rows).coerceAtLeast(1)
                        val edgeNorm = min(1f, edgeSum / (count * 26f))
                        val motNorm = min(1f, motionSum / (count * 18f))
                        onBlobScore((edgeNorm * 0.6f + motNorm * 0.6f).coerceIn(0f, 1f))
                      } catch (_: Throwable) {}
                    }
                    image.close()
                  }
                }

            provider.unbindAll()
            provider.bindToLifecycle(
              lifecycleOwner,
              CameraSelector.DEFAULT_BACK_CAMERA,
              preview,
              analysis,
            )
          } catch (_: Throwable) {
            onBlobScore(0f)
          }
        },
        ContextCompat.getMainExecutor(ctx),
      )

      previewView
    },
  )
}

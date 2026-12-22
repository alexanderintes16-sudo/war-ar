package com.example.game

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private data class QuadFace(
  val pts: List<Offset>,
  val depth: Float,
  val fill: Color,
  val stroke: Color? = null,
)

@Composable
fun Tactical3DViewport(
  engine: GameEngine,
  ui: GameUiState,
  timeSec: Float,
  modifier: Modifier = Modifier,
) {
  Canvas(modifier = modifier.fillMaxSize()) {
    val w = size.width
    val h = size.height
    if (w <= 0f || h <= 0f) return@Canvas

    val shakeX = if (ui.screenShake > 0.002f) (sin(timeSec * 57f) * ui.screenShake * 0.09f) else 0f
    val shakeY = if (ui.screenShake > 0.002f) (cos(timeSec * 63f) * ui.screenShake * 0.09f) else 0f
    val yaw = ui.yawRad + shakeX
    val pitch = (ui.pitchRad + shakeY).coerceIn(-1.15f, 1.15f)
    val zoom = if (ui.ads) ui.weapon.adsZoom else if (ui.sprint) 0.90f else 1.0f
    val focal = min(w, h) * 0.92f * zoom

    fun projectWorld(p: Vec3): Pair<Offset, Float>? {
      val cam = GameEngine.worldToCamera(p, yaw, pitch)
      if (cam.z <= 0.12f) return null
      val sx = w * 0.5f + (cam.x / cam.z) * focal
      val sy = h * 0.5f - (cam.y / cam.z) * focal
      return Offset(sx, sy) to cam.z
    }

    // 1. Tactical Grid background (opaque dark obsidian if camera is off, translucent AR grid if camera is on)
    if (!ui.cameraEnabled) {
      drawRect(
        brush =
          Brush.verticalGradient(
            colors = listOf(Color(0xFF04080E), Color(0xFF0A1624), Color(0xFF060B12)),
          )
      )
    }
    drawArFloorGrid(yaw, pitch, focal, w, h, alphaScale = if (ui.cameraEnabled) 0.25f else 0.55f)

    // 2. World Entities (Bots, Jets, HK Drones, Throwables, Tracers, Shockwaves, Particles, Shells)
    val drawables = mutableListOf<Pair<Float, () -> Unit>>()

    for (e in engine.enemies) {
      val c = GameEngine.worldToCamera(e.pos, yaw, pitch)
      if (c.z > 0.25f) {
        drawables.add(
          c.z to {
            if (e.type == EnemyType.DRONE) drawDrone3D(e, ::projectWorld, timeSec)
            else drawTurret3D(e, ::projectWorld)
          }
        )
      }
    }

    for (jet in engine.airstrikeJets) {
      val c = GameEngine.worldToCamera(jet.pos, yaw, pitch)
      if (c.z > 0.3f) drawables.add(c.z to { drawFighterJet3D(jet, ::projectWorld) })
    }

    for (hk in engine.homingDrones) {
      val c = GameEngine.worldToCamera(hk.pos, yaw, pitch)
      if (c.z > 0.2f) drawables.add(c.z to { drawHunterDrone3D(hk, ::projectWorld) })
    }

    for (th in engine.throwables) {
      val c = GameEngine.worldToCamera(th.pos, yaw, pitch)
      if (c.z > 0.2f) drawables.add(c.z to { drawThrowable3D(th, ::projectWorld, timeSec) })
    }

    drawables.sortByDescending { it.first }
    drawables.forEach { it.second.invoke() }

    // Tracers
    for (tr in engine.tracers) {
      val a = projectWorld(tr.from) ?: continue
      val b = projectWorld(tr.to) ?: continue
      val alpha = (tr.life / tr.maxLife).coerceIn(0f, 1f)
      drawLine(
        color = tr.color.copy(alpha = alpha),
        start = a.first,
        end = b.first,
        strokeWidth = tr.thickness,
        cap = StrokeCap.Round,
      )
    }

    // Shockwave rings
    for (sw in engine.shockwaves) {
      val p = 1f - (sw.life / sw.maxLife).coerceIn(0f, 1f)
      val rad = 0.5f + p * sw.maxRadius
      val pts = ArrayList<Offset>(25)
      for (i in 0..24) {
        val a = (i / 24f) * (2f * PI.toFloat())
        val pr = projectWorld(Vec3(sw.pos.x + cos(a) * rad, sw.pos.y, sw.pos.z + sin(a) * rad))
        if (pr != null) pts.add(pr.first)
      }
      if (pts.size > 3) {
        val path = Path().apply {
          moveTo(pts[0].x, pts[0].y)
          for (i in 1 until pts.size) lineTo(pts[i].x, pts[i].y)
        }
        drawPath(path, color = sw.color.copy(alpha = (1f - p) * 0.9f), style = Stroke(width = 6f * (1f - p * 0.5f)))
      }
    }

    // Particles & brass shells
    for (pt in engine.particles) {
      val pr = projectWorld(pt.pos) ?: continue
      val r = (pt.size * focal / pr.second).coerceIn(2f, 42f)
      val alpha = (pt.life / pt.maxLife).coerceIn(0f, 1f)
      drawCircle(color = pt.color.copy(alpha = alpha), radius = r, center = pr.first)
    }
    for (sh in engine.shells) {
      val pr = projectWorld(sh.pos) ?: continue
      val r = (0.016f * focal / pr.second).coerceIn(2.5f, 12f)
      drawCircle(color = Color(0xFFF3C64F), radius = r, center = pr.first)
    }

    // 3. First-Person 3D Procedural Viewmodel Weapon & Hands
    val hideForSniperScope = ui.inGame && ui.ads && ui.weapon == WeaponId.AX50
    if (!hideForSniperScope) {
      drawViewmodelWeapon(ui, timeSec, w, h)
    }
  }
}

private fun DrawScope.drawArFloorGrid(
  yaw: Float,
  pitch: Float,
  focal: Float,
  w: Float,
  h: Float,
  alphaScale: Float,
) {
  val floorY = -1.65f
  val gridSize = 24f
  val step = 3f
  fun proj(x: Float, z: Float): Offset? {
    val cam = GameEngine.worldToCamera(Vec3(x, floorY, z), yaw, pitch)
    if (cam.z <= 0.35f) return null
    return Offset(w * 0.5f + (cam.x / cam.z) * focal, h * 0.5f - (cam.y / cam.z) * focal)
  }

  var g = -gridSize
  while (g <= gridSize) {
    val isMajor = (g.toInt() % 6 == 0)
    val col = Color(0xFF22D3EE).copy(alpha = alphaScale * (if (isMajor) 0.45f else 0.18f))
    val sw = if (isMajor) 2.2f else 1.1f
    // Lines along Z
    var z = -gridSize
    while (z < gridSize) {
      val p1 = proj(g, z)
      val p2 = proj(g, z + step)
      if (p1 != null && p2 != null) drawLine(col, p1, p2, strokeWidth = sw)
      z += step
    }
    // Lines along X
    var x = -gridSize
    while (x < gridSize) {
      val p1 = proj(x, g)
      val p2 = proj(x + step, g)
      if (p1 != null && p2 != null) drawLine(col, p1, p2, strokeWidth = sw)
      x += step
    }
    g += step
  }
}

private fun DrawScope.drawDrone3D(
  e: EnemyBot,
  proj: (Vec3) -> Pair<Offset, Float>?,
  timeSec: Float,
) {
  val c = proj(e.pos) ?: return
  val scale = (860f / c.second).coerceIn(14f, 150f)
  val center = c.first

  // Orbital lock ring
  drawOval(
    color = Color(0xFFFF3B47).copy(alpha = 0.55f),
    topLeft = Offset(center.x - scale * 0.95f, center.y - scale * 0.28f),
    size = Size(scale * 1.9f, scale * 0.56f),
    style = Stroke(width = 2.5f),
  )

  // 4 Rotor arms + spinning blurred discs
  val armOffsets = listOf(
    Offset(-0.78f, -0.18f),
    Offset(0.78f, -0.18f),
    Offset(-0.55f, 0.16f),
    Offset(0.55f, 0.16f),
  )
  for (ao in armOffsets) {
    val tip = Offset(center.x + ao.x * scale, center.y + ao.y * scale)
    drawLine(Color(0xFF334155), center, tip, strokeWidth = (scale * 0.08f).coerceAtLeast(2f))
    drawOval(
      color = Color(0xFFFF5A5F).copy(alpha = 0.42f + 0.18f * sin(timeSec * 24f)),
      topLeft = Offset(tip.x - scale * 0.34f, tip.y - scale * 0.1f),
      size = Size(scale * 0.68f, scale * 0.2f),
    )
  }

  // Armored diamond hull
  val hull = Path().apply {
    moveTo(center.x, center.y - scale * 0.42f)
    lineTo(center.x + scale * 0.52f, center.y)
    lineTo(center.x, center.y + scale * 0.38f)
    lineTo(center.x - scale * 0.52f, center.y)
    close()
  }
  drawPath(hull, color = Color(0xFF1E2631))
  drawPath(hull, color = Color(0xFF64748B), style = Stroke(width = 2f))

  // Glowing cyclops eye
  drawCircle(color = Color(0xFFFF2233), radius = scale * 0.18f, center = center)
  drawCircle(color = Color(0xFFFFB4B8), radius = scale * 0.07f, center = center)
}

private fun DrawScope.drawTurret3D(
  e: EnemyBot,
  proj: (Vec3) -> Pair<Offset, Float>?,
) {
  val base = proj(e.pos) ?: return
  val head = proj(Vec3(e.pos.x, e.pos.y + 0.95f, e.pos.z)) ?: return
  val s = (780f / base.second).coerceIn(14f, 140f)
  val b = base.first
  val hPt = head.first

  // Tripod legs
  drawLine(Color(0xFF64748B), hPt, Offset(b.x - s * 0.55f, b.y + s * 0.25f), strokeWidth = (s * 0.1f).coerceAtLeast(3f))
  drawLine(Color(0xFF64748B), hPt, Offset(b.x + s * 0.55f, b.y + s * 0.25f), strokeWidth = (s * 0.1f).coerceAtLeast(3f))
  drawLine(Color(0xFF475569), hPt, Offset(b.x, b.y + s * 0.12f), strokeWidth = (s * 0.1f).coerceAtLeast(3f))

  // Armored turret head
  drawRect(
    color = Color(0xFF3E1C22),
    topLeft = Offset(hPt.x - s * 0.42f, hPt.y - s * 0.28f),
    size = Size(s * 0.84f, s * 0.52f),
  )
  drawRect(
    color = Color(0xFFFF4D5A),
    topLeft = Offset(hPt.x - s * 0.42f, hPt.y - s * 0.28f),
    size = Size(s * 0.84f, s * 0.52f),
    style = Stroke(width = 2f),
  )
  // Twin gun barrels + amber optic
  drawCircle(color = Color(0xFF94A3B8), radius = s * 0.11f, center = Offset(hPt.x - s * 0.16f, hPt.y))
  drawCircle(color = Color(0xFF94A3B8), radius = s * 0.11f, center = Offset(hPt.x + s * 0.16f, hPt.y))
  drawCircle(color = Color(0xFFFFAA00), radius = s * 0.14f, center = Offset(hPt.x, hPt.y - s * 0.34f))
}

private fun DrawScope.drawFighterJet3D(
  jet: AirstrikeJet,
  proj: (Vec3) -> Pair<Offset, Float>?,
) {
  val nose = proj(Vec3(jet.pos.x + 2.2f, jet.pos.y, jet.pos.z)) ?: return
  val tail = proj(Vec3(jet.pos.x - 2.2f, jet.pos.y, jet.pos.z)) ?: return
  val wingL = proj(Vec3(jet.pos.x - 0.8f, jet.pos.y, jet.pos.z - 2.4f)) ?: return
  val wingR = proj(Vec3(jet.pos.x - 0.8f, jet.pos.y, jet.pos.z + 2.4f)) ?: return

  val path = Path().apply {
    moveTo(nose.first.x, nose.first.y)
    lineTo(wingL.first.x, wingL.first.y)
    lineTo(tail.first.x, tail.first.y)
    lineTo(wingR.first.x, wingR.first.y)
    close()
  }
  drawPath(path, color = Color(0xFF64748B))
  drawPath(path, color = Color(0xFFE2E8F0), style = Stroke(width = 2.5f))
  // Afterburner flame
  drawCircle(color = Color(0xFF38BDF8), radius = (320f / tail.second).coerceIn(4f, 18f), center = tail.first)
}

private fun DrawScope.drawHunterDrone3D(
  hk: HomingDrone,
  proj: (Vec3) -> Pair<Offset, Float>?,
) {
  val c = proj(hk.pos) ?: return
  val r = (450f / c.second).coerceIn(6f, 34f)
  drawCircle(color = Color(0xFF0EA5E9), radius = r, center = c.first)
  drawCircle(color = Color(0xFFFF3B47), radius = r * 0.45f, center = c.first)
}

private fun DrawScope.drawThrowable3D(
  th: ThrowableObj,
  proj: (Vec3) -> Pair<Offset, Float>?,
  timeSec: Float,
) {
  val c = proj(th.pos) ?: return
  val r = (240f / c.second).coerceIn(6f, 28f)
  when (th.type) {
    ThrowableType.FRAG -> {
      drawCircle(color = Color(0xFF3B4D39), radius = r, center = c.first)
      drawCircle(color = Color(0xFFFFC107), radius = r, center = c.first, style = Stroke(width = 3f))
    }
    ThrowableType.FLASH -> {
      drawRect(color = Color(0xFFCBD5E1), topLeft = Offset(c.first.x - r * 0.55f, c.first.y - r), size = Size(r * 1.1f, r * 2f))
      drawLine(Color(0xFF22D3EE), Offset(c.first.x - r * 0.55f, c.first.y), Offset(c.first.x + r * 0.55f, c.first.y), strokeWidth = 3.5f)
    }
    ThrowableType.C4 -> {
      drawRect(color = Color(0xFF2C343F), topLeft = Offset(c.first.x - r, c.first.y - r * 0.6f), size = Size(r * 2f, r * 1.2f))
      if (sin(timeSec * 14f) > 0f) {
        drawCircle(color = Color(0xFFFF1E2D), radius = r * 0.35f, center = c.first)
      }
    }
  }
}

/* ============================================================================
 * 3D PROCEDURAL VIEWMODEL WEAPON + TACTICAL HANDS RENDERER
 * ============================================================================ */
private fun DrawScope.drawViewmodelWeapon(
  ui: GameUiState,
  timeSec: Float,
  w: Float,
  h: Float,
) {
  val faces = mutableListOf<QuadFace>()
  val focal = min(w, h) * 1.15f

  // Viewmodel placement & procedural animation transforms
  val adsMix = if (ui.ads) 1f else 0f
  val sprintMix = if (ui.sprint) 1f else 0f
  val swayX = sin(timeSec * (if (ui.sprint) 9f else 1.7f)) * (if (ui.sprint) 0.024f else if (ui.ads) 0.002f else 0.008f)
  val swayY = cos(timeSec * (if (ui.sprint) 18f else 3.4f)) * (if (ui.sprint) 0.020f else if (ui.ads) 0.002f else 0.007f)

  val hipX = if (ui.weapon == WeaponId.KARAMBIT) 0.21f else 0.23f
  val hipY = if (ui.weapon == WeaponId.KARAMBIT) -0.18f else -0.21f
  val hipZ = if (ui.weapon == WeaponId.KARAMBIT) -0.38f else -0.45f
  val adsX = if (ui.weapon == WeaponId.KARAMBIT) 0.14f else 0.0f
  val adsY = -0.075f
  val adsZ = -0.34f

  val baseX = hipX + (adsX - hipX) * adsMix + swayX
  val baseY = hipY + (adsY - hipY) * adsMix + swayY
  val baseZ = hipZ + (adsZ - hipZ) * adsMix + ui.recoilKickZ

  var rx = ui.recoilPitch * 0.7f
  var ry = 0f
  var rz = 0f

  if (ui.sprint) {
    rx -= 0.24f; ry += 0.45f; rz += 0.34f
  }
  if (ui.reloading) {
    val t = ui.reloadProgress
    if (t < 0.35f) { rx += t * 1.4f; rz -= t * 1.1f }
    else if (t < 0.72f) { rx += 0.49f; rz -= 0.38f }
    else { val k = 1f - (t - 0.72f) / 0.28f; rx += 0.49f * k; rz -= 0.38f * k }
  } else if (ui.inspecting) {
    val p = ui.inspectProgress
    ry += sin(p * PI.toFloat() * 2f) * 1.05f
    rx += sin(p * PI.toFloat()) * 0.24f
    rz += sin(p * PI.toFloat()) * 0.65f
  }

  val lightDir = Vec3(0.45f, 0.75f, 0.5f).normalized()

  fun camoShade(faceIndex: Int, normal: Vec3): Color {
    val diff = max(0.28f, normal.dot(lightDir) * 0.65f + 0.55f)
    return when (ui.camo) {
      CamoType.MATTE -> shadeColor(Color(0xFF202833), diff)
      CamoType.GOLD -> shadeColor(Color(0xFFF5C442), min(1.2f, diff * 1.12f))
      CamoType.DAMASCUS -> {
        val wave = 0.5f + 0.5f * sin(timeSec * 3.5f + faceIndex * 1.1f)
        val mixCol = Color(
          red = 0.08f + 0.65f * wave,
          green = 0.72f - 0.35f * wave,
          blue = 0.92f,
        )
        shadeColor(mixCol, diff)
      }
      CamoType.CRIMSON -> {
        val stripe = if (faceIndex % 2 == 0) Color(0xFFB91C1C) else Color(0xFF1F1215)
        shadeColor(stripe, diff)
      }
    }
  }

  fun pushBox(
    cx: Float, cy: Float, cz: Float,
    sx: Float, sy: Float, sz: Float,
    baseColor: Color,
    useCamo: Boolean = false,
    localRx: Float = 0f, localRy: Float = 0f, localRz: Float = 0f,
  ) {
    val hx = sx * 0.5f; val hy = sy * 0.5f; val hz = sz * 0.5f
    val localVerts = arrayOf(
      Vec3(-hx, -hy, -hz), Vec3(hx, -hy, -hz), Vec3(hx, hy, -hz), Vec3(-hx, hy, -hz),
      Vec3(-hx, -hy, hz), Vec3(hx, -hy, hz), Vec3(hx, hy, hz), Vec3(-hx, hy, hz),
    )
    val worldVerts = localVerts.map { v ->
      val lv = rotateEuler(v, localRx, localRy, localRz) + Vec3(cx, cy, cz)
      val rv = rotateEuler(lv, rx, ry, rz) + Vec3(baseX, baseY, baseZ)
      rv
    }
    val quadIdx = arrayOf(
      intArrayOf(0, 1, 2, 3), // front (-z)
      intArrayOf(5, 4, 7, 6), // back (+z)
      intArrayOf(4, 0, 3, 7), // left
      intArrayOf(1, 5, 6, 2), // right
      intArrayOf(3, 2, 6, 7), // top
      intArrayOf(4, 5, 1, 0), // bottom
    )
    for (fi in quadIdx.indices) {
      val q = quadIdx[fi]
      val p0 = worldVerts[q[0]]; val p1 = worldVerts[q[1]]; val p2 = worldVerts[q[2]]; val p3 = worldVerts[q[3]]
      val normal = (p1 - p0).cross(p2 - p0).normalized()
      val avg = (p0 + p1 + p2 + p3) * 0.25f
      // View vector from camera at origin to face center
      if (normal.dot(avg) > 0.08f) continue
      val pts = listOf(p0, p1, p2, p3).map { v ->
        val depth = max(0.06f, -v.z)
        Offset(w * 0.5f + (v.x / depth) * focal, h * 0.5f - (v.y / depth) * focal)
      }
      val col = if (useCamo) camoShade(fi, normal) else shadeColor(baseColor, max(0.3f, normal.dot(lightDir) * 0.6f + 0.55f))
      faces.add(QuadFace(pts, -avg.z, col, col.copy(alpha = 0.25f)))
    }
  }

  val darkMetal = Color(0xFF171D26)
  val steel = Color(0xFF7D8B99)
  val glove = Color(0xFF212936)
  val gloveTrim = Color(0xFF3E4E63)

  val magDropY = if (ui.reloading) {
    val t = ui.reloadProgress
    if (t in 0.25f..0.75f) -sin(((t - 0.25f) / 0.5f) * PI.toFloat()) * 0.22f else 0f
  } else 0f

  // Tactical Hands (left foregrip & right pistol grip)
  if (ui.weapon != WeaponId.KARAMBIT) {
    pushBox(-0.025f, -0.055f, -0.22f, 0.068f, 0.054f, 0.16f, glove, false, 0.18f, 0.28f, -0.15f)
    pushBox(-0.025f, -0.028f, -0.24f, 0.072f, 0.016f, 0.045f, gloveTrim, false, 0.18f, 0.28f, -0.15f)
    pushBox(0.008f, -0.075f, 0.09f, 0.062f, 0.058f, 0.14f, glove, false, 0.25f, -0.06f, 0f)
  }

  when (ui.weapon) {
    WeaponId.M4A1 -> {
      pushBox(0f, 0f, 0f, 0.064f, 0.086f, 0.28f, darkMetal, true) // Receiver
      pushBox(0f, 0.048f, -0.04f, 0.042f, 0.016f, 0.34f, darkMetal) // Top rail
      pushBox(0f, 0.008f, -0.25f, 0.054f, 0.062f, 0.24f, darkMetal, true) // Handguard
      pushBox(0f, 0.012f, -0.44f, 0.024f, 0.024f, 0.18f, steel) // Barrel
      pushBox(0f, 0.012f, -0.57f, 0.042f, 0.042f, 0.16f, darkMetal) // Suppressor
      pushBox(0f, -0.01f, 0.22f, 0.042f, 0.092f, 0.18f, darkMetal) // Stock
      pushBox(0f, -0.082f, 0.08f, 0.036f, 0.11f, 0.052f, darkMetal, false, 0.25f, 0f, 0f) // Grip
      pushBox(0f, -0.10f + magDropY, -0.06f, 0.032f, 0.14f, 0.062f, darkMetal, false, -0.16f, 0f, 0f) // Mag
      // Holo Red Dot housing
      pushBox(0f, 0.062f, -0.02f, 0.056f, 0.01f, 0.075f, darkMetal)
      pushBox(-0.026f, 0.085f, -0.02f, 0.008f, 0.044f, 0.048f, darkMetal)
      pushBox(0.026f, 0.085f, -0.02f, 0.008f, 0.044f, 0.048f, darkMetal)
      pushBox(0f, 0.108f, -0.02f, 0.058f, 0.008f, 0.048f, darkMetal)
      // Green laser box
      pushBox(0.038f, 0.022f, -0.26f, 0.024f, 0.024f, 0.06f, darkMetal)
    }

    WeaponId.AX50 -> {
      pushBox(0f, 0f, 0f, 0.068f, 0.088f, 0.36f, darkMetal, true)
      pushBox(0f, 0.022f, -0.48f, 0.034f, 0.034f, 0.64f, steel) // Fluted barrel
      pushBox(0f, 0.022f, -0.82f, 0.052f, 0.038f, 0.085f, darkMetal) // Muzzle brake
      pushBox(0f, 0.086f, -0.04f, 0.052f, 0.052f, 0.28f, darkMetal) // Scope tube
      pushBox(0f, 0.086f, -0.19f, 0.068f, 0.068f, 0.075f, darkMetal) // Scope bell
      pushBox(0f, -0.015f, 0.28f, 0.048f, 0.10f, 0.24f, darkMetal, true) // Stock
      pushBox(0f, -0.09f + magDropY, -0.06f, 0.042f, 0.11f, 0.095f, darkMetal) // Mag
      val boltZ = if (ui.boltCycling) sin(ui.boltProgress * PI.toFloat()) * 0.12f else 0f
      val boltLift = if (ui.boltCycling) sin(ui.boltProgress * PI.toFloat()) * 0.7f else 0f
      pushBox(0.056f, 0.022f, 0.08f + boltZ, 0.055f, 0.014f, 0.014f, steel, false, 0f, 0f, boltLift)
    }

    WeaponId.VOLT9 -> {
      pushBox(0f, 0.005f, -0.02f, 0.066f, 0.095f, 0.30f, darkMetal, true)
      pushBox(0f, 0.058f, -0.04f, 0.052f, 0.032f, 0.24f, darkMetal)
      // Glowing cyan energy core & vents
      val heatCol = if (ui.heat > 0.65f) Color(0xFFFF3B47) else Color(0xFF00F0FF)
      pushBox(0f, 0.012f, -0.27f, 0.038f, 0.038f, 0.22f, heatCol)
      for (i in 0..2) {
        val spin = timeSec * (5f + ui.heat * 9f) + i * 0.7f
        pushBox(0f, 0.012f, -0.20f - i * 0.06f, 0.072f, 0.072f, 0.018f, Color(0xFF22D3EE), false, 0f, 0f, spin)
        pushBox(0f, 0.024f, -0.03f - i * 0.045f, 0.072f, 0.012f, 0.026f, heatCol)
      }
      pushBox(0f, -0.095f + magDropY, -0.04f, 0.036f, 0.12f, 0.052f, darkMetal)
    }

    WeaponId.ORIGIN12 -> {
      pushBox(0f, 0.005f, -0.03f, 0.078f, 0.096f, 0.32f, darkMetal, true)
      pushBox(0f, 0.016f, -0.25f, 0.064f, 0.07f, 0.22f, darkMetal)
      pushBox(0f, 0.022f, -0.42f, 0.046f, 0.046f, 0.24f, steel)
      // Drum magazine
      pushBox(0f, -0.09f + magDropY, -0.05f, 0.14f, 0.14f, 0.07f, darkMetal, true, 0f, 0f, 0.39f)
      pushBox(0f, -0.025f, -0.26f, 0.068f, 0.044f, 0.14f, darkMetal)
      pushBox(0f, -0.01f, 0.24f, 0.048f, 0.095f, 0.20f, darkMetal)
    }

    WeaponId.KARAMBIT -> {
      val slash = if (ui.meleeProgress > 0f) 1f - ui.meleeProgress else 0f
      val mRx = sin(slash * PI.toFloat()) * -1.1f
      val mRy = sin(slash * PI.toFloat()) * -1.5f
      val mRz = slash * PI.toFloat() * 2f
      pushBox(0.01f, -0.035f, 0.07f, 0.058f, 0.054f, 0.12f, glove, false, mRx, mRy, mRz)
      pushBox(0f, 0f, 0.04f, 0.026f, 0.034f, 0.14f, darkMetal, false, mRx + 0.2f, mRy, mRz)
      pushBox(0f, 0.018f, -0.07f, 0.012f, 0.042f, 0.13f, steel, true, mRx - 0.32f, mRy, mRz)
      pushBox(0f, -0.012f, -0.14f, 0.010f, 0.028f, 0.09f, Color(0xFF38BDF8), true, mRx - 0.72f, mRy, mRz)
    }
  }

  // Z-sort and draw all weapon faces
  faces.sortByDescending { it.depth }
  for (f in faces) {
    val path = Path().apply {
      moveTo(f.pts[0].x, f.pts[0].y)
      lineTo(f.pts[1].x, f.pts[1].y)
      lineTo(f.pts[2].x, f.pts[2].y)
      lineTo(f.pts[3].x, f.pts[3].y)
      close()
    }
    drawPath(path, color = f.fill)
    drawPath(path, color = Color.White.copy(alpha = 0.08f), style = Stroke(width = 1f))
  }

  // Special overlays: M4A1 red dot + green laser, Volt-9 holo ammo, muzzle flash, Karambit slash arc
  fun projectLocal(v: Vec3): Offset {
    val rv = rotateEuler(v, rx, ry, rz) + Vec3(baseX, baseY, baseZ)
    val depth = max(0.06f, -rv.z)
    return Offset(w * 0.5f + (rv.x / depth) * focal, h * 0.5f - (rv.y / depth) * focal)
  }

  if (ui.weapon == WeaponId.M4A1) {
    val dotPt = projectLocal(Vec3(0f, 0.085f, -0.02f))
    drawCircle(color = Color(0xFFFF2A38), radius = 4.2f, center = dotPt)
    val lStart = projectLocal(Vec3(0.042f, 0.022f, -0.30f))
    val lEnd = projectLocal(Vec3(0.015f, 0.005f, -10.5f))
    drawLine(Color(0xFF22FF66).copy(alpha = 0.45f), lStart, lEnd, strokeWidth = 2.6f, cap = StrokeCap.Round)
  }

  if (ui.weapon == WeaponId.KARAMBIT && ui.meleeProgress > 0.05f) {
    val arcCenter = Offset(w * 0.52f, h * 0.52f)
    drawArc(
      color = Color(0xFF38BDF8).copy(alpha = ui.meleeProgress * 0.85f),
      startAngle = -145f,
      sweepAngle = 125f,
      useCenter = false,
      topLeft = Offset(arcCenter.x - w * 0.28f, arcCenter.y - w * 0.16f),
      size = Size(w * 0.56f, w * 0.32f),
      style = Stroke(width = 16f, cap = StrokeCap.Round),
    )
  }

  // Muzzle flash right after firing
  if (ui.recoilKickZ > 0.042f && !ui.weapon.isMelee) {
    val mz = when (ui.weapon) {
      WeaponId.AX50 -> Vec3(0f, 0.022f, -0.90f)
      WeaponId.ORIGIN12 -> Vec3(0f, 0.022f, -0.58f)
      WeaponId.VOLT9 -> Vec3(0f, 0.012f, -0.44f)
      else -> Vec3(0f, 0.012f, -0.66f)
    }
    val mp = projectLocal(mz)
    val rad = if (ui.weapon == WeaponId.ORIGIN12) 64f else 42f
    drawCircle(
      brush = Brush.radialGradient(
        colors = listOf(Color.White, ui.weapon.tracerColor, Color.Transparent),
        center = mp,
        radius = rad,
      ),
      radius = rad,
      center = mp,
    )
  }
}

private fun shadeColor(c: Color, factor: Float): Color {
  return Color(
    red = (c.red * factor).coerceIn(0f, 1f),
    green = (c.green * factor).coerceIn(0f, 1f),
    blue = (c.blue * factor).coerceIn(0f, 1f),
    alpha = c.alpha,
  )
}

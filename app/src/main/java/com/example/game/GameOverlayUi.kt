package com.example.game

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.JetBrainsMonoFont
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.TacticalAmber
import com.example.ui.theme.TacticalBlue
import com.example.ui.theme.TacticalCyan
import com.example.ui.theme.TacticalGreen
import com.example.ui.theme.TacticalMuted
import com.example.ui.theme.TacticalOutline
import com.example.ui.theme.TacticalRed
import com.example.ui.theme.TacticalSurface
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun GameHudLayer(
  engine: GameEngine,
  ui: GameUiState,
  onRequestCamera: () -> Unit,
) {
  Box(modifier = Modifier.fillMaxSize()) {
    // Full-screen touch aim pad behind HUD buttons
    if (ui.inGame && !ui.showLobbyOverlay) {
      Box(
        modifier =
          Modifier.fillMaxSize()
            .pointerInput(Unit) {
              detectDragGestures { change, dragAmount ->
                change.consume()
                engine.onAimDrag(dragAmount.x, dragAmount.y)
              }
            }
      )
    }

    // 3D Projected Target Markers
    if (ui.inGame && !ui.showLobbyOverlay) {
      ProjectedMarkersLayer(ui)
    }

    // AX-50 Full-Screen Sniper Scope Vignette
    if (ui.inGame && ui.ads && ui.weapon == WeaponId.AX50 && !ui.showLobbyOverlay) {
      SniperScopeOverlay(rangeMeters = ui.lockedRangeMeters)
    }

    // Center Crosshair, Hitmarker & Frag Cook Ring
    if (ui.inGame && !ui.showLobbyOverlay) {
      CenterReticleOverlay(ui)
    }

    // Directional Damage Vignette & Flashbang White-Out
    if (ui.damageAlpha > 0.01f) {
      DamageOverlay(alpha = ui.damageAlpha, dirRad = ui.damageDirRad)
    }
    if (ui.flashAlpha > 0.01f) {
      Box(modifier = Modifier.fillMaxSize().background(Color.White.copy(alpha = ui.flashAlpha)))
    }

    // Main In-Game HUD Controls
    if (ui.inGame && !ui.showLobbyOverlay) {
      BoxWithConstraints(
        modifier =
          Modifier.fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 10.dp, vertical = 8.dp)
      ) {
        val isCompactWidth = maxWidth < 540.dp

        // Top-Left: UAV Radar + Wave/KD/Streak
        Column(
          modifier = Modifier.align(Alignment.TopStart),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          UavRadarWidget(engine = engine, ui = ui, sizeDp = if (isCompactWidth) 88.dp else 108.dp)
          ScoreAndStreakPill(ui = ui)
        }

        // Top-Right: AR / GYRO / SFX / MENU + Live Killfeed
        Column(
          modifier = Modifier.align(Alignment.TopEnd),
          horizontalAlignment = Alignment.End,
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MiniHudButton(
              label = if (ui.cameraEnabled) "AR ON" else "GRID",
              active = ui.cameraEnabled,
              testTag = "btn_ar_toggle",
              onClick = {
                if (!ui.hasCameraPermission) onRequestCamera() else engine.toggleCameraEnabled()
              },
            )
            MiniHudButton(
              label = "GYRO",
              active = ui.gyroEnabled,
              testTag = "btn_gyro",
              onClick = { engine.calibrateGyro() },
            )
            MiniHudButton(
              label = if (ui.muted) "MUTE" else "SFX",
              active = !ui.muted,
              testTag = "btn_mute",
              onClick = { engine.toggleMute() },
            )
            MiniHudButton(
              label = "MENU",
              active = false,
              testTag = "btn_menu",
              onClick = { engine.toggleLobbyOverlay(true) },
            )
          }
          KillfeedList(ui.killfeed)
        }

        // Center-Top Killstreak / Wave Banner
        ui.announceText?.let { msg ->
          Box(
            modifier =
              Modifier.align(Alignment.TopCenter)
                .padding(top = 52.dp)
                .background(
                  Brush.horizontalGradient(listOf(Color.Transparent, TacticalAmber.copy(alpha = 0.28f), Color.Transparent))
                )
                .border(1.dp, TacticalAmber.copy(alpha = 0.65f), RoundedCornerShape(4.dp))
                .padding(horizontal = 20.dp, vertical = 6.dp)
          ) {
            Text(
              text = msg,
              color = Color(0xFFFFF3C4),
              fontWeight = FontWeight.Black,
              fontSize = 12.sp,
              letterSpacing = 2.sp,
            )
          }
        }

        // Mid-Left: Sprint & Weapon Inspect
        Column(
          modifier = Modifier.align(Alignment.CenterStart).padding(top = 36.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          ActionSquareButton(
            label = "RUN",
            active = ui.sprint,
            testTag = "btn_sprint",
            onClick = { engine.toggleSprint() },
          )
          ActionSquareButton(
            label = "LOOK",
            active = ui.inspecting,
            testTag = "btn_inspect",
            onClick = { engine.triggerInspect() },
          )
        }

        // Bottom-Left: Killstreaks (3 / 5 / 7) + HP Bar
        Column(
          modifier = Modifier.align(Alignment.BottomStart),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            KillstreakButton("UAV 3", Icons.Filled.Radar, ui.uavReady, "ks_uav") { engine.activateUav() }
            KillstreakButton("HK 5", Icons.Filled.RocketLaunch, ui.hkReady, "ks_hk") { engine.activateHunterKiller() }
            KillstreakButton("AIR 7", Icons.Filled.Flight, ui.airstrikeReady, "ks_air") { engine.activateAirstrike() }
          }
          HealthBarCard(hp = ui.hp, maxHp = ui.maxHp)
        }

        // Weapon Selector Strip (5 weapons)
        WeaponBarRow(
          selected = ui.weapon,
          onSelect = { engine.selectWeapon(it) },
          modifier =
            Modifier.align(if (isCompactWidth) Alignment.BottomStart else Alignment.BottomCenter)
              .padding(bottom = if (isCompactWidth) 118.dp else 4.dp),
        )

        // Bottom-Right: Ammo + Frag/Flash/C4 + ADS/Reload/Fire
        Column(
          modifier = Modifier.align(Alignment.BottomEnd),
          horizontalAlignment = Alignment.End,
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          AmmoCard(ui)

          Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            // Frag (Hold to cook!)
            TacticalGearHoldButton(
              label = "FRAG",
              countText = ui.fragCount.toString(),
              armed = ui.cookingFrag,
              testTag = "btn_frag",
              onPress = { engine.startCookFrag() },
              onRelease = { engine.releaseFrag() },
            )
            TacticalGearTapButton(
              label = "FLASH",
              countText = ui.flashCount.toString(),
              armed = false,
              testTag = "btn_flash",
              onClick = { engine.throwFlashbang() },
            )
            TacticalGearTapButton(
              label = if (ui.c4Armed) "DET" else "C4",
              countText = if (ui.c4Armed) "!" else ui.c4Count.toString(),
              armed = ui.c4Armed,
              testTag = "btn_c4",
              onClick = { engine.handleC4Action() },
            )
          }

          Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
              ActionSquareButton("ADS", ui.ads, "btn_ads") { engine.toggleAds() }
              ActionSquareButton("RLD", ui.reloading, "btn_reload") { engine.startReload() }
            }
            FireTriggerButton(
              onPress = { engine.setFiring(true) },
              onRelease = { engine.setFiring(false) },
            )
          }
        }
      }
    }

    // KIA Respawn Overlay
    if (ui.inGame && !ui.alive && !ui.showLobbyOverlay) {
      Box(
        modifier = Modifier.fillMaxSize().background(Color(0xA6140408)),
        contentAlignment = Alignment.Center,
      ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("KIA", color = TacticalRed, fontSize = 36.sp, fontWeight = FontWeight.Black, letterSpacing = 6.sp)
          Text(
            "REDEPLOYING IN ${ui.respawnSeconds}...",
            color = Color(0xFFFFE4E6),
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 2.sp,
          )
        }
      }
    }

    // Call of Duty-Style Main Menu / Loadout / LAN P2P Lobby Overlay
    AnimatedVisibility(
      visible = ui.showLobbyOverlay,
      enter = fadeIn(),
      exit = fadeOut(),
    ) {
      MainLobbyOverlay(engine = engine, ui = ui, onRequestCamera = onRequestCamera)
    }
  }
}

@Composable
private fun MainLobbyOverlay(
  engine: GameEngine,
  ui: GameUiState,
  onRequestCamera: () -> Unit,
) {
  var joinCode by remember { mutableStateOf("") }

  Box(
    modifier =
      Modifier.fillMaxSize()
        .background(
          Brush.verticalGradient(
            listOf(Color(0xE8050910), Color(0xD80A1522), Color(0xEC060A10))
          )
        )
        .windowInsetsPadding(WindowInsets.safeDrawing)
        .padding(14.dp),
    contentAlignment = Alignment.TopCenter,
  ) {
    Column(
      modifier =
        Modifier.widthIn(max = 760.dp)
          .fillMaxWidth()
          .verticalScroll(rememberScrollState()),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      // Header bar
      Row(
        modifier = Modifier.fillMaxWidth().border(0.dp, Color.Transparent).padding(bottom = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column {
          Text(
            text = "STRIKE AR",
            fontSize = 30.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 4.sp,
            color = Color.White,
          )
          Text(
            text = "TACTICAL AR FPS • NATIVE 3D ENGINE",
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 2.sp,
            color = TacticalCyan,
          )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          MiniHudButton(
            label = if (ui.cameraEnabled) "AR LIVE" else "ENABLE AR",
            active = ui.cameraEnabled,
            testTag = "lobby_cam_btn",
            onClick = {
              if (!ui.hasCameraPermission) onRequestCamera() else engine.toggleCameraEnabled()
            },
          )
          if (ui.inGame) {
            MiniHudButton(
              label = "RESUME",
              active = true,
              testTag = "lobby_resume_btn",
              onClick = { engine.toggleLobbyOverlay(false) },
            )
          }
        }
      }

      // Operator & Loadout Card
      Column(
        modifier =
          Modifier.fillMaxWidth()
            .background(TacticalSurface.copy(alpha = 0.90f), RoundedCornerShape(14.dp))
            .border(1.dp, TacticalOutline, RoundedCornerShape(14.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          Text("OPERATOR & LOADOUT", color = TacticalAmber, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
          Text(ui.weapon.title, color = TacticalCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }

        OutlinedTextField(
          value = ui.playerName,
          onValueChange = { engine.setPlayerName(it) },
          label = { Text("CALLSIGN", fontSize = 11.sp) },
          singleLine = true,
          colors =
            OutlinedTextFieldDefaults.colors(
              focusedBorderColor = TacticalCyan,
              unfocusedBorderColor = TacticalOutline,
              focusedTextColor = Color.White,
              unfocusedTextColor = Color.White,
            ),
          modifier = Modifier.fillMaxWidth().testTag("callsign_input"),
        )

        // Faction Switch
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Faction.entries.forEach { f ->
            val selected = ui.faction == f
            Box(
              modifier =
                Modifier.weight(1f)
                  .height(44.dp)
                  .clip(RoundedCornerShape(8.dp))
                  .background(if (selected) f.color.copy(alpha = 0.24f) else ObsidianBg.copy(alpha = 0.7f))
                  .border(1.dp, if (selected) f.color else TacticalOutline, RoundedCornerShape(8.dp))
                  .clickable { engine.setFaction(f) },
              contentAlignment = Alignment.Center,
            ) {
              Text(f.label, color = if (selected) Color.White else TacticalMuted, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
            }
          }
        }

        // Primary Weapon Picker
        Text("PRIMARY WEAPON", color = TacticalMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          WeaponId.entries.forEach { w ->
            val sel = ui.weapon == w
            Box(
              modifier =
                Modifier.weight(1f)
                  .height(42.dp)
                  .clip(RoundedCornerShape(8.dp))
                  .background(if (sel) TacticalCyan.copy(alpha = 0.22f) else ObsidianBg.copy(alpha = 0.75f))
                  .border(1.dp, if (sel) TacticalCyan else TacticalOutline, RoundedCornerShape(8.dp))
                  .clickable { engine.selectWeapon(w) },
              contentAlignment = Alignment.Center,
            ) {
              Text(w.shortName, color = if (sel) Color.White else TacticalMuted, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
            }
          }
        }

        // Weapon Camo Picker
        Text("CAMO FINISH", color = TacticalMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          CamoType.entries.forEach { c ->
            val sel = ui.camo == c
            Row(
              modifier =
                Modifier.weight(1f)
                  .height(44.dp)
                  .clip(RoundedCornerShape(8.dp))
                  .background(if (sel) TacticalAmber.copy(alpha = 0.2f) else ObsidianBg.copy(alpha = 0.75f))
                  .border(1.dp, if (sel) TacticalAmber else TacticalOutline, RoundedCornerShape(8.dp))
                  .clickable { engine.setCamo(c) }
                  .padding(horizontal = 6.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Box(
                modifier =
                  Modifier.size(14.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(Brush.linearGradient(listOf(c.primary, c.accent)))
                    .border(1.dp, Color.White.copy(alpha = 0.4f), RoundedCornerShape(3.dp))
              )
              Text(
                c.label.split(" ").first(),
                color = Color.White,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
        }

        Button(
          onClick = { engine.deploySolo() },
          modifier = Modifier.fillMaxWidth().height(52.dp).testTag("deploy_solo_button"),
          shape = RoundedCornerShape(10.dp),
          colors = ButtonDefaults.buttonColors(containerColor = TacticalAmber, contentColor = ObsidianBg),
        ) {
          Text("DEPLOY: SOLO / BOT ARENA", fontWeight = FontWeight.Black, letterSpacing = 2.sp, fontSize = 13.sp)
        }
      }

      // LAN P2P Room Code Multiplayer Card
      Column(
        modifier =
          Modifier.fillMaxWidth()
            .background(TacticalSurface.copy(alpha = 0.90f), RoundedCornerShape(14.dp))
            .border(1.dp, TacticalOutline, RoundedCornerShape(14.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          Text("P2P ROOM LOBBY (SAME WI-FI / HOTSPOT)", color = TacticalAmber, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 1.5.sp)
          Text(ui.mpStatus, color = if (ui.roomCode != null) TacticalGreen else TacticalMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Button(
            onClick = { engine.hostRoom() },
            modifier = Modifier.weight(1f).height(48.dp).testTag("host_room_button"),
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.buttonColors(containerColor = TacticalBlue, contentColor = Color.White),
          ) {
            Text(ui.roomCode?.let { "CODE: $it" } ?: "HOST ROOM", fontWeight = FontWeight.ExtraBold, letterSpacing = 1.2.sp, fontSize = 12.sp)
          }

          if (ui.roomCode != null) {
            Button(
              onClick = { engine.deployMultiplayer() },
              modifier = Modifier.weight(1f).height(48.dp).testTag("enter_mp_button"),
              shape = RoundedCornerShape(10.dp),
              colors = ButtonDefaults.buttonColors(containerColor = TacticalGreen, contentColor = ObsidianBg),
            ) {
              Text("ENTER ARENA", fontWeight = FontWeight.Black, letterSpacing = 1.2.sp, fontSize = 12.sp)
            }
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          OutlinedTextField(
            value = joinCode,
            onValueChange = { joinCode = it.uppercase().take(8) },
            placeholder = { Text("WAR-492", fontSize = 12.sp) },
            singleLine = true,
            colors =
              OutlinedTextFieldDefaults.colors(
                focusedBorderColor = TacticalCyan,
                unfocusedBorderColor = TacticalOutline,
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
              ),
            modifier = Modifier.weight(1f),
          )
          Button(
            onClick = {
              engine.joinRoom(joinCode)
              engine.deployMultiplayer()
            },
            modifier = Modifier.height(52.dp).testTag("join_room_button"),
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.buttonColors(containerColor = TacticalCyan, contentColor = ObsidianBg),
          ) {
            Text("JOIN", fontWeight = FontWeight.Black, letterSpacing = 1.5.sp)
          }
        }

        if (ui.discoveredRooms.isNotEmpty()) {
          Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ui.discoveredRooms.forEach { room ->
              MiniHudButton(label = room, active = true, testTag = "room_$room") {
                engine.joinRoom(room)
                engine.deployMultiplayer()
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun ProjectedMarkersLayer(ui: GameUiState) {
  BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
    val density = LocalDensity.current
    val wPx = with(density) { maxWidth.toPx() }
    val hPx = with(density) { maxHeight.toPx() }

    ui.markers.forEach { m ->
      val x = (m.screenXNorm * wPx).roundToInt()
      val y = (m.screenYNorm * hPx).roundToInt()
      val bracketCol = if (m.isAlly) TacticalBlue else if (m.isLocked) TacticalAmber else TacticalRed
      Column(
        modifier = Modifier.offset { IntOffset(x - 42, y - 48) },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
      ) {
        Box(
          modifier =
            Modifier.background(ObsidianBg.copy(alpha = 0.78f), RoundedCornerShape(3.dp))
              .border(1.dp, bracketCol.copy(alpha = 0.7f), RoundedCornerShape(3.dp))
              .padding(horizontal = 4.dp, vertical = 1.dp)
        ) {
          Text(
            "${m.label} ${m.distanceMeters.roundToInt()}M",
            color = Color.White,
            fontSize = 9.sp,
            fontWeight = FontWeight.ExtraBold,
          )
        }
        Box(
          modifier =
            Modifier.width(42.dp).height(3.dp).background(Color.Black.copy(alpha = 0.65f))
        ) {
          Box(
            modifier =
              Modifier.fillMaxWidth(m.hpFraction.coerceIn(0f, 1f))
                .height(3.dp)
                .background(if (m.isAlly) TacticalBlue else TacticalRed)
          )
        }
        Box(
          modifier =
            Modifier.size(34.dp)
              .border(2.dp, bracketCol, RoundedCornerShape(5.dp))
        )
      }
    }
  }
}

@Composable
private fun SniperScopeOverlay(rangeMeters: Float) {
  Box(modifier = Modifier.fillMaxSize()) {
    Canvas(modifier = Modifier.fillMaxSize()) {
      val c = Offset(size.width * 0.5f, size.height * 0.5f)
      val r = size.minDimension * 0.34f
      drawRect(Color.Black.copy(alpha = 0.94f))
      drawCircle(color = Color.Transparent, radius = r, center = c, blendMode = androidx.compose.ui.graphics.BlendMode.Clear)
      drawCircle(color = TacticalCyan.copy(alpha = 0.45f), radius = r, center = c, style = Stroke(width = 3f))
      drawLine(Color.Black.copy(alpha = 0.9f), Offset(c.x - r, c.y), Offset(c.x + r, c.y), strokeWidth = 2.2f)
      drawLine(Color.Black.copy(alpha = 0.9f), Offset(c.x, c.y - r), Offset(c.x, c.y + r), strokeWidth = 2.2f)
      drawCircle(color = TacticalRed, radius = 4.5f, center = c)
    }
    Text(
      text = if (rangeMeters > 0.1f) "RNG %.1fM".format(rangeMeters) else "RNG --.-M",
      color = TacticalCyan,
      fontFamily = JetBrainsMonoFont,
      fontSize = 11.sp,
      fontWeight = FontWeight.Bold,
      modifier = Modifier.align(Alignment.Center).offset(y = 36.dp),
    )
  }
}

@Composable
private fun CenterReticleOverlay(ui: GameUiState) {
  Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
    val hideScope = ui.ads && ui.weapon == WeaponId.AX50
    if (!hideScope) {
      Canvas(modifier = Modifier.size(44.dp)) {
        val c = Offset(size.width * 0.5f, size.height * 0.5f)
        val col = if (ui.lockedTarget) TacticalRed else Color.White
        val spread = if (ui.ads) 6f else 12f
        drawCircle(col, radius = 2.6f, center = c)
        drawLine(col, Offset(c.x, c.y - spread - 7f), Offset(c.x, c.y - spread), strokeWidth = 2.2f)
        drawLine(col, Offset(c.x, c.y + spread), Offset(c.x, c.y + spread + 7f), strokeWidth = 2.2f)
        drawLine(col, Offset(c.x - spread - 7f, c.y), Offset(c.x - spread, c.y), strokeWidth = 2.2f)
        drawLine(col, Offset(c.x + spread, c.y), Offset(c.x + spread + 7f, c.y), strokeWidth = 2.2f)
      }
    }

    if (ui.hitmarkerType > 0) {
      Canvas(modifier = Modifier.size(34.dp)) {
        val col = when (ui.hitmarkerType) {
          3 -> TacticalRed
          2 -> TacticalAmber
          else -> Color.White
        }
        val sw = if (ui.hitmarkerType >= 2) 3.8f else 2.6f
        val d = 11f
        val g = 4f
        val c = Offset(size.width * 0.5f, size.height * 0.5f)
        drawLine(col, Offset(c.x - d, c.y - d), Offset(c.x - g, c.y - g), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(col, Offset(c.x + d, c.y - d), Offset(c.x + g, c.y - g), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(col, Offset(c.x - d, c.y + d), Offset(c.x - g, c.y + g), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(col, Offset(c.x + d, c.y + d), Offset(c.x + g, c.y + g), strokeWidth = sw, cap = StrokeCap.Round)
      }
    }

    if (ui.cookingFrag) {
      Canvas(modifier = Modifier.size(84.dp)) {
        val col = if (ui.cookProgress > 0.7f) TacticalRed else TacticalAmber
        drawCircle(Color.White.copy(alpha = 0.2f), style = Stroke(width = 5f))
        drawArc(
          color = col,
          startAngle = -90f,
          sweepAngle = 360f * (1f - ui.cookProgress),
          useCenter = false,
          style = Stroke(width = 5.5f, cap = StrokeCap.Round),
        )
      }
    }

    if (ui.lockedTarget) {
      Box(
        modifier =
          Modifier.offset(y = 32.dp)
            .background(ObsidianBg.copy(alpha = 0.78f), RoundedCornerShape(4.dp))
            .border(1.dp, TacticalRed.copy(alpha = 0.7f), RoundedCornerShape(4.dp))
            .padding(horizontal = 8.dp, vertical = 2.dp)
      ) {
        Text("TARGET LOCK", color = TacticalRed, fontSize = 9.sp, fontWeight = FontWeight.Black, letterSpacing = 1.5.sp)
      }
    }
  }
}

@Composable
private fun DamageOverlay(alpha: Float, dirRad: Float) {
  Canvas(modifier = Modifier.fillMaxSize()) {
    drawRect(
      brush =
        Brush.radialGradient(
          colors = listOf(Color.Transparent, TacticalRed.copy(alpha = alpha * 0.65f)),
          radius = size.maxDimension * 0.65f,
        )
    )
    val c = Offset(size.width * 0.5f, size.height * 0.5f)
    rotate(degrees = Math.toDegrees(dirRad.toDouble()).toFloat(), pivot = c) {
      val path = Path().apply {
        moveTo(c.x, c.y - 105f)
        lineTo(c.x - 18f, c.y - 84f)
        lineTo(c.x + 18f, c.y - 84f)
        close()
      }
      drawPath(path, color = TacticalRed.copy(alpha = alpha))
    }
  }
}

@Composable
private fun UavRadarWidget(
  engine: GameEngine,
  ui: GameUiState,
  sizeDp: androidx.compose.ui.unit.Dp,
) {
  val borderCol = if (ui.uavActive) TacticalAmber else TacticalCyan.copy(alpha = 0.55f)
  Box(
    modifier =
      Modifier.size(sizeDp)
        .clip(CircleShape)
        .background(Color(0xC8040E16))
        .border(2.dp, borderCol, CircleShape),
    contentAlignment = Alignment.BottomCenter,
  ) {
    Canvas(modifier = Modifier.fillMaxSize().padding(4.dp)) {
      val c = Offset(size.width * 0.5f, size.height * 0.5f)
      val r = size.minDimension * 0.48f
      val ringCol = if (ui.uavActive) TacticalAmber.copy(alpha = 0.35f) else TacticalCyan.copy(alpha = 0.25f)
      drawCircle(ringCol, radius = r * 0.35f, center = c, style = Stroke(1.2f))
      drawCircle(ringCol, radius = r * 0.68f, center = c, style = Stroke(1.2f))
      drawCircle(ringCol, radius = r, center = c, style = Stroke(1.2f))
      drawLine(ringCol, Offset(c.x - r, c.y), Offset(c.x + r, c.y), 1f)
      drawLine(ringCol, Offset(c.x, c.y - r), Offset(c.x, c.y + r), 1f)

      val deg = Math.toDegrees(ui.radarAngleRad.toDouble()).toFloat()
      drawArc(
        color = if (ui.uavActive) TacticalAmber.copy(alpha = 0.35f) else TacticalCyan.copy(alpha = 0.25f),
        startAngle = deg - 32f,
        sweepAngle = 32f,
        useCenter = true,
        topLeft = Offset(c.x - r, c.y - r),
        size = Size(r * 2f, r * 2f),
      )

      val maxRange = 26f
      val cosY = cos(ui.yawRad)
      val sinY = sin(ui.yawRad)
      for (e in engine.enemies) {
        val rx = e.pos.x * cosY - e.pos.z * sinY
        val rz = e.pos.x * sinY + e.pos.z * cosY
        val px = c.x + ((rx / maxRange) * r).coerceIn(-r + 4f, r - 4f)
        val py = c.y + ((rz / maxRange) * r).coerceIn(-r + 4f, r - 4f)
        drawCircle(if (ui.uavActive) TacticalRed else TacticalRed.copy(alpha = 0.8f), radius = 4f, center = Offset(px, py))
      }
      for (rp in ui.remotePlayers) {
        val rad = Math.toRadians(rp.bearingDeg.toDouble()).toFloat()
        val wx = sin(rad) * 14f
        val wz = -cos(rad) * 14f
        val rx = wx * cosY - wz * sinY
        val rz = wx * sinY + wz * cosY
        val px = c.x + ((rx / maxRange) * r).coerceIn(-r + 4f, r - 4f)
        val py = c.y + ((rz / maxRange) * r).coerceIn(-r + 4f, r - 4f)
        drawCircle(if (rp.team == ui.faction) TacticalBlue else TacticalRed, radius = 4.5f, center = Offset(px, py))
      }

      // Center player triangle
      val tri = Path().apply {
        moveTo(c.x, c.y - 6f)
        lineTo(c.x - 4.5f, c.y + 5f)
        lineTo(c.x + 4.5f, c.y + 5f)
        close()
      }
      drawPath(tri, Color.White)
    }
    Text(
      text = if (ui.uavActive) "UAV LIVE" else "RADAR",
      color = if (ui.uavActive) TacticalAmber else TacticalCyan,
      fontSize = 8.sp,
      fontWeight = FontWeight.Black,
      modifier = Modifier.padding(bottom = 4.dp),
    )
  }
}

@Composable
private fun ScoreAndStreakPill(ui: GameUiState) {
  Row(
    modifier =
      Modifier.background(TacticalSurface.copy(alpha = 0.85f), RoundedCornerShape(8.dp))
        .border(1.dp, TacticalOutline, RoundedCornerShape(8.dp))
        .padding(horizontal = 8.dp, vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Text(
      text = if (ui.mode == GameMode.SOLO) "WAVE ${ui.wave}" else "ROOM ${ui.roomCode ?: "P2P"}",
      color = TacticalCyan,
      fontSize = 10.sp,
      fontWeight = FontWeight.ExtraBold,
    )
    Text("K ${ui.kills} / D ${ui.deaths}", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
      for (i in 1..7) {
        Box(
          modifier =
            Modifier.size(6.dp)
              .clip(RoundedCornerShape(1.5.dp))
              .background(if (ui.streak >= i) TacticalAmber else Color.White.copy(alpha = 0.16f))
        )
      }
    }
  }
}

@Composable
private fun KillfeedList(entries: List<KillFeedEntry>) {
  Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
    entries.forEach { e ->
      Row(
        modifier =
          Modifier.background(ObsidianBg.copy(alpha = 0.82f), RoundedCornerShape(4.dp))
            .border(1.dp, TacticalAmber.copy(alpha = 0.45f), RoundedCornerShape(4.dp))
            .padding(horizontal = 7.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        Text(e.killer, color = e.killerTeam.color, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        Text("[${e.weapon}${if (e.headshot) "★" else ""}]", color = TacticalAmber, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
        Text(e.victim, color = e.victimTeam.color, fontSize = 10.sp, fontWeight = FontWeight.Bold)
      }
    }
  }
}

@Composable
private fun MiniHudButton(
  label: String,
  active: Boolean,
  testTag: String,
  onClick: () -> Unit,
) {
  Box(
    modifier =
      Modifier.height(48.dp)
        .widthIn(min = 48.dp)
        .clip(RoundedCornerShape(8.dp))
        .background(if (active) TacticalCyan.copy(alpha = 0.22f) else TacticalSurface.copy(alpha = 0.86f))
        .border(1.dp, if (active) TacticalCyan else TacticalOutline, RoundedCornerShape(8.dp))
        .clickable(onClick = onClick)
        .padding(horizontal = 10.dp)
        .testTag(testTag),
    contentAlignment = Alignment.Center,
  ) {
    Text(label, color = if (active) TacticalCyan else Color.White, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.8.sp)
  }
}

@Composable
private fun ActionSquareButton(
  label: String,
  active: Boolean,
  testTag: String,
  onClick: () -> Unit,
) {
  Box(
    modifier =
      Modifier.size(50.dp)
        .clip(RoundedCornerShape(10.dp))
        .background(if (active) TacticalCyan.copy(alpha = 0.28f) else TacticalSurface.copy(alpha = 0.84f))
        .border(1.dp, if (active) TacticalCyan else Color.White.copy(alpha = 0.25f), RoundedCornerShape(10.dp))
        .clickable(onClick = onClick)
        .testTag(testTag),
    contentAlignment = Alignment.Center,
  ) {
    Text(label, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 0.8.sp)
  }
}

@Composable
private fun KillstreakButton(
  label: String,
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  ready: Boolean,
  testTag: String,
  onClick: () -> Unit,
) {
  Column(
    modifier =
      Modifier.size(48.dp)
        .clip(RoundedCornerShape(10.dp))
        .background(if (ready) TacticalAmber.copy(alpha = 0.26f) else TacticalSurface.copy(alpha = 0.78f))
        .border(1.dp, if (ready) TacticalAmber else TacticalOutline, RoundedCornerShape(10.dp))
        .clickable(enabled = ready, onClick = onClick)
        .testTag(testTag),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.Center,
  ) {
    Icon(icon, contentDescription = label, tint = if (ready) TacticalAmber else TacticalMuted, modifier = Modifier.size(18.dp))
    Text(label, color = if (ready) Color(0xFFFFF3C4) else TacticalMuted, fontSize = 8.sp, fontWeight = FontWeight.ExtraBold)
  }
}

@Composable
private fun HealthBarCard(hp: Int, maxHp: Int) {
  Column(
    modifier =
      Modifier.width(150.dp)
        .background(TacticalSurface.copy(alpha = 0.86f), RoundedCornerShape(10.dp))
        .border(1.dp, TacticalOutline, RoundedCornerShape(10.dp))
        .padding(horizontal = 10.dp, vertical = 6.dp),
  ) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
      Text("ARMOR / HP", color = TacticalMuted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
      Text("$hp", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Black)
    }
    Spacer(modifier = Modifier.height(3.dp))
    Box(modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Color.White.copy(alpha = 0.12f))) {
      Box(
        modifier =
          Modifier.fillMaxWidth((hp.toFloat() / maxHp).coerceIn(0f, 1f))
            .height(6.dp)
            .background(if (hp < 35) TacticalRed else TacticalGreen)
      )
    }
  }
}

@Composable
private fun WeaponBarRow(
  selected: WeaponId,
  onSelect: (WeaponId) -> Unit,
  modifier: Modifier = Modifier,
) {
  Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
    WeaponId.entries.forEach { w ->
      val active = w == selected
      Box(
        modifier =
          Modifier.height(48.dp)
            .widthIn(min = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) TacticalCyan.copy(alpha = 0.24f) else TacticalSurface.copy(alpha = 0.82f))
            .border(1.dp, if (active) TacticalCyan else TacticalOutline, RoundedCornerShape(8.dp))
            .clickable { onSelect(w) }
            .padding(horizontal = 8.dp)
            .testTag("wpn_${w.name.lowercase()}"),
        contentAlignment = Alignment.Center,
      ) {
        Text(w.shortName, color = if (active) Color.White else TacticalMuted, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold)
      }
    }
  }
}

@Composable
private fun AmmoCard(ui: GameUiState) {
  val ammo = ui.ammoMap[ui.weapon] ?: AmmoState(0, 0)
  Column(
    modifier =
      Modifier.widthIn(min = 124.dp)
        .background(TacticalSurface.copy(alpha = 0.86f), RoundedCornerShape(10.dp))
        .border(1.dp, TacticalOutline, RoundedCornerShape(10.dp))
        .padding(horizontal = 12.dp, vertical = 6.dp),
    horizontalAlignment = Alignment.End,
  ) {
    Text(ui.weapon.title, color = TacticalCyan, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp)
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
      Text(
        text = if (ui.weapon.isMelee) "∞" else "${ammo.current}",
        color = Color.White,
        fontSize = 22.sp,
        fontWeight = FontWeight.Black,
      )
      Text(
        text = if (ui.weapon.isMelee) "MELEE" else "/ ${ammo.reserve}",
        color = TacticalMuted,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
      )
    }
  }
}

@Composable
private fun TacticalGearHoldButton(
  label: String,
  countText: String,
  armed: Boolean,
  testTag: String,
  onPress: () -> Unit,
  onRelease: () -> Unit,
) {
  Box(
    modifier =
      Modifier.size(48.dp)
        .clip(RoundedCornerShape(10.dp))
        .background(if (armed) TacticalRed.copy(alpha = 0.34f) else TacticalSurface.copy(alpha = 0.84f))
        .border(1.dp, if (armed) TacticalRed else TacticalOutline, RoundedCornerShape(10.dp))
        .pointerInput(Unit) {
          detectTapGestures(
            onPress = {
              onPress()
              tryAwaitRelease()
              onRelease()
            }
          )
        }
        .testTag(testTag),
  ) {
    Text(countText, color = TacticalAmber, fontSize = 9.sp, fontWeight = FontWeight.Black, modifier = Modifier.align(Alignment.TopEnd).padding(4.dp))
    Text(label, color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.align(Alignment.Center))
  }
}

@Composable
private fun TacticalGearTapButton(
  label: String,
  countText: String,
  armed: Boolean,
  testTag: String,
  onClick: () -> Unit,
) {
  Box(
    modifier =
      Modifier.size(48.dp)
        .clip(RoundedCornerShape(10.dp))
        .background(if (armed) TacticalRed.copy(alpha = 0.34f) else TacticalSurface.copy(alpha = 0.84f))
        .border(1.dp, if (armed) TacticalRed else TacticalOutline, RoundedCornerShape(10.dp))
        .clickable(onClick = onClick)
        .testTag(testTag),
  ) {
    Text(countText, color = TacticalAmber, fontSize = 9.sp, fontWeight = FontWeight.Black, modifier = Modifier.align(Alignment.TopEnd).padding(4.dp))
    Text(label, color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.align(Alignment.Center))
  }
}

@Composable
private fun FireTriggerButton(
  onPress: () -> Unit,
  onRelease: () -> Unit,
) {
  var pressed by remember { mutableStateOf(false) }
  Box(
    modifier =
      Modifier.size(80.dp)
        .clip(CircleShape)
        .background(
          Brush.radialGradient(
            if (pressed) listOf(Color(0xBBFF982A), Color(0xDCFF3B1F))
            else listOf(Color(0x70FF982A), Color(0x90C83016))
          )
        )
        .border(3.dp, TacticalAmber, CircleShape)
        .pointerInput(Unit) {
          detectTapGestures(
            onPress = {
              pressed = true
              onPress()
              tryAwaitRelease()
              pressed = false
              onRelease()
            }
          )
        }
        .testTag("btn_fire"),
    contentAlignment = Alignment.Center,
  ) {
    Text("FIRE", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Black, letterSpacing = 1.5.sp)
  }
}

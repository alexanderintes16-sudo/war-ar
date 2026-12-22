package com.example.game

import android.app.Application
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.Surface
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

class GameEngine(application: Application) : AndroidViewModel(application), SensorEventListener {

  val sound = SoundEngine(application)

  private val _ui = MutableStateFlow(GameUiState())
  val ui: StateFlow<GameUiState> = _ui.asStateFlow()

  // Live 3D world entities accessed on 60fps UI/Render tick
  val enemies = mutableListOf<EnemyBot>()
  val tracers = mutableListOf<TracerLine>()
  val particles = mutableListOf<Particle3D>()
  val shockwaves = mutableListOf<Shockwave3D>()
  val shells = mutableListOf<ShellCasing>()
  val throwables = mutableListOf<ThrowableObj>()
  val homingDrones = mutableListOf<HomingDrone>()
  val airstrikeJets = mutableListOf<AirstrikeJet>()

  private val remoteMap = LinkedHashMap<String, RemotePlayer>()
  private var botSeq = 1
  private var kfSeq = 1L

  private var yawTouch = 0f
  private var pitchTouch = 0f
  private var gyroYaw = 0f
  private var gyroPitch = 0f
  private var gyroBaseYaw: Float? = null
  private var gyroBasePitch: Float? = null

  private var firingHeld = false
  private var lastShotNs = 0L
  private var lastDamageNs = 0L
  private var cookStartNs = 0L
  private var uavExpireNs = 0L
  private var reloadTimer = 0f
  private var reloadStageTriggered = 0
  private var hitmarkerClearTimer = 0f
  private var announceClearTimer = 0f
  private var respawnAccumulator = 0f
  private var poseBroadcastTimer = 0f
  private var activeC4Id: String? = null
  private var cameraBlobScore = 0f

  private val sensorManager = application.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
  private val displayManager = application.getSystemService(DisplayManager::class.java)
  private val rotationMatrix = FloatArray(9)
  private val remappedMatrix = FloatArray(9)
  private val orientationAngles = FloatArray(3)

  val lan =
    LanMultiplayerManager(
      onRemotePose = { rp ->
        synchronized(remoteMap) { remoteMap[rp.id] = rp }
      },
      onHitReceived = { dmg, _, _, fromName, _ ->
        applyDamageToPlayer(dmg, fromName, 0f)
      },
      onKilledAck = { victim, vTeam, wpn, head ->
        triggerHitmarker(3)
        onKillScored(victim, vTeam, wpn, head)
      },
      onBlastEvent = { kind, x, y, z ->
        if (kind == "flash") {
          sound.play("flashbang")
          sound.vibratePattern(longArrayOf(0, 110, 50, 80))
          _ui.update { it.copy(flashAlpha = 1f) }
        } else {
          spawnExplosion(Vec3(x, y, z), if (kind == "c4") 8.5f else 6f, kind == "c4")
        }
      },
      onKillstreakEvent = { kind, from ->
        val msg =
          when (kind) {
            "air" -> "$from CALLED AIRSTRIKE"
            "uav" -> "$from UAV ONLINE"
            else -> "$from DEPLOYED HK DRONE"
          }
        showAnnouncement(msg)
        if (kind == "air") sound.play("jet")
      },
      onRoomsUpdated = { rooms ->
        _ui.update { it.copy(discoveredRooms = rooms) }
      },
      onStatusChanged = { st ->
        _ui.update { it.copy(mpStatus = st) }
      },
    )

  init {
    registerSensors()
    lan.startListening()
    startLoop()
  }

  private fun registerSensors() {
    val rot = sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    if (rot != null) {
      sensorManager?.registerListener(this, rot, SensorManager.SENSOR_DELAY_GAME)
    }
  }

  override fun onSensorChanged(event: SensorEvent) {
    if (event.sensor.type != Sensor.TYPE_ROTATION_VECTOR || !_ui.value.gyroEnabled) return
    SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
    val rot = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0
    val (axisX, axisY) =
      when (rot) {
        Surface.ROTATION_90 -> SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X
        Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y
        Surface.ROTATION_270 -> SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X
        else -> SensorManager.AXIS_X to SensorManager.AXIS_Y
      }
    SensorManager.remapCoordinateSystem(rotationMatrix, axisX, axisY, remappedMatrix)
    SensorManager.getOrientation(remappedMatrix, orientationAngles)
    val rawYaw = -orientationAngles[0]
    val rawPitch = -(orientationAngles[1] + PI.toFloat() / 2f)
    if (gyroBaseYaw == null) {
      gyroBaseYaw = rawYaw
      gyroBasePitch = rawPitch
    }
    gyroYaw = normalizeRad(rawYaw - (gyroBaseYaw ?: 0f))
    gyroPitch = (rawPitch - (gyroBasePitch ?: 0f)).coerceIn(-0.95f, 0.95f)
  }

  override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

  fun calibrateGyro() {
    gyroBaseYaw = null
    gyroBasePitch = null
    yawTouch = 0f
    pitchTouch = 0f
    val next = !_ui.value.gyroEnabled
    _ui.update { it.copy(gyroEnabled = if (gyroBaseYaw == null) true else next) }
    sound.vibratePulse(18)
  }

  fun toggleGyro() {
    val next = !_ui.value.gyroEnabled
    if (next) {
      gyroBaseYaw = null
      gyroBasePitch = null
    } else {
      gyroYaw = 0f
      gyroPitch = 0f
    }
    _ui.update { it.copy(gyroEnabled = next) }
  }

  fun onAimDrag(dxPx: Float, dyPx: Float) {
    val sens = if (_ui.value.ads) 0.0022f else 0.0046f
    yawTouch -= dxPx * sens
    pitchTouch = (pitchTouch - dyPx * sens).coerceIn(-1.05f, 1.05f)
  }

  fun setCameraPermission(granted: Boolean) {
    _ui.update { it.copy(hasCameraPermission = granted, cameraEnabled = granted) }
  }

  fun toggleCameraEnabled() {
    _ui.update { it.copy(cameraEnabled = !it.cameraEnabled) }
  }

  fun updateCameraBlobScore(score: Float) {
    cameraBlobScore = score
  }

  fun setPlayerName(name: String) {
    _ui.update { it.copy(playerName = name.uppercase().take(12)) }
  }

  fun setFaction(f: Faction) {
    _ui.update { it.copy(faction = f) }
  }

  fun setCamo(c: CamoType) {
    _ui.update { it.copy(camo = c) }
    sound.vibratePulse(12)
  }

  fun selectWeapon(w: WeaponId) {
    if (_ui.value.weapon == w) return
    _ui.update {
      it.copy(
        weapon = w,
        ads = false,
        reloading = false,
        reloadProgress = 0f,
        boltCycling = false,
        inspecting = false,
      )
    }
    sound.play("reload2")
    sound.vibratePulse(14)
  }

  fun toggleMute() {
    val next = !_ui.value.muted
    sound.muted = next
    _ui.update { it.copy(muted = next) }
  }

  fun toggleLobbyOverlay(show: Boolean) {
    firingHeld = false
    _ui.update { it.copy(showLobbyOverlay = show, ads = false) }
  }

  fun deploySolo() {
    val cleanName = _ui.value.playerName.ifBlank { "GHOST-01" }
    resetMatchState(GameMode.SOLO, cleanName)
    spawnWave(1)
  }

  fun hostRoom() {
    val code = lan.hostRoom()
    _ui.update { it.copy(roomCode = code, isHost = true) }
    sound.vibratePulse(20)
  }

  fun joinRoom(code: String) {
    val clean = code.trim().uppercase()
    if (clean.length < 3) return
    lan.joinRoom(clean)
    _ui.update { it.copy(roomCode = clean, isHost = false) }
    sound.vibratePulse(20)
  }

  fun deployMultiplayer() {
    val cleanName = _ui.value.playerName.ifBlank { "GHOST-01" }
    resetMatchState(GameMode.MULTIPLAYER, cleanName)
    enemies.clear()
    showAnnouncement("ROOM ${_ui.value.roomCode ?: "P2P"} LIVE")
  }

  private fun resetMatchState(mode: GameMode, name: String) {
    enemies.clear()
    tracers.clear()
    particles.clear()
    shockwaves.clear()
    shells.clear()
    throwables.clear()
    homingDrones.clear()
    airstrikeJets.clear()
    activeC4Id = null
    firingHeld = false
    _ui.update {
      it.copy(
        inGame = true,
        showLobbyOverlay = false,
        mode = mode,
        playerName = name,
        hp = 100,
        alive = true,
        respawnSeconds = 0,
        kills = 0,
        deaths = 0,
        streak = 0,
        wave = 1,
        ads = false,
        sprint = false,
        reloading = false,
        inspecting = false,
        boltCycling = false,
        fragCount = 2,
        flashCount = 2,
        c4Count = 2,
        c4Armed = false,
        cookingFrag = false,
        uavReady = false,
        hkReady = false,
        airstrikeReady = false,
        uavActive = false,
        ammoMap = WeaponId.entries.associateWith { w -> AmmoState(w.magSize, w.reserveMax) },
        killfeed = emptyList(),
      )
    }
  }

  fun setFiring(active: Boolean) {
    firingHeld = active
    if (active) fireOnce()
  }

  fun toggleAds() {
    _ui.update {
      val next = !it.ads
      it.copy(ads = next, sprint = if (next) false else it.sprint, inspecting = false)
    }
    sound.vibratePulse(10)
  }

  fun toggleSprint() {
    _ui.update {
      val next = !it.sprint
      it.copy(sprint = next, ads = if (next) false else it.ads)
    }
  }

  fun triggerInspect() {
    if (_ui.value.reloading) return
    _ui.update { it.copy(inspecting = true, inspectProgress = 0f, ads = false) }
    sound.vibratePulse(10)
  }

  fun startReload() {
    val st = _ui.value
    val w = st.weapon
    if (w.isMelee || st.reloading) return
    val ammo = st.ammoMap[w] ?: return
    if (ammo.current >= w.magSize || ammo.reserve <= 0) return
    reloadTimer = 0f
    reloadStageTriggered = 0
    sound.play("reload0")
    sound.vibratePattern(longArrayOf(0, 18, 45, 18))
    _ui.update { it.copy(reloading = true, reloadProgress = 0f, ads = false, inspecting = false) }
  }

  fun startCookFrag() {
    val st = _ui.value
    if (!st.alive || st.fragCount <= 0 || st.cookingFrag) return
    cookStartNs = System.nanoTime()
    sound.play("pin")
    sound.vibratePulse(20)
    _ui.update { it.copy(cookingFrag = true, cookProgress = 0f) }
  }

  fun releaseFrag() {
    val st = _ui.value
    if (!st.cookingFrag) return
    val cookedSec = (System.nanoTime() - cookStartNs) / 1_000_000_000f
    val remainingFuse = (3.1f - cookedSec).coerceAtLeast(0.18f)
    throwObject(ThrowableType.FRAG, remainingFuse)
    _ui.update { it.copy(cookingFrag = false, cookProgress = 0f, fragCount = max(0, it.fragCount - 1)) }
  }

  fun throwFlashbang() {
    val st = _ui.value
    if (!st.alive || st.flashCount <= 0) return
    sound.play("pin")
    throwObject(ThrowableType.FLASH, 1.35f)
    _ui.update { it.copy(flashCount = max(0, it.flashCount - 1)) }
  }

  fun handleC4Action() {
    val st = _ui.value
    if (!st.alive) return
    val existingId = activeC4Id
    if (existingId != null) {
      val idx = throwables.indexOfFirst { it.id == existingId }
      if (idx >= 0) {
        val pos = throwables[idx].pos
        throwables.removeAt(idx)
        activeC4Id = null
        spawnExplosion(pos, 9.0f, big = true)
        lan.sendBlast("c4", pos)
      } else {
        activeC4Id = null
      }
      _ui.update { it.copy(c4Armed = false) }
    } else if (st.c4Count > 0) {
      val obj = throwObject(ThrowableType.C4, 999f)
      activeC4Id = obj.id
      sound.play("c4beep")
      _ui.update { it.copy(c4Count = max(0, it.c4Count - 1), c4Armed = true) }
    }
  }

  fun activateUav() {
    if (!_ui.value.uavReady) return
    uavExpireNs = System.nanoTime() + 20_000_000_000L
    sound.play("uav")
    showAnnouncement("UAV RADAR ONLINE")
    _ui.update { it.copy(uavReady = false, uavActive = true) }
    lan.sendKillstreak("uav", _ui.value.playerName)
  }

  fun activateHunterKiller() {
    if (!_ui.value.hkReady) return
    sound.play("streak")
    showAnnouncement("HUNTER-KILLER LAUNCHED")
    val dir = forwardDir(_ui.value.yawRad, _ui.value.pitchRad)
    homingDrones.add(HomingDrone(pos = Vec3(0.4f, 0.3f, -1.0f), vel = dir * 10f, life = 8f))
    _ui.update { it.copy(hkReady = false) }
    lan.sendKillstreak("hk", _ui.value.playerName)
  }

  fun activateAirstrike() {
    if (!_ui.value.airstrikeReady) return
    sound.play("jet")
    sound.vibratePattern(longArrayOf(0, 60, 40, 60, 40, 120))
    showAnnouncement("PRECISION AIRSTRIKE INBOUND")
    val fwd = forwardDir(_ui.value.yawRad, 0f)
    val tx = fwd.x * 13f
    val tz = fwd.z * 13f
    for (i in 0..1) {
      airstrikeJets.add(
        AirstrikeJet(
          pos = Vec3(-28f - i * 8f, 8.5f + i * 1.4f, tz - 2f + i * 3.5f),
          speed = 32f,
          targetX = tx,
          targetZ = tz + (if (i == 0) -2.2f else 2.2f),
          bombsLeft = 3,
          dropTimer = 0.42f + i * 0.12f,
        )
      )
    }
    _ui.update { it.copy(airstrikeReady = false) }
    lan.sendKillstreak("air", _ui.value.playerName)
  }

  private fun throwObject(type: ThrowableType, fuse: Float): ThrowableObj {
    val dir = forwardDir(_ui.value.yawRad, (_ui.value.pitchRad + 0.24f).coerceAtMost(1.1f))
    val speed = if (type == ThrowableType.C4) 11.5f else 15.5f
    val obj =
      ThrowableObj(
        id = "th_${System.nanoTime()}",
        type = type,
        pos = Vec3(dir.x * 0.5f, -0.1f, dir.z * 0.5f),
        vel = dir * speed,
        rot = 0f,
        fuse = fuse,
      )
    throwables.add(obj)
    return obj
  }

  private fun fireOnce() {
    val st = _ui.value
    if (!st.inGame || !st.alive || st.reloading || st.boltCycling) return
    val w = st.weapon
    val nowNs = System.nanoTime()
    val minIntervalNs = (60_000_000_000.0 / w.rpm).toLong()
    if (nowNs - lastShotNs < minIntervalNs) return

    val ammo = st.ammoMap[w] ?: return
    if (!w.isMelee && ammo.current <= 0) {
      startReload()
      return
    }

    lastShotNs = nowNs
    sound.playFire(w)
    sound.vibratePulse(
      when (w) {
        WeaponId.AX50 -> 48L
        WeaponId.ORIGIN12 -> 36L
        else -> 18L
      }
    )

    val newAmmo =
      if (w.isMelee) st.ammoMap
      else st.ammoMap.toMutableMap().apply { put(w, ammo.copy(current = ammo.current - 1)) }

    if (!w.isMelee && !w.isPlasma) {
      val right = Vec3(cos(st.yawRad), 0.5f, sin(st.yawRad))
      shells.add(ShellCasing(pos = Vec3(0.24f, -0.16f, -0.45f), vel = right * (1.8f + Random.nextFloat()), rot = 0f, life = 0.85f))
    }

    // Raycast pellets against bots & remote players
    val camDir = forwardDir(st.yawRad + st.recoilPitch * 0.08f, st.pitchRad + st.recoilPitch)
    val muzzleWorld = forwardDir(st.yawRad + 0.16f, st.pitchRad - 0.12f) * 0.85f
    var anyHit = false
    var maxHitType = 0

    for (p in 0 until w.pellets) {
      val sp = w.spread * (if (st.ads) 0.35f else 1f)
      val dir =
        Vec3(
          camDir.x + (Random.nextFloat() - 0.5f) * sp,
          camDir.y + (Random.nextFloat() - 0.5f) * sp,
          camDir.z + (Random.nextFloat() - 0.5f) * sp,
        ).normalized()

      var bestEnemy: EnemyBot? = null
      var bestDist = w.rangeMeters
      var bestHead = false

      for (e in enemies) {
        val targetCenter = Vec3(e.pos.x, e.pos.y + if (e.type == EnemyType.TURRET) 0.65f else 0f, e.pos.z)
        val proj = targetCenter.dot(dir)
        if (proj <= 0f || proj > bestDist) continue
        val closest = dir * proj
        val perp = (closest - targetCenter).length()
        val hitRad = e.radius * (if (w.isMelee) 1.55f else 1.08f)
        if (perp <= hitRad) {
          bestEnemy = e
          bestDist = proj
          bestHead = (closest.y - (e.pos.y + e.headOffsetY * 0.55f)) > 0.12f
        }
      }

      if (bestEnemy != null) {
        val hitPt = dir * bestDist
        if (!w.isMelee) {
          tracers.add(TracerLine(muzzleWorld, hitPt, w.tracerColor, if (w == WeaponId.AX50) 0.22f else 0.09f, if (w == WeaponId.AX50) 0.22f else 0.09f, if (w == WeaponId.AX50) 4.5f else 2.2f))
        }
        val dmg = (w.damage * (if (bestHead) w.headMultiplier else 1f)).toInt()
        val killed = damageEnemy(bestEnemy, dmg, w.shortName, bestHead)
        anyHit = true
        maxHitType = max(maxHitType, if (killed) 3 else if (bestHead) 2 else 1)
      } else if (!w.isMelee) {
        tracers.add(TracerLine(muzzleWorld, dir * w.rangeMeters, w.tracerColor, 0.08f, 0.08f, 1.8f))
      }
    }

    // Hybrid P2P hit check against connected players (gyro relative bearing + camera blob boost)
    if (st.mode == GameMode.MULTIPLAYER) {
      val myYawDeg = Math.toDegrees(st.yawRad.toDouble()).toFloat()
      val myPitchDeg = Math.toDegrees(st.pitchRad.toDouble()).toFloat()
      val list = synchronized(remoteMap) { remoteMap.values.toList() }
      for (rp in list) {
        if (!rp.alive || rp.team == st.faction) continue
        val angDiff = abs(normalizeDeg(rp.bearingDeg - myYawDeg))
        val pitchDiff = abs(rp.pitchDeg - myPitchDeg)
        val window = (if (st.ads) 14f else 18f) + (if (cameraBlobScore > 0.35f) 10f else 0f)
        if (angDiff <= window && pitchDiff <= 28f) {
          val isHead = angDiff < 5.5f && pitchDiff < 10f
          val dmg = (w.damage * (if (isHead) w.headMultiplier else 1f)).toInt()
          lan.sendHit(rp.id, dmg, w.shortName, isHead, st.playerName, st.faction)
          anyHit = true
          maxHitType = max(maxHitType, if (isHead) 2 else 1)
        }
      }
    }

    if (anyHit) triggerHitmarker(maxHitType)

    val nextCur = newAmmo[w]?.current ?: 0
    val triggerBolt = w.isBoltAction && nextCur > 0
    if (triggerBolt) sound.play("bolt")

    _ui.update {
      it.copy(
        ammoMap = newAmmo,
        sprint = false,
        inspecting = false,
        heat = if (w.isPlasma) min(1f, it.heat + 0.09f) else it.heat,
        recoilPitch = it.recoilPitch + w.recoilKick * (if (st.ads) 0.58f else 1f),
        recoilKickZ = min(0.16f, it.recoilKickZ + if (w == WeaponId.ORIGIN12) 0.13f else if (w == WeaponId.AX50) 0.15f else 0.065f),
        screenShake = max(it.screenShake, if (w == WeaponId.AX50) 0.14f else if (w == WeaponId.ORIGIN12) 0.11f else 0.03f),
        boltCycling = triggerBolt,
        boltProgress = 0f,
        ads = if (triggerBolt) false else it.ads,
        meleeProgress = if (w.isMelee) 1f else it.meleeProgress,
      )
    }

    if (!w.isMelee && nextCur == 0 && (newAmmo[w]?.reserve ?: 0) > 0) {
      startReload()
    }
  }

  private fun damageEnemy(e: EnemyBot, dmg: Int, weaponShort: String, isHead: Boolean): Boolean {
    if (e.hp <= 0) return false
    e.hp -= dmg
    val sparkPos = Vec3(e.pos.x, e.pos.y + e.headOffsetY * 0.5f, e.pos.z)
    for (i in 0..5) {
      particles.add(
        Particle3D(
          pos = sparkPos,
          vel = Vec3((Random.nextFloat() - 0.5f) * 5f, Random.nextFloat() * 3.5f, (Random.nextFloat() - 0.5f) * 5f),
          color = if (isHead) Color(0xFFFBBF24) else Color(0xFFFFAA33),
          life = 0.3f,
          maxLife = 0.3f,
          size = 0.09f,
        )
      )
    }
    if (e.hp <= 0) {
      val blastPos = e.pos
      enemies.remove(e)
      onKillScored(e.name, Faction.KORTAC, weaponShort, isHead)
      spawnExplosion(blastPos, 3.2f, big = false)
      if (_ui.value.mode == GameMode.SOLO && enemies.isEmpty()) {
        val nextWave = _ui.value.wave + 1
        _ui.update { it.copy(wave = nextWave) }
        viewModelScope.launch {
          delay(1400)
          if (_ui.value.inGame && _ui.value.mode == GameMode.SOLO && enemies.isEmpty()) {
            spawnWave(nextWave)
          }
        }
      }
      return true
    }
    return false
  }

  private fun onKillScored(victimName: String, victimTeam: Faction, weaponShort: String, isHead: Boolean) {
    val st = _ui.value
    val nextKills = st.kills + 1
    val nextStreak = st.streak + 1
    val entry = KillFeedEntry(kfSeq++, st.playerName, st.faction, weaponShort, victimName, victimTeam, isHead)
    val nextFeed = (listOf(entry) + st.killfeed).take(5)
    var uavR = st.uavReady
    var hkR = st.hkReady
    var airR = st.airstrikeReady
    if (nextStreak == 3) { uavR = true; sound.play("streak"); showAnnouncement("UAV RADAR READY [3]") }
    if (nextStreak == 5) { hkR = true; sound.play("streak"); showAnnouncement("HUNTER-KILLER READY [5]") }
    if (nextStreak == 7) { airR = true; sound.play("streak"); showAnnouncement("PRECISION AIRSTRIKE READY [7]") }
    _ui.update {
      it.copy(
        kills = nextKills,
        streak = nextStreak,
        killfeed = nextFeed,
        uavReady = uavR,
        hkReady = hkR,
        airstrikeReady = airR,
      )
    }
  }

  private fun triggerHitmarker(type: Int) {
    when (type) {
      3 -> sound.play("kill")
      2 -> sound.play("head")
      else -> sound.play("hit")
    }
    hitmarkerClearTimer = 0.14f
    _ui.update { it.copy(hitmarkerType = type) }
  }

  private fun showAnnouncement(text: String) {
    announceClearTimer = 2.3f
    _ui.update { it.copy(announceText = text) }
  }

  private fun spawnWave(wave: Int) {
    enemies.clear()
    val count = min(3 + wave * 2, 11)
    for (i in 0 until count) {
      val isTurret = i % 3 == 1
      val hp = if (isTurret) 110 + wave * 18 else 65 + wave * 12
      val angle = (i.toFloat() / count) * (2f * PI.toFloat()) + (Random.nextFloat() - 0.5f) * 0.4f
      val dist = if (isTurret) 10f + Random.nextFloat() * 7f else 9f + Random.nextFloat() * 9f
      val baseY = if (isTurret) -1.6f else 0.5f + Random.nextFloat() * 3.0f
      enemies.add(
        EnemyBot(
          id = "bot_${botSeq++}",
          name = if (isTurret) "TURRET-${i + 1}" else "DRONE-${i + 1}",
          type = if (isTurret) EnemyType.TURRET else EnemyType.DRONE,
          pos = Vec3(sin(angle) * dist, baseY, -cos(angle) * dist),
          angle = angle,
          dist = dist,
          orbitSpeed = (if (i % 2 == 0) 1f else -1f) * (0.28f + Random.nextFloat() * 0.34f),
          baseY = baseY,
          phase = Random.nextFloat() * 6.28f,
          hp = hp,
          maxHp = hp,
          radius = if (isTurret) 0.9f else 0.95f,
          headOffsetY = if (isTurret) 1.0f else 0.25f,
          fireCooldown = 1.6f + Random.nextFloat() * 2.2f,
        )
      )
    }
    showAnnouncement("WAVE $wave INBOUND")
  }

  private fun spawnExplosion(pos: Vec3, radius: Float, big: Boolean) {
    sound.play(if (big) "explosion_big" else "explosion")
    sound.vibratePattern(if (big) longArrayOf(0, 80, 40, 120) else longArrayOf(0, 60, 30, 60))
    shockwaves.add(Shockwave3D(pos, if (big) Color(0xFFFF7B00) else Color(0xFFFFCC33), 0.55f, 0.55f, radius * 1.35f))
    val count = if (big) 32 else 20
    for (i in 0 until count) {
      val col = when (i % 3) {
        0 -> Color(0xFFFFF3B0)
        1 -> Color(0xFFFF8800)
        else -> Color(0xFFFF2200)
      }
      val dir = Vec3((Random.nextFloat() - 0.5f) * 2f, Random.nextFloat() * 1.7f + 0.3f, (Random.nextFloat() - 0.5f) * 2f).normalized()
      particles.add(
        Particle3D(
          pos = pos,
          vel = dir * (3f + Random.nextFloat() * (if (big) 11f else 7f)),
          color = col,
          life = 0.55f + Random.nextFloat() * 0.4f,
          maxLife = 0.95f,
          size = if (big) 0.26f else 0.17f,
        )
      )
    }
    val snap = enemies.toList()
    for (e in snap) {
      val d = (e.pos - pos).length()
      if (d <= radius) {
        val dmg = ((if (big) 180f else 125f) * (1f - d / (radius * 1.25f))).toInt().coerceAtLeast(25)
        damageEnemy(e, dmg, "BLAST", false)
      }
    }
    val myD = pos.length()
    if (myD < radius * 0.55f && _ui.value.alive && !big) {
      applyDamageToPlayer((28f * (1f - myD / radius)).toInt(), "BLAST", 0f)
    }
    _ui.update { it.copy(screenShake = max(it.screenShake, if (big) 0.42f else 0.26f)) }
  }

  private fun applyDamageToPlayer(dmg: Int, attacker: String, fromAngle: Float) {
    val st = _ui.value
    if (!st.alive || !st.inGame) return
    lastDamageNs = System.nanoTime()
    sound.play("hurt")
    sound.vibratePattern(longArrayOf(0, 45, 25, 45))
    val nextHp = (st.hp - dmg).coerceAtLeast(0)
    if (nextHp <= 0) {
      val entry = KillFeedEntry(kfSeq++, attacker, if (st.faction == Faction.SPECGRU) Faction.KORTAC else Faction.SPECGRU, "FIRE", st.playerName, st.faction, false)
      firingHeld = false
      respawnAccumulator = 0f
      _ui.update {
        it.copy(
          hp = 0,
          alive = false,
          respawnSeconds = 3,
          deaths = it.deaths + 1,
          streak = 0,
          damageAlpha = 0.9f,
          damageDirRad = fromAngle,
          killfeed = (listOf(entry) + it.killfeed).take(5),
        )
      }
    } else {
      _ui.update { it.copy(hp = nextHp, damageAlpha = 0.85f, damageDirRad = fromAngle) }
    }
  }

  private fun startLoop() {
    viewModelScope.launch {
      var prevNs = System.nanoTime()
      while (isActive) {
        delay(16L)
        val nowNs = System.nanoTime()
        val dt = ((nowNs - prevNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
        prevNs = nowNs
        step(dt, nowNs)
      }
    }
  }

  private fun step(dt: Float, nowNs: Long) {
    var st = _ui.value
    val totalYaw = yawTouch + gyroYaw
    val totalPitch = (pitchTouch + gyroPitch + st.recoilPitch).coerceIn(-1.15f, 1.15f)

    if (st.inGame && firingHeld && st.weapon.isAuto) {
      fireOnce()
      st = _ui.value
    }

    // Health auto-regeneration after 4.5s
    var nextHp = st.hp
    if (st.inGame && st.alive && st.hp < st.maxHp && (nowNs - lastDamageNs) > 4_500_000_000L) {
      nextHp = min(st.maxHp, st.hp + (dt * 24f).toInt().coerceAtLeast(1))
    }

    // Respawn countdown
    var alive = st.alive
    var respawnSec = st.respawnSeconds
    var fragC = st.fragCount
    var flashC = st.flashCount
    var c4C = st.c4Count
    if (st.inGame && !alive) {
      respawnAccumulator += dt
      val left = (3 - respawnAccumulator.toInt()).coerceAtLeast(0)
      respawnSec = left
      if (respawnAccumulator >= 3f) {
        alive = true
        nextHp = 100
        respawnSec = 0
        fragC = 2
        flashC = 2
        c4C = 2
      }
    }

    // Reload progress
    var reloading = st.reloading
    var reloadProg = st.reloadProgress
    var ammoMap = st.ammoMap
    if (reloading) {
      reloadTimer += dt
      val dur = st.weapon.reloadSeconds
      reloadProg = (reloadTimer / dur).coerceIn(0f, 1f)
      if (reloadProg >= 0.48f && reloadStageTriggered == 0) { reloadStageTriggered = 1; sound.play("reload1") }
      if (reloadProg >= 0.82f && reloadStageTriggered == 1) { reloadStageTriggered = 2; sound.play("reload2") }
      if (reloadProg >= 1f) {
        reloading = false
        reloadProg = 0f
        val curA = ammoMap[st.weapon]
        if (curA != null) {
          val take = min(st.weapon.magSize - curA.current, curA.reserve)
          ammoMap = ammoMap.toMutableMap().apply { put(st.weapon, AmmoState(curA.current + take, curA.reserve - take)) }
        }
      }
    }

    // Bolt cycling (AX-50)
    var boltCycling = st.boltCycling
    var boltProg = st.boltProgress
    if (boltCycling) {
      boltProg += dt * 1.65f
      if (boltProg >= 1f) { boltCycling = false; boltProg = 0f }
    }

    // Inspect animation
    var inspecting = st.inspecting
    var inspectProg = st.inspectProgress
    if (inspecting) {
      inspectProg += dt / 2.6f
      if (inspectProg >= 1f) { inspecting = false; inspectProg = 0f }
    }

    val meleeProg = max(0f, st.meleeProgress - dt * 3.4f)
    val heat = max(0f, st.heat - dt * 0.16f)
    val recoilPitch = lerp(st.recoilPitch, 0f, min(1f, dt * 11f))
    val recoilKickZ = lerp(st.recoilKickZ, 0f, min(1f, dt * 14f))
    val shake = max(0f, st.screenShake - dt * 1.1f)
    val flashAlpha = max(0f, st.flashAlpha - dt * 0.36f)
    val damageAlpha = max(0f, st.damageAlpha - dt * 1.6f)
    val uavActive = nowNs < uavExpireNs
    val radarAngle = (st.radarAngleRad + dt * (if (uavActive) 3.2f else 1.7f)) % (2f * PI.toFloat())

    if (hitmarkerClearTimer > 0f) hitmarkerClearTimer -= dt
    if (announceClearTimer > 0f) announceClearTimer -= dt

    // Frag cooking timeout
    var cookingFrag = st.cookingFrag
    var cookProg = st.cookProgress
    if (cookingFrag) {
      val cooked = (nowNs - cookStartNs) / 1_000_000_000f
      cookProg = (cooked / 3.1f).coerceIn(0f, 1f)
      if (cooked >= 3.1f) {
        cookingFrag = false
        cookProg = 0f
        fragC = max(0, fragC - 1)
        val fwd = forwardDir(totalYaw, totalPitch)
        spawnExplosion(fwd * 1.2f, 5f, big = false)
      }
    }

    // Update projectiles & particles
    stepWorldEntities(dt, st.inGame, alive, totalYaw)

    // Build projected HUD target markers & center reticle lock check
    val markers = mutableListOf<HudMarker>()
    var lockedFound = false
    var lockedDist = 0f
    val fwd = forwardDir(totalYaw, totalPitch)
    val fovHalf = 0.58f / (if (st.ads) st.weapon.adsZoom else 1f)

    for (e in enemies) {
      val targetPt = Vec3(e.pos.x, e.pos.y + e.headOffsetY, e.pos.z)
      val camRel = worldToCamera(targetPt, totalYaw, totalPitch)
      if (camRel.z > 0.4f) {
        val sx = 0.5f + (camRel.x / (camRel.z * fovHalf * 1.15f)) * 0.5f
        val sy = 0.5f - (camRel.y / (camRel.z * fovHalf * 0.72f)) * 0.5f
        val dist = e.pos.length()
        val isLocked = abs(sx - 0.5f) < 0.08f && abs(sy - 0.5f) < 0.11f
        if (isLocked) { lockedFound = true; lockedDist = dist }
        if (sx in -0.1f..1.1f && sy in -0.1f..1.1f) {
          markers.add(HudMarker(e.id, e.name, sx, sy, e.hp.toFloat() / e.maxHp, false, isLocked, dist))
        }
      }
    }

    val remotes = synchronized(remoteMap) { remoteMap.values.toList() }
    val myYawDeg = Math.toDegrees(totalYaw.toDouble()).toFloat()
    val myPitchDeg = Math.toDegrees(totalPitch.toDouble()).toFloat()
    for (rp in remotes) {
      if (!rp.alive) continue
      val relDeg = normalizeDeg(rp.bearingDeg - myYawDeg)
      if (abs(relDeg) < 62f) {
        val sx = 0.5f + (relDeg / 62f) * 0.48f
        val sy = 0.5f - ((rp.pitchDeg - myPitchDeg) / 45f) * 0.35f
        val isAlly = rp.team == st.faction
        val isLocked = !isAlly && abs(relDeg) < 12f
        if (isLocked) { lockedFound = true; lockedDist = 7.5f }
        markers.add(HudMarker(rp.id, rp.name, sx, sy, rp.hp / 100f, isAlly, isLocked, 7.5f))
      }
    }

    // Multiplayer pose broadcast ~10Hz
    if (st.inGame && st.mode == GameMode.MULTIPLAYER) {
      poseBroadcastTimer += dt
      if (poseBroadcastTimer >= 0.10f) {
        poseBroadcastTimer = 0f
        lan.broadcastPose(st.playerName, st.faction, nextHp, alive, myYawDeg, myPitchDeg, st.weapon, st.isHost)
      }
    }

    _ui.update {
      it.copy(
        hp = nextHp,
        alive = alive,
        respawnSeconds = respawnSec,
        fragCount = fragC,
        flashCount = flashC,
        c4Count = c4C,
        ammoMap = ammoMap,
        reloading = reloading,
        reloadProgress = reloadProg,
        boltCycling = boltCycling,
        boltProgress = boltProg,
        inspecting = inspecting,
        inspectProgress = inspectProg,
        meleeProgress = meleeProg,
        heat = heat,
        recoilPitch = recoilPitch,
        recoilKickZ = recoilKickZ,
        screenShake = shake,
        flashAlpha = flashAlpha,
        damageAlpha = damageAlpha,
        uavActive = uavActive,
        radarAngleRad = radarAngle,
        cookingFrag = cookingFrag,
        cookProgress = cookProg,
        hitmarkerType = if (hitmarkerClearTimer > 0f) it.hitmarkerType else 0,
        announceText = if (announceClearTimer > 0f) it.announceText else null,
        lockedTarget = lockedFound || cameraBlobScore > 0.52f,
        lockedRangeMeters = if (lockedFound) lockedDist else it.lockedRangeMeters,
        cameraBlobScore = cameraBlobScore,
        yawRad = totalYaw,
        pitchRad = totalPitch,
        remotePlayers = remotes,
        markers = markers,
      )
    }
  }

  private fun stepWorldEntities(dt: Float, inGame: Boolean, alive: Boolean, totalYaw: Float) {
    // Bots move & shoot
    val timeSec = System.nanoTime() / 1_000_000_000f
    for (e in enemies) {
      if (e.type == EnemyType.DRONE) {
        e.angle += e.orbitSpeed * dt
        e.rotorSpin += dt * 26f
      }
      val bob = if (e.type == EnemyType.DRONE) sin(timeSec * 2.5f + e.phase) * 0.45f else 0f
      e.pos = Vec3(sin(e.angle) * e.dist, e.baseY + bob, -cos(e.angle) * e.dist)
      if (inGame && alive) {
        e.fireCooldown -= dt
        if (e.fireCooldown <= 0f) {
          e.fireCooldown = (if (e.type == EnemyType.TURRET) 2.5f else 3.0f) + Random.nextFloat() * 1.4f
          val origin = Vec3(e.pos.x, e.pos.y + e.headOffsetY * 0.5f, e.pos.z)
          tracers.add(TracerLine(origin, Vec3((Random.nextFloat() - 0.5f) * 0.8f, -0.3f, (Random.nextFloat() - 0.5f) * 0.8f), Color(0xFFFF2A38), 0.14f, 0.14f, 2.5f))
          val angleDiff = atan2(e.pos.x, -e.pos.z) + totalYaw
          if (Random.nextFloat() < 0.62f) {
            applyDamageToPlayer(if (e.type == EnemyType.TURRET) 11 else 7, e.name, angleDiff)
          }
        }
      }
    }

    // Shells
    for (i in shells.indices.reversed()) {
      val s = shells[i]
      s.life -= dt
      s.vel = Vec3(s.vel.x, s.vel.y - 9.5f * dt, s.vel.z)
      s.pos = s.pos + s.vel * dt
      s.rot += 14f * dt
      if (s.life <= 0f) shells.removeAt(i)
    }

    // Tracers
    for (i in tracers.indices.reversed()) {
      tracers[i].life -= dt
      if (tracers[i].life <= 0f) tracers.removeAt(i)
    }

    // Shockwaves
    for (i in shockwaves.indices.reversed()) {
      shockwaves[i].life -= dt
      if (shockwaves[i].life <= 0f) shockwaves.removeAt(i)
    }

    // Particles
    for (i in particles.indices.reversed()) {
      val p = particles[i]
      p.life -= dt
      p.vel = Vec3(p.vel.x, p.vel.y - p.gravity * dt, p.vel.z)
      p.pos = p.pos + p.vel * dt
      if (p.life <= 0f) particles.removeAt(i)
    }

    // Throwables with floor bounce physics
    for (i in throwables.indices.reversed()) {
      val th = throwables[i]
      th.fuse -= dt
      if (!th.landed) {
        th.vel = Vec3(th.vel.x, th.vel.y - 16f * dt, th.vel.z)
        th.pos = th.pos + th.vel * dt
        th.rot += 6f * dt
        if (th.pos.y <= -1.45f) {
          th.pos = Vec3(th.pos.x, -1.45f, th.pos.z)
          if (th.type == ThrowableType.C4) {
            th.landed = true
            th.vel = Vec3()
          } else {
            th.vel = Vec3(th.vel.x * 0.65f, -th.vel.y * 0.45f, th.vel.z * 0.65f)
            if (abs(th.vel.y) > 0.8f) sound.play("bounce")
          }
        }
      }
      if (th.type == ThrowableType.C4) {
        val prevBeat = (th.beepTimer * 2f).toInt()
        th.beepTimer += dt
        if ((th.beepTimer * 2f).toInt() > prevBeat) sound.play("c4beep")
      }
      if (th.fuse <= 0f && th.type != ThrowableType.C4) {
        val pos = th.pos
        throwables.removeAt(i)
        if (th.type == ThrowableType.FLASH) {
          sound.play("flashbang")
          sound.vibratePattern(longArrayOf(0, 110, 50, 80))
          _ui.update { it.copy(flashAlpha = 1f) }
          lan.sendBlast("flash", pos)
        } else {
          spawnExplosion(pos, 7f, big = false)
          lan.sendBlast("frag", pos)
        }
      }
    }

    // Hunter-Killer Drones
    for (i in homingDrones.indices.reversed()) {
      val hk = homingDrones[i]
      hk.life -= dt
      val target = enemies.firstOrNull()
      if (target != null) {
        val dir = (target.pos - hk.pos).normalized()
        val desired = dir * 19f
        hk.vel = Vec3(lerp(hk.vel.x, desired.x, min(1f, dt * 6f)), lerp(hk.vel.y, desired.y, min(1f, dt * 6f)), lerp(hk.vel.z, desired.z, min(1f, dt * 6f)))
        if ((target.pos - hk.pos).length() < 1.35f) {
          spawnExplosion(hk.pos, 6.8f, big = true)
          homingDrones.removeAt(i)
          continue
        }
      }
      hk.pos = hk.pos + hk.vel * dt
      if (hk.life <= 0f) {
        spawnExplosion(hk.pos, 5f, big = false)
        homingDrones.removeAt(i)
      }
    }

    // Airstrike Fighter Jets
    for (i in airstrikeJets.indices.reversed()) {
      val jet = airstrikeJets[i]
      jet.pos = Vec3(jet.pos.x + jet.speed * dt, jet.pos.y, jet.pos.z)
      if (jet.bombsLeft > 0 && jet.pos.x > jet.targetX - 7f) {
        jet.dropTimer -= dt
        if (jet.dropTimer <= 0f) {
          jet.dropTimer = 0.24f
          jet.bombsLeft--
          val bx = jet.pos.x + (Random.nextFloat() - 0.5f) * 3f
          val bz = jet.targetZ + (Random.nextFloat() - 0.5f) * 4f
          spawnExplosion(Vec3(bx, -1.4f, bz), 8.5f, big = true)
        }
      }
      if (jet.pos.x > 40f) airstrikeJets.removeAt(i)
    }
  }

  override fun onCleared() {
    super.onCleared()
    sensorManager?.unregisterListener(this)
    lan.release()
    sound.release()
  }

  companion object {
    fun forwardDir(yaw: Float, pitch: Float): Vec3 {
      val cp = cos(pitch)
      return Vec3(-sin(yaw) * cp, sin(pitch), -cos(yaw) * cp).normalized()
    }

    fun worldToCamera(world: Vec3, yaw: Float, pitch: Float): Vec3 {
      // Inverse camera YXZ rotation: rotate Y by -yaw, then X by -pitch
      val cy = cos(-yaw); val sy = sin(-yaw)
      val x1 = world.x * cy + world.z * sy
      val z1 = -world.x * sy + world.z * cy
      val cp = cos(-pitch); val sp = sin(-pitch)
      val y2 = world.y * cp - z1 * sp
      val z2 = world.y * sp + z1 * cp
      // Camera looks toward -Z, so depth = -z2
      return Vec3(x1, y2, -z2)
    }

    fun normalizeRad(a: Float): Float {
      var x = a % (2f * PI.toFloat())
      if (x > PI.toFloat()) x -= 2f * PI.toFloat()
      if (x < -PI.toFloat()) x += 2f * PI.toFloat()
      return x
    }

    fun normalizeDeg(d: Float): Float {
      var x = d % 360f
      if (x > 180f) x -= 360f
      if (x < -180f) x += 360f
      return x
    }

    fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
  }
}

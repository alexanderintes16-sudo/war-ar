package com.example.game

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

enum class WeaponId(
  val title: String,
  val shortName: String,
  val damage: Int,
  val headMultiplier: Float,
  val rpm: Int,
  val isAuto: Boolean,
  val magSize: Int,
  val reserveMax: Int,
  val reloadSeconds: Float,
  val recoilKick: Float,
  val spread: Float,
  val adsZoom: Float,
  val pellets: Int,
  val rangeMeters: Float,
  val tracerColor: Color,
  val isBoltAction: Boolean = false,
  val isPlasma: Boolean = false,
  val isMelee: Boolean = false,
) {
  M4A1(
    title = "M4A1 TACTICAL",
    shortName = "M4A1",
    damage = 28,
    headMultiplier = 1.8f,
    rpm = 680,
    isAuto = true,
    magSize = 30,
    reserveMax = 150,
    reloadSeconds = 1.65f,
    recoilKick = 0.042f,
    spread = 0.012f,
    adsZoom = 1.32f,
    pellets = 1,
    rangeMeters = 65f,
    tracerColor = Color(0xFF22FF88),
  ),
  AX50(
    title = "AX-50 HEAVY",
    shortName = "AX-50",
    damage = 110,
    headMultiplier = 2.0f,
    rpm = 48,
    isAuto = false,
    magSize = 5,
    reserveMax = 30,
    reloadSeconds = 2.25f,
    recoilKick = 0.145f,
    spread = 0.002f,
    adsZoom = 3.0f,
    pellets = 1,
    rangeMeters = 120f,
    tracerColor = Color(0xFFFFD166),
    isBoltAction = true,
  ),
  VOLT9(
    title = "VOLT-9 PLASMA",
    shortName = "VOLT-9",
    damage = 24,
    headMultiplier = 1.7f,
    rpm = 840,
    isAuto = true,
    magSize = 36,
    reserveMax = 180,
    reloadSeconds = 1.45f,
    recoilKick = 0.028f,
    spread = 0.017f,
    adsZoom = 1.26f,
    pellets = 1,
    rangeMeters = 50f,
    tracerColor = Color(0xFF00F0FF),
    isPlasma = true,
  ),
  ORIGIN12(
    title = "ORIGIN-12 AUTO",
    shortName = "ORIG-12",
    damage = 19,
    headMultiplier = 1.45f,
    rpm = 230,
    isAuto = true,
    magSize = 10,
    reserveMax = 50,
    reloadSeconds = 2.05f,
    recoilKick = 0.125f,
    spread = 0.068f,
    adsZoom = 1.18f,
    pellets = 8,
    rangeMeters = 28f,
    tracerColor = Color(0xFFFF9F1C),
  ),
  KARAMBIT(
    title = "KARAMBIT BLADE",
    shortName = "BLADE",
    damage = 100,
    headMultiplier = 1.5f,
    rpm = 140,
    isAuto = false,
    magSize = 1,
    reserveMax = 1,
    reloadSeconds = 0.1f,
    recoilKick = 0f,
    spread = 0f,
    adsZoom = 1.05f,
    pellets = 1,
    rangeMeters = 5.5f,
    tracerColor = Color(0xFF38BDF8),
    isMelee = true,
  ),
}

enum class CamoType(val label: String, val primary: Color, val accent: Color) {
  MATTE("Matte Black", Color(0xFF1D242E), Color(0xFF384454)),
  GOLD("Gold Plated", Color(0xFFE5B43B), Color(0xFFFFEA8A)),
  DAMASCUS("Damascus Neon", Color(0xFF0D2D52), Color(0xFF22D3EE)),
  CRIMSON("Crimson Tiger", Color(0xFF7D1119), Color(0xFFFF3342)),
}

enum class Faction(val label: String, val color: Color) {
  SPECGRU("SPECGRU (BLUE)", Color(0xFF2E9BFF)),
  KORTAC("KORTAC (RED)", Color(0xFFFF3B47)),
}

enum class GameMode { SOLO, MULTIPLAYER }

enum class EnemyType { DRONE, TURRET }

enum class ThrowableType { FRAG, FLASH, C4 }

data class Vec3(var x: Float = 0f, var y: Float = 0f, var z: Float = 0f) {
  operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
  operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
  operator fun times(s: Float) = Vec3(x * s, y * s, z * s)
  fun dot(o: Vec3) = x * o.x + y * o.y + z * o.z
  fun length() = sqrt(x * x + y * y + z * z)
  fun normalized(): Vec3 {
    val l = length()
    return if (l > 1e-5f) Vec3(x / l, y / l, z / l) else Vec3(0f, 0f, -1f)
  }
  fun cross(o: Vec3) = Vec3(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)
}

fun rotateEuler(v: Vec3, rx: Float, ry: Float, rz: Float): Vec3 {
  // Z then X then Y
  var x = v.x
  var y = v.y
  var z = v.z
  if (rz != 0f) {
    val cz = cos(rz); val sz = sin(rz)
    val nx = x * cz - y * sz
    val ny = x * sz + y * cz
    x = nx; y = ny
  }
  if (rx != 0f) {
    val cx = cos(rx); val sx = sin(rx)
    val ny = y * cx - z * sx
    val nz = y * sx + z * cx
    y = ny; z = nz
  }
  if (ry != 0f) {
    val cy = cos(ry); val sy = sin(ry)
    val nx = x * cy + z * sy
    val nz = -x * sy + z * cy
    x = nx; z = nz
  }
  return Vec3(x, y, z)
}

data class AmmoState(val current: Int, val reserve: Int)

data class EnemyBot(
  val id: String,
  val name: String,
  val type: EnemyType,
  var pos: Vec3,
  var angle: Float,
  val dist: Float,
  val orbitSpeed: Float,
  val baseY: Float,
  val phase: Float,
  var hp: Int,
  val maxHp: Int,
  val radius: Float,
  val headOffsetY: Float,
  var fireCooldown: Float,
  var rotorSpin: Float = 0f,
)

data class TracerLine(
  val from: Vec3,
  val to: Vec3,
  val color: Color,
  var life: Float,
  val maxLife: Float,
  val thickness: Float,
)

data class Particle3D(
  var pos: Vec3,
  var vel: Vec3,
  val color: Color,
  var life: Float,
  val maxLife: Float,
  val size: Float,
  val gravity: Float = 9.8f,
)

data class Shockwave3D(
  val pos: Vec3,
  val color: Color,
  var life: Float,
  val maxLife: Float,
  val maxRadius: Float,
)

data class ShellCasing(
  var pos: Vec3,
  var vel: Vec3,
  var rot: Float,
  var life: Float,
)

data class ThrowableObj(
  val id: String,
  val type: ThrowableType,
  var pos: Vec3,
  var vel: Vec3,
  var rot: Float,
  var fuse: Float,
  var landed: Boolean = false,
  var beepTimer: Float = 0f,
)

data class HomingDrone(
  var pos: Vec3,
  var vel: Vec3,
  var life: Float,
)

data class AirstrikeJet(
  var pos: Vec3,
  val speed: Float,
  val targetX: Float,
  val targetZ: Float,
  var bombsLeft: Int,
  var dropTimer: Float,
)

@Immutable
data class KillFeedEntry(
  val id: Long,
  val killer: String,
  val killerTeam: Faction,
  val weapon: String,
  val victim: String,
  val victimTeam: Faction,
  val headshot: Boolean,
)

@Immutable
data class RemotePlayer(
  val id: String,
  val name: String,
  val team: Faction,
  val hp: Int,
  val alive: Boolean,
  val bearingDeg: Float,
  val pitchDeg: Float,
  val weapon: WeaponId,
)

@Immutable
data class HudMarker(
  val id: String,
  val label: String,
  val screenXNorm: Float,
  val screenYNorm: Float,
  val hpFraction: Float,
  val isAlly: Boolean,
  val isLocked: Boolean,
  val distanceMeters: Float,
)

@Immutable
data class GameUiState(
  val inGame: Boolean = false,
  val showLobbyOverlay: Boolean = true,
  val mode: GameMode = GameMode.SOLO,
  val playerName: String = "GHOST-01",
  val faction: Faction = Faction.SPECGRU,
  val camo: CamoType = CamoType.MATTE,
  val weapon: WeaponId = WeaponId.M4A1,
  val ammoMap: Map<WeaponId, AmmoState> = WeaponId.entries.associateWith { AmmoState(it.magSize, it.reserveMax) },
  val hp: Int = 100,
  val maxHp: Int = 100,
  val alive: Boolean = true,
  val respawnSeconds: Int = 0,
  val kills: Int = 0,
  val deaths: Int = 0,
  val streak: Int = 0,
  val wave: Int = 1,
  val ads: Boolean = false,
  val sprint: Boolean = false,
  val reloading: Boolean = false,
  val reloadProgress: Float = 0f,
  val inspecting: Boolean = false,
  val inspectProgress: Float = 0f,
  val boltCycling: Boolean = false,
  val boltProgress: Float = 0f,
  val meleeProgress: Float = 0f,
  val heat: Float = 0f,
  val recoilPitch: Float = 0f,
  val recoilKickZ: Float = 0f,
  val screenShake: Float = 0f,
  val flashAlpha: Float = 0f,
  val damageAlpha: Float = 0f,
  val damageDirRad: Float = 0f,
  val hitmarkerType: Int = 0, // 0=none, 1=hit, 2=head, 3=kill
  val fragCount: Int = 2,
  val flashCount: Int = 2,
  val c4Count: Int = 2,
  val c4Armed: Boolean = false,
  val cookingFrag: Boolean = false,
  val cookProgress: Float = 0f,
  val uavReady: Boolean = false,
  val hkReady: Boolean = false,
  val airstrikeReady: Boolean = false,
  val uavActive: Boolean = false,
  val announceText: String? = null,
  val lockedTarget: Boolean = false,
  val lockedRangeMeters: Float = 0f,
  val cameraBlobScore: Float = 0f,
  val cameraEnabled: Boolean = false,
  val hasCameraPermission: Boolean = false,
  val gyroEnabled: Boolean = true,
  val muted: Boolean = false,
  val yawRad: Float = 0f,
  val pitchRad: Float = 0f,
  val radarAngleRad: Float = 0f,
  val roomCode: String? = null,
  val isHost: Boolean = false,
  val mpStatus: String = "OFFLINE",
  val discoveredRooms: List<String> = emptyList(),
  val remotePlayers: List<RemotePlayer> = emptyList(),
  val killfeed: List<KillFeedEntry> = emptyList(),
  val markers: List<HudMarker> = emptyList(),
)

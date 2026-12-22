package com.example.game

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.random.Random

/**
 * Serverless LAN / Hotspot P2P multiplayer via UDP broadcast + Room Code matching.
 * Allows friends on the same Wi-Fi or mobile hotspot to host and join with a WAR-XXX code
 * with zero external backend dependencies.
 */
class LanMultiplayerManager(
  private val onRemotePose: (RemotePlayer) -> Unit,
  private val onHitReceived: (damage: Int, weapon: String, headshot: Boolean, fromName: String, fromTeam: Faction) -> Unit,
  private val onKilledAck: (victimName: String, victimTeam: Faction, weapon: String, headshot: Boolean) -> Unit,
  private val onBlastEvent: (kind: String, x: Float, y: Float, z: Float) -> Unit,
  private val onKillstreakEvent: (kind: String, fromName: String) -> Unit,
  private val onRoomsUpdated: (List<String>) -> Unit,
  private val onStatusChanged: (String) -> Unit,
) {

  val localId: String = UUID.randomUUID().toString().take(8)
  private val port = 45888
  private val running = AtomicBoolean(false)
  private val executor = Executors.newCachedThreadPool()
  private var recvSocket: DatagramSocket? = null
  private var activeRoomCode: String? = null
  private val discovered = ConcurrentHashMap<String, Long>()

  fun startListening() {
    if (running.getAndSet(true)) return
    executor.execute {
      try {
        val sock = DatagramSocket(port).apply {
          broadcast = true
          soTimeout = 1000
          reuseAddress = true
        }
        recvSocket = sock
        val buf = ByteArray(1024)
        while (running.get()) {
          try {
            val pkt = DatagramPacket(buf, buf.size)
            sock.receive(pkt)
            val msg = String(pkt.data, 0, pkt.length, Charsets.UTF_8)
            handlePacket(msg)
          } catch (_: java.net.SocketTimeoutException) {
            pruneDiscovered()
          }
        }
      } catch (_: Throwable) {
        onStatusChanged("LAN BUSY")
      }
    }
  }

  fun hostRoom(): String {
    startListening()
    val code = "WAR-${Random.nextInt(100, 999)}"
    activeRoomCode = code
    onStatusChanged("HOSTING $code")
    return code
  }

  fun joinRoom(code: String) {
    startListening()
    val clean = code.trim().uppercase()
    activeRoomCode = clean
    onStatusChanged("LINKED $clean")
  }

  fun leaveRoom() {
    activeRoomCode = null
    onStatusChanged("OFFLINE")
  }

  fun broadcastPose(
    name: String,
    team: Faction,
    hp: Int,
    alive: Boolean,
    bearingDeg: Float,
    pitchDeg: Float,
    weapon: WeaponId,
    isHost: Boolean,
  ) {
    val room = activeRoomCode ?: return
    val hostFlag = if (isHost) "1" else "0"
    sendRaw("POSE|$room|$localId|$name|${team.name}|$hp|${if (alive) 1 else 0}|$bearingDeg|$pitchDeg|${weapon.name}|$hostFlag")
  }

  fun sendHit(targetId: String, damage: Int, weaponShort: String, headshot: Boolean, fromName: String, fromTeam: Faction) {
    val room = activeRoomCode ?: return
    sendRaw("HIT|$room|$targetId|$damage|$weaponShort|${if (headshot) 1 else 0}|$fromName|${fromTeam.name}")
  }

  fun sendKilledAck(victimName: String, victimTeam: Faction, weaponShort: String, headshot: Boolean) {
    val room = activeRoomCode ?: return
    sendRaw("KILL|$room|$localId|$victimName|${victimTeam.name}|$weaponShort|${if (headshot) 1 else 0}")
  }

  fun sendBlast(kind: String, pos: Vec3) {
    val room = activeRoomCode ?: return
    sendRaw("BLAST|$room|$localId|$kind|${pos.x}|${pos.y}|${pos.z}")
  }

  fun sendKillstreak(kind: String, fromName: String) {
    val room = activeRoomCode ?: return
    sendRaw("KS|$room|$localId|$kind|$fromName")
  }

  private fun sendRaw(payload: String) {
    executor.execute {
      try {
        val bytes = payload.toByteArray(Charsets.UTF_8)
        val sock = DatagramSocket().apply { broadcast = true }
        val addr = InetAddress.getByName("255.255.255.255")
        sock.send(DatagramPacket(bytes, bytes.size, addr, port))
        sock.close()
      } catch (_: Throwable) {}
    }
  }

  private fun handlePacket(raw: String) {
    val parts = raw.split('|')
    if (parts.size < 3) return
    val type = parts[0]
    val room = parts[1]

    if (type == "POSE" && parts.size >= 11) {
      val senderId = parts[2]
      if (senderId == localId) return
      if (parts[10] == "1") {
        discovered[room] = System.currentTimeMillis()
        onRoomsUpdated(discovered.keys.sorted())
      }
      if (room != activeRoomCode) return
      val name = parts[3]
      val team = runCatching { Faction.valueOf(parts[4]) }.getOrDefault(Faction.KORTAC)
      val hp = parts[5].toIntOrNull() ?: 100
      val alive = parts[6] == "1"
      val bearing = parts[7].toFloatOrNull() ?: 0f
      val pitch = parts[8].toFloatOrNull() ?: 0f
      val wpn = runCatching { WeaponId.valueOf(parts[9]) }.getOrDefault(WeaponId.M4A1)
      onRemotePose(RemotePlayer(senderId, name, team, hp, alive, bearing, pitch, wpn))
    } else if (room == activeRoomCode) {
      when (type) {
        "HIT" -> if (parts.size >= 8 && parts[2] == localId) {
          val dmg = parts[3].toIntOrNull() ?: 20
          val wpn = parts[4]
          val head = parts[5] == "1"
          val fromName = parts[6]
          val fromTeam = runCatching { Faction.valueOf(parts[7]) }.getOrDefault(Faction.KORTAC)
          onHitReceived(dmg, wpn, head, fromName, fromTeam)
        }
        "KILL" -> if (parts.size >= 7 && parts[2] != localId) {
          val victim = parts[3]
          val vTeam = runCatching { Faction.valueOf(parts[4]) }.getOrDefault(Faction.KORTAC)
          val wpn = parts[5]
          val head = parts[6] == "1"
          onKilledAck(victim, vTeam, wpn, head)
        }
        "BLAST" -> if (parts.size >= 7 && parts[2] != localId) {
          val kind = parts[3]
          val x = parts[4].toFloatOrNull() ?: 0f
          val y = parts[5].toFloatOrNull() ?: -1f
          val z = parts[6].toFloatOrNull() ?: -8f
          onBlastEvent(kind, x, y, z)
        }
        "KS" -> if (parts.size >= 5 && parts[2] != localId) {
          onKillstreakEvent(parts[3], parts[4])
        }
      }
    }
  }

  private fun pruneDiscovered() {
    val now = System.currentTimeMillis()
    var changed = false
    val it = discovered.entries.iterator()
    while (it.hasNext()) {
      if (now - it.next().value > 6000L) {
        it.remove()
        changed = true
      }
    }
    if (changed) onRoomsUpdated(discovered.keys.sorted())
  }

  fun release() {
    running.set(false)
    try { recvSocket?.close() } catch (_: Throwable) {}
    executor.shutdownNow()
  }
}

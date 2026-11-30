package com.mp3tify.remote

import android.content.Context
import android.util.Log
import com.google.gson.Gson
import com.mp3tify.data.model.Song
import com.mp3tify.playback.PlaybackController
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

data class PcRemoteState(
    val connected: Boolean = false,
    val active: Boolean = false,
    val pcName: String = "",
    val host: String = "",
    val port: Int = 45456,
    val code: String = "",
    val volume: Float = 1f,
    val pcSongs: List<Song> = emptyList(),
    val connecting: Boolean = false,
    val error: String? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val isShuffle: Boolean = false,
    val repeatOne: Boolean = false,
    val currentSong: Song? = null,
    val queueCount: Int = 0,
    val currentIndex: Int = -1
)

object PcRemoteClient {
    private const val TAG = "PcRemoteClient"
    private const val DEFAULT_PORT = 45456
    private const val DISCOVERY_PORT = 45457

    private val gson = Gson()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(PcRemoteState())
    val state: StateFlow<PcRemoteState> = _state.asStateFlow()

    private var pollJob: Job? = null
    @Volatile private var lastVolumeSentMs = 0L

    fun isRoutingActive(): Boolean {
        val s = _state.value
        return s.connected && s.active
    }

    fun attachFromPc(host: String, port: Int, remoteCode: String, pcName: String) {
        scope.launch {
            try {
                _state.value = _state.value.copy(
                    connected = true,
                    active = true,
                    host = host,
                    port = port,
                    code = remoteCode,
                    pcName = pcName.ifBlank { "Wave PC" },
                    error = null
                )
                PlaybackController.pauseLocalOnly()
                fetchPcSongs()
                startPolling()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to attach from PC", e)
            }
        }
    }

    fun detachFromPc() {
        stopPolling()
        _state.value = PcRemoteState()
    }

    fun setActive(active: Boolean) {
        if (!_state.value.connected) {
            _state.value = _state.value.copy(active = false)
            return
        }
        _state.value = _state.value.copy(active = active)
        if (active) {
            PlaybackController.pauseLocalOnly()
            fetchPcSongs()
            startPolling()
        } else {
            stopPolling()
        }
    }

    fun connectWithCode(context: Context, rawCode: String, manualHost: String?) {
        scope.launch {
            _state.value = _state.value.copy(connecting = true, error = null)
            try {
                val code = rawCode.trim().filter { it.isDigit() }
                if (code.length != 6) {
                    _state.value = _state.value.copy(connecting = false, error = "Ingresa el código de 6 dígitos de Wave PC")
                    return@launch
                }
                var targetHost = manualHost?.trim()?.takeIf { it.isNotBlank() }
                var targetPort = DEFAULT_PORT
                if (targetHost == null) {
                    val udpRes = discoverViaUdp(code)
                    if (udpRes != null) {
                        targetHost = udpRes.first
                        targetPort = udpRes.second
                    }
                }
                if (targetHost.isNullOrBlank()) {
                    _state.value = _state.value.copy(connecting = false, error = "No se encontró Wave PC en la red Wi-Fi.")
                    return@launch
                }
                _state.value = _state.value.copy(
                    connected = true,
                    active = true,
                    host = targetHost,
                    port = targetPort,
                    code = code,
                    pcName = "Wave PC",
                    connecting = false,
                    error = null
                )
                fetchPcSongs()
                startPolling()
            } catch (e: Exception) {
                _state.value = _state.value.copy(connecting = false, error = e.message ?: "Error al conectar")
            }
        }
    }

    private suspend fun discoverViaUdp(code: String): Pair<String, Int>? {
        return try {
            val socket = DatagramSocket().apply { broadcast = true; soTimeout = 1500 }
            val payload = "WAVE_PC_DISCOVER_V1|$code".toByteArray(Charsets.UTF_8)
            val bcast = InetAddress.getByName("255.255.255.255")
            socket.send(DatagramPacket(payload, payload.size, bcast, DISCOVERY_PORT))
            val buf = ByteArray(1024)
            val packet = DatagramPacket(buf, buf.size)
            socket.receive(packet)
            val resp = String(packet.data, 0, packet.length, Charsets.UTF_8).trim()
            socket.close()
            if (resp.startsWith("WAVE_PC_HERE_V1|")) {
                val parts = resp.split('|')
                val port = parts.getOrNull(1)?.toIntOrNull() ?: DEFAULT_PORT
                Pair(packet.address.hostAddress ?: "", port)
            } else null
        } catch (_: Exception) { null }
    }

    private fun fetchPcSongs() {
        val s = _state.value
        if (!s.connected || s.host.isBlank()) return
        scope.launch {
            try {
                val url = URL("http://${s.host}:${s.port}/remote/songs?code=${s.code}")
                val conn = (url.openConnection() as HttpURLConnection).apply { connectTimeout = 5000; readTimeout = 5000 }
                if (conn.responseCode == 200) {
                    val text = conn.inputStream.bufferedReader().use { it.readText() }
                    val songs = gson.fromJson(text, Array<Song>::class.java)?.toList() ?: emptyList()
                    _state.value = _state.value.copy(pcSongs = songs)
                }
                conn.disconnect()
            } catch (_: Exception) {}
        }
    }

    private fun startPolling() {
        stopPolling()
        pollJob = scope.launch {
            while (isActive && _state.value.connected) {
                try {
                    val s = _state.value
                    if (s.host.isNotBlank()) {
                        val url = URL("http://${s.host}:${s.port}/remote/state?code=${s.code}")
                        val conn = (url.openConnection() as HttpURLConnection).apply { connectTimeout = 3000; readTimeout = 3000 }
                        if (conn.responseCode == 200) {
                            val text = conn.inputStream.bufferedReader().use { it.readText() }
                            val map = gson.fromJson(text, Map::class.java)
                            if (map != null) {
                                val isPlaying = (map["isPlaying"] as? Boolean) ?: false
                                val pos = ((map["positionMs"] as? Number)?.toLong()) ?: 0L
                                val dur = ((map["durationMs"] as? Number)?.toLong()) ?: 0L
                                val shuffle = (map["isShuffle"] as? Boolean) ?: false
                                val repeat = (map["repeatOne"] as? Boolean) ?: false
                                val vol = ((map["volume"] as? Number)?.toFloat()) ?: 1f
                                val qCount = ((map["queueCount"] as? Number)?.toInt()) ?: 0
                                val cIndex = ((map["currentIndex"] as? Number)?.toInt()) ?: -1
                                val songMap = map["song"] as? Map<*, *>
                                val curSong = if (songMap != null) {
                                    Song(
                                        id = ((songMap["id"] as? Number)?.toLong()) ?: 0L,
                                        filePath = (songMap["filePath"] as? String) ?: "",
                                        fileName = (songMap["fileName"] as? String) ?: "song.mp3",
                                        title = songMap["title"] as? String,
                                        artist = songMap["artist"] as? String,
                                        album = songMap["album"] as? String,
                                        durationMs = ((songMap["durationMs"] as? Number)?.toLong()) ?: 0L,
                                        artUri = songMap["artUri"] as? String
                                    )
                                } else null
                                _state.value = _state.value.copy(
                                    isPlaying = isPlaying, positionMs = pos, durationMs = dur,
                                    isShuffle = shuffle, repeatOne = repeat, volume = vol,
                                    queueCount = qCount, currentIndex = cIndex, currentSong = curSong
                                )
                            }
                        }
                        conn.disconnect()
                    }
                } catch (_: Exception) {}
                delay(if (_state.value.isPlaying) 550 else 1200)
            }
        }
    }

    private fun stopPolling() {
        try { pollJob?.cancel() } catch (_: Exception) {}
        pollJob = null
    }

    private fun sendCommand(endpoint: String) {
        val s = _state.value
        if (!s.connected || s.host.isBlank()) return
        scope.launch {
            try {
                val url = URL("http://${s.host}:${s.port}/remote/$endpoint?code=${s.code}")
                val conn = (url.openConnection() as HttpURLConnection).apply { connectTimeout = 3000; readTimeout = 3000; requestMethod = "POST" }
                conn.responseCode; conn.disconnect()
            } catch (_: Exception) {}
        }
    }

    fun sendPlay() { _state.value = _state.value.copy(isPlaying = true); sendCommand("play") }
    fun sendPause() { _state.value = _state.value.copy(isPlaying = false); sendCommand("pause") }
    fun sendToggle() = sendCommand("toggle")
    fun sendNext() = sendCommand("next")
    fun sendPrev() = sendCommand("prev")
    fun sendShuffle() = sendCommand("shuffle")
    fun sendRepeat() = sendCommand("repeat")

    fun sendSeek(posMs: Long) {
        val s = _state.value
        if (!s.connected || s.host.isBlank()) return
        scope.launch {
            try {
                val url = URL("http://${s.host}:${s.port}/remote/seek?code=${s.code}&positionMs=$posMs")
                val conn = (url.openConnection() as HttpURLConnection).apply { connectTimeout = 3000; readTimeout = 3000; requestMethod = "POST" }
                conn.responseCode; conn.disconnect()
            } catch (_: Exception) {}
        }
    }

    fun sendVolume(vol: Float) {
        val s = _state.value
        if (!s.connected || s.host.isBlank()) return
        val now = System.currentTimeMillis()
        if (now - lastVolumeSentMs < 150) return
        lastVolumeSentMs = now
        scope.launch {
            try {
                val volStr = String.format(Locale.US, "%.2f", vol)
                val url = URL("http://${s.host}:${s.port}/remote/volume?code=${s.code}&volume=$volStr")
                val conn = (url.openConnection() as HttpURLConnection).apply { connectTimeout = 2000; readTimeout = 2000; requestMethod = "POST" }
                conn.responseCode; conn.disconnect()
            } catch (_: Exception) {}
        }
    }

    fun playPhoneQueue(songs: List<Song>, startIndex: Int, phoneHost: String, phonePort: Int, phoneCode: String) {
        val s = _state.value
        if (!s.connected || s.host.isBlank()) return
        scope.launch {
            try {
                val url = URL("http://${s.host}:${s.port}/remote/playphonequeue?code=${s.code}")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000; readTimeout = 5000; requestMethod = "POST"
                    doOutput = true; setRequestProperty("Content-Type", "application/json")
                }
                val payload = mapOf("startIndex" to startIndex, "phoneHost" to phoneHost, "phonePort" to phonePort, "phoneCode" to phoneCode, "songs" to songs)
                val bytes = gson.toJson(payload).toByteArray(Charsets.UTF_8)
                val picked = songs.getOrNull(startIndex)
                if (picked != null) _state.value = _state.value.copy(isPlaying = true, currentSong = picked, positionMs = 0L, durationMs = picked.durationMs, currentIndex = startIndex, queueCount = songs.size)
                conn.outputStream.write(bytes); conn.outputStream.close()
                conn.responseCode; conn.disconnect()
            } catch (_: Exception) {}
        }
    }
}

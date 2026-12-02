package com.mp3tify.remote

import android.content.Context
import android.net.Uri
import android.util.Log
import com.google.gson.Gson
import com.mp3tify.backup.BackupUriManager
import com.mp3tify.data.model.Song
import com.mp3tify.data.model.displayTitle
import com.mp3tify.data.repository.Repository
import com.mp3tify.playback.PlaybackController
import com.mp3tify.ui.I18n
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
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
import java.util.concurrent.ConcurrentLinkedQueue

data class PcRemoteState(
    val connected: Boolean = false,
    val active: Boolean = false,
    val pcName: String = "",
    val host: String = "",
    val port: Int = 45456,
    val code: String = "",
    val volume: Float = 1f,
    val pcSongs: List<Song> = emptyList(),
    val pcSongsWithArt: Set<Long> = emptySet(),
    val pcLibrarySynced: Boolean = false,
    val connecting: Boolean = false,
    val error: String? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val isShuffle: Boolean = false,
    val repeatOne: Boolean = false,
    val currentSong: Song? = null,
    val queueCount: Int = 0,
    val currentIndex: Int = -1,
    val isPcLibrarySong: Boolean = false
)

data class PcCopyState(
    val inProgress: Boolean = false,
    val total: Int = 0,
    val done: Int = 0,
    val added: Int = 0,
    val failed: Int = 0,
    val currentTitle: String = "",
    val finishedMessage: String? = null
)

object PcRemoteClient {
    private const val TAG = "PcRemoteClient"
    private const val DEFAULT_PORT = 45456
    private const val DISCOVERY_PORT = 45457

    private val gson = Gson()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(PcRemoteState())
    val state: StateFlow<PcRemoteState> = _state.asStateFlow()

    private val _copyState = MutableStateFlow(PcCopyState())
    val copyState: StateFlow<PcCopyState> = _copyState.asStateFlow()

    private data class PendingCopyTransfer(
        val destTreeUri: Uri,
        val total: Int,
        var done: Int = 0,
        var added: Int = 0,
        var failed: Int = 0,
        val playlistNames: MutableSet<String> = linkedSetOf()
    )

    private var pollJob: Job? = null
    @Volatile private var lastVolumeSentMs = 0L
    @Volatile private var pendingNeedArtSongId = 0L
    private val needPcArtQueue = ConcurrentLinkedQueue<Long>()
    private val requestedPcArtIds = ConcurrentHashMap.newKeySet<Long>()
    private val activeTransfers = ConcurrentHashMap<String, PendingCopyTransfer>()

    fun consumeNeedArtSongId(): Long {
        val id = pendingNeedArtSongId
        pendingNeedArtSongId = 0L
        return id
    }

    fun queuePcArtFetch(songId: Long) {
        if (songId <= 0L) return
        if (!_state.value.pcSongsWithArt.contains(songId)) return
        if (!requestedPcArtIds.add(songId)) return
        needPcArtQueue.add(songId)
        wakeSync()
    }

    fun consumeNeedPcArtBatch(maxCount: Int = 8): List<Long> {
        val out = ArrayList<Long>(maxCount)
        while (out.size < maxCount) {
            val id = needPcArtQueue.poll() ?: break
            out.add(id)
        }
        return out
    }

    fun clearCopyFinishedMessage() {
        _copyState.value = _copyState.value.copy(finishedMessage = null)
    }

    private val pendingCommands = ConcurrentLinkedQueue<Map<String, Any?>>()
    private val cmdLock = Object()

    private fun enqueueCommand(cmd: Map<String, Any?>) {
        pendingCommands.add(cmd)
        synchronized(cmdLock) { cmdLock.notifyAll() }
    }

    fun wakeSync() {
        synchronized(cmdLock) { cmdLock.notifyAll() }
    }

    fun waitAndDrainCommands(waitMs: Long = 250L): List<Map<String, Any?>> {
        if (pendingCommands.isEmpty()) {
            synchronized(cmdLock) {
                if (pendingCommands.isEmpty()) {
                    try { cmdLock.wait(waitMs) } catch (_: InterruptedException) {}
                }
            }
        }
        val out = ArrayList<Map<String, Any?>>()
        while (true) {
            val item = pendingCommands.poll() ?: break
            out.add(item)
        }
        return out
    }

    fun updateFromPcState(map: Map<*, *>, context: Context? = null) {
        if (!_state.value.connected) return
        val isPlaying = (map["isPlaying"] as? Boolean) ?: false
        val pos = ((map["positionMs"] as? Number)?.toLong()) ?: 0L
        val dur = ((map["durationMs"] as? Number)?.toLong()) ?: 0L
        val shuffle = (map["isShuffle"] as? Boolean) ?: false
        val repeat = (map["repeatOne"] as? Boolean) ?: false
        val vol = ((map["volume"] as? Number)?.toFloat()) ?: _state.value.volume
        val qCount = ((map["queueCount"] as? Number)?.toInt()) ?: 0
        val cIndex = ((map["currentIndex"] as? Number)?.toInt()) ?: -1
        val pcName = (map["pcName"] as? String)?.takeIf { it.isNotBlank() } ?: _state.value.pcName
        val songMap = map["song"] as? Map<*, *>
        val rawId = (songMap?.get("id") as? Number)?.toLong() ?: 0L
        val fromPcLib = rawId > 0L
        val hasArt = (map["hasArt"] as? Boolean) ?: false
        val artB64 = map["artBase64"] as? String
        var resolvedArtUri: String? = if (fromPcLib) null else songMap?.get("artUri") as? String
        if (fromPcLib && context != null) {
            try {
                val dir = java.io.File(context.applicationContext.cacheDir, "pc_art")
                if (!dir.exists()) dir.mkdirs()
                if (!artB64.isNullOrBlank()) {
                    val bytes = android.util.Base64.decode(artB64, android.util.Base64.DEFAULT)
                    if (bytes.isNotEmpty()) {
                        val tag = artB64.hashCode().toUInt().toString()
                        val target = java.io.File(dir, "song_${rawId}_${tag}.jpg")
                        if (!target.exists() || target.length() != bytes.size.toLong()) {
                            dir.listFiles { f -> f.name.startsWith("song_${rawId}_") }?.forEach { old ->
                                if (old.name != target.name) old.delete()
                            }
                            val tmp = java.io.File(dir, "tmp_${rawId}.jpg")
                            tmp.writeBytes(bytes)
                            tmp.renameTo(target)
                        }
                        val allFiles = dir.listFiles { f -> f.name.startsWith("song_") }?.sortedByDescending { it.lastModified() } ?: emptyList()
                        if (allFiles.size > 25) allFiles.drop(25).forEach { it.delete() }
                        resolvedArtUri = target.absolutePath
                        if (pendingNeedArtSongId == rawId) pendingNeedArtSongId = 0L
                    }
                } else if (hasArt) {
                    val existing = dir.listFiles { f -> f.name.startsWith("song_${rawId}_") && f.length() > 0L }
                        ?.maxByOrNull { it.lastModified() }
                    if (existing != null) {
                        resolvedArtUri = existing.absolutePath
                    } else {
                        pendingNeedArtSongId = rawId
                    }
                }
            } catch (_: Exception) {}
        }
        val curSong = if (songMap != null) {
            Song(
                id = rawId,
                filePath = (songMap["filePath"] as? String) ?: "",
                fileName = (songMap["fileName"] as? String) ?: "song.mp3",
                title = songMap["title"] as? String,
                artist = songMap["artist"] as? String,
                album = songMap["album"] as? String,
                durationMs = ((songMap["durationMs"] as? Number)?.toLong()) ?: 0L,
                artUri = resolvedArtUri
            )
        } else null
        _state.value = _state.value.copy(
            pcName = pcName, isPlaying = isPlaying, positionMs = pos, durationMs = dur,
            isShuffle = shuffle, repeatOne = repeat, volume = vol, queueCount = qCount,
            currentIndex = cIndex, currentSong = curSong, isPcLibrarySong = fromPcLib
        )
    }

    fun isRoutingActive(): Boolean {
        val s = _state.value
        return s.connected && s.active
    }

    fun attachFromPc(host: String, port: Int, remoteCode: String, pcName: String) {
        pendingCommands.clear()
        needPcArtQueue.clear()
        requestedPcArtIds.clear()
        try {
            _state.value = _state.value.copy(
                connected = true,
                active = true,
                host = host,
                port = port,
                code = remoteCode,
                pcName = pcName.ifBlank { "Wave PC" },
                pcSongs = emptyList(),
                pcSongsWithArt = emptySet(),
                pcLibrarySynced = false,
                error = null
            )
            PlaybackController.pauseLocalOnly()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to attach from PC", e)
        }
    }

    fun detachFromPc() {
        pendingCommands.clear()
        needPcArtQueue.clear()
        requestedPcArtIds.clear()
        activeTransfers.clear()
        stopPolling()
        _state.value = PcRemoteState()
        _copyState.value = PcCopyState()
        PlaybackController.restoreAfterRemoteDisconnect()
    }

    fun setActive(active: Boolean) {
        if (!_state.value.connected) {
            _state.value = _state.value.copy(active = false)
            return
        }
        _state.value = _state.value.copy(active = active)
        if (active) {
            PlaybackController.pauseLocalOnly()
        } else {
            stopPolling()
            PlaybackController.restoreAfterRemoteDisconnect()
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
        if (!isRoutingActive()) return
        enqueueCommand(mapOf("cmd" to endpoint))
    }

    fun sendPlay() { _state.value = _state.value.copy(isPlaying = true); sendCommand("play") }
    fun sendPause() { _state.value = _state.value.copy(isPlaying = false); sendCommand("pause") }
    fun sendToggle() = sendCommand("toggle")
    fun sendNext() = sendCommand("next")
    fun sendPrev() = sendCommand("prev")
    fun sendShuffle() = sendCommand("shuffle")
    fun sendRepeat() = sendCommand("repeat")

    fun sendSeek(posMs: Long) {
        if (!isRoutingActive()) return
        _state.value = _state.value.copy(positionMs = posMs)
        enqueueCommand(mapOf("cmd" to "seek", "positionMs" to posMs))
    }

    fun sendVolume(vol: Float, force: Boolean = false) {
        if (!isRoutingActive()) return
        val clamped = vol.coerceIn(0f, 1f)
        val now = System.currentTimeMillis()
        if (!force && now - lastVolumeSentMs < 120) return
        lastVolumeSentMs = now
        _state.value = _state.value.copy(volume = clamped)
        enqueueCommand(mapOf("cmd" to "volume", "volume" to clamped))
    }

    fun playPhoneQueue(songs: List<Song>, startIndex: Int, phoneHost: String, phonePort: Int, phoneCode: String) {
        if (!isRoutingActive()) return
        val safeIdx = startIndex.coerceIn(0, (songs.size - 1).coerceAtLeast(0))
        val picked = songs.getOrNull(safeIdx)
        if (picked != null) {
            _state.value = _state.value.copy(
                isPlaying = true, currentSong = picked, positionMs = 0L,
                durationMs = picked.durationMs, currentIndex = safeIdx, queueCount = songs.size
            )
        }
        enqueueCommand(mapOf(
            "cmd" to "playphonequeue", "startIndex" to safeIdx,
            "phoneHost" to phoneHost, "phonePort" to phonePort, "phoneCode" to phoneCode, "songs" to songs
        ))
    }

    fun requestPcLibrarySync() {
        if (!_state.value.connected) return
        enqueueCommand(mapOf("cmd" to "syncpclibrary"))
    }

    fun updatePcLibrary(context: Context, rawItems: List<Map<*, *>>) {
        val artDir = File(context.applicationContext.cacheDir, "pc_art")
        val songs = ArrayList<Song>(rawItems.size)
        val withArt = HashSet<Long>()
        for (item in rawItems) {
            val id = (item["id"] as? Number)?.toLong() ?: 0L
            if (id <= 0L) continue
            val hasArt = (item["hasArt"] as? Boolean) == true
            if (hasArt) withArt.add(id)
            val cachedFile = File(artDir, "lib_${id}.jpg")
            val cachedArtPath = if (hasArt && cachedFile.exists() && cachedFile.length() > 0L) cachedFile.absolutePath else null
            songs.add(
                Song(
                    id = id,
                    filePath = "pc://song/$id",
                    fileName = (item["fileName"] as? String) ?: "song_$id.mp3",
                    fileSize = (item["fileSize"] as? Number)?.toLong() ?: 0L,
                    title = item["title"] as? String,
                    artist = item["artist"] as? String,
                    album = item["album"] as? String,
                    durationMs = (item["durationMs"] as? Number)?.toLong() ?: 0L,
                    trackNo = (item["trackNo"] as? Number)?.toInt(),
                    year = (item["year"] as? Number)?.toInt(),
                    mimeType = item["mimeType"] as? String,
                    dateAddedSec = (item["dateAddedSec"] as? Number)?.toLong() ?: 0L,
                    artUri = cachedArtPath,
                    isFavorite = (item["isFavorite"] as? Boolean) == true,
                    genre = item["genre"] as? String
                )
            )
        }
        requestedPcArtIds.clear()
        needPcArtQueue.clear()
        _state.value = _state.value.copy(
            pcSongs = songs,
            pcSongsWithArt = withArt,
            pcLibrarySynced = true
        )
    }

    fun applyPcArtBatch(context: Context, items: List<Map<*, *>>) {
        val artDir = File(context.applicationContext.cacheDir, "pc_art")
        if (!artDir.exists()) artDir.mkdirs()
        val updatedPaths = HashMap<Long, String>()
        for (item in items) {
            val id = (item["id"] as? Number)?.toLong() ?: 0L
            val b64 = item["artBase64"] as? String
            if (id <= 0L || b64.isNullOrBlank()) continue
            try {
                val bytes = android.util.Base64.decode(b64, android.util.Base64.DEFAULT)
                if (bytes.isNotEmpty()) {
                    val target = File(artDir, "lib_${id}.jpg")
                    val tmp = File(artDir, "tmp_lib_${id}.jpg")
                    tmp.writeBytes(bytes)
                    tmp.renameTo(target)
                    updatedPaths[id] = target.absolutePath
                }
            } catch (_: Exception) {}
        }
        if (updatedPaths.isNotEmpty()) {
            try {
                val libFiles = artDir.listFiles { f -> f.name.startsWith("lib_") }?.sortedByDescending { it.lastModified() } ?: emptyList()
                if (libFiles.size > 300) libFiles.drop(300).forEach { it.delete() }
            } catch (_: Exception) {}
            val curList = _state.value.pcSongs
            if (curList.isNotEmpty()) {
                val nextList = curList.map { s ->
                    val p = updatedPaths[s.id]
                    if (p != null) s.copy(artUri = p) else s
                }
                _state.value = _state.value.copy(pcSongs = nextList)
            }
        }
    }

    fun playPcSong(song: Song) {
        if (!_state.value.connected) return
        if (!_state.value.active) setActive(true)
        _state.value = _state.value.copy(
            isPlaying = true,
            currentSong = song,
            positionMs = 0L,
            durationMs = song.durationMs,
            isPcLibrarySong = true
        )
        enqueueCommand(mapOf("cmd" to "playsong", "songId" to song.id))
    }

    fun playAllPcLibrary(shuffle: Boolean) {
        if (!_state.value.connected) return
        if (!_state.value.active) setActive(true)
        enqueueCommand(mapOf("cmd" to "playpclibrary", "shuffle" to shuffle))
    }

    fun startCopySongsToPhone(context: Context, songs: List<Song>, destTreeUri: Uri) {
        if (!_state.value.connected || songs.isEmpty()) return
        BackupUriManager.saveTreeUri(context, destTreeUri)
        val tid = UUID.randomUUID().toString()
        activeTransfers[tid] = PendingCopyTransfer(destTreeUri = destTreeUri, total = songs.size)
        _copyState.value = PcCopyState(
            inProgress = true,
            total = songs.size,
            done = 0,
            added = 0,
            failed = 0,
            currentTitle = songs.first().displayTitle
        )
        enqueueCommand(mapOf(
            "cmd" to "uploadsongstophone",
            "transferId" to tid,
            "songIds" to songs.map { it.id }
        ))
    }

    suspend fun handleUploadedSongFromPc(
        context: Context,
        transferId: String,
        songId: Long,
        fileName: String,
        mimeType: String?,
        tempFile: File?,
        failedOnPc: Boolean
    ) {
        try {
            val transfer = activeTransfers[transferId] ?: return
            var importedOk = false
            synchronized(transfer) {
                _copyState.value = _copyState.value.copy(currentTitle = fileName)
            }
            if (!failedOnPc && tempFile != null && tempFile.exists() && tempFile.length() > 0L) {
                val repo = Repository.get(context)
                val inserted = repo.importLocalAudioToFolder(
                    destTreeUri = transfer.destTreeUri,
                    fileName = fileName,
                    mimeType = mimeType,
                    sourceFile = tempFile
                )
                if (inserted != null) {
                    importedOk = true
                    if (inserted.id > 0L) {
                        val matchedPlaylists = repo.addSongToMatchingFolderPlaylists(transfer.destTreeUri, inserted.id)
                        if (matchedPlaylists.isNotEmpty()) {
                            synchronized(transfer) {
                                transfer.playlistNames.addAll(matchedPlaylists)
                            }
                        }
                    }
                }
            }
            val finishedMsg: String?
            synchronized(transfer) {
                if (importedOk) transfer.added++ else transfer.failed++
                transfer.done++
                if (transfer.done >= transfer.total) {
                    activeTransfers.remove(transferId)
                    val baseMsg = when {
                        transfer.added == 1 && transfer.total == 1 -> I18n.t("copied_from_pc_one_ok")
                        transfer.added > 0 -> I18n.tf("copied_from_pc_ok", transfer.added)
                        else -> I18n.t("copied_from_pc_fail")
                    }
                    finishedMsg = if (transfer.added > 0 && transfer.playlistNames.isNotEmpty()) {
                        "$baseMsg (+ ${transfer.playlistNames.joinToString(", ")})"
                    } else {
                        baseMsg
                    }
                    _copyState.value = PcCopyState(
                        inProgress = false,
                        total = transfer.total,
                        done = transfer.done,
                        added = transfer.added,
                        failed = transfer.failed,
                        currentTitle = "",
                        finishedMessage = finishedMsg
                    )
                } else {
                    _copyState.value = _copyState.value.copy(
                        inProgress = true,
                        total = transfer.total,
                        done = transfer.done,
                        added = transfer.added,
                        failed = transfer.failed,
                        currentTitle = fileName
                    )
                }
            }
        } finally {
            try { tempFile?.delete() } catch (_: Exception) {}
        }
    }
}

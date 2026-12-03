package com.mp3tify.remote

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import android.util.Size
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.OpenableColumns
import com.google.gson.Gson
import com.mp3tify.data.model.Song
import com.mp3tify.data.repository.Repository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale

data class PhoneShareState(
    val active: Boolean = false,
    val code: String = "",
    val port: Int = 45454,
    val localIp: String = "",
    val deviceName: String = Build.MODEL ?: "Android",
    val error: String? = null
)

object PhoneShareServer {
    const val DEFAULT_HTTP_PORT = 45454
    const val DISCOVERY_UDP_PORT = 45455

    private val gson = Gson()
    private val random = SecureRandom()
    private val _state = MutableStateFlow(PhoneShareState())
    val state: StateFlow<PhoneShareState> = _state.asStateFlow()

    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile private var udpSocket: DatagramSocket? = null
    @Volatile private var wifiLock: WifiManager.WifiLock? = null
    @Volatile private var pendingPcDisconnect = false
    private val serverLock = Any()
    private val serverGeneration = java.util.concurrent.atomic.AtomicLong(0L)
    private var scope: CoroutineScope? = null
    private var httpJob: Job? = null
    private var udpJob: Job? = null
    private var disconnectJob: Job? = null

    @Volatile private var failedAttempts = 0
    private val artCache = object : LruCache<Long, ByteArray>(16 * 1024 * 1024) {
        override fun sizeOf(key: Long, value: ByteArray): Int = value.size
    }
    private val noArtIds = java.util.concurrent.ConcurrentHashMap.newKeySet<Long>()
    @Volatile private var blockedUntilMs = 0L

    fun start(context: Context) {
        val ctx = context.applicationContext
        synchronized(serverLock) {
            try { disconnectJob?.cancel() } catch (_: Exception) {}
            disconnectJob = null

            if (!pendingPcDisconnect && _state.value.active && serverSocket != null && serverSocket?.isClosed == false) {
                val ip = getLocalIpv4Address()
                failedAttempts = 0
                blockedUntilMs = 0L
                _state.value = _state.value.copy(localIp = ip, error = null)
                return
            }
            stopLocked()
            pendingPcDisconnect = false
            failedAttempts = 0
            blockedUntilMs = 0L
            serverGeneration.incrementAndGet()

            val code = generateCode()
            val ip = getLocalIpv4Address()
            val device = listOfNotNull(
                Build.MANUFACTURER?.takeIf { it.isNotBlank() },
                Build.MODEL?.takeIf { it.isNotBlank() }
            ).joinToString(" ").ifBlank { "Wave Android" }

            try {
                var ss: ServerSocket? = null
                for (attempt in 0 until 5) {
                    try {
                        ss = ServerSocket().apply {
                            reuseAddress = true
                            bind(InetSocketAddress(DEFAULT_HTTP_PORT), 256)
                        }
                        break
                    } catch (_: Exception) {
                        if (attempt < 4) try { Thread.sleep(60) } catch (_: InterruptedException) {}
                    }
                }
                if (ss == null) {
                    ss = ServerSocket().apply {
                        reuseAddress = true
                        bind(InetSocketAddress(0), 256)
                    }
                }
                val boundServer = ss!!
                serverSocket = boundServer
                val boundPort = boundServer.localPort

                var ds: DatagramSocket? = null
                for (attempt in 0 until 4) {
                    try {
                        ds = DatagramSocket(null).apply {
                            reuseAddress = true
                            broadcast = true
                            bind(InetSocketAddress(DISCOVERY_UDP_PORT))
                        }
                        break
                    } catch (_: Exception) {
                        if (attempt < 3) try { Thread.sleep(60) } catch (_: InterruptedException) {}
                    }
                }
                val boundUdp = ds
                udpSocket = boundUdp

                try {
                    val wm = ctx.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                    @Suppress("DEPRECATION")
                    wifiLock = wm?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "Wave:PhoneShare")?.apply {
                        setReferenceCounted(false)
                        acquire()
                    }
                } catch (_: Exception) {}

                val newScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
                scope = newScope
                _state.value = PhoneShareState(
                    active = true,
                    code = code,
                    port = boundPort,
                    localIp = ip,
                    deviceName = device,
                    error = null
                )

                httpJob = newScope.launch {
                    while (isActive && serverSocket?.isClosed == false) {
                        try {
                            val client = boundServer.accept()
                            launch { handleHttpClient(client, ctx) }
                        } catch (_: Exception) {
                            if (serverSocket?.isClosed == true) break
                        }
                    }
                }

                if (boundUdp != null) {
                    udpJob = newScope.launch {
                        val buf = ByteArray(1024)
                        while (isActive && udpSocket?.isClosed == false) {
                            try {
                                val packet = DatagramPacket(buf, buf.size)
                                boundUdp.receive(packet)
                                val msg = String(packet.data, 0, packet.length, Charsets.UTF_8).trim()
                                if (msg.startsWith("WAVE_DISCOVER_V1|")) {
                                    val candidate = msg.substringAfter("WAVE_DISCOVER_V1|").trim()
                                    val current = _state.value
                                    if (current.active && isCodeValid(candidate, current.code)) {
                                        val reply = "WAVE_HERE_V1|${current.port}|${current.deviceName}".toByteArray(Charsets.UTF_8)
                                        val out = DatagramPacket(reply, reply.size, packet.address, packet.port)
                                        boundUdp.send(out)
                                    }
                                }
                            } catch (_: Exception) {
                                if (udpSocket?.isClosed == true) break
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
                stopLocked()
                _state.value = PhoneShareState(active = false, error = e.message ?: "Error")
            }
        }
    }

    fun regenerateCode(context: Context) {
        try { disconnectJob?.cancel() } catch (_: Exception) {}
        disconnectJob = null
        if (pendingPcDisconnect || !_state.value.active || serverSocket?.isClosed != false) {
            pendingPcDisconnect = false
            start(context)
            return
        }
        pendingPcDisconnect = false
        failedAttempts = 0
        blockedUntilMs = 0L
        _state.value = _state.value.copy(
            code = generateCode(),
            localIp = getLocalIpv4Address(),
            error = null
        )
    }

    fun disconnectPcAndStop() {
        val myGen = serverGeneration.get()
        pendingPcDisconnect = true
        PcRemoteClient.wakeSync()
        try { disconnectJob?.cancel() } catch (_: Exception) {}
        val s = scope ?: CoroutineScope(SupervisorJob() + Dispatchers.IO)
        disconnectJob = s.launch {
            kotlinx.coroutines.delay(450L)
            if (serverGeneration.get() == myGen) {
                PcRemoteClient.detachFromPc()
                stop()
            }
        }
    }

    fun stop() {
        synchronized(serverLock) {
            stopLocked()
        }
    }

    private fun stopLocked() {
        serverGeneration.incrementAndGet()
        pendingPcDisconnect = false
        failedAttempts = 0
        blockedUntilMs = 0L
        try { disconnectJob?.cancel() } catch (_: Exception) {}
        disconnectJob = null
        try { serverSocket?.close() } catch (_: Exception) {}
        try { udpSocket?.close() } catch (_: Exception) {}
        serverSocket = null
        udpSocket = null
        try { httpJob?.cancel() } catch (_: Exception) {}
        try { udpJob?.cancel() } catch (_: Exception) {}
        httpJob = null
        udpJob = null
        try {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        } catch (_: Exception) {}
        wifiLock = null
        scope = null
        try { artCache.evictAll() } catch (_: Exception) {}
        noArtIds.clear()
        _state.value = PhoneShareState(active = false)
    }

    private fun generateCode(): String = (100000 + random.nextInt(900000)).toString()

    private fun isCodeValid(candidate: String?, expected: String): Boolean {
        if (candidate.isNullOrBlank() || expected.isBlank()) return false
        val now = System.currentTimeMillis()
        if (now < blockedUntilMs) return false
        val ok = MessageDigest.isEqual(
            candidate.trim().toByteArray(Charsets.UTF_8),
            expected.toByteArray(Charsets.UTF_8)
        )
        if (ok) {
            failedAttempts = 0
        } else {
            failedAttempts++
            if (failedAttempts >= 8) {
                blockedUntilMs = now + 10_000L
                failedAttempts = 0
            }
        }
        return ok
    }

    private fun handleHttpClient(socket: Socket, context: Context) {
        socket.use { sock ->
            try {
                sock.soTimeout = 30_000
                val rawIn = BufferedInputStream(sock.getInputStream())
                val out = BufferedOutputStream(sock.getOutputStream())

                val requestLine = readLineAscii(rawIn) ?: return
                val parts = requestLine.split(' ')
                if (parts.size < 2) {
                    sendJson(out, 400, "Bad Request", mapOf("error" to "bad_request"))
                    return
                }
                val method = parts[0].uppercase(Locale.US)
                val target = parts[1]

                val headers = HashMap<String, String>()
                while (true) {
                    val line = readLineAscii(rawIn) ?: break
                    if (line.isEmpty()) break
                    val idx = line.indexOf(':')
                    if (idx > 0) {
                        headers[line.substring(0, idx).trim().lowercase(Locale.US)] = line.substring(idx + 1).trim()
                    }
                }

                val qIdx = target.indexOf('?')
                val path = if (qIdx >= 0) target.substring(0, qIdx) else target
                val query = if (qIdx >= 0) parseQuery(target.substring(qIdx + 1)) else emptyMap()

                if (path == "/ping") {
                    sendJson(out, 200, "OK", mapOf(
                        "service" to "wave-phone",
                        "version" to 1,
                        "device" to _state.value.deviceName
                    ))
                    return
                }

                val current = _state.value
                val providedCode = headers["x-wave-code"] ?: query["code"]
                if (!current.active || !isCodeValid(providedCode, current.code)) {
                    val status = if (System.currentTimeMillis() < blockedUntilMs) 429 else 401
                    sendJson(out, status, if (status == 429) "Too Many Requests" else "Unauthorized", mapOf("error" to "invalid_code"))
                    return
                }

                val allowedPost = method == "POST" && (
                    path == "/remote-sync" ||
                    path == "/pc-library" ||
                    path == "/pc-art-batch" ||
                    path == "/upload-from-pc" ||
                    path == "/edit-song"
                )
                if (method != "GET" && method != "HEAD" && !allowedPost) {
                    sendJson(out, 405, "Method Not Allowed", mapOf("error" to "method_not_allowed"))
                    return
                }

                val repo = Repository.get(context)
                when {
                    path == "/remote-sync" -> {
                        val cl = headers["content-length"]?.toIntOrNull() ?: 0
                        if (cl > 0 && cl < 2 * 1024 * 1024) {
                            val buf = ByteArray(cl)
                            var read = 0
                            while (read < cl) {
                                val r = rawIn.read(buf, read, cl - read)
                                if (r <= 0) break
                                read += r
                            }
                            if (read > 0) {
                                val bodyText = String(buf, 0, read, Charsets.UTF_8)
                                try {
                                    val map = gson.fromJson(bodyText, Map::class.java)
                                    if (map != null) PcRemoteClient.updateFromPcState(map, context)
                                } catch (_: Exception) {}
                            }
                        }
                        val cmds = PcRemoteClient.waitAndDrainCommands(250L)
                        val needArtId = PcRemoteClient.consumeNeedArtSongId()
                        val needPcArtIds = PcRemoteClient.consumeNeedPcArtBatch(8)
                        val rState = PcRemoteClient.state.value
                        val syncResp = HashMap<String, Any?>()
                        syncResp["ok"] = true
                        syncResp["disconnect"] = pendingPcDisconnect
                        syncResp["libraryRevision"] = Repository.libraryRevision.get()
                        syncResp["commands"] = cmds
                        if (needArtId > 0L) syncResp["needArtSongId"] = needArtId
                        if (needPcArtIds.isNotEmpty()) syncResp["needPcArtIds"] = needPcArtIds
                        if (rState.connected && !rState.pcLibrarySynced) syncResp["needPcLibrary"] = true
                        sendJson(out, 200, "OK", syncResp)
                    }
                    path == "/pc-library" -> {
                        val cl = headers["content-length"]?.toIntOrNull() ?: 0
                        if (cl > 0 && cl < 16 * 1024 * 1024) {
                            val buf = readBodyBytes(rawIn, cl)
                            if (buf.isNotEmpty()) {
                                val bodyText = String(buf, Charsets.UTF_8)
                                try {
                                    val list = gson.fromJson(bodyText, List::class.java)
                                        ?.filterIsInstance<Map<*, *>>() ?: emptyList()
                                    PcRemoteClient.updatePcLibrary(context, list)
                                } catch (_: Exception) {}
                            }
                        }
                        sendJson(out, 200, "OK", mapOf("ok" to true))
                    }
                    path == "/pc-art-batch" -> {
                        val cl = headers["content-length"]?.toIntOrNull() ?: 0
                        if (cl > 0 && cl < 4 * 1024 * 1024) {
                            val buf = readBodyBytes(rawIn, cl)
                            if (buf.isNotEmpty()) {
                                val bodyText = String(buf, Charsets.UTF_8)
                                try {
                                    val map = gson.fromJson(bodyText, Map::class.java)
                                    val items = (map?.get("items") as? List<*>)?.filterIsInstance<Map<*, *>>() ?: emptyList()
                                    PcRemoteClient.applyPcArtBatch(context, items)
                                } catch (_: Exception) {}
                            }
                        }
                        sendJson(out, 200, "OK", mapOf("ok" to true))
                    }
                    path == "/upload-from-pc" -> {
                        sock.soTimeout = 120_000
                        val clLong = headers["content-length"]?.toLongOrNull() ?: 0L
                        val transferId = query["transferId"] ?: ""
                        val songId = query["songId"]?.toLongOrNull() ?: 0L
                        val fileName = query["fileName"]?.takeIf { it.isNotBlank() } ?: "song_${songId}.mp3"
                        val mime = query["mime"]?.takeIf { it.isNotBlank() }
                        val failedOnPc = query["failed"] == "1"
                        val tempFile: File? = if (!failedOnPc && clLong > 0L && clLong < 500L * 1024 * 1024) {
                            val tmp = File(context.cacheDir, "pc_ul_${System.nanoTime()}.tmp")
                            val written = streamBodyToFile(rawIn, clLong, tmp)
                            if (written > 0L) tmp else { tmp.delete(); null }
                        } else null
                        runBlocking {
                            PcRemoteClient.handleUploadedSongFromPc(
                                context = context,
                                transferId = transferId,
                                songId = songId,
                                fileName = fileName,
                                mimeType = mime,
                                tempFile = tempFile,
                                failedOnPc = failedOnPc || tempFile == null
                            )
                        }
                        sendJson(out, 200, "OK", mapOf("ok" to true))
                    }
                    path == "/remote-attach" -> {
                        val pcPort = query["pcPort"]?.toIntOrNull() ?: 45456
                        val remoteCode = query["remoteCode"] ?: ""
                        val pcName = query["pcName"]?.takeIf { !it.isBlank() } ?: "Wave PC"
                        val clientIp = socket.inetAddress?.hostAddress?.removePrefix("::ffff:")?.substringBefore('%') ?: ""
                        if (!remoteCode.isBlank() && !clientIp.isBlank()) {
                            PcRemoteClient.attachFromPc(clientIp, pcPort, remoteCode, pcName)
                        }
                        sendJson(out, 200, "OK", mapOf("ok" to true, "device" to current.deviceName))
                    }
                    path == "/disconnect" -> {
                        val myGen = serverGeneration.get()
                        PcRemoteClient.detachFromPc()
                        sendJson(out, 200, "OK", mapOf("ok" to true))
                        scope?.launch {
                            kotlinx.coroutines.delay(150L)
                            if (serverGeneration.get() == myGen) {
                                stop()
                            }
                        }
                    }
                    path == "/remote-detach" -> {
                        PcRemoteClient.detachFromPc()
                        sendJson(out, 200, "OK", mapOf("ok" to true))
                    }
                    path == "/pair" -> {
                        val pcPort = query["pcPort"]?.toIntOrNull() ?: 45456
                        val remoteCode = query["remoteCode"] ?: ""
                        val pcName = query["pcName"]?.takeIf { !it.isBlank() } ?: "Wave PC"
                        val clientIp = socket.inetAddress?.hostAddress?.removePrefix("::ffff:")?.substringBefore('%') ?: ""
                        if (!remoteCode.isBlank() && !clientIp.isBlank()) {
                            PcRemoteClient.attachFromPc(clientIp, pcPort, remoteCode, pcName)
                        }
                        val (songCount, plCount) = runBlocking {
                            repo.allSongs().size to repo.allPlaylists().size
                        }
                        sendJson(out, 200, "OK", mapOf(
                            "ok" to true,
                            "device" to current.deviceName,
                            "songCount" to songCount,
                            "playlistCount" to plCount
                        ))
                    }
                    path == "/edit-song" -> {
                        val cl = headers["content-length"]?.toIntOrNull() ?: 0
                        if (cl <= 0 || cl > 8 * 1024 * 1024) {
                            sendJson(out, 400, "Bad Request", mapOf("ok" to false, "error" to "invalid_body"))
                        } else {
                            val buf = readBodyBytes(rawIn, cl)
                            val bodyText = String(buf, Charsets.UTF_8)
                            val map = try { gson.fromJson(bodyText, Map::class.java) } catch (_: Exception) { null }
                            val songId = (map?.get("songId") as? Number)?.toLong()
                            val song = if (songId != null && songId > 0L) runBlocking { repo.songById(songId) } else null
                            if (song == null || songId == null) {
                                sendJson(out, 404, "Not Found", mapOf("ok" to false, "error" to "song_not_found"))
                            } else {
                                val newTitle = (map["title"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
                                val newArtist = (map["artist"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
                                val newAlbum = (map["album"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
                                val newGenre = (map["genre"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
                                val artB64 = (map["artBase64"] as? String)?.takeIf { it.isNotBlank() }

                                var finalArtUri = song.artUri
                                if (artB64 != null) {
                                    try {
                                        val rawArt = android.util.Base64.decode(artB64, android.util.Base64.DEFAULT)
                                        if (rawArt.isNotEmpty()) {
                                            val artDir = File(context.filesDir, "art")
                                            if (!artDir.exists()) artDir.mkdirs()
                                            artDir.listFiles { f -> f.name.startsWith("art_edit_${songId}_") }?.forEach {
                                                try { it.delete() } catch (_: Exception) {}
                                            }
                                            val targetFile = File(artDir, "art_edit_${songId}_${System.currentTimeMillis()}.jpg")
                                            val bmp = android.graphics.BitmapFactory.decodeByteArray(rawArt, 0, rawArt.size)
                                            if (bmp != null) {
                                                val maxDim = maxOf(bmp.width, bmp.height)
                                                val scaled = if (maxDim > 1200) {
                                                    val ratio = 1200f / maxDim.toFloat()
                                                    android.graphics.Bitmap.createScaledBitmap(
                                                        bmp,
                                                        (bmp.width * ratio).toInt().coerceAtLeast(1),
                                                        (bmp.height * ratio).toInt().coerceAtLeast(1),
                                                        true
                                                    )
                                                } else bmp
                                                FileOutputStream(targetFile).use { fos ->
                                                    scaled.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, fos)
                                                }
                                                if (scaled !== bmp) scaled.recycle()
                                                bmp.recycle()
                                                finalArtUri = targetFile.absolutePath
                                                com.mp3tify.ui.components.AlbumArtCache.clear()
                                            } else {
                                                FileOutputStream(targetFile).use { fos -> fos.write(rawArt) }
                                                finalArtUri = targetFile.absolutePath
                                                com.mp3tify.ui.components.AlbumArtCache.clear()
                                            }
                                        }
                                    } catch (_: Exception) {}
                                }

                                artCache.remove(songId)
                                noArtIds.remove(songId)
                                val updated = runBlocking {
                                    repo.updateSongInfoFromPc(songId, newTitle, newArtist, newAlbum, newGenre, finalArtUri)
                                }
                                if (updated != null) {
                                    sendJson(out, 200, "OK", mapOf(
                                        "ok" to true,
                                        "hasArt" to !updated.artUri.isNullOrBlank(),
                                        "title" to updated.title,
                                        "artist" to updated.artist,
                                        "album" to updated.album,
                                        "genre" to updated.genre
                                    ))
                                } else {
                                    sendJson(out, 500, "Error", mapOf("ok" to false, "error" to "db_update_failed"))
                                }
                            }
                        }
                    }
                    path == "/toggle-favorite" -> {
                        val songId = query["songId"]?.toLongOrNull()
                        val song = if (songId != null) runBlocking { repo.songById(songId) } else null
                        if (song == null) {
                            sendJson(out, 404, "Not Found", mapOf("error" to "song_not_found"))
                        } else {
                            val newState = !song.isFavorite
                            runBlocking { repo.toggleFavorite(song) }
                            sendJson(out, 200, "OK", mapOf("ok" to true, "isFavorite" to newState))
                        }
                    }
                    path == "/songs" -> {
                        val songs = runBlocking { repo.allSongs() }
                        val payload = songs.map { s ->
                            val ext = inferExt(s)
                            mapOf(
                                "id" to s.id,
                                "fileName" to s.fileName,
                                "fileSize" to s.fileSize,
                                "title" to s.title,
                                "artist" to s.artist,
                                "album" to s.album,
                                "durationMs" to s.durationMs,
                                "trackNo" to s.trackNo,
                                "year" to s.year,
                                "mimeType" to s.mimeType,
                                "dateAddedSec" to s.dateAddedSec,
                                "isFavorite" to s.isFavorite,
                                "genre" to s.genre,
                                "hasArt" to (!s.artUri.isNullOrBlank() || !s.filePath.isNullOrBlank()),
                                "ext" to ext
                            )
                        }
                        sendJson(out, 200, "OK", payload)
                    }
                    path == "/playlists" -> {
                        val payload = runBlocking {
                            repo.allPlaylists().map { pl ->
                                val entries = repo.playlistEntries(pl.id).sortedBy { it.position }
                                mapOf(
                                    "id" to pl.id,
                                    "name" to pl.name,
                                    "songIds" to entries.map { it.songId }
                                )
                            }
                        }
                        sendJson(out, 200, "OK", payload)
                    }
                    path.startsWith("/art/") -> {
                        val idPart = path.removePrefix("/art/").substringBefore('.')
                        val songId = idPart.toLongOrNull()
                        val song = if (songId != null) runBlocking { repo.songById(songId) } else null
                        val bytes = if (song != null) readArtBytes(context, song) else null
                        if (bytes == null || bytes.isEmpty()) {
                            sendStatus(out, 404, "Not Found", "text/plain", ByteArray(0), headOnly = method == "HEAD")
                        } else {
                            val mime = if (bytes.size >= 4 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte()) "image/png" else "image/jpeg"
                            sendStatus(out, 200, "OK", mime, bytes, headOnly = method == "HEAD", extraHeaders = mapOf("Cache-Control" to "no-cache"))
                        }
                    }
                    path.startsWith("/stream/") -> {
                        val idPart = path.removePrefix("/stream/").substringBefore('.')
                        val songId = idPart.toLongOrNull()
                        val song = if (songId != null) runBlocking { repo.songById(songId) } else null
                        if (song == null) {
                            sendStatus(out, 404, "Not Found", "text/plain", ByteArray(0), headOnly = method == "HEAD")
                        } else {
                            streamSong(context, song, headers["range"], out, headOnly = method == "HEAD")
                        }
                    }
                    else -> sendJson(out, 404, "Not Found", mapOf("error" to "not_found"))
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun readArtBytes(context: Context, song: Song): ByteArray? {
        artCache.get(song.id)?.let { return it }
        if (noArtIds.contains(song.id)) return null

        var bytes: ByteArray? = null
        val artUri = song.artUri
        if (!artUri.isNullOrBlank()) {
            bytes = try {
                if (artUri.startsWith("content://")) {
                    val uri = Uri.parse(artUri)
                    context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            bitmapToJpegBytes(context.contentResolver.loadThumbnail(uri, Size(512, 512), null))
                        } else null
                } else {
                    val f = File(artUri.removePrefix("file://"))
                    if (f.exists() && f.isFile) f.readBytes() else null
                }
            } catch (_: Exception) {
                if (artUri.startsWith("content://") && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    try {
                        bitmapToJpegBytes(context.contentResolver.loadThumbnail(Uri.parse(artUri), Size(512, 512), null))
                    } catch (_: Exception) { null }
                } else null
            }
        }

        if ((bytes == null || bytes.isEmpty()) && song.filePath.isNotBlank()) {
            bytes = try {
                val mmr = MediaMetadataRetriever()
                try {
                    if (song.filePath.startsWith("content://")) {
                        mmr.setDataSource(context, Uri.parse(song.filePath))
                        mmr.embeddedPicture
                    } else {
                        val fp = song.filePath.removePrefix("file://")
                        if (File(fp).exists()) {
                            mmr.setDataSource(fp)
                            mmr.embeddedPicture
                        } else null
                    }
                } finally {
                    try { mmr.release() } catch (_: Exception) {}
                }
            } catch (_: Exception) {
                null
            }
        }

        if ((bytes == null || bytes.isEmpty()) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && song.filePath.startsWith("content://")) {
            bytes = try {
                bitmapToJpegBytes(context.contentResolver.loadThumbnail(Uri.parse(song.filePath), Size(512, 512), null))
            } catch (_: Exception) {
                null
            }
        }

        if (bytes != null && bytes.isNotEmpty()) {
            if (bytes.size <= 2 * 1024 * 1024) {
                artCache.put(song.id, bytes)
            }
            return bytes
        }
        noArtIds.add(song.id)
        return null
    }

    private fun bitmapToJpegBytes(bmp: Bitmap?): ByteArray? {
        if (bmp == null) return null
        return try {
            val baos = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, 88, baos)
            if (!bmp.isRecycled) bmp.recycle()
            baos.toByteArray().takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            null
        }
    }

    private fun streamSong(
        context: Context,
        song: Song,
        rangeHeader: String?,
        out: BufferedOutputStream,
        headOnly: Boolean
    ) {
        val mime = inferMime(song)
        val fp = song.filePath
        if (fp.startsWith("content://")) {
            val uri = Uri.parse(fp)
            val totalSize = resolveContentLength(context, uri, song.fileSize)
            if (totalSize > 0 && !rangeHeader.isNullOrBlank() && rangeHeader.startsWith("bytes=")) {
                val (start, end) = parseRange(rangeHeader, totalSize)
                val len = (end - start + 1).coerceAtLeast(0L)
                val hdr = buildString {
                    append("HTTP/1.1 206 Partial Content\r\n")
                    append("Content-Type: ").append(mime).append("\r\n")
                    append("Content-Length: ").append(len).append("\r\n")
                    append("Content-Range: bytes ").append(start).append('-').append(end).append('/').append(totalSize).append("\r\n")
                    append("Accept-Ranges: bytes\r\n")
                    append("Access-Control-Allow-Origin: *\r\n")
            append("Access-Control-Allow-Private-Network: true\r\n")
            append("Connection: close\r\n\r\n")
                }
                out.write(hdr.toByteArray(Charsets.US_ASCII))
                if (!headOnly && len > 0) {
                    context.contentResolver.openInputStream(uri)?.use { raw ->
                        skipFully(raw, start)
                        copyFixed(raw, out, len)
                    }
                }
                out.flush()
            } else {
                val hdr = buildString {
                    append("HTTP/1.1 200 OK\r\n")
                    append("Content-Type: ").append(mime).append("\r\n")
                    if (totalSize > 0) append("Content-Length: ").append(totalSize).append("\r\n")
                    append("Accept-Ranges: bytes\r\n")
                    append("Connection: close\r\n\r\n")
                }
                out.write(hdr.toByteArray(Charsets.US_ASCII))
                if (!headOnly) {
                    context.contentResolver.openInputStream(uri)?.use { raw ->
                        raw.copyTo(out, 65536)
                    }
                }
                out.flush()
            }
            return
        }

        val file = File(fp.removePrefix("file://"))
        if (!file.exists() || !file.isFile) {
            sendStatus(out, 404, "Not Found", "text/plain", ByteArray(0), headOnly = headOnly)
            return
        }
        val totalSize = file.length()
        if (!rangeHeader.isNullOrBlank() && rangeHeader.startsWith("bytes=") && totalSize > 0) {
            val (start, end) = parseRange(rangeHeader, totalSize)
            val len = (end - start + 1).coerceAtLeast(0L)
            val hdr = buildString {
                append("HTTP/1.1 206 Partial Content\r\n")
                append("Content-Type: ").append(mime).append("\r\n")
                append("Content-Length: ").append(len).append("\r\n")
                append("Content-Range: bytes ").append(start).append('-').append(end).append('/').append(totalSize).append("\r\n")
                append("Accept-Ranges: bytes\r\n")
                append("Connection: close\r\n\r\n")
            }
            out.write(hdr.toByteArray(Charsets.US_ASCII))
            if (!headOnly && len > 0) {
                RandomAccessFile(file, "r").use { raf ->
                    raf.seek(start)
                    val buf = ByteArray(65536)
                    var rem = len
                    while (rem > 0) {
                        val n = raf.read(buf, 0, minOf(buf.size.toLong(), rem).toInt())
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        rem -= n
                    }
                }
            }
            out.flush()
        } else {
            val hdr = buildString {
                append("HTTP/1.1 200 OK\r\n")
                append("Content-Type: ").append(mime).append("\r\n")
                append("Content-Length: ").append(totalSize).append("\r\n")
                append("Accept-Ranges: bytes\r\n")
                append("Connection: close\r\n\r\n")
            }
            out.write(hdr.toByteArray(Charsets.US_ASCII))
            if (!headOnly) {
                FileInputStream(file).use { fis -> fis.copyTo(out, 65536) }
            }
            out.flush()
        }
    }

    private fun resolveContentLength(context: Context, uri: Uri, fallback: Long): Long {
        try {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                if (afd.length >= 0) return afd.length
            }
        } catch (_: Exception) {}
        try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.SIZE)
                    if (idx >= 0 && !c.isNull(idx)) {
                        val sz = c.getLong(idx)
                        if (sz > 0) return sz
                    }
                }
            }
        } catch (_: Exception) {}
        return fallback
    }

    private fun parseRange(header: String, total: Long): Pair<Long, Long> {
        val spec = header.removePrefix("bytes=").substringBefore(',').trim()
        val parts = spec.split('-', limit = 2)
        val start = parts.getOrNull(0)?.trim()?.toLongOrNull() ?: 0L
        val end = parts.getOrNull(1)?.trim()?.toLongOrNull() ?: (total - 1)
        val safeStart = start.coerceIn(0L, maxOf(0L, total - 1))
        val safeEnd = end.coerceIn(safeStart, maxOf(safeStart, total - 1))
        return safeStart to safeEnd
    }

    private fun skipFully(inp: InputStream, bytes: Long) {
        var remaining = bytes
        val skipBuf = ByteArray(8192)
        while (remaining > 0) {
            val skipped = inp.skip(remaining)
            if (skipped > 0) {
                remaining -= skipped
            } else {
                val n = inp.read(skipBuf, 0, minOf(skipBuf.size.toLong(), remaining).toInt())
                if (n <= 0) break
                remaining -= n
            }
        }
    }

    private fun copyFixed(inp: InputStream, out: BufferedOutputStream, count: Long) {
        val buf = ByteArray(65536)
        var rem = count
        while (rem > 0) {
            val n = inp.read(buf, 0, minOf(buf.size.toLong(), rem).toInt())
            if (n <= 0) break
            out.write(buf, 0, n)
            rem -= n
        }
    }

    private fun inferExt(song: Song): String {
        val fromName = song.fileName.substringAfterLast('.', "").lowercase(Locale.US)
        if (fromName in setOf("mp3", "m4a", "aac", "flac", "ogg", "wav", "wma", "opus")) return fromName
        return when (song.mimeType?.lowercase(Locale.US)) {
            "audio/mp4", "audio/m4a" -> "m4a"
            "audio/flac", "audio/x-flac" -> "flac"
            "audio/ogg", "application/ogg" -> "ogg"
            "audio/wav", "audio/x-wav" -> "wav"
            "audio/aac" -> "aac"
            else -> "mp3"
        }
    }

    private fun inferMime(song: Song): String {
        song.mimeType?.takeIf { it.startsWith("audio/") }?.let { return it }
        return when (inferExt(song)) {
            "mp3" -> "audio/mpeg"
            "m4a" -> "audio/mp4"
            "aac" -> "audio/aac"
            "flac" -> "audio/flac"
            "ogg" -> "audio/ogg"
            "wav" -> "audio/wav"
            "wma" -> "audio/x-ms-wma"
            else -> "audio/mpeg"
        }
    }

    private fun sendJson(out: BufferedOutputStream, code: Int, reason: String, bodyObj: Any) {
        val bytes = gson.toJson(bodyObj).toByteArray(Charsets.UTF_8)
        sendStatus(out, code, reason, "application/json; charset=utf-8", bytes, headOnly = false)
    }

    private fun sendStatus(
        out: BufferedOutputStream,
        code: Int,
        reason: String,
        contentType: String,
        body: ByteArray,
        headOnly: Boolean,
        extraHeaders: Map<String, String> = emptyMap()
    ) {
        val hdr = buildString {
            append("HTTP/1.1 ").append(code).append(' ').append(reason).append("\r\n")
            append("Content-Type: ").append(contentType).append("\r\n")
            append("Content-Length: ").append(body.size).append("\r\n")
            for ((k, v) in extraHeaders) append(k).append(": ").append(v).append("\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(hdr.toByteArray(Charsets.US_ASCII))
        if (!headOnly && body.isNotEmpty()) out.write(body)
        out.flush()
    }

    private fun readBodyBytes(inp: InputStream, contentLength: Int): ByteArray {
        val buf = ByteArray(contentLength)
        var read = 0
        while (read < contentLength) {
            val r = inp.read(buf, read, contentLength - read)
            if (r <= 0) break
            read += r
        }
        return if (read == contentLength) buf else buf.copyOf(read)
    }

    private fun streamBodyToFile(inp: InputStream, contentLength: Long, destFile: File): Long {
        val buf = ByteArray(65536)
        var rem = contentLength
        var total = 0L
        FileOutputStream(destFile).use { fos ->
            while (rem > 0L) {
                val toRead = minOf(buf.size.toLong(), rem).toInt()
                val n = inp.read(buf, 0, toRead)
                if (n <= 0) break
                fos.write(buf, 0, n)
                total += n
                rem -= n
            }
            fos.flush()
        }
        return total
    }

    private fun readLineAscii(inp: InputStream): String? {
        val baos = ByteArrayOutputStream(128)
        var b = inp.read()
        if (b == -1) return null
        while (b != -1) {
            if (b == 10) break
            if (b != 13) baos.write(b)
            b = inp.read()
        }
        return baos.toString("UTF-8")
    }

    private fun parseQuery(q: String): Map<String, String> {
        val map = HashMap<String, String>()
        for (pair in q.split('&')) {
            if (pair.isEmpty()) continue
            val idx = pair.indexOf('=')
            val k = if (idx >= 0) Uri.decode(pair.substring(0, idx)) else Uri.decode(pair)
            val v = if (idx >= 0) Uri.decode(pair.substring(idx + 1)) else ""
            map[k] = v
        }
        return map
    }

    fun getLocalIpv4Address(): String {
        return try {
            val ifaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            val candidates = mutableListOf<Pair<Int, String>>()
            for (iface in ifaces) {
                if (!iface.isUp || iface.isLoopback) continue
                val name = iface.name.lowercase(Locale.US)
                val score = when {
                    name.startsWith("wlan") -> 100
                    name.startsWith("eth") -> 90
                    name.startsWith("ap") -> 80
                    name.startsWith("tun") || name.startsWith("rmnet") || name.startsWith("ccmni") -> 10
                    else -> 50
                }
                for (addr in iface.inetAddresses.toList()) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val host = addr.hostAddress ?: continue
                        if (host.startsWith("127.")) continue
                        val siteBoost = if (addr.isSiteLocalAddress) 10 else 0
                        candidates.add((score + siteBoost) to host)
                    }
                }
            }
            candidates.maxByOrNull { it.first }?.second ?: ""
        } catch (_: Exception) {
            ""
        }
    }
}

package com.mp3tify.data.repository

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import com.mp3tify.backup.BackupUriManager
import com.mp3tify.data.db.Mp3tifyDatabase
import com.mp3tify.data.model.Playlist
import com.mp3tify.data.model.PlaylistSong
import com.mp3tify.data.model.Song
import com.mp3tify.data.model.displayArtist
import com.mp3tify.util.Fingerprinter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest

class Repository private constructor(private val context: Context) {

    companion object {
        /** The default playlist is protected: it can never be renamed or deleted. */
        const val FAVORITES_NAME = "Favoritos"

        val libraryRevision = java.util.concurrent.atomic.AtomicLong(0L)

        @Volatile
        private var instance: Repository? = null

        fun init(context: Context) {
            if (instance == null) {
                synchronized(this) {
                    if (instance == null) {
                        instance = Repository(context.applicationContext)
                    }
                }
            }
        }

        fun get(): Repository {
            val i = instance
            if (i == null) {
                throw IllegalStateException("Repository not initialized. Call Repository.init(context) first.")
            }
            return i
        }

        fun get(context: Context): Repository {
            init(context)
            return instance!!
        }
    }

    private val db: Mp3tifyDatabase by lazy { Mp3tifyDatabase.get(context) }
    private val songDao by lazy { db.songDao() }
    private val playlistDao by lazy { db.playlistDao() }

    enum class SortOrder { RECENTLY_ADDED, RECENTLY_PLAYED, TITLE, ARTIST, DURATION }

    data class ImportResult(val added: Int, val duplicates: Int, val total: Int)

    // ------------------------------------------------------------------
    // Observers
    // ------------------------------------------------------------------
    fun observeSongs(): Flow<List<Song>> = songDao.observeAll()

    fun searchSongs(query: String): Flow<List<Song>> = songDao.search(query)

    fun observeSongsSorted(order: SortOrder): Flow<List<Song>> = when (order) {
        SortOrder.RECENTLY_ADDED -> songDao.observeByRecentlyAdded()
        SortOrder.RECENTLY_PLAYED -> songDao.observeByRecentlyPlayed()
        SortOrder.TITLE -> songDao.observeByTitle()
        SortOrder.ARTIST -> songDao.observeByArtist()
        SortOrder.DURATION -> songDao.observeByDuration()
    }

    fun observeFavorites(): Flow<List<Song>> = songDao.observeFavorites()

    /** Canciones reproducidas al menos una vez, ordenadas por última reproducción DESC, limitado a N. */
    fun observeRecentlyPlayed(limit: Int = 20): Flow<List<Song>> = songDao.observeRecentlyPlayed(limit)

    /**
     * Observa artistas agrupados a partir de todas las canciones (#4).
     * Devuelve un Flow de listas ordenadas por nombre de artista (case-insensitive).
     * Cada entrada es ArtistWithSongs(name, songs).
     * El UI filtra los que tienen >1 canción para mostrar en el slider de Artistas.
     */
    fun observeArtistsWithSongs(): Flow<List<ArtistWithSongs>> = songDao.observeAll().map { allSongs ->
        allSongs
            .groupBy { it.displayArtist }
            .map { (artist, songs) -> ArtistWithSongs(name = artist, songs = songs) }
            .sortedBy { it.name.lowercase() }
    }

    /** Data class para el slider de Artistas. */
    data class ArtistWithSongs(
        val name: String,
        val songs: List<Song>
    )

    fun playlistsFlow(): Flow<List<Playlist>> = playlistDao.observeAll()

    fun observePlaylist(playlistId: Long): Flow<Playlist?> = playlistDao.observeById(playlistId)

    fun observePlaylistSongs(playlistId: Long): Flow<List<Song>> =
        playlistDao.observeSongsInPlaylist(playlistId)

    // ------------------------------------------------------------------
    // One-shot reads (used by backup)
    // ------------------------------------------------------------------
    suspend fun allSongs(): List<Song> =
        try { songDao.listAll() } catch (e: Exception) { emptyList() }

    suspend fun songById(id: Long): Song? =
        try { songDao.getById(id) } catch (e: Exception) { null }

    suspend fun allPlaylists(): List<Playlist> =
        try { playlistDao.getAll() } catch (e: Exception) { emptyList() }

    suspend fun playlistEntries(playlistId: Long): List<PlaylistSong> =
        try { playlistDao.getEntries(playlistId) } catch (e: Exception) { emptyList() }

    // CRITICAL (v2.5.13 UI): retorna los IDs de playlists que contienen la canción
    // dada. Usado por LibraryScreen para marcar visualmente (borde + ▷) las
    // playlists que están sonando actualmente. Si songId <= 0, retorna lista vacía.
    suspend fun playlistIdsForSong(songId: Long): List<Long> =
        try {
            if (songId <= 0L) emptyList()
            else playlistDao.playlistIdsForSong(songId)
        } catch (e: Exception) { emptyList() }

    suspend fun insertSong(song: Song): Long =
        try { songDao.insert(song) } catch (e: Exception) { -1L }

    // ------------------------------------------------------------------
    // Mutations
    // ------------------------------------------------------------------
    private fun notifyLibraryChanged() {
        libraryRevision.incrementAndGet()
        com.mp3tify.remote.PcRemoteClient.wakeSync()
    }

    /**
     * CRITICAL: try/catch ONLY — this must NEVER wipe the database.
     * Also syncs the toggle to the special "Favoritos" playlist.
     */
    suspend fun setFavorite(songId: Long, fav: Boolean) {
        try {
            songDao.setFavorite(songId, fav)
            val favPl = playlistDao.getByName(FAVORITES_NAME)
            if (favPl != null) {
                if (fav) playlistDao.addSongsToPlaylist(favPl.id, listOf(songId))
                else playlistDao.removeSong(favPl.id, songId)
            }
            notifyLibraryChanged()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    suspend fun toggleFavorite(song: Song) {
        try {
            val newState = !song.isFavorite
            songDao.setFavorite(song.id, newState)
            val fav = playlistDao.getByName(FAVORITES_NAME)
            if (fav != null) {
                if (newState) {
                    playlistDao.addSongsToPlaylist(fav.id, listOf(song.id))
                } else {
                    playlistDao.removeSong(fav.id, song.id)
                }
            }
            notifyLibraryChanged()
        } catch (e: Exception) {
            // CRITICAL: never wipe the DB here. Log and continue.
            e.printStackTrace()
        }
    }

    suspend fun recordPlay(songId: Long) {
        try {
            songDao.setLastPlayedAt(songId, System.currentTimeMillis())
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    suspend fun deleteSongById(songId: Long) {
        try {
            songDao.deleteById(songId)
            notifyLibraryChanged()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    suspend fun updateSongInfo(songId: Long, title: String?, artist: String?, album: String?) {
        try {
            songDao.updateInfo(songId, title, artist, album)
            notifyLibraryChanged()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    suspend fun updateSongInfoFromPc(
        songId: Long,
        title: String?,
        artist: String?,
        album: String?,
        genre: String?,
        artUri: String?
    ): Song? {
        return try {
            songDao.updateInfoAndArt(songId, title, artist, album, genre, artUri)
            val updated = songDao.getById(songId)
            if (updated != null) {
                com.mp3tify.playback.PlaybackController.updateSongMetadataInMemory(updated)
            }
            notifyLibraryChanged()
            updated
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    suspend fun updateMovedSong(songId: Long, filePath: String, fileName: String) {
        try { songDao.getById(songId)?.let { songDao.update(it.copy(filePath = filePath, fileName = fileName)) } } catch (e: Exception) { e.printStackTrace() }
    }

    suspend fun updateSongPaths(songId: Long, filePath: String, artUri: String?) {
        try {
            songDao.updateSongPaths(songId, filePath, artUri)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    suspend fun createPlaylist(name: String, description: String? = null, folderUri: String? = null): Long {
        return try {
            val now = System.currentTimeMillis()
            val newId = playlistDao.insert(
                Playlist(
                    name = name,
                    description = description,
                    createdAt = now,
                    updatedAt = now,
                    folderUri = folderUri
                )
            )
            notifyLibraryChanged()
            newId
        } catch (e: Exception) {
            e.printStackTrace()
            -1L
        }
    }

    suspend fun renamePlaylist(playlistId: Long, newName: String) {
        try {
            val pl = playlistDao.getById(playlistId) ?: return
            if (pl.name == FAVORITES_NAME) return // protected
            playlistDao.update(pl.copy(name = newName, updatedAt = System.currentTimeMillis()))
            notifyLibraryChanged()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    suspend fun deletePlaylist(playlistId: Long) {
        try {
            val pl = playlistDao.getById(playlistId) ?: return
            if (pl.name == FAVORITES_NAME) return // protected
            playlistDao.deleteById(playlistId)
            notifyLibraryChanged()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    suspend fun addSongsToPlaylist(playlistId: Long, songIds: List<Long>) {
        try {
            playlistDao.addSongsToPlaylist(playlistId, songIds)
            notifyLibraryChanged()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    suspend fun removeSongFromPlaylist(playlistId: Long, songId: Long) {
        try {
            playlistDao.removeSong(playlistId, songId)
            notifyLibraryChanged()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    suspend fun setPlaylistFolder(playlistId: Long, folderUri: String) {
        try {
            val pl = playlistDao.getById(playlistId) ?: return
            playlistDao.update(pl.copy(folderUri = folderUri, updatedAt = System.currentTimeMillis()))
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    /**
     * Migracion one-time (v2.5.6): mueve las portadas existentes de cacheDir/art
     * (borrable por la hibernacion de apps sin uso de Android y por limpieza de
     * storage) a filesDir/art (persistente). Tambien actualiza los artUri de la DB
     * que apuntaban a la ubicacion vieja.
     *
     * La hibernacion de Android ("Pausar actividad en la app si no se usa") borra
     * los archivos temporales = cacheDir completo = portadas desaparecidas. Con
     * filesDir, las portadas sobreviven a la hibernacion.
     *
     * Se llama desde MP3tifyApp.onCreate una sola vez (marca en mp3tify_meta).
     */
    suspend fun migrateArtToFilesDir() {
        try {
            val oldDir = File(context.cacheDir, "art")
            val newDir = File(context.filesDir, "art")
            if (!oldDir.exists() || oldDir.listFiles().isNullOrEmpty()) return
            if (!newDir.exists()) newDir.mkdirs()

            // 1. Copiar archivos que existan en la ubicacion vieja a la nueva
            val nameToNewPath = mutableMapOf<String, String>()
            oldDir.listFiles()?.forEach { file ->
                try {
                    val target = File(newDir, file.name)
                    if (!target.exists()) {
                        file.copyTo(target, overwrite = false)
                    }
                    nameToNewPath[file.name] = target.absolutePath
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }

            // 2. Actualizar artUri en la DB para las canciones que apuntaban a cacheDir
            val songs = songDao.listAll()
            val oldPrefix = oldDir.absolutePath
            songs.forEach { song ->
                try {
                    val artUri = song.artUri ?: return@forEach
                    if (artUri.startsWith(oldPrefix)) {
                        val fileName = artUri.removePrefix("$oldPrefix/")
                        val newPath = nameToNewPath[fileName]
                            ?: File(newDir, fileName).absolutePath
                        songDao.updateSongPaths(song.id, song.filePath, newPath)
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    suspend fun ensureDefaultPlaylists() {
        try {
            if (playlistDao.getByName(FAVORITES_NAME) == null) {
                val now = System.currentTimeMillis()
                playlistDao.insert(
                    Playlist(
                        name = FAVORITES_NAME,
                        description = "default",
                        createdAt = now,
                        updatedAt = now
                    )
                )
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    /**
     * CRITICAL (v2.5.24): crea playlists automáticas por género.
     *
     * Lee todas las canciones que tienen campo genre no nulo, las agrupa por
     * género, y para cada género crea una playlist con ese nombre (o usa una
     * existente si ya hay una con ese nombre) y agrega las canciones.
     *
     * Llamado después de importar música (importFolderInternal, importFiles)
     * para que las playlists por género se actualicen automáticamente.
     *
     * Las playlists por género son playlists normales — el usuario puede
     * renombrarlas, agregar/quitar canciones, o borrarlas. Si se borran,
     * se recrean la próxima vez que se importe música.
     */
    suspend fun createGenrePlaylists() {
        try {
            val allSongs = songDao.listAll()
            val songsWithGenre = allSongs.filter { !it.genre.isNullOrBlank() }
            if (songsWithGenre.isEmpty()) return
            // Agrupar por género (case-insensitive para evitar duplicados
            // como "Rock" vs "rock" vs "ROCK").
            val byGenre = songsWithGenre.groupBy { it.genre!!.trim().lowercase() }
            val now = System.currentTimeMillis()
            for ((genreKey, songs) in byGenre) {
                // Usar el nombre original del primer song con ese género
                // (preserva capitalización original del tag).
                val displayName = songs.first().genre!!.trim()
                val existing = playlistDao.getByName(displayName)
                val playlistId = if (existing != null) {
                    existing.id
                } else {
                    playlistDao.insert(
                        Playlist(
                            name = displayName,
                            description = "auto-genre",
                            createdAt = now,
                            updatedAt = now
                        )
                    )
                }
                if (playlistId > 0) {
                    // addSongsToPlaylist hace dedup internamente (no agrega
                    // canciones que ya están en la playlist).
                    playlistDao.addSongsToPlaylist(playlistId, songs.map { it.id })
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    suspend fun wipeAllUserData() {
        try {
            songDao.deleteAll()
            playlistDao.deleteAllEntries()
            playlistDao.deleteAllExcept(FAVORITES_NAME)
            ensureDefaultPlaylists()
            try { File(context.cacheDir, "art").listFiles()?.forEach { it.delete() } } catch (e: Exception) {}
            try { File(context.filesDir, "art").listFiles()?.forEach { it.delete() } } catch (e: Exception) {}
            try { File(context.cacheDir, "lyrics").listFiles()?.forEach { it.delete() } } catch (e: Exception) {}
            try { com.mp3tify.ui.components.AlbumArtCache.clear() } catch (e: Exception) {}
        } catch (e: Exception) { e.printStackTrace() }
    }

    suspend fun hasUserData(): Boolean {
        return try {
            songDao.count() > 0 || playlistDao.getAll().any { it.name != FAVORITES_NAME }
        } catch (e: Exception) { false }
    }

    // ------------------------------------------------------------------
    // Folder import (SAF tree walk + 4-level dedup)
    // ------------------------------------------------------------------

    suspend fun importFromFolder(folderUriString: String, onProgress: (Int) -> Unit = {}): ImportResult =
        importFolderInternal(folderUriString, null, onProgress)

    suspend fun importFolderIntoPlaylist(folderUriString: String, playlistId: Long, onProgress: (Int) -> Unit = {}): ImportResult =
        importFolderInternal(folderUriString, playlistId, onProgress)

    /**
     * Escanea una carpeta raiz y devuelve las subcarpetas que contienen al menos
     * un archivo de audio. NO recorre recursivamente (solo hijos directos).
     *
     * Usado por el dialog "Crear playlist por subcarpeta": cuando el usuario
     * selecciona una carpeta con subcarpetas, preguntamos si quiere crear una
     * playlist por cada subcarpeta con audio.
     *
     * @return lista de (subfolderName, subfolderUriString) para subcarpetas con audio
     */
    suspend fun findSubfoldersWithAudio(folderUriString: String): List<Pair<String, String>> =
        withContext(Dispatchers.IO) {
            val result = mutableListOf<Pair<String, String>>()
            try {
                val tree = DocumentFile.fromTreeUri(context, Uri.parse(folderUriString)) ?: return@withContext emptyList()
                for (child in tree.listFiles()) {
                    if (child.isDirectory) {
                        // Verificar si esta subcarpeta tiene al menos un archivo de audio (directo o recursivo)
                        val hasAudio = mutableListOf<DocumentFile>()
                        walkTree(child, hasAudio, 0)
                        if (hasAudio.any { isAudioFile(it) }) {
                            val name = child.name ?: "Subcarpeta"
                            result.add(name to child.uri.toString())
                        }
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
            result
        }

    /**
     * Importa una carpeta raiz creando una playlist por cada subcarpeta que tenga audio.
     * La carpeta raiz tambien se importa a la biblioteca general.
     *
     * Cada playlist se llama como la subcarpeta (capitalizada) y contiene las canciones
     * de esa subcarpeta. Si ya existe una playlist con ese nombre, se le agrega "(2)" etc.
     *
     * @param folderUriString URI de la carpeta raiz seleccionada
     * @param subfolders lista de (name, uri) devuelta por findSubfoldersWithAudio
     * @return total de canciones agregadas a la biblioteca
     */
    suspend fun importFolderWithSubPlaylists(
        folderUriString: String,
        subfolders: List<Pair<String, String>>,
        onProgress: (Int) -> Unit = {}
    ): Int = withContext(Dispatchers.IO) {
        var totalAdded = 0
        try {
            // 1. Importar toda la carpeta a la biblioteca general (incluye subcarpetas)
            val rw = if (subfolders.isNotEmpty()) 85 else 100
            val rootResult = importFolderInternal(folderUriString, null) { pr -> onProgress(((pr * rw) / 100).coerceIn(0, rw)) }
            totalAdded += rootResult.added
            val sn = subfolders.size
            for ((si, pair) in subfolders.withIndex()) {
                val (rawName, subUri) = pair
                try {
                    // Capitalizar primera letra
                    val capitalizedName = if (rawName.isNotEmpty()) {
                        rawName.substring(0, 1).uppercase() + rawName.substring(1)
                    } else rawName
                    // Crear playlist (dedup de nombre: si existe, append (2), (3), etc.)
                    val uniqueName = ensureUniquePlaylistName(capitalizedName)
                    val playlistId = createPlaylist(uniqueName, description = "from-folder", folderUri = subUri)
                    // Importar solo esta subcarpeta a la playlist recien creada
                    importFolderInternal(subUri, playlistId) { sp -> onProgress((85 + (((si * 100 + sp) * 15) / (sn * 100))).coerceIn(85, 100)) }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        totalAdded
    }

    /** Devuelve un nombre de playlist unico. Si "Rock" existe, devuelve "Rock (2)", etc. */
    private suspend fun ensureUniquePlaylistName(baseName: String): String {
        var name = baseName
        var suffix = 2
        while (playlistDao.getByName(name) != null) {
            name = "$baseName ($suffix)"
            suffix++
        }
        return name
    }

    /**
     * Importa URIs individuales (GetMultipleContent) a la library y opcionalmente a un playlist.
     */
    suspend fun importFiles(uris: List<String>, targetPlaylistId: Long? = null, onProgress: (Int) -> Unit = {}): ImportResult =
        withContext(Dispatchers.IO) {
            var added = 0; var duplicates = 0; var total = uris.size
            val playlistAttachIds = mutableListOf<Long>()
            try {
                val existing = songDao.listAll()
                val existingByPath = existing.associateBy { it.filePath }
                val knownPaths = existing.map { it.filePath }.toHashSet()
                val knownMeta = existing.map {
                    "${(it.title ?: "").lowercase()}|${(it.artist ?: "").lowercase()}|${it.durationMs / 2000}"
                }.toHashSet()
                // CRITICAL FIX (portadas borradas por hibernacion de Android): mover el cache
                    // de portadas de cacheDir (borrable por el sistema: "borrar archivos
                    // temporales" de la hibernacion de apps sin uso, o limpieza por
                    // storage bajo) a filesDir (persistente, solo se borra al desinstalar
                    // o con "borrar datos"). Asi las portadas sobreviven.
                    val artDir = File(context.filesDir, "art"); if (!artDir.exists()) artDir.mkdirs()
                var lastPct = -1
                for ((idx, uriStr) in uris.withIndex()) {
                    try {
                        val df = DocumentFile.fromSingleUri(context, Uri.parse(uriStr)) ?: continue
                        if (!isAudioFile(df)) continue
                        if (knownPaths.contains(uriStr)) {
                            duplicates++; existingByPath[uriStr]?.let { playlistAttachIds.add(it.id) }; continue
                        }
                        val retriever = MediaMetadataRetriever()
                        val song = buildSong(df, uriStr, df.name ?: uriStr, df.length(), retriever, artDir)
                        try { retriever.release() } catch (_: Exception) {}
                        if (song == null) { duplicates++; continue }
                        val metaKey = "${(song.title ?: "").lowercase()}|${(song.artist ?: "").lowercase()}|${song.durationMs / 2000}"
                        if (knownMeta.contains(metaKey)) {
                            duplicates++
                            existing.firstOrNull { "${(it.title ?: "").lowercase()}|${(it.artist ?: "").lowercase()}|${it.durationMs / 2000}" == metaKey }?.let { playlistAttachIds.add(it.id) }
                            continue
                        }
                        val newId = songDao.insert(song)
                        if (newId > 0) {
                            added++; playlistAttachIds.add(newId); knownPaths.add(uriStr); knownMeta.add(metaKey)
                        } else {
                            duplicates++; songDao.getByPath(uriStr)?.let { playlistAttachIds.add(it.id) }
                        }
                    } catch (e: Exception) { e.printStackTrace() } finally {
                        if (total > 0) { val pct = (((idx + 1) * 100) / total).coerceIn(1, 100); if (pct != lastPct) { lastPct = pct; onProgress(pct) } }
                    }
                }
                onProgress(100)
                if (targetPlaylistId != null && playlistAttachIds.isNotEmpty()) {
                    playlistDao.addSongsToPlaylist(targetPlaylistId, playlistAttachIds.toSet().toList())
                }
            } catch (e: Exception) { e.printStackTrace() }
            // CRITICAL (v2.5.24): crear playlists automáticas por género después de importar.
            // CRITICAL (v2.5.31): createGenrePlaylists desactivado por solicitud
            // del dev — 'se hace mucho desorden'. Las playlists por género existentes
            // no se borran, pero no se crean nuevas al importar.
            // if (added > 0) createGenrePlaylists()
            ImportResult(added, duplicates, total)
        }

    private suspend fun importFolderInternal(folderUriString: String, targetPlaylistId: Long?, onProgress: (Int) -> Unit = {}): ImportResult =
        withContext(Dispatchers.IO) {
            var added = 0; var duplicates = 0; var total = 0
            val playlistAttachIds = mutableListOf<Long>()
            try {
                val tree = DocumentFile.fromTreeUri(context, Uri.parse(folderUriString))
                if (tree != null) {
                    onProgress(2)
                    val files = mutableListOf<DocumentFile>(); walkTree(tree, files, 0)
                    val audio = files.filter { isAudioFile(it) }; total = audio.size
                    onProgress(if (total == 0) 100 else 5)
                    val existing = songDao.listAll()
                    val existingByPath = existing.associateBy { it.filePath }
                    val knownPaths = existing.map { it.filePath }.toHashSet()
                    val knownNameSize = existing.map { "${it.fileName.lowercase()}|${it.fileSize}" }.toHashSet()
                    val knownMeta = existing.map {
                        "${(it.title ?: "").lowercase()}|${(it.artist ?: "").lowercase()}|${it.durationMs / 2000}"
                    }.toHashSet()
                    val knownFps = existing.mapNotNull { it.fingerprint }.toHashSet()
                    // CRITICAL FIX (portadas borradas por hibernacion de Android): mover el cache
                    // de portadas de cacheDir (borrable por el sistema: "borrar archivos
                    // temporales" de la hibernacion de apps sin uso, o limpieza por
                    // storage bajo) a filesDir (persistente, solo se borra al desinstalar
                    // o con "borrar datos"). Asi las portadas sobreviven.
                    val artDir = File(context.filesDir, "art"); if (!artDir.exists()) artDir.mkdirs()
                    var lastPct = 5
                    for ((idx, df) in audio.withIndex()) {
                        try {
                            val uriStr = df.uri.toString(); val fileName = df.name ?: uriStr; val fileSize = df.length()
                            if (knownPaths.contains(uriStr)) {
                                duplicates++; existingByPath[uriStr]?.let { playlistAttachIds.add(it.id) }; continue
                            }
                            if (knownNameSize.contains("${fileName.lowercase()}|$fileSize")) {
                                duplicates++
                                existing.firstOrNull { "${it.fileName.lowercase()}|${it.fileSize}" == "${fileName.lowercase()}|$fileSize" }?.let { playlistAttachIds.add(it.id); knownPaths.add(it.filePath) }
                                continue
                            }
                            val retriever = MediaMetadataRetriever()
                            val song = buildSong(df, uriStr, fileName, fileSize, retriever, artDir)
                            try { retriever.release() } catch (_: Exception) {}
                            if (song == null) { duplicates++; continue }
                            val metaKey = "${(song.title ?: "").lowercase()}|${(song.artist ?: "").lowercase()}|${song.durationMs / 2000}"
                            if (knownMeta.contains(metaKey)) {
                                duplicates++
                                existing.firstOrNull { "${(it.title ?: "").lowercase()}|${(it.artist ?: "").lowercase()}|${it.durationMs / 2000}" == metaKey }?.let { playlistAttachIds.add(it.id) }
                                continue
                            }
                            val fp = song.fingerprint
                            if (fp != null && knownFps.contains(fp)) {
                                duplicates++
                                existing.firstOrNull { it.fingerprint == fp }?.let { playlistAttachIds.add(it.id) }
                                continue
                            }
                            val newId = songDao.insert(song)
                            if (newId > 0) {
                                added++; playlistAttachIds.add(newId); knownPaths.add(uriStr)
                                knownNameSize.add("${fileName.lowercase()}|$fileSize"); knownMeta.add(metaKey)
                                if (fp != null) knownFps.add(fp)
                            } else {
                                duplicates++; songDao.getByPath(uriStr)?.let { playlistAttachIds.add(it.id) }
                            }
                        } catch (e: Exception) { e.printStackTrace() } finally {
                            if (total > 0) { val pct = (5 + (((idx + 1) * 95) / total)).coerceIn(5, 100); if (pct != lastPct) { lastPct = pct; onProgress(pct) } }
                        }
                    }
                    onProgress(100)
                    if (targetPlaylistId != null && playlistAttachIds.isNotEmpty()) {
                        playlistDao.addSongsToPlaylist(targetPlaylistId, playlistAttachIds.toSet().toList())
                    }
                }
            } catch (e: Exception) { e.printStackTrace() }
            // CRITICAL (v2.5.24): crear playlists automáticas por género después de importar.
            // CRITICAL (v2.5.31): createGenrePlaylists desactivado por solicitud
            // del dev — 'se hace mucho desorden'. Las playlists por género existentes
            // no se borran, pero no se crean nuevas al importar.
            // if (added > 0) createGenrePlaylists()
            ImportResult(added, duplicates, total)
        }

    suspend fun importLocalAudioToFolder(
        destTreeUri: Uri,
        fileName: String,
        mimeType: String?,
        sourceFile: File
    ): Song? = withContext(Dispatchers.IO) {
        try {
            if (!sourceFile.exists() || sourceFile.length() <= 0L) return@withContext null
            BackupUriManager.saveTreeUri(context, destTreeUri)
            val destTree = DocumentFile.fromTreeUri(context, destTreeUri) ?: return@withContext null
            val cleanName = fileName.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "track_${System.currentTimeMillis()}.mp3" }
            val targetName = SongFileOps.uniqueName(destTree, cleanName)
            val parentDoc = DocumentsContract.buildDocumentUriUsingTree(
                destTreeUri,
                DocumentsContract.getTreeDocumentId(destTreeUri)
            ) ?: return@withContext null
            val ext = cleanName.substringAfterLast('.', "").lowercase()
            val resolvedMime = mimeType?.takeIf { it.startsWith("audio/") } ?: when (ext) {
                "m4a" -> "audio/mp4"
                "aac" -> "audio/aac"
                "flac" -> "audio/flac"
                "ogg" -> "audio/ogg"
                "wav" -> "audio/wav"
                "opus" -> "audio/opus"
                else -> "audio/mpeg"
            }
            val created = DocumentsContract.createDocument(
                context.contentResolver,
                parentDoc,
                resolvedMime,
                targetName
            ) ?: return@withContext null
            var copied = 0L
            try {
                val out = context.contentResolver.openOutputStream(created)
                    ?: throw IllegalStateException("Output stream null")
                FileInputStream(sourceFile).use { inp ->
                    out.use { o ->
                        copied = inp.copyTo(o, 32768)
                        o.flush()
                    }
                }
                if (copied <= 0L) throw IllegalStateException("Empty copy")
            } catch (e: Exception) {
                try { DocumentsContract.deleteDocument(context.contentResolver, created) } catch (_: Exception) {}
                return@withContext null
            }
            val createdDf = DocumentFile.fromSingleUri(context, created) ?: return@withContext null
            val actualName = createdDf.name ?: targetName
            val actualSize = sourceFile.length()
            val artDir = File(context.filesDir, "art"); if (!artDir.exists()) artDir.mkdirs()
            val retriever = MediaMetadataRetriever()
            val built = buildSong(createdDf, created.toString(), actualName, actualSize, retriever, artDir)
            try { retriever.release() } catch (_: Exception) {}
            val songToInsert = built ?: Song(
                filePath = created.toString(),
                fileName = actualName,
                fileSize = actualSize,
                title = actualName.substringBeforeLast('.').ifBlank { actualName },
                durationMs = 1L,
                mimeType = resolvedMime,
                dateAddedSec = System.currentTimeMillis() / 1000,
                lastModified = createdDf.lastModified()
            )
            val newId = songDao.insert(songToInsert)
            val finalSong = if (newId > 0L) songToInsert.copy(id = newId) else (songDao.getByPath(created.toString()) ?: songToInsert)
            notifyLibraryChanged()
            finalSong
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    private fun extractFolderId(uri: Uri): String? {
        return try {
            val docId = if (DocumentsContract.isDocumentUri(context, uri)) {
                DocumentsContract.getDocumentId(uri)
            } else {
                DocumentsContract.getTreeDocumentId(uri)
            }
            docId?.trimEnd('/')?.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            try {
                DocumentsContract.getTreeDocumentId(uri)?.trimEnd('/')?.takeIf { it.isNotBlank() }
            } catch (_: Exception) {
                null
            }
        }
    }

    private fun extractParentFolderId(fileUriString: String): String? {
        return try {
            val docId = DocumentsContract.getDocumentId(Uri.parse(fileUriString))
            val slashIdx = docId.lastIndexOf('/')
            if (slashIdx > 0) {
                docId.substring(0, slashIdx).trimEnd('/')
            } else {
                val colonIdx = docId.indexOf(':')
                if (colonIdx >= 0) docId.substring(0, colonIdx + 1) else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun matchesFolderId(destFolderId: String, candidateFolderId: String): Boolean {
        return destFolderId.equals(candidateFolderId, ignoreCase = true) ||
            destFolderId.startsWith("$candidateFolderId/", ignoreCase = true)
    }

    /**
     * Si la carpeta destino corresponde a una o más listas de reproducción (por folderUri
     * explícito o por carpeta de origen de sus canciones), agrega automáticamente la canción.
     * Devuelve los nombres de las listas donde se agregó.
     */
    suspend fun addSongToMatchingFolderPlaylists(destTreeUri: Uri, songId: Long): List<String> = withContext(Dispatchers.IO) {
        if (songId <= 0L) return@withContext emptyList()
        val destFolderId = extractFolderId(destTreeUri) ?: return@withContext emptyList()
        val destFolderName = try {
            DocumentFile.fromTreeUri(context, destTreeUri)?.name
        } catch (_: Exception) {
            null
        } ?: destFolderId.substringAfterLast('/').substringAfterLast(':')

        val matchedNames = mutableListOf<String>()
        try {
            val playlists = playlistDao.getAll().filter { it.name != FAVORITES_NAME }
            for (pl in playlists) {
                var matched = false
                if (!pl.folderUri.isNullOrBlank()) {
                    val plFolderId = extractFolderId(Uri.parse(pl.folderUri))
                    if (plFolderId != null && matchesFolderId(destFolderId, plFolderId)) {
                        matched = true
                    }
                } else {
                    val paths = playlistDao.getSongPaths(pl.id)
                    val parentFolders = paths.mapNotNull { extractParentFolderId(it) }.distinct()
                    if (pl.description == "from-folder") {
                        matched = parentFolders.any { matchesFolderId(destFolderId, it) } ||
                            (paths.isEmpty() && destFolderName.isNotBlank() && pl.name.equals(destFolderName, ignoreCase = true))
                    } else if (paths.isNotEmpty()) {
                        val allInDest = parentFolders.isNotEmpty() && parentFolders.all { matchesFolderId(destFolderId, it) }
                        if (allInDest && (paths.size >= 2 || (destFolderName.isNotBlank() && pl.name.equals(destFolderName, ignoreCase = true)))) {
                            matched = true
                        }
                    }
                }

                if (matched) {
                    playlistDao.addSongsToPlaylist(pl.id, listOf(songId))
                    if (pl.folderUri.isNullOrBlank() && (pl.description == "from-folder" || (destFolderName.isNotBlank() && pl.name.equals(destFolderName, ignoreCase = true)))) {
                        playlistDao.update(pl.copy(folderUri = destTreeUri.toString(), updatedAt = System.currentTimeMillis()))
                    }
                    matchedNames.add(pl.name)
                }
            }
            if (matchedNames.isNotEmpty()) {
                notifyLibraryChanged()
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        matchedNames.distinct()
    }

    /** Reads metadata + embedded art + fingerprint. Returns null if the file is rejected. */
    private fun buildSong(
        df: DocumentFile,
        uriStr: String,
        fileName: String,
        fileSize: Long,
        retriever: MediaMetadataRetriever,
        artDir: File
    ): Song? {
        return try {
            retriever.setDataSource(context, df.uri)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            // Reject silence/broken files.
            if (durationMs <= 0) return null

            val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?: fileName.substringBeforeLast('.')
            val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
            val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
            val trackNo = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)
                ?.substringBefore('/')?.toIntOrNull()
            val year = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR)?.toIntOrNull()
            val mime = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE) ?: df.type
            // CRITICAL (v2.5.24): extraer género de los metadatos del archivo.
            // Se usa para crear playlists automáticas por género en
            // Repository.createGenrePlaylists(). Algunos archivos pueden no
            // tener género en sus tags — en ese caso queda null y la canción
            // no se agrega a ninguna playlist de género.
            val genre = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)

            // Embedded art → cacheDir/art/art_{hash}.jpg
            var artUri: String? = null
            val art = try {
                retriever.embeddedPicture
            } catch (e: Exception) {
                null
            }
            if (art != null && art.isNotEmpty()) {
                try {
                    val artFile = File(artDir, "art_${pathHash(uriStr)}.jpg")
                    if (!artFile.exists()) {
                        FileOutputStream(artFile).use { it.write(art) }
                    }
                    artUri = artFile.absolutePath
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }

            val fingerprint = try {
                context.contentResolver.openInputStream(df.uri)?.use {
                    Fingerprinter.fromStream(it, fileSize)
                }
            } catch (e: Exception) {
                null
            }

            Song(
                filePath = uriStr,
                fileName = fileName,
                fileSize = fileSize,
                title = title,
                artist = artist,
                album = album,
                durationMs = durationMs,
                trackNo = trackNo,
                year = year,
                mimeType = mime,
                dateAddedSec = System.currentTimeMillis() / 1000,
                fingerprint = fingerprint,
                artUri = artUri,
                lastModified = df.lastModified(),
                genre = genre  // CRITICAL (v2.5.24): género para playlists automáticas
            )
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    private fun walkTree(root: DocumentFile, out: MutableList<DocumentFile>, depth: Int) {
        if (depth > 8) return
        try {
            for (child in root.listFiles()) {
                if (child.isDirectory) {
                    walkTree(child, out, depth + 1)
                } else {
                    out.add(child)
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun isAudioFile(df: DocumentFile): Boolean {
        val name = df.name?.lowercase() ?: return false
        val type = df.type?.lowercase()
        if (type != null && type.startsWith("audio/")) return true
        return name.endsWith(".mp3") ||
            name.endsWith(".m4a") ||
            name.endsWith(".aac") ||
            name.endsWith(".ogg") ||
            name.endsWith(".wav") ||
            name.endsWith(".flac") ||
            name.endsWith(".opus")
    }

    private fun pathHash(key: String): String {
        return try {
            val md = MessageDigest.getInstance("SHA-1")
            md.digest(key.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
        } catch (e: Exception) {
            key.hashCode().toUInt().toString()
        }
    }
}

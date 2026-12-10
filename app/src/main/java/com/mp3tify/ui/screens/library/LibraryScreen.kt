package com.mp3tify.ui.screens.library

import androidx.compose.foundation.shape.CircleShape
import com.mp3tify.ai.DailyAiPlaylist
import com.mp3tify.ai.PlaylistAiEngine
import com.mp3tify.ui.LocalAppLanguage

import android.content.Intent
import android.content.res.Configuration
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import com.mp3tify.ui.components.AiPlaylistAssistantDialog
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DriveEta
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.documentfile.provider.DocumentFile
import com.mp3tify.data.model.Playlist
import com.mp3tify.data.model.Song
import com.mp3tify.data.model.displayArtist
import com.mp3tify.data.model.displayTitle
import com.mp3tify.data.repository.Repository
import com.mp3tify.playback.PlaybackController
import com.mp3tify.playback.SleepTimerManager
import com.mp3tify.ui.components.AlbumArt
import com.mp3tify.ui.components.CollageCover
import com.mp3tify.ui.components.LivePlayerBar
import com.mp3tify.ui.components.ScrollbarLazyColumn
import com.mp3tify.ui.components.SleepTimerDialog
import com.mp3tify.R
import com.mp3tify.ui.components.AutoHideCountToolbar
import com.mp3tify.ui.components.ScrollJumpButtons
import com.mp3tify.ui.I18n
import com.mp3tify.ui.components.SongFileActionsHost
import com.mp3tify.ui.components.SongRow
import com.mp3tify.ui.t
import com.mp3tify.ui.components.PcLinkDialog
import com.mp3tify.remote.PcRemoteClient
import com.mp3tify.remote.PhoneShareServer
import com.mp3tify.ui.tf
import com.mp3tify.ui.viewmodel.LibraryViewModel
import com.mp3tify.util.Preferences
import kotlinx.coroutines.launch

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenNowPlaying: () -> Unit,
    onOpenPlaylist: (Long) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenDriveMode: () -> Unit,
    onOpenAllSongs: () -> Unit = {},
    onOpenRecommendation: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val vm = remember { LibraryViewModel() }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val currentSongId by PlaybackController.currentSongId.collectAsState()
    val songs by vm.songs.collectAsState()
    val playlists by vm.playlists.collectAsState()
    val artists by vm.artists.collectAsState()
    val recentlyPlayed by vm.recentlyPlayed.collectAsState()
    val selectionMode by vm.selectionMode.collectAsState()
    val selectedIds by vm.selectedIds.collectAsState()
    val importing by vm.importing.collectAsState()
    val importProgress by vm.importProgress.collectAsState()
    val sortOrder by vm.sortOrder.collectAsState()

    // CRITICAL (v2.5.13 UI): canción actualmente sonando + IDs de playlists que la
    // contienen. Se recalcula cuando cambia el currentSong (LaunchedEffect corre en
    // IO via Repository.playlistIdsForSong, query SQL simple).
    var playingPlaylistIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    val repo = remember { Repository.get(context) }
    LaunchedEffect(currentSongId) {
        playingPlaylistIds = currentSongId?.let { id ->
            try { repo.playlistIdsForSong(id).toSet() } catch (_: Exception) { emptySet() }
        } ?: emptySet()
    }

    // CRITICAL (v2.5.13 UI): Favoritos SIEMPRE primero, luego el resto por
    // updatedAt DESC (orden original del DAO). Sin este sort, si el usuario crea
    // o edita una playlist, Favoritos baja de la primera posición porque su
    // updatedAt es viejo.
    val sortedPlaylists = remember(playlists) {
        playlists.sortedWith(
            compareByDescending<Playlist> { it.name == Repository.FAVORITES_NAME }
                .thenByDescending { it.updatedAt }
        )
    }

    var showNewPlaylistDialog by remember { mutableStateOf(false) }
    var showAiPlaylistDialog by remember { mutableStateOf(false) }
    var showAddToPlaylistDialog by remember { mutableStateOf(false) }
    // CRITICAL (v2.5.40): caché síncrona instantánea (sin parpadeo) para vista lista/cuadrícula.
    val libraryViewMode by Preferences.libraryViewModeState.collectAsState()
    val viewMode = remember(libraryViewMode) {
        runCatching { ViewMode.valueOf(libraryViewMode) }.getOrNull() ?: ViewMode.LIST
    }
    var showSleepTimerDialog by remember { mutableStateOf(false) }
    var showPcLinkDialog by remember { mutableStateOf(false) }
    val pcShareState by PhoneShareServer.state.collectAsState()
    val remoteState by PcRemoteClient.state.collectAsState()
    val pcCopyState by PcRemoteClient.copyState.collectAsState()
    var viewingPcLibrary by remember { mutableStateOf(false) }
    var pcSearchQuery by remember { mutableStateOf("") }
    var pcSortOrder by remember { mutableStateOf(Repository.SortOrder.TITLE) }
    var pcSortMenuOpen by remember { mutableStateOf(false) }
    var pcSelectedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var pcSongForOptions by remember { mutableStateOf<Song?>(null) }
    var pendingCopySongs by remember { mutableStateOf<List<Song>>(emptyList()) }

    LaunchedEffect(remoteState.connected) {
        if (!remoteState.connected) {
            viewingPcLibrary = false
            pcSelectedIds = emptySet()
            pcSongForOptions = null
            pcSearchQuery = ""
        } else if (!remoteState.pcLibrarySynced) {
            PcRemoteClient.requestPcLibrarySync()
        }
    }

    LaunchedEffect(pcCopyState.finishedMessage) {
        val msg = pcCopyState.finishedMessage
        if (!msg.isNullOrBlank()) {
            PcRemoteClient.clearCopyFinishedMessage()
            snackbarHostState.showSnackbar(msg)
        }
    }

    val copyPcDestLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        val targets = pendingCopySongs
        pendingCopySongs = emptyList()
        if (uri != null && targets.isNotEmpty()) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            } catch (_: Exception) {}
            PcRemoteClient.startCopySongsToPhone(context, targets, uri)
            pcSelectedIds = emptySet()
        }
    }
    val sleepTimerMinutes by SleepTimerManager.activeMinutes.collectAsState()
    var songForAddToPlaylist by remember { mutableStateOf<Song?>(null) }
    var songToEdit by remember { mutableStateOf<Song?>(null) }
    var songToDelete by remember { mutableStateOf<Song?>(null) }
    var songForOptions by remember { mutableStateOf<Song?>(null) }
    var sortMenuOpen by remember { mutableStateOf(false) }
    // #1 Limpiar pagina principal: la lista completa de canciones esta colapsada
    // por defecto. Tap en el header la expande/colapsa.
    // CRITICAL (v2.5.40): estado persistente abierto/cerrado con lectura instantánea (default true).
    val libraryExpanded by Preferences.allSongsExpandedState.collectAsState()
    val appLang = LocalAppLanguage.current
    val isSpanishUi = appLang == "es" || appLang.isBlank()
    val dailyKey = remember { PlaylistAiEngine.currentDayKey() }
    val dailyRecommendations = remember(songs, isSpanishUi, dailyKey) {
        PlaylistAiEngine.buildDailyRecommendations(
            library = songs,
            spanishUi = isSpanishUi,
            dayKey = dailyKey
        )
    }

    fun onImportDone(result: Repository.ImportResult?) {
        scope.launch {
            val msg = when {
                result == null -> I18n.t("no_results")
                result.added > 0 -> I18n.tf("added_songs", result.added)
                result.total == 0 -> I18n.t("no_music_found")
                else -> I18n.t("all_already")
            }
            snackbarHostState.showSnackbar(msg)
        }
    }

    var showAddMusicDialog by remember { mutableStateOf(false) }
    // #1 Subfolder playlist dialog state — declarar ANTES del pickFolderLauncher
    // porque el callback del launcher usa estas variables.
    var showSubfolderDialog by remember { mutableStateOf(false) }
    var pendingFolderUri by remember { mutableStateOf("") }
    var pendingSubfolders by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }

    val pickFolderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            } catch (e: Exception) {
                e.printStackTrace()
            }
            // #1 Subfolder playlist dialog: escanear subcarpetas antes de importar.
            // Si hay subcarpetas con audio, preguntar si quiere crear una playlist
            // por cada una. Si no hay subcarpetas o el usuario dice que no, importacion
            // normal (todo a la biblioteca).
            scope.launch {
                val subfolders = vm.findSubfoldersWithAudio(uri.toString())
                if (subfolders.isNotEmpty()) {
                    pendingFolderUri = uri.toString()
                    pendingSubfolders = subfolders
                    showSubfolderDialog = true
                } else {
                    vm.importFromFolder(uri.toString()) { result -> onImportDone(result) }
                }
            }
        }
    }

    val pickFilesLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        if (uris.isNotEmpty()) {
            vm.importFiles(uris.map { it.toString() }) { result -> onImportDone(result) }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                // STICKY top bar (Scaffold pins it above the scrolling content).
                // CRITICAL #1: windowInsets explicitos para garantizar que el TopAppBar
                // NO se superponga con la status bar (bateria/hora/wifi) en ningun modelo.
                TopAppBar(
                    title = { Row(verticalAlignment = Alignment.CenterVertically) { Image(painter = painterResource(id = R.drawable.ic_wave_logo), contentDescription = null, modifier = Modifier.size(width = 36.dp, height = 21.dp)); Spacer(Modifier.width(8.dp)); Text(t("app_name"), style = MaterialTheme.typography.titleLarge) } },
                    actions = {
                        val iconBtnMod = if (remoteState.connected) Modifier.size(38.dp) else Modifier
                        IconButton(onClick = onOpenSearch, modifier = iconBtnMod) {
                            Icon(Icons.Filled.Search, contentDescription = t("search_placeholder"))
                        }
                        IconButton(onClick = { showAddMusicDialog = true }, modifier = iconBtnMod) {
                            Icon(Icons.Filled.LibraryMusic, contentDescription = t("add_music"))
                        }
                        IconButton(onClick = onOpenDriveMode, modifier = iconBtnMod) {
                            Icon(Icons.Filled.DriveEta, contentDescription = t("drive_mode"))
                        }
                        if (remoteState.connected) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (viewingPcLibrary) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                                border = if (viewingPcLibrary) null else androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
                                modifier = Modifier
                                    .padding(horizontal = 2.dp)
                                    .clickable {
                                        viewingPcLibrary = !viewingPcLibrary
                                        if (viewingPcLibrary && !remoteState.pcLibrarySynced) {
                                            PcRemoteClient.requestPcLibrarySync()
                                        }
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = if (viewingPcLibrary) Icons.Filled.Computer else Icons.Filled.PhoneAndroid,
                                        contentDescription = if (viewingPcLibrary) t("switch_to_phone") else t("switch_to_pc"),
                                        tint = if (viewingPcLibrary) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(3.dp))
                                    Text(
                                        text = if (viewingPcLibrary) t("pc_source_pc") else t("pc_source_phone"),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (viewingPcLibrary) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                        IconButton(onClick = { showPcLinkDialog = true }, modifier = iconBtnMod) {
                            Icon(
                                Icons.Filled.Computer,
                                contentDescription = t("pc_connect_title"),
                                tint = if (pcShareState.active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground
                            )
                        }
                        IconButton(onClick = onOpenSettings, modifier = iconBtnMod) {
                            Icon(Icons.Filled.Settings, contentDescription = t("settings"))
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = lerp(MaterialTheme.colorScheme.background, MaterialTheme.colorScheme.surfaceVariant, 0.58f)
                    ),
                    windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top)
                )
            },
            bottomBar = {
                LivePlayerBar(onOpenNowPlaying = onOpenNowPlaying)
            }
            // CRITICAL (v2.5.31): FAB quitado por solicitud del dev. El botón
            // de agregar música sigue disponible en el TopAppBar (icono LibraryMusic).
        ) { padding ->
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                if (pcCopyState.inProgress) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        tonalElevation = 2.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Filled.Download,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    tf("copying_from_pc", pcCopyState.done.coerceAtLeast(1), pcCopyState.total.coerceAtLeast(1)),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f)
                                )
                                if (pcCopyState.currentTitle.isNotBlank()) {
                                    Text(
                                        pcCopyState.currentTitle,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.width(140.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            androidx.compose.material3.LinearProgressIndicator(
                                progress = if (pcCopyState.total > 0) (pcCopyState.done.toFloat() / pcCopyState.total).coerceIn(0f, 1f) else 0f,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
                if (viewingPcLibrary && remoteState.connected) {
                    PcLibrarySection(
                        pcName = remoteState.pcName.ifBlank { "Wave PC" },
                        songs = remoteState.pcSongs,
                        songsWithArt = remoteState.pcSongsWithArt,
                        librarySynced = remoteState.pcLibrarySynced,
                        searchQuery = pcSearchQuery,
                        onSearchQueryChange = { pcSearchQuery = it },
                        sortOrder = pcSortOrder,
                        sortMenuOpen = pcSortMenuOpen,
                        onSortMenuOpenChange = { pcSortMenuOpen = it },
                        onSortSelect = { pcSortOrder = it; pcSortMenuOpen = false },
                        selectedIds = pcSelectedIds,
                        onToggleSelect = { id ->
                            pcSelectedIds = if (pcSelectedIds.contains(id)) pcSelectedIds - id else pcSelectedIds + id
                        },
                        onClearSelection = { pcSelectedIds = emptySet() },
                        onCopySelected = { picked ->
                            pendingCopySongs = picked
                            try { copyPcDestLauncher.launch(null) } catch (e: Exception) { e.printStackTrace() }
                        },
                        onPlaySong = { PcRemoteClient.playPcSong(it) },
                        onPlayAll = { PcRemoteClient.playAllPcLibrary(false) },
                        onShuffleAll = { PcRemoteClient.playAllPcLibrary(true) },
                        onOpenMenu = { pcSongForOptions = it },
                        onRefresh = { PcRemoteClient.requestPcLibrarySync() },
                        onSwitchToPhone = { viewingPcLibrary = false },
                        currentPlayingSongId = if (remoteState.active && remoteState.isPcLibrarySong) currentSongId else null,
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    )
                } else {
                // SelectionBanner fijo arriba (NO scrollea con la lista)
                if (selectionMode) {
                    SelectionBanner(
                        count = selectedIds.size,
                        onCreateList = { showNewPlaylistDialog = true },
                        onAddTo = { showAddToPlaylistDialog = true },
                        onAddToFavorites = {
                            scope.launch {
                                selectedIds.toList().forEach { id ->
                                    try {
                                        val song = songs.firstOrNull { it.id == id }
                                        if (song != null && !song.isFavorite) vm.toggleFavorite(song)
                                    } catch (e: Exception) { e.printStackTrace() }
                                }
                                vm.exitSelectionMode()
                            }
                        },
                        onDelete = {
                            selectedIds.toList().forEach { id ->
                                val song = songs.firstOrNull { it.id == id }
                                if (song != null) vm.deleteSong(song)
                            }
                            vm.exitSelectionMode()
                        },
                        onExit = { vm.exitSelectionMode() }
                    )
                }

                // CRITICAL (v2.5.30): en landscape, mostrar 2 paneles lado a lado:
                // izquierdo = playlists vertical, derecho = contenido actual (header + songs).
                // En portrait, mantener el layout vertical de scroll único.
                // Usamos un Row único: en portrait el panel izquierdo no se renderiza
                // (weight 0), en landscape tiene weight 0.33f. Así evitamos duplicar
                // el contenido del LazyColumn.
                // CRITICAL (v2.5.38): toolbar con auto-hide — se esconde al hacer scroll
                // hacia abajo y aparece al hacer scroll hacia arriba.
                val scrollState = rememberLazyListState()
                val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
                val artistsWithMultiple = remember(artists) { artists.filter { it.songs.size > 1 } }
                val songChunks = remember(songs, isLandscape) { songs.chunked(if (isLandscape) 5 else 3) }

                Row(Modifier.weight(1f).fillMaxWidth()) {
                    if (isLandscape) {
                        val sidePanelBg = lerp(MaterialTheme.colorScheme.background, MaterialTheme.colorScheme.surfaceVariant, 0.38f)
                        val playlistChunks = remember(sortedPlaylists) { sortedPlaylists.chunked(2) }
                        Row(
                            modifier = Modifier
                                .weight(0.32f)
                                .fillMaxHeight()
                                .background(sidePanelBg)
                        ) {
                            LazyColumn(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                contentPadding = PaddingValues(bottom = 96.dp)
                            ) {
                                item {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 12.dp, end = 6.dp, top = 12.dp, bottom = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            t("your_lists"),
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.weight(1f)
                                        )
                                        IconButton(
                                            onClick = { showAiPlaylistDialog = true },
                                            modifier = Modifier.size(30.dp)
                                        ) {
                                            Icon(
                                                Icons.Filled.AutoAwesome,
                                                contentDescription = t("ai_playlist_title"),
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(17.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = { showNewPlaylistDialog = true },
                                            modifier = Modifier.size(30.dp)
                                        ) {
                                            Icon(
                                                Icons.Filled.Add,
                                                contentDescription = t("create_list"),
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                                if (sortedPlaylists.isEmpty()) {
                                    item {
                                        Text(
                                            t("no_lists_yet"),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                                        )
                                    }
                                } else {
                                    items(playlistChunks, key = { grp -> "side_pl_row_${grp.first().id}" }) { grp ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 8.dp, vertical = 6.dp),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            grp.forEach { pl ->
                                                Box(Modifier.weight(1f), contentAlignment = Alignment.TopCenter) {
                                                    PlaylistCard(
                                                        playlist = pl,
                                                        isPlaying = playingPlaylistIds.contains(pl.id),
                                                        onClick = { onOpenPlaylist(pl.id) },
                                                        cardSize = 84.dp
                                                    )
                                                }
                                            }
                                            if (grp.size == 1) {
                                                Spacer(Modifier.weight(1f))
                                            }
                                        }
                                    }
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .fillMaxHeight()
                                    .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.28f))
                            )
                        }
                    }
                    // Panel derecho (o único en portrait): contenido actual
                    Box(modifier = (if (isLandscape) Modifier.weight(0.68f) else Modifier.weight(1f)).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
                    ScrollbarLazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        state = scrollState,
                        contentPadding = PaddingValues(top = 48.dp, bottom = 96.dp)
                    ) {
                item {
                    // #2 Header horizontal: portada IZQ + titulo + count DER + chevron
                    // #1 Tap expande/colapsa la lista completa de canciones para limpiar la home.
                    // CRITICAL (v2.5.23 UI): el DropdownMenu del sort ahora va DENTRO del
                    // LibraryHeaderRow (en el Box del sort chip) para que aparezca justo
                    // debajo del botón, no al final del item del LazyColumn.
                    LibraryHeaderRow(
                        songs = songs,
                        expanded = libraryExpanded,
                        onOpenAllSongs = onOpenAllSongs,
                        onToggleExpanded = {
                            scope.launch { Preferences.setAllSongsExpanded(!libraryExpanded) }
                        },
                        onPlayAll = { vm.playAll(false) },
                        onShuffleAll = { vm.playAll(true) },
                        onSortClick = { sortMenuOpen = true },
                        sortLabel = sortLabel(sortOrder),
                        sortMenuOpen = sortMenuOpen,
                        onSortDismiss = { sortMenuOpen = false },
                        onSortSelect = { order ->
                            vm.setSortOrder(order)
                            sortMenuOpen = false
                        }
                    )
                }

                // ===== Sección Escuchadas recientemente (#4) =====
                // Solo se muestra si hay al menos una canción reproducida (lastPlayedAt > 0).
                // Slider horizontal con las últimas 20 canciones reproducidas.
                if (recentlyPlayed.isNotEmpty()) {
                    item {
                        Text(
                            t("recently_played_section"),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                    }
                    item {
                        LazyRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(recentlyPlayed, key = { "rp_${it.id}" }) { song ->
                                RecentlyPlayedCard(
                                    song = song,
                                    onClick = {
                                        vm.play(song)
                                    },
                                    onLongClick = { songForOptions = song }
                                )
                            }
                        }
                    }
                }

                if (!isLandscape) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                t("your_lists"),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { showAiPlaylistDialog = true }) {
                                Icon(
                                    Icons.Filled.AutoAwesome,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(t("ai_playlist_btn"))
                            }
                            TextButton(onClick = { showNewPlaylistDialog = true }) {
                                Icon(
                                    Icons.Filled.Add,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(t("create_list"))
                            }
                        }
                    }

                    if (playlists.isEmpty()) {
                        item {
                            Text(
                                t("no_lists_yet"),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                            )
                        }
                    } else {
                        item {
                            LazyRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                contentPadding = PaddingValues(horizontal = 16.dp)
                            ) {
                                items(sortedPlaylists, key = { "pl_${it.id}" }) { pl ->
                                    PlaylistCard(
                                        playlist = pl,
                                        isPlaying = playingPlaylistIds.contains(pl.id),
                                        onClick = { onOpenPlaylist(pl.id) }
                                    )
                                }
                            }
                        }
                    }
                }

                // ===== Sección Artistas (#4) =====
                // Solo se muestra si hay al menos un artista con MÁS de una canción.
                // LasArtistCards son virtuales: se generan a partir de las canciones
                // existentes (no se persisten en la base de datos como playlists).
                if (artistsWithMultiple.isNotEmpty()) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                t("artists_section"),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                tf("artists_count", artistsWithMultiple.size),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    item {
                        LazyRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            val currentArtist = songs.firstOrNull { it.id == currentSongId }?.displayArtist
                            items(artistsWithMultiple, key = { "art_${it.name}" }) { artist ->
                                ArtistCard(
                                    artist = artist,
                                    isPlaying = currentArtist != null && currentArtist == artist.name,
                                    onClick = { onOpenArtist(artist.name) }
                                )
                            }
                        }
                    }
                }

                // ===== Sección Recomendaciones diarias con IA (debajo de Artistas) =====
                if (dailyRecommendations.isNotEmpty()) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                t("recommendations_section"),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f)
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Filled.AutoAwesome,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    t("recommendations_daily_badge"),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    item {
                        LazyRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(dailyRecommendations, key = { "rec_${it.id}" }) { rec ->
                                RecommendationCard(
                                    recommendation = rec,
                                    onClick = { onOpenRecommendation(rec.id) }
                                )
                            }
                        }
                    }
                }

                // #1 La lista completa de canciones solo se muestra si el usuario
                // expandió la biblioteca (tap en el header). Por defecto colapsada
                // para limpiar la home: solo header + escuchadas recientemente +
                // tus listas + artistas.
                if (libraryExpanded) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                t("songs"),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                tf("songs_count", songs.size),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (songs.isEmpty()) {
                        item {
                            EmptyStateCard(onAddMusic = { showAddMusicDialog = true })
                        }
                    } else {
                        // CRITICAL (v2.5.32): soporte para vista lista o cuadrícula
                        if (viewMode == ViewMode.GRID) {
                            items(songChunks, key = { group -> "grid_${group.first().id}" }) { group ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    group.forEach { song ->
                                        SongGridCard(
                                            song = song,
                                            onClick = { if (selectionMode) vm.toggleSelected(song.id) else vm.play(song) },
                                            onLongClick = { if (selectionMode) vm.toggleSelected(song.id) else songForOptions = song },
                                            modifier = Modifier.weight(1f),
                                            isPlaying = song.id == currentSongId && !(remoteState.connected && remoteState.active && remoteState.isPcLibrarySong),
                                            artSize = if (isLandscape) 76.dp else 120.dp
                                        )
                                    }
                                    repeat((if (isLandscape) 5 else 3) - group.size) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                        } else {
                            items(songs, key = { it.id }) { song ->
                                val isSelected = selectedIds.contains(song.id)
                                Box(
                                    Modifier.background(
                                        if (isSelected) {
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                                        } else {
                                            Color.Transparent
                                        }
                                    )
                                ) {
                                    SongRow(
                                        song = song,
                                        onClick = {
                                            if (selectionMode) {
                                                vm.toggleSelected(song.id)
                                            } else {
                                                vm.play(song)
                                            }
                                        },
                                        onLongClick = { if (selectionMode) vm.toggleSelected(song.id) else songForOptions = song },
                                        onOpenMenu = { songForOptions = song },
                                    onToggleFavorite = { vm.toggleFavorite(song) },
                                    isPlaying = song.id == currentSongId && !(remoteState.connected && remoteState.active && remoteState.isPcLibrarySong),
                                    onAddToPlaylist = {
                                        songForAddToPlaylist = song
                                        showAddToPlaylistDialog = true
                                    },
                                    onEditInfo = { songToEdit = song },
                                    onDelete = { songToDelete = song }
                                )
                            }
                        }
                        }
                    }
                }
                }
                AutoHideCountToolbar(scrollState = scrollState, count = songs.size, isGrid = viewMode == ViewMode.GRID, onToggleView = { val next = if (viewMode == ViewMode.LIST) ViewMode.GRID else ViewMode.LIST; scope.launch { Preferences.setLibraryViewMode(next.name) } }, sleepTimerActive = sleepTimerMinutes > 0, onOpenSleepTimer = { showSleepTimerDialog = true })
                ScrollJumpButtons(scrollState = scrollState, modifier = Modifier.align(Alignment.CenterEnd).padding(top = 52.dp, bottom = 96.dp, end = 2.dp))
                }
                } // closes phone library else branch
                } // closes Column added for fixed SelectionBanner
        }

        // Global "Cargando archivos…" overlay while importing.
        if (importing) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.7f)),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface
                ) {
                    Column(
                        Modifier.padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(16.dp))
                        Text(
                            t("loading_files"),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "${importProgress}%",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(12.dp))
                        androidx.compose.material3.LinearProgressIndicator(
                            progress = importProgress / 100f,
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            t("loading_files_desc"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
                } // CRITICAL (v2.5.30): cierre del Row (landscape layout)
            }
        }
    }

    // ---------------- Dialogs ----------------
    // #1 Subfolder playlist dialog: se muestra cuando el usuario selecciona una
    // carpeta con subcarpetas que contienen audio. Pregunta si quiere crear una
    // playlist por cada subcarpeta (con el nombre de la carpeta capitalizado).
    if (showSubfolderDialog) {
        AlertDialog(
            onDismissRequest = {
                // Si cierra sin responder, importar normal (sin subplaylists)
                showSubfolderDialog = false
                if (pendingFolderUri.isNotBlank()) {
                    vm.importFromFolder(pendingFolderUri) { result -> onImportDone(result) }
                }
                pendingFolderUri = ""
                pendingSubfolders = emptyList()
            },
            title = { Text(t("subfolder_dialog_title")) },
            text = {
                Column {
                    Text(tf("subfolder_dialog_message", pendingSubfolders.size))
                    Spacer(Modifier.height(12.dp))
                    // Mostrar nombres de las subcarpetas que se van a convertir en playlists
                    pendingSubfolders.forEach { (name, _) ->
                        Text(
                            "• ${name.replaceFirstChar { it.uppercase() }}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showSubfolderDialog = false
                    val subs = pendingSubfolders
                    val folderUri = pendingFolderUri
                    pendingFolderUri = ""
                    pendingSubfolders = emptyList()
                    // Importar creando playlist por subcarpeta
                    vm.importFolderWithSubPlaylists(folderUri, subs) { total ->
                        scope.launch {
                            try {
                                val msg = if (total > 0) {
                                    I18n.tf("added_songs_with_lists", total, subs.size)
                                } else {
                                    I18n.t("no_music_found")
                                }
                                snackbarHostState.showSnackbar(msg)
                            } catch (e: Exception) { e.printStackTrace() }
                        }
                    }
                }) { Text(t("subfolder_dialog_yes")) }
            },
            dismissButton = {
                TextButton(onClick = {
                    showSubfolderDialog = false
                    val folderUri = pendingFolderUri
                    pendingFolderUri = ""
                    pendingSubfolders = emptyList()
                    // Importar normal (sin subplaylists)
                    vm.importFromFolder(folderUri) { result -> onImportDone(result) }
                }) { Text(t("subfolder_dialog_no")) }
            }
        )
    }

    if (showAddMusicDialog) {
        Dialog(onDismissRequest = { showAddMusicDialog = false }) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 6.dp,
                modifier = Modifier.fillMaxWidth(0.92f)
            ) {
                Column(
                    Modifier.padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(t("add_music"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        t("add_files_desc"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Button(
                            onClick = {
                                showAddMusicDialog = false
                                try { pickFilesLauncher.launch("audio/*") } catch (e: Exception) { e.printStackTrace() }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Filled.MusicNote, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(t("music"))
                        }
                        OutlinedButton(
                            onClick = {
                                showAddMusicDialog = false
                                try { pickFolderLauncher.launch(null) } catch (e: Exception) { e.printStackTrace() }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Filled.Folder, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(t("folder"))
                        }
                    }
                }
            }
        }
    }

    if (showAiPlaylistDialog) {
        val currentPlayingSong = songs.firstOrNull { it.id == currentSongId }
        AiPlaylistAssistantDialog(
            songs = songs,
            currentSong = currentPlayingSong,
            onDismiss = { showAiPlaylistDialog = false },
            onPlayNow = { picked ->
                if (picked.isNotEmpty()) {
                    PlaybackController.setShuffle(false)
                    PlaybackController.setQueue(picked, 0)
                    onOpenNowPlaying()
                }
            },
            onSavePlaylist = { name, ids ->
                vm.createPlaylist(name, ids) { newId ->
                    scope.launch {
                        snackbarHostState.showSnackbar(I18n.tf("ai_playlist_saved", name))
                    }
                    if (newId > 0L) onOpenPlaylist(newId)
                }
            }
        )
    }

    if (showNewPlaylistDialog) {
        NewPlaylistDialog(
            presetSongIds = selectedIds.toList(),
            onCreate = { name, folderUri ->
                vm.createPlaylist(name, selectedIds.toList(), folderUri)
                vm.exitSelectionMode()
                showNewPlaylistDialog = false
            },
            onDismiss = { showNewPlaylistDialog = false }
        )
    }

    if (showAddToPlaylistDialog) {
        AddToPlaylistDialog(
            playlists = playlists,
            onPick = { playlistId ->
                val ids = listOfNotNull(songForAddToPlaylist?.id).ifEmpty { selectedIds.toList() }
                vm.addSongsToExistingPlaylist(playlistId, ids)
                vm.exitSelectionMode()
                showAddToPlaylistDialog = false
                songForAddToPlaylist = null
            },
            onNewList = {
                showAddToPlaylistDialog = false
                showNewPlaylistDialog = true
            },
            onDismiss = {
                showAddToPlaylistDialog = false
                songForAddToPlaylist = null
            }
        )
    }

    if (showSleepTimerDialog) {
        SleepTimerDialog(
            activeMinutes = sleepTimerMinutes,
            onDismiss = { showSleepTimerDialog = false }
        )
    }

    if (showPcLinkDialog) {
        PcLinkDialog(onDismiss = { showPcLinkDialog = false })
    }

    pcSongForOptions?.let { pcSong ->
        PcSongOptionsDialog(
            song = pcSong,
            onPlayOnPc = { PcRemoteClient.playPcSong(pcSong) },
            onCopyToPhone = {
                pendingCopySongs = listOf(pcSong)
                try { copyPcDestLauncher.launch(null) } catch (e: Exception) { e.printStackTrace() }
            },
            onSelect = { pcSelectedIds = pcSelectedIds + pcSong.id },
            onDismiss = { pcSongForOptions = null }
        )
    }

    songToEdit?.let { song ->
        EditSongInfoDialog(
            song = song,
            onSave = { newTitle, newArtist, newAlbum ->
                vm.updateSongInfo(song, newTitle, newArtist, newAlbum)
                songToEdit = null
            },
            onDismiss = { songToEdit = null }
        )
    }

    songToDelete?.let { song ->
        AlertDialog(
            onDismissRequest = { songToDelete = null },
            title = { Text(t("delete_song")) },
            text = { Text(t("delete_song_confirm")) },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteSong(song)
                    songToDelete = null
                }) { Text(t("delete")) }
            },
            dismissButton = {
                TextButton(onClick = { songToDelete = null }) { Text(t("cancel")) }
            }
        )
    }
    SongFileActionsHost(
        songForOptions = songForOptions,
        onDismissOptions = { songForOptions = null },
        onToggleFavorite = { vm.toggleFavorite(it) },
        onAddToPlaylist = { songForAddToPlaylist = it; showAddToPlaylistDialog = true },
        onEditInfo = { songToEdit = it },
        onDeleteFromApp = { songToDelete = it },
        onSelect = { vm.toggleSelected(it.id) },
        snackbarHostState = snackbarHostState
    )
}

@Composable
private fun sortLabel(order: Repository.SortOrder): String = when (order) {
    Repository.SortOrder.RECENTLY_ADDED -> t("sort_recently_added")
    Repository.SortOrder.RECENTLY_PLAYED -> t("sort_recently_played")
    Repository.SortOrder.TITLE -> t("sort_title")
    Repository.SortOrder.ARTIST -> t("sort_artist")
    Repository.SortOrder.DURATION -> t("sort_duration")
}

@Composable
private fun SelectionBanner(
    count: Int,
    onCreateList: () -> Unit,
    onAddTo: () -> Unit,
    onAddToFavorites: () -> Unit,
    onDelete: () -> Unit,
    onExit: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        tonalElevation = 4.dp,
        shadowElevation = 4.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Exit selection mode
            IconButton(onClick = onExit) {
                Icon(Icons.Filled.Close, contentDescription = t("cancel"))
            }
            // Count text (takes remaining space)
            Text(
                tf("selected_count", count),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                maxLines = 1
            )
            // Add to favorites (heart icon, accent tint)
            IconButton(onClick = onAddToFavorites) {
                Icon(
                    Icons.Filled.Favorite,
                    contentDescription = t("add_to_favorites"),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
            // Add to existing playlist (PlaylistAdd icon)
            IconButton(onClick = onAddTo) {
                Icon(
                    Icons.Filled.PlaylistAdd,
                    contentDescription = t("add_to_list")
                )
            }
            // Create new playlist with selected (QueueMusic icon)
            IconButton(onClick = onCreateList) {
                Icon(
                    Icons.Filled.QueueMusic,
                    contentDescription = tf("create_with_count", count)
                )
            }
            // Delete selected (Delete icon, error tint)
            IconButton(onClick = onDelete) {
                Icon(
                    Icons.Filled.Delete,
                    contentDescription = t("delete_song"),
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

/**
 * #2 LibraryHeaderRow — header horizontal de la biblioteca.
 *
 * Layout:
 *   [CollageCover 72dp IZQ] | [Tu biblioteca + count + sort chip + Play/Shuffle DER] | [Chevron]
 *
 * Tap en toda la fila expande/colapsa la lista completa de canciones (#1).
 * Sort chip abre el menú de orden (5 opciones: Recently Added, Recently Played,
 * Title, Artist, Duration).
 */
@Composable
private fun LibraryHeaderRow(
    songs: List<Song>,
    expanded: Boolean,
    onOpenAllSongs: () -> Unit = {},
    onToggleExpanded: () -> Unit,
    onPlayAll: () -> Unit,
    onShuffleAll: () -> Unit,
    onSortClick: () -> Unit,
    sortLabel: String,
    // CRITICAL (v2.5.23 UI): el DropdownMenu del sort ahora va dentro del Box del
    // sort chip para que aparezca justo debajo del botón.
    sortMenuOpen: Boolean = false,
    onSortDismiss: () -> Unit = {},
    onSortSelect: (Repository.SortOrder) -> Unit = {}
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clickable { onOpenAllSongs() }
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Portada collage IZQ (72dp)
            CollageCover(songs = songs, seed = 42L, size = 72.dp)

            Spacer(Modifier.width(12.dp))

            // Centro: titulo + count + sort chip + botones play/shuffle
            Column(Modifier.weight(1f)) {
                Text(
                    t("your_library"),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    tf("songs_count", songs.size),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Sort chip (tap abre menú) + DropdownMenu DENTRO del Box para
                    // que aparezca justo debajo del botón.
                    Box {
                        TextButton(
                            onClick = onSortClick,
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                        ) {
                            Icon(
                                Icons.Filled.Sort,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                sortLabel,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1
                            )
                        }
                        // CRITICAL (v2.5.23 UI): DropdownMenu DENTRO del Box del sort chip.
                        // Antes estaba fuera del LibraryHeaderRow (en el item del LazyColumn),
                        // lo que hacía que apareciera 'abajo casi al final' en lugar de
                        // 'debajo del botón'. Ahora se posiciona relativamente al Box del
                        // sort chip, apareciendo justo debajo del botón.
                        DropdownMenu(
                            expanded = sortMenuOpen,
                            onDismissRequest = onSortDismiss
                        ) {
                            DropdownMenuItem(
                                text = { Text(t("sort_recently_added")) },
                                onClick = { onSortSelect(Repository.SortOrder.RECENTLY_ADDED) }
                            )
                            DropdownMenuItem(
                                text = { Text(t("sort_recently_played")) },
                                onClick = { onSortSelect(Repository.SortOrder.RECENTLY_PLAYED) }
                            )
                            DropdownMenuItem(
                                text = { Text(t("sort_title")) },
                                onClick = { onSortSelect(Repository.SortOrder.TITLE) }
                            )
                            DropdownMenuItem(
                                text = { Text(t("sort_artist")) },
                                onClick = { onSortSelect(Repository.SortOrder.ARTIST) }
                            )
                            DropdownMenuItem(
                                text = { Text(t("sort_duration")) },
                                onClick = { onSortSelect(Repository.SortOrder.DURATION) }
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    // Play all (icon button)
                    IconButton(
                        onClick = onPlayAll,
                        enabled = songs.isNotEmpty(),
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            Icons.Filled.PlayArrow,
                            contentDescription = t("play_all"),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    // Shuffle (icon button)
                    IconButton(
                        onClick = onShuffleAll,
                        enabled = songs.isNotEmpty(),
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            Icons.Filled.Shuffle,
                            contentDescription = t("shuffle"),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            // Chevron DER (expande/colapsa la lista debajo; el clic en la tarjeta abre la playlist completa)
            IconButton(
                onClick = onToggleExpanded,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * RecentlyPlayedCard — tarjeta horizontal compacta para "Escuchadas recientemente".
 * Muestra portada 56dp + titulo + artista. Tap reproduce.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecentlyPlayedCard(
    song: Song,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {}
) {
    Column(
        modifier = Modifier
            .width(112.dp)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.size(112.dp)
        ) {
            AlbumArt(
                song = song,
                size = 112.dp,
                modifier = Modifier.clip(RoundedCornerShape(12.dp))
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            song.displayTitle,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            song.displayArtist,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun CollageHeader(
    songs: List<Song>,
    onPlayAll: () -> Unit,
    onShuffleAll: () -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        CollageCover(songs = songs, seed = 42L, size = 140.dp)
        Spacer(Modifier.height(12.dp))
        Text(
            t("your_library"),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )
        Text(
            t("library_title"),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            tf("songs_count", songs.size),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(12.dp))
        Row {
            Button(onClick = onPlayAll, enabled = songs.isNotEmpty()) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(t("play_all"))
            }
            Spacer(Modifier.width(12.dp))
            OutlinedButton(onClick = onShuffleAll, enabled = songs.isNotEmpty()) {
                Icon(Icons.Filled.Shuffle, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(t("shuffle"))
            }
        }
    }
}

/**
 * Horizontal playlist card — cover on top, text BELOW, with a heart badge
 * overlay for the protected "Favoritos" playlist. Each card observes its own
 * songs so the collage reflects what's actually inside the playlist.
 */
@Composable
private fun PlaylistCard(
    playlist: Playlist,
    onClick: () -> Unit,
    isPlaying: Boolean = false,
    cardSize: Dp = 120.dp
) {
    val context = LocalContext.current
    val playlistRepo = remember { Repository.get(context) }
    val songs by remember(playlist.id) {
        playlistRepo.observePlaylistSongs(playlist.id)
    }.collectAsState(initial = emptyList())

    val isFavorites = playlist.name == Repository.FAVORITES_NAME

    Column(
        modifier = Modifier
            .width(cardSize)
            .clickable { onClick() },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .size(cardSize)
                    .then(
                        if (isPlaying) Modifier.border(
                            width = 2.dp,
                            color = MaterialTheme.colorScheme.primary,
                            shape = RoundedCornerShape(12.dp)
                        ) else Modifier
                    )
            ) {
                if (isFavorites) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Filled.Favorite,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(cardSize * 0.6f)
                        )
                    }
                } else {
                    CollageCover(songs = songs, seed = playlist.id, size = cardSize)
                }
            }
            // Pequeño badge corazón en esquina solo si NO es Favoritos (el corazón
            // gigante ya lo identifica; el badge sería redundante).
            // Favoritos ya no lleva el badge circular pequeño porque la portada entera
            // es un corazón.
        }
        Spacer(Modifier.height(6.dp))
        // CRITICAL (v2.5.13 UI): si isPlaying, anteponer ▷ al nombre y pintar el
        // texto en color primario. El ▷ es U+25B7 (geometric shape WHITE RIGHT-
        // POINTING TRIANGLE) — se renderiza bien en todas las fuentes.
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isPlaying) {
                Text(
                    "\u25B7",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = androidx.compose.ui.unit.TextUnit(10f, androidx.compose.ui.unit.TextUnitType.Sp)
                )
                Spacer(Modifier.width(2.dp))
            }
            Text(
                playlist.name,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                color = if (isPlaying) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurface,
                fontWeight = if (isPlaying) FontWeight.Bold else FontWeight.Normal
            )
        }
        Text(
            tf("songs_count", songs.size),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun EmptyStateCard(onAddMusic: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                Icons.Filled.MusicNote,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(48.dp)
            )
            Spacer(Modifier.height(12.dp))
            Text(t("empty_library"), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                t("empty_library_hint"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(12.dp))
            Button(onClick = onAddMusic) {
                Icon(Icons.Filled.Folder, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(t("select_folder"))
            }
        }
    }
}

@Composable
private fun NewPlaylistDialog(
    presetSongIds: List<Long>,
    onCreate: (String, String?) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var name by remember { mutableStateOf("") }
    var folderUri by remember { mutableStateOf<String?>(null) }
    var folderName by remember { mutableStateOf<String?>(null) }

    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            folderUri = uri.toString()
            folderName = try {
                DocumentFile.fromTreeUri(context, uri)?.name
            } catch (e: Exception) {
                null
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (presetSongIds.isEmpty()) {
                    t("new_list")
                } else {
                    tf("create_with_count", presetSongIds.size)
                }
            )
        },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(t("name")) },
                    singleLine = true
                )
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = { folderPicker.launch(null) }) {
                    Icon(Icons.Filled.Folder, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(folderUri?.let { t("change_folder") } ?: t("choose_folder"))
                }
                folderName?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                // #3 Siempre empezar nombre de playlist en mayuscula.
                onClick = {
                    if (name.isNotBlank()) {
                        val trimmed = name.trim()
                        // Capitalizar primera letra, mantener resto tal cual.
                        val capitalizedName = if (trimmed.isNotEmpty()) {
                            trimmed.substring(0, 1).uppercase() + trimmed.substring(1)
                        } else trimmed
                        onCreate(capitalizedName, folderUri)
                    }
                },
                enabled = name.isNotBlank()
            ) { Text(t("create")) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(t("cancel")) }
        }
    )
}

@Composable
private fun AddToPlaylistDialog(
    playlists: List<Playlist>,
    onPick: (Long) -> Unit,
    onNewList: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t("add_to_list")) },
        text = {
            Column {
                if (playlists.isEmpty()) {
                    Text(
                        t("no_lists_create_first"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    // CRITICAL (v2.5.28): LazyColumn con altura máxima para que el
                    // diálogo sea scrolleable cuando hay muchos playlists. Antes
                    // usaba forEach en un Column plano, lo que hacía que los
                    // playlists de abajo no se vieran (desbordaban el diálogo).
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 400.dp)
                    ) {
                        items(playlists, key = { it.id }) { pl ->
                            Text(
                                pl.name,
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onPick(pl.id) }
                                    .padding(vertical = 10.dp)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = onNewList) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(t("new_list"))
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(t("cancel")) }
        }
    )
}

@Composable
private fun EditSongInfoDialog(
    song: Song,
    onSave: (String?, String?, String?) -> Unit,
    onDismiss: () -> Unit
) {
    var title by remember { mutableStateOf(song.title ?: "") }
    var artist by remember { mutableStateOf(song.artist ?: "") }
    var album by remember { mutableStateOf(song.album ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t("edit_info_title")) },
        text = {
            Column {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(t("title")) },
                    singleLine = true
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = artist,
                    onValueChange = { artist = it },
                    label = { Text(t("artist")) },
                    singleLine = true
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = album,
                    onValueChange = { album = it },
                    label = { Text(t("album")) },
                    singleLine = true
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(
                    title.trim().ifBlank { null },
                    artist.trim().ifBlank { null },
                    album.trim().ifBlank { null }
                )
            }) { Text(t("save")) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(t("cancel")) }
        }
    )
}

/**
 * ArtistCard — tarjeta horizontal para la sección "Artistas" (#4).
 *
 * Mostrar: portada (usa la primera canción con artUri, o fallback icono Person),
 * nombre del artista, conteo de canciones, y un botón de shuffle overlay.
 *
 * Tap en la card: abre la lista de canciones del artista.
 * Tap en el botón shuffle (esquina inferior derecha): reproduce aleatorio.
 */
@Composable
private fun ArtistCard(
    artist: Repository.ArtistWithSongs,
    onClick: () -> Unit,
    isPlaying: Boolean = false
) {
    Column(
        modifier = Modifier
            .width(120.dp)
            .clickable { onClick() },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier
                .size(120.dp)
                .then(
                    if (isPlaying) Modifier.border(
                        width = 2.dp,
                        color = MaterialTheme.colorScheme.primary,
                        shape = RoundedCornerShape(12.dp)
                    ) else Modifier
                )
        ) {
            val songWithArt = artist.songs.firstOrNull { !it.artUri.isNullOrBlank() }
            if (songWithArt != null) {
                AlbumArt(song = songWithArt, size = 120.dp)
            } else {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Filled.Person,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(48.dp)
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isPlaying) {
                Text(
                    "\u25B7",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = androidx.compose.ui.unit.TextUnit(10f, androidx.compose.ui.unit.TextUnitType.Sp)
                )
                Spacer(Modifier.width(2.dp))
            }
            Text(
                artist.name,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                color = if (isPlaying) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurface,
                fontWeight = if (isPlaying) FontWeight.Bold else FontWeight.Normal
            )
        }
        Text(
            tf("songs_count", artist.songs.size),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

// CRITICAL (v2.5.32): enum para toggle vista lista/cuadrícula
enum class ViewMode { LIST, GRID }

// CRITICAL (v2.5.35): card para vista de cuadrícula — diseño mejorado con:
// - Borde redondeado (Surface shape)
// - Sombra ligera (tonalElevation)
// - Borde del color primario + título bold cuando la canción está sonando
// - Tamaños adaptables (artSize param para landscape)
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SongGridCard(
    song: Song,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
    modifier: Modifier = Modifier,
    isPlaying: Boolean = false,
    artSize: androidx.compose.ui.unit.Dp = 100.dp
) {
    Column(
        modifier = modifier
            .padding(4.dp)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // CRITICAL (v2.5.35): portada con borde redondeado + sombra + borde primario si sonando
        Surface(
            shape = RoundedCornerShape(8.dp),
            tonalElevation = if (isPlaying) 4.dp else 1.dp,
            modifier = Modifier.then(
                if (isPlaying) Modifier.border(
                    width = 2.dp,
                    color = MaterialTheme.colorScheme.primary,
                    shape = RoundedCornerShape(8.dp)
                ) else Modifier
            )
        ) {
            Box {
                AlbumArt(song = song, size = artSize)
                if (song.isFavorite) {
                    Box(Modifier.align(Alignment.TopEnd).padding(5.dp).size(24.dp).background(Color.Black.copy(alpha = 0.62f), androidx.compose.foundation.shape.CircleShape), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Favorite, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            song.displayTitle,
            style = MaterialTheme.typography.bodySmall.copy(
                fontWeight = if (isPlaying) FontWeight.Bold else FontWeight.Normal
            ),
            color = if (isPlaying) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        Text(
            song.displayArtist,
            style = MaterialTheme.typography.bodySmall,
            color = if (isPlaying) MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
                    else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun PcLibrarySection(
    pcName: String,
    songs: List<Song>,
    songsWithArt: Set<Long>,
    librarySynced: Boolean,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    sortOrder: Repository.SortOrder,
    sortMenuOpen: Boolean,
    onSortMenuOpenChange: (Boolean) -> Unit,
    onSortSelect: (Repository.SortOrder) -> Unit,
    selectedIds: Set<Long>,
    onToggleSelect: (Long) -> Unit,
    onClearSelection: () -> Unit,
    onCopySelected: (List<Song>) -> Unit,
    onPlaySong: (Song) -> Unit,
    onPlayAll: () -> Unit,
    onShuffleAll: () -> Unit,
    onOpenMenu: (Song) -> Unit,
    onRefresh: () -> Unit,
    onSwitchToPhone: () -> Unit,
    currentPlayingSongId: Long?,
    modifier: Modifier = Modifier
) {
    val sortedAndFiltered = remember(songs, searchQuery, sortOrder) {
        val q = searchQuery.trim().lowercase()
        val filtered = if (q.isEmpty()) songs else songs.filter {
            (it.title ?: it.fileName).lowercase().contains(q) ||
                (it.artist ?: "").lowercase().contains(q) ||
                (it.album ?: "").lowercase().contains(q)
        }
        when (sortOrder) {
            Repository.SortOrder.RECENTLY_ADDED -> filtered.sortedByDescending { it.dateAddedSec }
            Repository.SortOrder.RECENTLY_PLAYED -> filtered.sortedByDescending { it.lastPlayedAt }
            Repository.SortOrder.TITLE -> filtered.sortedBy { it.displayTitle.lowercase() }
            Repository.SortOrder.ARTIST -> filtered.sortedBy { it.displayArtist.lowercase() }
            Repository.SortOrder.DURATION -> filtered.sortedByDescending { it.durationMs }
        }
    }
    val scrollState = rememberLazyListState()

    Column(modifier = modifier) {
        if (selectedIds.isNotEmpty()) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                tonalElevation = 4.dp,
                shadowElevation = 4.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onClearSelection) {
                        Icon(Icons.Filled.Close, contentDescription = t("cancel"))
                    }
                    Text(
                        tf("selected_count", selectedIds.size),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 1
                    )
                    TextButton(
                        onClick = {
                            val picked = songs.filter { selectedIds.contains(it.id) }
                            if (picked.isNotEmpty()) onCopySelected(picked)
                        }
                    ) {
                        Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(t("copy_to_phone"))
                    }
                }
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Filled.Computer,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            tf("pc_library_title", pcName),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            tf("songs_count", sortedAndFiltered.size),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onRefresh, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Filled.Refresh, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Box {
                        IconButton(onClick = { onSortMenuOpenChange(true) }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Filled.Sort, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        DropdownMenu(expanded = sortMenuOpen, onDismissRequest = { onSortMenuOpenChange(false) }) {
                            DropdownMenuItem(text = { Text(t("sort_title")) }, onClick = { onSortSelect(Repository.SortOrder.TITLE) })
                            DropdownMenuItem(text = { Text(t("sort_artist")) }, onClick = { onSortSelect(Repository.SortOrder.ARTIST) })
                            DropdownMenuItem(text = { Text(t("sort_recently_added")) }, onClick = { onSortSelect(Repository.SortOrder.RECENTLY_ADDED) })
                            DropdownMenuItem(text = { Text(t("sort_duration")) }, onClick = { onSortSelect(Repository.SortOrder.DURATION) })
                        }
                    }
                    IconButton(onClick = onPlayAll, enabled = songs.isNotEmpty(), modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = t("play_all"), tint = MaterialTheme.colorScheme.primary)
                    }
                    IconButton(onClick = onShuffleAll, enabled = songs.isNotEmpty(), modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Filled.Shuffle, contentDescription = t("shuffle"), tint = MaterialTheme.colorScheme.primary)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = onSearchQueryChange,
                        placeholder = { Text(t("search_placeholder"), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { onSearchQueryChange("") }) {
                                    Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                                }
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(onClick = onSwitchToPhone) {
                        Icon(Icons.Filled.PhoneAndroid, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(t("pc_source_phone"))
                    }
                }
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                !librarySynced && songs.isEmpty() -> {
                    Column(
                        Modifier.fillMaxSize().padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(12.dp))
                        Text(t("pc_library_loading"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                sortedAndFiltered.isEmpty() -> {
                    Column(
                        Modifier.fillMaxSize().padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Filled.Computer, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(44.dp))
                        Spacer(Modifier.height(10.dp))
                        Text(
                            if (songs.isEmpty()) t("pc_library_empty") else t("no_results"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
                else -> {
                    ScrollbarLazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        state = scrollState,
                        contentPadding = PaddingValues(top = 4.dp, bottom = 96.dp)
                    ) {
                        items(sortedAndFiltered, key = { "pc_${it.id}" }) { song ->
                            LaunchedEffect(song.id, song.artUri) {
                                if (song.artUri.isNullOrBlank() && songsWithArt.contains(song.id)) {
                                    PcRemoteClient.queuePcArtFetch(song.id)
                                }
                            }
                            val isSelected = selectedIds.contains(song.id)
                            Box(
                                Modifier.background(
                                    if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f) else Color.Transparent
                                )
                            ) {
                                SongRow(
                                    song = song,
                                    onClick = {
                                        if (selectedIds.isNotEmpty()) onToggleSelect(song.id)
                                        else onPlaySong(song)
                                    },
                                    onLongClick = { onToggleSelect(song.id) },
                                    isPlaying = song.id == currentPlayingSongId,
                                    onOpenMenu = { onOpenMenu(song) }
                                )
                            }
                        }
                    }
                    ScrollJumpButtons(
                        scrollState = scrollState,
                        modifier = Modifier.align(Alignment.CenterEnd).padding(top = 12.dp, bottom = 96.dp, end = 2.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun PcSongOptionsDialog(
    song: Song,
    onPlayOnPc: () -> Unit,
    onCopyToPhone: () -> Unit,
    onSelect: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface, tonalElevation = 6.dp) {
            Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AlbumArt(song = song, size = 44.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            song.displayTitle,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            song.displayArtist,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
                Row(
                    Modifier.fillMaxWidth().clickable { onDismiss(); onPlayOnPc() }.padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(16.dp))
                    Text(t("play_on_pc"), style = MaterialTheme.typography.bodyLarge)
                }
                Row(
                    Modifier.fillMaxWidth().clickable { onDismiss(); onCopyToPhone() }.padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.Download, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(16.dp))
                    Text(t("copy_to_phone_choose_folder"), style = MaterialTheme.typography.bodyLarge)
                }
                Row(
                    Modifier.fillMaxWidth().clickable { onDismiss(); onSelect() }.padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.CheckBox, contentDescription = null, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(16.dp))
                    Text(t("select_songs"), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

@Composable
private fun RecommendationCard(
    recommendation: DailyAiPlaylist,
    onClick: () -> Unit,
    cardSize: Dp = 120.dp
) {
    Column(
        modifier = Modifier
            .width(cardSize)
            .clickable { onClick() },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.size(cardSize)
            ) {
                CollageCover(
                    songs = recommendation.songs,
                    seed = recommendation.id.hashCode().toLong(),
                    size = cardSize
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(24.dp)
                    .background(Color.Black.copy(alpha = 0.65f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Filled.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            recommendation.title,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            tf("songs_count", recommendation.songs.size),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

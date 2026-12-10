package com.mp3tify.ui.screens.playlist

import android.content.res.Configuration
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mp3tify.ai.PlaylistAiEngine
import com.mp3tify.data.model.Playlist
import com.mp3tify.data.model.Song
import com.mp3tify.data.model.displayArtist
import com.mp3tify.data.model.displayTitle
import com.mp3tify.data.repository.Repository
import com.mp3tify.playback.PlaybackController
import com.mp3tify.playback.SleepTimerManager
import com.mp3tify.ui.I18n
import com.mp3tify.ui.LocalAppLanguage
import com.mp3tify.ui.components.AlbumArt
import com.mp3tify.ui.components.AutoHideCountToolbar
import com.mp3tify.ui.components.CollageCover
import com.mp3tify.ui.components.LivePlayerBar
import com.mp3tify.ui.components.ScrollJumpButtons
import com.mp3tify.ui.components.ScrollbarLazyColumn
import com.mp3tify.ui.components.SleepTimerDialog
import com.mp3tify.ui.components.SongFileActionsHost
import com.mp3tify.ui.components.SongRow
import com.mp3tify.ui.t
import com.mp3tify.ui.tf
import com.mp3tify.util.Preferences
import kotlinx.coroutines.launch

@Composable
fun AllSongsScreen(
    onBack: () -> Unit,
    onOpenNowPlaying: () -> Unit
) {
    val context = LocalContext.current
    val repo = remember(context) { Repository.get(context.applicationContext) }
    val rawSongs by remember(repo) { repo.observeSongs() }.collectAsState(initial = emptyList())
    val allPlaylists by remember(repo) { repo.playlistsFlow() }.collectAsState(initial = emptyList())

    CuratedSongsContent(
        title = t("your_library"),
        subtitle = t("library_title"),
        badgeText = null,
        coverSeed = 42L,
        rawSongs = rawSongs,
        allPlaylists = allPlaylists,
        repo = repo,
        defaultSortOrder = Repository.SortOrder.RECENTLY_ADDED,
        allowAiNaturalOrder = false,
        emptyMessage = t("no_music_found"),
        onBack = onBack,
        onOpenNowPlaying = onOpenNowPlaying
    )
}

@Composable
fun RecommendationScreen(
    recId: String,
    onBack: () -> Unit,
    onOpenNowPlaying: () -> Unit
) {
    val context = LocalContext.current
    val repo = remember(context) { Repository.get(context.applicationContext) }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val allSongs by remember(repo) { repo.observeSongs() }.collectAsState(initial = emptyList())
    val allPlaylists by remember(repo) { repo.playlistsFlow() }.collectAsState(initial = emptyList())
    val lang = LocalAppLanguage.current
    val isSpanish = lang == "es" || lang.isBlank()
    val dayKey = remember { PlaylistAiEngine.currentDayKey() }
    val rec = remember(allSongs, recId, isSpanish, dayKey) {
        PlaylistAiEngine.findDailyRecommendation(
            library = allSongs,
            id = recId,
            spanishUi = isSpanish,
            dayKey = dayKey
        )
    }

    CuratedSongsContent(
        title = rec?.title ?: t("recommendations_section"),
        subtitle = rec?.subtitle,
        badgeText = t("recommendations_daily_badge"),
        coverSeed = recId.hashCode().toLong() + dayKey,
        rawSongs = rec?.songs ?: emptyList(),
        allPlaylists = allPlaylists,
        repo = repo,
        defaultSortOrder = null,
        allowAiNaturalOrder = true,
        emptyMessage = t("recommendations_empty"),
        snackbarHostState = snackbarHostState,
        onSaveAsPlaylist = if (rec != null && rec.songs.isNotEmpty()) {
            {
                scope.launch {
                    try {
                        val playlistName = rec.title
                        val newId = repo.createPlaylist(playlistName)
                        if (newId > 0) {
                            repo.addSongsToPlaylist(newId, rec.songs.map { it.id })
                            snackbarHostState.showSnackbar(I18n.tf("ai_playlist_saved", playlistName))
                        }
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                }
            }
        } else null,
        onBack = onBack,
        onOpenNowPlaying = onOpenNowPlaying
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CuratedSongsContent(
    title: String,
    subtitle: String?,
    badgeText: String?,
    coverSeed: Long,
    rawSongs: List<Song>,
    allPlaylists: List<Playlist>,
    repo: Repository,
    defaultSortOrder: Repository.SortOrder?,
    allowAiNaturalOrder: Boolean,
    emptyMessage: String,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    onSaveAsPlaylist: (() -> Unit)? = null,
    onBack: () -> Unit,
    onOpenNowPlaying: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val currentSongId by PlaybackController.currentSongId.collectAsState()
    var sortOrder by remember(defaultSortOrder) { mutableStateOf(defaultSortOrder) }

    val songs = remember(rawSongs, sortOrder) {
        when (sortOrder) {
            null -> rawSongs
            Repository.SortOrder.RECENTLY_ADDED -> rawSongs.sortedByDescending { it.dateAddedSec }
            Repository.SortOrder.RECENTLY_PLAYED -> rawSongs.sortedByDescending { it.lastPlayedAt }
            Repository.SortOrder.TITLE -> rawSongs.sortedBy { it.displayTitle.lowercase() }
            Repository.SortOrder.ARTIST -> rawSongs.sortedBy { it.displayArtist.lowercase() }
            Repository.SortOrder.DURATION -> rawSongs.sortedByDescending { it.durationMs }
        }
    }

    var selectedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    val selectionMode = selectedIds.isNotEmpty()
    fun toggleSelected(id: Long) {
        selectedIds = if (selectedIds.contains(id)) selectedIds - id else selectedIds + id
    }
    fun exitSelectionMode() {
        selectedIds = emptySet()
    }

    var sortMenuOpen by remember { mutableStateOf(false) }
    val playlistViewMode by Preferences.playlistViewModeState.collectAsState()
    val isGridView = playlistViewMode == "GRID"
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val songChunks = remember(songs, isLandscape) { songs.chunked(if (isLandscape) 5 else 3) }
    var showSleepTimerDialog by remember { mutableStateOf(false) }
    val sleepTimerMinutes by SleepTimerManager.activeMinutes.collectAsState()
    var songToDelete by remember { mutableStateOf<Song?>(null) }
    var songForOptions by remember { mutableStateOf<Song?>(null) }
    var songForAddToPlaylist by remember { mutableStateOf<Song?>(null) }
    var showAddToPlaylistDialog by remember { mutableStateOf(false) }
    var songToEdit by remember { mutableStateOf<Song?>(null) }
    var showNewPlaylistFromSelectedDialog by remember { mutableStateOf(false) }

    fun playSong(song: Song) {
        try {
            val idx = songs.indexOfFirst { it.id == song.id }
            PlaybackController.setShuffle(false)
            if (idx >= 0) {
                PlaybackController.setQueue(songs, idx)
            } else {
                PlaybackController.setQueue(listOf(song), 0)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun playAll(shuffle: Boolean) {
        try {
            if (songs.isEmpty()) return
            if (shuffle) {
                PlaybackController.setShuffle(true)
                PlaybackController.setQueue(songs, (0 until songs.size).random())
            } else {
                PlaybackController.setShuffle(false)
                PlaybackController.setQueue(songs, 0)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = t("back"))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top)
            )
        },
        bottomBar = {
            LivePlayerBar(onOpenNowPlaying = onOpenNowPlaying)
        }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (selectionMode) {
                CuratedSelectionBanner(
                    count = selectedIds.size,
                    onPlaySelected = {
                        val list = songs.filter { it.id in selectedIds }
                        if (list.isNotEmpty()) {
                            PlaybackController.setShuffle(false)
                            PlaybackController.setQueue(list, 0)
                            exitSelectionMode()
                        }
                    },
                    onAddToFavorites = {
                        scope.launch {
                            selectedIds.toList().forEach { id ->
                                try {
                                    val s = songs.firstOrNull { it.id == id }
                                    if (s != null && !s.isFavorite) repo.toggleFavorite(s)
                                } catch (e: Exception) {
                                    e.printStackTrace()
                                }
                            }
                            exitSelectionMode()
                        }
                    },
                    onCreatePlaylistFromSelected = { showNewPlaylistFromSelectedDialog = true },
                    onExit = { exitSelectionMode() }
                )
            }

            val scrollState = rememberLazyListState()
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                ScrollbarLazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    state = scrollState,
                    contentPadding = PaddingValues(top = 48.dp, bottom = 96.dp)
                ) {
                    item {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                CollageCover(
                                    songs = songs,
                                    seed = coverSeed,
                                    size = if (isLandscape) 140.dp else 104.dp
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (!badgeText.isNullOrBlank()) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                Icons.Filled.AutoAwesome,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(15.dp)
                                            )
                                            Spacer(Modifier.width(4.dp))
                                            Text(
                                                badgeText,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.primary,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                    if (!subtitle.isNullOrBlank()) {
                                        Text(
                                            subtitle,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        tf("songs_count", songs.size),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(
                                            onClick = { playAll(false) },
                                            enabled = songs.isNotEmpty(),
                                            modifier = Modifier.weight(1f),
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
                                        ) {
                                            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(t("play_all"), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        OutlinedButton(
                                            onClick = { playAll(true) },
                                            enabled = songs.isNotEmpty(),
                                            modifier = Modifier.weight(1f),
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
                                        ) {
                                            Icon(Icons.Filled.Shuffle, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(t("shuffle"), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                            if (songs.isNotEmpty()) {
                                Spacer(Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Box {
                                        TextButton(onClick = { sortMenuOpen = true }) {
                                            Icon(
                                                Icons.Filled.Sort,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                            Spacer(Modifier.width(4.dp))
                                            Text(
                                                curatedSortLabel(sortOrder),
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                        }
                                        DropdownMenu(
                                            expanded = sortMenuOpen,
                                            onDismissRequest = { sortMenuOpen = false }
                                        ) {
                                            if (allowAiNaturalOrder) {
                                                DropdownMenuItem(
                                                    text = { Text(t("sort_recommended")) },
                                                    onClick = { sortOrder = null; sortMenuOpen = false }
                                                )
                                            }
                                            DropdownMenuItem(
                                                text = { Text(t("sort_recently_added")) },
                                                onClick = { sortOrder = Repository.SortOrder.RECENTLY_ADDED; sortMenuOpen = false }
                                            )
                                            DropdownMenuItem(
                                                text = { Text(t("sort_recently_played")) },
                                                onClick = { sortOrder = Repository.SortOrder.RECENTLY_PLAYED; sortMenuOpen = false }
                                            )
                                            DropdownMenuItem(
                                                text = { Text(t("sort_title")) },
                                                onClick = { sortOrder = Repository.SortOrder.TITLE; sortMenuOpen = false }
                                            )
                                            DropdownMenuItem(
                                                text = { Text(t("sort_artist")) },
                                                onClick = { sortOrder = Repository.SortOrder.ARTIST; sortMenuOpen = false }
                                            )
                                            DropdownMenuItem(
                                                text = { Text(t("sort_duration")) },
                                                onClick = { sortOrder = Repository.SortOrder.DURATION; sortMenuOpen = false }
                                            )
                                        }
                                    }
                                    if (onSaveAsPlaylist != null) {
                                        OutlinedButton(
                                            onClick = onSaveAsPlaylist,
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                        ) {
                                            Icon(Icons.Filled.BookmarkAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(t("ai_playlist_save"), style = MaterialTheme.typography.labelMedium, maxLines = 1)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (songs.isEmpty()) {
                        item {
                            Text(
                                emptyMessage,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    } else if (isGridView) {
                        items(songChunks, key = { group -> "grid_${group.first().id}" }) { group ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                group.forEach { song ->
                                    CuratedSongGridCard(
                                        song = song,
                                        onClick = { if (selectionMode) toggleSelected(song.id) else playSong(song) },
                                        onLongClick = { if (selectionMode) toggleSelected(song.id) else songForOptions = song },
                                        modifier = Modifier.weight(1f),
                                        isPlaying = song.id == currentSongId,
                                        artSize = if (isLandscape) 88.dp else 120.dp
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
                                    if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                                    else Color.Transparent
                                )
                            ) {
                                SongRow(
                                    song = song,
                                    onClick = {
                                        if (selectionMode) toggleSelected(song.id)
                                        else playSong(song)
                                    },
                                    onLongClick = { if (selectionMode) toggleSelected(song.id) else songForOptions = song },
                                    onOpenMenu = { songForOptions = song },
                                    onToggleFavorite = { scope.launch { repo.toggleFavorite(song) } },
                                    isPlaying = song.id == currentSongId,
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
                AutoHideCountToolbar(
                    scrollState = scrollState,
                    count = songs.size,
                    isGrid = isGridView,
                    onToggleView = { scope.launch { Preferences.setPlaylistViewMode(if (!isGridView) "GRID" else "LIST") } },
                    sleepTimerActive = sleepTimerMinutes > 0,
                    onOpenSleepTimer = { showSleepTimerDialog = true }
                )
                ScrollJumpButtons(
                    scrollState = scrollState,
                    modifier = Modifier.align(Alignment.CenterEnd).padding(top = 52.dp, bottom = 96.dp, end = 2.dp)
                )
            }
        }
    }

    if (showAddToPlaylistDialog) {
        AlertDialog(
            onDismissRequest = {
                showAddToPlaylistDialog = false
                songForAddToPlaylist = null
            },
            title = { Text(t("add_to_list")) },
            text = {
                Column {
                    if (allPlaylists.isEmpty()) {
                        Text(t("no_lists_yet"))
                    } else {
                        allPlaylists.forEach { pl ->
                            TextButton(
                                onClick = {
                                    songForAddToPlaylist?.let { song ->
                                        scope.launch {
                                            try { repo.addSongsToPlaylist(pl.id, listOf(song.id)) } catch (e: Exception) { e.printStackTrace() }
                                        }
                                    }
                                    showAddToPlaylistDialog = false
                                    songForAddToPlaylist = null
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(pl.name, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = {
                    showAddToPlaylistDialog = false
                    songForAddToPlaylist = null
                }) { Text(t("cancel")) }
            }
        )
    }

    songToEdit?.let { song ->
        var editTitle by remember { mutableStateOf(song.title ?: "") }
        var editArtist by remember { mutableStateOf(song.artist ?: "") }
        var editAlbum by remember { mutableStateOf(song.album ?: "") }
        AlertDialog(
            onDismissRequest = { songToEdit = null },
            title = { Text(t("edit_info")) },
            text = {
                Column {
                    OutlinedTextField(
                        value = editTitle,
                        onValueChange = { editTitle = it },
                        label = { Text(t("title")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = editArtist,
                        onValueChange = { editArtist = it },
                        label = { Text(t("artist")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = editAlbum,
                        onValueChange = { editAlbum = it },
                        label = { Text(t("album")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        try {
                            repo.updateSongInfo(
                                song.id,
                                title = editTitle.trim().ifBlank { null },
                                artist = editArtist.trim().ifBlank { null },
                                album = editAlbum.trim().ifBlank { null }
                            )
                        } catch (e: Exception) {
                            e.printStackTrace()
                        }
                    }
                    songToEdit = null
                }) { Text(t("save")) }
            },
            dismissButton = {
                TextButton(onClick = { songToEdit = null }) { Text(t("cancel")) }
            }
        )
    }

    if (showNewPlaylistFromSelectedDialog) {
        var newName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewPlaylistFromSelectedDialog = false },
            title = { Text(tf("create_with_count", selectedIds.size)) },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text(t("name")) },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (newName.isNotBlank()) {
                            val trimmed = newName.trim()
                            val capitalized = if (trimmed.isNotEmpty()) {
                                trimmed.substring(0, 1).uppercase() + trimmed.substring(1)
                            } else trimmed
                            val ids = selectedIds.toList()
                            scope.launch {
                                try {
                                    val newId = repo.createPlaylist(capitalized)
                                    if (newId > 0 && ids.isNotEmpty()) repo.addSongsToPlaylist(newId, ids)
                                } catch (e: Exception) {
                                    e.printStackTrace()
                                }
                            }
                            exitSelectionMode()
                        }
                        showNewPlaylistFromSelectedDialog = false
                    },
                    enabled = newName.isNotBlank()
                ) { Text(t("create")) }
            },
            dismissButton = {
                TextButton(onClick = { showNewPlaylistFromSelectedDialog = false }) {
                    Text(t("cancel"))
                }
            }
        )
    }

    songToDelete?.let { song ->
        AlertDialog(
            onDismissRequest = { songToDelete = null },
            title = { Text(t("delete_song")) },
            text = { Text(t("delete_song_confirm")) },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        try { repo.deleteSongById(song.id) } catch (e: Exception) { e.printStackTrace() }
                    }
                    songToDelete = null
                }) { Text(t("delete")) }
            },
            dismissButton = {
                TextButton(onClick = { songToDelete = null }) { Text(t("cancel")) }
            }
        )
    }

    if (showSleepTimerDialog) {
        SleepTimerDialog(
            activeMinutes = sleepTimerMinutes,
            onDismiss = { showSleepTimerDialog = false }
        )
    }

    SongFileActionsHost(
        songForOptions = songForOptions,
        onDismissOptions = { songForOptions = null },
        onToggleFavorite = { s -> scope.launch { repo.toggleFavorite(s) } },
        onAddToPlaylist = { songForAddToPlaylist = it; showAddToPlaylistDialog = true },
        onEditInfo = { songToEdit = it },
        onDeleteFromApp = { songToDelete = it },
        onSelect = { toggleSelected(it.id) },
        snackbarHostState = snackbarHostState
    )
}

@Composable
private fun curatedSortLabel(order: Repository.SortOrder?): String = when (order) {
    null -> t("sort_recommended")
    Repository.SortOrder.RECENTLY_ADDED -> t("sort_recently_added")
    Repository.SortOrder.RECENTLY_PLAYED -> t("sort_recently_played")
    Repository.SortOrder.TITLE -> t("sort_title")
    Repository.SortOrder.ARTIST -> t("sort_artist")
    Repository.SortOrder.DURATION -> t("sort_duration")
}

@Composable
private fun CuratedSelectionBanner(
    count: Int,
    onPlaySelected: () -> Unit,
    onAddToFavorites: () -> Unit,
    onCreatePlaylistFromSelected: () -> Unit,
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
            IconButton(onClick = onExit) {
                Icon(Icons.Filled.Close, contentDescription = t("cancel"))
            }
            Text(
                tf("selected_count", count),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                maxLines = 1
            )
            IconButton(onClick = onPlaySelected) {
                Icon(Icons.Filled.PlayArrow, contentDescription = t("play_all"))
            }
            IconButton(onClick = onAddToFavorites) {
                Icon(
                    Icons.Filled.Favorite,
                    contentDescription = t("add_to_favorites"),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
            IconButton(onClick = onCreatePlaylistFromSelected) {
                Icon(
                    Icons.Filled.QueueMusic,
                    contentDescription = tf("create_with_count", count)
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CuratedSongGridCard(
    song: Song,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
    modifier: Modifier = Modifier,
    isPlaying: Boolean = false,
    artSize: Dp = 120.dp
) {
    Column(
        modifier = modifier
            .padding(4.dp)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box {
            AlbumArt(song = song, size = artSize)
            if (song.isFavorite) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(5.dp)
                        .size(24.dp)
                        .background(Color.Black.copy(alpha = 0.62f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Filled.Favorite,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            song.displayTitle,
            style = MaterialTheme.typography.bodySmall,
            color = if (isPlaying) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        Text(
            song.displayArtist,
            style = MaterialTheme.typography.bodySmall,
            color = if (isPlaying) MaterialTheme.colorScheme.primary.copy(alpha = 0.7f) else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

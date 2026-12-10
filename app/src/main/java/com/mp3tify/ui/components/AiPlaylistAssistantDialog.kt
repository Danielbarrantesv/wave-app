package com.mp3tify.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mp3tify.ai.AiPlaylistProposal
import com.mp3tify.ai.AiPreset
import com.mp3tify.ai.PlaylistAiEngine
import com.mp3tify.data.model.Song
import com.mp3tify.data.model.displayArtist
import com.mp3tify.data.model.displayTitle
import com.mp3tify.ui.LocalAppLanguage
import com.mp3tify.ui.t
import com.mp3tify.ui.tf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun AiPlaylistAssistantDialog(
    songs: List<Song>,
    currentSong: Song?,
    onDismiss: () -> Unit,
    onPlayNow: (List<Song>) -> Unit,
    onSavePlaylist: (name: String, songIds: List<Long>) -> Unit
) {
    val lang = LocalAppLanguage.current
    val isSpanish = lang == "es" || lang.isBlank()

    var prompt by remember { mutableStateOf("") }
    var selectedPreset by remember { mutableStateOf<AiPreset?>(AiPreset.FOR_YOU) }
    var targetCount by remember { mutableIntStateOf(20) }
    var variationSeed by remember { mutableLongStateOf(System.currentTimeMillis()) }

    var proposal by remember { mutableStateOf<AiPlaylistProposal?>(null) }
    var playlistName by remember { mutableStateOf("") }
    var previewSongs by remember { mutableStateOf<List<Song>>(emptyList()) }

    LaunchedEffect(songs.size, selectedPreset, targetCount, variationSeed) {
        if (songs.isEmpty()) {
            proposal = null
            previewSongs = emptyList()
            return@LaunchedEffect
        }
        val res = withContext(Dispatchers.Default) {
            PlaylistAiEngine.recommend(
                library = songs,
                prompt = prompt,
                preset = selectedPreset,
                desiredCount = targetCount,
                seedSong = currentSong,
                variationSeed = variationSeed,
                spanishUi = isSpanish
            )
        }
        proposal = res
        playlistName = res.suggestedName
        previewSongs = res.songs
    }

    fun regenerate(newPreset: AiPreset? = selectedPreset) {
        selectedPreset = newPreset
        variationSeed = System.currentTimeMillis()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .heightIn(max = 680.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Filled.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        t("ai_playlist_title"),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Filled.Close, contentDescription = t("close"))
                    }
                }

                if (songs.isEmpty()) {
                    Spacer(Modifier.height(16.dp))
                    Text(
                        t("ai_playlist_empty_library"),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = onDismiss) { Text(t("close")) }
                    }
                    return@Column
                }

                Spacer(Modifier.height(10.dp))

                OutlinedTextField(
                    value = prompt,
                    onValueChange = { prompt = it },
                    placeholder = {
                        Text(
                            t("ai_playlist_prompt_hint"),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { regenerate(null) }),
                    trailingIcon = {
                        IconButton(onClick = { regenerate(null) }) {
                            Icon(
                                Icons.Filled.AutoAwesome,
                                contentDescription = t("ai_playlist_generate"),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(8.dp))

                val presets = buildList {
                    add(AiPreset.FOR_YOU to t("ai_preset_for_you"))
                    add(AiPreset.DRIVE to t("ai_preset_drive"))
                    add(AiPreset.CHILL to t("ai_preset_chill"))
                    add(AiPreset.ENERGY to t("ai_preset_energy"))
                    add(AiPreset.DISCOVER to t("ai_preset_discover"))
                    if (currentSong != null) {
                        add(AiPreset.SIMILAR to t("ai_preset_similar"))
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    presets.forEach { (preset, label) ->
                        FilterChip(
                            selected = selectedPreset == preset && prompt.isBlank(),
                            onClick = {
                                prompt = ""
                                regenerate(preset)
                            },
                            label = { Text(label, maxLines = 1) }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(12, 20, 30).forEach { countOption ->
                        FilterChip(
                            selected = targetCount == countOption,
                            onClick = { targetCount = countOption },
                            label = { Text("$countOption") }
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { regenerate(if (prompt.isNotBlank()) null else selectedPreset) }) {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(t("ai_playlist_regenerate"))
                    }
                }

                val currentProposal = proposal
                if (currentProposal != null && previewSongs.isNotEmpty()) {
                    OutlinedTextField(
                        value = playlistName,
                        onValueChange = { playlistName = it },
                        label = { Text(t("ai_playlist_name_label")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Text(
                            currentProposal.explanation,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(Modifier.height(6.dp))
                    Text(
                        tf("songs_count", previewSongs.size),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(4.dp))

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .heightIn(min = 120.dp, max = 260.dp)
                    ) {
                        items(previewSongs, key = { it.id }) { song ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AlbumArt(
                                    song = song,
                                    size = 38.dp,
                                    modifier = Modifier.clip(RoundedCornerShape(8.dp))
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        song.displayTitle,
                                        style = MaterialTheme.typography.bodyMedium,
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
                                Text(
                                    formatDuration(song.durationMs),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                IconButton(
                                    onClick = {
                                        previewSongs = previewSongs.filterNot { it.id == song.id }
                                    },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(
                                        Icons.Filled.Close,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                onPlayNow(previewSongs)
                                onDismiss()
                            },
                            enabled = previewSongs.isNotEmpty(),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(t("play_all"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Button(
                            onClick = {
                                val finalName = playlistName.trim().ifBlank { currentProposal.suggestedName }
                                onSavePlaylist(finalName, previewSongs.map { it.id })
                                onDismiss()
                            },
                            enabled = previewSongs.isNotEmpty(),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(t("ai_playlist_save"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                } else {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        t("ai_playlist_no_matches"),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

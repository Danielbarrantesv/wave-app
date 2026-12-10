package com.mp3tify.ui.screens.drive

import com.mp3tify.data.model.displayArtist
import com.mp3tify.data.model.displayTitle

import android.content.res.Configuration
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.mp3tify.playback.PlaybackController
import com.mp3tify.ui.components.formatDuration
import com.mp3tify.ui.t
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.abs

@Composable
fun DriveModeScreen(onBack: () -> Unit) {
    val state by PlaybackController.state.collectAsState()
    val livePositionMs by PlaybackController.positionMs.collectAsState()
    val current = state.playlist.getOrNull(state.currentWindow)
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    var tickPosition by remember { mutableLongStateOf(livePositionMs) }
    var scrubDeltaMs by remember { mutableLongStateOf(0L) }
    var isScrubbing by remember { mutableStateOf(false) }

    LaunchedEffect(livePositionMs, isScrubbing) {
        if (!isScrubbing) {
            tickPosition = livePositionMs
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        val model: Any? = current?.artUri?.let {
            if (it.startsWith("/")) File(it) else Uri.parse(it)
        }
        if (model != null) {
            AsyncImage(
                model = model,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Black.copy(alpha = 0.6f),
                            Color.Black.copy(alpha = 0.8f),
                            Color.Black.copy(alpha = 0.6f)
                        )
                    )
                )
        )

        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Bottom))
                .padding(horizontal = 24.dp, vertical = if (isLandscape) 12.dp else 24.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(
                        Icons.Filled.ArrowBack,
                        contentDescription = t("back"),
                        tint = Color.White
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    t("drive_mode"),
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(Modifier.weight(1f))

            Column {
                Text(
                    current?.displayTitle ?: "Wave",
                    fontSize = if (isLandscape) 26.sp else 32.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    current?.displayArtist ?: "",
                    fontSize = if (isLandscape) 18.sp else 22.sp,
                    color = Color.White.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "${formatDuration(tickPosition)} / ${formatDuration(state.durationMs)}",
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (isScrubbing && scrubDeltaMs != 0L) {
                        val sec = abs(scrubDeltaMs / 1000L)
                        val sign = if (scrubDeltaMs >= 0L) "+" else "-"
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                        ) {
                            Text(
                                text = "${if (scrubDeltaMs >= 0L) t("drive_forwarding") else t("drive_rewinding")} ${sign}${sec}s",
                                color = Color.White,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
                if (state.durationMs > 0L) {
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { (tickPosition.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = Color.White.copy(alpha = 0.2f)
                    )
                }
            }

            Spacer(Modifier.weight(1f))

            val sideBtnSize = if (isLandscape) 82.dp else 96.dp
            val centerBtnSize = if (isLandscape) 106.dp else 130.dp

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                DriveSeekHoldButton(
                    isForward = false,
                    buttonSize = sideBtnSize,
                    idleIcon = Icons.Filled.SkipPrevious,
                    seekingIcon = Icons.Filled.FastRewind,
                    contentDescription = t("previous"),
                    onTap = { PlaybackController.skipToPrevious() },
                    onSeekStart = {
                        isScrubbing = true
                        scrubDeltaMs = 0L
                    },
                    onSeekStep = { delta ->
                        scrubDeltaMs += delta
                        tickPosition = PlaybackController.seekBy(delta)
                    },
                    onSeekEnd = {
                        isScrubbing = false
                        scrubDeltaMs = 0L
                    }
                )

                Surface(
                    onClick = {
                        if (state.isPlaying) PlaybackController.pause() else PlaybackController.play()
                    },
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(centerBtnSize)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = t("pause"),
                            tint = Color.Black,
                            modifier = Modifier.size(if (isLandscape) 58.dp else 72.dp)
                        )
                    }
                }

                DriveSeekHoldButton(
                    isForward = true,
                    buttonSize = sideBtnSize,
                    idleIcon = Icons.Filled.SkipNext,
                    seekingIcon = Icons.Filled.FastForward,
                    contentDescription = t("next"),
                    onTap = { PlaybackController.skipToNext() },
                    onSeekStart = {
                        isScrubbing = true
                        scrubDeltaMs = 0L
                    },
                    onSeekStep = { delta ->
                        scrubDeltaMs += delta
                        tickPosition = PlaybackController.seekBy(delta)
                    },
                    onSeekEnd = {
                        isScrubbing = false
                        scrubDeltaMs = 0L
                    }
                )
            }

            Spacer(Modifier.height(if (isLandscape) 8.dp else 14.dp))
            Text(
                text = t("drive_hold_hint"),
                color = Color.White.copy(alpha = 0.65f),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )

            Spacer(Modifier.height(if (isLandscape) 6.dp else 18.dp))
        }
    }
}

@Composable
private fun DriveSeekHoldButton(
    isForward: Boolean,
    buttonSize: Dp,
    idleIcon: ImageVector,
    seekingIcon: ImageVector,
    contentDescription: String,
    onTap: () -> Unit,
    onSeekStart: () -> Unit,
    onSeekStep: (Long) -> Unit,
    onSeekEnd: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    var isPressed by remember { mutableStateOf(false) }
    var isSeeking by remember { mutableStateOf(false) }

    val bgColor = when {
        isSeeking -> MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
        isPressed -> Color.White.copy(alpha = 0.34f)
        else -> Color.White.copy(alpha = 0.2f)
    }

    Surface(
        shape = CircleShape,
        color = bgColor,
        border = if (isSeeking) BorderStroke(2.dp, Color.White) else null,
        modifier = Modifier
            .size(buttonSize)
            .clip(CircleShape)
            .pointerInput(isForward) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    isPressed = true
                    isSeeking = false
                    var holdStarted = false
                    var releasedNormally = false
                    val holdJob: Job = scope.launch {
                        delay(340L)
                        holdStarted = true
                        isSeeking = true
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onSeekStart()
                        var elapsedHoldMs = 0L
                        while (isActive) {
                            val step = if (elapsedHoldMs >= 1600L) 5000L else 3000L
                            onSeekStep(if (isForward) step else -step)
                            delay(180L)
                            elapsedHoldMs += 180L
                        }
                    }
                    try {
                        do {
                            val event = awaitPointerEvent()
                        } while (event.changes.any { it.pressed })
                        releasedNormally = true
                    } finally {
                        holdJob.cancel()
                        isPressed = false
                        isSeeking = false
                        if (holdStarted) {
                            onSeekEnd()
                        } else if (releasedNormally) {
                            onTap()
                        }
                    }
                }
            }
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = if (isSeeking) seekingIcon else idleIcon,
                contentDescription = contentDescription,
                tint = if (isSeeking) Color.Black else Color.White,
                modifier = Modifier.size(buttonSize * 0.45f)
            )
        }
    }
}

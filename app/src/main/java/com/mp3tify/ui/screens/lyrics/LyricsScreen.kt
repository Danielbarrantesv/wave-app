package com.mp3tify.ui.screens.lyrics

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.mp3tify.lyrics.LrcLibClient
import com.mp3tify.lyrics.LrcParser
import com.mp3tify.lyrics.ParsedLyrics
import com.mp3tify.playback.PlaybackController
import com.mp3tify.ui.t
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Lyrics screen — AUTO-SEARCH ON ENTRY. There are NO buttons at all:
 * the cache is checked first, otherwise lrclib.net is queried automatically.
 *
 * CRITICAL (v2.5.23 UI):
 *   - Background: portada del album actual como fondo (AsyncImage de Coil),
 *     con scrim oscuro (Color.Black alpha 0.75) encima para que la letra
 *     sea legible.
 *   - Top bar: padding top con WindowInsets.safeDrawing.only(WindowInsetsSides.Top) para que la flecha
 *     de back y el título "Letra" no se corten con la status bar.
 *   - Texto de la letra: blanco para línea activa, gris claro para inactivas,
 *     para contraste con el fondo oscuro.
 */
@Composable
fun LyricsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val state by PlaybackController.state.collectAsState()
    val barMeta by PlaybackController.barMeta.collectAsState()
    val current = state.playlist.getOrNull(state.currentWindow)

    var loading by remember { mutableStateOf(false) }
    var notAvailable by remember { mutableStateOf(false) }
    var parsed by remember { mutableStateOf<ParsedLyrics?>(null) }


    LaunchedEffect(current?.id) {
        // CRITICAL (v2.5.27): REVERTIDO el listState.scrollToItem(0) de v2.5.25.
        // El usuario reportó que causaba el spinner 'buscando letra' pegado.
        // Probablemente scrollToItem(0) se cuelga cuando el LazyColumn aún no
        // tiene items renderizados (parsed == null al inicio del ciclo), y eso
        // bloquea el LaunchedEffect antes de que pueda setear loading o cargar
        // las letras. Sin esta línea, el flujo funciona correctamente.
        val song = current
        // CRITICAL (v2.5.26): resetear loading al inicio de cada ciclo. Sin esto,
        // si el LaunchedEffect se cancela a mitad (porque current?.id cambió
        // rapidamente, ej: skip varias veces), loading se queda en true para
        // siempre y el usuario ve el spinner 'buscando letra' pegado.
        loading = false
        parsed = null
        notAvailable = false
        if (song == null) {
            return@LaunchedEffect
        }
        val artist = song.artist ?: ""
        val track = song.title ?: song.fileName
        if (track.isBlank()) {
            notAvailable = true
            return@LaunchedEffect
        }
        // CRITICAL (v2.5.26): try-finally para asegurar que loading siempre se
        // resetee a false, incluso si la coroutine se cancela (CancellationException)
        // o si hay un error inesperado. Sin esto, loading puede quedar en true.
        try {
            if (LrcLibClient.isCached(context, artist, track)) {
                // Cache hit: cargar sincrónicamente (rápido, no necesita loading)
                val raw = LrcLibClient.getLyrics(
                    context, artist, track, song.album, song.durationMs / 1000
                )
                val p = raw?.let { LrcParser.parse(it) }
                if (p != null) parsed = p else notAvailable = true
            } else {
                // Cache miss: fetch de red con loading visible
                loading = true
                val raw = withContext(Dispatchers.IO) {
                    LrcLibClient.getLyrics(
                        context, artist, track, song.album, song.durationMs / 1000
                    )
                }
                val p = raw?.let { LrcParser.parse(it) }
                if (p != null) parsed = p else notAvailable = true
            }
        } catch (e: Exception) {
            notAvailable = true
        } finally {
            // CRITICAL (v2.5.26): SIEMPRE resetear loading, incluso si la
            // coroutine fue cancelada (CancellationException no se catchea
            // arriba porque es Exception, pero por seguridad lo ponemos aquí).
            loading = false
        }
    }

    val lyrics = parsed
    val posState = PlaybackController.positionMs.collectAsState()
    val activeIndex by remember(lyrics) { androidx.compose.runtime.derivedStateOf { if (lyrics != null) LrcParser.activeLineIndex(lyrics, posState.value) else -1 } }


    // CRITICAL (v2.5.23 UI): modelo de imagen para el background.
    // Si el song tiene artUri, usarlo; si no, el background queda solo con
    // el scrim oscuro (Color.Black alpha 0.75) sobre el fondo del Surface.
    val artModel: Any? = current?.let { song ->
        val artUri = song.artUri
        when {
            artUri.isNullOrBlank() -> null
            artUri.startsWith("content") -> android.net.Uri.parse(artUri)
            artUri.startsWith("/") -> File(artUri)
            else -> artUri
        }
    }

    // Box que envuelve todo, con la portada del album como background + scrim oscuro.
    Box(Modifier.fillMaxSize()) {
        // Layer 1: portada del album como background (fillMaxSize, ContentScale.Crop).
        if (artModel != null) {
            AsyncImage(
                model = artModel,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        // Layer 2: scrim oscuro encima de la portada para que la letra sea legible.
        // Color.Black con alpha 0.75 — oscurece la portada pero deja entrever algo.
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.75f))
        )

        // Layer 3: contenido (top bar + lyrics) encima del scrim.
        Column(Modifier.fillMaxSize()) {
            // Top bar: back + title only.
            // CRITICAL (v2.5.23 UI): padding top con WindowInsets.safeDrawing.only(WindowInsetsSides.Top) para
            // que la flecha de back y el título "Letra" no se corten con la
            // status bar (batería/hora/wifi) del sistema.
            Row(
                Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
                    .padding(horizontal = 4.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        Icons.Filled.ArrowBack,
                        contentDescription = t("back"),
                        tint = Color.White
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    t("lyrics"),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }

            Box(Modifier.fillMaxSize().padding(bottom = 24.dp)) {
                when {
                    loading -> {
                        Column(
                            Modifier.fillMaxSize(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.height(12.dp))
                            Text(
                                t("searching_lyrics"),
                                color = Color.White.copy(alpha = 0.7f)
                            )
                        }
                    }
                    notAvailable -> {
                        NoLyricsCircularWave(
                            isPlaying = barMeta.isPlaying,
                            label = t("lyrics_not_available"),
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    lyrics != null -> {
                        key(current?.id) {
                            val listState = rememberLazyListState()
                            LaunchedEffect(activeIndex) {
                                try { listState.animateScrollToItem(if (activeIndex <= 3) 0 else activeIndex - 3) } catch (_: Exception) {}
                            }
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                itemsIndexed(lyrics.lines) { i, line ->
                                    val active = i == activeIndex
                                    val sizeSp by animateFloatAsState(if (active) 25f else 16f, animationSpec = tween(220), label = "lyrSz")
                                    val lineColor by animateColorAsState(if (active) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.52f), animationSpec = tween(220), label = "lyrClr")
                                    Text(
                                        line.text.ifBlank { " " },
                                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = sizeSp.sp, lineHeight = (sizeSp * 1.32f).sp, fontWeight = if (active) FontWeight.ExtraBold else FontWeight.Normal),
                                        color = lineColor,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { PlaybackController.seekTo(line.timeMs); if (!PlaybackController.barMeta.value.isPlaying) PlaybackController.play() }.padding(vertical = 10.dp, horizontal = 8.dp)
                                    )
                                }
                            }
                        }
                    }
                    else -> {
                        // Initial state (no song yet).
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = Color.White)
                        }
                    }
                }
            }
        }
    }
}


@Composable
private fun NoLyricsCircularWave(
    isPlaying: Boolean,
    label: String,
    modifier: Modifier = Modifier
) {
    var timeSec by remember { mutableStateOf(0f) }
    var energy by remember { mutableStateOf(if (isPlaying) 1f else 0.16f) }

    LaunchedEffect(isPlaying) {
        var lastNs = 0L
        while (true) {
            withFrameNanos { frameNs ->
                if (lastNs != 0L) {
                    val dt = ((frameNs - lastNs) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    val target = if (isPlaying) 1f else 0.16f
                    energy += (target - energy) * (dt * 6f).coerceIn(0f, 1f)
                    timeSec += dt * (0.45f + 0.95f * energy)
                }
                lastNs = frameNs
            }
        }
    }

    Box(modifier = modifier.padding(horizontal = 24.dp), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.size(300.dp)) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val baseR = size.minDimension * 0.31f
            val hueBase = (timeSec * 38f) % 360f

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.hsv(hueBase, 0.80f, 0.95f, alpha = 0.12f * energy + 0.05f),
                        Color.hsv((hueBase + 120f) % 360f, 0.80f, 0.90f, alpha = 0.05f),
                        Color.Transparent
                    ),
                    center = Offset(cx, cy),
                    radius = size.minDimension * 0.48f
                ),
                center = Offset(cx, cy),
                radius = size.minDimension * 0.48f
            )

            val barCount = 64
            val maxBarLen = size.minDimension * 0.13f
            for (i in 0 until barCount) {
                val angle = (i.toFloat() / barCount) * (2.0 * PI).toFloat() - (PI / 2.0).toFloat()
                val n1 = sin(i * 0.38f + timeSec * 4.8f)
                val n2 = cos(i * 0.21f - timeSec * 3.1f)
                val n3 = sin(i * 0.65f + timeSec * 6.4f)
                val pulse = 0.5f + 0.5f * sin(timeSec * 3.4f)
                val mag = ((0.22f + 0.45f * kotlin.math.abs(n1 * 0.55f + n2 * 0.30f + n3 * 0.15f)) * (0.65f + 0.55f * pulse)) * energy
                val rIn = baseR + 14.dp.toPx()
                val rOut = rIn + (4.dp.toPx() + maxBarLen * mag)
                val cosA = cos(angle)
                val sinA = sin(angle)
                val barHue = (hueBase + i * (360f / barCount)) % 360f
                drawLine(
                    color = Color.hsv(barHue, 0.90f, 1.0f, alpha = 0.72f + 0.22f * energy),
                    start = Offset(cx + cosA * rIn, cy + sinA * rIn),
                    end = Offset(cx + cosA * rOut, cy + sinA * rOut),
                    strokeWidth = 3.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            val steps = 120
            for (layer in 0 until 3) {
                val path = Path()
                val layerHue = (hueBase + layer * 62f) % 360f
                val freq1 = 5 + layer * 2
                val freq2 = 8 - layer
                val speed1 = 2.5f + layer * 0.9f
                val speed2 = 3.2f + layer * 0.7f
                val beat = 0.6f + 0.4f * sin(timeSec * 3.8f + layer * 0.8f)

                for (step in 0..steps) {
                    val theta = (step.toFloat() / steps) * (2.0 * PI).toFloat()
                    val w = (
                        sin(theta * freq1 + timeSec * speed1) * (8.dp.toPx() * beat) +
                            cos(theta * freq2 - timeSec * speed2) * (5.dp.toPx() * beat)
                        ) * energy
                    val r = baseR + (layer - 1) * 4.dp.toPx() + w
                    val x = cx + cos(theta) * r
                    val y = cy + sin(theta) * r
                    if (step == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()

                val ringBrush = Brush.sweepGradient(
                    colors = listOf(
                        Color.hsv(layerHue, 0.90f, 1.0f, alpha = 0.85f),
                        Color.hsv((layerHue + 90f) % 360f, 0.90f, 1.0f, alpha = 0.85f),
                        Color.hsv((layerHue + 180f) % 360f, 0.90f, 1.0f, alpha = 0.85f),
                        Color.hsv((layerHue + 270f) % 360f, 0.90f, 1.0f, alpha = 0.85f),
                        Color.hsv(layerHue, 0.90f, 1.0f, alpha = 0.85f)
                    ),
                    center = Offset(cx, cy)
                )

                drawPath(
                    path = path,
                    brush = ringBrush,
                    style = Stroke(width = 7.dp.toPx()),
                    alpha = 0.20f
                )
                drawPath(
                    path = path,
                    brush = ringBrush,
                    style = Stroke(width = 2.4.dp.toPx()),
                    alpha = 0.90f
                )
            }
        }

        Text(
            text = label,
            color = Color.White.copy(alpha = 0.92f),
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            lineHeight = 20.sp,
            modifier = Modifier.widthIn(max = 165.dp)
        )
    }
}

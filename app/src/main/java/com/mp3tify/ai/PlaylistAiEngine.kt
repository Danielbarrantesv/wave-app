package com.mp3tify.ai

import com.mp3tify.data.model.Song
import com.mp3tify.data.model.displayArtist
import com.mp3tify.data.model.displayTitle
import java.text.Normalizer
import kotlin.math.abs
import kotlin.random.Random

enum class AiPreset(val id: String) {
    FOR_YOU("for_you"),
    DRIVE("drive"),
    CHILL("chill"),
    ENERGY("energy"),
    DISCOVER("discover"),
    SIMILAR("similar")
}

data class AiPlaylistProposal(
    val suggestedName: String,
    val explanation: String,
    val songs: List<Song>,
    val highlights: List<String>
)

object PlaylistAiEngine {

    private val STOPWORDS = setOf(
        "de", "la", "el", "los", "las", "un", "una", "unos", "unas", "y", "o", "en",
        "con", "para", "por", "que", "como", "algo", "musica", "music", "cancion",
        "canciones", "song", "songs", "tema", "temas", "playlist", "lista", "mix",
        "quiero", "dame", "crea", "crear", "haz", "hazme", "pon", "ponme", "tipo",
        "estilo", "suene", "escuchar", "oir", "me", "mi", "mis", "tu", "tus", "del",
        "al", "lo", "mas", "muy", "sin", "sobre", "entre", "make", "create", "with",
        "for", "the", "and", "some", "good", "best", "tracks", "track", "mood"
    )

    private val CHILL_KEYWORDS = setOf(
        "chill", "relax", "tranquil", "suave", "noche", "night", "dormir", "sleep",
        "lofi", "lo-fi", "acust", "acoustic", "balad", "ballad", "slow", "lento",
        "lenta", "piano", "jazz", "ambient", "estudi", "study", "focus", "triste",
        "sad", "romant", "amor", "love", "soul", "r&b", "indie", "folk", "soft", "calma"
    )

    private val ENERGY_KEYWORDS = setOf(
        "gym", "entrenar", "workout", "correr", "run", "energ", "fiesta", "party",
        "movid", "rock", "metal", "punk", "pop", "dance", "electro", "edm", "house",
        "techno", "reggaeton", "regueton", "urbano", "trap", "rap", "hip", "salsa",
        "cumbia", "merengue", "bachata", "feliz", "happy", "alegr", "verano", "ritmo",
        "fuerte", "upbeat", "power", "baila", "perreo", "disco", "funk"
    )

    private val DRIVE_KEYWORDS = setOf(
        "carro", "auto", "coche", "conduc", "manej", "viaj", "carretera", "road",
        "drive", "driving", "cruis", "autopista"
    )

    private val DISCOVER_KEYWORDS = setOf(
        "olvidad", "descubr", "nuev", "menos", "poco", "rara", "escond", "discover",
        "forgotten", "unplayed", "fresh", "hidden"
    )

    private val RETRO_KEYWORDS = setOf(
        "retro", "clasic", "classic", "old", "viej", "recuerdo", "oro", "vintage", "ayer"
    )

    private val FAVORITES_KEYWORDS = setOf(
        "favorit", "mejores", "top", "gustan", "best", "preferid", "love"
    )

    private val SIMILAR_KEYWORDS = setOf(
        "parecid", "similar", "actual", "sonando", "esta", "current", "like"
    )

    private fun norm(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val decomposed = Normalizer.normalize(raw.lowercase(), Normalizer.Form.NFD)
        return decomposed.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "").trim()
    }

    private fun tokenize(text: String): List<String> =
        norm(text)
            .split(Regex("[^a-z0-9&+]+"))
            .filter { it.length >= 2 && !STOPWORDS.contains(it) }

    fun recommend(
        library: List<Song>,
        prompt: String,
        preset: AiPreset? = null,
        desiredCount: Int = 20,
        seedSong: Song? = null,
        variationSeed: Long = System.currentTimeMillis(),
        spanishUi: Boolean = true
    ): AiPlaylistProposal {
        if (library.isEmpty()) {
            return AiPlaylistProposal(
                suggestedName = if (spanishUi) "IA Mix" else "AI Mix",
                explanation = "",
                songs = emptyList(),
                highlights = emptyList()
            )
        }

        val candidates = library.filter { it.durationMs == 0L || it.durationMs >= 30_000L }
            .ifEmpty { library }

        val normalizedPrompt = norm(prompt)
        val tokens = tokenize(prompt)

        val countMatch = Regex("\\b(\\d{1,3})\\s*(canciones|temas|songs|tracks|rolas)?\\b")
            .find(normalizedPrompt)
        val parsedCount = countMatch?.groupValues?.getOrNull(1)?.toIntOrNull()
        val effectiveCount = (parsedCount?.takeIf { it in 4..80 } ?: desiredCount)
            .coerceIn(1, candidates.size)

        val decadeMatch = Regex("\\b(19[6-9]0|20[0-2]0|[6-9]0)s?\\b").find(normalizedPrompt)
        val targetDecadeStart = decadeMatch?.groupValues?.getOrNull(1)?.let { d ->
            when (d) {
                "60" -> 1960
                "70" -> 1970
                "80" -> 1980
                "90" -> 1990
                else -> d.toIntOrNull()
            }
        }

        val wantsChill = preset == AiPreset.CHILL || tokens.any { t -> CHILL_KEYWORDS.any { t.startsWith(it) || it.startsWith(t) } }
        val wantsEnergy = preset == AiPreset.ENERGY || tokens.any { t -> ENERGY_KEYWORDS.any { t.startsWith(it) || it.startsWith(t) } }
        val wantsDrive = preset == AiPreset.DRIVE || tokens.any { t -> DRIVE_KEYWORDS.any { t.startsWith(it) || it.startsWith(t) } }
        val wantsDiscover = preset == AiPreset.DISCOVER || tokens.any { t -> DISCOVER_KEYWORDS.any { t.startsWith(it) || it.startsWith(t) } }
        val wantsRetro = tokens.any { t -> RETRO_KEYWORDS.any { t.startsWith(it) || it.startsWith(t) } } || targetDecadeStart != null
        val wantsFavorites = tokens.any { t -> FAVORITES_KEYWORDS.any { t.startsWith(it) || it.startsWith(t) } }
        val wantsSimilar = preset == AiPreset.SIMILAR || (seedSong != null && tokens.any { t -> SIMILAR_KEYWORDS.any { t.startsWith(it) } })

        val favArtistCounts = mutableMapOf<String, Int>()
        val favGenreCounts = mutableMapOf<String, Int>()
        val recentArtistCounts = mutableMapOf<String, Int>()
        val recentGenreCounts = mutableMapOf<String, Int>()

        val nowSec = System.currentTimeMillis() / 1000L
        for (s in candidates) {
            val a = norm(s.artist).takeIf { it.isNotBlank() && it != "<unknown>" }
            val g = norm(s.genre).takeIf { it.isNotBlank() }
            if (s.isFavorite) {
                if (a != null) favArtistCounts[a] = (favArtistCounts[a] ?: 0) + 1
                if (g != null) favGenreCounts[g] = (favGenreCounts[g] ?: 0) + 1
            }
            if (s.lastPlayedAt > 0L) {
                if (a != null) recentArtistCounts[a] = (recentArtistCounts[a] ?: 0) + 1
                if (g != null) recentGenreCounts[g] = (recentGenreCounts[g] ?: 0) + 1
            }
        }

        val explicitArtists = candidates
            .map { norm(it.artist) }
            .filter { it.length >= 2 && it != "<unknown>" }
            .distinct()
            .filter { art ->
                normalizedPrompt.contains(art) || tokens.any { tok -> tok.length >= 3 && art.contains(tok) }
            }
            .toSet()

        val explicitGenres = candidates
            .map { norm(it.genre) }
            .filter { it.length >= 2 }
            .distinct()
            .filter { gen ->
                normalizedPrompt.contains(gen) || tokens.any { tok -> tok.length >= 3 && gen.contains(tok) }
            }
            .toSet()

        val seedArtist = seedSong?.let { norm(it.artist) }.orEmpty()
        val seedGenre = seedSong?.let { norm(it.genre) }.orEmpty()
        val seedAlbum = seedSong?.let { norm(it.album) }.orEmpty()
        val seedYear = seedSong?.year ?: 0
        val seedDuration = seedSong?.durationMs ?: 0L

        val rng = Random(variationSeed)
        val maxRecentTs = candidates.maxOfOrNull { it.lastPlayedAt }?.coerceAtLeast(1L) ?: 1L

        val scored = candidates.map { song ->
            val a = norm(song.artist)
            val g = norm(song.genre)
            val al = norm(song.album)
            val ti = norm(song.title ?: song.fileName)
            val blob = "$ti $a $al $g"

            var score = 0.0

            if (explicitArtists.contains(a)) score += 45.0
            if (explicitGenres.contains(g)) score += 34.0
            for (tok in tokens) {
                if (tok.length < 2) continue
                if (a.contains(tok)) score += 18.0
                if (g.contains(tok)) score += 16.0
                if (al.contains(tok)) score += 10.0
                if (ti.contains(tok)) score += 12.0
            }

            if (wantsSimilar && seedSong != null) {
                if (song.id == seedSong.id) score += 28.0
                if (seedArtist.isNotBlank() && a == seedArtist) score += 36.0
                if (seedGenre.isNotBlank() && g == seedGenre) score += 28.0
                if (seedAlbum.isNotBlank() && al == seedAlbum) score += 14.0
                if (seedYear > 0 && song.year != null && abs(song.year - seedYear) <= 5) score += 8.0
                if (seedDuration > 0L && song.durationMs > 0L && abs(song.durationMs - seedDuration) <= 45_000L) score += 5.0
            }

            if (wantsChill) {
                if (CHILL_KEYWORDS.any { blob.contains(it) }) score += 24.0
                if (ENERGY_KEYWORDS.any { g.contains(it) } && !g.contains("pop")) score -= 8.0
                if (song.durationMs in 190_000L..420_000L) score += 6.0
            }
            if (wantsEnergy) {
                if (ENERGY_KEYWORDS.any { blob.contains(it) }) score += 24.0
                if (song.durationMs in 140_000L..270_000L) score += 6.0
            }
            if (wantsDrive) {
                if (song.durationMs in 150_000L..340_000L) score += 8.0
                if (song.isFavorite) score += 8.0
                if (song.lastPlayedAt > 0L) score += 6.0
                if (ENERGY_KEYWORDS.any { blob.contains(it) } || g.contains("pop") || g.contains("rock")) score += 8.0
            }
            if (wantsDiscover) {
                score += if (song.lastPlayedAt == 0L) 26.0 else 10.0 * (1.0 - (song.lastPlayedAt.toDouble() / maxRecentTs.toDouble()))
                if ((favArtistCounts[a] ?: 0) > 0 || (favGenreCounts[g] ?: 0) > 0) score += 12.0
            }
            if (wantsRetro) {
                val yr = song.year ?: 0
                if (targetDecadeStart != null && yr in targetDecadeStart..(targetDecadeStart + 9)) {
                    score += 38.0
                } else if (yr in 1950..2012) {
                    score += 18.0
                }
                if (RETRO_KEYWORDS.any { blob.contains(it) }) score += 12.0
            }
            if (wantsFavorites && song.isFavorite) {
                score += 32.0
            }

            val favArtBoost = ((favArtistCounts[a] ?: 0).coerceAtMost(4)) * 3.5
            val favGenBoost = ((favGenreCounts[g] ?: 0).coerceAtMost(6)) * 2.2
            val recArtBoost = ((recentArtistCounts[a] ?: 0).coerceAtMost(4)) * 2.5
            val recGenBoost = ((recentGenreCounts[g] ?: 0).coerceAtMost(6)) * 1.6
            score += favArtBoost + favGenBoost + recArtBoost + recGenBoost
            if (song.isFavorite && !wantsDiscover) score += 6.0

            val ageDays = ((nowSec - song.dateAddedSec).coerceAtLeast(0L) / 86400L).coerceAtMost(365L)
            if (!wantsRetro && ageDays <= 21L) score += 3.0

            score += rng.nextDouble(0.0, 7.5)
            song to score
        }.sortedByDescending { it.second }

        val pool = scored.take((effectiveCount * 4).coerceAtLeast(40).coerceAtMost(scored.size)).toMutableList()
        val chosen = mutableListOf<Song>()
        val artistUsage = mutableMapOf<String, Int>()
        val maxPerArtist = if (explicitArtists.size == 1 || (wantsSimilar && seedArtist.isNotBlank() && candidates.count { norm(it.artist) == seedArtist } >= effectiveCount)) {
            effectiveCount
        } else {
            (effectiveCount / 4).coerceAtLeast(2).coerceAtMost(4)
        }

        while (chosen.size < effectiveCount && pool.isNotEmpty()) {
            val lastArtist = chosen.lastOrNull()?.displayArtist?.lowercase()
            var bestIdx = 0
            var bestAdjusted = Double.NEGATIVE_INFINITY
            val searchLimit = pool.size.coerceAtMost(24)
            for (i in 0 until searchLimit) {
                val (s, baseScore) = pool[i]
                val artKey = s.displayArtist.lowercase()
                val used = artistUsage[artKey] ?: 0
                var adj = baseScore - (used * 11.0)
                if (artKey == lastArtist && explicitArtists.size != 1) adj -= 18.0
                if (used >= maxPerArtist && pool.size > (effectiveCount - chosen.size)) adj -= 45.0
                if (adj > bestAdjusted) {
                    bestAdjusted = adj
                    bestIdx = i
                }
            }
            val picked = pool.removeAt(bestIdx).first
            chosen.add(picked)
            val artKey = picked.displayArtist.lowercase()
            artistUsage[artKey] = (artistUsage[artKey] ?: 0) + 1
        }

        val topGenres = chosen.mapNotNull { it.genre?.trim()?.takeIf { g -> g.isNotBlank() } }
            .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(2).map { it.key }
        val topArtists = chosen.map { it.displayArtist }
            .filter { it != "Artista desconocido" }
            .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(3).map { it.key }

        val suggestedName = buildSuggestedName(
            prompt = prompt,
            preset = preset,
            seedSong = seedSong,
            explicitArtists = explicitArtists,
            topGenres = topGenres,
            targetDecadeStart = targetDecadeStart,
            wantsChill = wantsChill,
            wantsEnergy = wantsEnergy,
            wantsDrive = wantsDrive,
            wantsDiscover = wantsDiscover,
            spanishUi = spanishUi
        )

        val explanation = buildExplanation(
            count = chosen.size,
            topArtists = topArtists,
            topGenres = topGenres,
            wantsChill = wantsChill,
            wantsEnergy = wantsEnergy,
            wantsDrive = wantsDrive,
            wantsDiscover = wantsDiscover,
            wantsSimilar = wantsSimilar,
            seedSong = seedSong,
            spanishUi = spanishUi
        )

        return AiPlaylistProposal(
            suggestedName = suggestedName,
            explanation = explanation,
            songs = chosen,
            highlights = topGenres.ifEmpty { topArtists }
        )
    }

    private fun buildSuggestedName(
        prompt: String,
        preset: AiPreset?,
        seedSong: Song?,
        explicitArtists: Set<String>,
        topGenres: List<String>,
        targetDecadeStart: Int?,
        wantsChill: Boolean,
        wantsEnergy: Boolean,
        wantsDrive: Boolean,
        wantsDiscover: Boolean,
        spanishUi: Boolean
    ): String {
        val prefix = if (spanishUi) "IA Mix" else "AI Mix"
        if (preset == AiPreset.SIMILAR && seedSong != null) {
            return "$prefix · ${seedSong.displayArtist}"
        }
        if (explicitArtists.size == 1) {
            val clean = explicitArtists.first().replaceFirstChar { it.uppercase() }
            return "$prefix · $clean"
        }
        if (targetDecadeStart != null) {
            return "$prefix · ${targetDecadeStart}s"
        }
        return when {
            wantsDrive -> "$prefix · " + if (spanishUi) "En carretera" else "Road Trip"
            wantsChill -> "$prefix · " + if (spanishUi) "Relax nocturno" else "Night Chill"
            wantsEnergy -> "$prefix · " + if (spanishUi) "Energía total" else "High Energy"
            wantsDiscover -> "$prefix · " + if (spanishUi) "Joyas ocultas" else "Hidden Gems"
            prompt.trim().length in 3..26 -> "$prefix · ${prompt.trim().replaceFirstChar { it.uppercase() }}"
            topGenres.isNotEmpty() -> "$prefix · ${topGenres.first()}"
            else -> "$prefix · " + if (spanishUi) "Para ti" else "For You"
        }
    }

    private fun buildExplanation(
        count: Int,
        topArtists: List<String>,
        topGenres: List<String>,
        wantsChill: Boolean,
        wantsEnergy: Boolean,
        wantsDrive: Boolean,
        wantsDiscover: Boolean,
        wantsSimilar: Boolean,
        seedSong: Song?,
        spanishUi: Boolean
    ): String {
        val parts = mutableListOf<String>()
        if (spanishUi) {
            when {
                wantsSimilar && seedSong != null -> parts.add("Basado en \"${seedSong.displayTitle}\" de ${seedSong.displayArtist}")
                wantsDrive -> parts.add("Ritmo constante ideal para conducir")
                wantsChill -> parts.add("Selección suave y relajada")
                wantsEnergy -> parts.add("Temas con más ritmo y energía")
                wantsDiscover -> parts.add("Canciones poco reproducidas afines a tus gustos")
                else -> parts.add("Curada según tus favoritos y lo que más escuchas")
            }
            if (topGenres.isNotEmpty()) parts.add("géneros: ${topGenres.joinToString(", ")}")
            if (topArtists.isNotEmpty()) parts.add("artistas como ${topArtists.take(2).joinToString(" y ")}")
            return "$count canciones · ${parts.joinToString(" · ")}."
        } else {
            when {
                wantsSimilar && seedSong != null -> parts.add("Inspired by \"${seedSong.displayTitle}\" by ${seedSong.displayArtist}")
                wantsDrive -> parts.add("Steady flow tailored for driving")
                wantsChill -> parts.add("Smooth, relaxed selection")
                wantsEnergy -> parts.add("High-energy upbeat picks")
                wantsDiscover -> parts.add("Less-played tracks matching your taste")
                else -> parts.add("Curated from your favorites and listening history")
            }
            if (topGenres.isNotEmpty()) parts.add("genres: ${topGenres.joinToString(", ")}")
            if (topArtists.isNotEmpty()) parts.add("artists like ${topArtists.take(2).joinToString(" & ")}")
            return "$count songs · ${parts.joinToString(" · ")}."
        }
    }
}

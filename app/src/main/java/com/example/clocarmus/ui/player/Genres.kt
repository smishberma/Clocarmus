package com.example.clocarmus.ui.player

import java.util.Locale

internal fun genreKey(value: String): String = value.trim().ifBlank { "Unknown genre" }.lowercase(Locale.ROOT)

internal class GenreEntry(val key: String, val name: String, val members: List<TrackMenuEntry>) {
    val tracks by lazy { alphabeticalTracks(members) }
}

/** Only explicit metadata values create memberships; a slash is part of a genre's name. */
internal fun indexGenres(tracks: List<TrackMenuEntry>): Map<String, GenreEntry> {
    val names = linkedMapOf<String, String>()
    val members = linkedMapOf<String, MutableMap<String, TrackMenuEntry>>()
    tracks.forEach { track ->
        track.genres.ifEmpty { listOf("") }.forEach { value ->
            val key = genreKey(value)
            names.getOrPut(key) { value.trim().ifBlank { "Unknown genre" } }
            val entries = members.getOrPut(key) { linkedMapOf() }
            if (track.id !in entries) entries[track.id] = track
        }
    }
    return members.mapValues { (key, entries) ->
        GenreEntry(key, names.getValue(key), entries.values.toList())
    }
}

internal fun orderGenres(genres: Collection<GenreEntry>): List<GenreEntry> =
    genres.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })

internal fun alphabeticalTracks(tracks: List<TrackMenuEntry>): List<TrackMenuEntry> = tracks.sortedWith(
    compareBy<TrackMenuEntry, String>(String.CASE_INSENSITIVE_ORDER) { it.title }.thenBy { it.id })

private val unknownGenreKey = genreKey("")

internal fun genreCollection(tracks: List<TrackMenuEntry>, genre: String?): List<TrackMenuEntry> {
    if (genre == null) return tracks
    val key = genreKey(genre)
    val matching = tracks.filter { track ->
        if (track.genres.isEmpty()) key == unknownGenreKey
        else track.genres.any { genreKey(it) == key }
    }
    return alphabeticalTracks(matching.distinctBy { it.id })
}

/** Qualify using matching tracks, then count and open the full album from the library. */
internal fun genreAlbums(
    matching: List<TrackMenuEntry>, albums: () -> Map<AlbumIdentity, AlbumEntry>
): List<AlbumEntry> {
    if (matching.isEmpty()) return emptyList()
    val identities = matching.map { it.albumIdentity }.toSet()
    return orderAlbums(albums().values.filter { it.identity in identities })
}

// Reference-only fixtures keep mockup labels independent of the interactive demo library.
internal val genreReferenceTracks = listOf("New Day", "Oh, My", "Pebble", "Queen of me", "Stay with me", "Thistle", "Umbra").mapIndexed { i, title ->
    TrackMenuEntry(title, "Artist", "Album", id = "genre:track:$i", genres = listOf("Alternative Rock"))
}

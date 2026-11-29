package com.example.clocarmus.ui.player

import com.example.clocarmus.library.releaseYear

internal const val UNKNOWN_YEAR = "Unknown year"

internal fun yearKey(value: String?): String = releaseYear(value, null) ?: UNKNOWN_YEAR

internal data class YearEntry(val name: String, val tracks: List<TrackMenuEntry>)

/** Use each track's own release metadata, retaining unavailable files and physical copies. */
internal fun groupYears(tracks: List<TrackMenuEntry>): List<YearEntry> = tracks
    .groupBy { yearKey(it.year) }
    .map { (name, members) -> YearEntry(name, alphabeticalTracks(members)) }
    .sortedByDescending { it.name.toIntOrNull() ?: -1 }

internal fun yearCollection(tracks: List<TrackMenuEntry>, year: String?): List<TrackMenuEntry> =
    alphabeticalTracks(tracks.filter { yearKey(it.year) == yearKey(year) })

package com.example.clocarmus.ui.player

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import org.junit.Assert.*
import org.junit.Test

class TrackTagsTest {
    private fun track(tags: TrackTags? = null, available: Boolean = true) =
        TrackMenuEntry("Title", "Unknown artist", "Unknown album", "Unknown year",
            available = available, trackNumber = 99, tags = tags)

    @Test fun fileTypePrecedesTagsAndMissingTagsNeverUseLibraryFallbacks() {
        val fields = trackInfoContent(track()).fields
        assertEquals(listOf("File type", "File path", "File size", "Artist(s)", "Album", "Year",
            "Total album tracks", "Track number", "Composer"), fields.map { it.first })
        assertTrue(fields.all { it.second == null })
    }

    @Test fun podcastFileInfoShowsEpisodeTagsWithPodcastLabels() {
        val tags = TrackTags(artists = listOf("First", "Second"), releaseDate = "2026-12-01",
            trackNumber = "3/12", composer = "Composer", unreadFields = setOf("Album"))
        val fields = trackInfoContent(track(tags), "episode.mp3", "Shows/episode.mp3", 1_000_000,
            podcasts = true).fields
        assertEquals(listOf("File type" to "MP3", "File path" to "Shows/episode.mp3",
            "File size" to "1.00 MB", "Podcast" to "First, Second", "Show" to "Not read",
            "Year" to "2026", "Episode number" to "3"), fields)
    }

    @Test fun compoundTrackTagSuppliesBothNumbersWithoutInferringATotal() {
        assertEquals("3", TrackTags(trackNumber = "3/12").fields().toMap()["Track number"])
        assertEquals("12", TrackTags(trackNumber = "3/12").fields().toMap()["Total album tracks"])
        assertNull(TrackTags(trackNumber = "3").fields().toMap()["Total album tracks"])
        assertEquals("15", TrackTags(trackNumber = "3/12", totalAlbumTracks = "15").fields().toMap()["Total album tracks"])
    }

    @Test fun artistOrderSpellingAndSeparatorsArePreservedAndDateUsesYear() {
        val fields = TrackTags(artists = listOf("AC/DC", "Simon & Garfunkel", "  Björk  "),
            releaseDate = "2004-06-15").fields().toMap()
        assertEquals("AC/DC, Simon & Garfunkel,   Björk  ", fields["Artist(s)"])
        assertEquals("2004", fields["Year"])
        assertEquals("2004", TrackTags(releaseDate = "2004").fields().toMap()["Year"])
    }

    @Test fun blankValuesAreEmpty() {
        val fields = TrackTags(artists = listOf(" ", "\n"), album = "\t", releaseDate = " ",
            composer = " ").fields().toMap()
        assertNull(fields["Artist(s)"]); assertNull(fields["Album"]); assertNull(fields["Year"])
        assertNull(fields["Composer"])
    }

    @Test fun disconnectedTracksDistinguishCachedEmptyTagsFromNoCache() {
        val cached = trackInfoContent(track(TrackTags(), false))
        assertEquals(9, cached.fields.size)
        assertEquals("File unavailable — showing saved tags", cached.notice)
        val missing = trackInfoContent(track(available = false))
        assertTrue(missing.fields.isEmpty())
        assertEquals("File unavailable — no saved tags available", missing.notice)
        assertEquals(missing, trackInfoContent(null))
    }

    @Test fun fileTypeUsesExtensionAndNormalizesCase() {
        for ((filename, expected) in listOf("song.flac" to "FLAC", "Song.Mp3" to "MP3",
            "Artist - Song.m4a" to "M4A (AAC)", "song.opus" to "OPUS", "song.aac" to "AAC",
            "song.live.wav" to "WAV", "song.ogg" to "OGG")) {
            val fields = trackInfoContent(track(TrackTags()), filename).fields
            assertEquals("File type" to expected, fields.first())
            assertEquals("Artist(s)", fields[3].first)
        }
    }

    @Test fun fileTypeDoesNotGuessFromTitleAndSurvivesDisconnection() {
        assertNull(trackFileType(null))
        assertNull(trackFileType("song"))
        assertNull(trackFileType("song."))
        assertNull(trackFileType(".mp3"))
        assertEquals("File type" to "FLAC", trackInfoContent(track(TrackTags(), false), "song.flac").fields.first())
        assertEquals(listOf("File type" to "OPUS"), trackInfoContent(track(available = false), "song.opus").fields)
        assertTrue(trackInfoContent(null, "song.mp3").fields.isEmpty())
    }

    @Test fun filePathIsPreservedIncludingWhenTagsOrSourceAreUnavailable() {
        val path = "Music/日本語/Album/01 - Song.flac"
        for (entry in listOf(track(TrackTags()), track(TrackTags(), false), track(available = false))) {
            assertEquals(path, trackInfoContent(entry, "01 - Song.flac", path).fields.toMap()["File path"])
        }
        assertNull(trackInfoContent(track(), filePath = "  ").fields.toMap()["File path"])
        assertTrue(trackInfoContent(null, filePath = path).fields.isEmpty())
    }

    @Test fun fileSizeAlwaysUsesDecimalMegabytesBelowFilePath() {
        for ((bytes, expected) in listOf(0L to "0.00 MB", 500L to "0.00 MB",
            1_000_000L to "1.00 MB", 12_345_678L to "12.35 MB",
            2_500_000_000L to "2500.00 MB")) {
            val fields = trackInfoContent(track(), fileSizeBytes = bytes).fields
            assertEquals("File path", fields[1].first)
            assertEquals("File size" to expected, fields[2])
        }
        assertNull(trackInfoContent(track(), fileSizeBytes = -1).fields.toMap()["File size"])
        assertNull(trackInfoContent(track()).fields.toMap()["File size"])
    }

    @Test fun fileSizeSurvivesDisconnectionWithOrWithoutCachedTags() {
        for (entry in listOf(track(TrackTags(), false), track(available = false))) {
            assertEquals("1.25 MB", trackInfoContent(entry, fileSizeBytes = 1_250_000)
                .fields.toMap()["File size"])
        }
        assertTrue(trackInfoContent(null, fileSizeBytes = 1_250_000).fields.isEmpty())
    }

    @Test fun rawSnapshotSurvivesStorageRoundTripWithEveryFieldIntact() {
        val tags = TrackTags(artists = listOf("AC/DC", "Artist"), album = "Album", releaseDate = "2004-06-15",
            totalAlbumTracks = "12", trackNumber = "3/12", composer = "Composer")
        val bytes = ByteArrayOutputStream()
        ObjectOutputStream(bytes).use { it.writeObject(tags) }
        val restored = ObjectInputStream(ByteArrayInputStream(bytes.toByteArray())).use { it.readObject() }
        assertEquals(tags, restored)
    }

    @Test fun savedTagsFromBeforeRemovalStillLoadAndDisplaySupportedFields() {
        val tags = ObjectInputStream(requireNotNull(javaClass.getResourceAsStream("/legacy-track-tags.ser")))
            .use { it.readObject() as TrackTags }

        assertEquals(listOf(
            "Artist(s)" to "AC/DC, Artist",
            "Album" to "Album",
            "Year" to "2004",
            "Total album tracks" to "Not read",
            "Track number" to "3",
            "Composer" to "Composer"
        ), trackInfoContent(track(tags)).fields.drop(3))
    }
}

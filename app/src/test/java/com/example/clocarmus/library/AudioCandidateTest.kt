package com.example.clocarmus.library

import org.junit.Assert.*
import org.junit.Test

class AudioCandidateTest {
    @Test fun providerWithGenericMimeStillDiscoversNativeFormatFamilies() {
        for (extension in listOf("m4a", "aac", "opus", "oga", "spx", "aiff", "wma", "wv", "ape", "mpc", "tta",
            "dsf", "dff", "shn", "mka", "webm", "mod", "s3m", "it", "xm", "m4b", "3g2")) {
            assertTrue(extension, audioCandidate("track.${extension.uppercase(java.util.Locale.ROOT)}", "application/octet-stream"))
        }
    }

    @Test fun audioMimeAllowsContentDetectionWithoutKnownSuffix() {
        assertTrue(audioCandidate("opaque-name", "audio/unknown"))
        assertTrue(audioCandidate("voice.amr", "application/octet-stream"))
        assertTrue(audioCandidate("voice.3gp", "application/octet-stream"))
    }

    @Test fun unrelatedFilesAreNotDiscoveredByGenericMime() {
        assertFalse(audioCandidate("cover.jpg", "image/jpeg"))
        assertFalse(audioCandidate("notes.txt", "application/octet-stream"))
        assertFalse(audioCandidate("opaque-name", "application/octet-stream"))
    }
}

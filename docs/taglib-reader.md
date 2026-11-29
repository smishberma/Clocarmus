# TagLib metadata reader

As of 0.2-beta (15), TagLib 2.3.2 is the default metadata parser. There is no
prototype build flag. Every discovered audio candidate goes through TagLib;
`MediaMetadataRetriever` handles unsupported/rejected files, descriptor failures
and unavailable native libraries. A failure of both readers remains a per-file
scan failure. Cancellation is propagated rather than retried through the fallback.
Native process crashes cannot be recovered by a Kotlin fallback.

## Formats and discovery

TagLib's general `FileRef` resolver detects format content, so ordinary filenames
need not match their container. Tracker modules require a validated suffix hint.
Only fixed ASCII module suffixes cross JNI; document IDs remain opaque.

| Family | Discovered extensions |
| --- | --- |
| MPEG audio / ADTS AAC | mp3, mp2, aac |
| FLAC | flac |
| Ogg Vorbis, Opus, Speex, FLAC | ogg, oga, opus, spx |
| MP4 audio, including AAC and ALAC | m4a, m4r, m4b, m4p, mp4, 3g2, m4v |
| ASF / WMA | wma, asf |
| AIFF / WAV | aif, aiff, afc, aifc, wav |
| Musepack / WavPack / Monkey's Audio / TrueAudio | mpc, wv, ape, tta |
| Tracker modules | mod, module, nst, wow, s3m, it, xm |
| DSD / Shorten | dsf, dff, dsdiff, shn |
| Matroska / WebM audio | mka, mkv, webm |
| Additional platform fallback candidates | amr, 3gp |

Files with any `audio/*` MIME type are also candidates regardless of suffix.
This is support for the formats implemented by TagLib and Android's fallback,
not a promise to parse every codec or encrypted/proprietary variant. Audio-less
video containers are rejected. Metadata import does not add playback decoders;
actual playback still depends on the device's `MediaPlayer` codec support.

## Access, metadata and compatibility

The JNI adapter borrows a read-only SAF descriptor and uses `pread64` bounded to
its `AssetFileDescriptor` slice. It neither changes the descriptor position nor
opens a raw filesystem path, writes tags or takes ownership of the descriptor.
Pipes/non-regular descriptors fall back to Android. Individual metadata blocks
and exported pictures are bounded to 32 MiB. Accurate duration mode is retained;
tracker duration may be zero because TagLib does not estimate it. Ogg FLAC
with an unset STREAMINFO sample count uses the final Ogg granule and sample
rate for duration, avoiding a needless platform reread.

Generic properties supply title, artists, album, album artist, release date,
track/disc numbers, genres and composer; generic picture properties feed the
existing artwork cache. Container-level titles (including Matroska SegmentInfo)
are retained when absent from the generic property map. Unicode passes through
JNI as UTF-16. Missing tags keep
the existing defaults. The four-worker scan window, ordered result application,
batching, cancellation/generation guards and persistence contracts are unchanged.

No database schema, serialized record, preference key, playback checkpoint or
metadata-reader version changes. Existing cached tracks keep their IDs and
memberships and do not need a full reread. New formats become candidates during
normal traversal. The existing limitation for provider-ID-changing moves/renames
still applies; files are not content-hashed during ordinary scans.

New diagnostic reports start with `metadataReader=TagLib` and contain
`nativeReads`, `platformReads` and fallback counts: `native_unavailable`,
`open_failed`, `rejected` and `error`. Rejection includes unsupported/corrupt
content and unsuitable descriptors; it does not prove which codec failed.
`taglibMs` includes native descriptor opening and parsing; `open_audioMs` is the
platform reader's setup. Worker/stage times overlap and are not additive wall
time. Retained reports from earlier versions are preserved as historical text.

## Building and release verification

Use NDK 28.2.13676358 and CMake 3.22.1. Local source archives and checksums are
pinned; builds need no native-source downloads. All TagLib format families are
enabled explicitly. The APK includes armeabi-v7a, arm64-v8a, x86 and x86_64.
API 23, SDK 35, Java 17 and the offline permission policy remain unchanged.

```sh
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest \
  :app:lintDebug :app:verifyDebugCompatibility :app:assembleRelease \
  -PclocarmusBuildRoot=build/taglib-verification --no-build-cache
python3 scripts/verify-taglib-apk.py path/to/signed.apk --version-code 15
```

The APK check inspects manifest/BuildConfig agreement, native reader dispatch,
diagnostic literals and all four native ABIs. Runtime acceptance must exercise
the exact signed APK on API 23 and a newer Android runtime, with a test APK
signed by the same key; a debug-only pass is insufficient.

Synthetic checked-in fixtures cover MP3, FLAC, AAC in MP4 and ADTS, ALAC, Opus,
Vorbis, Ogg FLAC, Speex, WAV, AIFF, WMA, WavPack, TrueAudio, Matroska, WebM and a
MOD module. Tests cover Unicode, metadata, pictures where supported, duration,
unchanged source bytes, bounded descriptors, misleading/missing suffixes, SAF
provider URIs, concurrent reads and AMR fallback. Generate additional fixtures
with `scripts/create-taglib-format-fixtures.py` (ffmpeg, Mutagen, Pillow).
Musepack, Monkey's Audio, DSD, Shorten and other tracker variants are enabled via
upstream resolvers but still need representative real-file/device acceptance.

Build 15 validation: 245 JVM tests pass (one benchmark skipped). All 57 selected
instrumentation tests pass on each of API 23 (Android 6) and API 29 (Android 10)
emulators, running the final signed APK after an in-place upgrade from build 14.
The installed APK SHA-256 matches the release artifact on both emulators.
Debug/release APK builds, lint and offline compatibility checks pass; lint still
reports 63 warnings and no errors. Validation logs are retained locally under
`build/validation/taglib-finalized/`. The signed APK, corresponding source,
checksums and release notes are under `build/releases/0.2-beta-15-2/`.

The physical Android 11 SD-card benchmark and Android 6 ARM/head-unit acceptance
remain user/device checks. Build 14's measured 27.958-second first import of
1,470 MP3/FLAC tracks is historical evidence, not a benchmark of build 15 or
proof of parity with Symphony.

## Source and licensing

The Clocarmus JNI adapter is GPLv3; no Symphony/Metaphony wrapper was copied.
TagLib is used under LGPL 2.1, UTF8-CPP under Boost 1.0, and NDK runtime notices
are bundled offline. Static linking requires corresponding source and rebuild
materials to accompany releases. Preserve the pinned archives, CMake/Gradle
scripts and application sources in the release source package. See
[dependency provenance](../third_party/taglib/README.txt) and the
[historical prototype investigation](taglib-prototype.md).

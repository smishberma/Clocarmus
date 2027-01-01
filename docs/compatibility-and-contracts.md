# Compatibility and library contracts

Implementation started 2026-11-12. This records the current local-library implementation; it is not a declaration that every Phase 1 feasibility check or Phase 3 requirement is complete.

## Stack

Application ID is `com.smishberma.clocarmus`; the Kotlin/resource namespace remains `com.example.clocarmus`. Minimum SDK 23, compile/target SDK 35, Java source/target 17, AGP 9.2.1, Kotlin Compose plugin 2.2.10, Compose BOM 2024.09.03, Activity Compose 1.8.2. No playback or database dependency was added. SQLite, document traversal, metadata extraction and image decoding use Android platform APIs. The existing coroutine dependency supplies IO scheduling and cancellation.

Instrumentation uses the platform JUnit 3 runner and optional platform test compile libraries; the test APK explicitly declares `android.test.runner`. Tests inject the document boundary but use real SQLite in an isolated cache database. A separate test reads a real generated short PCM WAV through `MediaMetadataRetriever`.

## Background preferences

The `player-settings` preferences retain `background` as the applied preset's enum name.
The active type is derived from that preset. `solidBackground` and `gradientBackground`
store the two independently remembered preset names. Loading older preferences preserves
all eight legacy selections and defaults only the unrecorded other type. Invalid or
wrong-type remembered values fall back to that type's Default; the applied selection
remains authoritative. All three keys share the existing off-main-thread committed save
and UI rollback/error path. Reset background activates Solid Default and clears only the
solid memory and blur preference, retaining the gradient memory and other settings. `ALBUM_ART` is an additive
applied selection in the same `background` key; it leaves both preset memories intact.
Customize exposes only “Blur album art”. The additive `blurAlbumArt` boolean defaults
false for new and older preferences, persists across type changes, and uses the same
committed save/rollback path. Background reset clears it; Divider reset preserves it.

Blur uses a background-only copy cropped to the display aspect ratio, with a maximum
256-pixel long edge. Three separable, edge-clamped CPU box passes use a radius of 2.5%
of that edge (rounded to pixels), producing a fixed moderate strength proportional to
the viewport. Canvas sampling and blur run on Dispatchers.Default, work checks cancellation
between rows, and only the current/outgoing processed layers are cached. This works on
API 23 without platform RenderEffect or new dependencies. It precedes the unchanged 70%
black overlay; foreground covers and controls remain sharp. Presentation generations
reject stale work independently of track eligibility. Toggling updates the displayed layers
without changing the pending selection deadline or restarting the fade revision.

Album art uses only the local JPEGs extracted from embedded pictures by `readAudio`;
no folder images, placeholders, or artwork overrides supply the runtime background.
The Activity-level preparation owner survives pane navigation. Track/type changes cancel
pending work, and a generation guard rejects stale completion. Playback publishes a transient
selection revision and elapsed-realtime deadline: only Previous/Next selection changes wait
three seconds, including media commands and asynchronous shuffle boundaries. Automatic
completion (including Repeat All and scheduled entries), browser/Queue selection, explicit
Play continuation after a scheduled stop, restoration, and enabling Album art are eligible
immediately; every eligible change still uses the 500 ms fade.
A new non-transport selection cancels any previous wait, including explicit reselection of the
same occurrence. A Previous command that only restarts the same occurrence, seeking,
pause/resume, and progress leave the deadline unchanged. IO hashing/decoding runs concurrently
with the wait; artwork-path/display-size updates reuse its remaining interval. Enabling the
type ignores any earlier transport deadline. Navigation and player return do not restart it.
A paused Next command releases suspended shuffle preparation while retaining paused intent;
its eventual selection still receives the transport deadline. A single decoded cache entry
and two transition layers bound image retention; decoding is sampled to the display size. Equal artwork
content hashes suppress redundant fades even when different audio files own the covers.
The outgoing layer (including initial black) fades over 500 ms above the prepared cover;
one shared 70% black overlay keeps darkening constant. Missing/unreadable art targets black.
The player, Queues panel, and Manage playlists surface use this background; main-player Track
info and the app drawer preserve that originating pane. Browsers/Settings use the remembered
solid preset. Preparation continues behind navigation, so hidden eligible artwork is ready
on return. Timing, decoded images, and animation state are transient.

For local visual comparison, place a cover at the debug app's
`files/reference-album-art.jpg`, then run
`python3 scripts/compare-main-player.py --screen player-album-art --startup-wait 12 --install`.
The explicit `reference_preview`/`album_art_preview` fixture uses that file for the demo
track only; normal library/playback wiring never reads it. Relaunch without preview extras
afterward.

The background type dropdown renders above both panes inside the Activity window. Opening,
selecting, and dismissing it retain Activity focus and the current system-bar policy. Its
shield covers transport and clock controls; underlying controls are excluded from accessibility
while it is open. Android Back dismisses it before navigating, and shared Back retains its
long-press return action. Keep these properties when changing dropdown presentation; a separate
focusable Android popup can briefly reveal system bars during focus transfer.

## Folder filtering

The first configured storage grant is the main source. Regranting that same URI keeps
its position and filter settings. Replacing the main grant or resetting the library
clears the additive `folderFilter` key in onboarding preferences. Older preferences
default to disabled with the entire root checked. Branch choices are keyed by chains
of opaque folder IDs, so newly found descendants inherit the nearest saved choice.
Draft edits stay in the Filter screen's saved UI state and commit on Back. Filter
opens from Menu page two or from the main player's active Filter indicator. Back
returns to the entry screen.

Enabled filtering projects the main source through those branch choices. The Folders
browser retains ancestor paths to included directories. The editor uses the directory
index from the full main grant, including branches excluded by the separate Settings
exclusion feature. Settings exclusions continue to govern indexing. The projection
uses the same underlying SQLite records and playlist memberships. Playback prunes
excluded occurrences from the current and original queue orders and restores against
the applied filter on process startup. Shuffle collection resolution uses the projected
library for future passes.

## Library ownership

TagLib 2.3.2 is the default metadata reader, using its general format resolver
through read-only bounded SAF descriptors. Rejected/unsupported files, unusable
native descriptors and native load failures fall back to `MediaMetadataRetriever`.
Tracker families use validated extension hints; other families are detected by
content. Audio metadata support does not add platform playback codecs.
Version 0.2-beta (15) removes the experimental build flag and broadens discovery;
serialized records, metadata-reader version, provider identities and playback
checkpoints remain unchanged. Existing cached records are reused.

On API 29 and later, if Android's external-storage provider throws a
`NullPointerException` while opening a selected audio document, the scanner and
player retry that document through Android's equivalent MediaStore URI. This
works around a provider error observed on Waydroid 13 after folder enumeration
succeeded. The retry uses the existing document grant and opens the file
read-only. Source traversal and track identity still use the original SAF URI.
On the affected Waydroid 13 instance, a scan with the existing grant imported
all three test tracks (FLAC, Opus and M4A). TagLib read all three, and the player
advanced through each track's audio.

Three bounded diagnostic reports (first import, latest import, latest scan) are
retained in separate versioned `library-scan-diagnostics` preferences on IO.
Reports survive automatic refreshes and process restarts, include scan IDs and
trigger reasons, and are cleared by library reset with generation guards.
The copy button exports them together; no paths or music tags are stored.
New reports identify `metadataReader=TagLib` and count fallback reasons; stored
reports from earlier builds remain readable. Build 13 once shipped with the
prototype flag incorrectly compiled off. Release checks now inspect the final
APK's manifest, BuildConfig, native dispatch and diagnostic literal, then assert
actual reader counters in that signed APK on API 23 and a newer runtime.
`clocarmusBuildRoot` optionally isolates build outputs from normal IDE builds.
See [current reader contracts and validation](taglib-reader.md) and the
[historical prototype investigation](taglib-prototype.md).

`ClocarmusApplication.library` owns a process-scoped `LocalLibrary`. Its state flow publishes immutable, versioned snapshots. Database access, recursive provider queries, hashing, metadata extraction and artwork decoding run on IO. Startup readiness does not wait for scanning. Normal browsers consume repository snapshots; reference previews keep deterministic fixtures.

Scan progress and playlist edits share the previous snapshot's record index,
visible tracks, track index and folder tree. Directory changes rebuild the tree
and reuse track indexes when the records and excluded IDs stay the same.
Changing the excluded IDs rebuilds the visible tracks and their index while
retaining the full record index. Record changes rebuild both indexes before
publication, including when a track goes offline or reconnects.

`local-library.db` schema 3 stores unique physical locations, stable app IDs, cached records, directory listings and playlist state. The upgrade from schema 1 creates the portable playlist cache and write journal. The upgrade from schema 2 converts one saved playlist at a time inside the upgrade transaction, retaining existing write journals and the original track and local playlist payloads. Record/membership changes share a SQLite transaction. Payloads currently use Java serialization inside the private database: model changes require an explicit schema migration and backwards-compatible decoding. Do not silently rebuild this database when changing its payload classes. Demo playlist names migrate once; sample track memberships and queues are not treated as imported music.

Only selected SAF trees are traversed. Location identity is provider authority plus the opaque document ID; tree-qualified URIs remain the access handles. This deduplicates overlapping grants from the same provider. Providers exposing the same physical file through unrelated authorities/IDs cannot be confidently deduplicated by this rule. Content equality alone never merges physical copies.

For audio files the scanner caches size/last-modified evidence. Providers with absent attributes have metadata reread, without full-file hashing. Same-size edits that preserve a provider's reported timestamp can escape this cache; manual rescan currently follows the same incremental policy. Provider change notifications, storage broadcasts and foreground returns request refresh. Requests are coalesced, with changes arriving during a pass retained for a follow-up. Notifications are provider-dependent, so manual source/all-source refresh remains available.

The scanner uses a bounded window of four concurrent metadata readers on IO. Results are consumed in discovery order by one repository owner; workers never mutate records or playlists. Overlapping grants wait for an outstanding read of the same physical location before reusing it. Completion is published only after all reads are consumed. Cancellation joins workers and retains successfully completed results; reset/configuration generations still reject obsolete writes. Embedded pictures are hashed independently of audio content, decoded/compressed once per distinct picture, and atomically renamed into the artwork cache. Existing artwork paths remain valid.

Scan summaries include elapsed time. The local `ClocarmusScan` log records wall time, metadata read/cache counts, unreliable provider attribute counts, and query/open/date-fallback/artwork/commit/publication durations without paths or tags. Worker durations overlap and must not be added to estimate wall time. These measurements distinguish provider enumeration, metadata extraction and database costs on a particular device.

Scanning uses pass-local indexes for physical locations, stable IDs, directories and relocation fingerprints. Unchanged records skip writes and browser publication; snapshot versions advance only for persisted changes, not merely because a scan finished. Directory persistence updates/deletes only changed rows. Unchanged playlist payloads are retained without serialization. The scan batching revision preserved the existing track, directory and local playlist payload formats.

The first changed track is committed/published immediately. Subsequent changes flush in batches of at most 32 distinct tracks, or at traversal checkpoints after 250 ms since the previous flush, then at completion. Provider/metadata calls can exceed that interval. Each batch atomically saves records and Recently added membership using the latest playlist state, preserving edits made while scanning. Cancellation and orderly repository close flush successfully read records; configuration/reset invalidation discards obsolete batches. Published records are durable. Abrupt process termination can require rereading the unpublished batch. Potential relocations still wait for complete absence evidence. The player uses its existing foreground refresh rather than also requesting another scan from composition.

Scanner regression validation (2026-11-27): all 24 library tests plus 13 related onboarding/playback tests pass on API 23 and API 29 emulators. SQLite audit triggers verify that a 512-track import writes each new record once, an unchanged 513-track rescan performs zero database writes/metadata reads, a single changed file rewrites only its record, and directory changes write only affected rows. Cancellation with a concurrent playlist edit, reset during a pending batch, transaction rollback, loading cursors, and ambiguous copies through overlapping grants are covered alongside existing identity/recovery tests. The synthetic import used 17 transactions on both runtimes. API 23 measured 409 ms for import and 62 ms for unchanged refresh; API 29 measured 1,925 ms and 453 ms respectively. These are single emulator runs with fake provider/metadata responses and real SQLite, not audio extraction or physical USB/SD benchmarks, nor an Android-version comparison. Logs are under `build/validation/scanner-performance/`.

Scanner revision validation (2026-11-28): all 27 library tests and 13 related onboarding/playback tests pass on each of API 23 and API 29 emulators. New coverage exercises bounded read concurrency and cancellation, missing provider timestamps with empty fingerprints, separate identities after moves, and shared/atomic artwork caching. A 1,470-file corpus of short generated MP3/FLAC clips uses real platform metadata extraction and SQLite with injected directory listings/local file URIs. Initial import measured 17,552 ms (API 23) and 17,939 ms (API 29); unchanged refresh measured 155 ms and 820 ms, with zero metadata rereads and no snapshot-version change. These single-run local-file measurements exclude physical SD-card throughput, real SAF provider overhead and large embedded artwork; they do not establish Symphony parity or an Android-version comparison. The Android 11 phone was unavailable for adb testing. Logs are under `build/validation/scanner-performance-2026-11-28/`.

## Portable playlists and export

The scanner discovers M3U and M3U8 documents through every configured storage grant and applies the same folder exclusions as audio discovery. Identity uses the provider authority and document ID, so overlapping grants share a listing and different files can share a display name. A completed scan reconciles the playlist file against tracks discovered in the same pass. A failed read or incomplete traversal keeps the last entries and marks the affected listing unavailable. Completed absence, folder exclusions, source removal and library reset can clear a listing. Removing or resetting a library leaves the playlist documents intact.

Startup publishes the cached track library first, then restores file-backed playlist membership under the same repository lock. Each index stores the file revision, metadata and ordered track IDs. Runs of equal IDs or unresolved entries can share storage. Exact file bytes live in separate 128 KiB SQLite chunks. The scanner stages a changed document under its SHA-256 revision before atomically switching the index. Startup removes unreferenced revisions left by interrupted scans. A cached file is decoded on demand for missing row labels, export, reconciliation or editing. A normal startup scan still checks the provider for external changes.

Playlist reads, parsing and path resolution run outside the library mutex. A lazy path index is shared across edits and scans with the same records and accessible sources. A foreground-only refresh may skip opening an available file whose URI, name, directory, positive modification time and previously verified byte count still match. Providers that keep both size and modification time unchanged can hide a change from this shortcut. Manual, startup, storage and provider-triggered scans read the file and compare its revision. Identical bytes reuse membership only when the path and track inputs still match. Unreliable metadata, unavailable files and interrupted writes require rechecking.

Verified edits apply to the affected occurrences and commit directly. When an edit can change encoding detection, track membership is resolved from the bytes saved to the file. A concurrent traversal keeps those edits and merges unrelated discoveries with the latest local playlists. Exact file notifications during the verified write are covered by its readback. Ambiguous provider notifications, external conflicts and uncertain writes can still request a source refresh. Reset and configuration changes invalidate obsolete scan results.

Parsing uses one decoded string and one integer offset per entry. The playlist detail view builds display rows as needed. Indexing a large playlist and building a playback queue are separate operations. The latter still needs one queue occurrence per playable entry. Selecting a track or using Shuffle all in a file-backed playlist with more than 25,000 playable entries shows a message and keeps the current playback session. The file remains browsable, editable and exportable.

Paths use the displayed directory and file names returned through SAF. The Android external-storage provider exposes volume-relative roots, so Windows drive-letter paths and paths into a second granted folder on the same volume can be matched without using the drive letter. Providers with opaque roots support relative paths inside the grant. Clocarmus leaves inaccessible and ambiguous entries unresolved. UTF-8, BOM-marked UTF-16 and legacy Windows-1252/Latin-1 M3U files are supported, with an 8 MiB per-file read limit. Edits retain existing path text, comments, entry metadata, encoding, and line endings.

In-place changes request a write grant for the library tree when needed. An edit requires a seekable read/write descriptor and confirmed deletion requires provider support. Before an in-place edit, Clocarmus compares the bytes in storage with the scanned version and persists the previous contents in SQLite. It flushes and reads back the edited file before publishing success. A recognized interrupted write retains the prior entries and offers **Restore previous contents** after reconnecting. Recovery checks the current bytes again and requires confirmation. A differing PC version can be imported on the next scan. Generic SAF has no in-place atomic replacement or PC-side locking, so the file can be incomplete until restored. [Android ContentResolver file access](https://developer.android.com/reference/android/content/ContentResolver#openFileDescriptor(android.net.Uri,%20java.lang.String))

File-backed playlists retain duplicate occurrences. Playback skips unavailable entries. An individual selection starts at the tapped occurrence. Shuffle all starts a new Genuine Shuffle pass for the open playlist and returns to the player. File-backed playback retains the membership captured at selection, so subsequent file edits and scans leave the running queue intact. Local custom playlists enforce unique membership. With Repeat All, a local playlist resolves its current membership at the next shuffle pass.

Creating a playlist saves it to the local library. Export is available for custom playlists, Favorites, and file-backed playlists. Android’s create-document picker supplies access to a new file at the chosen writable location, including outside the configured library folders. The UTF-8 M3U8 contains only ordered references, including duplicate occurrences. A file-backed playlist needs a successfully read copy before it can be exported. Export can use that cached copy while the source is disconnected. Clocarmus accepts writable file URIs from the picker, including those supplied by a FileProvider. It calculates paths relative to the export directory when external-storage document IDs, the system Downloads root, or provider-reported paths identify that directory on the same volume. Provider paths only describe the folder layout. Writes use the picker’s URI grant. If the destination directory or volume is unknown, or the track is on another volume, the export uses the track’s path relative to its own library folder. Unresolved portable entries are rebased when their paths are known and otherwise copied as written. The music files and matching folder layout must exist when the playlist is used elsewhere. Scanning an export in a configured folder creates a separate file-backed entry, marked by a file icon. Edits to either copy are independent. [Android create-document picker](https://developer.android.com/training/data-storage/shared/documents-files#create-file)

## Absence, identity and reset

Completed imports survive cancellation. Only a successfully completed traversal of every known covering source can confirm absence. Incomplete directory results, permission loss and disconnection are not deletion evidence. Known unreadable audio keeps cached tags and its identity. Cleanup previews only confirmed-missing entries and rechecks provider absence at confirmation. Source removal/exclusions delete records and memberships only when no retained indexed source covers them; files are never modified.

As agreed on 2026-11-28, normal scans no longer compute full-file SHA-256 fingerprints. Existing tracks retain their IDs, import times and memberships at the same provider authority/document ID. A move or rename changing that identity imports a new record; the old record and its memberships remain unavailable until explicitly cleaned up. No title/size/partial-hash heuristic transfers references. This tradeoff prioritizes fast SD-card scans over automatic relocation matching.

The serialized fingerprint field is retained for backward decoding; new reads store an empty string, which never counts as relocation evidence. Cached legacy fingerprints do not trigger background hashing or a metadata-reader-version upgrade. The reconciliation helper still supports unambiguous, nonempty evidence if supplied, but production metadata reads no longer generate it. Separate physical copies stay separate.

Source configuration changes invalidate outstanding scanner writes. The existing pending-reset journal also resets the database, increments the scan generation, cancels in-flight work and clears directories/memberships before startup restoration. Temporary unavailability pauses shell transport without requesting resume. Confirmed removal of the selected record clears the shell selection.

## Current limits and remaining implementation

This is the first library implementation, not the end of Phase 3. Initial service-backed decoding, audio focus, and actual playback-start history are now connected as described below. The demo timer is restricted to reference fixtures.

Platform metadata currently provides title, artist, album, album artist, release year, disc/track number, duration, genre, composer and embedded artwork. Track info keeps raw fields separate from display fallbacks and shows Artist(s), Album, Year, Total album tracks, Track number and Composer alongside file details. Both readers use a compound track number such as `3/12` for the album total and report “Not read” when that total is unavailable. Existing serialized tag snapshots retain their class version and skip retired fields during deserialization. Broader format-specific/multiple-artist tag extraction remains work. Container creation timestamps are never substituted for release years. Album totals are never inferred from container stream count or library membership.

Track info resolves File path from the opened read-only descriptor via `/proc/self/fd` on IO. It shows the absolute filesystem path when available, otherwise the stored SAF URI (including disconnected sources and pipe-backed providers). Document IDs remain opaque and playback continues using SAF URIs; no additional storage permission or persisted format is introduced.

The implementation materializes library records and browser collections in memory and retains full playlist payloads. Bounded scan batches reduce transaction and snapshot costs, but paging, query/search indexes, artwork garbage collection and large-library benchmarks remain necessary before claiming scale. New/changed files use platform metadata extraction with up to four concurrent readers; no full audio stream is hashed. Providers without reliable timestamps still require metadata reads on refresh. Filesystem/provider calls are cooperatively cancellable between operations; a provider blocked inside a synchronous call may delay cancellation. A source replacement and overlapping-grant configuration change before the alternate source has ever been scanned still needs broader reconciliation validation.

Minimum-API automated tests and sample-file UI checks do not establish modern-Android, removable-drive or physical-head-unit compatibility. The planned 100-track mixed-format acceptance run is still required.

## Official API contracts consulted

- [DocumentsContract](https://developer.android.com/reference/android/provider/DocumentsContract): tree-scoped document URIs, child queries and loading results.
- [MediaMetadataRetriever](https://developer.android.com/reference/android/media/MediaMetadataRetriever): available metadata keys and embedded artwork. `NUM_TRACKS` describes container tracks, not album track totals.
- [SQLiteOpenHelper](https://developer.android.com/reference/android/database/sqlite/SQLiteOpenHelper): lazy database opening and versioned upgrade ownership.
- [Android local tests](https://developer.android.com/training/testing/local-tests): framework APIs in host unit tests are stubs; SQLite/provider behavior needs device tests or a controlled boundary.

## Validation on 2026-11-12

- `:app:assembleDebug`, all 121 host unit tests and `:app:lintDebug` pass; lint reports 0 errors and 44 warnings (including existing dependency/API recommendations and platform-versus-KTX style suggestions).
- Ten instrumentation tests pass on API 23 (`headunit_a6`): real SQLite persistence; unchanged-file metadata caching; unique rename identity and Favorites retention; interrupted scans; cancellation; dirty follow-up passes; overlapping sources; source-scoped exclusion; empty directory retention; cleanup rechecking a returned file; short untagged WAV extraction; release-year versus container-creation-date extraction; and reset invalidation with retained empty custom playlists.
- Gradle's offline connected-test task could not resolve an uncached UTP host plugin. The same built test APK was installed and run successfully with `adb shell am instrument -w com.example.clocarmus.test/android.test.InstrumentationTestRunner`.
- The real Android folder picker granted a nested test source containing FLAC, M4A and Opus copies from the local sample directory. All three imported with real titles, artists, albums and durations; artwork displayed on the player. Process restart retained the library and restored selection paused. A subsequent incremental scan reported three indexed tracks, zero additions/updates/missing records/failures. The scan dialog regression found in this pass was fixed and rechecked on the final APK.
- Local captures, XML dumps, database snapshot, instrumentation output and interaction helper are under `build/visual-comparison/local-library/` (ignored build artifacts). Emulator music fixtures were separate copies and have been removed. The original preferences were restored and checked byte for byte; temporary database fixtures were removed. Original repository music files are untouched.

The 100-track acceptance corpus, modern Android runtime checks, physical USB/SD permission recovery, exhaustive tag parsing and scalability work remain pending.

The synthetic `app/src/androidTest/assets/release-year.m4a` fixture is 100 ms of generated silence with a 1985 release tag and a 2026 container creation timestamp. It catches accidental use of `METADATA_KEY_DATE` as an album release date. It was generated with `ffmpeg -f lavfi -i anullsrc=r=8000:cl=mono -t 0.1 -c:a aac -metadata date=1985 -metadata creation_time=2026-11-12T00:00:00Z release-year.m4a`.


## Real playback and lifecycle — initial implementation

Implementation started 2026-11-12. This is the first real-audio slice of Phase 4; the stage remains in progress.

`ClocarmusApplication.playback` owns one process session. Normal UI transport/queue state delegates to that controller; activity navigation/recreation and returning to the UI do not restore or replace a live session. Reference previews do not initialize playback. Existing real-library demo-session snapshots migrate once when no new checkpoint exists; fixture queues are excluded.

The player and queue rows use the library's track ID index. Each queue snapshot
caches its current occurrence index in memory. Legacy Java-serialized sessions
and playback checkpoints still restore the cursor from its occurrence ID.
Cursor changes that reuse the occurrence list skip the queue replacement scan.

Selecting a track or using Play All prepares the displayed collection and its
queue occurrences on a worker. The playback owner checks the latest library
inputs before replacing the live queue. A newer selection, a transport action,
or a queue edit can cancel preparation. Playback can continue during preparation.

Playback uses the shared track index to skip scan progress and unrelated
playlist updates. Folder collections also watch the folder tree, and playlist
collections watch the active playlist's ordered membership inputs. Track
availability and the active folder filter still affect the live queue.
The Favorites browser sorts by timestamp when its Favorites list changes.
The Playlists overview and Manage playlists popup compose rows near the viewport.
Both use the shared draggable scrollbar. The overview sorts local and file
playlists together on a worker and shares that order with the scrollbar titles.
The player indicator and popup share an in-memory membership index built on a
worker. Track changes and playback history updates reuse it. Edits reuse unchanged
playlists’ lookups, and repeated file entries share one last position per track.
While the index updates, the popup keeps its scroll position and disables toggles
until their occurrence positions are current. Local and file playlists share a
checkbox and name column.
File rows show the path from the selected library folder through the filename,
including when unavailable, and reflect saved membership. Unchecking removes
the last matching occurrence. Earlier copies keep the row checked.

The media-volume slider reads back the applied level immediately. While the
activity is started, the slider coalesces volume, mute, and route notifications
into one refresh per frame. Stopping the activity cancels pending refreshes
and animation.

The non-exported `PlaybackService` hosts a platform `MediaSession` and MediaStyle notification. Explicit playback promotes it to a `mediaPlayback` foreground service before requesting focus. It is not stopped by task removal. Pausing relinquishes foreground status and focus; the paused session can reconnect while its process survives. Process death is not service survival: `START_NOT_STICKY` avoids synthesizing a Play command, and a new controller restores paused. The service and UI use the same controller for transport. No dependency, SDK, application identity, or library-database schema change was needed.

MediaPlayer opens indexed SAF content through a descriptor, with provider opening on IO and asynchronous preparation. Progress comes from the decoder, not the demo clock. Seeks commit through the existing drag UI, keep paused/playing intent, and suppress stale progress while awaiting seek completion. Previous uses the three-second threshold; transport wraps only with Repeat All. Natural completion, a consumed scheduled stop, and paused seek-to-end retain distinct continuation behavior. Repeat and stop scheduling use exact occurrence IDs. Decoder failures traverse later available occurrences once without repeat-driven retry loops. A changed/unavailable active source pauses and never resumes on reconnection. Recently played updates after decoder start, not queue selection, restoration, ordinary pause/resume, or failed preparation.

Focus loss pauses and requires explicit Play. Navigation ducking attenuates the decoder, leaving Android's media-volume setting intact. Focus gain only clears attenuation. Focus callbacks carry a generation guard so late callbacks cannot resume a paused or denied request. `ACTION_AUDIO_BECOMING_NOISY` pauses the same session. Backgrounding and display-off do not imply sleep. The existing Activity window flag keeps the display awake only while its UI is visible.

`files/playback-v1.json` now holds a checksummed version-3 cursor envelope linked to immutable SHA-256-addressed queue structures with independent recovery copies. Legacy inline version-1 and linked version-2 cursors remain readable. Original occurrence order, consumption/replay, semantic collection/search provenance, generated order/history revision, scheduling, stop markers, end state and both preparation continuations restore paused. Position checkpoints write compact cursor/bitmap data rather than serialize the full queue. A validated previous generation provides recovery for damaged committed data; a session with no valid generation restores explained empty paused state. Writes remain serialized/coalesced with retry backoff and one storage warning. Confirmed library reset clears both generations and per-collection history under the reset journal. This is not a sudden-power-loss durability claim.

### Remaining playback work

- Genuine Shuffle now captures browser provenance/search, refreshes collection membership at shuffled Repeat All, tracks consumption independently from deliberate replay, restores original order on shuffle-off, and persists per-collection generated history. Preparation/activation and both ordering directions run on workers; Queue rows are virtualized. Large identical and single-minority duplicate collections have exact linear sampling policies. General mixed-duplicate feasibility has a cancellable but potentially combinatorial fallback, so arbitrary 100k duplicate-heavy performance is not established. See [full contracts and remaining acceptance](genuine-shuffle.md).
- Linked structural/cursor persistence, recovery generations, corruption checks and injected write-failure tests are implemented. Further owning-thread/list-memory optimization and physical storage/power-loss acceptance remain required. The full 100k-library lifecycle benchmark was removed from the agenda at the user’s request on 2026-11-12 and is not a pending acceptance requirement. Component measurements do not establish full app scalability.

- On a qualifying fresh foreground start, the existing autoplay preference can resume the active mode's saved occurrence if its checkpoint recorded audible playback and the startup scan validates availability. Changing the selected occurrence before that check completes cancels eligibility, even for a duplicate of the same track. The attempt is one-shot. A failed attempt, explicit pause, mode switch, consumed Stop after marker or recovered checkpoint restores paused. Ordinary Home activation never requests autoplay. Device-specific sleep/wake integration remains pending.
- Broader call/output overlap, navigation ducking, denied focus, Bluetooth/USB/SD disconnection, display-off/task-dismissal survival, and notification/hardware-control behavior need modern-Android and physical-device acceptance. No OEM sleep signal is assumed.

### Initial playback validation

Debug/test APK builds, all 121 host unit tests, lint (0 errors, 45 warnings), and all 20 API 23 instrumentation tests pass (ten existing library tests plus ten playback tests). The playback suite uses an isolated library/database/session and generated eight-second PCM audio. It checks real decoder progress, pause/seek/resume, uninterrupted queue reorder, no extra Recently played entry on ordinary resume, scheduled-stop continuation, paused end-seek restoration, final completion/restart, Previous/repeat boundary behavior, bounded failure with Repeat One, competing focus with no gain-driven resume, corrupt-snapshot recovery, reset save-generation invalidation, and atomic interrupted-write recovery. The actual service also passed an API 23 startup smoke check: its MediaSession and three-action MediaStyle notification register paused. Full audible service/UI lifecycle acceptance is still pending.

Official contracts consulted:

- [MediaPlayer](https://developer.android.com/reference/android/media/MediaPlayer): asynchronous preparation, decoder seeking/completion and resource ownership.
- [Audio focus](https://developer.android.com/media/optimize/audio-focus): API 26 focus requests and target-35 foreground-service eligibility.
- [Foreground service types](https://developer.android.com/develop/background-work/services/fgs/service-types): mediaPlayback type/permissions and target-35 boot restrictions.
- [Notification permission exemptions](https://developer.android.com/develop/ui/compose/notifications/notification-permission): media-session notifications are exempt; the targeted lint suppression applies only to this MediaStyle notification.


## Release-year display update (2026-11-12)

Track years prefer a nonempty `year` value and fall back to `date`; full dates such as `2004-06-15` display as `2004`. Android exposes MP4/M4A release-date metadata through its YEAR key; its separate DATE key represents container creation and is not used as a release-year fallback for those containers. Raw release-date text remains available to Track info. The main player omits the year label when no year can be read, including the empty player; other browser fallback labels remain unchanged.

Metadata reader version 2 refreshes existing cached records during scanning while retaining track identities, import timestamps and playlist memberships. Interrupted or unavailable-source refreshes remain pending until a later scan. The serialized record/database schema is unchanged.

Validation: debug and instrumented-test APK builds, all 125 host tests, all 12 library instrumentation tests on API 23, and lint pass. Generated silent FLAC/M4A fixtures cover a full `date` value and a creation timestamp without release tags; the existing release-year fixture continues to verify release-date precedence over creation time.

### ID3 date fallback (2026-11-27)

When Android supplies no usable year/date, the reader now checks a leading ID3v2.3/v2.4 tag through the document's read-only stream. It prefers recording time (`TDRC`, or legacy `TYER`) and then release time (`TDRL`), regardless of frame order. This follows the agreed recording-date preference; existing usable Android values retain precedence. The selected raw date is saved in `TrackTags.releaseDate`, and both the main player and Track info display its year. Encoding/tagging timestamps are not release dates, and MP4 container-creation dates remain excluded.

The fallback supports the four ID3 text encodings, version-specific sizes and extended headers, unsynchronisation, grouping and data-length prefixes. Reads/allocations are capped at a 16 MiB tag body and 1 KiB date frame, with cancellation checks. Unsupported versions, compressed/encrypted frames, oversized tags and unusable/truncated values supply no fallback; ID3v1 and non-leading tags are outside this fallback's scope. It does not rewrite music files or change the persisted record schema. Format references: [ID3v2.4 structure](https://id3.org/id3v2.4.0-structure), [ID3v2.3 structure](https://id3.org/id3v2.3.0), and [date frame semantics](https://id3.org/id3v2.4.0-frames).

Metadata reader version 3 uses the existing refresh mechanism to reread cached records even when size/mtime are unchanged. Track IDs, import timestamps and playlist membership survive. Unavailable or cancelled refreshes remain pending across restart; playback and queue order are not restarted by the refresh.

Regression fixtures are generated silent MP3s, reproducible with `python3 scripts/create-id3-date-fixtures.py` (requires ffmpeg with libmp3lame). They cover the reported `TDRC=2007` / `TDRL=2007-08-21` pair, conflicting years, release-only tags, and encoding/tagging timestamps without a date. Parser tests additionally cover encodings, frame boundaries, malformed/oversized data and cancellation. Library tests verify persistence refresh and source recovery.

Validation: debug/test APK builds, compatibility verification and lint pass (0 errors, 61 warnings); 232 JVM tests pass, with the opt-in shuffle scalability measurement skipped. All 17 library instrumentation tests pass on API 23 (`headunit_a6`) and API 29 (`headunit_a10`). The first API 29 run exposed a pre-existing permission-recovery test race between cached readiness and startup scan completion; its wait now requires scan completion, and both suites pass after that correction. The actual “09 - Keep It All Inside.mp3” in the API 29 library shows 2007 in both main player and Track info after refresh. Its SHA-256 is unchanged; all 20 existing track identities/locations and serialized playlist state are preserved. These are emulator observations, not physical head-unit validation.


## Track info file type (2026-11-12)

Track info displays File type above Artist(s), using the cached provider filename's extension in uppercase (for example FLAC, MP3, OPUS, WAV, OGG, and M4A (AAC)). It follows the fixed Track info target and remains available for disconnected sources. Existing imports need no rescan or database migration. Missing extensions use the panel's existing Empty value.

### Genuine Shuffle validation

Core collection/consumption/history integration passes all 165 host tests and all 35
playback instrumentation tests on both API 23 and API 31. The 12 library
instrumentation regressions also pass on API 31. Debug/test APK builds and
lint pass (0 errors, 48 warnings). Coverage includes scoped membership refresh,
empty/deleted playlists, manual duplicate counts, paused restoration of consumption
and pending ordering, Repeat One/stop precedence, per-collection checksums/revisions,
legacy migration, linked-generation recovery and injected write-failure retry.
Historical 100k component measurements, the removal of the full 100k-track benchmark
from the agenda, and the remaining mixed-duplicate/physical acceptance gaps are recorded in [Genuine Shuffle](genuine-shuffle.md). Queue UI checks
cover lazy rows, current-occurrence drag and scrolling to the final entry.

Simulated removable-storage validation (2026-11-12): API 31 passes all 14 library
instrumentation tests plus three new playback checks for provider disconnection,
access loss, paused checkpoint restoration, reconnection without autoplay and finite
Next traversal. Five of those checks are new. Failures are injected at the document
access boundary; physical USB/SD events, actual URI-grant revocation and OEM detection
remain unvalidated. See [Genuine Shuffle](genuine-shuffle.md).


## Post-onboarding initial selection (2026-11-24)

Successful, non-skipped setup with selected folders arms one process-owned initial
selection. Onboarding now waits on the scan step until a pass settles; success enters
the player immediately, while errors/cancellation offer Rescan and Continue. Continue
passes the available durable records from that result directly to initial selection,
so a prior attempt cannot supply an older partial snapshot. Cached database readiness and incremental scan records do not count as a
finished scan. A terminal scan for the setup folders/exclusions supplies the full
available-track snapshot, sorted by title using the existing case-insensitive
browser ordering. The first occurrence is selected at 0:00 with Shuffle off and
playback paused. This does not open the decoder or update Recently played, and the
autoplay preference does not change it.

Restoration finishes first; any saved session (including a saved empty queue),
recovery failure, existing queue, or playback/queue command takes precedence.
Even clearing an already-empty queue or pressing Play with no selection cancels
pending initialization. Configuration changes and reset invalidate the handoff.
Repeated setup callbacks do not rebuild the queue. Skipped/no-folder setup and a
finished scan with no available tracks consume the opportunity; subsequent
imports never initialize it. The handoff is process-only: after process loss,
normal paused checkpoint restoration applies rather than arming a new selection.
The optional onboarding preference `initialSelectionSkipped` defaults to false for
older installs and preserves an accepted skip across interruption of the loading
step. Playback checkpoint formats are unchanged.


Validation: debug and instrumentation APK builds, all 206 host tests,
`verifyDebugCompatibility`, and lint pass. All 48 playback tests (including ten
new onboarding regressions) pass on API 23 and API 31. All 14 library tests pass
on API 23; API 31's existing cleanup-return test initially observed MISSING after
refresh, then passed in isolation and in a complete 14-test rerun. No production
cleanup behavior or test timing was changed. These are emulator observations;
physical head-unit/provider acceptance remains unverified.

## Divider preferences and animation

`dividerType` stores NONE/STATIC/ANIMATED, while `staticDivider` independently remembers
DEFAULT (Line), DOTTED, SQUIGGLY or BEAM. The existing `divider` key is still written
with the applied style. When the new keys are absent, legacy HIDDEN means None and
legacy DEFAULT means Static > Line; the other static values retain their appearance.
Fresh preferences select None and remember Line. Reset only activates None and retains
both preset memories. `animatedDivider` independently remembers EQUALIZER (Vertical
visualizer), COLOR_LINE (Color line), or WAVE (Wave); absent/invalid values default to Vertical
visualizer, preserving the previous single-animation selection. Writes use the existing background persistence and rollback owner.

The shared shell owns each animation's in-memory frame across screen changes.
Vertical visualizer uses the supplied 24 fps, 52-frame Lottie; Color line uses
`Color-Line.json` (400 × 4, approximately 29.97 fps, 60 frames), preserving its
source colors. Wave uses the supplied 3490 × 1000 composition at 30 fps in its original colors. All three loop at speed 1 while a track is selected, playback is playing,
and the Activity is resumed. Pause/stop, backgrounding, and switching away suspend it;
no selected track displays frame zero (Color line starts with zero-width shapes).
Returning never starts audio. Each asset rotates 90 degrees clockwise and scales proportionally within the full height of the
2000 × 1236 reference canvas (including the source’s end padding), independently of pane placement or RHD. It performs no
audio analysis and adds no permissions or dependencies. Physical head-unit validation
remains separate from emulator UI checks.

## Onboarding scan presentation (2026-11-28)

The persisted `Loading` step remains compatible with existing preferences and now
hosts the scan panel. Process-owned pass IDs bind it to the serialized LocalLibrary
scanner; Activity recreation observes the same attempt, while a fresh process
restarts the unfinished step through the normal cached scanner. No database or
playback checkpoint format changes are required. Cancel requests do not settle the
UI until pending metadata readers and durable writes have finished. Successful
imports survive cancellation and retries. Ordinary startup and Settings refresh
remain nonblocking.

Errors, incomplete scans and explicit cancellation retain the result panel, freeze
the bottom Lottie, and expose scrollable failure details, Rescan and Continue.
Only settled results have a ten-second inactivity return, using the shared browsing
timer with a shorter interval. Touches restart it, holds suspend it, backgrounding
suspends it, and foreground return starts a full interval. Rescan disarms it before
requesting work. Completion-save failures show a retryable dialog and suspend the
timer. Confirmed skip or empty-folder setup bypasses scanning. The completion
preference is saved on IO only at the final handoff, and playback remains paused.

Validation: debug/instrumentation builds, lint (zero errors, 61 warnings), and
compatibility verification pass. Host tests: 239 passed, one skipped. All 41
library/onboarding playback checks pass on API 23 and API 29; three final UI/handoff
checks also pass on both. Coverage includes active scans exceeding ten seconds,
settled cancellation, retained imports, retry and paused partial-library selection.
The shared ten-second timer has host coverage for holds, background return and retry
invalidation. Both references were compared on API 23. Logs are under
`build/validation/onboarding-scan-2026-11-28/`; physical head-unit/provider and
process-kill/power-loss acceptance remain pending.

### Menu pages and Years collections

Menu places Years at the bottom right of page one and Folders at the top left of
page two. Horizontal paging is bounded and only the category area moves. Dots
select either page, while Settings and shared controls stay fixed. Opening Menu
from the player resets to page one. Returning from a destination retains its
originating page.

Years groups each track's own release year through the existing release-year parser,
including full date values. Numeric years sort newest first, followed by Unknown
year. Counts include unavailable tracks and distinct physical copies under the
same rules as the other library browsers. Year tracks sort by title then stable ID.
The shared browser retains list selection, query and scroll per destination/year;
search matches year labels or titles within the selected year. Browsing alone does
not arm the selection-triggered inactivity return. Track Options, availability,
search dismissal and long-press Back use the existing shared implementations.

Playback uses the existing collection path with kind `year` and an optional `year`
field in the version-2 playback structure. Decoding older structures defaults the
missing field to null; existing collection keys are unchanged. Year collection keys
include the year and search query so Genuine Shuffle history stays scoped to those
members. Restoration remains paused and refresh resolves only matching track years.


### Podcast Mode

Podcast Mode uses one persisted read-only SAF tree and its own SQLite index,
local playlists, versioned playback checkpoints and per-file listening history.
The active tree is scanned recursively on startup, entry, provider changes,
storage changes and manual rescan. Inactive directory records keep stable file
identities, so restoring an earlier tree also restores its playlist memberships,
progress and timestamps. Failed scans retain cached data and pause an unavailable
selection. Reconnection requires explicit playback.

Music discovery excludes the podcast subtree by SAF document identity. Android's
ExternalStorageProvider also exposes a volume-relative hierarchy. For other
providers, cached tree observations and recorded ancestor IDs establish overlap
without interpreting opaque IDs as filesystem paths. Previously indexed podcast
files are hidden from music results and removed from music playback collections
while the exclusion is active. The app leaves files on disk intact.

Music startup uses cached podcast coverage. A notification with the same tree
and observed locations leaves the current music scan and playlist resolver intact.
Changing either invalidates the resolver and requests a music refresh. Unchanged
foreground scans can reuse verified portable playlists even with overlapping trees.

The active controller owns the shared service and MediaSession. A mode switch
pauses and checkpoints the outgoing controller. Podcast media skip commands seek
by −10 or +30 seconds. Browser selection captures its displayed order before
the playback status changes, and the shared queue owns subsequent scheduling
and occurrence edits. Bookmarks are whole-second offsets stored by stable
episode ID. Timestamp jumps preserve transport state. An explicit seek on a
finished episode sets the next replay position, including after a triggered
Stop after. The episode stays Finished until audio starts. The optional
`seekAfterFinish` cursor flag defaults to false for older checkpoints. Without
an explicit seek, ordinary replay still starts at zero.

# TagLib scanner prototype

Historical record for builds 12–14. Build 15 removes the opt-in flag and uses
TagLib for all supported families by default. See [current reader documentation](taglib-reader.md).

The prototype tests whether a direct native metadata reader can close the gap
between Clocarmus's measured 65-second initial scan and Symphony's under-25-second
scan of the same 1,470-track, 22.9 GB MP3/FLAC SD-card library on Android 11.
The phone is tested by the user; emulator measurements do not establish parity.

## Scope and activation

Normal builds retain the platform metadata reader. Build with
`-PtaglibPrototype=true` to try TagLib first for MP3 and FLAC. Other extensions,
non-regular/pipe descriptors, rejected files and native load failures use the
existing `MediaMetadataRetriever` path. Native crashes cannot be caught by this
fallback; this remains a prototype until representative physical testing passes.

The first prototype is version code 12, version name `0.2-beta-taglib`.
No metadata-reader version bump forces old tracks to be read again. Existing
serialized models, IDs, memberships and import times stay compatible. The
accepted provider-ID-changing move/rename limitation still applies. Comparing
initial imports requires a fresh test library import; a routine unchanged
rescan can legitimately perform zero TagLib reads.

Only the metadata reader is changed for the comparison. The four-read queue,
batching and discovery-order application remain as in the previous scanner.

## Native access and metadata

The GPLv3 Clocarmus JNI adapter is newly written; no Symphony/Metaphony source is
incorporated. Kotlin retains ownership of a descriptor opened in read-only mode.
A TagLib `IOStream` uses `pread64` inside the asset's start/length region; reads
leave the descriptor's offset unchanged and never invoke write/save APIs. Streams
must be regular, seekable files. Opaque SAF document IDs remain identities and
access still uses the selected document URI, without raw-path conversion.

The adapter reads title, multiple artists, album/album artist, recording/release
date, disc/track number, genres, composer, duration and the first embedded picture.
Recording DATE takes precedence over RELEASEDATE, preserving the ID3 date rules.
Unicode crosses JNI as UTF-16. ID3v2.3 slash-delimited values remain literal; names
like AC/DC are not split. Unsupported Track info fields remain marked Not read.
Artwork goes through the existing shared atomic cache. TagLib uses Accurate audio
properties so this experiment does not deliberately trade duration accuracy for
speed. A short header check rejects mislabeled files and leaves leading junk to the
platform fallback; malformed tagged files may still require expensive parsing. No whole-file fingerprint is computed.

Cancellation is checked before and after synchronous native work and artwork
processing; native parsing itself is not interruptible. The scanner joins its
workers before closing/resetting, with existing generation checks rejecting stale
results. Native blocks exceeding 32 MiB are rejected and passed to the platform
reader; this is not a comprehensive native memory/resource limit.

## Build and licensing

Pinned versions are in `gradle/libs.versions.toml`: TagLib 2.3.2, its UTF8-CPP
submodule commit, NDK r28c and CMake 3.22.1. Unmodified source archives under
`third_party/taglib/` are checksum-verified and extracted under the native build
directory; no native-source download occurs during a build.

Install the pinned SDK components once:

```sh
sdkmanager 'ndk;28.2.13676358' 'cmake;3.22.1'
JAVA_HOME=/opt/android-studio/jbr ./gradlew :app:assembleDebug :app:assembleDebugAndroidTest -PtaglibPrototype=true --max-workers=2
```

The project still targets API 23 minimum, SDK 35 and Java 17. Native compilation
uses API 23 for arm64-v8a, armeabi-v7a, x86 and x86_64, with the NDK C++ runtime
linked statically. No java.time dependency, new AAR, or network permission is
introduced. Standard builds currently also compile/package the native component,
but invoke it only with the prototype flag enabled.

TagLib's selected license is LGPL 2.1; its alternative is MPL **1.1**, not MPL 2.0.
UTF8-CPP uses Boost Software License 1.0. Original sources, copyright/license
notices and versions are preserved in the checked-in archives. The APK's bundled
open-source notices include LGPL and Boost text, with full NDK runtime notices in
`assets/about/native/android-ndk-NOTICE.txt`. Prototype APK releases include the
corresponding application/native source and build scripts so recipients can
rebuild with modified TagLib; source availability must accompany redistribution.
The source archive excludes signing secrets, local machine configuration and
personal music. Recipients use their own key to sign rebuilt APKs.

## Phone test and diagnostics

After a scan finishes, open Settings > Library > Manage > View scan status and use
**Copy scan diagnostics**. Build 13 retains the first pass that added tracks,
the most recent pass that added tracks, and the latest completed scan separately.
The export labels initial/latest-import/latest-scan reports and includes each
captured build, a globally unique scan ID, process-local pass ID, UTC start time,
coalesced trigger reasons, record/change/failure counts and reader timings.
Automatic cached refreshes cannot replace retained import reports. Reports survive
app/process restarts through the private `library-scan-diagnostics` preferences,
with the versioned `reports_v1` JSON key. Only these three bounded slots are stored;
file names, source URIs and tags are excluded. Import passes that were cancelled
or incomplete are retained with those explicit flags; the first import slot is
not a claim that all tracks were imported in that pass. Library reset clears the
slots, and obsolete scan generations cannot restore them. Persistence runs on IO;
a diagnostic save failure is logged without failing the music scan.

Build 12's overwritten reports cannot be recovered retroactively. Installing
build 13 preserves music/settings but starts with no retained import report until
a scan adds tracks. Existing cached tracks remain cached; no forced library
rebuild or metadata refresh is introduced. Initial-import comparison still needs
a new import on the disposable test setup. A foreground return, storage event,
provider event, configuration change, startup, manual refresh or onboarding request
is identified by trigger; requests coalesced into one pass list their reasons.

Worker durations overlap; TagLib's parsing stage includes native picture
extraction, while artworkMs measures the subsequent shared image cache work.
Durations are not additive wall time. A result with zero nativeReads and all
cached tracks measures reuse, not native reader throughput.

## Validation

Tests cover real JNI loading, MP3/FLAC and ID3v2.3 metadata, Unicode, dates, duration, artwork,
content-resolver/SAF document URIs through a test-only provider, bounded asset
offsets, descriptor ownership, pipe/format fallback, corrupt input, concurrent reads and descriptor cleanup.
The 1,470-file integration test includes real metadata and SQLite but uses short
clips and injected directory listings; separate paired reader measurements use
3.2-second files and shared artwork. Physical ARM/SD-card testing remains required.

Validation on 2026-11-28:

- All 37 native/library/file-path tests and 14 related onboarding/playback tests
  pass on each of API 23 and API 29 x86_64 emulators.
  The separate Java test provider exercises actual content-resolver calls with
  tree/document URIs, not the system folder picker or an SD-card provider.
- 239 JVM tests pass; one opt-in shuffle benchmark is skipped. Debug/release APK and
  Android test APK assembly, lint (0 errors, 61 warnings) and the offline/API
  compatibility check pass.
- The Copy scan diagnostics button was exercised in the API 23 scan-status
  dialog; its confirmation and layout were inspected. The existing Settings
  folder visual comparison was run and the app relaunched without preview extras.

| Emulator | 1,470-file initial import | Unchanged refresh | Platform: 200 reads per round | TagLib: 200 reads per round |
| --- | ---: | ---: | ---: | ---: |
| API 23 | 2.434 s | 0.080 s | 3.376 / 2.223 s | 0.287 / 0.254 s |
| API 29 | 4.637 s | 0.180 s | 3.473 / 2.264 s | 0.888 / 0.869 s |

Each paired reader benchmark uses the same two local 3.2-second MP3/FLAC files
with embedded art, four readers, and platform/native/native/platform round order.
The import test uses 1,470 distinct short generated files with real SQLite and
injected directory listings. These are single emulator runs made while native
compilation was active on the host; timings vary with host load and cache state.
They show a promising reader improvement but are not an Android-version
comparison, physical SD-card estimate, or proof of Symphony parity. Rescans
performed no metadata reads and left the snapshot version unchanged. Logs and
visual captures are under `build/validation/taglib-prototype/`.

Remaining checks are physical ARM/head-unit execution, the user's Android 11
SD-card initial import and unchanged refresh, large/mixed embedded art, and
broader malformed/variable-bitrate file coverage. Native parsing is synchronous
and cannot recover from a native process crash through the Kotlin fallback.
The source and benchmark are intended to make a reader decision reviewable
before enabling it for ordinary builds.


The signed test APK, checksum, corresponding source archive and release notes are
under `build/releases/0.2-beta-taglib/`. The release certificate matches the
previous 0.2-beta build. API 23 native notes were verified for all four ABIs;
64-bit ELF segments support 16 KiB page alignment, and all native C++ runtimes
are linked statically. APK signature, ZIP alignment and release manifest checks
are recorded with the release artifacts.

### Diagnostic retention follow-up (build 13)

The user reports approximately 30 seconds for a fresh 1,470-track import on the
Android 11 SD-card setup, compared with approximately 65 seconds before TagLib.
The copied build-12 report described a subsequent cached pass (0 reads, 1,470
cached, 3.438 seconds), so it cannot establish the initial pass's native counters
or stage timings. Build 13 retains future import reports to resolve this ambiguity.

Build 13 verification on 2026-11-28:

- 242 JVM tests pass; one opt-in benchmark is skipped.
- All 39 library/native/path tests and 14 related playback tests pass on each of
  API 23 and API 29 x86_64 emulators. New checks cover persisted import reports
  through cached refreshes and repository restarts, later imports, coalesced
  follow-up triggers, cancelled partial imports and reset generation guards.
- Debug, release and Android test APK assembly, compatibility verification and
  lint pass (0 errors, 63 warnings). Two new lint suggestions concern the explicit
  preference `commit`/edit API; synchronous commit intentionally runs on IO to
  preserve report durability and expose save failure.
- The API 23 Scan status dialog's Copy scan diagnostics confirmation was exercised
  and visually inspected. The Settings folder comparison was rerun; the app was
  relaunched without preview extras. Logs/screenshots are in
  `build/validation/scan-diagnostic-retention/`.

The build-13 signed APK, SHA-256 checksums, corresponding source archive and release
notes are in `build/releases/0.2-beta-taglib-diagnostics/`. Signing verification
confirms the same release certificate as build 12, v1/v2/v3 signatures, 16 KiB ZIP
alignment, API 23/35 manifest levels, four native ABIs and no network permissions.
Physical Android 11/ARM validation of retained reports remains with the user;
these emulator checks do not establish SD-card scan throughput.

### Packaged reader correction (build 14, 2026-11-29)

The user's build-13 report showed `taglibPrototype=false`. Inspection of the exact
signed release confirmed `BuildConfig.TAGLIB_PROTOTYPE=false`, a platform-only
compiled `readAudio`, and a false diagnostic literal, despite the manifest's
`0.2-beta-taglib` name. The earlier signature/manifest/native-library checks and
conditional reader tests did not detect this inconsistent build. Build 13 must
not be used as a TagLib-enabled benchmark; its diagnostic-retention feature remains
useful. The same packaged-code inspection passes the original build-12 APK.

Build 14 retains the scan algorithm, four-reader limit, saved library and report
formats. It isolates generated output from normal IDE builds using an optional
`clocarmusBuildRoot` project property. A build-directory collision or stale generated
output is a possible cause of the mismatch, not a proven reconstruction of the
original build. Final artifact checks, rather than that hypothesis, determine
release acceptance.

Example isolated verification build (choose an unused output root):

```sh
JAVA_HOME=/opt/android-studio/jbr ./gradlew :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest :app:lintDebug :app:verifyDebugCompatibility :app:assembleRelease -PtaglibPrototype=true -PclocarmusBuildRoot=build/taglib-build14 --no-build-cache --max-workers=2
```

Outputs are under `build/taglib-build14/app/`, including the unsigned release at
`outputs/apk/release/app-release-unsigned.apk`. Sign and align with the existing
release key, then check the final APK (set `ANDROID_HOME`, or supply `--build-tools`):

```sh
python3 scripts/verify-taglib-apk.py path/to/signed.apk --version-code 14
```

The checker compares the manifest, packaged BuildConfig, compiled diagnostic flag
and actual compiled native-reader call, as well as native ABIs, API levels, ZIP
integrity and network permissions. It rejects build 13 and passes build 12; native
libraries being present is insufficient evidence of enabled dispatch. Signature
and ZIP alignment checks remain separate release gates.

`TagLibReaderTest#testInstalledReaderMatchesApkIdentity` derives expected reader
selection from the installed manifest, checks reflected and inlined flags, reads
real MP3/FLAC fixtures through production `readAudio`, and asserts native/platform
counters and the diagnostic flag. For release acceptance, sign the instrumentation
APK with the release key too, and run against the exact signed application APK on
API 23 and a newer runtime. The original tests inferred expected selection from
BuildConfig alone and could accept a mislabeled platform-only build.

Installing build 14 over build 13 preserves cached tracks and retained reports.
It does not force old tracks through either metadata reader. Old report slots keep
their captured build/flag; a new unchanged scan should show `taglibPrototype=true`
with `reads=0 cached=1470` on the user's setup. A fresh import on the disposable
phone setup is still needed to measure full initial native-reader throughput.

Build-14 verification results:

- The exact signed release passes the packaged-code validator, v1/v2/v3 signature
  checks and 16 KiB ZIP alignment. Its certificate matches build 13.
- On each of API 23 and API 29 x86_64 emulators, the new identity test correctly
  rejects signed build 13, then passes after upgrading to signed build 14. Real
  MP3/FLAC reads report `taglibPrototype=true nativeReads=2 platformReads=0`.
- All 40 library/native/path checks and 14 related playback checks pass on each
  runtime against that signed APK. Pulling each installed APK back to the host
  confirms its SHA-256 matches the distributed file. Emulators used disposable
  read-only overlays; these are not physical ARM/SD-card observations.
- Release and instrumentation APK assembly, 242 JVM tests (one optional benchmark
  skipped), compatibility verification and lint pass (0 errors, 63 warnings).
- Two initial API-29 UI assertions were blocked by Android's first-fullscreen
  tutorial. Failure diagnostics identified its `Viewing full screen` / `GOT IT`
  semantics while screenshots showed the app underneath. After confirming that
  system tutorial in the temporary emulator, both targeted tests and the complete
  suite pass. The test helper now connects automation before view creation and
  includes visible semantics in failure reports; app UI behavior was not changed.

Artifacts, including corresponding source and release notes, are under
`build/releases/0.2-beta-taglib-14/`. Detailed build, test and regression logs are
under `build/validation/taglib-build14/`. Physical phone verification and a new
fresh-import timing remain pending with the user.

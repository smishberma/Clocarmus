# Clocarmus performance baseline

Measured on **2026-11-30** from commit `7e34fb2692b7a23f27127a42716c780125621356` (1.0.5, version code 17). The checked-in Gradle wrapper built the debug APK with `./gradlew :app:assembleDebug :app:assembleDebugAndroidTest`. The run used the regular app entry points, the normal SAF and SQLite paths, and real decoder playback inside the guest. APK SHA-256 was `79646ac99772445fc7de4f59b0de83ef83675a4ea461637b9c67df622b80de64`.

**Hardware coverage.** Results below are measurements on an Android **6.0, API 23** emulator. No physical device was connected, so the Android **6.0.1, API 23** head unit has no measured results. There are no estimated hardware values or hardware pass/fail thresholds in this baseline.

## Test conditions

| Item | Configuration |
|---|---|
| Guest | Fresh AVD copied from the `headunit_a6` configuration, 2 online x86_64 virtual cores, 1,024 MiB configured RAM, 1,019,908 KiB reported by `/proc/meminfo` |
| System image | `system-images;android-23;default;x86_64` revision 10, fingerprint `Android/sdk_phone_x86_64/generic_x86_64:6.0/MASTER/4174734:userdebug/test-keys` |
| Display and rendering | 1280×720 at 160 dpi, 60 Hz, landscape, screen on, headless SwiftShader software renderer, default system animation scales |
| Host | Linux 7.0.0-44-generic x86_64, Intel Core i5-8365U (4 cores, 8 threads), 15,611 MiB RAM, NVMe-backed ext4 workspace, KVM |
| Tools | Android Emulator 37.2.12.0 (16428233), ADB 37.0.1 (15733141), OpenJDK 25.0.5.1 for Gradle, Python 3, FFmpeg 8.0.1, Mutagen 1.47.0 |
| App | Fresh debug install, default settings, no preview extras, launcher mode left off, no debugger or app profiler attached |
| Music source | Android's primary shared storage via the system SAF folder picker, `Music/ClocarmusBaseline`, with 514 tagged tracks across 17 subdirectories, 257 MP3 and 257 FLAC, 29,539,819 bytes, no embedded artwork or exclusions |

## Measured results on the API 23 emulator

### CPU, RAM and background behavior

Medians with observed minimum–maximum in parentheses. Each row contains three 20-second CPU windows and one PSS snapshot per window. CPU is expressed as a percentage of one guest core. `mediaserver` is a shared system process and its footprint is reported separately from the app.

| Scenario | App CPU (%) | Media CPU (%) | App PSS (MiB) | Media PSS (MiB) |
|---|---:|---:|---:|---:|
| Home with app force-stopped | Process absent | 0.00 (0.00–0.00) | Process absent | 6.55 (6.55–6.55) |
| Player paused before playback | 0.70 (0.70–0.75) | 0.00 (0.00–0.00) | 60.15 (60.11–62.70) | 6.78 (6.78–6.78) |
| Player playing MP3 | 13.14 (12.54–13.79) | 5.60 (5.25–6.54) | 67.86 (65.83–68.77) | 8.78 (8.77–8.78) |
| Home with MP3 playing | 10.19 (9.79–10.39) | 7.54 (7.45–7.74) | 64.50 (64.41–64.76) | 8.99 (8.99–9.06) |
| Player playing FLAC | 12.34 (12.19–14.98) | 2.70 (2.60–3.35) | 68.56 (68.15–69.87) | 10.49 (10.45–10.54) |
| Home after pausing FLAC | 0.85 (0.80–0.90) | 0.15 (0.10–0.15) | 60.19 (60.13–60.75) | 10.33 (10.33–10.33) |

App CPU during MP3 playback fell from 13.14% with the player visible to 10.19% behind Home in the same session. The background MP3 kept the playback service in foreground-service state. After pausing the FLAC, Home held the paused session and the service left foreground-service state. The guest mixer went into standby with zero active tracks. The app remained resident in the paused background windows.

### Playback efficiency and continuity

CPU and PSS costs for decoding and playback are represented by the playing rows above. They include the rest of each process's work. AudioFlinger snapshots confirmed a single active 44.1 kHz stereo music stream and an advancing mixer output counter in all three playing states.

| Playing scenario | Media session position (seconds) | Mixer frames written (delta) | Active track underrun frames, before → after |
|---|---:|---:|---:|
| MP3 foreground | 6.195 → 66.796 | 2,679,033 | 0 → 0 |
| MP3 behind Home | 76.881 → 137.437 | 2,682,999 | 0 → 0 |
| FLAC foreground | 5.014 → 65.581 | 2,681,016 | 0 → 0 |

### Startup

The cold launches created a new process each time. The returns reused the same process and Android reported that it brought the existing task to the front.

| Scenario | Trials | ActivityManager `TotalTime` (ms) | ActivityManager `WaitTime` (ms) |
|---|---:|---:|---:|
| Process cold, first reported draw | 10 | 833.5 (783–881) | 836.5 (787–883) |
| Existing task brought back from Home | 10 | 79.0 (64–95) | 80.5 (65–96) |

Values are median (minimum–maximum). Cold `TotalTime` samples in order were `834, 833, 790, 783, 783, 849, 801, 838, 846, 881` ms. Existing-task samples were `87, 83, 75, 87, 94, 66, 64, 75, 95, 71` ms.

The separate visual check observed the **Menu control visible at 1.67 seconds median**, with a 1.60–1.76 second range across five cold launches. An initial screen-capture attempt included Android's fullscreen prompt. The reported run was taken after dismissing it.

### UI responsiveness

Frame-pipeline duration across three trials per gesture. The navigation trials reached the real All tracks list. Each scroll moved the first visible row from Baseline 0000 to Baseline 0004.

| Scenario | Frames | Median (ms) | P95 (ms) | Over 16.67 ms | Over 33.33 ms |
|---|---:|---:|---:|---:|---:|
| Open All tracks, trial 1 | 21 | 34.53 | 34.83 | 21 | 19 |
| Open All tracks, trial 2 | 20 | 34.71 | 34.96 | 20 | 18 |
| Open All tracks, trial 3 | 20 | 17.69 | 26.10 | 20 | 0 |
| **Open All tracks, pooled** | **61** | **34.43** | **34.88** | **61** | **37** |
| Scroll, trial 1 | 44 | 12.12 | 50.96 | 6 | 6 |
| Scroll, trial 2 | 41 | 35.05 | 72.08 | 40 | 27 |
| Scroll, trial 3 | 45 | 12.92 | 41.64 | 12 | 11 |
| **Scroll, pooled** | **130** | **13.67** | **52.23** | **58** | **44** |

For the 57 scroll frames with a usable input timestamp, the delay from `OldestInputEvent` to frame completion was **28.33 ms median**, **66.60 ms p95**, and **81.66 ms maximum**. The opening trials provided zero frames with a usable input timestamp.

### Library indexing

| Scenario | Wall time by trial (ms) | Median (ms) | Metadata access per pass |
|---|---|---:|---|
| Clean app-data import of 514 tracks | 2,520, 1,342, 1,527 | 1,527 | 514 TagLib reads, 0 platform reads, 0 cached |
| Manual refresh of the unchanged tree | 171, 141, 150 | 150 | 0 metadata reads, 514 cached |

Every selected pass reported `incomplete=false` and `cancelled=false`. Dividing 514 by the median clean-import wall time gives about **337 tracks/s** for this fixture. The first import coalesced `ONBOARDING` and `STARTUP`. On the two repeats `STARTUP` completed the import first, so the subsequent `ONBOARDING` passes reused metadata and were excluded from the clean-import row. The first import was the slowest observed sample. These runs preserve guest filesystem caching between trials.

## Reproduction

The recorded order was first import, CPU and playback, browser gestures, manual rescans, startup, repeat clean imports, then a separate visual startup check.

Use a disposable emulator or test profile for clean imports. To copy the existing AVD configuration without disturbing it, create a fresh AVD directory and `.ini` registration, copy only `headunit_a6.avd/config.ini`, set `hw.cpu.ncore=2` and `hw.ramSize=1024`, and boot without snapshots. The run used this command with the copied configuration registered as `clocarmus_perf_api23`.

```sh
export ANDROID_SERIAL=emulator-5562
emulator -avd clocarmus_perf_api23 -port 5562 -no-window -no-snapshot -gpu swiftshader_indirect
```

After `adb shell getprop sys.boot_completed` returns `1`, set up the debug app and verify the system configuration.

```sh
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell settings put system screen_off_timeout 2147483647
adb shell getprop ro.build.version.release
adb shell getprop ro.build.version.sdk
adb shell wm size
adb shell dumpsys display
adb shell cat /proc/meminfo
```

### Fixture

Create a directory called `ClocarmusBaseline` using the Python generator below, then run `adb push ClocarmusBaseline /sdcard/Music/`. Track numbers 0000 and 0001 are three-minute MP3 and FLAC playback fixtures. The other 512 files last three seconds each. All encode a 440 Hz tone at 44.1 kHz in stereo. MP3 uses 128 kb/s and FLAC uses 16-bit samples.

```python
from pathlib import Path
from shutil import copyfile
import subprocess
import sys

from mutagen.flac import FLAC
from mutagen.id3 import ID3, TALB, TIT2, TPE1, TRCK

root = Path(sys.argv[1])
root.mkdir(parents=True, exist_ok=True)
for ext, seconds in (("mp3", 3), ("flac", 3), ("mp3", 180), ("flac", 180)):
    media = root.parent / f"base-{seconds}.{ext}"
    command = ["ffmpeg", "-nostdin", "-v", "error", "-y", "-f", "lavfi", "-i",
               f"sine=frequency=440:sample_rate=44100:duration={seconds}", "-ac", "2"]
    if ext == "mp3":
        command += ["-c:a", "libmp3lame", "-b:a", "128k", "-write_id3v2", "0"]
    else:
        command += ["-c:a", "flac", "-sample_fmt", "s16"]
    subprocess.run(command + [str(media)], check=True)
for i in range(514):
    ext = "mp3" if i % 2 == 0 else "flac"
    seconds = 180 if i < 2 else 3
    folder = root / f"Set-{i // 32:02d}"
    folder.mkdir(exist_ok=True)
    title = f"Baseline {i:04d}"
    album = f"Set {i // 32:02d}"
    track = str(1 + i % 32)
    path = folder / f"{title}.{ext}"
    copyfile(root.parent / f"base-{seconds}.{ext}", path)
    if ext == "mp3":
        tags = ID3()
        tags.add(TIT2(encoding=3, text=title))
        tags.add(TPE1(encoding=3, text="Baseline Artist"))
        tags.add(TALB(encoding=3, text=album))
        tags.add(TRCK(encoding=3, text=track))
        tags.save(path, v2_version=3)
    else:
        tags = FLAC(path)
        tags["title"] = title
        tags["artist"] = "Baseline Artist"
        tags["album"] = album
        tags["tracknumber"] = track
        tags.save()
```

Run the generator with `python3 make_fixture.py ClocarmusBaseline`. To compare generated content to this run, from inside `ClocarmusBaseline` run `find . -type f -printf '%P\0' | sort -z | xargs -0 sha256sum | sha256sum`. The reference manifest digest was `19c3cc9f4ee0803bde09a6eb9d80a8b5ab3019ea791afc8a82ca4b8fceed3e88`.

### CPU, RAM and playback

Measure the following states in order, with the library indexed and the display kept on. Use the stock Home launcher for background runs and leave the task in Recents.

1. **Launcher control.** Press Home, force-stop Clocarmus, and settle for about 10 seconds. Verify the app PID is absent.
2. **Player paused before playback.** Start `MainActivity` normally and let startup refresh finish. Settle for 12 seconds and leave the player untouched.
3. **Player playing MP3.** Play Baseline 0000. Settle for 8 seconds.
4. **Home with MP3 playing.** Press Home during the same track, wait 8 seconds and sample.
5. **Player playing FLAC.** Return to Clocarmus and advance to Baseline 0001. Wait 8 seconds.
6. **Home after pausing.** Pause the FLAC, go Home and wait 8 seconds. This retains a previously used playback session.

Take three consecutive 20-second guest CPU windows per state. Use `adb shell toolbox ps` to find the exact app process and `mediaserver` PIDs. At each endpoint read `/proc/uptime` and the two `/proc/<PID>/stat` files in one ADB shell. Take the delta of fields 14 and 15 combined (`utime + stime`, parsing fields after the final closing parenthesis), and verify field 22 (`starttime`) stays constant. Convert ticks to CPU seconds with the guest's 100 Hz clock tick rate, verified with `adb shell 'od -t u8 /proc/self/auxv'` (auxiliary vector type 17 on this x86_64 guest). Then use `100 × process CPU seconds / elapsed guest seconds`. One saturated core is 100%. The two-core guest has 200% capacity on this scale.

At the end of each window, take `adb shell dumpsys meminfo <PID>` and record the first `TOTAL` PSS in KiB. PSS assigns a proportional share of shared pages. Report sampled PSS and ranges in MiB (`KiB / 1024`). These snapshots can miss transient allocation peaks.

Capture the following before and after each three-window set, outside the CPU windows. Use the session title and state to verify the track, window focus to verify foreground or Home, and AudioFlinger to verify the active stream and track-level underrun frame counter (`UndFrmCnt`). A playing session can publish position less often than the mixer writes, so check that the mixer write counters advanced.

```sh
pkg=com.smishberma.clocarmus
adb shell 'dumpsys window windows | grep mCurrentFocus'
adb shell dumpsys media_session
adb shell dumpsys activity services "$pkg"
adb shell dumpsys media.audio_flinger
```

### Indexing

Start with empty Clocarmus app data on the disposable guest. Walk through Welcome and allow storage access. On the Select folder to scan page, open **Add folder**, expose **Internal storage** with **Show SD card** in the picker overflow if necessary, select **Music → ClocarmusBaseline → Select**, then tap **Next**. Capture the scanner's `ClocarmusScan` log lines.

```sh
adb logcat -d -v threadtime -s ClocarmusScan:I
```

Begin log capture before granting the SAF tree. Record `wallMs`, `reads`, `cached`, `nativeReads`, `platformReads`, and the completion flags for the first complete pass that reads all 514 tracks. The runtime may complete that pass under `STARTUP` before an `ONBOARDING` pass can read the files. Repeat for three clean app-data imports with the exact same fixture and SAF steps. Clear only the disposable copy with `adb shell pm clear com.smishberma.clocarmus`. The fixture stays in shared storage and the guest filesystem cache may stay warm.

For unchanged refreshes, finish setup and use **Menu → Settings → Manual rescan** with the folder unchanged and playback paused. Close scan status and repeat three times. Select distinct `MANUAL` passes with `reads=0` and `cached=514`. The scanner's `wallMs` covers its pass through completion. SAF interaction, waiting to schedule the pass, and reaching the next visible screen are outside this timing. Stage durations such as `audioMs` and `taglibMs` sum worker time and can overlap.

### Startup

Use the indexed library and start with playback paused. The process-cold test force-stops the package 2 seconds before each explicit launch, leaves app data intact and waits 4 seconds after each launch. The foreground-return test presses Home for 2 seconds before starting the existing task from a launcher intent. Wait 2 seconds after returning before the next Home. Record the PID after each launch using `adb shell toolbox ps`. Discard the first trial of each sequence as a warm-up and use 10 recorded trials per sequence.

```sh
pkg=com.smishberma.clocarmus
activity=$pkg/com.example.clocarmus.MainActivity

adb shell am force-stop "$pkg"
sleep 2
adb shell am start -W -n "$activity"

adb shell input keyevent KEYCODE_HOME
sleep 2
adb shell am start -W -a android.intent.action.MAIN \
  -c android.intent.category.LAUNCHER -f 0x10200000 -n "$activity"
```

Report the median, minimum and maximum for the ActivityManager `TotalTime` and `WaitTime` fields. For the cold launch, `TotalTime` ends at the activity's first reported draw. When bringing the existing task to the front on API 23, the corresponding value measures waiting for visibility. `WaitTime` measures the shell command's call to ActivityManager in both cases. These endpoints can precede player readiness and scan completion. [Android 6.0.1 launch reporting](https://github.com/aosp-mirror/platform_frameworks_base/blob/android-6.0.1_r81/services/core/java/com/android/server/am/ActivityRecord.java#L929-L975) [Task visibility reporting](https://github.com/aosp-mirror/platform_frameworks_base/blob/android-6.0.1_r81/services/core/java/com/android/server/am/ActivityStackSupervisor.java#L700-L719) [`am start -W` timing](https://github.com/aosp-mirror/platform_frameworks_base/blob/android-6.0.1_r81/cmds/am/src/com/android/commands/am/Am.java#L843-L855)

#### Player controls visible

For a separate five-trial cold-launch check, dismiss Android's **Viewing full screen** prompt with **Got it**. Use the fully visible paused player as a reference and retain a crop of the Menu button at `(66, 44, 154, 78)` in the 1280×720 guest. Before each trial, force-stop the package and wait 2 seconds. Start a host monotonic timer just before launching `am start -W` on a worker. From the main thread, capture raw guest screenshots with `adb exec-out screencap`. Wait 120 ms after each nonmatching capture. Record the time at which the first screenshot with a mean absolute RGB difference below 1 level per channel in that crop has arrived on the host. Wait 3 seconds after each trial.

This visual checkpoint includes the cost of ADB and repeated screen capture. It indicates that the control was visible. Its host timing and endpoint differ from the activity-manager first-draw metric.

### UI responsiveness

Use **Menu → All tracks** with playback paused and the indexed fixture present. Dismiss overlays. Warm up by opening the browser once, then measure three openings from the menu. Before each opening, reset the app's frame stats. Tap **All tracks** at (128, 184) in the 1280×720 guest and capture frame stats after 0.65 seconds. Use the in-app Back button to return to the menu between trials.

For scrolling, stay in All tracks and warm up with one swipe in each direction. Reset frame stats and run `adb shell input swipe 300 470 300 230 350`. Capture after 0.75 seconds. Use the opposite swipe between trials and record three upward episodes. The coordinates above refer to the measured guest. Locate the same controls and equivalent swipe on other displays.

```sh
pkg=com.smishberma.clocarmus
adb shell dumpsys gfxinfo "$pkg" reset
# Execute the scripted gesture for the scenario.
adb shell dumpsys gfxinfo "$pkg" framestats > framestats.txt
```

For each `---PROFILEDATA---` CSV section, retain `Flags=0` rows with valid `IntendedVsync` and `FrameCompleted` timestamps. Compute `(FrameCompleted − IntendedVsync) / 1000000` in milliseconds. Report the median, nearest-rank p95 and counts exceeding one and two 60 Hz periods (16.667 and 33.333 ms). For rows with `0 < OldestInputEvent ≤ FrameCompleted`, compute `(FrameCompleted − OldestInputEvent) / 1000000` as an input-to-rendering proxy. These timestamps describe the app's frame pipeline. They exclude physical touch and display latency. [Android 6.0.1 frame-info definitions](https://github.com/aosp-mirror/platform_frameworks_base/blob/android-6.0.1_r81/libs/hwui/FrameInfo.h)

Keep each navigation or scroll capture separate, and inspect the UI before and after the episode to confirm the gesture took effect.

## Limits and head-unit comparison

- Two virtual cores and 1 GiB guest RAM provide a constrained run. Host scheduling, the guest clock, software rendering and the x86_64 binaries affect these measurements. Head-unit measurements will reflect its own SoC, ABI, GPU and thermal behavior.
- The emulator logged a PulseAudio initialization error. Playback measurements cover the Android decoder, media service and mixer path inside the guest. Speaker output, audible dropouts, hardware decoding, power draw and sleep or ignition cycles remain unmeasured.
- The generated tracks contain simple tones, small metadata tags and zero embedded covers. The shared-storage SAF timings apply to this directory tree and fixture. A large library, slow or removable media, irregular tags or cover-art decoding can change the workload.
- The three CPU windows per state come from one session on one emulator. Use the ranges as observed variation. Cold-process launches retain app data, ART install-time compilation and potentially warm storage caches. Frame statistics cover the renderer's recorded rows with flags set to zero.

Run the same scenarios on a stationary head unit using a test profile if available. Record the model, Android build fingerprint, SoC/ABI, online cores, RAM, refresh rate, storage medium, power state and thermal state. Use a scratch library and preserve existing app data and music on a shared unit. Where available, test both primary storage and the actual SD or USB source with the same fixture. Use separate rows for every device, build type and storage combination. Compare subsequent builds within each fixed setup with the same fixture hash, window lengths and start states. On real hardware, also verify audible playback and capture any stalls or underruns during the background run. If the firmware restricts access to process counters or frame diagnostics, record the unavailable metric and label any substitute with the tool and sampling method.

## Local evidence

This workspace retains the measurements under `build/performance-baseline/api23.Yjul3E/results/`. The directory contains per-window CPU and PSS samples, service and mixer dumps, launch logs, browser frame CSV blocks, screen-capture poll times, and scanner diagnostics. The fixture generator and measurement procedures above can be used from a clean checkout.

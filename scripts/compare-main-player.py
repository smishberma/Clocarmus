#!/usr/bin/env python3
"""Capture the installed debug screen in headunit_a6 and compare it to the mockup.

Requires adb on PATH, a running headunit_a6 AVD, and Pillow (python3 -m pip install Pillow).
Run ./gradlew assembleDebug first, then use --install to install that APK.
"""
import argparse
import io
import re
from pathlib import Path
import subprocess
import time

from PIL import Image, ImageChops, ImageStat, ImageOps

ROOT = Path(__file__).resolve().parents[1]
settings_references = {
    "settings": "settings-main",
    "settings-shortcut": "settings-main-shortcut-enabled",
    "settings-library": "settings-library",
    "settings-manage": "settings-library-manage",
    "settings-folders": "settings-library-manage-folders",
    "settings-playback": "settings-playback",
    "settings-screen": "settings-screens",
    "settings-theme": "settings-themes",
    "settings-advanced-disabled": "settings-advanced-launcher-disabled",
    "settings-advanced-enabled": "settings-advanced-launcher-enabled",
}

podcast_references = (
    "podcast-mode-main-screen", "podcast-mode-menu-screen", "podcast-mode-onboarding",
    "podcast-mode-exit-prompt", "podcast-mode-podcast-browser", "podcast-mode-podcast-browser-empty",
    "podcast-mode-timestamp-panel", "podcast-mode-timestamp-panel-empty", "podcast-mode-shortcuts",
)

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--screen", choices=(*podcast_references, "scan", "scan-errors", "settings-about", "settings-developer", "app-drawer", "app-drawer-menu", "settings-clock-vertical", "settings-clock-lcd", "settings-clock-dotmatrix", "settings-divider-dotted", "settings-divider-squiggly", "settings-divider-beam", *settings_references, "settings-background", "settings-background-expanded", "settings-background-solid", "settings-clock", "queue", "splash", "folder-filter-active", "folder-filter-disabled", "folder-filter-enabled", "folder-filter-menu", "folders", "folder-directory", "collections-favorites", "collections-empty", "collections-custom", "collections-member", "genres", "genre-options", "genre-tracks", "genre-artists", "genre-albums", "player", "player-album-art", "player-analog-clock", "menu", "menu-years", "tracks", "artists", "artist-detail", "artist-tracks", "artist-albums", "albums", "album-options", "album-tracks", "playlists-empty", "playlists", "playlist-favorites", "playlist-added", "playlist-custom", "playlist-custom-empty", "playlist-favorites-empty"), default="player", help="Reference screen to capture")
parser.add_argument("--serial", help="Optional emulator serial; defaults to headunit_a6")
parser.add_argument("--startup-wait", type=float, default=3, help="Seconds to wait for activity startup before capture")
parser.add_argument("--install", action="store_true", help="Install the current debug APK before capture")
parser.add_argument("--analog-style", choices=("classic", "clear-minimal", "detailed"), default="classic", help="Clock face for player-analog-clock")
parser.add_argument("--output", type=Path, default=ROOT / "build/visual-comparison/final")
args = parser.parse_args()
if args.screen != "player" and args.output == ROOT / "build/visual-comparison/final":
    screen_name = args.screen
    if args.screen == "player-analog-clock" and args.analog_style != "classic":
        screen_name += f"-{args.analog_style}"
    args.output = ROOT / f"build/visual-comparison/{screen_name}"


def adb(serial, *command):
    return subprocess.check_output(["adb", "-s", serial, *command])


serials = [args.serial] if args.serial else [line.split()[0] for line in
    subprocess.check_output(["adb", "devices"], text=True).splitlines()[1:]
    if line.startswith("emulator-") and "\tdevice" in line]
serial = args.serial or next((s for s in serials if adb(s, "emu", "avd", "name").decode().splitlines()[0] == "headunit_a6"), None)
if serial is None:
    parser.error("Start the headunit_a6 AVD first; no matching device is connected.")
avd_name = adb(serial, "emu", "avd", "name").decode().splitlines()[0].strip()
if args.install:
    print(adb(serial, "install", "-r", str(ROOT / "app/build/outputs/apk/debug/app-debug.apk")).decode())
extras = ["--ez", "splash_preview", "true"] if args.screen == "splash" else []
if args.screen in ("menu-years", "folder-filter-menu"):
    extras += ["--ei", "menu_page_preview", "1"]
if args.screen.startswith("folder-filter-") and args.screen != "folder-filter-menu":
    extras += ["--es", "filter_preview", args.screen.removeprefix("folder-filter-")]
if args.screen in ("scan", "scan-errors"):
    extras += ["--es", "welcome_preview", args.screen]
if args.screen == "player-album-art":
    extras += ["--ez", "album_art_preview", "true"]
if args.screen == "player-analog-clock":
    extras += ["--ez", "analog_clock_preview", "true", "--es", "analog_clock_style", args.analog_style]
if args.screen.startswith("settings"):
    extras += ["--es", "settings_preview", args.screen]
if args.screen == "queue":
    extras += ["--ez", "queue_preview", "true"]
if args.screen in ("folders", "folder-directory"):
    extras += ["--es", "folders_preview", args.screen]
if args.screen.startswith("collections-"):
    extras += ["--es", "collections_preview", args.screen]
if args.screen.startswith("genre"):
    extras += ["--es", "genres_preview", args.screen]
if args.screen.startswith("artist"):
    extras += ["--es", "artists_preview", args.screen]
if args.screen.startswith("playlist"):
    extras += ["--es", "playlists_preview", args.screen]
if args.screen.startswith("album"):
    extras += ["--es", "albums_preview", args.screen]
if args.screen not in podcast_references:
    adb(serial, "shell", "am", "start", "-S", "-f", "0x10008000", "-n", "com.smishberma.clocarmus/com.example.clocarmus.MainActivity", "--ez", "reference_preview", "true", "--ez", "menu_preview", str(args.screen in ("menu", "menu-years", "folder-filter-menu")).lower(), "--ez", "tracks_preview", str(args.screen == "tracks").lower(), *extras)
time.sleep(args.startup_wait)  # Allow activity startup and immersive-mode animation to finish.
if args.screen in ("app-drawer", "app-drawer-menu"):
    # Enable Launcher mode in Settings first; use real installed apps/icons.
    display = Image.open(io.BytesIO(adb(serial, "exec-out", "screencap", "-p")))
    scale = min(display.width / 2000, display.height / 1236)
    x = display.width * .75
    y = (display.height - 1236 * scale) / 2 + 1158 * scale
    adb(serial, "shell", "input", "tap", str(round(x)), str(round(y)))
    time.sleep(1.5)
    if args.screen == "app-drawer-menu":
        adb(serial, "shell", "input", "tap", str(round(x + 325.5 * scale)),
            str(round((display.height - 1236 * scale) / 2 + 84.5 * scale)))
        time.sleep(.5)
actual = Image.open(io.BytesIO(adb(serial, "exec-out", "screencap", "-p"))).convert("RGB")
filter_reference = "folder-filter-active-main-player" if args.screen == "folder-filter-active" else args.screen
source_path = ROOT / ({**{screen: f"design/screens/settings-screen/re-design/{name}.png" for screen, name in settings_references.items()}, "scan": "design/screens/library-scan-onboarding/library-scan-onboarding-screen.png", "scan-errors": "design/screens/library-scan-onboarding/library-scan-onboarding-screen-error.png", "settings-about": "design/screens/about-screen/redesigned-about-screen.png", "settings-developer": "design/screens/about-screen/about-developer.png", "app-drawer": "design/screens/app-drawer/re-design/app-drawer-redesign.png", "app-drawer-menu": "design/screens/app-drawer/re-design/app-drawer-redesign-menu-active.png", "settings-clock-vertical": "design/043-settings-clock-vertical.png", "settings-clock-lcd": "design/044-settings-clock-LCD.png", "settings-clock-dotmatrix": "design/045-settings-clock-dotmatrix.png", "settings-divider-dotted": "design/040-settings-divider-dotted.png", "settings-divider-squiggly": "design/041-settings-divider-squiggly.png", "settings-divider-beam": "design/042-settings-divider-beam.png", "settings-background": "design/screens/settings-screen/01-settings-redesigned-drop-down-collapsed.png", "settings-background-expanded": "design/screens/settings-screen/02-settings-redesigned-drop-down-expanded.png", "settings-background-solid": "design/screens/settings-screen/03-settings-customize-solid-colors.png", "settings-clock": "design/039-settings-clock.png", "queue": "design/034-queues-screen.png", "splash": "design/029-Splash-screen.png", "folders": "design/027-folders-screen-root-directory.png", "folder-directory": "design/028-folders-screen-subdirectory-playing-file.png", "collections-favorites": "design/023-track-collections-popup-add-to-favorites.png", "collections-empty": "design/024-track-collections-popup-no-custom-playlists.png", "collections-custom": "design/screens/track-collections/re-design/track-collections-redesign.png", "collections-member": "design/026-track-collections-track-present-in-playlists.png", "genres": "design/018-genres-screen.png", "genre-options": "design/019-genre-options.png", "genre-tracks": "design/020-genre-browse-tracks.png", "genre-artists": "design/021-genre-browse-artists.png", "genre-albums": "design/022-genre-browse-albums.png", "player-album-art": "design/screens/main-player-screen/02-main-player-album-art-bkg.png", "player-analog-clock": "design/screens/analog-clock-screen/analog-clock-screen01.png", "player": "design/screens/main-player-screen/redesign/ui-redesign.png", "menu": "design/screens/menu-screen/redesign/menu-screen-redesign.png", "menu-years": "design/screens/menu-screen/menu-screen-redesign-years.png", "tracks": "design/screens/track-screen/track-screen-shuffle-all-button.png", "artists": "design/04-artists-screen.png", "artist-detail": "design/05-artists-screen-artist-options.png", "artist-tracks": "design/06-artists-screen-artist-all-tracks.png", "artist-albums": "design/07-artists-screen-artist-all-albums.png", "albums": "design/08-albums-screen.png", "album-options": "design/09-albums-screen-album-options.png", "album-tracks": "design/010-albums-screen-album-tracks.png", "playlists-empty": "design/011-playlists-screen-no-custom-playlists.png", "playlists": "design/012-playlists-screen-populated-custom-playlists.png", "playlist-favorites": "design/013-playlists-favorites-list.png", "playlist-added": "design/014-playlists-recently-added-list.png", "playlist-custom": "design/015-playlists-user-custom-playlist.png", "playlist-custom-empty": "design/016-playlists-user-custom-playlist-empty.png", "playlist-favorites-empty": "design/017-playlists-user-favorites-empty.png", "playlist-played": "design/014-playlists-recently-added-list.png"}.get(args.screen, f"design/screens/folder-filter/{filter_reference}.png"))
if args.screen in podcast_references:
    # Capture the real SAF-backed screen prepared on the emulator.
    source_path = ROOT / f"design/screens/podcast-mode/{args.screen}.png"
if not source_path.exists():
    matches = list((ROOT / "design/screens").rglob(source_path.name))
    if len(matches) == 1:
        source_path = matches[0]
source = Image.open(source_path).convert("RGB")
if args.screen == "folder-directory":
    # 028 supplies the changed directory pane; 027 supplies shared chrome, which
    # PLAN.md explicitly retains (header, clock, transport, fixed split).
    shared = Image.open(ROOT / "design/027-folders-screen-root-directory.png").convert("RGB")
    shared.paste(source.crop((0, 220, 1000, 1040)), (0, 220))
    source = shared
# The splash uses one full-screen canvas; all other screens keep their 50/50 grid.
# wm size overrides are letterboxed by SurfaceFlinger inside the physical capture.
size_override = re.search(r"Override size: (\d+)x(\d+)", adb(serial, "shell", "wm", "size").decode())
viewport = actual.size
if size_override:
    logical = tuple(map(int, size_override.groups()))
    ratio = min(actual.width / logical[0], actual.height / logical[1])
    viewport = (round(logical[0] * ratio), round(logical[1] * ratio))
reference = Image.new("RGB", viewport)
if args.screen in ("splash", "scan", "scan-errors"):
    fitted = ImageOps.contain(source, viewport, Image.Resampling.LANCZOS)
    reference.paste(fitted, ((reference.width - fitted.width) // 2, (reference.height - fitted.height) // 2))
else:
    for side in range(2):
        pane = source.crop((side * source.width // 2, 0, (side + 1) * source.width // 2, source.height))
        fitted = ImageOps.contain(pane, (reference.width // 2, reference.height), Image.Resampling.LANCZOS)
        reference.paste(fitted, (side * reference.width // 2 + (reference.width // 2 - fitted.width) // 2,
                                 (reference.height - fitted.height) // 2))
if viewport != actual.size:
    projected = Image.new("RGB", actual.size)
    projected.paste(reference, ((actual.width - reference.width) // 2, (actual.height - reference.height) // 2))
    reference = projected
difference = ImageChops.difference(reference, actual)
args.output.mkdir(parents=True, exist_ok=True)
actual.save(args.output / "actual.png")
reference.save(args.output / "reference.png")
difference.save(args.output / "difference.png")
side_by_side = Image.new("RGB", (actual.width * 2, actual.height))
side_by_side.paste(reference)
side_by_side.paste(actual, (actual.width, 0))
side_by_side.save(args.output / "comparison.png")
mae = sum(ImageStat.Stat(difference).mean) / 3
report = f"Screen: {args.screen}\n"
if args.screen == "player-analog-clock":
    report += f"Analog style: {args.analog_style}\n"
report += f"AVD: {avd_name} ({serial})\nResolution: {actual.width}x{actual.height}\nMean absolute RGB difference: {mae:.3f}/255\nLeft: reference fitted proportionally (one canvas for splash, one per half otherwise). Right: actual Compose screen with supplied SVG assets.\n"
(args.output / "comparison.txt").write_text(report)
print(report)
print(f"Artifacts: {args.output}")

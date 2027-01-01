# Player and menu assets

## App logo and launcher icons

The supplied [logo-brand/logo-no-background.svg](assets/shared/logo-brand/logo-no-background.svg) is imported as `drawable/brand_logo.xml`, retaining its transparent background and gradients. Use it with Compose `painterResource` for in-app branding, including on API 23.

[logo-brand/logo.svg](assets/shared/logo-brand/logo.svg) supplies the circular launcher artwork; [logo-square.svg](assets/shared/logo-brand/logo-square.svg) supplies the square version. Android 8.0+ uses `mipmap-anydpi-v26/ic_launcher.xml` and `ic_launcher_round.xml`, with a vector foreground derived from the circular SVG and a separate `drawable/ic_launcher_background.xml` vector preserving its orange gradient. `ic_launcher_foreground.xml` combines the SVG-derived `ic_launcher_mark.xml` vector with a transparent 432px `drawable-xxxhdpi/ic_launcher_highlight.png` overlay for the source Gaussian blur, which Android vectors cannot render. The circular backdrop is extended into a full-bleed square for adaptive masks. The original circular canvas fits inside the central 66dp safe circle of the 108dp adaptive layer, preserving the mark under launcher masks. See [Android's adaptive icon guidance](https://developer.android.com/develop/ui/compose/system/icon_design_adaptive).

Android 6.0–7.1 uses legacy PNGs exported directly from `logo-square.svg` for `ic_launcher` and `logo.svg` for `ic_launcher_round`: 48, 72, 96, 144, and 192px in `mipmap-mdpi` through `mipmap-xxxhdpi`. Both manifest icon entries have density-specific PNGs. There are no unqualified `mipmap-anydpi` overrides, so older devices select the PNGs.

Regenerate all branding resources with Inkscape, a JDK, and resolved Gradle dependencies:

```sh
python3 scripts/import-brand-assets.py
./gradlew assembleDebug
```

Source artwork stays unchanged. Generated resources are checked in; normal builds need no SVG conversion tools. The player importer skips `logo-brand` because branding uses this dedicated pipeline.

### Playback notification small icon

`logo-brand/logo-monochrome.svg` supplies `drawable/ic_notification_playback.xml`.
The brand importer unions its white shapes and subtracts the black tonearm detail
as a transparent cutout. This preserves the supplied silhouette without opaque
black paint in Android's alpha mask. No path simplification is applied. The mark
fits proportionally within 22dp, centered on a 24dp transparent vector canvas.
Its only fill is white; Android supplies the notification/status-bar tint.
It uses no gradients, background plate, or attributes requiring API 24.

```sh
python3 scripts/import-brand-assets.py --notification-only
./gradlew :app:assembleDebug
```

The full brand import also regenerates this icon. `PlaybackService.publish()`
uses it for every initial notification and playing/paused update; launcher
resources, artwork and transport action resources are separate and unchanged.

The main player uses the supplied SVGs in [assets/main-player/](assets/main-player/) and [assets/shared/](assets/shared/), converted into Android vector resources under `app/src/main/res/drawable/player_*.xml`. Original SVGs remain unchanged. Icons use `ContentScale.Fit` and square display boxes; artwork uses the square `no-album-art.svg` placeholder. All placement and icon dimensions share one uniform scale within each screen half. Text uses Inter directly, with no geometric scaling.

The main-player Menu uses the supplied six-dot `menu-button-new.svg`, with the shared orange tint when pressed. Shuffle on/off and repeat off/one/all use their supplied glyphs. Repeat One SVG text is outlined during import. The idle crossed-out bell comes from `notifications-off.svg`. Regenerate either asset with `python3 scripts/import-player-assets.py --group main-player --asset menu-button-new` or `python3 scripts/import-player-assets.py --group main-player --asset notifications-off`.

The [player control redesign artwork](assets/main-player/re-design/) provides
the volume and seek tracks and the drawer's Search background. Regenerate
with `python3 scripts/import-player-assets.py --group main-player`. Compose
draws solid white slider fills over the tracks, which have 90% opacity, and
places the speaker glyph over the volume bar. The drawer Search import keeps
its magnifier and outlined label as a foreground layer.

The shared volume bar uses `volume-slider-icon.svg` for the normal speaker and
`audio-mute.svg` for the muted ×. The mute import aligns the × to the normal
speaker's visible bounds and reuses the exact speaker path in white. Regenerate
the muted vector with `python3 scripts/import-player-assets.py --group main-player --asset audio-mute`.

Inactive Shuffle and Repeat use the supplied fully opaque white glyphs with cancellation slashes. Their inactive state is distinguished by shape, so the shared inactivity fade applies the same opacity to active and inactive icons.

## Regenerating Android vectors

The generated XML resources are checked in, so normal Android builds do not require Inkscape or SVG conversion. After changing a source SVG, install Inkscape, make the bundled Inter font available to Inkscape, and use a JDK plus the project's resolved Gradle build-tool dependencies:

```sh
python3 scripts/import-player-assets.py --group menu-page
./gradlew assembleDebug
```

The import script outlines text with Inkscape and calls the Android build tools' `Svg2Vector` converter. It preserves the SVG viewports, paths, colors, and gradient. All icons and the artwork placeholder remain vectors; no PNG export is used. Run a normal Gradle build first if the build-tool dependencies have not been downloaded yet.

Inter 4.1 regular and bold are bundled as static TTF fonts for Android 6 compatibility. Source: https://github.com/rsms/inter/releases/tag/v4.1. Inter is distributed under the SIL Open Font License; see [the included license](licenses/Inter-LICENSE.txt).

The complete Inter notice and license are also bundled in the APK's Settings → About → Open source licenses document. See [About and license maintenance](../docs/about-and-licenses.md) when updating fonts or dependencies.

The LCD clock bundles [the supplied Alarm Clock font with the revised 6](assets/clock-fonts/alarmclock-fix-new.ttf) as `app/src/main/res/font/clock_lcd.ttf`.

## Menu assets

Category SVGs in [assets/menu-page/](assets/menu-page/) are imported as `menu_*.xml`. Category icons retain their source proportions and category labels use bundled Inter Bold. The [Back arrow](assets/shared/back-button-new.svg) and [Menu Settings gear](assets/menu-page/settings-button-new.svg) use their supplied white vectors with the shared orange tint while pressed. Back retains its previous touch bounds. The Settings gear is centered alongside the volume slider.

```sh
python3 scripts/import-player-assets.py --group menu-page
python3 scripts/import-player-assets.py --group shared --asset back-button-new
```

The importer searches the reorganized asset folders recursively and supports selecting a single folder with `--group`. Stroke-scaling warnings are printed; unsupported features remain errors. Categories with supplied pressed SVGs switch artwork for the duration of the press. Category labels retain their normal color. Releasing or canceling a press restores the normal artwork.

## Updated artwork placeholder

`design/assets/main-player/no-album-art.svg` is imported as `app/src/main/res/drawable/player_no_album_art.xml`. The current SVG has no blur filters; its paths, gradients, and outlined lettering stay vector-based in the existing square artwork frame. Importing it removes the previous PNG resource. The importer strips unused SVG script elements from its temporary copy and preserves the `xlink` namespace for linked gradients; the source SVG remains unchanged.

```sh
python3 scripts/import-player-assets.py --group main-player --asset no-album-art
```

The checked-in vector requires no runtime SVG library or conversion tools during normal builds. `vectorDrawables.useSupportLibrary = true` disables Android's generated PNG fallbacks, allowing Compose to load the vector and its gradients directly on API 23.

## Button canvases and touch bounds

Transparent SVG space is part of the image's layout bounds. The six-dot Menu glyph keeps its source proportions at 54.72% of the Back pill's visible height and is centered in a single touch target spanning all six dots.

For future button assets in Inkscape, resize the page to the drawing or selected button, including the outer stroke, and export the page. Avoid invisible spacer objects. Use matching page/viewBox dimensions and matching outer button bounds for normal and pressed variants. Leave intended padding inside the button border and keep surrounding layout spacing in the app. Define the touch target in the app using the intended hit shape.

## Track menu assets

The supplied `assets/track-menu/search.svg`, `scroll-pill-new.svg`, and `play-indicator.svg` are imported as `track_search.xml`, `track_scroll_pill_new.xml`, and `track_play_indicator.xml`. Search retains its square canvas. The shared scrollbar scales the new artwork uniformly for the rounded ends and varies the length of its white center. The selected-row background and temporary letter bubble are drawn with Compose. Back, All Tracks, volume, and transport reuse the existing vectors.

Inkscape exports `shuffle-all-button.svg` at 1398 pixels wide to `drawable-nodpi/track_shuffle_all_button.png` to preserve the transformed elliptical gradient along the bottom. The same export generates `track_shuffle_all_button_pressed.png` with the orange fill of the pressed Close button. Install Inter Medium before regenerating the artwork.

```sh
python3 scripts/import-player-assets.py --group track-menu
```

Interactive scrollbars use a 48-unit pointer area around the 15-unit pill. Grabbing it preserves the finger's offset. Tapping the invisible track centers the pill at that point. The pill, list offset, and accessibility progress share the same clamped scroll range.

Track rows show title and artist/album on two lines. The selected row uses a solid white background, black title/metadata, and the supplied black play indicator (or a black-tinted pause icon when paused). The letter bubble retains its dark gray background.

## Shared playback pressed assets

The on-screen Previous and Next buttons use the supplied `skip-back-new.svg` and `skip-next-new.svg`, imported as `player_skip_back_new.xml` and `player_skip_next_new.xml`. The player tints these vectors orange while pressed. Play and Pause use the supplied circles from `re-design/play-button01.svg` and `re-design/pause-button01.svg`. Their symbols are transparent cutouts that show the player background. The importer generates an orange pressed variant for each of those circles with the same cutout. Playback actions occur on release.

Regenerate these vectors with `python3 scripts/import-player-assets.py --group main-player --asset play-button01` and repeat with `pause-button01`.

To regenerate the Previous and Next vectors, run `python3 scripts/import-player-assets.py --group shared --asset skip-back-new` and repeat with `skip-next-new`.

## Artist options pressed assets

Play all uses `assets/shared/play-all.svg` and `play-all-pressed.svg`, imported as `player_play_all.xml` and `player_play_all_pressed.xml`, replacing the triangle previously drawn with Compose. Albums uses the shared `albums.svg` / `albums-pressed.svg` pair (`player_albums*.xml`). Tracks reuses `menu_all_tracks.xml` / `menu_all_tracks_pressed.xml`. Each button shows its supplied pressed SVG while held and restores its normal SVG on release or cancellation, retaining white labels and suppressing ripples.

Regenerate each new shared vector with `python3 scripts/import-player-assets.py --group shared --asset play-all`, repeating for `play-all-pressed`, `albums`, and `albums-pressed`.

## Playlist assets

The supplied `assets/playlists-screen/add-playlist.svg` and `add-playlist-pressed.svg` are used as `add_playlist.xml` and `add_playlist_pressed.xml`, preserving their white/magenta paths and square viewports. They appear only on the overview. Regenerate them with `python3 scripts/import-player-assets.py --group playlists-screen`.

Playlist Reorder mode uses the circled check from `assets/playlists-screen/done-icon.svg` as `done_icon.xml` and inverts the icon colors while the Done pill is pressed.

The heading reuses `menu_playlists.xml`. The built-in heart and recent-history glyphs are local Android vectors (`playlist_favorites.xml`, `playlist_recent_added.xml`, `playlist_recent_played.xml`) drawn to match the updated mockups; no separate source SVGs were supplied for these glyphs. Detail rows reuse the supplied selected-track indicator and transport assets.

## Add to Playlists, Track Options, and Track Info panels

The [panel redesign artwork](assets/track-collections/redesign01/) supplies the
background for these panels and the drawer's search and app-options panels, the resting and
pressed artwork for **Create playlist** and pill-shaped **Close** actions, and
the open and closed main-player playlist icons with matching viewports and
display sizes. A closed button still
shows the existing membership icon for tracks saved to Favorites or a custom
playlist. The Add/Remove To heading keeps
its existing icon. The **Copy address** and onboarding scan buttons use the
original pill artwork.

Regenerate with `python3 scripts/import-player-assets.py --group track-collections`.
The panel exports to `drawable-nodpi/collections_panel.png` at its 893-pixel
reference width. Inkscape preserves the elliptical highlight, and the smaller
export reduces decoded memory. Track Options and the drawer's
app-options popup crop the gradient to their original rounded outlines. The drawer
search panel fits the artwork to its current bounds as the keyboard opens or closes. The
first panel decodes the bitmap in the background and shows a solid surface until
it is ready. The app reuses the decoded bitmap across panel openings. The other
redesigned assets import as vectors.
The Browse panel on Artist, Album, and Genre detail screens uses the same
artwork, cropped to keep the upper-right highlight within its wide, rounded bounds.
Use `scripts/compare-main-player.py --screen collections-custom --install`
to compare against the [redesign mockup](screens/track-collections/re-design/track-collections-redesign.png).

## Splash screen

Reference: `029-Splash-screen.png`. `scripts/import-splash-assets.py` exports `assets/splash-screen/splash-screen-background.svg` and `assets/shared/logo-brand/logo.svg` to `drawable-nodpi/splash_background.png` and `splash_logo.png`. Bitmap export preserves the SVG's elliptical gradient transforms. Compose fits the background and square logo uniformly inside one reference canvas; the wordmark uses bundled Inter Bold with measured spacing, without stretching. A separate padded `drawable-xxxhdpi/splash_system_icon.png` keeps the circular logo inside Android 12's mask-safe region. Inkscape is needed only for regeneration; all generated assets are checked in.


## Track Options

The supplied `assets/long-press/info-icon.svg` and `track-options-button.svg`
import as `options_info_icon.xml` and `options_track_options_button.xml`.
Regenerate with `python3 scripts/import-player-assets.py --group long-press`.
The popup reuses the collections Close button artwork and shared Back and
transport controls. The six option pills use the supplied artwork at rest and
switch to a white fill with black text while pressed. Disabled actions use
muted text and have no click action.


## App drawer redesign

The [drawer and active menu references](screens/app-drawer/re-design/) use
artwork from `assets/app-drawer/app-drawer-redesign/`. The importer outlines
Inter labels and keeps the original icons. System settings and Refresh apps
share `menu-button-background.svg`, which adapts the Search bar's highlights
to the action buttons' 500 × 95 bounds with round corners. The pressed variant
uses the Close button's orange fill. Android package
discovery supplies the grid and dock icons. The app-options Pin/Unpin control
uses `drawer_pin.xml` and the drawer's Close app drawer control uses the shared
Back arrow.

The drawer search's Clear and Close buttons share
`search-action-background.svg` at their 380 × 79 bounds. The importer
generates an orange pressed variant from the same outline.

The app-options panel crops the shared gradient to its original rounded shape.
The dock uses [dock-redesign01.svg](screens/app-drawer/re-design/dock-redesign01.svg)
with or without pins, clipped to its existing rounded outline. The importer
exports the dock at its 880-pixel reference width to reduce decoded memory
while preserving its elliptical highlight and edge details. Panel exports override
the SVG page opacity so the dock’s white page cannot bleed into rounded corners
when scaled. Regenerate with
`python3 scripts/import-player-assets.py --group app-drawer --asset dock-redesign01`.
The panel and search dialog use bundled Inter. Pin, Unpin and App info use the
shared Track Options button artwork, with a white fill and dark labels and icons
while pressed. The app-options Close control uses the shared collections button
and its supplied pressed and unpressed assets.

The importer skips the retired Android Settings, pressed Android Settings, Refresh apps and Search apps SVGs at the root of `assets/app-drawer/`, along with `assets/settings-screen/settings-icon.svg`. Their source artwork remains available for the older design references.

Regenerate with `python3 scripts/import-player-assets.py --group app-drawer`. Enable Launcher mode on the emulator, then run `python3 scripts/compare-main-player.py --screen app-drawer --install` and `python3 scripts/compare-main-player.py --screen app-drawer-menu`. The comparison uses real installed apps, so labels and icons differ from the wireframe.

## About and developer assets

The supplied `assets/about-sreen/` directory (original spelling retained) contains
`clocarmus-about-graphic.png` and `developer-avatar.png`. These are copied unchanged
to `drawable-nodpi/about_banner.png` and `about_developer_avatar.png`, preserving
their proportions with `ContentScale.Fit`. The supplied social SVGs are imported
as `about_x.xml`, `about_linkedin.xml`, `about_github.xml` and `about_email.xml`:

```sh
python3 scripts/import-player-assets.py --group about-sreen
```

References are `screens/about-screen/redesigned-about-screen.png` and
`screens/about-screen/about-developer.png`. Back, volume, Settings heading, clock,
transport, action rows and panel buttons reuse the established implementations.


## Settings categories and shortcut

The [Settings category mockups](screens/settings-screen/re-design/) use SVGs from
[assets/settings-screen/](assets/settings-screen/). Entry rows and headings share
the same vectors. The Settings shortcut reuses the drawer’s three-dot artwork
in both states.
The Settings shortcut's Rescan now button and the action rows in Library,
Manage, Manage folders, Theme, Advanced and About reuse the drawer's normal
and pressed menu-button vectors. Compose scales both rounded ends
proportionally and extends the straight middle to the row width.
The Launcher mode panel in Advanced uses the same upper-right gradient crop
as the Filter Enable pill, clipped to the panel's rounded outline.
Settings home category rows, the Rescan now shortcut, and the Launcher mode
panel draw their backgrounds at 90% opacity. Redesigned action rows within the
categories, including Customize and Reset all in the appearance screens, use
75% opacity. Buttons use the same background opacity while held. Foreground
labels and icons keep their existing opacity.

## Background settings redesign

The references under `screens/settings-screen/01-settings-redesigned-drop-down-collapsed.png`,
`02-settings-redesigned-drop-down-expanded.png` and `03-settings-customize-solid-colors.png`
replace the tabbed background selector. The supplied `drop-down.svg`, `customize-button.svg`
and `reset-all-button.svg` are imported as `settings_drop_down.xml`,
`settings_customize_button.xml` and `settings_reset_all_button.xml`. The two
action vectors keep the outlined Inter labels. Customize and Reset all use the
shared 500 × 95 edge-highlight artwork behind the labels in Background, Clock
and Divider.
Regenerate with `python3 scripts/import-player-assets.py --group settings-screen --asset STEM`
for each of those three stems. Existing radio and preset-gradient assets remain in use.
The Law preset appears directly below Modern and uses `assets/settings-screen/Law-gradient.svg`.
Regenerate it with `python3 scripts/import-player-assets.py --group settings-screen --asset Law-gradient`.
It exports to `drawable-nodpi/settings_law_gradient.png` at 1644 pixels wide to preserve
the SVG's transformed elliptical radial gradients, which Android vectors cannot represent.
Background preset lists scroll within the customization pane and show the shared
draggable scrollbar when their content overflows. Solid and gradient scroll positions
are remembered independently while navigating settings.
Capture the three references using `scripts/compare-main-player.py --screen settings-background`,
`--screen settings-background-expanded` and `--screen settings-background-solid`.

## Animated divider

`assets/animated-dividers/equalizer.json` is the supplied Lottie source, copied unchanged
to `app/src/main/res/raw/divider_equalizer.json`. Regenerate it with
`python3 scripts/import-player-assets.py --group animated-dividers` (no Inkscape needed).
The source is 312 × 40, 24 fps, 52 frames. Runtime applies a white color filter and
90-degree clockwise rotation without changing its timing or geometry. The reference is
`assets/animated-dividers/visualizer-animated-divider.png`. Use debug
`settings_preview=settings-divider-animated` to inspect the shared divider, then
long-press Back to inspect it on the player. The existing static-divider captures now
open the redesigned type selector; Customize opens the static preset rows.

Color line uses `assets/animated-dividers/Color-Line.json`, copied unchanged to
`app/src/main/res/raw/divider_color_line.json` by the same animated-dividers import
group (or `--asset Color-Line`). Its 400 × 4 canvas, original gradient colors, and
approximately 29.97 fps/60-frame timing are preserved. The shared renderer rotates
it 90 degrees clockwise at the pane boundary and uses its own 100:1 aspect ratio.
Its first frame has zero-width shapes, so it becomes visible as playback animates.

Wave uses `assets/animated-dividers/wave.json`. The same import group copies it unchanged
to `app/src/main/res/raw/divider_wave.json` (`--asset wave`). The renderer preserves its
3490 × 1000 aspect ratio, source colors and 30 fps timing.


## Onboarding library scan

`assets/library-scan-onboarding/library-scan-icon.svg` imports as
`scan_library_scan_icon.xml` with `python3 scripts/import-player-assets.py --group library-scan-onboarding`.
The progress/result panels reuse the shared collections buttons, bundled Inter,
and `welcome_loading` Lottie. The animation freezes on settled results.
Compare the full onboarding canvas with `scripts/compare-main-player.py --screen scan --install`
and `--screen scan-errors`; debug `welcome_preview=scan-cancelled` also shows cancellation.
Preview counts are isolated fixtures. Normal onboarding uses repository scan summaries.

## Years menu icon

`assets/menu-page/years-icon.svg` is imported unchanged as `menu_years_icon.xml`
with `python3 scripts/import-player-assets.py --group menu-page --asset years-icon`.
The supplied calendar is reused in Menu and the Years heading. No separate pressed
variant was supplied. Existing categories, labels, Back, Settings and shared controls
retain their assets and geometry. The two menu references are captured with
`--screen menu` and `--screen menu-years` in `scripts/compare-main-player.py`.

## Analog clocks

The [Classic source SVG](assets/analog-clocks/analog-clock01/analog-clock01.svg)
keeps the dial, center dot, and hands in a single Inkscape layer. Regenerate the
face and individual hand vectors with `python3 scripts/import-player-assets.py --group analog-clocks`.
Each output uses the source viewport. The app tints the artwork white and rotates
the hands around the center dot, accounting for their starting angles in the SVG.

The [Clear minimal source SVG](assets/analog-clocks/analog-clock-clear/analog-clock-clear.svg)
uses the same importer. Install Inter Medium before regenerating it so Inkscape
outlines the numerals in the supplied font. The importer removes clipped raster
fragments that only affect tick-edge color and exports the center dot separately.
The app uses the original colors and draws the center dot above the moving hands.

The [Detailed source SVG](assets/analog-clocks/analog-clock-detailed/analog-clock-detailed.svg)
uses Inter Medium and several transformed elliptical gradients. The importer
renders its fixed dial as a 1344px transparent PNG, at twice the reference
display size, to preserve the gradients and highlights. The moving hands
and center dot are separate vectors with the same viewport. The importer
preserves enclosing group transforms when it separates the dial and hands.

For future faces, use one clock SVG per folder with a shared layer and separate
objects labeled `dial`, `center-dot`, `hour-hand`, `minute-hand`, and, if present,
`second-hand`. Keep the rotation point at the center dot. Point each hand at
12 o’clock to simplify rotation. The app uses a fixed 10:30:15 in the debug preview.
Use `python3 scripts/compare-main-player.py --screen player-analog-clock --install`
to compare the shared analog layout with the player reference.
Add `--analog-style clear-minimal` or `--analog-style detailed` to capture that face
against the same layout reference.

## Folder filtering

The Filter Enable pill crops the Track Info panel's upper-right gradient to
its rounded outline. The pill shows a white fill while pressed. Regenerate the Filter vectors with
`python3 scripts/import-player-assets.py --group folder-filter`. Compare the Filter
surfaces with `scripts/compare-main-player.py --screen folder-filter-enabled --install`.
The same script accepts `folder-filter-disabled`, `folder-filter-active` and
`folder-filter-menu`. These screens use debug fixtures with separate preview state.


Import Podcast Mode assets with
`python3 scripts/import-player-assets.py --group podcast-mode`.
The script converts the supplied SVGs to vector drawables with their gradients
and outlined lettering. Compose draws the changing episode progress arc over
the imported in-progress icon.

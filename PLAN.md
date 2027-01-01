# Clocarmus — v1 plan

**Current implementation stage (2026-11-28): Real playback and lifecycle — in progress; browser and scanner performance revisions implemented.** Normal browsing uses the real local library and now connects to a process-owned playback controller with platform decoding, a media-playback foreground service, media-session controls, focus/output interruption handling, and atomic paused-restoration checkpoints. Reference previews retain demo fixtures. Genuine Shuffle now includes collection refresh, consumption/replay, durable collection history, linked queue/cursor recovery and virtualized Queue rows; general mixed-duplicate performance, full large-library acceptance, head-unit sleep autoplay and broader hardware acceptance remain pending. Shared library browsers now use lazy rows, All Tracks prepares sorting/search off the UI thread, and scanning uses batched persistence, four concurrent metadata readers and shared artwork caching without whole-file audio hashing. Physical Android 11 SD-card performance remains awaiting user testing. See [implementation contracts and limits](docs/compatibility-and-contracts.md) and [browser behavior and validation](docs/ui-transitions.md). Historical demo-stage validation notes below describe their original builds.

Historical visual-shell status: main player, menu, All Tracks, Artists, the three-screen Albums demo flow, Playlists browsing/management, the five-screen Genres flow, the main-player Manage playlists popup, the two-screen Folders demo flow, the fresh-start Splash screen, shared Track Options with next/stop scheduling and Track info, the main-player Queues/Track info button redesign, playback Queue management, and the Settings demo flow (035–045) are implemented on `headunit_a6`. Browsers use demo metadata with search, retained list state, selection, interactive fast scrolling, and the 15-second inactivity return after track selection. Artist Play all and Play album update the demo queue, disable shuffle, and return immediately. Shared album options support entry from Artists and an explicitly scoped Album Artist shortcut. Automatic marquees for overflowing music titles and metadata are implemented across the player and all eight track, artist, and album browsing panes. Welcome onboarding (046–050) is implemented with Android permission requests, persisted tree grants and exclusions, completion routing, and the centered Lottie loading animation (three seconds on black). Optional Launcher mode and the app drawer (051–052) are implemented with real Android app discovery and Home selection; the existing clock and player UI are reused. Real library and initial audio playback are connected; the remaining playback contracts and platform acceptance work are in progress.

## 1. Product and constraints

Build a personal-use, entirely offline music player for aftermarket Android car head units using Kotlin and Jetpack Compose. Deliver an installable APK, support Android 6.0 (API 23) and above, and require neither accounts, internet, cloud services, nor Google Play Services.

The first release is validated on an Android Virtual Device (AVD) with 100 tracks. Physical head-unit validation follows. Do not impose an artificial library import limit or claim large-library performance based on this initial test set. Prioritize reliable background playback, responsive discovery, and low/medium-powered devices. No deadline has been specified.

### Existing project baseline

The current project is a minimal Compose shell using package/application ID `com.example.clocarmus`. Preserve this identity. Repository configuration currently declares minimum SDK 23, compile/target SDK 35, Java compatibility 17, AGP 9.2.1, Kotlin Compose plugin 2.2.10, Compose BOM 2024.09.03, and Activity Compose 1.8.2. These are recorded configuration values, not a verified compatibility endorsement. Verify exact dependency versions and current official documentation before implementation; do not silently replace the user's stack or raise the minimum SDK.

## 2. Agreed interface and journeys

### Inactivity Screen Dimming

Agreed 2026-12-30 · Implemented.

- In Settings → Screen, place **Enable inactivity screen dimming** directly below **Disable buttons fade out in main player**. Default it to off for new and existing installations and persist the choice across restarts. The two preferences operate independently.
- After one minute of inactivity, fade a black overlay from transparent to 70% opacity over one second. Cover both panes, including the clock, across music and Podcast Mode, browsers, Settings, the app drawer and in-app popups. Playback continues normally.
- The first touch anywhere during the fade or while dimmed immediately removes the overlay. Consume that entire gesture through release or cancellation so it cannot activate a control, seek, change volume, scroll or dismiss a popup. The next gesture works normally.
- Restart the full one-minute interval after touch interactions, including wake gestures, swipes and drags. Defer dimming while a touch is held. Physical media-button input restores brightness and restarts the timer while performing its normal action. Clock updates, playback progress and automatic track changes do not reset the timer.
- Verify that the first tap over Pause restores brightness while playback continues, the second tap pauses, and a drag beginning on a dimmed slider leaves its value intact. Check that dimming returns after another minute of inactivity.

On API 23, live playback passed the two-minute dim and re-dim checks. The
wake tap preserved playback, the next tap paused, and a wake drag preserved
volume. Focused window and gesture tests ran on API 23 and API 29. On API 29,
the setting survived a restart, and an injected media Pause key woke the
dimmed Settings screen and paused playback. Captures and test logs are in
`build/validation/inactivity-dimming/`. Physical head-unit validation remains
pending.

### Podcast Mode

Agreed 2026-12-29 · Implemented. Provide a dedicated offline player for locally downloaded podcast audio. Use the [Podcast Mode mockups](design/screens/podcast-mode/) and [supplied SVG assets](design/assets/podcast-mode/).

#### Entry and library separation

- Add **Podcasts** beside Folders and Filter on the second [Menu page](design/screens/podcast-mode/podcast-mode-menu-screen.png). On first entry show [onboarding](design/screens/podcast-mode/podcast-mode-onboarding.png). **Select directory** opens Android’s folder picker. Scan one selected directory recursively, then open the Podcast Browser on **All** so the user can choose the first episode.
- Add **Podcast directory** under Settings → Library → Manage with actions to change the directory and rescan. Refresh automatically on app startup, Podcast Mode entry and storage reconnection.
- The [Podcast Mode menu shortcuts](design/screens/podcast-mode/podcast-mode-shortcuts.png) provide direct **Rescan now** and **Change podcasts directory** actions for the podcast folder. Back or tapping outside restores the main Podcast Mode menu.
- Keep podcast files out of the music library, including search, counts and playback collections. Automatically exclude the podcast subtree from overlapping music sources, including files previously indexed as music. Apply separation regardless of which folder was configured first. Preserve the files on disk.
- If the directory becomes unavailable, show an unavailable message and retain the session, progress, timestamps, playlists and queue. Reconcile on reconnection. Keep listening history and timestamps associated with their original files across directory changes so selecting an earlier directory restores them.

#### Mode switching and restoration

- Entering Podcast Mode pauses music and saves its exact session. Restore the previous podcast session paused, including the current episode, position, queue order and stop marker. Keep each mode’s playlists, playback history and session independent.
- The top-left Menu button opens the [updated Podcast Mode menu](design/screens/podcast-mode/podcast-mode-exit-prompt.png) with **Playlists** and **Exit Podcast Mode**. Use the supplied exit icon. Back returns to the podcast player. Exit immediately pauses and saves the podcast session and restores the paused music player with its queue, position, shuffle and repeat state. The menu replaces the earlier exit confirmation.
- Restore the last active mode on app restart. Apply the existing opt-in autoplay-on-start policy to that mode, including its previously-playing requirement. Explicit mode switches and storage reconnection restore paused.

#### Player and transport

- Match the [podcast main player](design/screens/podcast-mode/podcast-mode-main-screen.png), including its reduced control set, Podcast mode pill below the volume bar and dedicated blue background throughout the mode. Inherit the clock, divider, right-hand-drive layout, status bar and button-fading preferences. Reuse shared volume and seek behavior.
- Show the Title tag or filename including extension. For the station, use Artist, then Album Artist, then “Unknown”. Omit the episode date on the main player. Use embedded cover art when available and the supplied podcast placeholder otherwise.
- Show total episode duration as `HH:mm:ss` from one hour onward, with zero-padded hours. Show shorter totals as `m:ss`.
- Use the supplied 10-second rewind, Play/Pause and 30-second forward artwork. Map hardware Previous and Next, including headset and steering-wheel commands, to the same 10-second rewind and 30-second forward actions while in Podcast Mode.
- The info button opens the existing Track info panel for the episode. Place Podcast Browser below it. Use the other controls for playlist membership, Queue and timestamps as shown.

#### Podcast Browser and listening history

- Follow the [browser](design/screens/podcast-mode/podcast-mode-podcast-browser.png) and [empty state](design/screens/podcast-mode/podcast-mode-podcast-browser-empty.png). Provide **All**, **In-progress**, **Unplayed** and **Finished** tabs. Sort each by file modification date, newest first, with alphabetical title order for ties. Show modification date and duration in browser rows.
- Draw each episode’s progress circle from its saved position and duration, updating the current episode during playback. Use the supplied play icon for unplayed files, pause for in-progress files and check for finished files. Highlight the current episode as shown.
- Opening Podcast Browser from the player shows **All** and scrolls to the current episode. If the episode is absent or no episode is selected, start at the top.
- Save positions independently per file during playback and on pause, episode change, mode switch and shutdown. A started, unfinished episode belongs to In-progress. Reaching the end marks it Finished. Long-press offers **Mark as played** and **Mark as unplayed**. Marking unplayed resets the saved position.
- Tapping an episode immediately starts playback and returns to the podcast player. Resume in-progress episodes at their saved positions. Start unplayed and finished episodes at the beginning. Replaying a finished episode moves it back to In-progress.
- Build the queue from the selected tab’s displayed order before changing the episode’s status. Keep that order stable as episodes move between tabs. Advance through the queue automatically until it ends or **Stop after this file** takes effect.

#### Podcast playlists, Queue and file options

- Open podcast playlists from the Podcast Mode menu. Reuse Add to Playlists and local playlist management, including creation, membership changes and custom ordering. Maintain separate Favorites, Recently added, Recently played and custom playlists. Keep podcast playlists local, omit portable playlist discovery and export, and play in list order without Shuffle all.
- Reuse Queue behavior, including animated drag reordering, occurrence-specific actions, Play next and Stop after. In podcast options use **Podcast audio options**, **Stop after this file** and **File info** in place of the music labels. Reuse the existing information view and navigation. File info labels the artist, album and track number as **Podcast**, **Show** and **Episode number**, and omits total album tracks and composer.

#### Timestamps

- Match the [timestamp panel](design/screens/podcast-mode/podcast-mode-timestamp-panel.png) and [empty state](design/screens/podcast-mode/podcast-mode-timestamp-panel-empty.png). Keep a separate persistent list per episode. Show the used Timestamps icon on the podcast player whenever the selected episode has at least one saved timestamp. **New Timestamp** captures the current playback position while playing or paused. Sort chronologically and prevent duplicate entries within the same second.
- Tapping a timestamp seeks within its episode, preserves playing or paused state and keeps the panel open. Return to the podcast player after the shared inactivity interval, currently 15 seconds. Reset on interaction and suspend during deletion confirmation. The trash button asks for confirmation before removing the selected timestamp.

#### Acceptance

- Verify first entry, nested music-folder exclusion, new downloads, unavailable storage, reconnection and switching back to a previous directory. Check missing tags and artwork, all four browser tabs, status changes during playback and stable queue order.
- Switch both ways during playback and restart in each mode with autoplay off and on. Verify independent queues, positions, music shuffle and repeat, podcast playlists and timestamps. Exercise hardware skips, queue dragging, stop-after, paused and playing timestamp jumps, deletion cancellation, inactivity return and both pane arrangements.

The API 23 emulator exercised the native folder picker, first entry into All,
recursive import, missing-tag and artwork fallbacks, media-key seeks, timestamp
creation, deletion cancellation and inactivity return, exit back to the paused
music player, and paused restart in the right-hand-drive layout. Focused tests
on API 23 and API 29 cover cached music exclusion, disconnected storage,
reselecting an earlier directory, queue order and stop-after, timestamp
persistence and paused seeking, and previously-playing startup eligibility.
Physical head-unit and steering-wheel validation remain pending. Captures and
test logs are in `build/validation/podcast-mode/`.

### Drag and Drop to Reorder Pinned Dock Apps

Agreed 2026-12-28 · Implemented.

- Long-press a pinned icon in the dock to reveal **Drag and drop** directly below **Unpin**. Use the existing app options button style. Offer this action only when options opened from the dock.
- Selecting **Drag and drop** closes the options panel and replaces the app drawer Search bar with **Done**. Pause the drawer inactivity timer and disable app launches and the drawer menu throughout editing.
- Drag any dock icon directly. Lift it slightly and slide neighboring icons aside as it approaches. The icons slide back if the drag reverses. On drop, settle the icon into the nearest slot on the current page. Keep icons packed in one continuous order, four per page. Holding a dragged icon near the left or right dock edge turns pages in that direction, allowing several page crossings in one drag.
- Each drop previews the revised order. **Done** saves all moves together. The drawer Back button and Android Back discard all moves from this editing session. Both exits restore Search, normal drawer interactions and a fresh inactivity interval.
- Preserve saved component identities, including unavailable placeholders. Keep new pins at the end and close gaps after removal. Verify cross-page moves with nine pins, cancellation after several drops, persistence after Done and restart, and independent alphabetical grid order.

On `headunit_a6` (API 23), the nine-pin test crossed two page boundaries in each
direction, including a drag of an unavailable pin. It verified both Back
controls, Done, and the alphabetical app grid. The installed app stayed in
editing past the inactivity interval, restarted the timer after Done, and kept
the revised order after a process restart. Captures and test logs are in
`build/visual-comparison/dock-reorder/`.
The drag preview test also verifies that a neighboring icon moves before the
slot midpoint and slides back while the drag is still held.

### Portable Playlists on All Storage and Export Playlist

Agreed 2026-12-27 · Implemented. This replaces the USB-only discovery and creation rules in the December 26 feature.

- Discover and refresh `.m3u` and `.m3u8` files in every configured library folder, including internal storage, SD cards, USB drives and other supported Android storage providers. Apply the existing portable playlist playback, editing, recovery and confirmed deletion rules according to each provider’s permissions. Use storage-neutral labels and messages.
- Remove **Save to USB** from every Create Playlist dialog. Creation always makes a local playlist. Export is available independently of whether a USB drive is connected.
- In Playlists, long-press a custom playlist to see **Rename**, **Export playlist**, then **Remove**. Include **Export playlist** for Favorites and existing portable playlists. Exclude Recently added and Recently played.
- Open Android’s native create-document picker with the playlist name and `.m3u8` extension prefilled. Allow any writable destination the picker offers, including folders outside the library. Write an independent UTF-8 playlist file containing ordered track references only. Preserve repeated entries. Cancelling or failing an export leaves the original intact.
- Use relative paths from the exported file’s directory when resolvable. For tracks on another volume or when the picker provides no reliable relative path, preserve each track’s path relative to its own library folder. Explain that the matching folder structure and music files must exist beside the exported playlist. For example, `Music/Rock/Song.mp3` resolves under the folder containing the exported file.
- When a scan discovers an exported copy inside a library folder, list it separately alongside the original, even when their names match. Distinguish file-backed playlists with a small file icon. Subsequent edits to either copy are independent.
- Verify discovery and export with internal storage alone, a mixed-storage playlist exported to USB, and a rescan after exporting into a configured folder. Check the eligible long-press menus, picker cancellation and playback after recreating the relative folder layout on another device.

On `headunit_a6` (API 23), verified internal-storage discovery, picker cancellation,
and same-name files appearing as separate entries after a rescan. On `headunit_a10`
(API 29), exported a playlist containing internal and removable tracks to a
folder outside the library on the virtual removable volume. The Android 6
export resolved both repeated occurrences and started playback after copying
it and its folder layout to the Android 10 emulator. Desktop mpv also played
both exports from recreated layouts. All 39 focused instrumentation tests
passed on each emulator. Physical USB and head-unit validation remain pending.
Logs and captures are in `build/validation/portable-playlist-export/`.

The internal-storage follow-up verified a new export through Material Files on
`headunit_a6` and a repeated export through Android’s Downloads shortcut on
`headunit_a10`. Both exports used the actual destination folder to write
relative paths, and Downloads kept the `.m3u8` extension when numbering the
second copy. Logs and captures are in `build/validation/playlist-internal-export/`.

### Portable USB Playlists and Shuffle All in Playlists

Agreed 2026-12-26 · Implemented. Physical USB and head-unit acceptance pending.

#### Discovering and refreshing USB playlists

- Discover `.m3u` and `.m3u8` files throughout selected USB library folders during initial scans, startup, reconnection and manual rescans. List each file alongside local playlists in Playlists. Keep its identity tied to the source and file so matching display names can coexist.
- Treat the USB file as the source of truth. After a successful scan, reflect additions, removals and changes in order made on the PC, resolving newly scanned tracks in the same refresh. Update the existing playlist without creating a duplicate or interrupting the live playback queue.
- Resolve relative paths from the playlist’s directory. Support Windows and forward slashes and match drive-letter paths against the same USB’s accessible library folders independently of the assigned letter. Respect folder grants and exclusions. Leave ambiguous or inaccessible entries unresolved.
- Preserve file order and repeated tracks as distinct occurrences. Show missing tracks as unavailable, skip them during playback and retain their entries when saving unrelated edits. Resolve them again when they return. Local custom playlists retain their existing unique membership rule.
- Keep disconnected playlists listed as **Unavailable** and restore access on reconnection. Retain the last successful data through failed or incomplete scans and permission loss. Remove a listing when a successful scan confirms the file was deleted on the PC.

#### Creating and editing portable playlists

- Default to local storage when creating a playlist. Offer **Save to USB** in the existing creation flows. If multiple USB library folders are configured, let the user choose the destination. Create a UTF-8 `.m3u8` file at the top of that folder with paths relative to the playlist. Prevent accidental overwrites and limit additions to accessible tracks on the same USB.
- Support adding, removing and reordering tracks in writable portable playlists created on either the PC or in Clocarmus. Save edits back to the same file. Target individual occurrences for removal and reordering. Preserve unresolved entries and the file’s format.
- Keep discovery and playback usable with existing read grants. Obtain Android write access for portable playlist changes when needed. Handle denied access, conflicting PC edits and interrupted writes without silently overwriting changes or reporting a failed save as successful.
- **Delete** names the playlist file and asks for confirmation before deleting it from the USB. Explain that the music files stay on the drive. Cancel leaves the file intact. Remove the listing after successful deletion. Library reset and source removal leave portable playlist files intact.

#### Opening and playing playlists

- Tapping any playlist opens its track list. Retain existing individual track selection and playback behavior.
- Reuse the scrolling **Shuffle all** button from All Tracks above the first track in every portable and local playlist, including Favorites, Recently added and Recently played. Hide it when the playlist has no playable tracks. Each tap starts a fresh Genuine Shuffle session scoped to the playlist, enables shuffle, starts a random playable occurrence and returns immediately to the main player.
- Verify a PC-to-car round trip with added, removed, repeated and missing tracks, followed by edits in the car and playback on the PC. Check drive-letter changes, disconnect and reconnect, read-only access, failed saves, cancelled and confirmed deletion, and shuffle scope for each playlist type.

On `headunit_a10` (API 29), a virtual removable volume exercised Android’s folder
picker, read-only grant, grant cancellation and upgrade, unmount and remount, a PC
drive-letter change, and a PC edit referencing a track added in the same scan.
Clocarmus saved edits in place and created an M3U8 that desktop mpv played in order
with both duplicate entries. Cancelling deletion kept the file, and confirming
deleted the playlist while leaving the music files on the volume.
The 43 focused instrumentation tests passed on both API 23 and API 29. Captures
and test logs are in `build/validation/portable-playlists/`. The shared Shuffle all
control was compared on `headunit_a6` (API 23).


### App-Wide Scrollbar Redesign with Proportional Pills

Agreed 2026-12-26 · Implemented.

- Apply the redesign to every existing scrollbar, including library browsers, Queue, Settings, Track info and Add to Playlists. Make the track invisible and show only a slim white pill with fully rounded ends. Follow the [mockup](design/screens/scroll-bar-design/scroll-bar-design.png) and use the [new pill artwork](design/assets/track-menu/scroll-pill-new.svg).
- Size each pill’s length in proportion to the visible fraction of the content, with a minimum length for easy dragging. Preserve the rounded ends at every length. Keep the pill visible while idle whenever content overflows. Hide it when all content fits.
- Preserve each scrollbar’s existing interactions. Keep the full touch area, drag grab offset, tap-to-jump behavior and alphabetical indicator wherever supported. Verify that the pill reaches both ends of the track on short and long lists.

Compared Add to Playlists with the supplied mockup and checked the shared pill
in All Tracks, Queue, Settings and Track Info on `headunit_a6` (API 23).
The six-row drag and 10,000-row jump tests reached both ends of their lists.
The menu paging test failed at the same Years swipe on the original build.
Captures and test logs are in `build/visual-comparison/scrollbar-redesign/`.

### Mute Icon in the Shared Volume Bar

Agreed 2026-12-26 · Implemented.

- Show the white mute icon everywhere the shared volume bar appears whenever Android’s media stream is muted or its volume is zero. Respond to slider drags, Android controls, hardware buttons and steering-wheel controls that change the media stream.
- Keep the speaker body at exactly the same visible size and position in both states. Replace the sound waves with the × and render the entire muted glyph in white. Align the visible artwork despite the different SVG canvas sizes. Use the [mute asset](design/assets/main-player/audio-mute.svg) and [normal speaker](design/assets/shared/volume-slider-icon.svg).
- Switch icons immediately based on the actual media state, independently of the slider fill animation. Restore the normal icon as soon as the stream is unmuted and volume is above zero. Use no crossfade. Preserve the slider’s existing gestures and volume adjustment behavior.

On `headunit_a6` (API 23), checked the player and Menu with the emulator's
volume-mute key and dragged the player slider to and from zero. The focused
volume and rendering tests passed on API 23 and API 29. Captures are in
`build/visual-comparison/shared-volume-mute/`. Physical steering-wheel controls
remain unverified.

### Shuffle All in All Tracks

Agreed 2026-12-22 · Implemented.

- Place **Shuffle all** above the first track in the All Tracks list. The button scrolls with the tracks. Follow the [mockup](design/screens/track-screen/track-screen-shuffle-all-button.png) and use the [supplied button artwork](design/assets/track-menu/shuffle-all-button.svg).
- Size the shared button in All Tracks and playlist details using the supplied artwork's aspect ratio at the existing button height and horizontal center.
- While pressed, use the same orange fill as **Close**. Restore the resting artwork on release or cancellation.
- Use the full All Tracks collection within the active library filters. When a search is applied, limit playback to matching results. Hide the button whenever the current scope contains no playable tracks, including zero matches.
- Every tap replaces the queue with a fresh Genuine Shuffle session for that scope, even when shuffle is already enabled. Enable shuffle, start playback immediately from a randomly chosen playable track and return directly to the main player without waiting for the browsing timeout.

Compared the button with the supplied mockup on `headunit_a6` (API 23).
Verified the orange pressed fill, drag cancellation, and release on the same emulator.
Regression coverage includes scrolling, applied search, zero matches, folder
filters, repeated taps, and canceling pending preparation with Pause.
All Tracks computes Shuffle All eligibility with the background browser results.
The button uses results from the current query and track list, while the browser
can retain the previous rows until updated results arrive.

### Add to Playlists and Track Info Panel Redesign

Agreed 2026-12-18 · Implemented. Follow the [redesign mockup](design/screens/track-collections/re-design/track-collections-redesign.png) and use the [supplied SVG assets](design/assets/track-collections/redesign01/).

- Apply `panel.svg` to Add to Playlists from both the main player and Track Options, and to the Track Options and Track info panels wherever they open. Fit the artwork to each panel’s existing bounds. Preserve its contents, scrolling, actions and navigation.
- Use `button-unpressed.svg` and `button-pressed.svg` for **Create playlist** above Add to Playlists and every existing pill-shaped **Close** button across the app. Restore the resting artwork on release or cancellation. Keep plain-text dialog actions and other pill labels such as **Copy address** in their existing styles.
- Fit the shared `panel.svg` artwork to the app drawer search panel as the keyboard opens and closes. Use a white search field with black text, placeholder, and caret. Align the input and placeholder to the left and center them vertically. Above the search field, **Clear** and **Close** share artwork proportioned to their 380 × 79 bounds and turn orange while pressed.
- For the main-player button to the right of the volume slider, use `playlist-button-toggle-on.svg` while the panel is open and `playlist-button-toggle-off.svg` when it is closed for a track without playlist membership. Use a 131.25-unit touch target for both and render their artwork at 94.08% of the shared button artwork size. When closed for a track saved to Favorites or a custom playlist, show the existing membership indicator at 109.2 grid units.
- Use `track-options-button.svg` for the six actions inside Track Options. Preserve the white pressed fill, dark pressed label, and muted disabled labels.
- Limit the visual changes to these panel backgrounds and buttons. Reuse the existing shared controls and surrounding UI shown in the mockup.

Compared with the redesign on `headunit_a6` (API 23). Checks covered both
panel entry points, scrolling, playlist creation, all three playlist button
states, press cancellation, and Close navigation. Captures are in
`build/visual-comparison/track-panel-redesign/`.

### Cancel Search on Filtered Browser Screens

Agreed 2026-12-13 · Implemented.

- On every browser screen that uses the **Show all** search dialog, show a **Cancel search** pill whenever a nonblank query has been applied. This includes searches with zero matches and searches where every item matches. Typing a draft only affects the pill once the user applies the search.
- Center the pill with its circled × below the screen title and above the results or empty message. Use the mockup for this control and retain the existing shared screen elements. See the [Cancel search reference](design/screens/search-screen/search-cancel-search.png).
- Tapping the pill immediately performs the existing **Show all** action on the current screen. Clear the query, restore the full list within the current collection, and hide the pill in the same interaction. The Search icon and the dialog’s **Show all** action remain available.
- While pressed, the pill turns white with a black label and circled ×.

Compared the All Tracks pill with the mockup on `headunit_a6` (API 23).
Browser checks covered dismissed drafts, zero matches, all items matching,
and clearing a nested search while retaining the parent query. Captures and
test logs are in `build/visual-comparison/cancel-search/`.

### Animated Drag Reordering in Queue and Custom Playlists

Agreed 2026-12-11 · Implemented.

- Use the same drag interaction in Queue and in a custom playlist’s Reorder mode. Start from the six-dot Queue handle, which both screens show on the left. The whole row follows the finger vertically from the point where it was grabbed. Keep its size and add a subtle lift shadow. Keep the current row’s playback highlight and indicator visible in both screens throughout the gesture.
- When the dragged row’s center crosses a neighboring row’s midpoint, slide that neighbor smoothly into the vacated space. Reverse the movement when the user drags back across the midpoint. Holding the row near either edge of the list scrolls toward that edge, allowing a move across several screens in one gesture.
- Preview the order during the drag. On release, settle the row into the gap, remove the shadow and apply the move once. Cancelling discards only the current preview. Preserve earlier drops and any intervening playback changes.
- A Queue drop updates the playback sequence using the exact dragged occurrence, including when a track appears more than once. Preserve the current occurrence, playback position, playing or paused state and existing shuffle and scheduling rules.
- A custom playlist drop saves its order immediately. **Done** exits Reorder mode. It uses the same centered pill as **Cancel search**, below the playlist name and above the tracks, with the [circled check icon](design/assets/playlists-screen/done-icon.svg). Editing the playlist preserves any active playback queue created from it.

Compared the Queue and custom playlist screens on `headunit_a6` (API 23), including
the lifted playback highlight and settled order. Emulator checks on API 23 and
API 29 covered midpoint reversal, cancellation, duplicate occurrences, playback
continuity, multi-screen edge scrolling and playlist persistence. Captures and
test logs are in `build/visual-comparison/animated-reorder/`. Physical head-unit
validation remains pending.

### Settings Categories and Rescan Shortcut

Agreed 2026-12-10 · Implemented. This redesign supersedes earlier Settings navigation and layout descriptions. Use the [Settings mockups](design/screens/settings-screen/re-design/) and [Settings SVG assets](design/assets/settings-screen/).

- Replace the scrolling Settings home with six category rows in this order: **Library**, **Playback**, **Screen**, **Theme**, **Advanced**, **About**. Match each category or destination icon between its entry button and its screen heading. Category rows turn white with dark text and icon while pressed. Within a category, use a trailing chevron for rows that navigate to another screen. Reuse the shared Back button, audio slider, transport controls and pane transitions. Back returns through the category hierarchy, and holding Back retains the shortcut to the player.
- On Settings home, place the shortcut button to the right of the slider. Tapping it shows its active artwork, changes the heading from **SETTINGS** to **SHORTCUTS** and replaces the categories with **Rescan now**. Tapping it again, pressing Back or tapping outside dismisses the shortcut and restores the **SETTINGS** heading and categories. **Rescan now** starts the same full-library scan as the Library action and opens the existing scan-status dialog. Closing the dialog after a shortcut scan returns to the categories.
- **Library** contains **Rescan now** and **Manage**. Manage opens a screen with **View scan status** and **Manage folders**. View scan status displays the current scan status. Manage folders places **Add folder** and **Exclusions** above the **Added folders** list. Each folder has its own outlined card showing its name, location and three actions. **Remove** uses the existing removal confirmation, **Rescan** rescans that source, and **Permissions** opens the existing grant-access-again flow. Keep **Reset all (remove all libraries)** below the cards with its existing confirmation.
- Manage folders retains its scroll position when returning from another Settings page. Overflowing folder names and locations can marquee while their card intersects the viewport, including partial visibility.
- **Playback** contains the existing autoplay toggle. **Screen** contains **Show status bar**, **Hide 'Year' from main-player screen**, and **Disable buttons fade out in main player**, followed by a divider and **Change to right-hand drive (RHD)**. **Theme** links to the existing **Background**, **Clock**, and **Divider** screens. Preserve saved preferences, their defaults and the existing customization flows.
- **Advanced** contains **Launcher mode**, its description, the Home status, **Open Home app options**, and the existing **Open app after boot** setting. Show a green check with “Clocarmus is default home” when Android reports Clocarmus as the default Home app. Otherwise show the × with “Clocarmus is not default home”, including when Launcher mode is enabled but another Home app is selected. **Open Home app options** invokes the existing Choose Home app action in either state. Refresh the status on return from Android and preserve the existing boot-option and pending-disable behavior.
- **About** displays the app version and retains its existing destinations.

Compared the Settings screens and category pressed states on `headunit_a6` (API 23). Navigation and rescan checks passed on `headunit_a6` and `headunit_a10` (API 29). On API 29, changing Android's default Home app refreshed the Advanced status on return, and the shortcut worked with right-hand drive enabled. Captures are in `build/visual-comparison/settings-categories/`. Physical head-unit validation remains pending.

### Empty App Drawer Dock and Unavailable App Placeholders

Agreed 2026-12-10 · Implemented.

- With zero saved pins, show **No pinned apps** centered horizontally and vertically in the usual rounded dock, including while the drawer menu is open. Keep the dock at its usual size and hide its page dots. Pinning the first app replaces the message with its icon. Removing the last pin restores the message. See the [empty dock reference](design/screens/app-drawer/re-design/app-drawer-redesign-no-pinned.png).
- Show one placeholder icon in the saved position of each temporarily unavailable pinned app, even when every pin is unavailable. Count each placeholder toward the four pins per page and the page dots. Restore the app icon in place when the app becomes available again.
- Tapping a placeholder shows **App unavailable**. Long-pressing it offers **Unpin**. Choosing Unpin removes that saved pin.
- Saved component identities and their order remain in `drawer_pins` (`components_v1`). Package availability changes refresh discovery. While the drawer catalog is active, a full package removal clears that package's pins. See [Android package broadcast documentation](https://developer.android.com/reference/android/content/Intent#ACTION_PACKAGE_FULLY_REMOVED).

Compared the empty dock with the reference on `headunit_a6` (API 23). Checks on `headunit_a6` and `headunit_a10` (API 29) covered the first pin and last Unpin, placeholder paging with the menu open, the tap message, Unpin persistence, page clamping, and real package disable, re-enable, update, and uninstall events. Captures are in `build/visual-comparison/empty-drawer-dock/`. Physical head-unit validation remains pending.

### App Drawer Redesign and Horizontally Paged Dock

Agreed 2026-12-09 · Implemented. This design supersedes the earlier drawer layout, Search icon placement, six-pin limit and related acceptance checks. Follow the [drawer reference](design/screens/app-drawer/re-design/app-drawer-redesign.png) and [active menu reference](design/screens/app-drawer/re-design/app-drawer-redesign-menu-active.png). Use the [supplied SVG assets](design/assets/app-drawer/app-drawer-redesign/).

- Place the Search bar at the top and use `search-bar-redesign01.svg` behind its magnifier and label. Tapping anywhere on it opens the existing app search dialog. Place the drawer menu button immediately to its right and show its active artwork while the menu is open.
- Opening the menu replaces the alphabetical app grid and its page indicator with two actions. **System settings** opens Android Settings using the existing external-launch behavior. **Refresh apps** runs the existing refresh and returns to the grid. Retain the current drawer page where possible, clamping it if the refreshed list has fewer pages.
- Tapping the active menu button, pressing Back or tapping anywhere outside the menu dismisses it and restores the same drawer page. An outside tap on an interactive control also performs its usual action. In particular, Search opens its dialog in one tap and dismissing the dialog returns to the grid. The dock stays visible and accepts taps, long-presses and horizontal swipes while the menu is open.
- Show smaller app icons with names in four columns and three rows, up to twelve apps per page. Preserve alphabetical ordering, vertical drawer paging, the existing drawer page indicator behavior and app long-press actions.
- Keep the dock below the grid across drawer pages. Remove the Pinned heading and pin glyph. Show up to four unlabeled app icons per horizontal dock page in a single fixed-height row. Show a dock page indicator only when more than four pins are saved. The December 10 follow-up specifies the empty dock and placeholder states.
- Remove the saved-pin limit and its message. Preserve existing pins, saved dock order, alphabetical copies and shared Pin/Unpin state. Verify persistence beyond six pins and independent dock paging across at least three pages.

Validated on `headunit_a6` (API 23) with nine pins added through the UI and three dock pages swiped with the menu open. Checks covered restart persistence, shared Unpin state, Back and outside-tap dismissal, one-tap Search, refresh page preservation and clamping, and right-hand-drive placement. On `headunit_a10` (API 29), nine saved pins loaded in order, and Unpin persisted after restart. Captures are in `build/visual-comparison/drawer-redesign/`. Physical head-unit validation remains pending.

### Hide 'Year' from main-player screen

Agreed 2026-12-09 · Implemented.

- In Settings → Screen, place a toggle labeled **Hide 'Year' from main-player screen** directly below **Show status bar**. Default it to off for new and existing installations. Save the choice across app restarts.
- With the toggle off, show the track’s year beneath the album name. With it on, hide the entire Year line on the main player, including the “Unknown year” fallback.
- Keep the artist and album at their current positions and preserve the existing long-press area for artist options. Other screens continue to display and use Year metadata as before.

Validated on `headunit_a6` (API 23). Checked the setting across a process restart, both tagged and unknown year visibility, and the artist-options long press with Year hidden. Captures are in `build/visual-comparison/hide-player-year/`.

### Menu Screen Redesign and App-Wide Back Icon

Agreed 2026-12-08 · Implemented. Use the [Menu redesign](design/screens/menu-screen/redesign/menu-screen-redesign.png) for the Menu header icons, category row spacing and page indicator position.

- Use the [shared Back arrow](design/assets/shared/back-button-new.svg) in the same header position on every screen and popup that shows a Back button. Center the arrow at x=143 on the reference grid, aligned vertically with the volume slider. Preserve its accessible name, touch target size, tap destination and long-press return to the main player.
- Move Settings from below the categories to the right of the volume slider on both Menu pages. Use one gear icon with the accessible name “Settings” and no visible label. Tapping it opens the existing Settings screen. Use the [new Settings icon](design/assets/menu-page/settings-button-new.svg).
- Center the browser Search controls and the Search icon in Track Options at the same reference-grid position as the Menu Settings gear in their respective panes. Set Search artwork width and height to 66% of their original size and retain the existing touch targets. The [December drawer redesign](#app-drawer-redesign-and-horizontally-paged-dock) specifies the drawer Search bar.
- Show both new icons in white at rest and the shared control orange while pressed. Restore white on release or cancellation.
- Increase the vertical spacing between category rows. Preserve the existing icons, labels and order. Page one has All tracks, Artists and Albums across the top, with Playlists, Genres and Years below. Page two has Folders and Filter across the top.
- Center the two page dots in the former Settings position below the categories. Preserve swipe navigation, tappable dots and the selected-page indication.
- Reuse the volume slider at its existing bounds and retain the shared transport controls, clock pane and proportional landscape layout.

Validated on `headunit_a6` (API 23). Both Menu pages were captured, and checks covered swipes in both directions, tappable dots with a selected-page accessibility state, Settings entry and page restoration, orange press feedback, cancellation, and long-press Back navigation before release. Captures and navigation test results are under `build/visual-comparison/menu-header-redesign/`. Physical head-unit validation remains pending.

### Clip Volume and Seek Fills to the Rounded Track

Agreed 2026-12-07 · Implemented. This visual fix applies wherever the shared volume and seek sliders appear.

- At zero volume or zero playback progress, the active fill is empty. Show the white mute icon at zero volume.
- Just above zero, show only the part of the white fill’s rounded tip that falls inside the pill-shaped track. As the value increases, the sliver grows into the rounded fill. Keep the white fill inside the track outline throughout playback and dragging. See the [slider redesign](design/screens/main-player-screen/redesign/slider-redesign.png).
- Verify both sliders at zero, just above zero, midrange and maximum. Check the curved left edge as each slider returns to zero.

Draw the small sliver from the two visible arcs. Intersecting the rounded paths with `Path.op` caused a native graphics crash on API 23.

The rendering regression test passed on `headunit_a6` (API 23) and `headunit_a10` (API 29).

### Main Player and Shared Playback Controls Redesign

Agreed 2026-12-07 · Implemented. This reference supersedes earlier player layouts wherever controls have moved or changed. Use the artwork bounds, metadata spacing, button centers and slider positions from the [main player redesign](design/screens/main-player-screen/redesign/ui-redesign.png).

- Use the six-dot Menu glyph on the main player and center it at (139, 106) on the reference grid, aligned with the controls below it. Scale the glyph proportionally to 54.72% of the Back button's visible height and use the shared orange pressed color. Use the same volume slider bounds on the player, menu, and other playback panes, starting at (283, 61) with a size of 434 × 83. Center the main player's Manage playlists button vertically on the volume slider. These header positions take precedence over the redesign image.
- Preserve the proportional landscape split and existing right-hand-drive pane swap. In the player pane, arrange Track info, Rewind 10 seconds and Repeat down the left side of the artwork at x=139 on the reference grid. Arrange Manage playlists, Queues, Notifications and Shuffle down the right at x=861 so the columns are equally spaced from the artwork. Remove the on-screen Forward 10 seconds button and its touch target.
- Use the [Add to Playlists redesign sizes](#add-to-playlists-and-track-info-panel-redesign) for the Manage playlists button.
- Center Track info at y=233, Queues at y=223, and both Repeat and Shuffle at y=554 on the reference grid.
- Size the Rewind 10 seconds button at 85.5 grid units.
- Use `play-button01.svg` and `pause-button01.svg` for the centered Play and Pause buttons. Both show a white circle with a transparent symbol that reveals the player background. While held, the circle changes to the shared orange and the cutout continues to show the background. Give them a touch target slightly larger than the visible circle. Bring Previous and Next inward to the reference positions. Use this shared transport layout wherever playback controls appear, including browsers, settings and overlays.
- Match the white circles for Repeat one and Repeat all to the size of the active Shuffle circle.
- Below Queues, show the crossed-out bell at 40% opacity while idle. It ignores taps and exposes no click action. When Folder Filter is enabled, replace the bell with the Filter on icon at full opacity and 127.05% of the idle icon's size. Tapping it opens the existing Folder Filter screen. Both states dim with the other controls on inactivity. Disabling Filter restores the idle bell. Remove the old Filter icon and touch target beside Play/Pause on every screen. The notification position on the main player is the sole location for this indicator.
- Draw both pill track backgrounds in white at 30% opacity, matching version 1.0.8. Keep the solid white active fills with rounded ends and retain the volume speaker glyph. Move seek slightly upward with the time labels above it and remove its separate visible thumb. Apply the styling everywhere these sliders appear. Preserve drag target sizes, drag-only gestures, live volume changes and seek preview with commit on release.
- Build and compare the main player with the redesign on `headunit_a6`. Check both Play/Pause states and whole-circle press feedback, idle and active notification taps before and after dimming, and slider dragging near both ends. Check a browser and Settings for consistent shared controls and removal of the former Filter shortcut.

Validation on `headunit_a6` (API 23, 1280×720) covered both Play/Pause states and press feedback, slider endpoint drags, both notification states before and after dimming, and the shared controls in All Tracks, Settings, and Track Info. The debug build, compatibility verification, lint, 257 JVM tests, and three Filter navigation tests passed. The opt-in shuffle scalability benchmark was skipped. Captures are in `build/visual-comparison/shared-playback-redesign/`. Physical head-unit validation remains pending.

### Design

Use `design/01-main-player.png` as the primary reference, the remaining screen mockups for flows, and `design/design-system-ref.png` for styling. Final name: **Clocarmus**. Use the supplied logo assets and Inter typography; confirm font asset availability and licensing before bundling.

- Landscape-only, fixed 50/50 left/right division across supported landscape sizes. Full-screen by default; the opt-in status-bar setting applies during normal use, while splash/onboarding remain full-screen.
- Left side: album artwork, title, artist, album, year directly below album, playback controls, progress, volume, shuffle, repeat, and Rewind 10 seconds. Browsing/settings replace left-side content.
- Right side by default: persistent day, digital clock, and date during normal app use, including browsing/settings. Settings > Screen > Change to right-hand drive (RHD) swaps the clock to the left and the player/browsers/settings/panels to the right, preserving the split and centered divider styles. Splash and onboarding follow their separate full-screen mockups.
- Retain previous, play/pause, and next controls across browsing/settings, as shown.
- Keep the screen awake while the app UI is visible, even when paused; do not hold the display awake from the background.
- Background choices: Solid colors Default (black), Indigo, Coffee, Grey, and Gradients Default, Modern, Law, Potion, Lava (updated reference 038). Preserve readable white controls/text. Embedded album-art backgrounds are specified below; arbitrary background images remain out of scope.
- Configurable 12/24-hour time, default 12-hour. Date remains fixed at DD-MM-YYYY; additional date formats are deferred.
- English-only interface; preserve music metadata in its original language.

### Long-press Back to main player — implemented in the demo

- Long-pressing the top-left in-app Back button returns directly to the main player from every screen or popup where that button is displayed, dismissing the open popup stack.
- Ordinary taps retain each screen's existing Back hierarchy. Android system Back remains unchanged. The shortcut does not add Back buttons where none currently exist.
- Use the platform's normal long-press threshold. Navigate once when that threshold is reached; releasing the finger must not also trigger the ordinary Back action.
- Preserve the current track, playback position, queue, shuffle/repeat settings, and playing/paused state. This is navigation only and must not restart or pause playback.
- Cancel unsaved text input and dismiss unfinished prompts. Retain changes already applied immediately, including playlist membership; do not implicitly submit an unfinished edit.
- Preserve browsing location, selection, query, and scroll state according to each section's existing restoration rules. Do not introduce a separate restoration policy for this shortcut.
- Cancel any pending browsing-return timer when returning home. Restore the main-player controls to full opacity and follow the existing fading/reset rules.
- Implemented through the shared Back asset button using Compose `combinedClickable`, with a “Return to main player” accessibility action. Unfinished playlist state is cleared before the existing browser state holder saves it. Held fingers defer the player fade countdown until release.
- Validation: `assembleDebug`, all 88 unit tests, and `lintDebug` pass (0 lint errors). API 23 (`headunit_a6`) checks cover all seven browsing sections, nested Track Options/collections, ordinary tap/system Back hierarchy, navigation before release with no extra release tap, and preserved paused state. Artifacts: `build/visual-comparison/back-shortcut/`. Physical-head-unit validation remains pending.

### Long music titles — implemented

- Apply automatic marquee scrolling only when text exceeds its available label width. Text that fits retains its existing alignment and stays still; overflowing text remains on one line at its original font size.
- Cover all nine reference screens: main player (`01`), All Tracks (`03`), Artists list/options/tracks/albums (`04`–`07`), and Albums list/options/tracks (`08`–`010`). Scroll the player's track, artist, and album labels; browser row titles and metadata subtitles; and artist/album context headings, including combined `Album by Artist` headings.
- Pause for 1.5 seconds before the first scroll and between subsequent loops; repeat continuously without requiring focus, selection, or playback. Changing the label text restarts from its beginning with a fresh pause.
- Clip scrolling text to its label viewport so it stays clear of row playback indicators and the clock. Preserve existing selection colors, font sizes, navigation, and touch actions.
- Reuse the opt-in marquee in `PlayerLabel`, backed by Compose `basicMarquee`. Speed is `size × 0.8` dp/second and the gap between copies is `size × 1.5` dp, where `size` is the label's scaled font-size value.
- Include this selectable demo-library entry in All Tracks, Artists, and Albums to exercise the flows and all three player labels:
  - Artist: Bartholomew Quillfeather-Ashworth & The Interdimensional Orchestra
  - Album: The Unabridged and Occasionally Contradictory Chronicles of Seventeen Thousand Midnight Trains
  - Track: Departing From a Station That Was Demolished Before It Was Ever Built
- Validated on `headunit_a6` (API 23): long player labels, browser rows, and context headings animate while short rows remain stationary. `assembleDebug`, all 38 unit tests, and `lintDebug` passed; animation was checked on the emulator separately from the unit suite.

### Main player redesign — Queues and Track info buttons — implemented in the demo

Reference: `design/033-main-player-redesign.png`. This reference supersedes older mockups for the new main-player buttons and shared transport/time-label positions.

- Add Queues below the left −10-second button and Track info below the right +10-second button, flanking the album artwork. Use `design/assets/main-player/queue-button.svg` and reuse `design/assets/shared/info-icon.svg`.
- Keep Queues visible but disabled until the planned Queue screen below is implemented; then enable it even for an empty queue.
- Main-player Track info opens the existing read-only panel for the currently selected track, whether playing or paused. Disable the entry when no track is selected.
- Capture the selected track ID when opening; keep that target fixed if playback advances or transport controls change the playing track. Reuse all existing tag formatting, cached/unavailable handling, scrolling, and read-only behavior.
- For entry from the main player, Close and Back return directly to the main player. Entry from Track Options continues returning to Track Options. Carry the entry destination explicitly; do not introduce a synthetic Track Options level for main-player entry.
- Keep the new buttons covered/noninteractive while the info panel or other player overlays occupy their area. Suspend fading while the panel is open and restore full visibility with the existing timer reset on close.
- Align Previous and Next below the seek bar with its left and right ends respectively; retain centered Play/Pause. Apply these shared transport positions everywhere transport controls already appear, including browsers and popup flows.
- Move elapsed time and total duration above the seek bar, aligned to its respective ends, on every screen that already displays these labels and the seek bar. Do not add seek bars to screens that do not have them.
- Preserve top Menu, volume, and Manage playlists controls, the fixed 50/50 split, and the clock pane. Existing transport actions and drag-only slider behavior remain unchanged.
- Add both new buttons to the existing inactivity fading group, using the same timing, opacity, animation, and touch restoration. Preserve disabled styling and semantics when fading Queues or a Track info button without a target.

Validation: `assembleDebug`, all 94 unit tests, and `lintDebug` pass (0 lint errors, 39 warnings). API 23 (`headunit_a6`, 1280×720) checks cover disabled Queues, disabled Track info without a selection, playing/paused entry, fixed nonempty tags after Next, scrolling through Publisher, Close/app Back/system Back/held Back, retained Track Options parent, hidden-control exclusion, collections coverage, both new buttons fading/restoring together, clock-touch restoration, and panel fade suspension/close reset. Original emulator preferences were restored after interaction checks. Captures and local interaction scripts are under `build/visual-comparison/player-redesign/`. Physical-head-unit and real-playback validation remain pending.

### Main-player inactivity fading

- Menu, Manage playlists, Shuffle, Repeat, Rewind 10 seconds, Queues, Track info, and the bell/Filter indicator fade. The optional Launcher-mode drawer button joins this group when visible (nine controls with Launcher mode enabled, otherwise eight). All other elements retain their normal appearance.
- While the main player is active, 10 seconds without touch starts a 500 ms animation from 100% to 20% opacity, regardless of whether music is playing or paused.
- Apply opacity to each control's existing appearance, including inactive Shuffle/Repeat styling; preserve active/inactive distinctions, hit areas, and accessibility semantics.
- Touch anywhere on the player, including the clock pane, immediately restores all visible fading-group controls to full opacity. The same touch still performs its normal button or slider action; do not consume it merely to restore visibility.
- Keep controls fully visible while any finger remains down. Start a fresh 10-second countdown when the last finger lifts, including after holds, drags, or multi-touch gestures.
- Hardware/media buttons, physical volume keys, clock updates, playback progress, and track changes do not reset the countdown.
- Suspend and reset fading while another screen or dialog is active or the app is backgrounded. Returning to the active player, including dismissing a dialog, restores full opacity and starts a fresh interval.
- Keep this timer independent of the browsing-to-player return timer below. Its state is transient and is not persisted across screen recreation.
- Keep static reference-preview mode fully opaque for deterministic mockup comparisons.

### Drag-only seek and volume sliders — implemented in the demo

Implemented in the shared slider component, replacing tap-to-coordinate interaction on the player and browsing screens. Seek previews are separate from the committed demo position; Android media volume changes continuously. Real playback-service seeks remain pending with audio playback. Tracks without a known positive duration, or unavailable tracks, cannot scrub; the main reference track now declares its existing 225-second demo duration.

- Neither slider changes value on pointer down, a tap, a stationary hold, or movement below the horizontal drag threshold. Use the platform touch-slop threshold to distinguish an intentional horizontal drag from finger jitter; vertical-only gestures do not adjust values.
- A drag must begin within the slider's current thumb/endpoint hit area. Starting elsewhere on the bar and later crossing that area must not activate adjustment.
- Use a generous invisible hit target without expanding the visible artwork. Implementation default: at least 48 dp wide and high, or the visible seek thumb size if larger, centered on the current thumb/fill endpoint and constrained to the slider's bounds. Keep it reachable at minimum and maximum values.
- Capture the value and pointer location at gesture start. Once horizontal drag is recognized, apply horizontal displacement relative to that starting value; never snap to the initial touch coordinate. Preserve the finger's grab offset and clamp values to the slider range.

#### Track seek bar

- Require dragging from the filled bar's endpoint hit area. During a valid drag, show the preview position through the filled progress and elapsed-time label, without issuing playback seeks.
- On normal release, commit the preview position with one seek. Keep the current playing/paused state; dragging does not implicitly pause or resume playback.
- On gesture cancellation, discard the preview and display the actual playback position without seeking. If the selected track changes during the gesture, cancel it rather than applying an old preview to a new track.
- Do not allow scrubbing without a valid seekable track/duration. Preserve Rewind 10 seconds and intentional accessibility progress adjustments. The drag-only requirement applies to pointer interaction.

#### Volume slider

- The filled bar's endpoint is the invisible drag target, using the generous hit area above.
- Update Android media volume continuously after a valid horizontal drag begins, giving audible feedback. Do not defer volume changes until release, and do not adjust volume merely because the pointer touches the bar.
- Route volume buttons to media volume while Clocarmus is in the foreground, including during pause. Animate the fill over 160 ms when Android reports an external media-volume change. Start from the current fill position if another hardware step arrives mid-animation. In-app drags move the fill with the finger and apply Android volume steps immediately.
- On cancellation, retain the last applied volume; do not unexpectedly revert an audible adjustment. Preserve hardware volume keys and intentional accessibility progress adjustments.

#### Shared interaction rules

- Maintain existing inactivity observation: touching/holding a slider still restores player-control visibility and prevents fading while contact remains, even when the touch does not qualify as an adjustment.
- Track only the initiating pointer for the gesture; additional fingers must not retarget the slider or cause coordinate jumps. Losing the initiating pointer cancels that gesture rather than transferring it to another finger.
- The 48 dp target and platform drag threshold are implementation defaults; no visual thumb is added to volume and no new user setting is introduced.
- Validation: `assembleDebug`, all 71 unit tests (including eight gesture tests), and `lintDebug` pass. On API 23 (`headunit_a6`), verified ignored taps/holds/jitter/vertical and outside-start gestures, relative off-center seeking, range limits, preserved playing state, held previews and cancellation, continuous volume with cancellation retention on the player and dragging in the menu, initiating-pointer loss with another finger held elsewhere, and cancellation on a mid-drag track change. Real playback-service seeks, audible playback feedback, and physical-head-unit tuning remain pending.

### Splash screen and startup routing

The splash composition and process-scoped startup gate are implemented. Follow `design/029-Splash-screen.png`: a full-screen landscape composition with the supplied warm glow on black, centered logo, and peach Clocarmus wordmark underneath in the bundled Inter Bold font. Use `design/assets/splash-screen/splash-screen-background.svg` for the background and the matching supplied brand logo. Preserve proportions across landscape sizes; there is no player/clock split on this screen.

- Show the app-controlled splash only on a fresh app start, including a fresh boot-triggered launch. Do not replay it on a return to an already-running app, wake of an existing session, ordinary recomposition, or activity recreation within that session.
- Display static branding with no sound or logo animation. Once essential startup state is ready, begin a 300 ms fade into the destination. There is no forced minimum display duration or artificial branding delay.
- Essential readiness means local settings/onboarding status and sufficient saved session state to select and render the destination. Do not wait for a full library scan, removable storage to mount, artwork decoding, or metadata processing. Continue discovery after showing the player.
- First-time users go to onboarding. Users who completed or explicitly skipped onboarding go to the main player with playback restored paused by default; subsequent qualifying startups may use the explicit opt-in autoplay policy below. The welcome flow (046–050) now owns first-time routing; completed or skipped setup routes to the player.
- Splash completion itself never requests playback; qualifying startup autoplay is owned by the separate service policy. Returning to an existing background playback session skips the custom splash and leaves that session's playback unchanged.
- Keep startup initialization separate from screen composition and gate navigation once per fresh startup. Recoverable storage/scan failures should appear in the destination UI rather than holding branding indefinitely.

#### Android launch integration

- Retain the single MainActivity architecture; coordinate launch-window appearance with the in-app branded composition instead of introducing a dedicated splash Activity or a second timed startup sequence.
- Android 12+ can show its own system splash on cold and warm starts. The fresh-start-only requirement governs the app-controlled branding screen; do not claim suppression of every platform launch surface. Match the system launch palette/logo as closely as supported, with no extra hold before the custom composition.
- The full mockup background/wordmark may require an in-app composition beyond the platform splash's styling. Validate the handoff on API 23 and Android 12+, avoiding blank flashes, unnecessary duplicate branding delays, and a cropped/masked custom logo.
- Verify the exact compatible splash API/library version before adding dependencies; preserve minimum SDK 23. Reference: [Android splash-screen migration guidance](https://developer.android.com/develop/ui/views/launch/splash-screen/migrate), reviewed 2026-11-04.
- Debug fixtures: existing debug screen-reference intents bypass startup branding so prior screenshot comparisons remain deterministic; `reference_preview=true` with `splash_preview=true` provides a dedicated static splash reference. Production startup remains readiness-driven.
- Validated with the capture/compare loop on API 23 at native, small, and wide landscape viewport sizes, and on API 31 at native size. Fresh launch, resume, recreation, and paused fresh-session behavior are exercised; 63 unit tests, `assembleDebug`, and `lintDebug` pass. See README for artifacts and the remaining real-playback/onboarding/boot integration limits.

### First use and navigation

1. Show branding and welcome flow, explain storage access, and let users select music folders.
2. Allow setup to be skipped into an empty player/clock with an Add music folder action.
3. Remember selected folders and expose source management and manual rescan in Settings.
4. Browse All Tracks, Artists, Albums, Genres, Folders, and Playlists. Search songs, albums, and artists.
5. Selecting a song starts its collection in displayed order; search queues all matching songs. Recursive folder playback remains the general plan except in the Folders browser: normal file taps queue only direct-directory audio, while recursive search queues all matching audio results.
6. Remain in browsing after selection, then return to the player after 15 seconds of inactivity. Taps, scrolling, and typing reset inactivity; entering settings, playlist editing, or typing in search cancels the automatic return until another song is selected. Cancellation takes precedence over resetting.

### Menu paging and Years browser — implemented

Agreed on 2026-11-29. The [Menu redesign](#menu-screen-redesign-and-app-wide-back-icon) above defines the current positions. Use `design/assets/menu-page/years-icon.svg` for the Years calendar icon.

#### Paged menu

- Page one contains All Tracks, Artists, Albums, Playlists, Genres, and Years. Years occupies the bottom-right slot and Folders occupies the top-left slot on page two, following the 2026-12-03 swap.
- The Years calendar uses the shared orange pressed color, like the other Menu category icons.
- Add two paging dots beneath the icon area. Support horizontal swipes and tapping either dot, highlight the active page, and stop at the first/last page without wrapping.
- Only the icon-page area moves. Settings stays fixed beside the volume slider and is accessible on both pages. Reuse shared Back, volume, clock, transport, transitions, fixed split, and RHD placement.
- Opening Menu anew from the main player starts on page one. Returning from a menu destination restores its originating page. Paging does not start playback or arm browsing return.

#### Years and year tracks

- Menu > Years opens a list of distinct years from tracks in the library, sorted numerically newest first, with a track count beneath each year. Group by each track's existing Year metadata; extract the year from full dates using the existing metadata rules, and do not borrow another track's or album-level year.
- Missing or invalid years belong to Unknown year, ordered after all valid years. Include only groups with matching library tracks; use existing source-availability and track identity rules, keeping distinct file copies as distinct tracks.
- Selecting a year opens its track list directly, without an options screen. Use the shared track browser, with TRACKS heading and the selected year beneath it, alphabetical song-title ordering, and Artist - Album subtitles.
- Reuse existing track indicators, scrolling, long-text behavior, and long-press Track Options. Selecting a track queues the displayed year collection (or matching search subset), preserving the user's shuffle setting and following existing collection/Genuine Shuffle rules; do not introduce a separate playback path.
- Show a draggable scrollbar when the Years list or a year's track list exceeds the viewport. Hide the floating fast-scroll character indicator on both screens.
- Opening Years or a year does not arm automatic return. Selecting a track uses the existing 15-second inactivity return rules, including cancellation during search/editing/popups.
- Search on the Years list matches year labels, including Unknown year. Search within year tracks matches song titles in that year only. Selecting a filtered track queues all matching tracks in that year under the existing search playback rules.
- Ordinary app Back and Android Back follow year Tracks > Years > Menu page one, subject to existing search-dismissal precedence. Preserve query, scroll, and last-selected year within the session; keep track-browser state scoped per year. Long-pressing Back returns directly to the main player.
- Use “No years found” for an empty Years list and “No tracks found” for an empty year's track list, including empty search results. Preserve the shared clock and controls in empty states.

Implementation validation (2026-11-29): debug build, Android test APK assembly,
compatibility verification and lint pass (0 errors, 63 warnings). JVM results: 247
passed, with the existing mixed-duplicate scalability benchmark skipped. Six focused
browser/checkpoint tests pass on API 23 (`headunit_a6`) and API 29 (`headunit_a10`),
covering bounded swipes/dots, rapid Menu reopening, parent-page restoration, year-scoped
search retention, Track Options and checkpoint decoding. Fixed a rapid-reopen pager
reset race found during validation; browser tests now wait for window focus and
fresh accessibility nodes across transitions. Both menu references and manual RHD
placement were checked; artifacts and test logs are in `build/visual-comparison/menu-paging/`.
Physical head-unit validation remains outstanding.

### Long-press player metadata to open artist options

- Treat the marked rectangle below the main player's track title as one long-press target, including the space between and beside the artist, album and year. Use standard Android press feedback to darken all three lines together while held. Releasing early or cancelling clears the feedback. See the [gesture area](design/screens/main-player-screen/long-press-artist-options.png).
- At the standard Android long-press threshold, open the existing artist options screen for the displayed track artist. Play All, Tracks and Albums use that artist's whole-library scope, including when playback originated in a filtered list. On compilations, use the track artist even when the album artist differs. See the [artist options screen](design/screens/artists-screen/05-artists-screen-artist-options.png).
- Enable the shortcut whenever a track is loaded, including while paused. A track with a missing artist tag opens the existing **Unknown artist** group. With no track loaded, the area is inactive and gives no press feedback.
- Opening options preserves playback. Back from Tracks or Albums returns to artist options. Back from artist options returns directly to the main player.

### Artists browsing flow

The visual/demo flow is implemented using the shared All Tracks list, search, selection, fast-scroll, and inactivity-return components. Repository and playback-service integration remain planned. Keep the fixed 50/50 layout, persistent clock, volume slider, and transport controls across all four screens.

#### Artists list — `design/04-artists-screen.png`

- Open from Menu > Artists. List artists alphabetically by name, grouping on the track's Artist tag rather than Album Artist. Retain the existing Unknown artist fallback for missing tags.
- Show artist name with album count underneath, using singular/plural labels such as `1 Album` and `2 Albums`. Do not show a year on artist rows.
- Count distinct album titles for each artist across selected sources; duplicate copies do not inflate the count. Retain counts for disconnected sources, and group missing album tags into one Unknown album entry per artist.
- Search filters artist names only, using the existing case-insensitive search interaction.
- Tapping an artist opens its detail screen and retains that artist as the white highlighted, last-opened selection when returning to the list. Browsing an artist does not itself start playback or arm the browsing-return timer.

#### Artist detail — `design/05-artists-screen-artist-options.png`

- Display the selected artist name beneath the Artists heading, with Play all and a Browse section containing Tracks and Albums.
- Play all replaces the current queue with all tracks belonging to this artist in alphabetical song-title order, disables shuffle, begins playback from the first playable entry, and immediately returns to the main player. This is an explicit exception to the normal 15-second browsing return.
- Preserve the established unavailable/unplayable-track handling; do not start unrelated tracks if no artist tracks can play.
- Tracks opens the selected artist's track browser; Albums opens the selected artist's album browser. These navigation actions do not initiate playback.

#### Artist tracks — `design/06-artists-screen-artist-all-tracks.png`

- Show ALL TRACKS with the selected artist name underneath. List only that artist's tracks alphabetically by song title, with `Artist - Album` below each title, matching the reference and existing track browser interaction.
- Search filters song titles within this artist only. Selecting a song replaces the queue with the displayed artist tracks (the matching subset while filtered), starts the selected track, and retains the existing selected-track/playback indicator behavior.
- After individual track selection, remain in browsing until 15 seconds of inactivity, using the existing interaction resets and cancellation on search typing/settings/playlist editing. Unlike Play all, individual selection does not introduce a new shuffle-off rule.

#### Artist albums — `design/07-artists-screen-artist-all-albums.png`

- Show ALL ALBUMS with the selected artist name underneath. List only albums associated with that artist, alphabetically by album title; show year below each title, or Unknown year when unavailable. Year subtitles belong to album rows, not artist or track rows in this flow.
- List album identities (album title + effective Album Artist) containing tracks by this track Artist. Keep the previously agreed distinct-title count on the Artists list; two same-titled albums with different Album Artists can therefore produce two rows but one counted title. Search filters album titles within this artist only.
- Tapping an album retains its highlight and opens the shared album-options screen below, replacing the earlier highlight-only behavior. Open the whole album, including other performers on compilations; navigation itself does not start playback or arm an inactivity return.

#### Back navigation and retained state

- On-screen Back and Android Back use the same hierarchy: artist Tracks/Albums > artist detail > Artists > Menu.
- Restore each list's search query and scroll position when navigating back. Keep track and album list state scoped to the selected artist so filters do not leak between artists.
- Preserve the last-opened artist highlight independently of playback state. Reuse existing scrolling and search patterns while following the supplied screen-specific headings and rows.

### Albums browsing flow

Agreed scope: the Menu Albums list, shared album options, Album Tracks, and an Artist shortcut to the existing artist-options layout. Keep the fixed split, persistent clock, volume slider, transport controls, and established browser interaction patterns.

#### Album identity and metadata

- Group albums by album title + effective Album Artist across selected sources. Effective Album Artist is Album Artist when present, otherwise track Artist, otherwise Unknown artist. Missing album title uses Unknown album.
- The main Artists list continues grouping by track Artist. Do not globally switch it to Album Artist grouping.
- Duplicate physical copies remain separate tracks inside the grouped album and count separately: two 13-track copies produce 26 tracks. Include disconnected entries in counts and retain normal unavailable-track handling during playback.
- Year is descriptive metadata, not an additional album grouping key. Display Unknown year when unavailable.

#### Albums list — `design/08-albums-screen.png`

- Open from Menu > Albums. Sort alphabetically by album title and show `Artist - Year - N songs` beneath each title (singular `1 song`), with effective Album Artist as Artist.
- Tapping an album opens album options and retains the last-opened album highlight. Preserve query and scroll position when returning.
- Provisional search filters album titles only, using the existing case-insensitive search interaction.

#### Album options — `design/09-albums-screen-album-options.png`

- Show ALBUMS and `Album by Artist`, using the same effective Album Artist as the Albums list and Album Tracks subtitle, followed by Play album and Browse actions Album Tracks and Artist.
- Play album replaces the queue with the entire album, disables shuffle, starts the first playable track in disc/track order, and immediately returns to the main player. Use existing unplayable-track handling; do not play unrelated tracks if none can play.
- Album Tracks opens the album's track browser without starting playback.
- Use `design/assets/albums-screen/album-tracks.svg` for the Album Tracks button at rest and `album-tracks-pressed.svg` while pressed. Android vector resources are `album_tracks.xml` and `album_tracks_pressed.xml`; preserve their supplied geometry and white/magenta colors without substituting the existing generic Tracks or Albums icons.
- Artist opens the existing artist-options layout scoped to effective Album Artist, including Various Artists for compilations. Its Play all, Tracks, and Albums operate over that Album Artist's collection. Carry an explicit artist scope (track Artist versus Album Artist) through navigation and child browsers so equal display names do not conflate these collections.
- Provisional options-screen search opens Album Tracks search within the selected album.

#### Album Tracks — `design/010-albums-screen-album-tracks.png`

- Show ALBUM TRACKS and `Album by Artist`, with effective Album Artist in the subtitle. Rows show zero-padded track number and title, with duration beneath, matching the mockup.
- Sort by disc number, then numeric track number. Within each disc, tracks missing a valid track number follow numbered tracks and sort alphabetically by title. Do not sort track numbers lexically.
- Selecting a track replaces the queue with the displayed album tracks, starts that track, and uses the existing 15-second inactivity return rather than immediate navigation. It does not add a new shuffle-disable rule; that rule belongs to Play album.
- Provisional search filters song titles within this album, retaining disc/track order. Selecting a result queues matching tracks only.

#### Navigation and search scope

- Both on-screen Back and Android Back return along the actual entry path: Album Tracks > album options > originating album list. When Artist is opened from album options, Back from that artist-options screen returns to the album options rather than the main Artists list.
- Albums reached through Artists now open the same album options and full album, including compilation tracks by other performers. Preserve the originating artist context for Back.
- Preserve each browser's query, scroll position, and last-opened album highlight, keyed by album/artist identity and scope. Navigation alone does not arm the browsing-return timer.
- Search rules in this section are interim decisions. A dedicated app-wide search interview will revisit them; do not treat this as the final search specification.

### Playlists browsing and management

The visual/demo flow is implemented against the updated playlist mockups, retaining the fixed split, persistent clock, volume, and transport controls. Custom edits and built-in demo metadata persist locally in a temporary SharedPreferences store. Real library imports, transactional repository persistence, and playback-start integration remain planned. The main-player Manage playlists popup below is implemented against this shared demo store.

#### Overview and creation

- Menu > Playlists opens the overview. Show Favorites, Recently added, and Recently played in that order above a horizontal divider, with custom playlists alphabetically below it. All entries and the divider form one scrolling list, not pinned sections.
- Use `design/011-playlists-screen-no-custom-playlists.png` for the empty overview and `design/012-playlists-screen-populated-custom-playlists.png` for the populated overview. With no custom playlists, show “Tap + to create a playlist” below the divider; built-in lists remain available.
- The plus button appears only on the overview, including its empty state. Use `design/assets/playlists-screen/add-playlist.svg` normally and `add-playlist-pressed.svg` while pressed, preserving the supplied white/magenta geometry. Android drawable resources: `add_playlist.xml` and `add_playlist_pressed.xml`.
- Plus opens a name dialog with Create and Cancel. Trim surrounding whitespace; reject blank names and case-insensitive duplicates, including the reserved names Favorites, Recently added, and Recently played. Apply the same rules to rename, excluding the playlist being renamed from duplicate checking.
- Create an empty playlist and remain on the overview. Do not navigate to a track picker or automatically add the current track.
- Long-press a custom playlist to offer Rename and Remove. Rename edits its name and repositions it alphabetically while preserving its identity and tracks. Remove opens “Remove ‘playlist name’?” with Remove and Cancel. Confirmation deletes only the playlist and membership records, never audio files or the current playback queue.
- Built-in playlists cannot be renamed or removed.

#### Details and built-in lists

- Use `design/013-playlists-favorites-list.png` for Favorites, `design/014-playlists-recently-added-list.png` for Recently added, and `design/015-playlists-user-custom-playlist.png` for custom playlists. Recently played reuses the Favorites/Recently added layout with its own icon and heading; `015` is not its reference.
- Follow the updated detail mockups: no plus button in any detail view. Show track title and Artist - Album subtitle with the existing selected/playing indicator.
- Favorites is populated through the main-player Manage playlists popup specified below and sorts newest favorited first.
- Recently added contains the 50 most recently imported tracks, newest first, whether imported individually or as part of an album. Unchanged rescans/reconnections and identity-preserving moves do not reset import time.
- Recently played contains the 50 most recently played distinct track identities, newest first. Record actual new playback starts, including explicit replays and each Repeat One iteration; move that track to the top without duplication. Ordinary pause/resume, seeking within a track, failed/unavailable playback, and paused restoration do not count. This replaces both the previous 100-track requirement and the interim 20-track proposal.
- Long-press a Favorites track to offer Track options above Remove from Favorites. Long-press a custom-playlist track to offer Track options above Remove from playlist, retaining Reorder. Track options opens the shared nested popup specified below. Do not offer clearing, manual removal, or manual reordering for either recent list. Favorites retains its timestamp ordering rather than manual ordering.
- New custom-playlist tracks append at the bottom; duplicate membership remains disallowed. Reorder enters an editing mode with drag handles and a Done button. Creating, renaming, removing, and reordering cancel any pending automatic return so editing cannot be interrupted.
- Empty detail messages: “No Favorites yet” for Favorites, “Empty” for Recently added and Recently played, and “Empty playlist” for custom playlists. All use centered bold gray text, with the actual playlist name above. Favorites follows `design/017-playlists-user-favorites-empty.png`, including the gray heart above its message (the mockup’s placeholder name is replaced by Favorites). For empty custom playlists, follow `design/016-playlists-user-custom-playlist-empty.png`: center the bold gray message in the left pane beneath the playlist heading, with no search, plus button, or scrollbar. Keep clock and transport controls available.

#### Playback, navigation, and scope

- Selecting a song in any of the four list types replaces the queue with a snapshot of displayed tracks in their current order, starts that song, preserves shuffle, and uses the existing 15-second inactivity return. Keep the queue stable as Recently played updates; playlist removal and subsequent membership/reordering edits do not rewrite the active snapshot.
- Normal unavailable-track rules continue to apply; keep disconnected references instead of silently deleting them from playlists.
- Both on-screen Back and Android Back follow details > Playlists overview > Menu, restoring each list's scroll position. Merely opening a playlist does not start playback or arm a return timer.
- No search controls are added in this feature. App-wide search remains a separate interview topic. The main-player Manage playlists popup is specified below.

### Genres browsing flow

The visual/demo flow is implemented using the five genre mockups below. Real library and playback-service integration remain planned. Retain the fixed split, persistent clock, volume slider, transport controls, existing fast scrolling, and long-text behavior.

#### Genre membership and counts

- Trim surrounding whitespace and group genre values case-insensitively: Rock, rock, and spaced variants belong together. Missing/blank genre tags appear under Unknown genre.
- A track with multiple explicitly stored genres belongs to each genre. Count each track identity once within a genre, even if its tag repeats the same normalized value. Do not infer multiple genres by arbitrarily splitting names such as Pop/Rock.
- Track counts include disconnected entries and distinct physical copies, consistent with the library. Playback retains normal unavailable/unplayable-track handling.
- Derive album membership from tracks: an album qualifies when at least one track has the selected genre. Do not propagate that genre to the album's other tracks. Preserve album identity as title + effective Album Artist.

#### Genres list — `design/018-genres-screen.png`

- Menu > Genres shows genre names alphabetically with matching track counts beneath, using singular/plural Track/Tracks labels.
- Tapping a genre opens its options and retains the last-opened selection. Navigation alone does not start playback or arm an inactivity return.
- Provisional search filters genre names case-insensitively.

#### Genre options — `design/019-genre-options.png`

- Show GENRES with the selected genre beneath, Play all, and three equally spaced Browse buttons: Tracks, Artists, Albums.
- Reuse existing normal/pressed assets for Tracks (`menu_all_tracks`), Artists (`menu_artists`), Albums (`player_albums`), and Play all (`player_play_all`), including their corresponding `_pressed` drawables. Reuse the existing Genres icon for headings. No replacement SVGs or new icon artwork are required.
- Play all replaces the queue with the genre's matching tracks alphabetically by title, disables shuffle, starts the first playable track, and immediately returns to the player. Do not substitute unrelated music if none can play.
- Browse buttons open the respective genre-scoped lists without initiating playback. Provisional options-screen search opens the selected genre's Tracks search.

#### Genre tracks — `design/020-genre-browse-tracks.png`

- Show the selected genre heading and TRACKS. List matching tracks alphabetically by title with Artist - Album subtitles and the existing selected/playing indicator.
- Selecting a track snapshots the displayed matching tracks into the queue, starts that track, preserves shuffle, and uses the existing 15-second inactivity return.
- Provisional search filters song titles within this genre; selected search results queue the matching subset in displayed order.

#### Genre artists — `design/021-genre-browse-artists.png`

- Show the selected genre heading and ARTISTS. Group matching tracks by track Artist, not Album Artist, and sort artist names alphabetically.
- Show below each name the number of associated albums containing that artist's matching tracks. Retain the main Artists list's distinct-title count convention, including Unknown album; duplicate physical copies do not inflate album counts.
- Opening an artist reuses artist options with the genre filter retained. Its Play all and Tracks use only that artist's genre-matching tracks; its Albums lists only associated albums containing those matching tracks.
- Artist Play all retains its established queue replacement, alphabetical ordering, shuffle-off, and immediate-return behavior, applied to this filtered collection.
- Provisional search filters artist names within the selected genre.

#### Genre albums — `design/022-genre-browse-albums.png`

- Show the selected genre heading and ALBUMS. List qualifying albums alphabetically by title with effective Album Artist, year (or Unknown year), and the full album track count underneath.
- An album with 12 tracks and only 3 genre matches displays 12 tracks. Count physical copies and disconnected entries as in the normal Albums browser.
- Opening an album deliberately leaves the genre filter and opens the shared options for the whole album. This also applies to albums reached through a genre-scoped artist. Album Tracks and Play album include all album tracks in normal disc/track order.
- The whole album's Artist shortcut opens normal, unfiltered Album Artist options. Do not silently reapply the prior genre filter there.
- Provisional search filters album titles within the genre-qualified album list.

#### Back navigation and retained scope

- Both Back controls retrace the actual route: genre Tracks/Artists/Albums > genre options > Genres > Menu, with nested artist/album screens returning to their actual originating screen.
- Preserve query, scroll position, and last-opened selection per genre and nested artist/album scope. Returning from a whole album restores the prior genre-filtered browser rather than losing the genre context.
- Carry genre context explicitly while browsing artist options and children; drop the filter for whole-album entry but retain its originating navigation entry for Back.
- Search choices here are provisional pending the dedicated app-wide search interview. Typing in search continues to cancel pending automatic return under the established rules.

### Main-player Manage playlists popup

This replaces the previously named Add to playlist UI. Implemented using the shared playlist state and a reusable creation/name-validation prompt also used by the Playlists overview. Membership changes persist in the temporary local demo store; real playback/service integration remains planned.

#### Appearance and assets

- Follow `design/023-track-collections-popup-add-to-favorites.png`, `024-track-collections-popup-no-custom-playlists.png`, and `025-track-collections-popup-add-to-custom-playlists.png`. Use `026-track-collections-track-present-in-playlists.png` for the closed-player membership indicator.
- Overlay the left player area, covering artwork, metadata, and the seek bar. Retain the same panel bounds with or without custom playlists; never allow touches through the panel to hidden controls. Keep clock, Menu, volume, and bottom transport controls visible.
- Keep Previous, Play/Pause, and Next at their main-player sizes while the popup is open.
- Place Create playlist and Close above the panel. Inside, show the ADD/REMOVE TO heading, Favorites, a divider, and custom playlists alphabetically. Favorites, divider, and custom entries scroll together; the heading and top buttons stay outside that scrolling region.
- With no custom playlists, retain the full panel and divider and show “No custom playlists”.
- Use assets from `design/assets/track-collections/`: `playlist-button-toggle-on.svg` while open, `playlist-button-untoggled.svg` when closed without membership, and `track-present-in-playlists.svg` when closed and the selected track belongs to Favorites or any custom playlist. Open/toggled state takes precedence over membership; Recently added/played do not count as memberships.
- Use `checkbox-favorites-active.svg` for checked Favorites, `checkbox-active.svg` for checked custom playlists, and `checkbox-inactive.svg` for unchecked entries. Preserve supplied colors and geometry at consistent visual sizes.
- Create playlist and Close share the supplied `button-unpressed.svg` / `button-pressed.svg` backgrounds with their respective text labels. Import this asset group with the `collections_` resource prefix, preserving gradients and transparency. Use Manage playlists as the top-right control's accessibility label and expose its expanded state.

#### Track identity and membership

- Enable Manage playlists when a track is selected, whether playing or paused; disable it when there is no selected track.
- On opening, show the selected track's existing memberships. Tapping either a checkbox or its row toggles membership exactly once, persists immediately, and leaves the popup open. No Save or removal-confirmation step.
- Adding appends to a custom playlist or records a new Favorites membership timestamp. Removing affects only that membership, never music files or the active playback queue. Existing memberships remain unique.
- Close the popup whenever selected track identity changes, including automatic advancement or Previous/Next. Do not silently retarget the visible checkboxes to another track. Playback state/position changes alone do not dismiss it.

#### Create playlist from the popup

- Reuse the overview's Create/Cancel name prompt and validation: trim surrounding whitespace; reject blank, case-insensitive duplicate, and reserved built-in names.
- Unlike overview creation, successful creation here automatically includes the selected track. Return to the same popup with the new alphabetically positioned playlist checked; keep the top-right control toggled on.
- Cancel returns to the popup without creating anything. If the selected track changes while the name dialog is open, close both dialog and popup and discard the draft without creating a playlist. Validate track identity again before committing creation/membership.
- A completed membership edit or creation is not undone when the popup subsequently closes.

#### Dismissal, controls, and inactivity

- Close, tapping Manage playlists again, and Android Back dismiss the popup and reveal the main player. Back while the nested naming prompt is open dismisses that prompt first, returning to the popup.
- Tapping the clock or blank space outside the popup does not dismiss it. Volume and play/pause remain usable without closing. Menu closes the popup and opens Menu; Previous/Next closes it when track identity changes.
- Suspend player inactivity fading while the popup or its naming prompt is open; retain full opacity for the popup and toggled button indefinitely. Closing restores the player fully visible and starts a fresh normal fading interval.
- Keep popup membership edits independent of playback queue contents and the browsing-return timer; no automatic popup dismissal based on inactivity.

Validation: compared all four references on `headunit_a6` (API 23, 1280×720) and checked both pressed backgrounds. Emulator interaction checks cover single row/checkbox toggles, hidden controls, pause/resume, clock touches, nested Back, Close/Menu/Next, persistence after restart, creation with selected-track membership, and fade suspension/reset. `assembleDebug`, all 52 unit tests, and `lintDebug` pass. Automatic advancement and hardware/media-driven changes still require the real playback service; target-identity invalidation is wired in the demo shell.

### Folders browser

The visual/demo flow is implemented against `design/027-folders-screen-root-directory.png` and `design/028-folders-screen-subdirectory-playing-file.png`, retaining the fixed split, persistent clock, volume, transport controls, scrolling, and long-label behavior.

This uses an explicit in-memory selected-source tree, shared demo playback, and SVG-derived Android vectors. Real setup-selected grants, provider traversal, source monitoring, and audio playback remain pending. Normal browsing sorts naturally; the debug root fixture preserves the reference drawing’s three-row order.

#### Root and directory contents

- Menu > Folders opens a virtual root containing only the music folders selected during setup/source management. It is not the device filesystem root or a list of all storage devices. Do not browse above granted source boundaries.
- At virtual root, show FOLDERS without a directory subtitle or Previous directory row. Within a selected folder or its descendants, show the open directory's name beneath FOLDERS.
- Display only directories and supported audio files; hide other files. Keep accessible empty folders visible. If an opened directory has no eligible contents, show “No folders or audio files”, retaining the parent navigation row.
- Show filenames with extensions rather than metadata titles. Prefix folders with `design/assets/folders-screen/folder-icon.svg` and audio files with `audio-file-icon.svg` from the same directory. Preserve the selected/playing file highlight and indicator from the reference.
- Below virtual root, Previous directory is the first list row, using `design/assets/folders-screen/previous-folder.svg` and the text “Previous directory”. Its icon and label scroll with the other rows; it is not pinned.
- Order Previous directory first, then folders, then audio files. Sort each group by name using natural numeric order so 2-song.mp3 precedes 10-song.mp3.

#### Navigation and unavailable sources

- Tapping a folder opens it without changing playback or arming the automatic return timer.
- On-screen Back and Android Back go to the parent directory, returning to Menu from virtual root. Previous directory performs the same parent navigation. From a selected source root, parent navigation returns to virtual root rather than accessing its physical parent outside the grant.
- Restore directory scroll positions when returning. After opening a folder from recursive search, parent navigation follows its actual directory parent within the selected source.
- Keep selected sources on disconnected USB/SD storage visible at virtual root as unavailable. Tapping one shows a reconnect message. If the browsed source is removed, return to virtual root; preserve the existing playback source-loss rules (pause if it held the active track).

#### Playback queues

- Tapping an audio file during normal directory browsing replaces the queue with audio files directly in that directory, in displayed natural filename order, starting at the selected file. Exclude audio in descendant directories from this queue.
- This is an explicit Folders-screen exception to the earlier recursive folder-playback rule. It does not change other screens' queue behavior or recursive library discovery.
- Preserve shuffle and stay in the browser until the existing 15-second inactivity return. Main-player labels use track metadata; the browser continues to use filenames. Preserve existing unavailable/unplayable-track handling and snapshot queue behavior.

#### Recursive search — provisional

- Search folder names and audio filenames recursively beneath the current directory. At virtual root, search across selected music folders; stay within granted sources. Do not search unrelated metadata or non-audio files.
- Show relative paths beneath search results to distinguish duplicate names. Retain folders-before-audio grouping and natural name ordering; ties use relative path, then stable identity for deterministic ordering.
- Opening a folder result navigates to that folder and exits search. Back first clears search and returns to normal contents before performing parent navigation on a subsequent press.
- Tapping an audio search result queues all matching audio results in displayed order, including matches from multiple descendant directories. Folder results never become queue entries. This search-only exception is distinct from direct-directory playback.
- Search typing retains the existing cancellation of a pending inactivity return. These rules remain provisional until the dedicated app-wide search interview.

### Track Options from long-press — implemented in the demo

The shared popup, fixed-target collections nesting, and occurrence-aware scheduling are implemented against the demo library/queue. Real audio and playback-service integration remain pending. Use `design/030-long-press-main.png` for the normal popup and `design/031-long-press-main-button-pressed.png` for pressed styling. Hide the underlying track list and its heading while the popup is foregrounded; prevent interaction with hidden rows. Retain the clock, volume, and bottom transport controls. Show the target track title and Artist - Album subtitle in the popup, independent of the currently playing track.

#### Entry points and popup navigation

- Support long-press on track rows in All Tracks, artist/album/genre track browsers, search results, Favorites, recent lists, custom playlists, and audio-file rows in Folders. Do not add this action to artist, album, genre, directory, or playlist-name rows. Existing playlist-name Rename/Remove behavior remains unchanged.
- In Favorites and custom playlists, retain the existing track action popup and all previous entries. Add Track options above Remove from Favorites or Remove from playlist; retain Reorder for custom playlists. Selecting Track options opens the new popup as a nested level.
- Other eligible track lists open Track Options directly. Recognizing a long-press must not also fire the row's normal play action or replace the active queue.
- Capture a stable target track ID. Playback advancement does not retarget or dismiss this track-specific flow; the header continues to identify the long-pressed track.
- Close, on-screen Back, and Android Back dismiss one popup level. Blank-space taps leave the popup open. Restore the originating list's query, scroll, and selection when leaving the popup flow.
- Cancel pending browsing-return timing on entry, including nested dialogs; no popup can time out. Merely closing a popup does not re-arm the timer; a later normal track selection follows existing behavior.
- A successful scheduling action shows its confirmation toast and closes the popup stack back to the originating list. Scheduling changes do not navigate to the main player or disturb the current track's playback position.

#### Add/remove playlist membership

- The mockup's Save to playlist action opens the existing track-collections UI for the long-pressed track, supporting immediate add/remove to Favorites and custom playlists. Preserve the mockup label while documenting its bidirectional membership behavior.
- Opening this child popup must not start the target track or change the currently selected/playing track. Close/Back returns to Track Options rather than the main player.
- Reuse existing checkboxes, colors, sorting, scrolling, creation/name validation, and immediate persistence. Creating a playlist here automatically includes the fixed target track and returns with that playlist checked.
- This is an explicit exception to the main-player collections popup's close-on-playing-track-change rule: the long-press flow and its creation prompt retain their captured target when playback advances. The main-player entry retains its existing behavior.
- Playlist edits never rewrite the active queue. If the captured library track no longer exists, cancel actions requiring it and show an unavailable-target message rather than editing a different track.

#### Play next

- Schedule the target directly after the current queue occurrence, overriding the next choice under shuffle without turning shuffle off. After the requested occurrence, resume the remaining queue's established order.
- If that track already has an upcoming occurrence, move its earliest occurrence in effective playback order into the next slot. Otherwise insert a new occurrence. Do not move the currently playing occurrence or restart it when the target is the current track; use an upcoming occurrence or insert one.
- Latest request is next: choosing A and then B before advancement yields current > B > A > the remaining queue. Preserve relative ordering of untouched occurrences.
- While paused, schedule without starting playback. With no current track, make the requested song first in the queue and remain paused.
- Show a confirmation toast only after successful scheduling, such as “Will play next”.

#### Stop after this song

- Apply the same next-track scheduling operation, then mark that specific scheduled occurrence to stop playback after it completes. The target is the long-pressed song, not implicitly the currently playing song.
- Maintain one stop marker at a time; a new Stop after this song request replaces the previous marker. Ordinary Play next requests leave the marker attached to its existing occurrence, even if that occurrence moves later.
- At marked completion, stop automatic playback without clearing the remaining queue. The stop overrides repeat at that completion; retain the user's shuffle/repeat settings for later use. Treat the stop marker as one-shot and consume it after it takes effect.
- Show a confirmation toast only after scheduling and marking succeeds, such as “Will stop after this song”.

#### Queue actions

- Add to queue and Remove from queue are specified in the planned Queue screen section below. Keep them disabled until implemented, then apply its entry-context rules and confirmation toasts. Track info opens its read-only child panel. Never simulate success for disabled actions.

Demo scheduling uses stable occurrence IDs in effective playback order, a latest-first explicit scheduling list, and one optional stop marker. The local demo-session snapshot restores the queue, position, shuffle/repeat, scheduling, and marker paused on process restart. Known-duration demo tracks use a simulated position/completion clock; no audio playback is claimed. Validation: `assembleDebug`, all 85 unit tests (including 14 scheduling tests), and `lintDebug` pass. Device interaction artifacts are in `build/visual-comparison/track-options/`.

Validated on `headunit_a6` (API 23, 1280×720): all eight track-browser entry types, retained Favorites/custom-playlist menu nesting, hidden-row input blocking, disabled actions, blank taps, one-level Back/Close (including Folders), fixed-target collections after transport changes, playlist creation with the target included, paused scheduling and process restoration, stop-marker consumption despite Repeat all with the remaining queue retained, pressed styling, and cancellation of an armed return timer without rearming on close. The emulator’s original preferences were restored byte for byte after testing.

### Queue screen — implemented in the demo

Reference: `design/034-queues-screen.png`. Accessible from the main-player Queue button using `design/assets/main-player/queue-button.svg`; enable this entry when the screen is implemented, including for an empty queue.

#### Layout and navigation

- Reuse existing Back, volume, transport, and clock components and their shared positions. Implement only the queue-specific list, QUEUE title/icon, and drag handles; do not duplicate shared controls or create unique variants. Preserve the fixed 50/50 split.
- Show the entire active queue in actual playback order: earlier, current, and upcoming occurrences, including shuffle and explicit Play next scheduling. Queue entries are tracks only; duplicates have distinct stable occurrence IDs.
- On entry, scroll to the current occurrence. Show title and Artist - Album subtitle, the mockup's white current-entry highlight, existing playback indicators, and existing drag-handle asset. Use “Queue is empty” when there are no entries, retaining shared controls.
- Hide the queue scrollbar's letter indicator while shuffle is enabled; retain the draggable scrollbar pill.
- Back returns to the main player under the existing shared navigation rules. Returning from Track Options preserves queue scroll where possible.
- Unlike other browsers, start the 15-second inactivity return on opening Queue, without requiring song selection. Reset on interaction; suspend throughout dragging and Track Options or nested popup flows. Start a fresh interval after the drag ends or the popup flow returns to Queue. Do not let a stale timer interrupt interaction. This explicitly overrides the normal popup rule that closing does not re-arm a browser timer, for Queue only.

#### Selection and reordering

- Tapping a different entry starts that exact occurrence from its beginning without rebuilding/reordering the queue; preserve shuffle/repeat. Tapping the current entry resumes if paused and otherwise leaves playback uninterrupted.
- Drag only from the handle; long-pressing the track row opens the existing Track Options pane. A drag must not also play the track or open options.
- Allow moving any occurrence, including the current one. Preview its position during dragging and apply the order immediately on drop without Save. Preserve the currently playing occurrence, position, and playing/paused state.
- Reorder the actual playback sequence without disabling shuffle. The resulting visible order governs subsequent playback; old shuffle or Play next scheduling must not silently undo a manual reorder.
- If playback advances during dragging, keep the dragged occurrence identified by its stable ID. If the queue is replaced or the dragged entry disappears, cancel safely. A cancelled drag commits no ordering changes and must not roll back unrelated playback/queue changes.
- Persist the resulting occurrence order and stop marker through the playback snapshot; restore paused by default, subject only to the opt-in autoplay policy.

#### Add and remove queue entries

- Enable Add to queue from other eligible track-list Track Options entries. Append a new occurrence to the end of the actual playback order, allowing duplicates, without starting playback or changing shuffle. If the queue was empty, select the added entry but remain paused.
- Keep Add to queue greyed out/disabled when Track Options was opened from Queue. Enable Remove from queue only for Queue entry; disable it in other browsers to avoid ambiguous duplicate removal.
- Remove the exact long-pressed occurrence immediately, without confirmation. Never modify library entries, playlists, or music files.
- Removing the current occurrence advances to the next playable entry, continuing if playing and remaining paused if paused. If no next playable entry remains, stop and clear the current selection without wrapping automatically. Retain other queue entries.
- Successful addition shows “Added to queue” and closes the popup stack to the originating list. Successful removal shows “Removed from queue” and returns to Queue, preserving scroll where possible and restarting its inactivity interval. Disabled/failed actions never show false success.

#### Exact-occurrence scheduling and stop marker

- From Queue, Play next and Stop after this song target the exact long-pressed occurrence, not another copy. Move that occurrence next when appropriate; preserve the existing latest-request-first scheduling semantics.
- For the current occurrence, disable Play next. Stop after this song marks its completion without moving or duplicating it.
- Retain the existing track-based scheduling behavior when entered from other browsers (move earliest upcoming matching occurrence, otherwise insert).
- Keep one stop marker attached to its occurrence through reordering. Removing the marked occurrence clears it. Marked completion stops automatic playback despite repeat and consumes the marker while preserving the remaining queue.
- After that stop, explicit Play continues with the next playable entry. The 2026-11-09 lifecycle interview extends boundary behavior: wrap only with Repeat All, generating a fresh session when Shuffle is enabled; otherwise remain stopped. Do not invent or duplicate an entry. This boundary extension is not yet implemented/validated in the demo.

Implementation: `QueuePane` uses the shared chrome and supplied `queue-screen/handle.svg`. Stable occurrence IDs own selection, drag previews, exact scheduling, and removal. Preview drops validate against the live occurrence sequence, retain playback advances, and cancel after queue replacement/membership changes. The entry scroll recalculates when immersive layout changes the actual row size. The existing snapshot now also retains continuation after a consumed stop; no dependency or minimum-SDK changes were introduced.

Validation: `assembleDebug`, all 104 unit tests, and `lintDebug` pass (0 errors, 39 warnings). API 23 (`headunit_a6`, 1280×720) checks cover exact duplicate selection, current-entry scheduling restrictions, handle reordering with preserved modes/position/marker, paused restart, exact removal while playing/paused, unavailable-entry skipping, end removal without wrapping, empty-queue addition and contextual disabled actions, entry timeout, popup suspension/rearming, marked completion with Repeat all and explicit Play continuation, playback advancement during a drag, and navigation cancellation without committing. The build → install → capture/compare → adjust loop corrected immersive-layout entry scrolling; final comparison artifacts and interaction scripts are under `build/visual-comparison/queue/`. The scrollbar reflects the full demo queue rather than the shorter reference fixture; shared chrome remains unchanged. Original emulator preferences were restored after tests. Real audio/service and physical-head-unit validation remain pending.

### Track info — implemented in the demo

Reference: `design/032-track-info-tags.png`. Open this read-only panel from Track Options for its captured track ID; enable that action when the panel is implemented.

- Replace the foreground Track Options content with the Track info panel in the left half, keeping underlying track rows hidden and noninteractive. Preserve the 50/50 split, clock, volume, and bottom transport controls. Hide the search icon while this panel is shown.
- Prepend File type and File path to the tag rows. File path shows the absolute filesystem path resolved from the opened file descriptor on IO, falling back to the SAF URI for unavailable files or providers without a filesystem path. Never interpret opaque document IDs as paths. Wrap long paths in the scrolling list, using a value font size reduced by two successive 10% steps (38.88 reference sp versus 48 for other values); keep the label size unchanged.
- Show File size immediately below File path using the cached library size, always in decimal megabytes (1 MB = 1,000,000 bytes) with two decimal places. Retain cached sizes while disconnected; unknown sizes use the existing Empty state.
- Keep Close above the panel and the Track info heading fixed. Display six tag fields in one vertically scrolling list in this order: Artist(s), Album, Year, Total album tracks, Track number, Composer. Use the mockup's label Year for the release year.
- Show labels and values with the mockup's hierarchy, including subdued “Empty” values. A missing, nonexistent, or blank tag displays “Empty”; never omit its row.
- Wrap long values such as artist names so they can be read in full by scrolling vertically.
- Display file metadata only. Do not substitute library fallback names or infer album totals from the library. A compound track tag such as `3/12` supplies Track number 3 and Total album tracks 12. Both readers show “Not read” for the album total when they cannot obtain it from a compound track tag.
- Join separately stored artist values with commas, preserving their order and spelling. Do not split artist names on `/` or `&`.
- Show only the year from a full release date, for example `2004-06-15` becomes `2004`.
- Keep the captured target fixed even when playback advances or transport controls change the playing track. Opening, reading, and closing this panel do not select a track, start playback, or alter the queue. Tag editing is out of scope.
- Close, a normal top-left Back tap, and Android Back return to the entry destination: Track Options for the existing nested flow, or the main player for the planned direct entry. Long-pressing the top-left Back returns directly to the main player under the existing shortcut rules. Blank-space taps do not dismiss the panel.
- Keep automatic browsing return cancelled throughout this nested flow; closing the panel does not re-arm it. Preserve the originating browser's existing restoration behavior.
- If the file is unavailable, show cached tags when available with “File unavailable — showing saved tags”. If no metadata was cached, show an unavailable message instead of presenting every field as “Empty”; unavailable metadata is not evidence of absent tags.

The existing Track Options target ID owns the panel. Close and Back dismiss the child panel. The source input shield and cancelled browsing timer remain active. Serialized `TrackTags` snapshots keep file tags separate from browser fallback labels and retain compatibility with existing library records. In the demo, Amber shows populated tags, Anchor shows empty tags, and the long-title track exercises wrapping, multiple artists and a compound track number.

Validation: `assembleDebug`, all 94 unit tests, and `lintDebug` pass (0 lint errors). API 23 (`headunit_a6`) checks cover reference layout, wrapped long values, scrolling to the final fields, fixed target after Next, blank taps, Close/app Back/system Back, long-press Back to home, and cancellation of an armed return timer without rearming on close. Screenshots, comparison, and interaction scripts are under `build/visual-comparison/track-info/`. Cache/unavailable states and raw snapshot serialization are unit-tested; real source detachment and physical-head-unit testing remain pending.

### Sorting and metadata

- All Tracks and song search results: alphabetical by title.
- Album lists: alphabetical by title. Tracks within albums: disc/track number, with unnumbered tracks after numbered tracks within each disc, alphabetically by title.
- Folders browser: Previous directory first, folders before audio files, each group in natural numeric name order. Normal playback queues only direct-directory audio; recursive search queues matching audio results across descendants.
- Custom playlist names: alphabetical. Custom playlist tracks: user-controlled order, new tracks appended. Favorites: newest favorited first. Recent lists: newest import/playback first.
- For missing metadata, use the filename for the title, Unknown artist for the artist, and Unknown album for the album. For a track without a year, show Unknown year directly below Album when the main-player Year line is visible. Use the local placeholder for missing artwork.
- No online metadata/artwork lookups or metadata editor.

### Settings, onboarding and head-unit behavior — shell integrated; library/service integration pending

Agreed on 2026-11-11 against implemented references 035–050, including gradient backgrounds and RHD. This supersedes earlier unconditional paused-startup/wake requirements only for the explicitly enabled autoplay policy below. Existing Settings/demo autoplay is not an implementation of that conditional policy. Real library, service, boot, and hardware integration remain pending.

#### Onboarding and shared source management

- Retain Welcome → Drive safely → Storage permission → Select folders → Library scan (planned replacement for the timed Loading step). Back navigates earlier steps; Back on Welcome offers confirmed setup skipping. Continuing without folders requires confirmation. Completing or skipping setup persists completion and prevents onboarding on later ordinary launches.
- The selected-folder list uses the lower left area as a vertical scroll viewport. Folder rows grow to fit both name and location text, including device-specific font metrics; every added folder remains reachable by scrolling.
- Replace the fixed three-second onboarding loading screen with the scan-gated screen specified below. Continue progressive durable imports internally, but enter the player only after successful completion or the agreed error/cancel Continue path. Save onboarding completion successfully before reporting it complete; saving errors remain retryable. Ordinary splash/startup readiness remains independent of scanning.
- Neither completing/skipping setup nor changing the autoplay switch starts music. Empty setup remains valid and folder management is available later in Settings.
- Onboarding and Settings must share the same saved real sources and per-source exclusions. Replace Settings' separate demo-source list during library integration; folders selected in onboarding immediately appear in Manage folders. Apply the previously agreed scope, overlap, exclusion, confirmation, permission recovery, and rescan rules.
- Individual folder selection remains available when broad audio permission is denied. Granting broad permission never imports unselected device folders. Cancelling a picker leaves existing sources unchanged.
- If onboarding is interrupted by process termination or power loss, preserve successfully saved folders/exclusions and resume at the first unfinished step. Show the driving acknowledgement again if unfinished. Persist step completion independently from final onboarding completion; do not treat persisted Android grants alone as a completed setup.
- Remove all libraries requires confirmation and removes all sources/exclusions, imported track records, and associated playlist/Favorite/recent memberships. Stop playback and clear the queue. Retain empty custom playlists and appearance preferences, never delete music files, and do not restart onboarding. Invalidate pending scans/queue preparation so stale work cannot repopulate removed state.

#### Post-onboarding initial track selection — planned

Agreed on 2026-11-24. This is a one-time initialization after completed onboarding, not a new autoplay or ordinary-startup rule.

- Updated on 2026-11-28: keep the initial onboarding scan screen visible until the scan settles. Enter the player on success, or through Continue/timeout after errors or cancellation, as specified below.
- When proceeding from the settled onboarding scan result (success, error Continue/timeout, or cancelled Continue/timeout), if no queue or selected track already exists and the user has not taken playback/queue actions, create a queue from all available library tracks in alphabetical song-title order using the existing All Tracks sorting rules. Select its first entry at 0:00 and remain paused, ready for explicit Play. The initial queue uses the default shuffle-off state.
- Initialize from the available durably imported records when entering the player, not from the first progressive batch. Error/cancelled continuation may use a partial library. Do not initialize while an error result is awaiting a possible Rescan; initialise at most once across retries.
- User track selection, playback actions, or queue changes before initialization cancel this automatic selection. Recheck eligibility when committing the queue so a late scan/preparation callback cannot replace a newer user choice, including a deliberately cleared queue.
- Preserve any existing queue/selection instead of constructing a replacement; onboarding completion itself never requests playback. The resulting initial selection remains paused regardless of the autoplay setting. Ordinary later launches and reconnection to live playback retain their existing restoration/lifecycle rules.
- Empty completed setup, skipped setup, or a completed initial scan with no available tracks leaves an empty paused player when there is no existing session to preserve. Do not leave a pending selection that activates on unrelated later imports, folder additions, or rescans.
- Treat initialization as a one-time operation tied to onboarding and its initial scan; duplicate completion notifications must not repeat it. Save the resulting queue/selection through the existing playback snapshot path. Selection/preparation alone must not update Recently played or count as actual playback.

#### Onboarding library scan and result screen — implemented

Agreed on 2026-11-28. References: `design/screens/library-scan-onboarding/library-scan-onboarding-screen.png` and `design/screens/library-scan-onboarding/library-scan-onboarding-screen-error.png`. Use `design/assets/library-scan-onboarding/library-scan-icon.svg` for the panel icon and the existing loading Lottie at the bottom.

- Replace the old fixed-duration loading presentation with the full-screen black onboarding layout: centered scan-status panel and bottom animation. Reuse the actual Scan status data, including indexed track count, added/updated/confirmed-missing/failure counts, elapsed time, and scrollable failure details on the result screen. Mockup counts are examples only.
- While scanning, show “Scanning music…” and Cancel, animate the bottom Lottie, and remain on this screen with no inactivity timeout. There is no minimum display duration; successful completion automatically proceeds to the player. A successful zero-track scan proceeds to an empty paused player.
- File failures, inaccessible sources, and an incomplete scan show “Errors found” with Rescan and Continue. Explicit user cancellation shows “Scan cancelled” with the same actions. Freeze the bottom animation on these settled result screens so it does not imply active scanning.
- Cancel and Android Back during scanning request cancellation through the existing repository. Wait for its workers to settle and completed imports to be saved before displaying the cancelled result; preserve successfully imported tracks and existing incomplete-scan safety rules. Do not treat a cancellation request alone as completed cancellation.
- Continue or Android Back on the result screen proceeds to the player using available imports. Build the alphabetical initial queue and select its first entry at 0:00 paused under the existing one-time initialization rules, preserving any existing session/user choice. Autoplay remains suppressed and merely selecting the track does not update Recently played.
- Start a ten-second inactivity countdown on each error/cancelled result. Touches reset it; holds suspend it until release. Suspend while backgrounded and start a full interval on return. Timeout performs the same Continue action. No timeout can interrupt an active scan, cancellation settling, or a new retry.
- Rescan cancels the countdown immediately and requests all selected sources through the shared optimized scanner. Return to the active scan presentation and reset the per-pass summary from repository state; do not clear successful imports or rebuild the database. Serialize/coalesce requests so repeated taps cannot start overlapping scan passes.
- Reuse `LocalLibrary` and the existing Scan status refresh/cancel paths. Preserve its cached size/modified evidence, bounded four-reader IO window, serialized result application, shared artwork cache, changed-record batch commits, and unchanged-record read/write avoidance. Do not add a separate onboarding scanner, forced metadata reread, or whole-file audio hashing. Providers lacking reliable attributes retain the scanner's existing reread policy.
- Observe completion only after the applicable pass's pending reads/results and durable writes have settled. Bind the UI, timers, retries, and player handoff to the current onboarding scan so stale summaries/completions cannot exit a newer retry. Perform the completion/queue handoff once.
- Persist the unfinished scan step. After process death or power loss, reopen this step and restart via the optimized scanner, reusing saved sources/imports. During an ordinary foreground return, observe the existing process-owned scan rather than launching a duplicate.
- Mark onboarding fully complete only when proceeding through success, Continue, or timeout. Confirmed skipped setup or setup without folders bypasses scanning and enters the empty player under existing rules. Completion-save failures remain retryable; do not report success or start audio on failure.
- This changes only first-time onboarding gating. Ordinary launches, Settings rescans, and background refresh retain their existing nonblocking library behavior.

Implemented and validated on 2026-11-28. The existing persisted `Loading` step now
hosts the real scan gate; process-owned pass IDs preserve the attempt across
Activity recreation, and final continuation passes its durable records directly
to paused initial selection. Shared result inactivity uses a ten-second interval.
Debug and instrumentation builds, compatibility verification and lint pass (zero
errors, 61 warnings). Host tests: 239 passed, one optional measurement skipped.
All 41 library/onboarding playback tests pass on both API 23 and API 29, including
long scans, settled cancellation, retry, partial-import continuation and paused
initial selection; three final screen/handoff checks also pass on both runtimes.
Both reference screens were visually compared on `headunit_a6`; normal launches
were restored afterward. Captures: `build/visual-comparison/scan*`; validation logs:
`build/validation/onboarding-scan-2026-11-28/`. Physical head-unit/provider and
process-kill/power-loss acceptance remain pending.

#### Settings and display behavior

- Apply changes immediately without Save and persist across restarts. On saving failure, show an error and restore the last saved value; do not report an unsaved change as durable success. Preserve playback, current screen, and scroll position during display changes.
- Show status bar defaults off. When enabled, show Android's status bar during ordinary player, browsing, and Settings use; splash/onboarding stay full-screen.
- Disable buttons fade out in main player defaults off. When enabled, keep the affected controls fully visible; when disabled, use the existing inactivity-fading rules.
- Change to right-hand drive (RHD) defaults off. Swap clock and content panes by placement, retaining control orientation/actions, screen state, and scrolling. Background/divider selections remain independent.
- Keep 12-hour time as the default, with the existing 24-hour switch and Default, Vertical, LCD, and Dot matrix clock styles. Date is fixed at DD-MM-YYYY for this release; other date formats are deferred.
- Appearance > Clock uses the shared type dropdown, Customize, and Reset all. Customize opens the face choices for the selected category. Digital (Default) offers the existing faces and the 24-hour switch. Analog uses Classic by default. Switching categories retains the selected style and 12/24-hour preference. Reset all restores the clock defaults.
- Analog faces share the layout in [analog-clock-screen01.png](design/screens/analog-clock-screen/analog-clock-screen01.png), with a smaller weekday and date centered below the dial. The dial, weekday, and date are shifted up by 15 reference-grid pixels for all three styles. Classic uses the supplied dial, center, and hands. Its second hand ticks on local second boundaries while the pane is visible and the activity is resumed. The hour and minute hands update at minute boundaries. Returning to the clock samples the device time immediately.
- Clear minimal uses the [supplied numbered dial](design/assets/analog-clocks/analog-clock-clear/analog-clock-clear.svg), white hour and minute hands, and a red second hand. It shares Classic's timing and weekday and date layout.
- Detailed uses the [supplied shaded dial](design/assets/analog-clocks/analog-clock-detailed/analog-clock-detailed.svg), black hour and minute hands, and a red second hand. It shares the same timing and weekday and date layout.
- Clear minimal and Detailed draw the red second hand above the hour and minute hands and the center dot.
- Solid backgrounds: Default (black), Indigo, Coffee, Grey. Gradients: Default, Modern, Law, Potion, Lava. The Divider redesign offers None (Default), Static, and Animated, as specified below. New-install initial selections are solid Default, Default clock, and no divider; preserve existing divider appearance on upgrade.
- The Background settings redesign below replaces Normal/Gradients tabs with a background-type dropdown and separate customization screens. Selecting a type applies its remembered preset immediately; selecting a preset also applies immediately.
- Keep the display awake while Clocarmus is visible, including paused playback and Settings, and release that request in the background. This must not prevent actual head-unit sleep; display-off alone is not a sleep signal.

#### Divider settings redesign and animated dividers — implemented

Agreed on 2026-11-27. Animation asset: `design/assets/animated-dividers/equalizer.json`. Main-player reference: `design/assets/animated-dividers/visualizer-animated-divider.png`. This replaces the previous flat Default/Hidden/Dotted/Squiggly/Beam selector.

- Appearance > Divider opens a screen following the Background selector pattern: type dropdown, Customize, and Reset all. Dropdown options are None (Default), Static, and Animated. Indicate the active type with a radio button and slight row highlight.
- None renders no divider and disables Customize. Static contains only Line, Dotted, Squiggly, and Beam; do not include another no-divider choice within Static. Animated contains Vertical visualizer (`equalizer.json`), Color line (`Color-Line.json`), and Wave (`wave.json`) using the supplied Lottie assets.
- Selecting a type applies and saves it immediately, collapses the dropdown, and remains on the Divider screen. Static restores its remembered choice, initially Line. Animated restores its remembered choice, initially Vertical visualizer. Customize opens the active type's choices for Static or Animated; choosing a row saves immediately and remains on that screen without a Save button.
- Persist the selected type and remembered Static and Animated choices independently. New installations default to None. Preserve existing users' visible divider selection on upgrade: map a hidden/no-divider value to None, a straight-line value to Static > Line, and Dotted/Squiggly/Beam to their corresponding Static choice. Resolve legacy identifiers by their existing rendered meaning rather than their old Default label.
- Reset all shows “Reset divider to default?” with Cancel and Reset. Cancel changes nothing; Reset activates None, stays on the Divider screen, and retains the remembered Static and Animated choices. Do not reset backgrounds or other Appearance preferences.
- Reuse Background's dropdown behavior: top line/arrow toggles expansion; Back first closes an expanded dropdown; outside taps dismiss and consume that tap without activating controls underneath. With the dropdown closed, normal app/system Back follows Customize > Divider > Settings. Long-press Back returns to the main player under existing rules.
- Apply the chosen divider wherever the existing central divider appears, including browsers, Settings, and overlays. Reuse the shared divider owner; preserve the fixed 50/50 layout and RHD placement. This does not change horizontal separators within lists or popups.
- Rotate all Animated assets 90 degrees clockwise and center them on the pane boundary. Keep Vertical visualizer white and preserve the original colors of Color line and Wave. Scale each asset proportionally to the shared reference height, retaining its own aspect ratio without changing pane sizes. It is decorative, not driven by audio amplitude or frequency data.
- Loop the supplied animation at its original speed while playback is playing. Freeze its current frame while paused or stopped, and resume from that frame when playback starts again. When no track is selected, display its first frame. Do not introduce audio-analysis permissions or microphone capture.
- Suspend animation when the app is backgrounded or the divider is not rendered. When visible again, follow the current playback state without initiating playback. Preserve animation continuity through normal screen changes using the shared owner; no process-persistent animation frame is required.
- Reuse existing shared controls, settings persistence/error rollback, and layout scaling. Settings remains exempt from automatic browsing return. Existing playback and queue state remain independent of divider edits.

#### Background settings redesign — implemented

Agreed on 2026-11-23. References under `design/screens/settings-screen/`: `01-settings-redesigned-drop-down-collapsed.png`, `02-settings-redesigned-drop-down-expanded.png`, and `03-settings-customize-solid-colors.png`. Use updated assets under `design/assets/settings-screen/`, including `drop-down.svg`, `customize-button.svg`, and `reset-all-button.svg`. This specification supersedes the previous tab-based background selector.

- Appearance > Background opens the new Background screen with Background type dropdown, Customize, and Reset all. Reuse existing shared Back, volume, transport, clock, split layout, RHD placement, and Settings interaction rules.
- The dropdown contains Solid color, Gradient, and Album art. Indicate the active type with both its radio button and slight row highlight. Album art is selectable. Customize opens the Blur album art toggle.
- Choosing an enabled type applies and saves its remembered preset immediately, collapses the dropdown, and stays on the Background screen. Selecting Gradient does not automatically navigate to its choices; Customize opens those choices.
- Remember the last chosen solid preset and gradient preset independently across restarts. Each initially defaults to its own Default preset. Switching from Indigo to Gradient and back to Solid color restores Indigo; a type switch does not reset its remembered preset.
- Show “Solid color (Default)” in the collapsed dropdown and its solid-type option when the remembered solid preset is Default. Show “Solid color” when that preset is Indigo, Coffee, or Grey. Keep Gradient and Album art labels unchanged.
- Customize opens the choices for the active type. Retain the existing Solid presets Default (black), Indigo, Coffee, Grey and Gradient presets Default, Modern, Law, Potion, Lava, with existing swatches/selection indicators. Remove both Normal and Gradient tabs from these choice screens.
- Selecting a preset applies and saves it immediately and leaves the user on the customization screen. There is no Save button. Existing persistence failure rollback/error behavior applies to both type and preset changes.
- Reset all opens a confirmation with the exact message “Reset background to default?” and Cancel/Reset actions. Cancel changes nothing. Confirming activates Solid color and sets its remembered preset to Default, updates the label to “Solid color (Default)”, turns Blur album art off, and stays on the Background screen. Preserve the remembered gradient preset and all other Appearance settings.
- Back first closes an expanded dropdown without changing selection. Tapping its top line/arrow toggles it closed; tapping outside also dismisses it and consumes that dismissal tap so controls underneath do not activate.
- With the dropdown closed, ordinary app Back and Android Back follow Customize > Background > Settings. Long-pressing the shared Back button returns to the main player under the existing rules. Settings remains exempt from automatic browsing return.
- Preserve existing saved background choices on upgrade: derive active type and its remembered preset from the saved selection, and initialize any previously unrecorded other-type preset to Default. Do not reset the user's applied background merely because the selector UI changes.
- The original redesign shipped Album art as a disabled placeholder. The feature below enables embedded-art backgrounds with fixed presentation; arbitrary image selection and artwork customization remain out of scope.

Implemented and validated on 2026-11-23. The applied `background` preference remains compatible;
new `solidBackground` and `gradientBackground` keys retain each type's preset through the existing
committed save and rollback path. Four host regression tests cover all legacy selections,
independent preset memory across reloads, reset scope, and invalid remembered values.
`assembleDebug`, `assembleDebugAndroidTest`, `verifyDebugCompatibility`, and `lintDebug` pass
(lint: no errors, 60 warnings). Host tests: 198 passed, one opt-in scalability measurement skipped.
Two focused UI instrumentation tests pass on both API 23 (`headunit_a6`) and API 31
(`clocarmus_splash_api31`), covering type/customize/reset navigation, disabled Album art,
Android/shared Back, consumed outside transport taps, and long-press Back from the open dropdown.
Manual API 23 checks also cover RHD, a visible status bar, and outside-clock dismissal. All three
updated references were visually compared; captures are under `build/visual-comparison/settings-background*`
and `build/visual-comparison/background-redesign/`. Physical head-unit validation remains pending.

System-bar flash follow-up (2026-11-23): the dropdown now renders in the Activity's root
Compose overlay instead of a separate Android window. Activity focus and its system-bar
policy remain unchanged; the overlay shields both panes and hides their controls from
accessibility until dismissal. A third UI regression records focus-loss callbacks through
opening, type selection and Back. All three tests pass on API 23 (`headunit_a6`), API 29
(`headunit_a10`) and API 31 (`clocarmus_splash_api31`); build, unit tests, lint and compatibility
checks pass. A recording of repeated real touches on `headunit_a10` shows no bar glyphs
across 271 sampled frames, including header toggles and outside-clock/Android Back dismissal.
Recording and analysis: `build/visual-comparison/dropdown-immersive/`.

#### Album art background — implemented; transition timing updated

Agreed on 2026-11-23. Reference: `design/screens/main-player-screen/02-main-player-album-art-bkg.png`. Enable Album art in the existing Background type dropdown when this feature is implemented.

- Selecting Album art saves the type, collapses the dropdown, and retains the independent remembered solid/gradient presets. Customize exposes the Blur album art toggle below; cropping, darkening, delay, and fade duration remain fixed. Existing save-failure rollback and confirmed Reset all behavior still apply.
- Use only artwork embedded in the selected audio track. Do not use configured overrides, folder images, online art, or the generic missing-art placeholder. No new artwork picker is included.
- Render one centered image across the full main-player background behind both panes. Scale proportionally to fill, cropping overflow without stretching or tiling. Apply a 70%-opaque black overlay to the background image only; leave foreground artwork, text, controls, and clock at their existing appearance.
- Main-player Queues, Track info, Manage playlists (including its nested prompt), and the app drawer retain this background behind their existing surfaces. These are explicit exceptions to the main-player-only scope. When those flows originate from browsing/Settings, their background follows that originating screen instead.
- Menus, browsers, Settings, and other non-player screens use the remembered solid-color preset while Album art is the selected type. Preserve existing splash/onboarding branding. Main-player missing-art fallback is always Default black, independent of the remembered solid preset.
- Timing update implemented on 2026-11-24: apply the three-second stability delay only to track changes caused by Previous/Next commands, including on-screen transport, steering-wheel controls, and media commands. Each further Previous/Next track change restarts the delay, whether playing or paused. Keep the existing background during the wait while foreground metadata/artwork update normally.
- Natural completion and automatic advancement have no artificial delay, including Repeat All wrapping and a scheduled Play next entry reached through natural completion. Browser/Queue selections and other non-Previous/Next selection changes also become eligible as soon as their artwork is ready. Determine timing from the cause of the selection change, not simply from playing/paused state or which view is visible.
- Fade the outgoing background away over 500 ms to reveal the prepared new background underneath once eligible and ready. “Immediate” removes the three-second wait, not this fade. Do not insert a separate fade-through-black stage; retain consistent darkening.
- Missing or unreadable embedded artwork transitions to Default black with the same 500 ms fade, subject only to a Previous/Next delay when applicable. If decoding is unfinished, retain the existing background until the result is ready, without adding another wait afterward. Discard stale results for tracks no longer selected.
- A non-Previous/Next track change cancels any pending transport delay and makes the latest selection eligible immediately; another Previous/Next track change starts a new three-second delay. Seeking, ±10-second controls, pause/resume, and playback progress do not start or restart artwork timing. Previous that only restarts the same track does not require a new artwork transition.
- Entering Album art mode has no artificial delay; transition as soon as the current embedded art or fallback is ready. Returning to the player shows prepared eligible artwork immediately, waiting only any still-applicable remainder of a Previous/Next delay. Navigation and permitted overlays do not restart timing. Repeat One and identical artwork retain the background without a redundant transition.
- Avoid redundant fades when consecutive tracks contain identical embedded artwork. Changing to Solid color or Gradient, including a confirmed reset, cancels pending artwork work/transitions and applies the chosen preset immediately; late results must not override that choice.
- Keep loading/decoding off the UI thread, use display-sized images and bounded caching, and guard pending work by current track/type identity. Background preparation must not delay startup, transport response, or audio playback. Persist the chosen type through the existing settings path; timer/animation state is transient. Use black when a new player session has no previous artwork background to retain.


Base feature implemented on 2026-11-23. The 2026-11-24 cause-dependent timing update is implemented; the original validation below predates that update. The additive `ALBUM_ART` applied preference preserves both
remembered presets without changing library/checkpoint formats. Preparation is owned outside
pane navigation; artwork-path/size updates retain the track's stability deadline. See
[background ownership and preferences](docs/compatibility-and-contracts.md#background-preferences).

Validation: `assembleDebug`, `testDebugUnitTest` (205 passed, one skipped), `lintDebug`,
`verifyDebugCompatibility`, and `assembleDebugAndroidTest` pass. Four focused instrumentation
tests pass on API 23 (`headunit_a6`) and API 31 (`clocarmus_splash_api31`), covering enabled
Album art, disabled Customize, existing settings navigation/reset, sampled decoding, content
identity, and corrupt-image fallback. Debug-fixture screenshots and local interaction checks
cover centered fill/darkening, Track info, Manage playlists/naming, solid menu scope, immediate
player return, retained art during the stability delay, missing-art black, and independent
remembered Indigo. Captures are under `build/visual-comparison/album-art/`. Physical head-unit
validation and representative real-library artwork/performance acceptance remain pending.


Transition timing validation (2026-11-24): debug/instrumentation APK builds, unit tests
(208 passed, one skipped, including nine artwork-state tests), lint, and compatibility
checks pass. All 56 playback/background UI/embedded-decoder instrumentation tests pass
on API 23 (`headunit_a6`) and API 31 (`clocarmus_splash_api31`). Coverage includes
transport deadlines, explicit reselection, real decoder completion during a pending wait,
Repeat All, asynchronous shuffle selection while paused, and immediate Play continuation
after a scheduled stop. The pending-ordering check exposed and fixed paused Next leaving
shuffle preparation suspended. The API 23 album-art visual comparison is under
`build/visual-comparison/album-art-timing/`; normal launch was restored afterward.
These are emulator checks; physical head-unit and representative-library acceptance
remain pending.

#### Album art background blur toggle — implemented

Agreed on 2026-11-27. Extend Background > Album art > Customize with a single toggle labeled “Blur album art”, reusing existing Settings layout and toggle controls.

- Enable Customize for Album art. Blur defaults off for both new installations and existing preferences without this setting. Persist it independently across restarts and switches between background types.
- Use one fixed, moderate blur strength with no strength slider. The implementation uses three edge-clamped box passes with radius 2.5% of the viewport long edge, on a cropped copy capped at 256 pixels; perceived strength scales with the display.
- Blur only the embedded-art background image, before applying the existing 70%-opaque black overlay. Keep foreground album artwork, text, clock, controls, and popup surfaces sharp.
- Follow the existing Album art background scope, including its permitted main-player overlays. Solid/gradient backgrounds and black missing-art fallback are unaffected. Preserve centered proportional cropping, artwork source rules, and current selection-cause timing/500 ms transition behavior.
- Toggle changes apply and save immediately without a Save button or the three-second Previous/Next delay. Update the currently displayed background as soon as processing is ready; do not restart or bypass a pending track-change delay. The latest blur preference must also apply to incoming artwork when it becomes eligible.
- Do image processing off the UI thread using bounded, display-sized resources. Prevent outdated blur/track results from replacing newer state when toggling rapidly or changing tracks/types. Preserve API 23 support; use the compatible CPU implementation rather than newer platform blur APIs.
- Preserve existing settings save-failure rollback/error behavior. Background Reset all retains its exact confirmation “Reset background to default?”; Cancel changes nothing, while Reset activates Solid Default and turns blur off, preserving the remembered gradient preset and unrelated settings. Divider reset does not change blur.
- Normal app/system Back returns from Album art Customize to Background. Long-press Back returns to the main player. Reuse Settings' exemption from automatic browsing return and preserve playback/queue state throughout.

#### Opt-in autoplay and boot opening

- Allow music auto-playback on start remains available, off by default. With it off, fresh launches, boot, and detected sleep/wake restore paused under the existing policy.
- With it enabled, a qualifying fresh manual launch, boot startup, or reliably detected head-unit wake may resume the restored selected track at its saved position only if playback was active before the preceding unexpected termination/shutdown or detected sleep. Preserve the exact queue/session; this is not a reshuffle or a new browser selection.
- Previously paused playback, natural queue completion, and a triggered Stop after never qualify. Distinguish a deliberate pause/stop from the app's pause caused by a reliable sleep signal; record whether playback was active immediately before sleep. Unknown or inconsistent eligibility must not be treated as evidence of active playback.
- Calls, audio-focus loss, output disconnection, and drive removal clear autoplay eligibility and require explicit Play. A later restart/wake cannot bypass those interruption pauses. Navigation ducking alone is not such a pause; a user pause during ducking is.
- Make one autoplay attempt for a qualifying startup/wake. If the selected track is unavailable or focus cannot be obtained, remain paused without skipping to another track or retaining a delayed retry. Later mounting, permission recovery, focus gain, and output reconnection must not trigger another attempt. Implementation requirement: deduplicate boot/launch/wake callbacks and clear failed eligibility; do not let a subsequent restart revive a denied resume request without new explicit playback.
- Enabling autoplay applies to subsequent qualifying events, never the toggle action or onboarding completion. Reconnecting an Activity to a live playback service preserves its current state and does not trigger a startup attempt.
- Open app after boot is a separate setting, off by default. It requests best-effort UI opening where Android allows; it does not enable autoplay. If boot opening is blocked or disabled, manual launch remains available and follows the separate autoplay policy. No guarantee of forced foreground opening on every Android/head-unit build. When Clocarmus is the selected Home app, Android Home startup is independent of this setting; the Launcher section specifies the disabled control and explanatory state.
- Persist autoplay eligibility, interruption/stop reason, and sleep-resume intent consistently with the selected occurrence and session version. Default new/missing preference keys to off. Startup recovery initializes a coherent paused state before any explicitly eligible policy action; corrupted-snapshot fallback itself remains paused and never starts audio as recovery.

### Optional Launcher mode and app drawer — implemented

Agreed on 2026-11-11. Original references: `design/screens/app-drawer/01-app-drawer.png` (closed) and `design/screens/app-drawer/02-app-drawer-opened.png` (open), with supplied assets under `design/assets/app-drawer/`. Launcher mode is optional and off by default; ordinary music-player operation remains available.

Implementation before the 2026-11-16 redesign: Advanced Launcher mode and best-effort boot-opening settings, optional nonvisual Home entry, Android Home selection and safe disable reconciliation, off-thread launchable-app/icon discovery, nine-app vertical pages, session page retention, RHD placement, and independent drawer inactivity are implemented. The existing clock and content-pane UI are reused. A Home entry forwards an explicit navigation event to the existing singleTask player; it does not forward CATEGORY_HOME, which can create a separate Home-type player task on newer Android versions. Home and boot-opening entry never request demo autoplay. Real service/autoplay eligibility and physical-head-unit boot/wake integration remain pending under their existing sections.

Validation: `assembleDebug`, all 112 unit tests, and `lintDebug` pass. API 23 checks cover chooser cancellation, nine-entry pages and page retention, external Settings launch/return, timeout/background retention, Back priority, RHD, fresh Home staying paused with autoplay enabled, and Home closing Settings/drawer while retaining the live playing player. API 31 checks cover the role chooser, cancelled disable, verified switch-away/disable on return, and Home routing to the existing playing player. Captures and local interaction checks are under `build/visual-comparison/launcher/`. Package-change edge cases, boot restrictions, and OEM hardware behavior still require broader validation.

#### Settings, Home eligibility, and default selection

- Add an Advanced section below Appearance in Settings. Add the Launcher mode toggle with this exact description beneath it: “Make Clocarmus behave as a launcher for persistent app boot.”
- Enabling the toggle makes Clocarmus eligible in Android's Home-app chooser and opens the conventional Android default-Home selection workflow. The app must not silently assign itself as default. When off, its optional Home entry is disabled; retain ordinary app launching independently.
- If the user cancels or chooses another launcher, leave Launcher mode enabled and keep Clocarmus eligible. Display actual default status, including “Not the default Home app”, and provide Choose Home app to revisit Android's selection workflow.
- If another launcher becomes default through system Settings, retain the enabled preference and update the displayed status on return. Never reopen the chooser repeatedly or try to reclaim the default automatically.
- If disabling while Clocarmus is default, guide the user to choose another Home app first. Disable Home capability only after verifying the switch succeeded. Cancellation leaves Launcher mode enabled. If no other usable Home app exists, retain the enabled state and explain that another launcher must be enabled or installed first. If Clocarmus is not default, disable immediately.
- Treat enabled capability, requested disable, and actual default-Home status as separate states. Reconcile on return from system UI rather than assuming a successful chooser launch means a changed default. Keep ordinary access to Clocarmus and Android Settings throughout the workflow.

#### Home, boot, and playback

- Once selected as Home, pressing Android Home returns directly to the main player and clock, closing the drawer, browsing, Settings, and popup stack. Preserve playback, position, queue, modes, and already committed edits; discard unfinished UI input under the existing return-home rules.
- A Home-button activation never triggers autoplay, including when Android must recreate the process. Qualifying boot/reliably detected wake events still use the agreed opt-in previously-playing policy. Merely entering/re-entering Home is not evidence of boot/wake; implementation must distinguish qualifying events without turning ordinary Home navigation into a resume request.
- Android may open its selected Home app regardless of Open app after boot. While Clocarmus is the actual default Home app, disable that setting's control, retain its saved value, and explain that Android opens the selected Home app independently. Restore the control with its retained value when Clocarmus ceases to be default. Launcher mode enabled but not default does not disable the boot control.
- Keep autoplay independent of launcher selection. Launcher status grants no entitlement to bypass focus, availability, interruption, or restoration rules. Returning from another app preserves the existing service state.
- Launcher mode does not promise an immortal process, forced foreground takeover, kiosk restrictions, or reliable ignition/wake behavior on every OEM. Follow Android's conventional Home workflow and validate it on the actual head unit. No device-owner provisioning or kiosk mode is part of this feature.

#### App drawer access, contents, and paging

- When Launcher mode is enabled, show the drawer button beneath the clock wherever the clock pane normally appears, including music browsers and Settings, regardless of whether Clocarmus is the current default Home app. Hide it when Launcher mode is off and during splash/onboarding.
- The drawer button joins the main-player inactivity fading group. Apply the same 10-second delay, 500 ms fade to 20%, touch restoration, and Disable buttons fade out override. Existing screen-specific fade suspension still applies; do not introduce fading across browsing/Settings. Opening the drawer suspends main-player fading as another active panel; closing it restores controls and starts their normal fresh interval.
- Opening the drawer replaces only the clock pane with the reference grid. Keep player/content-pane controls usable and preserve its screen/state. With RHD enabled, the drawer follows the clock pane to the left without mirroring its controls.
- Show launchable apps alphabetically by displayed name with actual icons. Exclude Clocarmus itself; provide Android Settings and refresh in the drawer menu, with search, pins, and native App info access.
- Use four-column, three-row vertical pages and tappable vertical page indicators. Every explicit drawer opening starts on page one. If a refresh shrinks the list while the drawer is open, clamp to the nearest remaining page.
- Refresh after app install/removal/disable changes and when returning to Clocarmus. Discover only entries that can actually be launched through supported Android mechanisms; validate package visibility and launch behavior for supported API levels during implementation. Avoid blocking the UI while loading icons/list data.
- Launching an app or Android Settings successfully closes the drawer. Music continues unless the external app causes an audio interruption under existing focus rules. Returning shows the clock. If launch fails, keep the drawer open, show a brief explanation, and leave playback unchanged.
- The drawer Back arrow and Android Back from the grid close the drawer and restore the clock without navigating the content pane. Android Back dismisses an open menu or popup first. Android Home follows the main-player-and-clock rule above when delivered to Clocarmus as Home.

#### App drawer redesign — implemented; broader platform acceptance pending

The [December drawer design](#app-drawer-redesign-and-horizontally-paged-dock) specifies the current layout. Reference 04 under `design/screens/app-drawer/` still depicts app options. Reuse the drawer owner, shared controls, transitions, and RHD placement, along with the originating content pane and external-launch behavior.

- Long-pressing an app opens the reference 04 popup in the drawer pane, showing its icon/name, Pin or Unpin, App info, and Close. Hide and block the underlying grid while the popup is foregrounded. A recognized long-press must not also launch the app.
- Close or Back dismisses the foreground popup before closing the drawer. Blank-space taps leave the popup open. Nested app options opened from search return to search on Close/Back; Pin/Unpin and successful external launches follow their specific destination rules below.

Implementation (2026-11-16): fixed drawer-specific SVG actions, page-one opening, ordered component-identity pins, pane-local app options and app-name search, native Android App info, serialized off-thread refresh with retained results on failure, and popup-aware drawer timeout are implemented. Pins use the private `drawer_pins` preferences, key `components_v1`, an ordered JSON array of flattened Android component names. Hidden pins retain their order. A non-replacing package-removal broadcast removes that package's pins. Discovery absence alone never removes a pin. Validation: 193 JVM tests and 52 Android instrumentation tests on API 23 pass, as do debug build, lint, compatibility checks and Android test APK assembly. Manual API 23/API 31 checks cover options, saved pinning, search/keyboard/Back, and native App info; captures are under `build/visual-comparison/app-drawer/`. Physical head-unit and broader package-change acceptance remain pending.

##### Pinned apps

- Persist pins and their confirmed dock order across app/process restarts by component identity. Start with the existing saved order and append new pins. Pinned apps also keep their alphabetical grid positions and share the same Pin/Unpin state.
- Show the centered empty-dock message when there are zero saved pins. Show one row of up to four icons per horizontal page below the grid, with page dots when there are multiple dock pages.
- Long-pressing either copy of a pinned app shows Unpin. Pin/Unpin applies immediately, dismisses the options/search flow, and returns to page one. Dock options also offer **Drag and drop**.
- Retain pins for temporarily disabled or unavailable apps, show placeholders in their saved positions, and restore their icons when they become launchable again. A failed refresh or missing discovery result alone is not confirmation of uninstall. App updates must not be treated as uninstallations.

##### Search popup

- Search opens a popup with an app-name input above a scrollable list of icons/names. Clear and Close sit above the lowered search panel and use matching filled buttons (updated 2026-11-16). Focus the input and automatically open the keyboard.
- Filter as the user types using case-insensitive substring matching on displayed app names. Include pinned and unpinned apps, each identity once, sorted alphabetically. Empty input shows all eligible apps; no matches shows “No apps found”.
- Tapping a result launches it under the existing drawer launch rules. Long-pressing a result opens the same app options, with Pin/Unpin reflecting shared pin state.
- Clear empties the query and shows all results. Close clears the query, hides the keyboard, and returns to the drawer grid. Android Back first hides the keyboard, then closes search on a subsequent press; when app options is foregrounded, dismiss that level first.

##### Native App info and refresh

- App info launches Android's native app-details screen for the selected app. On success, close the drawer and popup/search stack; ordinary return to Clocarmus shows the clock. On launch failure, retain the options popup and show a brief explanation. Preserve playback under the existing external audio-focus rules.
- Refresh manually rediscovers launchable apps and icons, including newly installed, removed, and previously missing apps. Keep existing automatic refresh on package changes and return to Clocarmus.
- Show a loading state while refreshing, prevent overlapping refreshes, and keep discovery/icon work off the UI thread. Preserve the current page where possible and clamp it if necessary. On failure retain the previous list and all pins, with a brief failure message.
- Keep the existing exclusions, package-visibility boundaries, and supported launchability checks. Manual refresh does not guarantee access to apps Android does not expose as launchable.

#### Drawer inactivity and background lifecycle

- Use the same configured duration as browsing's automatic main-player return: currently 15 seconds. Start on drawer opening. User activity anywhere in Clocarmus, including the drawer, player, browsing, and Settings, resets this drawer timer.
- Holds/drags anywhere in Clocarmus defer timeout while a finger remains down; begin a fresh full interval after release. Clock ticks, progress updates, and automatic track changes are not activity.
- Suspend drawer inactivity timeout throughout search and app-options popups, including nested options and a search popup whose keyboard has been hidden. Start a fresh configured interval only when returning to the normal drawer grid; popup dismissal must not expose an expired callback.
- Drawer timeout closes only the drawer and restores the clock, leaving the content pane unchanged. Preserve each screen's independent browsing-return rules; opening the drawer must not arm a main-player return from Settings or override its cancellation policy.
- Backgrounding without a successful drawer app launch suspends the timer and retains the open drawer. Ordinary return preserves it with a fresh full interval. Home activation instead closes it and returns to the main player. Successful drawer launches already close it and therefore do not reopen on return.
- Keep drawer timeout, browsing return, and main-player fading as distinct state machines sharing activity observations where appropriate. Cancel stale drawer callbacks on close, mode disable, Home, or screen lifecycle changes; never let an old timer close a newly opened drawer.

### Folder filtering

Agreed on 2026-12-04. Implemented in the player and local library. The first configured grant is the main source when multiple grants are present.

- Place **Filter** beside Folders on the second menu page. Match the other categories’ orange pressed state. The main player's notification position displays the direct shortcut while filtering is enabled, as specified in the Main Player and Shared Playback Controls Redesign. Back returns to the screen that opened Filter. [Menu](design/screens/folder-filter/folder-filter-menu.png) · [SVG assets](design/assets/folder-filter/)
- Use the main source selected in onboarding or Settings as the checkable root. Show the full folder tree within that grant, including excluded branches. Show folders only. Tapping a folder label or expander expands or collapses its children. Tapping the checkbox changes selection. Tracks directly inside a folder follow that folder’s checkbox.
- Begin with every folder checked. Checking or unchecking a folder sets the entire branch to that value and clears earlier descendant exceptions. The user can then change any child independently. Newly discovered subfolders inherit their parent’s choice. Checking the root selects everything again.
- When disabled, render the Enable toggle and folder tree at 50% opacity. Keep the toggle operable and lock row expansion and checkbox edits. Enabling restores full opacity and the remembered selection. **Deselect all**, immediately right of the volume bar, clears every checkmark in either state. An enabled filter with an empty selection includes zero tracks. A disabled filter makes the whole source playable, even with an empty remembered selection. [Disabled screen](design/screens/folder-filter/folder-filter-disabled.png) · [Enabled screen](design/screens/folder-filter/folder-filter-enabled.png)
- Stage toggle and checkbox edits together. Update the screen immediately, then apply the final settings once on leaving via in-app Back or Android Back. Pressing Android Home keeps edits pending and playback uses the last applied settings. Returning to the app resumes the Filter screen with its edits intact.
- Apply the committed selection across library searches, track lists, artist, album, genre and year groupings, counts and playback collections. In the Folders browser, hide excluded branches while retaining the ancestor path to every included folder. Filtering preserves the underlying library, saved playlist memberships and music files.
- Remove every excluded occurrence from the live queue and preserve the order and identities of surviving occurrences. Disabling Filter makes tracks available again without reinserting removed entries. If the current track survives, preserve its position and playback state. If excluded, immediately advance to the next included occurrence, keeping playing playback active and paused playback paused. If none follows, stop and clear the current track.
- Persist the applied toggle and selection for the main source. Disconnecting and reconnecting the same source preserves both. Replacing the source in Settings starts the replacement with Filter disabled and every folder checked.

## 3. Library, playlists, and persistence

### Sources and discovery — implementation in progress

Agreed on 2026-11-07; scan-performance and identity tradeoffs updated on 2026-11-28. The real library now implements selected-source discovery, persistence and browser integration. Phase 3 below records the implemented performance revisions and remaining acceptance work.

#### Source scope and exclusions

- Index only folders explicitly selected by the user on internal storage or accessible USB/SD storage. Include subfolders recursively; do not automatically import unrelated device audio.
- Support excluded subfolders within each selected source. Exclusions apply to that source only: a location excluded from one source remains eligible if another selected source includes it without exclusion.
- Overlapping selected folders must index the same physical location only once. Identical copies at different locations remain separate library entries.
- Include supported audio regardless of duration, filename, or Android music classification. Source selection and exclusions determine membership; do not apply a short-track filter.

#### Scanning and refresh

- Run incremental background refresh on app startup and selected-drive reconnection. When supported, detected changes within selected folders also trigger refresh; combine bursts into one incremental refresh. Do not promise reliable live detection on every provider/device; manual rescan remains available.
- Offer both Rescan this source and Rescan all sources. Both update existing records incrementally, preserving identity and memberships; neither is a destructive rebuild.
- Keep all traversal, metadata reads, artwork work, and content inspection off the UI thread. Existing indexed music remains browsable and playback remains usable during refresh; startup must not wait for a complete scan.
- During the first scan, publish completed imports progressively so tracks can be browsed and explicitly played before the scan finishes. Scanning never starts playback automatically.
- Use one coordinated scan at a time. Combine repeated requests for a source already being scanned; queue newly requested sources. Implementation detail: do not lose a change reported after its directory was already visited—retain dirty state for a follow-up pass where needed.
- Allow cancellation. Preserve completed imports/updates, mark the scan incomplete, and never mark unvisited files missing because of cancellation, failure, permission loss, or disconnection. Confirm absence only from successful traversal of the relevant accessible scope.
- Report added, updated, confirmed-missing, and failed-file counts and elapsed scan time in an in-app summary, with failure details and an explicit incomplete/cancelled state. No scan-completion notification is requested.
- Cache identity and metadata work instead of rereading every unchanged file on every refresh. Keep scan/reconciliation results versioned for stable queue snapshots and Genuine Shuffle's cached membership access.

#### Availability, cleanup, and source removal

- Disconnected-source tracks remain visible as unavailable, retaining favorites and playlist memberships. Playback skips unavailable queued entries under the existing finite-skip rule; disconnecting the drive containing the playing track pauses instead of advancing. Reconnection refreshes availability without starting playback.
- If a completed scan confirms a file missing from an accessible source, retain its record as unavailable until explicitly removed. Preserve references for a confidently matched return. A failed/incomplete scan is never evidence that all missing files were deleted.
- Lost folder permission preserves the source and records, marks it inaccessible, and offers Grant access again. Restored access triggers refresh, never playback.
- Provide Remove unavailable tracks with a preview and confirmation. Despite its broad label, only files confirmed missing by completed scans qualify; exclude disconnected/permission-blocked sources and read failures without confirmed absence. Remove eligible library records and playlist/favorite references, never physical files. Revalidate eligibility before committing cleanup.
- Explicit source removal and adding an exclusion require confirmation explaining the affected library and playlist/favorite entries. Remove entries no longer covered by any selected, non-excluding source; do not delete physical files. Tracks still covered elsewhere retain identity and references, with availability reflecting actual access.
- If confirmed source removal or exclusion removes the currently playing track from the library, stop playback and clear that selection without automatically starting another song. This is distinct from temporary drive disconnection, which preserves restoration state. Tracks retained through another source are unaffected by the removal.
- Undoing an exclusion or re-adding a removed source imports eligible files again. Deleted playlist/favorite memberships do not automatically return. Reconnecting an existing source instead restores its preserved records and memberships.

#### Identity, metadata, and scan errors

- Updated by agreement on 2026-11-28: prioritize fast scans and omit full-file content hashing. Preserve stable track identity, favorites, playlist memberships, and history when provider authority/document ID stays the same. Moves/renames changing that identity can import a new track without transferring memberships; retain the old unavailable entry until explicit cleanup. Do not infer identity from matching titles, sizes or partial hashes.
- Identical physical copies at different provider locations remain separate entries. Normal scans do not compute relocation fingerprints; a new provider identity does not inherit an unavailable entry's references by guesswork.
- Refresh externally edited tags at the same location while preserving identity and memberships. Moving and editing a file simultaneously may prevent confident identification; that limitation is accepted. This does not establish a rule for an unrelated file replacing the original at the same location.
- Import otherwise supported tracks without tags or artwork. Use filename for missing title, Unknown artist/Unknown album, and local placeholder artwork; preserve the existing Unknown year rule. Store raw tags separately so Track info does not misrepresent display fallbacks as file metadata.
- Continue scanning after individual unreadable/corrupt-file errors and record them in the summary. Keep already-known unreadable tracks as unavailable with cached metadata. Newly found files that cannot be identified as supported audio appear in failure details rather than as playable entries; ordinary unrelated non-audio files are simply outside the import scope.
- Refresh displayed tags/artwork without restarting playback. Keep active queue membership and order stable; discoveries become eligible when the next queue/session snapshot is created. Removed/unavailable queued tracks follow the existing skip rules, and explicit source removal of the current track follows the stop rule above.

### Playlists, favorites and recent lists — functionality interview complete, implementation pending

Agreed on 2026-11-09. Existing demo interfaces remain applicable; transactional real-library storage and actual playback-start integration remain pending.

- Custom playlists have unique track membership and user-controlled order. New additions append; playback queues may independently contain duplicate occurrences. Create, rename, delete, membership changes, and reorder preserve stable playlist identity except on deletion.
- Trim surrounding whitespace from names; reject blank names, case-insensitive duplicates, and reserved names Favorites, Recently added, and Recently played. Rename preserves membership and order. Built-in collections cannot be renamed or deleted.
- Removing an individual playlist entry or favorite is immediate and needs no confirmation. Deleting a custom playlist requires confirmation and removes its membership records, never files or the active playback queue.
- Playlist edits/deletion leave an existing queue snapshot unchanged. A future shuffled Repeat All session uses updated membership when the source playlist exists. If that playlist was deleted, use the retained collection snapshot until another collection is selected; do not silently substitute the entire library or recreate the deleted playlist. Preserve that snapshot independently of temporary queue edits and exclude unavailable/removed library tracks under the existing library/playback rules. Recreating a playlist with the same name does not restore its former identity.
- Keep one shared Favorites collection, ordered newest-favorited first. Removing and re-adding a favorite gives it a new timestamp and moves it to the top. Membership changes never affect playback.
- Retained unavailable tracks can be added to or removed from custom playlists and Favorites. Availability restrictions on playback must not disable metadata-only membership management. These actions do not restore audio access.
- Playlist detail screens display unavailable track rows at 50% opacity, including unresolved entries in file-backed playlists.
- Manage playlists checkboxes apply changes immediately without Save or membership-removal confirmation. Persist playlist/Favorites edits transactionally. If saving fails, retain the last successfully saved state and show an error rather than reporting success for a change that disappears on restart. Keep the UI responsive while saving; any pending presentation must resolve to committed state, not false success.
- Recently added holds 50 distinct tracks, newest initial-import time first. Unchanged rescans, reconnections, and identity-preserving moves do not reset import time. Explicit deletion/re-import follows the library identity rules.
- Recently played holds 50 distinct tracks, newest playback start first. Count actual new playback starts, including explicit replays and every Repeat One iteration, moving the track to the top without duplicates. Ordinary pause/resume, seeks within a track, failed starts, unavailable selections, and paused restoration do not count. Detect actual playback iterations rather than equating every playing-state callback with a new start.
- Both recent lists are read-only: no Clear action, per-entry manual removal, or reordering. They update through import/playback events, the 50-track limit, or explicit removal of underlying library records. Disconnection alone preserves retained entries.
- No local playlist/favorites export/import in v1. Keep existing overview-versus-player-popup creation behavior and membership UI/navigation rules.

### Logical data model

Keep all data on the device:

- Selected source: stable ID, granted folder reference, display name, access/scan status, and source-specific excluded subtree references. Track source coverage separately so overlapping sources share one location record.
- Track: stable app ID, source/location reference, availability with reason (including source disconnected, access lost, confirmed missing, or unreadable), metadata, duration, artwork reference, file attributes/content identity, first-import timestamp, and scan evidence needed to distinguish confirmed absence from incomplete traversal.
- Scan state: source/scope and membership version, progress, pending refresh/dirty state, successful traversal evidence, completion/cancellation status, and summary/failure details. Prevent stale scans from undoing source/exclusion changes.
- Track genre memberships: original display values and normalized matching keys, supporting multiple explicit values per track without duplicate membership.
- Playlist and ordered playlist membership, with unique track membership per playlist.
- Favorites with membership timestamps, and distinct-track recent playback-start timestamps.
- Playback snapshot: queue with stable occurrence IDs (distinct from track IDs), selected occurrence/index, position, shuffle order, repeat mode; extend with explicit next-track scheduling order and the optional stop-after occurrence marker when Track Options scheduling is implemented. Restore paused by default, subject to the opt-in autoplay policy; include eligibility and interruption/sleep intent consistently with session state.
- Shuffle collection provenance: external scope/query identity or manual collection identity, retained collection snapshot/original order, occurrence multiplicities, deliberate replay intent separate from consumption, previous generated order/history, and comparison inputs for prepared queues. A transient browser query or a generated order must not replace the retained source definition.
- Preferences: onboarding completion and first unfinished step, autoplay and boot-opening switches, appearance/display settings, 12/24-hour clock mode (date fixed DD-MM-YYYY), and shared source configuration.
- Bounded local diagnostic events.

A provider authority plus opaque document ID identifies a physical copy. The serialized fingerprint field remains for backward decoding, but new metadata reads leave it empty; an empty fingerprint is never relocation evidence or a uniqueness constraint. Legacy fingerprints do not trigger background full-file hashing or a forced metadata refresh. Use transactional persistence for playlist changes and identity reconciliation. Deleting a playlist never deletes audio files.

## 4. Playback and platform behavior

Validate MP3, M4A containing AAC, OPUS, FLAC, OGG Vorbis, and WAV using representative fixtures. Do not promise every codec profile or container variant merely because an extension is recognized.

- Playback runs independently of UI navigation and continues in the background.
- Support thumb-drag-only seeking with preview and release-to-commit, +/-10 seconds, shuffle, repeat one, repeat all, and repeat off. Taps on the seek bar never seek.
- Previous restarts the current track after three seconds of playback; otherwise selects the previous track.
- Volume slider controls Android media volume continuously during valid drags from its invisible fill-endpoint target; taps never change volume. Integrate standard media-session controls for supported steering-wheel/media buttons.
- Persist track, position, entire queue, shuffle order, and repeat mode. Restore paused by default after fresh app restart, boot, or head-unit sleep/wake; the Settings interview defines the opt-in, previously-playing exception.
- Returning to a still-running background session leaves playback unchanged. Do not equate ordinary UI backgrounding with head-unit sleep.
- Navigation prompts temporarily lower volume. Calls and another music app taking over pause playback; remain paused until explicit Play.
- Skip unavailable/unplayable queued entries with a brief message; stop when no playable entries remain. Avoid infinite skipping under repeat.
- Removing the drive containing the actively playing track pauses instead of automatically advancing. Preserve its restoration state.
- Boot UI opening is best-effort and opt-in/off by default, separate from opt-in playback resumption. Manual launch is acceptable on unsupported devices; apply the same autoplay eligibility rules.

### Playback and queue lifecycle — functionality interview complete, implementation pending

Agreed on 2026-11-09. These rules specify real playback and supersede conflicting demo behavior or older queue wording. Existing UI/demo tests do not establish real-engine compliance. Persistence, restoration, and interruption details are specified in the completed interview section below.

#### Starting playback and collection snapshots

- Selecting an available track from a browser replaces the queue with a snapshot of that browser's displayed tracks and active search/filter scope, and immediately plays the chosen song. Replace existing playback without confirmation. Preserve the existing explicit Play all/Play album shuffle-off rules and collection-scope exceptions.
- With Shuffle off, retain the full collection in displayed order, start at the selected track, and continue toward the end. Earlier entries remain accessible through Previous or Queue; they play automatically only after wrapping with Repeat All.
- Selecting the currently playing song from a browser is a new playback request: rebuild the scoped queue and restart that song. With Shuffle on, apply the agreed user-selected-opening exception and shuffle the remainder.
- Selecting a different Queue occurrence starts that exact occurrence from the beginning without rebuilding the queue. Tapping the current occurrence resumes if paused and otherwise leaves playback uninterrupted; completion/consumed-stop continuation follows the dedicated rules below rather than treating every stopped state as an ordinary pause.
- Play with an empty queue leaves playback stopped and shows “Select a track to start playback.” Do not automatically select library music or reconstruct an old queue.

#### Transport and boundary behavior

- Previous restarts the current track when its position is more than three seconds; at three seconds or less, select the previous playable queue entry. Preserve playing/paused state.
- Next immediately selects the next playable entry, overriding Repeat One, and preserves playing/paused state. Manual advancement consumes the skipped track under the Genuine Shuffle rules.
- At the last entry, Next wraps only with Repeat All; otherwise stop at the end. At the first entry, Previous wraps only with Repeat All (when the three-second rule calls for a previous entry); otherwise restart that first track.
- With Shuffle and Repeat All enabled, forward wrapping starts a fresh shuffle session. Backward wrapping uses the existing queue order and is an explicit navigation exception to automatic shuffle consumption. A paused boundary action must not start playback when background queue preparation finishes.
- Natural completion with Repeat Off retains the queue and final track selection. Explicit Play restarts that final track from the beginning; choosing another Queue entry starts there instead. Distinguish this completed state from scheduled-stop continuation and ordinary pause.

#### Queue edits and scheduling

- Reordering, including moving the current occurrence, preserves current playback and position. Subsequent playback follows the current occurrence's new position in the edited order, including while Shuffle is enabled. Existing rules preventing stale shuffle/scheduling from undoing a manual reorder still apply.
- Removing the current entry selects the next playable entry after it from the beginning, preserving playing/paused state. If none remains after it, stop and clear selection without wrapping, even with Repeat All. Other entries remain in the queue.
- Add to queue appends a new occurrence, allows duplicates, and never starts playback. Adding to an empty queue selects the added track but remains paused. Queue changes do not modify the underlying collection.
- Track-based Play next moves the earliest upcoming occurrence of that track directly after the current entry, or inserts one if none is ahead. Requests are newest-first: A then B gives current → B → A. Preserve paused state, Shuffle, and the relative order of untouched entries. Exact-occurrence Queue actions retain their existing targeting and current-entry restrictions.
- Repeat All with Shuffle off repeats the edited queue, including manually added duplicates and excluding removed entries. Repeat All with Shuffle on builds the next session from the active collection's latest membership and generates a fresh order. For externally sourced collections, temporary queue additions, removals, and reordering affect only the current shuffle session; actual playlist/library edits affect the next collection snapshot. A queue assembled without an external source instead treats its manually maintained contents, including duplicate occurrences, as its collection across shuffled Repeat All. If the source playlist was deleted, use its retained collection snapshot until another collection is selected, as specified in the Playlists interview; do not substitute library-wide membership or carry temporary queue edits into that fallback.

#### Repeat and scheduled stopping

- Cycle the repeat control Off → Repeat All → Repeat One → Off. Default to Off on first use and remember subsequent choices.
- Pending explicit Play next requests override Repeat One. Once those requests are consumed, Repeat One repeats the track reached last. Manual Next also overrides Repeat One.
- Keep one Stop after marker attached to a specific occurrence. A new stop request replaces the marker; ordinary scheduling/reordering preserves it. At marked completion, stop even with repeat enabled, consume the marker, and retain the remaining queue and repeat/shuffle settings.
- Remove the marker when its occurrence is removed or skipped as unplayable. Manually pressing Next before the marked current song finishes clears its marker and advances normally. Explicitly selecting a different Queue entry cancels the pending stop. Pausing or seeking within the marked song preserves it. Queue replacement clears stale scheduling/markers under the existing rules.
- After a scheduled stop, explicit Play continues to the next playable entry rather than replaying the stopped song. At the boundary, wrap only with Repeat All and generate a fresh session if Shuffle is enabled. With no next entry and Repeat All off (including Repeat One), remain stopped. Never fabricate a duplicate to provide continuation.

#### Playback failures and seeking

- If automatic playback cannot open a track or decoding fails, show a brief message and advance to the next playable entry. Attempt each remaining entry at most once during recovery; stop when none can play even with repeat enabled. Do not generate repeated shuffle sessions or loop Repeat One to retry an exhausted failing set. Drive disconnection retains its separate pause/preserve-state rule.
- Explicit selection of a known-unavailable track leaves playback and the queue unchanged and shows “Track unavailable.” If the selected track appeared available but fails when opened, use the bounded recovery behavior above.
- Retain drag-preview/release-to-seek, preserve playing/paused state, and clamp ±10-second actions to track bounds. Seeking backward never resets shuffle consumption or changes the queue. Existing cancellation and non-seekable-track rules remain applicable.
- Seeking to the exact end while playing invokes normal completion, including repeat, explicit next requests, and Stop after. Seeking there while paused remains paused at the end; pressing Play then applies completion rules. This is distinct from Play after already-processed natural queue completion, which restarts the retained final track.

### Persistence, restoration and interruptions — functionality interview complete, implementation pending

Agreed on 2026-11-09. These rules govern the real playback service and supersede generic restoration wording where more specific. Existing demo SharedPreferences snapshots are not validation of production durability or audio-interruption behavior.

#### Restoration and playback intent

- On a fresh app start, restore the selected track, saved position, exact edited queue/occurrence identities, shuffle order and consumption progress, repeat mode, explicit Play next requests, and Stop after state, paused by default. The 2026-11-11 Settings interview adds a separate opt-in autoplay attempt for qualifying previously active sessions; onboarding completion and restoration alone never request playback.
- Returning to a still-running background service reconnects to that same session without pausing, restarting, or rebuilding its queue. Playback may continue while another app is visible or the display is off. Activity recreation must not apply fresh-process paused restoration to a live session.
- If the restored selected track's drive is absent or access permission is lost, retain selection and saved position and show it as unavailable. Reconnection/access recovery does not resume playback. Explicit Play while it remains unavailable shows a message and preserves the session rather than automatically choosing another song; Next can move to another entry under normal transport rules.
- Preserve continuation state explicitly: an unconsumed Stop after marker stays attached to its occurrence; an already-triggered stop stays consumed. Play after restoration advances after a scheduled stop, including the agreed Repeat All boundary behavior, whereas Play after natural Repeat Off completion restarts the retained final track. Also preserve paused seek-to-end state so Play applies completion rules exactly once rather than conflating it with an already-processed completion.
- Swiping Clocarmus out of recent apps does not act as Stop; allow active service playback to continue. Force-stop or process termination can end playback; a later fresh launch restores paused by default and applies only the explicitly eligible autoplay policy. Do not promise service survival against Android/OEM process management.
- Open app after boot and startup autoplay are separate opt-in settings, both off by default, as specified in the Settings interview. When automatic opening is unavailable, manual launch restores the same session and applies the same eligibility policy.

#### Checkpoints, consistency, and recovery

- Target a position checkpoint every five seconds while playing, plus promptly on pause, completed seeks, track changes, and queue/mode changes. “Immediately” means schedule persistence at the transition, without waiting for the next periodic checkpoint or blocking the UI/audio thread on storage.
- Save large queue/order data only on structural changes. Save small cursor/position/mode/continuation updates independently while linking them to the correct queue version; a checkpoint must never combine a new cursor with an incompatible old queue. Include session completion, marker consumption, and consumption progress in consistent transition persistence.
- Preserve the actual generated shuffle order and per-collection freshness history under the Genuine Shuffle specification; do not reconstruct the queue from a small seed on restart. Background preparation alone is not a committed active session.
- Use atomic/versioned persistence and retain a valid recovery point. For a damaged or incomplete playback snapshot, restore the newest valid, internally consistent saved session, paused. If none is valid, show an empty paused player with an in-app explanation; preserve library, playlists, and settings. Never guess a replacement queue or start playback as recovery.
- On write failure (including full storage), keep playback usable and preserve the last valid saved session. Show an in-app warning that recent progress may not survive restart, and retry in the background without repeated disruptive warnings. Implementation default: serialize/coalesce writes with bounded retry backoff so an older pending save cannot overwrite newer committed state.
- Five seconds is a checkpoint target, not a guaranteed maximum loss window. Abrupt power loss, scheduling delays, failed writes, or fallback to an older valid snapshot can lose more recent state. Validate actual persistence behavior; do not claim sudden-power-loss durability from emulator-only tests.

#### Audio interruptions and output changes

- Navigation announcements temporarily duck music while playback continues underneath, then restore normal playback volume. If the user pauses during ducking, remain paused after the announcement; restoring volume must not resume playback.
- Calls and another audio app taking focus pause playback and require explicit Play afterward, including after transient focus loss. Focus restoration is not permission to auto-resume. Navigation ducking is the specified exception to pausing for an interruption.
- Explicit Play during a call or while audio focus cannot be obtained leaves playback paused and gives a brief explanation. Do not retain a delayed automatic-resume request; the user must press Play again after the interruption.
- When Android reports active-output disconnection, pause to prevent unexpected switching to speakers. Reconnecting the output does not resume playback.
- On a reliable head-unit sleep signal, checkpoint pre-sleep playback intent and pause; waking stays paused by default, with only the Settings interview’s opt-in previously-playing exception. Display-off and ordinary backgrounding alone are not evidence of head-unit sleep. Unsupported/OEM-specific signals require documented device validation.
- Notification and supported hardware/media controls use the same authoritative queue and playback rules as the UI. Explicit Play through those controls can resume, subject to focus and track availability. Restoration itself never synthesizes a Play command.
- Implementation requirement: handle overlapping interruptions and delayed callbacks centrally. Clearing ducking or one interruption must not undo a user pause, sleep, output loss, or denied-focus result. Apply ducking as temporary attenuation without overwriting the user's media-volume setting; user volume changes during an announcement must not be reverted by a stale saved volume value.

### Genuine Shuffle — core features implemented, scalability/acceptance in progress

Implementation started 2026-11-12. Normal playback now has semantic collection/search refresh, independent consumption/replay, original-order restoration, controller-owned background preparation, durable per-collection history, checksummed structural/cursor recovery and virtualized Queue rows. Exact duplicate sampling includes fast identical/single-minority paths; the general multiset verifier can be combinatorial and still needs mixed-duplicate performance improvements. See [implementation details, feasibility argument and remaining work](docs/genuine-shuffle.md). The full 100k-track benchmark was removed from the agenda at the user’s request on 2026-11-12; it is not a pending acceptance requirement.

Initially agreed on 2026-11-06; cross-feature conflict review completed on 2026-11-11 against Library, Playback/queue, Persistence, Playlists, and Settings interviews. Randomness and performance are co-priorities. The reconciled rules below govern shuffle interactions; the current partial implementation does not yet meet all these requirements. Optional Launcher mode is now specified separately and does not change shuffle scope/order or make Home navigation a new shuffle session.

#### Randomness contract and scope

- Shuffle the active collection: All Tracks, artist, album, playlist, genre, folder, or search results. Never silently expand a scoped queue to the entire library. Preserve existing explicit Play all/Play album actions that disable shuffle.
- A first unconstrained session is uniform over all permutations of its eligible track snapshot. Later sessions are uniform over permutations satisfying the freshness rules below. The user explicitly chose conditional uniformity, accepting dependence between sessions: forbidden similar orders are not reachable immediately after a particular previous order.
- Every permitted ordering must be reachable even for 100k+ tracks. No artist balancing, popularity weighting, random-key sorting, modulo-biased index selection, or fixed small seed that limits the reachable permutation space. Do not describe a finite-state generator as proving unrestricted permutation reachability merely because it is cryptographically secure.
- Generate each eligible track once per automatic collection pass, except explicitly requested duplicate occurrences in manually assembled queues. Distinct physical copies retain their distinct library IDs under the existing identity policy. Manual replay/navigation overrides below do not reset session consumption.
- Selecting a song from a browser starts a new session/queue with that song first. Its chosen position overrides opening freshness rules; sample the remaining order uniformly subject to applicable freshness checks. Selecting an occurrence inside Queue preserves the session and actual queue order.

#### Session lifecycle and deliberate overrides

- Enabling Shuffle during playback preserves the current track, position, and playing/paused state, and shuffles the eligible upcoming remainder: unconsumed entries plus explicit scheduled/replay/duplicate occurrences. Previously consumed entries do not regain eligibility merely through a toggle. Explicit Play next requests retain priority; deliberate replay requests must not be discarded by consumption filtering.
- A track skipped with Next is consumed, even after only brief playback. Implementation default: forward jumps past entries consume those entries for the automatic pass. Track consumption separately from cursor and deliberate replay intent; navigation backward does not clear that history. Nevertheless, deliberate backward navigation replays the existing sequence: in A → B → C → D, Previous from C to B permits B → C → D on completion. This is an intentional replay exception, not a reset of consumption for future shuffle toggles.
- Previous, explicit selection of an already-played occurrence, Repeat One, manual duplicate additions, Play next, and manual queue ordering remain intentional exceptions to the automatic no-repeat/uniform-order guarantee. Dragging a played occurrence into the future deliberately requests replay when reached. Respect the edited order until another explicit ordering action (including switching Shuffle off) changes it; do not silently undo user changes to restore randomness. Repeat One does not start a new shuffle session.
- Disabling Shuffle keeps current playback uninterrupted, preserves explicit Play next requests first, then restores remaining eligible collection entries (including deliberate replays) to the collection snapshot's original order. Explicitly appended occurrences retain append order afterward. This explicit toggle supersedes ordinary drag ordering. Re-enabling Shuffle reshuffles only the eligible upcoming remainder, compares it against that remainder's immediately preceding order using size-aware freshness limits, and preserves pinned scheduling/replay exceptions. It neither resets consumption nor overwrites the original generated-session history used for future sessions. Current/fixed entries are excluded from the freely permuted comparison; do not apply a whole-session previous-opening rule to an already-playing current track.
- At completion, Repeat All starts a fresh shuffled session only when Shuffle is enabled. With Shuffle disabled, Repeat All repeats the edited queue order, including explicit duplicates and removals. With Shuffle enabled, an externally sourced collection uses its latest membership; temporary queue edits do not carry into that collection. A deleted playlist uses its retained collection snapshot as already agreed. A manually assembled queue without a source collection instead uses its manually maintained contents, including intentional duplicate occurrences, as its collection. Repeat Off stops; the existing one-shot Stop after rule still takes precedence.
- A queue built entirely through Add to queue has its own collection identity, membership, and original manual ordering, separate from generated playback order. Retain requested occurrence counts across shuffled Repeat All; never fall back to the full library. Persist this provenance with the session so restoration can distinguish a manual collection from temporary additions to an external collection.
- If the next collection snapshot has no eligible tracks because membership was emptied, excluded, or removed, stop at the boundary with a brief explanation. Do not reuse obsolete membership or substitute the library. The deleted-playlist snapshot exception remains distinct and still obeys library removals/availability; an empty manual collection also stops.
- For a search-created collection, retain its original query and scope and refresh matching membership at the next shuffled-session boundary. Editing the browser query alone does not retarget playback; selecting a new result starts a new collection/session. Scope/query identity is independent of incidental browser UI state.
- New library additions wait until the next session. Removed/unavailable tracks are skipped in the active snapshot, with finite traversal when none can play. Removing the drive containing the playing track still pauses under the existing rule. Implementation default: skipped unavailable entries are consumed for that pass; reconnection does not insert them back into its remainder.
- Restore the exact queue, generated order, consumption, cursor, position, shuffle/repeat state, scheduling, and stop marker after process restart/boot/sleep, paused by default. Resume the same session on Play or a qualifying opt-in autoplay attempt; restoration never creates a fresh shuffle session. Returning to an existing running service preserves its playback.

#### Freshness checks and small collections

- Compare with the most recent committed shuffle session for the same collection, using its originally generated order rather than subsequent manual edits. Switching collections does not erase this history. Preparation alone does not commit a session/history update.
- Collection identity follows its semantic scope (stable playlist/artist/album/genre identity, folder plus recursive/direct scope, or search scope plus normalized query). Membership changes do not alone create a different collection identity. Keep history on disk and load only the relevant record; do not retain every collection's full history in RAM.
- Require a different first track from the same collection's previous generated first track, and prevent an immediate repeat of the most recently audible track globally, even when that track belonged to another collection. Both apply when feasible; a user-selected opening overrides them. Implementation default for conflicts in tiny collections: avoiding an immediate audible repeat takes priority over changing the previous opening. One track necessarily repeats; zero tracks yields an empty stopped queue.
- Count same-position matches and shared directed adjacent pairs separately. A → B matches A → B, not B → A. Implementation default for changed membership: project both orders onto shared eligible track IDs before measuring positions and pairs; no shared IDs means no overlap checks. Exclude user-fixed positions/entries from similarity scoring and compare the freely permutable portion. These projected-pair semantics are deliberate and must be tested.
- Delegated threshold choice: for more than eight freely permutable tracks, allow at most three same-position matches and three shared directed adjacent pairs. Fixed counts keep permitted resemblance small even at 100k tracks. If the comparable overlap has eight or fewer tracks, treat that overlap with the small-collection rule below rather than imposing an infeasible cutoff.
- For at most eight comparable freely permutable tracks, enumerate their possible relative orders off the UI thread (at most 40,320). First retain feasible opening constraints, relaxing only as described above; choose the smallest achievable total of position matches plus directed-pair matches. Accept all orders attaining that total, without an arbitrary tie-break favoring a particular ordering. This defines achievable size-aware limits, including singleton/two-track cases. When other nonshared tracks exist, evaluate openings in the full candidate context and verify feasibility rather than excluding feasible full permutations based on projected openings.
- For manual collections containing duplicates, sample distinct queue occurrences uniformly, preserving their multiplicities, but score freshness by track identity. Swapping occurrence IDs for the same track must not improve the score. Compare directed-pair multiplicities, not just distinct pair membership, so repeated identical transitions count. Use duplicate-aware comparison/feasibility logic rather than a single previous-position/successor value per track.
- Relax opening/similarity limits only when the requested multiplicities or tiny collection make the ordinary limits infeasible, not because random attempts happened to fail. For an all-A manual queue, retain every requested occurrence and accept unavoidable audible repetition. Define any duplicate-aware relaxation deterministically from the comparison inputs before sampling; keep uniformity among accepted occurrence permutations. Efficient feasibility/relaxation for large duplicate-heavy queues remains an implementation proof/benchmark requirement, not a claim that exhaustive enumeration scales to them.
- Sample uniformly from the resulting admissible set: use exact uniform selection for a wholly tiny queue, or unbiased full-permutation rejection sampling for larger queues. Never choose the best of a fixed number of random candidates, repair candidates with swaps, or return an unchecked fallback, since these change the agreed distribution. Prove feasibility for supported constraint combinations before starting rejection; fixed/user-controlled slots and changing membership need explicit coverage.
- Bound each background work batch and check cancellation between batches; there is no hard bound on total rejection attempts. Prepare the next session ahead of completion. Current playback continues uninterrupted while preparing. If preparation is unfinished at the boundary, allow a brief wait instead of weakening constraints. UI controls remain responsive; pause, queue replacement, or scope/version changes invalidate stale work. Do not autoplay a prepared result after an intervening pause or stop.

#### Codebase findings and implementation direction

Inspection on 2026-11-06:

- Kotlin/Jetpack Compose, minimum API 23. `app/build.gradle.kts` and `gradle/libs.versions.toml` contain no Media3/ExoPlayer, Room, or other real playback/database dependency. The manifest declares no playback service. No engine or database has yet been selected or integrated.
- `MainPlayerScreen.kt` owns demo playback state and a one-second simulated completion clock. `TrackMenuPane.kt` and related browser fixtures supply hardcoded in-memory metadata. `PlaylistStorage.kt` and `DemoSessionStorage.kt` store JSON in SharedPreferences; these are demo persistence, not a music database.
- `TrackScheduling.kt` uses string track IDs, UUID occurrence objects, linear lookup/list copies, and `.shuffled()` with a pinned current track. Shuffle toggling occurs in the UI callback. The position-driven session effect serializes the entire queue repeatedly; `SharedPreferences.apply()` does not move preceding JSON construction off the calling thread. These paths are unsuitable as the production 100k-track design.

Planned approach, subject to compatibility verification and measured integration:

- A service-owned queue/session coordinator is authoritative; UI sends commands and observes lightweight state. Assess AndroidX Media3/ExoPlayer and a transactional local database such as Room/SQLite, while retaining minimum API 23 and verifying exact compatible versions before adoption. These are candidates, not installed components.
- Use a versioned collection snapshot of compact stable numeric track IDs, an original-order mapping, and primitive index arrays for generated/effective order. Preserve stable occurrence identity for duplicates and existing Queue actions. Avoid a metadata object, UUID string, or player MediaItem allocation for every track just to shuffle.
- Use Fisher–Yates with unbiased bounded random draws on a worker. Audit the entropy source against the all-permitted-orders requirement: consume fresh OS-backed random input throughout generation, buffered off-main, rather than deriving the entire permutation from one fixed-width seed. `SecureRandom` is an API candidate, not by itself a proof of the required entropy/reachability; validate the Android provider strategy before implementation. Persist the actual order, not a small replay seed.
- Target O(n) candidate generation/checking and O(n) compact storage. For unique-track collections, build previous-position and successor lookups once per snapshot/comparison, then check overlap in a linear pass with early rejection. For explicit duplicates use multiplicity-aware scoring/indexes, with separately validated feasibility and cost; the unique-track lookup is insufficient. Reuse buffers between attempts; use compact consumption flags, explicit replay intent, and indexed track/occurrence access instead of repeated full-list searches.
- Reuse the library repository's cached/versioned membership snapshot; obtain IDs in one bulk read when needed. No filesystem scan, metadata reload, database random sort, per-track query, or repeated membership query per random attempt. Refresh membership at session boundaries only when the repository version requires it; scanner work remains independent.
- Keep generation, similarity checks, database reads, and queue serialization off the UI/main thread. Before atomic activation, verify the session, effective collection membership/availability/order, scheduling, and most recently audible track against the preparation inputs. Membership changes require background regeneration; allow the agreed boundary wait rather than activate a stale queue. Metadata-only changes that leave membership, availability, and collection order unchanged do not require regeneration. Version the relevant inputs rather than invalidating on every unrelated database write. Save order/membership on structural changes and checkpoint small cursor/position state separately; never rewrite 100k entries every progress tick or place the full production queue in a saved-instance-state bundle.
- A 100k-element IntArray occupies about 0.4 MB of payload and LongArray about 0.8 MB; these are sizing examples, not a total-memory promise. Account for simultaneous current/candidate/history buffers and lookup tables. Virtualize Queue rows and fetch only needed metadata. Avoid submitting/materializing an entire large queue of player items on the UI thread; validate a bounded player window or suitable timeline integration with available fixtures while preserving exact queue navigation and media controls.
- Player operations must obey the selected engine's owning-thread contract. Off-main shuffle work does not authorize arbitrary cross-thread player calls. Media3 documents single-application-thread access: [ExoPlayer setup/threading](https://developer.android.com/media/media3/exoplayer/hello-world). Random-source reference: [Android SecureRandom](https://developer.android.com/reference/java/security/SecureRandom).

## 5. Proposed on-device architecture

These are implementation directions, not approved exact dependency versions:

- Compose screens and state holders render repository/player state and send user actions through explicit interfaces.
- A library repository owns local database access, source membership, metadata, search, playlists, and recent lists.
- A storage-access layer encapsulates Android-granted folder references, persisted access, traversal, and access recovery.
- A scanner performs cancellable incremental discovery, metadata/artwork processing and transactional reconciliation without whole-file audio hashing.
- A playback service owns the player and Android media session; UI controls connect to that session rather than create their own players.
- A playback-state store saves snapshots periodically and on meaningful transitions, and restores coherent state independently of screen creation, paused by default with separately evaluated opt-in autoplay eligibility.
- A settings store and clock presentation layer keep appearance/time updates independent of scanning and playback.
- Local diagnostics expose scanning/playback failures and manual text-report export. No automatic uploads; omit file paths from exports by default.

Before committing to implementations, verify current official documentation for media playback/session libraries, foreground service behavior, storage APIs, persistence libraries, minimum SDK compatibility, audio focus, and boot/background activity restrictions. Pin compatible versions in the version catalog. There is no server, external API, authentication, billing, analytics service, or network dependency in the product architecture.

## 6. Implementation phases

### Phase 1 — Compatibility and feasibility

Implementation started 2026-11-12: compatible Media3/Room runtime versions are pinned, a repeatable `verifyDebugCompatibility` task checks the resolved build/merged manifest, and `core/library` / `core/playback` now define production contracts with invariant tests. See [compatibility decisions and remaining gates](docs/compatibility-and-contracts.md). Real scanner/database/service integration, codec/SAF checks on minimum and modern Android, and shuffle feasibility/performance remain pending; this does not mark Phase 1 complete.

- Confirm the existing build/toolchain and available AVD API level, dimensions, and density.
- Verify and pin dependencies compatible with API 23; document sources and any necessary configuration changes.
- Validate folder selection and persisted access, representative audio decoding/seeking, background service/session behavior, and paused restoration on minimum and modern Android AVDs.
- Preserve provider-location identity and separate physical copies; apply the 2026-11-28 decision to omit full-file hashing and accept new identities after provider-ID-changing moves/renames.
- Document boot-launch and actual sleep-detection limitations rather than presenting AVD behavior as head-unit compatibility.

### Phase 2 — Visual shell and onboarding

- Implement the onboarding library scan/result screens using the optimized shared scanner, replacing timed loading with scan-gated completion, cancellable retries, ten-second result inactivity, durable step recovery, and one-time paused queue handoff.

- Album art Customize implemented with the persisted Blur album art toggle, fixed moderate background-only blur, API 23 CPU processing off-main, and Background-reset integration.

- Divider redesign implemented: shared type dropdown, remembered Static presets, rotated animated Vertical visualizer, playback/lifecycle-aware looping and freezing, confirmed reset, and legacy appearance migration. See Divider acceptance below for device checks.

- Complete broader platform acceptance for the [app drawer redesign](#app-drawer-redesign-and-horizontally-paged-dock), especially package-change edge cases and physical head-unit keyboard/audio-focus behavior.
- Implement optional Launcher mode and references 051–052: Advanced setting and system Home workflow, actual default-status tracking/safe disable, app discovery and drawer, RHD, fading/inactivity integration, and Home-versus-boot launch handling. Keep normal app entry available and validate compatibility without making launcher mode the default.

- Implement design tokens, supplied branding, responsive fixed-split shell, clock/date formatting, background presets, and persistent controls.
- Background settings redesign implemented: type dropdown, remembered solid/gradient presets, tab-free Customize screens, Album art blur customization, confirmed reset to Solid Default, and compatible saved-selection migration.
- Album art background implemented: embedded-art loading, centered darkened fill, main-player overlay exceptions, three-second Previous/Next delay, 500 ms outgoing fade, black fallback, stale-work cancellation, and selectable persisted type with Customize exposing the blur toggle.
- Album art transition timing updated on 2026-11-24: selection deadlines ensure only Previous/Next commands delay artwork by three seconds; automatic advancement, browser/Queue selection, and enabling the type transition as soon as ready. Retain the 500 ms fade and cancel stale waits/results.
- Shell integration implemented: persist the first unfinished onboarding step, share real folder/exclusion management with Settings, report settings write failures and restore saved values, keep splash/setup full-screen, suppress demo autoplay on setup completion, and implement confirmed, replayable library/queue/membership removal. The independent off-by-default boot-opening preference is already implemented. Real scanning, imported records, playback-service integration, and invalidation of future workers remain in the library/playback phases. See README’s Shell and onboarding integration section.
- Implement fresh-start-only splash branding from reference 029, readiness-gated routing, and a 300 ms exit fade. Coordinate Android launch themes with the single-activity UI, preserving paused restoration and allowing scanning to continue after entry.
- Implemented reference 033: Queues/Track info buttons, an explicit fixed-target Track info request with its return destination, endpoint-aligned shared transport, and time labels above the existing seek bar. Queues now opens the implemented Queue screen described above.
- Implement main-player inactivity fading with shared transient opacity/timer state and non-consuming touch observation across both panes. Apply opacity only to the designated controls, including the optional drawer button; cancel pending countdowns/animations when inactive and interrupt fading immediately on touch.
- Implemented shared overflow-only marquees for music titles, row metadata, and artist/album context headings across the nine existing player/browser screens; retain this behavior when connecting real library data. See Long music titles above.
- Add the shared top-left Back long-press shortcut across screens and popups, preserving ordinary Back behavior, playback, existing restoration rules, and immediately applied edits.
- Validate readability on small/wide landscape emulators without changing the 50/50 split.

### Phase 3 — Local library

- Implemented the paged Menu and Years browsing specification using the supplied Years SVG and shared browsers: track-year grouping/counts, year-scoped search/playback, retained navigation state, and fixed shared controls.

TagLib finalized (2026-11-29, build 15): normal builds now try TagLib 2.3.2
for every discovered audio candidate, with `MediaMetadataRetriever` fallback.
The native adapter uses TagLib's general content resolver plus fixed tracker
extension hints, replacing the MP3/FLAC restriction. Discovery includes all
upstream format extensions and retains platform-only AMR/3GP. Native reads
remain bounded and read-only; audio-less video containers are rejected.
No metadata-version bump, serialized-model change or forced library reread is
introduced. Diagnostics replace the prototype flag with `metadataReader=TagLib`
and record fallback reasons. See [current reader contracts](docs/taglib-reader.md)
for the format matrix, verification and remaining physical-device acceptance.
Finalized reader validation: 245 JVM tests pass (one benchmark skipped), and
57 selected Android tests pass on each of API 23 and API 29 emulators against
the exact signed release APK. This includes the 14 added common-container
fixtures, tracker import, native rejection/platform fallback, existing library
contracts and playback restoration. Matroska/FLAC detection precedence and
Ogg FLAC missing sample-count duration have dedicated regression coverage.
Debug/release builds, lint and offline compatibility checks pass. Signed build
15 and corresponding source are under `build/releases/0.2-beta-15-2/`.
Physical SD-card speed, Android 6 ARM/head-unit behavior and representative
rarer-format acceptance remain pending; no new phone speed claim is made.
The following prototype entries describe earlier builds, not current activation.


Prototype release correction (2026-11-29, build 14): phone diagnostics revealed
build 13's signed APK compiled the prototype flag as false while retaining a
`0.2-beta-taglib` manifest name. Final DEX inspection confirmed the mismatch;
the same inspection passes build 12. Build 14 uses separate build outputs via
`clocarmusBuildRoot`, and a reusable APK check rejects inconsistent manifest,
BuildConfig, diagnostic flag or missing native reader dispatch. A regression test
derives expected mode from the installed manifest, checks reflected/inlined flags,
and asserts actual MP3/FLAC reader counters. Release acceptance must run against the
final signed APK, not infer enabled dispatch from native libraries or a version
label. Diagnostic retention and cached-track reuse remain unchanged.

Diagnostic retention fix (2026-11-28, build 13): preserve first-import,
latest-import and latest-scan reports across automatic refreshes and process
restarts in bounded, versioned diagnostic preferences. Include scan ID, pass ID,
UTC start time, coalesced trigger reasons, counts and the build at capture time.
Copy scan diagnostics exports the retained reports together. Reset clears them;
obsolete scan generations cannot restore them. A retained partial import keeps
its incomplete/cancelled flags. Existing overwritten build-12 reports cannot be
recovered. The user measured the TagLib initial import at about 30 seconds versus
65 seconds before the prototype; the supplied 3.438-second report described a
later cached pass (1,470 cached, no metadata reads), not the initial import.

TagLib prototype (2026-11-28): the user measured the revised cold scan at 65 seconds
for 1,470 MP3/FLAC tracks (22.9 GB, Android 11 SD card), versus under 25 seconds in
Symphony. A build-time opt-in now tries TagLib 2.3.2 for MP3/FLAC, with the platform
reader retained for other formats/rejected inputs. The prototype uses a new GPLv3
JNI adapter, read-only bounded SAF descriptors and the existing artwork cache;
Symphony/Metaphony wrapper code is not incorporated. Normal builds retain platform
reader selection. No metadata-version bump forces existing caches to refresh.
Scan status includes Copy scan diagnostics for phone testing without adb. See
[prototype scope, licensing, build instructions and validation](docs/taglib-prototype.md).
Physical Android 6 ARM/head-unit and Android 11 SD-card acceptance remain pending;
emulator speedups do not establish Symphony parity.
Prototype validation: 239 JVM tests pass (one benchmark skipped), and 51 selected
Android tests pass on each of API 23 and API 29 emulators. Initial 1,470-file
fixture imports measured 2.434 / 4.637 seconds; these are local generated clips,
not SD-card measurements. Debug/release builds, lint and offline compatibility
checks pass. Signed build 12 and corresponding source are under
`build/releases/0.2-beta-taglib/` for user testing.

Implementation started 2026-11-12. The first scanner/database/browser integration is implemented; remaining acceptance work and limitations are recorded in [the implementation contracts](docs/compatibility-and-contracts.md). This phase is not yet complete.

Browser performance revision implemented on 2026-11-27:

- Shared track, artist, album, playlist, genre and folder lists use `LazyColumn` with stable row IDs instead of composing every row on opening. Each destination retains its first visible item and pixel offset, search, selection, navigation return targets and Track Options behavior.
- All Tracks sorts and filters on `Dispatchers.Default` when the library or query changes. The displayed results retain their matching query for playback scope; transport/navigation recompositions reuse them. A changed search resets the list to the top.
- The shared scrollbar jumps directly to list positions using row/gap geometry, including shorter folder rows. The 300 ms navigation crossfade, fixed split layout and inactivity behavior remain intact.
- Validation: three browser instrumentation tests passed on each of API 23 and API 29. A generated 10,000-track list accessed fewer than 300 entries on opening and fewer than 1,000 through an end jump; selection, long-press actions, scroll restoration and search through Menu return were covered. These bounds detect eager row construction, not frame-time or stutter guarantees. See [browser validation and artifacts](docs/ui-transitions.md).

Scanner performance revisions implemented on 2026-11-27 and 2026-11-28:

- Pass-local indexes replace repeated record lookups. The first changed track publishes immediately after its result is consumed; subsequent changes commit in batches of at most 32 tracks or at traversal checkpoints after 250 ms, plus completion. Synchronous provider calls can exceed that interval. Record and Recently added changes share transactions using the latest playlist state.
- Unchanged records skip database writes and browser publication; directories persist only changed rows, unchanged playlist payloads avoid serialization, and snapshot versions advance only for persisted changes. The redundant refresh from player composition was removed; existing foreground refresh remains.
- Normal scans no longer hash whole audio files. A bounded window of four metadata readers runs on IO; one coordinator applies results in discovery order, deduplicates overlapping grants and waits for all reads before reporting completion. Identical embedded pictures share one decoded/compressed cache file, published by atomic rename.
- Reliable unchanged size/modification attributes reuse cached metadata. Missing or unreliable attributes still require metadata reads to detect tag changes, without full-file hashing. Same-size edits preserving timestamps remain a cache limitation. Existing IDs, import times, memberships, serialized records and artwork paths remain compatible; provider-ID-changing moves/renames follow the accepted limitation above.
- Cancellation joins workers and retains completed imports. Source changes/reset reject obsolete results; interrupted traversal, disconnection and permission loss remain insufficient evidence of deletion. Scan summaries show elapsed time; local `ClocarmusScan` diagnostics report read/cache counts, unreliable attributes and stage durations without paths or tags. Concurrent worker durations overlap and are not wall time.
- Validation: SQLite audit tests verify zero writes/metadata reads for an unchanged 513-track scan, one-record updates and directory deltas. All 27 library and 13 related onboarding/playback tests passed on each of API 23 and API 29. The revised build passed debug/release builds, compatibility checks and lint (0 errors, 61 warnings); 237 JVM tests passed and one opt-in benchmark remained skipped.

Real metadata extraction and SQLite measurements from 1,470 short generated MP3/FLAC files (single emulator runs with injected directory listings and local file URIs):

| Runtime | Initial import | Unchanged rescan |
| --- | ---: | ---: |
| API 23 | 17.552 seconds | 0.155 seconds |
| API 29 | 17.939 seconds | 0.820 seconds |

Both rescans performed zero metadata rereads and left the snapshot version unchanged. These fixtures exclude physical SD-card throughput, real SAF-provider overhead and large embedded artwork; they do not establish Symphony parity or a comparison between Android versions. Detailed contracts and the earlier synthetic database-only measurements are in [library ownership and validation](docs/compatibility-and-contracts.md#library-ownership).

Release/test handoff: signed **0.1 beta, version code 10** uses the existing release certificate and is under `build/releases/0.1-beta-scanner/`, with checksum and release notes. User testing remains pending on the Android 11 phone with 1,470 FLAC/MP3 tracks totaling 22.9 GB on SD card. The reported pre-revision baseline was about two tracks per second for both initial and unchanged scans versus approximately 22 seconds in Symphony. Validate initial import, unchanged rescans, browser opening/scrolling during and after scans, and playback responsiveness on that device before claiming equivalent performance.

- Implemented database/preferences integration for selected sources and per-source exclusions, progressive recursive discovery, metadata/artwork caching, coordinated cancellable incremental refresh, availability reasons, permission recovery, confirmed-missing cleanup, and in-app scan summaries. Broader provider/hardware acceptance remains pending.
- Implemented overlapping-source deduplication by provider authority/document ID. Provider-ID-changing moves/renames now follow the accepted new-import policy; automatic content-based relocation is no longer a normal-scan requirement.
- Add browsing, search, sorting, playlists, favorites, recent lists, and immediate membership updates.
- Add the four-screen Artists flow with Artist-tag grouping, distinct album counts, artist-scoped tracks/albums and search, retained list state, hierarchical Back, and navigation to shared album options. Reuse the existing browser components with stable track identity rather than title-only selection when connecting real library data.

- Add the Albums list, options, and numbered/duration track browser using the renamed references and new normal/pressed Album Tracks assets. Extend library metadata with Album Artist, disc/track numbers, and duration; keep stable album identities and explicit artist-scope navigation.

- Implement the Playlists overview, named detail lists, creation/rename validation, confirmed deletion, track removal, and custom-track drag reordering. Use both supplied plus-button states only on the overview, and update bounded recent lists and favorites ordering as specified.

- Add genre membership metadata and the five-screen Genres flow with normalized genre grouping, counts, filtered track/artist/album views, retained navigation state, and the explicit whole-album exception. Reuse existing normal/pressed icons in the three-button Browse layout.

- Implemented Manage playlists as a player overlay using shared membership persistence and a reusable creation prompt. Imported the track-collections assets and added open/membership/empty icon states, fixed panel bounds, and automatic selected-track inclusion only for creation from this popup.

- Add the Folders browser with selected-source virtual root, directory listing, supplied row icons, scrolling parent navigation, natural name ordering, relative-path recursive search, restored directory state, and disconnected-source recovery. Keep source boundaries explicit.

- Add shared Track Options entry to eligible track lists, preserving Favorites/custom-playlist context menus. Reuse track collections with an explicit fixed target and return destination; keep deferred actions disabled and cancel automatic return throughout the popup stack.
- Implemented the read-only Track info child panel from reference 032 with wrapped values, fixed-target navigation, hidden search, and cached/unavailable states. `TrackTags` retains all ten raw fields separately from browser labels and supports snapshot serialization. Connecting these fields to scanned-file metadata storage remains part of the pending real-library integration.

### Monochrome playback notification icon — implemented

Agreed on 2026-11-24. Source asset: `design/assets/shared/logo-brand/logo-monochrome.svg`.

Implemented on 2026-11-24 as `drawable/ic_notification_playback.xml` through the
brand importer (`--notification-only`). White source paths are unioned and the
black tonearm detail is subtracted into transparency; no path simplification is
applied. The 24dp vector is used by the shared `PlaybackService.publish()` builder
for initial, playing and paused notifications. See [asset provenance and regeneration](design/ASSETS.md#playback-notification-small-icon).

Validation: debug/test APK builds, compatibility verification and lint pass
(0 errors, 60 warnings); host tests report 208 passed and 1 skipped. The API 23
emulator shows the transparent brand mark in its MediaStyle notification and
retains the resource after real playback, Next, Pause and service recreation.
Android 15 shows the tinted mark in its media card with light/dark system themes;
notification dumps confirm the same resource after recreation/update. The modern
emulator had no configured music source, so real playback transitions were
exercised on API 23 only. The required player visual comparison also completed,
followed by a normal launch without preview extras. Physical head-unit acceptance
remains pending; API 23 provides no standard system-wide dark-theme toggle.

- Use a dedicated monochrome small icon for Clocarmus playback notifications and their status-bar representation. Apply the same icon whenever the playback notification is shown, including playing and paused states.
- Derive the icon from the supplied monochrome brand logo. Simplifying fine details is authorized where needed for readability at notification/status-bar sizes; retain the recognizable brand silhouette.
- Prepare a single-color silhouette with a transparent background and let Android apply its notification/theme tint. Avoid baked-in background plates, gradients, or fixed theme-specific colors.
- Keep the launcher icon, notification album artwork, and playback action icons unchanged. Reuse the existing playback notification/service owner; this change does not alter notification visibility, lifecycle, media-session behavior, or playback.
- Import the dedicated resource through the existing asset workflow and document its source/simplification when implemented. Validate appearance on API 23 and a newer Android version, including available light/dark notification surfaces; system presentation may vary by Android version and device.

### Phase 4 — Playback integration and lifecycle

- Implemented the dedicated monochrome brand small icon in the shared playback-notification creation/update path, following the specification above.

- Implemented one-time post-onboarding queue initialization after the initial scan: alphabetical available tracks, first entry at 0:00 paused, user-action cancellation, existing-session preservation, and no future-import trigger after empty/skipped setup. See the playback contracts for implementation and validation limits.

Implementation started 2026-11-12. The initial real-audio slice connects the existing collection/queue UI to a process-owned controller and non-exported foreground service, platform MediaPlayer/MediaSession, decoder progress, committed seeking, transport boundaries, bounded decoder-failure traversal, actual-start Recently played, focus duck/pause handling, noisy-output pause, and off-main atomic checkpoints with paused restoration. This is not completion of the full Phase 4 contract. See [current playback contracts and remaining work](docs/compatibility-and-contracts.md#real-playback-and-lifecycle--initial-implementation).

- Implemented the demo Queue screen from reference 034 with shared controls, occurrence-aware selection and handle-only preview/drop reordering, context-dependent Add/Remove actions, exact-occurrence scheduling, and its entry-armed inactivity timer. Manual playback order, stop marker, and continuation after a consumed stop use the existing paused-restoration snapshot. Real playback-service integration remains pending.

- Implement Genuine Shuffle as specified above, replacing demo queue generation/persistence with the service-owned coordinator, compact cached snapshots, cancellable background sampling, and per-collection freshness history.
- Implement the completed Playback and queue lifecycle specification through the service-owned coordinator, then connect queue construction, service/session controls, seeking, repeat/shuffle, volume, and progress to the UI. Distinguish ordinary pause, natural queue completion, paused seek-to-end, consumed scheduled stop, and cleared selection; do not infer all continuation behavior from one playing boolean.
- Connect artist Play all to queue replacement, alphabetical track ordering, shuffle disablement, and immediate player return; preserve the existing delayed return for individual artist-track selection.
- Implement the completed Persistence, restoration and interruptions specification, including the later Settings opt-in autoplay exception and durable eligibility: consistent versioned snapshots, five-second position checkpoints plus transition saves, paused recovery/fallback, unavailable restored selections, service/UI lifecycle separation, audio ducking/focus/output handling, and shared media controls. Keep all persistence work off the UI/audio-critical path.
- Inactivity-return timer implemented for the browsing shell: arm after selection, reset on interaction, cancel on search typing or Settings/playlist editing entry. Complete service integration, screen-awake policy, best-effort boot entry, and distinguish sleep from ordinary background playback where platform signals allow.

- Connect Play album to whole-album queue replacement, shuffle disablement, disc/track ordering, and immediate player return; integrate filtered individual selection with the existing delayed return.

- Connect playlist selection to stable queue snapshots and the existing inactivity return; update Recently played on actual playback starts without reshuffling the current queue. Cancel automatic return throughout playlist editing.

- Connect genre and genre-scoped artist Play all to filtered alphabetical queue replacement with shuffle disabled and immediate return; preserve shuffle and the inactivity return for individual selections. Whole-album entry uses normal album playback rules.

- Implemented Manage playlists binding to stable selected-track identity in the demo shell: close popup and nested naming prompt on track change, preserve normal transport use, suspend fading while editing, and validate the target before committing changes. Connect automatic advancement when the real playback service is added.

- Connect Folders file selection to direct-directory queue snapshots and recursive-search selection to matching-result snapshots, preserving shuffle and the existing inactivity return.

- Replace shared slider tap/absolute-coordinate gestures with start-target validation and relative horizontal dragging. Separate seek preview/commit/cancel from continuous volume updates, retaining accessibility actions, hardware controls, and inactivity observation.

- Implement occurrence-aware Play next and Stop after this song scheduling, preserving the remaining shuffle order, paused state, and single stop marker. Move existing upcoming occurrences instead of duplicating them; add success toasts and return to the source list.

### Phase 5 — Diagnostics and delivery

- Add bounded local event capture, diagnostic screen, redacted manual report export, and actionable storage/playback errors.
- Run acceptance checks, document unresolved device-specific behavior, and package an installable APK.
- Document reproducible build/install steps and signing-key handling for subsequent updates. Do not commit signing secrets.

## 7. Test and acceptance criteria

### Long-press Back acceptance

- From browsers, nested options, settings, and popup flows that expose the top-left Back button, hold it to reach the main player directly and dismiss the entire open popup stack.
- A short tap follows the existing hierarchy; a recognized long-press navigates once at the normal threshold and release does not fire a second navigation action. Android system Back is unchanged.
- Verify both playing and paused sessions retain track, position, queue, shuffle/repeat, and playback state.
- Verify unfinished text prompts are cancelled without submission, while previously applied membership changes remain saved.
- Reopen each browsing section and verify its existing location, selection, query, and scroll restoration rules still apply.
- Verify the browsing-return timer is cancelled and player controls return fully visible under the existing fading rules.

### Automated behavior checks

- Collection/search/folder queue creation and specified ordering, including the Folders browser distinction between direct-directory playback and recursive search results.
- Playlist uniqueness, ordering, rename/delete, favorites, and distinct recent-list bounds.
- Metadata fallbacks and search across songs/artists/albums.
- Source overlap, disconnect/reconnect, permission loss, interrupted scan, source removal, and rename/move reconciliation with duplicate ambiguity.
- Shuffle/repeat restoration, previous-track threshold, seeking bounds, empty queue, and finite skipping of unplayable tracks.
- Snapshot recovery and paused startup; distinguish UI reconnection from a fresh player session.
- Browsing-return timer starts only after selection, resets on interaction, cancels in editing/search/settings, and cannot navigate away after cancellation.
- Main-player fading: full opacity before 10 seconds, animation begins at 10 seconds, and 20% opacity is reached after another 500 ms in both playing and paused states.
- Touch on either pane immediately restores opacity without suppressing the same touch's action; holds, drags, and multiple fingers prevent fading until the final release.
- Verify all fading-group controls, including the optional drawer button and inactive Shuffle/Repeat appearance, fade while all unlisted elements retain normal opacity.
- Hardware events, clock ticks, playback progress, and track changes do not reset the fading timer; dialog dismissal, navigation back, foreground return, and recreation start fresh without stale countdowns or animations.
- Verify fading and browsing-return timers remain independent and static reference previews remain fully opaque.

### Onboarding library scan screen acceptance

- Compare both references using the supplied scan SVG, real status counts/elapsed time, scrollable failure details, and the existing bottom Lottie. Verify animation runs only during active scanning and freezes on settled errors/cancellation.
- Slow a scan beyond ten seconds: onboarding must remain visible and responsive with no automatic exit. Successful completion enters the player once with the alphabetical queue's first track selected paused; zero-track success enters an empty player.
- Exercise file failures, inaccessible sources, and incomplete scans. Verify error results retain successful imports and offer Rescan/Continue. Cancel/app Back while scanning must wait for repository cancellation and durable result flushing, then show “Scan cancelled”. Back on results acts as Continue.
- Verify Continue and ten-second timeout both initialize from available imports, remain paused even with autoplay enabled, preserve existing sessions, and do not mark Recently played. Verify touch/hold resets, background suspension, and a fresh interval on return.
- Tap Rescan during the countdown and repeatedly: cancel old timer callbacks, use the shared optimized all-source refresh, avoid overlapping passes, preserve imports, and ignore old pass completions. Unchanged retries retain scanner cache/write optimizations.
- Kill the process during scanning and relaunch: resume the unfinished scan step, preserve saved imports, and restart through the same scanner. Ordinary background/foreground return observes an existing scan instead of duplicating it.
- Verify setup completion is saved only at final handoff, save failures remain retryable, empty/skipped setup bypasses scanning, and ordinary startup/Settings refresh remain nonblocking.

### Post-onboarding initial track selection acceptance

- Complete setup with tracks discovered out of alphabetical order. Verify onboarding remains on the scan screen until successful completion, then the player receives the full available library queue in title order, with its first entry selected at 0:00 and paused.
- Verify the same result when the scan finishes before the player is entered. Autoplay enabled does not start the initial selection; Recently played remains unchanged until an actual qualifying playback start.
- Select/play a track, modify the queue, or clear it before scan completion; verify delayed initialization cannot override the user's action. Existing queue/selection is preserved.
- Finish with no folders, skip onboarding, or complete a scan with no available tracks; verify an empty paused state and no delayed selection from subsequent unrelated imports.
- Verify repeated completion callbacks do not initialize twice and later launches restore the saved session under existing rules instead of rebuilding the alphabetical queue.

### Settings, onboarding and head-unit behavior acceptance

- Verify Settings displays the installed app version centered below the About button.
- Test each onboarding step, Back hierarchy, confirmed skipping, empty-folder confirmation, permission denial, folder-picker cancellation, and successful completion. Interrupt/relaunch each step: preserve committed sources/exclusions, resume the first unfinished step, and repeat only unfinished driving acknowledgement. Persist completion only after successful save.
- Verify onboarding uses the new scan-gated presentation and the ordinary splash still has no artificial delay or scan dependency. Completion/skip never starts audio, even when autoplay was previously enabled. Selected sources/exclusions appear consistently in onboarding, Manage folders, and the repository; broad permission alone imports nothing.
- Remove all libraries: confirm before changing state, keep files/empty custom playlists/appearance and onboarding completion, remove source and music references, stop/clear the queue, and reject stale scan/preparation results. Verify no deleted memberships or playback return on restart.
- Verify immediate persisted settings, failure rollback/error, unchanged playback/screen/scroll, hidden status-bar default and full-screen onboarding, both fading/RHD defaults, all backgrounds/clock/divider choices, 12/24-hour time and fixed DD-MM-YYYY. Verify the Background redesign applies remembered presets on type selection, removes the old tabs, and reopens with the active type and preset intact.
- Exercise autoplay off/on across manual launch, boot, and detected wake with previously playing, user-paused, naturally completed, consumed-stop, empty, unavailable, interrupted, and inconsistent-restoration states. Only enabled, previously-active, uninterrupted eligible sessions get one attempt at the saved track/position. Restored shuffle queues do not regenerate.
- Verify toggle changes and setup completion never start playback; live-service reconnection does not restart it. Simulate overlapping boot/launch/wake events, focus denial, and delayed storage/focus recovery: no duplicate attempt, skipped selection, or latent retry. Calls, focus/output/drive loss clear eligibility across later restarts/wakes; sleep's own pause preserves only legitimate pre-sleep intent.
- Test Open app after boot independently from autoplay with all four switch combinations. Defaults are both off. Validate unsupported boot opening and manual-launch fallback without claiming Android/OEM restrictions are bypassed.
- Verify screen-awake request while visible, including paused and Settings, and its release in background. Display-off is not a head-unit sleep signal. Test sleep/boot/output behavior on representative head units; emulator results alone do not establish platform guarantees.

### Divider settings redesign acceptance

Color line checks (2026-11-27): both Animated presets and preset memory pass JVM regression tests; all four divider UI/animation tests pass on API 23 and API 29. Debug/test APKs, compatibility and lint pass. Color line retains its colors, 90-degree rotation, original aspect ratio and playback/lifecycle behavior; captures are under `build/visual-comparison/color-line/`. Its source starts with zero-width shapes and includes a blank tail in each loop.

Implementation checks (2026-11-27): debug/test APKs, lint and offline/API compatibility passed; 212 JVM tests passed with the opt-in shuffle measurement skipped. Divider UI/animation tests and shared Background UI tests passed on API 23 and API 29 emulators. API 23 captures cover the selector and rotated Vertical visualizer; physical head-unit acceptance remains outstanding.

- Verify None (Default), Static, and Animated dropdown options, active radio/highlight, immediate persistence, and disabled Customize for None. Static Customize shows only Line/Dotted/Squiggly/Beam; Animated Customize shows Vertical visualizer and Color line.
- Switch types and restart to verify retained Static choice and saved type. Verify new installs show no divider and upgrades preserve existing visible styles, including legacy hidden and straight-line values.
- Confirm exact reset message “Reset divider to default?”; Cancel changes nothing, Reset activates None while retaining Static and Animated memory and other appearance settings.
- Check dropdown toggle, Back priority, consumed outside dismissal taps, Customize > Divider > Settings navigation, long-press Back, and persistence failure rollback.
- Compare the rotated white Vertical visualizer with the reference on small/wide landscapes and RHD. Verify proportional scaling, centered placement, unchanged 50/50 split, and consistency wherever the central divider appears.
- Verify decorative looping at source speed during playback, frame freezing on pause/stop, resumption from that frame, and first frame with no selected track. Confirm backgrounding/hidden divider suspends animation and foreground return follows playback state without starting audio.
- Verify divider changes and screen navigation preserve playback/queue state and other separators, with responsive controls during animation.

### Background settings redesign acceptance

- Match collapsed/expanded and solid-customization references, using updated SVGs and existing shared controls. Verify active-type radio/highlight, unchanged preset swatches, and absence of Normal/Gradient tabs on both customization screens.
- Start with Solid Default and verify “Solid color (Default)”. Choose Indigo and verify “Solid color”; switch to Gradient, choose a preset, and switch back to restore Indigo. Restart and verify both remembered presets and active type survive.
- Verify type selection applies immediately and collapses the dropdown without navigating; Customize opens only the active type's choices. Preset selection stays on its choices screen and saves without a Save action.
- Verify Album art is selectable and persisted; Customize opens its toggle screen.
- Reset confirmation uses exactly “Reset background to default?”; Cancel preserves all state. Reset activates Solid Default, restores its Default label, retains the remembered gradient preset, and leaves other Appearance settings intact.
- Verify Back, top-line/arrow tap, and outside tap close the dropdown without selection changes or accidental activation underneath. Check ordinary navigation hierarchy and long-press Back to player.
- Verify upgrade preserves the existing applied solid/gradient choice, missing remembered choices initialize safely, save failure rolls back with an error, and settings interactions preserve playback and avoid automatic return.

### Album art background blur acceptance

Implementation checks (2026-11-27): debug/test APK builds, lint and offline/API compatibility passed. JVM suite: 220 passed, one opt-in shuffle measurement skipped. All 12 focused Background UI and image-processing tests passed across API 23 and API 29. API 23 off/on captures confirm softened background with sharp foreground cover and controls; CPU image tests cover detailed and low-resolution sources at 800×480 and 1920×1080. Physical head-unit acceptance remains outstanding.

- Verify Album art Customize exposes only the Blur album art toggle, initially off for new and upgraded preferences, and saves its state across restart and background-type changes.
- Compare off/on with detailed and low-resolution embedded covers at supported screen sizes: moderate blur affects only the background, with existing darkening/crop preserved and foreground cover/text/controls sharp.
- Verify scope across the main player and permitted overlays; non-art backgrounds and missing-art black remain unchanged.
- Toggle on/off while paused and playing without the transport delay. Test rapid toggles, track/type changes, pending Previous/Next delays, and active fades; the final image must use the latest eligible track and blur preference without stale updates.
- Verify Background reset confirmation, cancellation, and confirmed Solid Default plus blur-off behavior; preserve gradient memory and unrelated settings. Verify Divider reset leaves blur untouched.
- Verify Back/long-press Back, saving-error rollback, responsive controls, and uninterrupted playback. Validate visual output and processing behavior on API 23 and a newer Android version.

### Album art background acceptance

- Match the reference with centered proportional fill across both panes and a 70%-opaque black overlay. Verify portrait, square, and wide covers crop without distortion, including RHD, while foreground controls/artwork retain their normal appearance.
- Verify only embedded covers qualify; configured overrides, folder images, and placeholders do not supply the background. Missing/corrupt artwork resolves to black even when the remembered solid color is Indigo or another non-default color.
- Use on-screen and hardware/media Previous/Next rapidly through A, B, then C while playing and paused: only the latest selection becomes eligible three seconds after its transport change. Verify retained background during the wait and the subsequent 500 ms outgoing fade without a separate black flash.
- Verify natural completion, Repeat All wrapping, naturally reached Play next entries, and browser/Queue selections begin their 500 ms fade as soon as artwork is ready, without the transport delay. Repeat One and identical artwork do not cause redundant fades.
- During a pending Previous/Next delay, select from a browser/Queue or advance automatically and verify the old wait is cancelled. A further Previous/Next change starts a fresh wait. Verify seeks, ±10 seconds, and pause/resume do not restart it.
- Delay decoding beyond three seconds; retain the current background until completion and reject stale results after further track/type changes. Verify identical embedded covers do not trigger redundant fades.
- Verify main-player Queues, Track info, Manage playlists/naming, and app drawer retain the artwork; menus, browsers, Settings, and their overlays use the remembered solid color. Returning to the player uses eligible prepared artwork immediately or only the remaining delay.
- Enable Album art and verify transition as soon as artwork is ready without an artificial delay, access to the blur Customize screen, saved type, and preserved solid/gradient choices. Switch types or confirm Reset all during waiting/fading and verify immediate preset application with no late artwork override.
- Verify responsive navigation/transport and uninterrupted playback during preparation, paused behavior, cold startup with black initial fallback, and existing persistence rollback behavior.

### Launcher mode and app drawer acceptance

- Fresh installation and missing settings default Launcher mode off; no enabled optional Home entry. Verify Advanced placement, exact description, opt-in capability enablement, conventional chooser, cancellation, selecting another launcher, and accurate default-status/Choose Home app presentation.
- Disable while non-default immediately; while default require a verified alternative selection. Cancellation, chooser errors, or no usable alternative retain Home capability. Changing default externally updates status without prompting to reclaim it. Preserve ordinary app entry and Android Settings access.
- Verify Home from browsing, Settings, nested popups, and an open drawer shows the main player/clock with unchanged live playback/queue/position and no autoplay. Repeat with a fresh process: ordinary Home entry still does not auto-resume. Test genuine boot/wake separately against existing autoplay eligibility without duplicate starts.
- Verify default-Home status disables the boot-opening control but preserves its value, explains independent system behavior, and restores the control when another launcher is selected. Enabled-but-not-default mode leaves the control usable. Do not claim the boot toggle suppresses Android's chosen Home app.
- Compare the closed drawer and the December redesign references in ordinary and RHD layouts. Verify availability on every clock-bearing screen, absence when mode is off or in splash/onboarding, actual app icons/names, alphabetical ordering, no self-entry, System settings in the menu, four-column vertical pages, vertical swipes/indicator taps, page-one opening, and refresh page preservation/clamping.
- Test package installation/removal/disable and foreground refresh, launch failure preserving drawer/playback, successful launches closing it, and external audio-focus behavior. Ordinary app return shows the clock after a successful launch; unrelated backgrounding preserves an open drawer with a fresh timer.
- Verify the drawer button follows the player fading group and its disable-fading setting, including touch restoration without consuming the opening tap. Browsing/Settings retain existing fade suspension. An open drawer suspends main-player fading; closing starts a fresh interval.
- Verify 15-second drawer timeout, activity in either pane/any screen resetting it, held fingers and drags deferring it, and no reset from automatic playback/clock updates. Timeout/Back restore only the clock; Home closes all navigation to the player. Test independent browsing-return rules, background suspension, close/reopen races, and disabling mode with pending timer state.
- Validate supported API-level chooser/role behavior, package visibility, process recreation and Home intent delivery, plus actual head-unit boot, hardware Home, and wake/OEM behavior. Android restrictions are not bypassed and launcher eligibility is not evidence of persistent process survival.

### App drawer redesign acceptance

- Compare the December drawer references with zero, one, four, five, and nine visible pins. Verify three horizontal dock pages alongside independent vertical grid paging and fixed Search, menu, and Back controls. Verify menu dismissal and dock interactions in both pane arrangements.
- Open from a later page and verify every new drawer opening starts at page one, with or without pins. Refresh in an already open drawer preserves/clamps its page.
- Pin at least nine apps in a known order, reorder across pages, tap Done and restart. Verify the confirmed order, continued alphabetical copies, and shared Unpin state. Unpin returns to the first grid page and clamps the dock page if necessary.
- With five saved pins, disable one and verify its placeholder keeps its slot and the second page stays reachable. Check the tap message and long-press Unpin action. Re-enable the app and verify its icon returns in place. Also check an all-placeholder dock and the empty message after removing the last pin. Confirm uninstall removes its pin. Failed discovery and app updates preserve saved pins.
- Verify app-name search filters immediately regardless of case, includes each pinned/unpinned app once, shows all apps for empty input, and displays “No apps found” for no matches. Check automatic keyboard opening, Clear, Close/query reset, and keyboard-first Android Back.
- Verify long-press never launches an app, both grid copies and search use the same app options, Close/Back unwind one level, and blank-space taps do not dismiss. Pin/Unpin exits the popup/search flow to page one.
- Verify native App info targets the selected app, successful external launches close the drawer to the clock, and failures retain the popup with an explanation and unchanged playback.
- Verify automatic/manual refresh, visible loading, overlapping-request prevention, list/page reconciliation, and failure retention of previous apps and pins.
- During uninstall, `ACTION_PACKAGE_REMOVED` refreshes the catalog and `ACTION_PACKAGE_FULLY_REMOVED` prunes the package's saved pins without requesting a second scan.
- Leave search and app options open beyond the configured timeout; neither closes automatically. Return to the grid and verify a fresh timer, including nested flows and stale callback protection.

### Library and source management acceptance

- Keep the browser regression checks: opening and fast-scrolling a large All Tracks list must compose only needed rows; preserve search, scroll, selection, long-press actions and exact playback scope through Menu/Track Options navigation. Measure actual opening/scroll frame behavior on the target phone separately from generated entry-access bounds.
- Keep scanner regression checks: at most four outstanding metadata reads, serialized result application, no full-file audio hashing, safe empty fingerprints, shared artwork caching, unchanged-cache zero-write behavior, and cancellation/reset with pending workers and concurrent playlist edits. Measure initial and unchanged passes separately; identify providers with missing timestamps instead of assuming every rescan is metadata-free.

- Import only selected recursive scopes. Verify per-source exclusions, separately selected excluded subfolders, overlapping coverage, one entry per location, and separate entries for identical copies at distinct locations. Short audio and absent Android music classification do not exclude supported files.
- Exercise startup, reconnect, detected-change bursts, per-source and all-source manual refresh, repeated requests, queued sources, and cancellation. Imports become usable progressively, existing playback stays responsive, and refresh never autoplays. Changes during an active pass are not lost.
- Test disconnection, revoked permission, read errors, confirmed missing files, and incomplete traversal as distinct states. None silently deletes records or memberships. Cleanup preview includes only confirmed-missing eligible files and rechecks eligibility after reconnect/return or permission changes.
- Confirm source removal/exclusion and missing-record cleanup never delete files. Preserve records covered by another source. Removing the playing track through confirmed source removal/exclusion stops and clears selection without advancing; temporary drive loss instead pauses and preserves restoration state.
- Verify tag edits and moves/renames preserving provider authority/document ID retain references/history. A move/rename changing that identity may import a new track without transferring memberships, even when bytes are unchanged; retain the old confirmed-missing entry until explicit cleanup. Empty fingerprints and identical physical copies never merge entries. Reconnection restores retained memberships; re-import after explicit removal does not resurrect deleted memberships.
- Test tag/artwork fallbacks, raw-tag separation, unreadable existing files, corrupt new files, and mixed successful/failed imports. A bad file does not stop the scan; failure details and cancelled/incomplete summaries remain accurate and in-app.
- Metadata refresh must not restart playback or reorder the active queue. New imports wait for a new queue/session snapshot. Versioned scan commits must not reintroduce records after source removal/exclusion or overwrite newer scope decisions.
- Measure large-library scan/query/caching behavior alongside Genuine Shuffle benchmarks; verify responsive browsing/playback and no main-thread traversal, hashing, metadata reads, or bulk persistence. Validate provider-dependent change detection, permission recovery, and USB/SD behavior on physical hardware; emulator checks alone do not establish those guarantees.

### Playback and queue lifecycle acceptance

- Verify browser selection replaces the exact displayed collection/search scope without confirmation, including restarting the same song; Queue selection retains the queue and targets exact duplicates. Known-unavailable selection changes neither playback nor queue. Play on an empty queue prompts rather than inventing a queue.
- With Shuffle off, verify selection partway through a collection preserves the full ordered snapshot and only wraps automatically with Repeat All. Check Previous at positions below, exactly at, and above three seconds; Next overrides Repeat One. Both preserve paused state, including asynchronous shuffle preparation at a boundary.
- Exercise first/last-entry boundaries with every shuffle/repeat combination. Forward shuffle wrapping generates a fresh session; backward wrapping retains existing order. Natural Repeat Off completion retains the final entry and Play restarts it.
- Verify current-entry drag preserves audio/position and subsequent playback follows the new position. Current removal advances only to a later playable entry without wrap, preserving paused state; no successor clears selection. Empty-queue addition selects paused; duplicate additions append distinct occurrences.
- Test latest-first Play next, exact Queue targeting, and pending-request priority over Repeat One, followed by repetition of the last requested track. Repeat All without shuffle retains queue edits; with shuffle it snapshots latest collection membership and discards temporary queue edits for the new session.
- Verify one-shot stop priority over repeat, marker replacement, preservation on pause/seek/reorder/scheduling, and clearing on removal, unplayable skip, manual Next away from the marked current track, explicit different-entry selection, or queue replacement. After a consumed stop, Play advances/wraps only as specified and never replays solely because Repeat One is active.
- Inject open/decode failures across multiple entries and all repeat modes; recovery terminates after at most one attempt per remaining entry and cannot keep regenerating shuffle sessions. Separately verify active-drive removal pauses and explicit source removal stops/clears under the library rules.
- Verify seek previews, cancellation, bounds, ±10 seconds, and unchanged shuffle consumption. Seek-to-end while playing processes completion once; paused seek-to-end defers it until Play. Distinguish natural-completion replay from scheduled-stop continuation and avoid double advancement from simultaneous engine completion and seek callbacks.
- Run meaningful coordinator tests and real-engine/device checks; demo timer tests alone cannot validate audio continuity, decoding errors, seeking, or owning-thread behavior. Also apply the Persistence, restoration and interruptions acceptance checks below.

### Persistence, restoration and interruptions acceptance

- Restore queue edits, exact occurrence IDs, current position, shuffle consumption/order/history, repeat, scheduling, and stop/continuation state after a fresh process start; remain paused by default and test the separately specified opt-in autoplay cases. Cover boot/manual launch, natural completion, consumed scheduled stop, and paused seek-to-end separately. Restoration must not record a new Recently played event.
- Distinguish fresh process creation from UI recreation/return to an existing service. Backgrounding, display-off, and recent-task dismissal must not deliberately stop live playback. Force-stop/process loss followed by launch restores paused by default, with only eligible opt-in resumption; do not claim service survival.
- Restore with absent storage or lost permission: retain selection/position and show unavailable state; Play reports the problem without skipping, Next works normally, and access restoration never starts music.
- Verify five-second playing checkpoints and transition-triggered saves, with no full queue rewrite on position ticks. Inject interrupted writes, stale write completion, mismatched versions, corrupt snapshots, and absent valid recovery points. Recover only internally consistent data, preserving unrelated library/settings data; never invent a queue.
- Simulate full storage and write failures: playback remains usable, the last valid session survives, one actionable in-app warning is presented without repeated disruption, and bounded background retries eventually save current state when storage recovers. Verify snapshot/checkpoint work stays off-main with available fixtures; disclose limits of power-loss testing.
- Test navigation ducking and volume restoration, pause during ducking, user volume changes during ducking, calls, competing audio focus, denied Play, overlapping interruptions, and late callbacks. No event clearing an interruption may auto-resume paused playback or revive a denied delayed Play request.
- Disconnect/reconnect the active audio output: pause, clear autoplay eligibility, and remain paused. For supported sleep/wake, verify paused default and the explicit opt-in previously-active exception. Display-off alone preserves playback. Test explicit UI/notification/hardware Play against the same availability/focus checks and queue transitions.
- Validate real audio, background service, notification/media controls, USB/SD loss, audio routes, and sleep/boot behavior on minimum/modern Android and representative head units. Treat provider/OEM-dependent behavior as unvalidated until physically exercised; demo snapshots do not establish production compliance.

### Genuine Shuffle acceptance

- Exhaustively validate tiny-library admissible sets, feasibility, opening relaxation, pinned selections, and directed-pair scoring; test membership changes, projected comparisons, and empty/singleton/two-track cases. Establish uniformity by algorithm reasoning and exhaustive bounded-choice checks where feasible; frequency tests are supplementary, not proof.
- Audit unbiased bounded draws and entropy reachability for large permutations. Verify no truncating seed, modulo bias, random-key collisions, repair bias, or fixed-attempt fallback. Verify each generated queue contains precisely its eligible snapshot once before intentional overrides.
- Exercise normal completion, Next and forward jumps, Previous, Repeat One/All/Off, stop markers, Play next, manual duplicates/reordering/removal, shuffle off/on, browser replacement versus Queue selection, and paused restoration. Consumption history never resets merely because the cursor moved backward or shuffle was toggled. Deliberate backward replay follows the existing sequence and moving a consumed occurrence into the future requests replay; explicit replay eligibility survives toggles without generally re-enabling consumed tracks.
- Verify freshness against the previous original generated order for the same collection across collection switches and process restarts. Manual changes and uncommitted prefetch do not overwrite history. Confirm next-session opening uses the actual last played track at activation; invalidate/regenerate a candidate if that constraint changed.
- Test changes during generation: cancellation, source loss, membership version changes, queue replacement, pause/stop, and restart. Never publish stale results or start audio after the user's pause. Force repeated candidate rejection and confirm responsiveness and permitted boundary waiting without weakening checks.
- Use available fixtures to check responsiveness during generation, queue navigation, persistence and restore; confirm no O(n) shuffle/serialization or blocking database/filesystem work on the UI thread. Verify query counts remain independent of sampling retries and routine track changes do not scan the whole collection. A full 100k-track benchmark is excluded from the agenda.
- Validate on API 23 AVD and representative low/medium-powered physical head units; report measured results and limitations. No numerical latency/heap guarantee has been agreed; report only performance supported by the fixtures exercised.

### Genuine Shuffle cross-feature conflict review acceptance

- In A → B → C → D, Previous from C to B allows subsequent B → C → D while consumption remains recorded. Drag played A after C and verify A plays when reached. Toggle Shuffle off/on and verify scheduled requests/deliberate replays remain eligible without restoring every consumed track.
- Shuffle-off preserves Play next priority, restores eligible collection entries to original order, and places manually appended occurrences afterward in append order. It explicitly replaces ordinary drag order. Re-enabling compares the new freely shuffled remainder with its immediate predecessor, leaving committed original-session history intact.
- Start a collection whose previous opening was A immediately after audible B from another collection: enforce both exclusions where feasible, with the agreed tiny-library/user-selection exceptions. Changing the last audible track during prefetch invalidates an incompatible opening before activation.
- Build a queue solely with Add to queue, including A/A/B and all-A cases. Shuffled Repeat All retains requested occurrence counts and never expands to the library. Track-level freshness must not count exchanging identical-track occurrence IDs as improvement. Verify occurrence-uniform sampling, pair multiplicities, deterministic feasibility-based relaxation, and termination on empty eligible membership.
- Edit search text without selecting a result: playing collection remains tied to the original query/scope. The next shuffled session refreshes that scope. Emptying an existing collection stops at the boundary; deleted-playlist fallback remains separate and does not resurrect removed library tracks.
- Change collection membership/availability/order during preparation and verify regeneration before activation, with responsive cancellation and permitted boundary waiting. Metadata-only updates with unchanged effective inputs must not restart preparation. Do not repeat library scans/queries for random retries.
- Restore manual-source provenance, duplicate counts, explicit replay intent, consumption, and generated history consistently. Qualifying opt-in autoplay resumes that same session, and preparation/restoration alone never commits a new session. Optional Launcher mode must preserve this session state; pressing Home cannot reshuffle or trigger autoplay.

### Long-title acceptance

- Use the documented long artist, album, and track fixture across all nine screens; confirm overflowing titles, row metadata, and context headings scroll automatically, including selected rows with playback indicators.
- Confirm the 1.5-second initial/repeat pauses, continuous looping, and restart from the beginning when text changes. Verify short text remains stationary with its existing alignment.
- Confirm original font size, single-line layout, selection colors, and clipping within each label; ensure scrolling never draws into playback indicators or the clock and does not interfere with row taps or list scrolling.

### Artists-flow acceptance

- Artist-tag grouping differs correctly from Album Artist; missing tags use Unknown artist. Artist rows sort alphabetically and show singular/plural distinct album counts, including Unknown album and disconnected sources.
- Duplicate album copies across sources count once per artist; identical album titles belonging to different artists remain scoped to their artist. Duplicate track titles remain distinct selectable tracks when real library data is connected.
- Artist detail, Tracks, and Albums headings reflect the chosen artist. Tracks have Artist - Album subtitles; album rows alone have year subtitles, including Unknown year.
- Search filters only the appropriate field and artist scope. Empty/no-match results never show tracks or albums from another artist.
- Play all replaces an existing queue, disables shuffle, starts in alphabetical title order using normal unplayable-track handling, and returns immediately. Individual track selection queues displayed results and uses the existing 15-second inactivity return instead.
- Artist-album taps retain selection and open shared album options for the whole album, including compilation tracks by other performers; navigation does not initiate playback.
- Both Back mechanisms follow the specified hierarchy and restore queries, scroll positions, and last-opened artist selection without leaking state between artists.
- Compare all four panes against their reference PNGs while verifying the clock, volume, and transport controls remain available.

### Albums-flow acceptance

- Same album title with different effective Album Artists remains separate; compilation performers share an album when Album Artist matches. Missing Album Artist falls back to track Artist, then Unknown artist.
- Track counts include distinct physical copies and disconnected entries; unknown year and singular/plural subtitles display correctly.
- Album lists are alphabetical; album tracks sort numerically by disc/track (including 2 versus 10), with missing track numbers after numbered tracks within each disc. Rows show duration and the selected-track indicator.
- Play album replaces the existing queue, disables shuffle, and returns immediately; individual selection queues displayed results and retains the inactivity return. Empty/unplayable collections never start unrelated music.
- Artist shortcut uses Album Artist scope without changing the main Artists list; test a Various Artists compilation and an equal name present in both scopes.
- Album navigation from Artists opens the whole compilation. Back retraces each entry path, restoring query, scroll, and selection without scope leakage.
- Interim list/options search stays within the agreed album/title scope and preserves numeric ordering.
- Compare all three panes against the renamed references and confirm both Album Tracks icon states use the supplied assets and colors.

### Playlists-flow acceptance

- Overview shows the three built-ins in fixed order, divider, alphabetical custom playlists, and the empty-custom-list message when appropriate; all rows scroll together. Both plus-button states match supplied SVGs, and no detail screen shows a plus button.
- Create/rename trim names and reject blank, case-insensitive duplicate, and reserved names. Cancel leaves data unchanged. Create stays on the overview; rename preserves membership and stable identity.
- Only custom playlists offer Rename/Remove. Remove requires confirmation and leaves audio files and the active queue intact, including when the deleted playlist supplied that queue.
- Favorites sorts by most recent membership; removing a favorite does not delete its track. Custom-track removal affects only that playlist, new tracks append, duplicate membership is rejected, and each completed reorder drop persists. Done exits Reorder mode.
- Import/play 51 distinct tracks to verify each recent list holds 50. Replay an older track to verify it moves to the top without duplication. Failed starts and paused restoration do not update Recently played; unchanged reconnects do not update Recently added.
- Selecting a song snapshots displayed order, preserves shuffle, and arms the 15-second return. Subsequent recent-list updates, playlist edits, or deletion do not mutate that queue; editing cancels pending return.
- Verify distinct empty messages, track subtitles/indicators, Back hierarchy and restored scroll positions, and unchanged clock/transport availability. Recently played uses the shared built-in layout; populated custom playlists use `015` and empty custom playlists use `016`.

### Playlists, favorites and recent lists functionality acceptance

- Verify unavailable retained tracks support membership edits without enabling playback. Duplicate adds remain unique, custom additions append, and Favorites remove/re-add moves the track to the top without changing the active queue.
- Inject transaction/write failure for creation, rename, membership, reorder, and deletion: retain committed state, show an error, and never display false success. Verify stable identities and atomic creation-plus-membership from the player popup.
- During playback, edit and delete the source playlist: current queue remains unchanged. With Shuffle + Repeat All, use current membership for existing playlists and the retained collection snapshot for a deleted playlist. Verify this fallback survives session restoration, respects library removals/availability, excludes temporary queue edits, and does not attach to a newly created same-name playlist.
- Verify actual starts, explicit replay, Repeat One iteration, ordinary resume, seek, failed start, and paused restoration independently against Recently played updates. Deduplicate repeated engine callbacks for one start; keep 50 distinct entries. Confirm initial-import timestamps survive rescans, reconnects, and identity-preserving moves.
- Confirm both recent lists offer no clearing, per-entry removal, or reorder actions. Library-record deletion removes associated entries; temporary disconnection does not. Apply existing built-in rename/delete restrictions and playlist naming validation.

### Genres-flow acceptance

- Case/outer-whitespace variants group together; blank tags use Unknown genre. Multi-genre tracks appear once per applicable genre, without guessing delimiters in a single genre name.
- Genre track counts retain disconnected entries and separate physical copies. Artist rows use track Artist and count only associated album titles containing that artist's matching tracks.
- All four list types sort alphabetically by their displayed name/title. Search stays within the relevant field and genre scope, and empty matches never expose unrelated entries.
- A 12-track album with 3 matching tracks qualifies, displays 12 tracks, and opens all 12. Nonmatching tracks do not gain genre membership merely through that album.
- Opening an artist retains genre filtering for Play all, Tracks, and qualifying Albums. Opening any whole album leaves that filter; its Artist shortcut is unfiltered Album Artist scope. Back restores the previous genre/artist context and list state.
- Genre Play all replaces the queue, disables shuffle, and returns immediately. Individual track selection preserves shuffle, snapshots displayed results, and uses the 15-second return. Empty/unplayable collections never start unrelated tracks.
- Compare the five panes with references 018–022; verify the equally spaced three-button Browse layout and existing pressed/unpressed assets, unchanged clock/transport access, retained selection, scrolling, and long-title behavior.

### Manage playlists popup acceptance

- Match references 023–026, including fixed panel size over the seek bar, empty-custom message/divider, shared scrolling, Favorites-specific checkbox color, top buttons, and both pressed backgrounds. Hidden controls cannot receive popup touches.
- Open for playing and paused selected tracks; disable with no selection. Verify existing memberships, single-toggle row/checkbox behavior, immediate persistence, unique membership, and unchanged audio files/active queue.
- Verify closed icon states for no membership, Favorites only, custom membership only, and removal of the last membership. Open/toggled state always wins while editing.
- Creation uses the same validation as the overview but adds the selected track and returns with its new playlist checked; cancellation creates nothing. Overview creation still creates an empty playlist.
- Automatic advancement and manual track changes close popup and nested creation prompt, discarding uncommitted drafts. Pause/resume, seeking to restart the same track, and volume changes do not close it or change the editing target.
- Close, toggle, and Back dismiss correctly; nested Back first cancels naming. Clock/blank touches leave it open, and Menu closes it before navigation.
- Keep popup/button fully opaque beyond the normal fade interval; dismissal restarts fading. Verify no inactivity-driven popup closure and no interference with the browsing-return timer.

### Folders-flow acceptance

- Virtual root contains only selected sources, with no subtitle or Previous directory row. Browsing stays within source grants; parent from a source root returns to virtual root.
- Directory contents show folders and supported audio filenames/extensions only, with the supplied icons. Empty folders remain navigable and display the agreed empty message when appropriate.
- Previous directory scrolls with rows and precedes naturally sorted folder/audio groups. Verify numeric names, duplicate filenames, and long labels.
- Normal selection queues only the current directory's audio, excluding descendant files; recursive search selection queues all matching audio results, never folder results. Both preserve shuffle and use the existing inactivity return.
- Search includes nested folder names/audio filenames, shows distinguishing relative paths, and respects selected sources. Back clears search first; opening a folder result exits search and parent navigation follows its actual parent.
- Both Back controls restore directory scroll state and return to Menu at virtual root. Folder navigation alone does not start playback or arm automatic return.
- Disconnected sources remain at root with a reconnect message. Removal while browsing returns to root and applies the existing active-playback pause rule without deleting library references.
- Compare root/subdirectory layouts to references 027 and 028; confirm persistent clock/transport controls and metadata on the player versus filenames in the browser.

### Splash/startup acceptance

- Compare the full-screen splash with reference 029 on small and wide landscape displays: warm background, proportionate logo, Inter Bold wordmark, no clock or player controls.
- Fresh manual and boot-triggered starts show branding without a forced minimum duration; readiness triggers one 300 ms exit fade and a single destination transition.
- First-time users route to onboarding, completion/skipping itself routes to a paused player; later launches follow the opted-in startup policy, and setup completion survives relaunch and recreation.
- Return from background, wake of an existing session, recomposition, and same-session activity recreation do not replay app-controlled branding. Active background playback is unchanged; fresh restored sessions stay paused unless the explicit opt-in eligibility policy permits one attempt.
- Slow scans, missing USB/SD storage, and artwork work do not hold the splash. Recoverable failures reach an actionable destination state.
- Validate API 23 and Android 12+ system-launch handoff for blank flashes, duplicate holds, aspect-ratio distortion, and logo masking. Distinguish the OS-provided launch surface from the custom splash in results.
- Preserve existing debug screen fixtures through splash bypass and add a dedicated splash fixture; verify production launch uses normal readiness routing.

### Drag-only slider acceptance

- Taps anywhere, stationary holds, below-threshold jitter, and vertical-only movement issue neither seeks nor volume changes. A drag beginning outside the thumb/endpoint target never activates adjustment by crossing it later.
- Start off-center within the generous target and confirm no initial coordinate jump. Valid horizontal movement changes the preview/value smoothly and clamps at both range endpoints.
- Seek drag updates visual progress/time only; release commits exactly one seek, and cancellation commits none. Track changes cancel stale previews. Playing/paused state remains unchanged and invalid/nonseekable tracks cannot scrub.
- Volume retains its thumb-free appearance, supports easy endpoint grabbing including 0%/100%, updates continuously only after drag recognition, and retains its last applied value on cancellation. Verify this on player and browsing screens.
- Additional fingers cannot retarget the gesture. Losing the initiating pointer cancels safely; touch activity still participates in normal inactivity handling.
- Accessibility progress adjustments, hardware volume keys, and +/-10-second controls remain available. Existing popup coverage still prevents touches reaching a hidden seek bar.

### Track Options acceptance

- Verify eligible track rows across browsers and search, including Folders audio rows. Long-press never starts playback; non-track rows keep their previous actions. Favorites/custom playlists retain their existing menus with Track options before removal.
- Match normal/pressed references 030–031, hide the underlying track list, and block hidden-row input while retaining the clock/volume/transport controls. Target metadata remains fixed as playback advances.
- Verify popup nesting, one-level Close/Back, ignored blank taps, restored source-list state, and cancellation of automatic return. Scheduling success returns directly to the source list with a confirmation toast.
- Membership edits and creation affect only the fixed target and persist without altering playback. Closing collections returns to Track Options. Playback advancement leaves this nested flow intact while the main-player collections entry still closes on track change.
- Play next moves the earliest upcoming occurrence or inserts when absent; repeated A then B requests yield B then A. Verify shuffle stays enabled and untouched queue order is preserved, including repeated track identities and targeting the current track.
- Paused scheduling stays paused; no-current-track scheduling creates a paused first occurrence. Neither operation restarts the current song or changes its position.
- Stop after this song attaches one marker to the scheduled occurrence, replaces only the previous marker, survives other Play next requests, stops at marked completion despite repeat, and retains remaining queue content. Verify paused restoration of scheduling state.
- Once Queue is implemented, Add to queue is enabled outside Queue and disabled within it; Remove from queue is enabled only within Queue. Until implementation both remain disabled. Track info opens its specified panel.

### Main player redesign acceptance

- Compare reference 033 for the two new buttons, endpoint-aligned Previous/Next, centered Play/Pause, and time labels above the seek bar. Verify consistent transport positions across screens and overlays without changing top controls or the clock split.
- Verify supplied Queues/shared info icons, Queues opening its screen once implemented (disabled until then), and disabled Track info with no selected track.
- Open Track info directly while playing and paused; preserve playback and queue, retain the captured target after Next, and return home via Close or Back. Verify the existing Track Options entry still returns to Track Options.
- Verify panel coverage blocks underlying new-button input, all designated controls, including the optional drawer button, share fading/restoration, and disabled controls remain disabled after touch restores opacity.
- Verify seek/time labels move only where already present, and transport actions plus drag-only seek/volume behavior are unchanged.

### Track info acceptance

- Match reference 032: fixed left/right split, fixed Close and heading, scrolling tag values, visible clock/volume/transport, hidden search icon, and no interaction with hidden track rows.
- Verify the six tag fields appear in the specified order. Missing and blank values show “Empty”, and a tagged `3/12` supplies both numbers. An album total skipped by the reader shows “Not read”.
- Verify separate artists retain order and spelling when comma-joined, names containing `/` or `&` remain intact, and full release dates display their year.
- Verify long multiline values remain fully readable through wrapping and scrolling.
- Open info for a track other than the playing track and advance playback: the inspected track remains fixed, with no unintended playback or queue changes.
- Verify Close/normal Back/system Back return to Track Options, long-press Back returns home, blank taps do nothing, and no automatic return interrupts reading or is re-armed on close.
- Disconnect a source: cached metadata remains readable with its saved-tags notice; without cached metadata, show an unavailable message instead of falsely empty tags.

### Queue screen acceptance

- Match reference 034 with shared controls, QUEUE title/icon, handles, subtitles, current highlight, and empty state. Show the full effective queue, including duplicates and earlier entries, and open at the current occurrence.
- Tap a different occurrence to play from its start without queue replacement; tap current to resume paused playback or leave active playback uninterrupted. Preserve shuffle/repeat.
- Drag handles reorder any occurrence without interrupting audio or resetting position; row long-press opens Track Options. Drop commits immediately, cancellation does not commit, and shuffled playback follows the displayed edited order.
- Advance playback during a drag and verify identity remains stable. Replace the queue/remove the target and verify safe cancellation without reverting unrelated changes.
- Add outside Queue appends a distinct occurrence, preserves playback/shuffle, selects paused when empty, and confirms by toast. Verify Add is disabled in Queue and Remove is disabled elsewhere.
- Remove one exact duplicate without confirmation or file/library changes; verify current-entry removal while playing and paused, skip failures, and no wrapping when no next playable entry remains.
- Verify exact-occurrence Play next/Stop actions, disabled Play next on current, current Stop without duplication, marker retention on drag, clearing on removal, repeat override at completion, and explicit Play continuing after the marked entry.
- Verify the 15-second timer starts on entry, resets on interaction, cannot interrupt dragging/popups, and restarts after returning to Queue. Check scroll restoration after actions and normal Back to player.
- Restart after queue edits and verify occurrence order and marker persist with playback restored paused by default; separately test qualifying opt-in autoplay.

### Monochrome playback notification icon acceptance

- Verify the supplied brand-derived silhouette is recognizable at actual status-bar and notification sizes, with a transparent background and no opaque rectangular plate.
- Verify Android theme tinting on available light/dark surfaces on API 23 and a newer Android version.
- Play, pause, change tracks, and recreate/update the notification; verify all playback notification paths retain the same small icon.
- Verify launcher branding, notification album artwork, transport action icons, notification lifecycle, and playback behavior remain unchanged.

### Menu paging and Years browser acceptance

- Compare both pages against the original layout references, accounting for Years in the first-page bottom-right slot and Folders in the second-page top-left slot. Verify horizontal swipes, dot taps, no wrapping, fixed Settings and shared control positions, and RHD behavior.
- Verify a new Menu opening from the player starts at page one. Back from Years returns to page one and Back from Folders returns to page two. Paging and browsing alone do not arm automatic return or start playback.
- Group tracks from multiple sources by their own Year metadata; verify newest-first numeric order, full-date extraction, correct counts, distinct file copies, and Unknown year last for missing/invalid tags.
- Open a year and verify TRACKS/year headings, alphabetical track titles, Artist - Album subtitles, shared Track Options, and existing queue/shuffle behavior.
- Search year labels and then year-scoped song titles; verify selection queues the matching year-track subset and queries do not leak between years. Check retained scroll, selection, Back hierarchy, search-dismissal precedence, and long-press Back.
- Verify “No years found” and “No tracks found” states, source availability behavior, and the existing selection-triggered inactivity return and search/popup cancellation rules.

### AVD acceptance

- Install APK and operate without network or Google Play Services on API 23 and a modern Android image.
- Exercise 100 mixed-format tracks, missing tags/artwork, corrupt files, nested folders, duplicate copies, and non-Latin metadata.
- Confirm scanning remains responsive and does not interrupt playback; record scan/startup timings without claiming a hardware performance guarantee.
- Validate background playback, activity recreation, process termination/relaunch, persisted position/queue/modes, and no unsolicited playback on boot.
- Confirm persistent clock and transport controls, readable fixed split, long-title handling, full-screen landscape, and configurable formats/backgrounds.
- Verify diagnostics remain local and exported reports omit paths by default.

### Later physical-head-unit validation

Actual USB/SD detach/reinsert, real sleep/ignition cycles, steering-wheel/media/volume integration, audio routing and call interruptions, boot behavior, OEM process management, and low-powered-device performance require hardware testing. Do not mark these as validated from AVD simulations alone.

## 8. Assumptions, exclusions, and open risks

### Explicit assumptions/defaults

- Track Options implementation defaults: use “Save to playlist” as shown in reference 030 for the add/remove action; toast wording may follow the examples above. If a marked occurrence is removed, skipped as unplayable, or its queue is replaced, clear its stale stop marker rather than attaching it to a different occurrence. The Queue screen specification above defines explicit Play after a consumed stop and exact-occurrence queue management.

- Albums implementation defaults to validate with real metadata: missing/invalid disc number is disc 1; missing track number displays `--`; unknown duration displays `--:--`; ties use title then stable track ID. For conflicting album years, display the most frequent known year (earliest on a tie). These are defaults, not separately confirmed interview decisions.
- Artist-list album counts retain the prior distinct-title rule; artist album rows use the new title + Album Artist identity to avoid merging unrelated albums. Revisit the count rule if same-title albums with different Album Artists make this distinction confusing.

- Clock defaults to 12-hour with a 24-hour switch; date is fixed DD-MM-YYYY. Additional date formats are deferred.
- Exact dark preset color values and missing-order tie-breakers will be fixed during design implementation.
- Crossfade, equalizer, and guaranteed gapless playback are deferred.
- No deadline and no numeric startup/scan-time guarantee have been agreed.
- The initial test library was 100 tracks; subsequent performance checks exercise a generated 10,000-track browser and 1,470 short MP3/FLAC files. These fixtures do not establish physical SD-card performance, and there is no artificial import limit. Responsive UI and low overhead remain design goals. The full 100k-track benchmark is excluded from the agenda; performance at that scale is not an achieved claim or a pending acceptance gate.

### Excluded from v1

Streaming, cloud sync, accounts, monetization, online metadata/artwork, portrait layout, metadata editing, arbitrary background images (embedded album-art backgrounds are in scope), and playlist/favorites import/export.

### Risks to resolve or document

- The compatibility/contracts stage verifies the retained toolchain and selected Media3/Room runtime build requirements against official documentation. Android service/storage/audio behavior and modern-AVD integration still require validation; see `docs/compatibility-and-contracts.md`.
- USB providers, persisted access, boot UI launch, steering-wheel controls, and sleep signals vary by device; some require device-specific configuration.
- Byte-identical copies and simultaneous moves can make original file identity impossible to infer unambiguously. Never silently transfer the wrong playlist/favorite references.
- Full-file hashing was removed from normal scans by agreement on 2026-11-28. Moves/renames changing provider identity are not promised to preserve memberships, even without tag edits.
- Sudden power loss can lose recent unsaved state. The agreed position checkpoint target is five seconds plus transition saves, not a guaranteed recovery bound; storage failures or fallback snapshots can increase loss. Validate persistence on representative hardware.
- Physical screen readability, fonts/assets, codec variants, and performance need empirical validation.
- AVD-only delivery must clearly disclose the remaining physical-device validation gap.

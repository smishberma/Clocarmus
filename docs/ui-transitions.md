# Navigation transitions

Player navigation uses a 300 ms crossfade by default. The outgoing view fades
out while the incoming view fades in. Initial display is immediate, and playback
continues during navigation.

The shared `PlayerPaneCrossfade` covers Menu and its library browsers (including
their child pages), playlist membership, track panels, Settings pages and
Appearance palettes, and the Launcher-mode app drawer. Back, Close, automatic
player returns, and long-press Back use the same transition as forward navigation.
The volume slider and transport controls remain steady. Hardware volume changes
animate the slider fill without recomposing the open browser. The slider listens
for media volume, mute and output changes while the player activity is visible.
It switches immediately to the white mute glyph when the media stream is muted
or its volume is zero, independently of the fill animation. When the activity
becomes visible again, it shows the current media level and mute state
immediately. The clock remains steady except when switching to or from the app
drawer on its half of the display.

Settings → Screen offers optional inactivity screen dimming, off by default.
While the player activity is resumed, a shared two-minute timer covers both
panes and all in-app dialogs. It starts a one-second fade to 70% black. The
window that receives a wake touch consumes the gesture through release or
cancellation, including outside taps on dialogs. A wake touch also restores
faded player buttons immediately and restarts their ten-second countdown
on release. A held touch defers dimming.
Media-button input resets the timer and continues through normal media-session
dispatch. The timer is independent of playback and of the player button fade.

Navigation snapshots retain the outgoing destination until its fade finishes.
Outgoing views have their touch input and accessibility semantics suppressed and
use an inactive lifecycle owner so their Back handlers cannot intercept the
incoming destination. Browser saveable state and the source behind track panels
remain available, preserving searches and scroll positions.

Shared library browsers render rows with `LazyColumn`, keyed by the existing row
identities. Each destination saves its first visible item and pixel offset; opening
track panels or returning through Menu retains that position. A changed search
resets its results to the top. The supplied scrollbar uses rounded row heights and
gaps, including the shorter folder rows, so dragging can jump across a large list
without composing intermediate rows. Scrollbars show a white pill only when
content overflows, including while idle. The pill covers the visible fraction of
the content, with an 88-unit minimum and room to travel to either end. Track Info
and Add to Playlists share the same pill and scroll with swipes on their content.
The pill moves in a graphics layer while the touch and accessibility bounds stay
fixed. Repeated pointer movements that map to the same pixel do not request
another scroll. The floating indicator follows the pill during placement and
updates its text when the initial changes.
Genres, Albums and Artists prepare their grouped results on `Dispatchers.Default`.
The player shares lazy genre and album indexes across these destinations until
the library tracks change. A genre with no matches skips album grouping. Artist
album rows retain their album identities so a tap can open the full album
without regrouping tracks. A library refresh keeps the current list mounted
until the replacement is ready, preserving the query and scroll position.
Genre counts and album summaries use membership directly. Track ordering is
calculated on demand and reused for the current library. Shuffle membership
resolution for a single genre scans only for that genre's matches.
Album, artist, genre, year and folder searches filter and build rows on
`Dispatchers.Default`. Playlist track rows are prepared there too. The displayed
rows and their playback query are published together. A new search resets the
scroll position when its results arrive, and a superseded search cannot replace
newer results. Folder playback uses the file order from the displayed result.
All Tracks sorts and filters on Default when
the library or query changes, retaining the query with its displayed results for
playback scope. Transport and navigation recompositions reuse those results.
When an applied query is nonblank, the shared browser shows Cancel search below
the title, even if the result set is empty or includes every item. Draft edits
affect the list only when submitted. The pill and the dialog's Show all action
both clear the current destination's query and restore its full collection.
All Tracks places Shuffle all inside the scrolling list, above the first result
and below Cancel search when a query is applied. The button appears when the
current results contain a playable track. Activating it returns directly to the
player and starts a fresh Genuine Shuffle pass in that scope.

Clocarmus uses a left-to-right layout in every system locale. The seek bar starts
under the elapsed-time label on the left and advances to the right. Arabic text
retains its natural reading direction within labels. Album subtitles isolate the
artist, year, and song count so Arabic names do not reorder the neighboring
fields. English album and song counts keep the number before the noun.

Queue and custom playlist Reorder mode use the same six-dot handle on the left.
The current track keeps its playback indicator in Reorder mode. The lifted row
stays under the grab point as the list scrolls, and neighboring rows slide when
its center crosses their original midpoints. Edge auto-scroll runs while the
finger is in an edge zone and the list can scroll in that direction. Releasing
commits one move. Cancel restores the order from before that gesture, including
any earlier drops. Queue moves use occurrence IDs and apply to the live playback
sequence. Custom playlist moves update the saved playlist immediately and leave
the active queue intact. The centered Done pill above the playlist tracks exits
Reorder mode.

Browser validation on 2026-11-27: debug build, compatibility verification, lint
(0 errors), Android test APK assembly and 235 JVM tests pass; the existing mixed
duplicate scalability benchmark remains skipped. Three browser instrumentation
tests pass on both API 23 (`headunit_a6`) and API 29 (`headunit_a10`): a generated
10,000-track list accesses fewer than 300 track entries on opening and fewer than
1,000 through an end jump, retains selection/long-press actions and scroll position,
and preserves search through Menu return. These entry-access bounds detect eager
row construction; they are not frame-time measurements. Visual captures and test
logs are under `build/visual-comparison/browser-performance/`. Physical head-unit
timing remains unmeasured.

Long-press Back still clears unfinished local work before saving browser state.
Settings retains its outgoing page visually while saving the Settings home
for the next entry. Theme destinations return through Theme. Manage folders
returns through Manage and Library. The Settings home shortcut closes on Back
or an outside tap. A shortcut rescan opens the shared scan dialog and leaves
the category list visible when the dialog closes.

Holding the main player's artist, album or year area opens the current track
artist's options directly, including from paused playback. The shortcut starts
with the artist's whole-library scope even when playback came from a search or
filtered browser. Tracks and Albums return to artist options, then Back returns
to the player. The shortcut leaves the current playback session in place.

For visual checks, debug launches can use `reference_preview=true` for stable
sample tracks and a fixed clock. After checking animations, stop that activity and
launch without preview extras to restore the user's normal library view.

Menu category pages use the shared Compose horizontal pager within the category
area. The Settings gear beside the volume slider, tappable dots centered below
the categories, and persistent controls stay fixed during swipes. Horizontal
swipes stop at each end. Library destinations, including Years and each year's
tracks, retain the shared crossfade. The menu page survives browser Back navigation
and resets when Menu is opened anew from the player. Year browser state keys include
the selected year, keeping searches and scroll positions independent.

Browser Search and the drawer’s Search apps control share the Menu Settings
gear’s center within their respective panes.

Long-press a pinned dock icon and choose **Drag and drop** to edit the dock.
The drawer shows **Done** in place of Search, suspends its inactivity timer, and
disables app launches and the menu. Drag an icon directly and hold it near
either dock edge to turn pages. Neighboring icons slide aside as the lifted icon
approaches and slide back if the drag reverses. Dropping settles the icon into
the nearest slot on the current page. The order remains continuous across pages
of four pins. **Done** saves the order of the component IDs, including
unavailable pins. The drawer Back button and Android Back discard the draft.
Both exits restore normal drawer controls and start a fresh inactivity interval.
The installed-app grid keeps its separate alphabetical order.

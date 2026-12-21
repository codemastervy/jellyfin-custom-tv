# Phase 3 report: Player and Live TV

Released as v0.20.1-homemedia.3 (PR 14; plugin 1.2001.3.0).

## Done
- **Segment skipping extras.** v0.20.1 already skips intros, credits, previews and recaps from Jellyfin's media
  segments (Intro Skipper fills them) with "Skip" or "Ask to skip" per type. Added:
  - a third action, **Skip after 3 seconds**: the skip button counts down and then skips by itself, and Back
    cancels it;
  - three **skip button styles**: small pill, large centred, or text only (dashboard default, changeable per TV);
  - **Next episode** on credits: when there's a next episode, the button plays it instead of seeking;
  - **dashboard defaults** per segment type. A TV uses them until someone changes that TV's own skip settings
    (in the TV's playback settings for media segments).
- **Cinema Mode** (off by default): before a movie that starts from the beginning, up to 3 pre-rolls from a folder
  on the server, then up to 3 trailers of unwatched movies in your library (no higher age rating than the movie).
  Back or OK skips a pre-roll. When it's on, it replaces Jellyfin's own intros so nothing plays twice.
- **Second subtitle track:** the subtitle button has "Second subtitle…". It lists the video's text subtitles and
  draws the chosen one at the top of the screen, in step with the video, while the normal subtitle stays at the
  bottom. Picture subtitles (PGS, VobSub) can't be the second track.
- **Recordings manager:** a "Manage" pill next to Recordings (Home and the Live TV screen). It lists recordings
  grouped by series with date and size, lets you pick several and delete them, and cancels scheduled recordings
  and series recordings. Deleting and cancelling show only for users allowed to manage Live TV recordings, and each
  asks first.

## Not built, and why
This phase was built in a cloud session that can't reach your TV, your server or an emulator, so nothing in the
player could be tried on screen. I left out the parts that need that, or that touch the live channel start and
seek paths on the must-not-break list:
- **Dolby Vision Profile 7:** whether the TCL C8L decodes Profile 7 directly or needs an 8.1 conversion has to be
  checked on the TV with a test file. Media3 has no built-in 7 → 8.1 conversion; it would mean rewriting the
  video stream's RPU data on the fly. Not feasible to do blind.
- **Rewind and pause on live channels (local buffer):** this wraps the live stream that the fast channel start
  and its 8 s fallback use. Too risky to change without trying it on the TV.
- **Stall recovery during playback:** the same reason. The fast start's 8 s fallback still covers a channel that
  doesn't start. I removed its dashboard switch so the dashboard doesn't show a setting that does nothing.
- **Thumbnail and full-screen trickplay styles:** upstream's filmstrip seek preview stays as it is. The other two
  styles would replace Leanback's seek UI, which needs on-screen tuning.
- **Editing series recordings** (keep up to N, padding): the manager cancels them; editing is still on the
  recording's own screen.

## Changes from the design
- Stall recovery was planned as on by default; it isn't built (see above).
- The second subtitle has a fixed look (white text on a dark band at the top) rather than its own size and colour
  settings.

## Checked
- Plugin: 206 unit tests, including the Cinema Mode plan (pre-roll count, trailer age limit, unwatched only), file
  ids that can't leave the folder, and the player settings defaults.
- App: unit tests for the WebVTT reader and cue timing, segment defaults, button styles and labels, the Cinema Mode
  and second-subtitle switches, recordings grouping and sizes, and the Live TV pills. CI build, unit tests,
  detekt and Android Lint pass.
- Not checked: the TV and the emulator. With the new plugin, the skip button changes look (the small pill is the
  default); everything else stays as before until you switch it on. Please check on the TV: an intro skip, a
  recent channel start, CH+, number entry, the mini guide, the screensaver and a DVD menu title.

## Dashboard (Plugins › Home Media TV Companion › Player and Live TV)
| Switch | Default |
|---|---|
| Second subtitle track | on |
| Skipping extras (countdown, button styles, Next episode) | on |
| Skip button style | Small pill |
| Default action per segment type (Intro, Credits, Preview, Recap, Commercial) | not set (the TV's own settings) |
| Cinema Mode | off |
| Pre-rolls before a movie / trailers before a movie | 1 / 1 |
| Pre-roll folder on the server | empty |
| Recordings manager | on |

On the TV, Settings › Home Media TV › Player and Live TV has: skip button style, second subtitle, Cinema Mode and
Manage recordings.

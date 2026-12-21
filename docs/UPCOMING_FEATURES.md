# Upcoming features

What's still left out of the Moonfin-features design after phases 1 to 5, why it isn't built yet, and what it
would take. See [docs/reports/final.md](reports/final.md) for what is built.

## Player

### Thumbnail and full-screen trickplay styles
- **Now:** upstream's filmstrip preview while seeking.
- **Why not yet:** Leanback's seek bar doesn't say which frame is selected, so one large frame (or a full-screen
  frame) can't follow it without replacing the seek bar.
- **What it would take:** a seek bar of our own (Compose) in the playback overlay that reads the trickplay tiles
  the app already loads, with device tests for seeking and for the DVD menu and Live TV keys.

### Dolby Vision Profile 7 conversion
- **Now:** upstream's setting under Settings › Playback › HDR › Dolby Vision Profile 7 (Enable plays it directly;
  Disable gets the HDR10 base layer from the server). See [dolby-vision-7.md](dolby-vision-7.md).
- **Why not yet:** converting Profile 7 to 8.1 while it plays means rewriting the Dolby Vision metadata in the video
  stream; Media3 has no such step, and the result can only be judged on the TV.
- **What it would take:** a test of Profile 7 files on the TCL C8L first. If Enable already looks right, nothing
  more is needed.

## Home and look

### A true carousel row style
- **Now:** "Carousel" rows show larger posters.
- **Why not yet:** a real carousel (the focused card grows, the others shrink and scroll around it) means a row
  presenter of our own in place of Leanback's, and its look can't be checked by the emulator tests.
- **What it would take:** a custom Leanback row presenter (or a Compose row), tried on the TV for focus and speed.

### Quick Look as a pop-up over the card
- **Now:** Quick Look is a compact details screen.
- **Why not yet:** a pop-up over Home means drawing over the Leanback rows while they keep focus and scroll
  position, which needs on-screen tuning.
- **What it would take:** a Compose overlay on Home that opens on a long press of OK, closes on Back, and returns
  focus to the same card.

### TMDB trailers in the trailer preview
- **Now:** only local trailers preview.
- **Why not yet:** TMDB's trailers are YouTube videos; playing them needs YouTube's player, an outside service the
  app doesn't use.
- **What it would take:** a decision to allow YouTube in the app. Otherwise, more local trailers (for example with
  a trailer-download plugin on the server).

## Ratings

### Sort by MDBList / TMDB rating inside library grids
- **Now:** the Top rated screen sorts by IMDb, Rotten Tomatoes, TMDB or your own rating.
- **Why not yet:** library grids are sorted by the Jellyfin server, which doesn't know the plugin's ratings.
- **What it would take:** either a library grid of our own fed by the plugin (like the Top rated screen, per
  library), or writing ratings into Jellyfin's own fields, which the design rules out (the plugin never changes
  Jellyfin's data).

## Family

### Kids Mode big-button player
- **Now:** Kids Mode uses the normal player.
- **Why not yet:** a simpler overlay means changing the playback overlay, which is shared with Live TV and the DVD
  menu player.
- **What it would take:** a Kids Mode overlay with large Play/Pause, Back 10 s and Close buttons, shown instead of
  the normal controls while Kids Mode is on, with device tests.

### Syncing more upstream settings
- **Now:** Home Media TV settings, upstream's subtitle look and the skip actions sync.
- **Why not yet:** the rest of upstream's settings include device-specific ones (display, audio output, player
  choice) that shouldn't follow a user to another TV.
- **What it would take:** a reviewed list of which upstream settings are safe to sync, added to
  `SettingsSyncClient.registry`.

## Not planned
- **Phone as a remote control for the TV:** not wanted.
- Also out of scope in the design: typing search from a phone, remote-controlling other Jellyfin sessions, SyncPlay,
  retro games, ebooks and audiobooks, offline downloads, Plex/Emby/Silo, merging several servers, watch-party chat,
  achievement badges and a theme store (the theme comes from the web CSS).

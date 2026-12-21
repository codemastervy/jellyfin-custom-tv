# Final report: Moonfin features, phases 1 to 4

All four phases are on main. Phase 1 was built and checked on the TV from the Mac; phases 2 to 4 were built in a
cloud session that couldn't reach the TV, the server or an emulator, so they were checked with unit tests and CI
only. The per-phase reports have the details: [phase 1](phase-1.md), [phase 2](phase-2.md), [phase 3](phase-3.md),
[phase 4](phase-4.md).

| Phase | PR | Release tag | Plugin |
|---|---|---|---|
| 1. Home and look | 12 | v0.20.1-homemedia.1 | 1.2001.1.0 |
| 2. Ratings and discovery | 13 | v0.20.1-homemedia.2 | 1.2001.2.0 |
| 3. Player and Live TV | 14 | v0.20.1-homemedia.3 | 1.2001.3.0 |
| 4. Family and sync | 15 | v0.20.1-homemedia.4 | 1.2001.4.0 |

Release tags for phases 2 to 4 are pushed from the Mac (the cloud session can't push tags). The newest tag is
enough: each release is built from main and includes the earlier phases.

## Every dashboard switch and its default
Plugins › Home Media TV Companion.

| Section | Switch | Default |
|---|---|---|
| Look | Media bar (layout Full-bleed, source Random) | on |
| Look | New releases source / NEW labels | on |
| Look | Trailer preview (local trailers only) | off |
| Look | Row styles (default Classic) | on |
| Look | Poster labels (4K, HDR, Dolby Vision, Atmos, NEW) | on |
| Look | Detail styles (default Classic) | on |
| Look | Seasonal row | on |
| Look | OLED black available (users' default off) | on |
| Look | First-run wizard | on |
| Player and Live TV | Second subtitle track | on |
| Player and Live TV | Skipping extras (countdown, button styles, Next episode) | on |
| Player and Live TV | Skip button style | Small pill |
| Player and Live TV | Default action per segment type | not set (each TV decides) |
| Player and Live TV | Cinema Mode (pre-rolls 1, trailers 1, folder empty) | off |
| Player and Live TV | Recordings manager | on |
| Family and sync | Sync each user's TV settings | off |
| Family and sync | Profile PINs (no effect until a user sets one) | on |
| Family and sync | Server messages | on |
| Family and sync | Kids Mode available on the TVs | off |
| Family and sync | Kids Mode: highest age rating / block unrated | PG / on |
| Family and sync | Kids Mode: hide Live TV / hide Search | on / on |
| Family and sync | Kids Mode libraries | none ticked |
| Ratings and discovery | MDBList / TMDB ratings | on (idle until a key is set) |
| Ratings and discovery | Personal ratings | on |
| Ratings and discovery | Chart rows | on (idle until the TMDB key is set) |
| Ratings and discovery | Calendar (30 days ahead) | on (idle until Radarr or Sonarr is set up) |
| Ratings and discovery | Add to Radarr/Sonarr (admins only) | off |
| Ratings and discovery | Smart Search | off |
| Ratings and discovery | Seerr | hidden until a URL and key are set |

Each TV also has its own switches in Settings › Home Media TV, which only take effect when the dashboard switch is on.

## Left unfinished
- Dolby Vision Profile 7 playback or conversion (needs a check on the TCL C8L with a test file).
- Rewind and pause on live channels with a local buffer, and stall recovery during playback.
- Thumbnail and full-screen trickplay styles (the filmstrip preview stays).
- Editing series recordings from the recordings manager (cancelling works).
- Kids Mode's big-button player and an age filter inside library grids (playback is checked).
- Syncing upstream settings such as subtitle style and audio language.
- Ratings on the Classic details screen (Spotlight and Quick Look have them).
- Built-in Holi, Lunar New Year and Eid dates for the seasonal row (they can be added on the dashboard).

## Please check on the TV
After updating the app and the plugin: Home and its rows, a recent channel start, CH+ and CH-, number entry, the
mini guide, the screensaver, the update check, a DVD menu title, an intro skip, signing in and switching users.

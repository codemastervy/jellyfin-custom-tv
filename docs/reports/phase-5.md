# Phase 5 report: features left out of phases 1 to 4

Released as v0.20.1-homemedia.5 (PR 16; plugin 1.2001.5.0).

## Built
- **Device tests on an Android TV emulator** in GitHub Actions (Android 14 TV image), on every pull request that
  changes the app. They play real streams through the real player from a test server inside the test: direct
  play with its headers and redirect (the fast channel start path), pause and rewind past a channel's own window,
  the same channel without the buffer, and a frozen channel that recovers.
- **Pause and rewind live channels** (off by default). For channels that play straight from their stream, the TV
  keeps the segments that slide out of the channel's short window (up to 30 minutes, in a 1 GB buffer; both can be
  changed on the dashboard). The remote's Play/Pause, Rewind (10 s back) and Fast-forward (10 s on, or back to live)
  work while a channel plays, and a short note shows how far behind live you are.
- **Stall recovery** (off by default). When a playing channel stops moving for 8 s, the app restarts it at the live
  edge; if it's still stuck 10 s later, it restarts the channel through the Jellyfin server. At most 3 times in
  10 minutes, then it stops trying.
- **Seasonal row:** Holi, Lunar New Year and Eid al-Fitr dates for 2026 to 2036 are built in. Servers that already
  have a holiday list get these three added once. Diwali's built-in dates for 2026 to 2028 match published
  calendars.
- **Second subtitle:** size (small, medium, large), colour (white, yellow, cyan) and position (top of the screen or
  just above the first subtitle), in Settings › Home Media TV.
- **Series recordings:** the recordings manager can change how many recordings to keep and how early to start and
  how late to end, as well as stop the series.
- **Full-screen PIN pad** with on-screen digits (the remote's number keys work too). Changing or removing a PIN starts
  with a choice.
- **Kids Mode libraries:** in Kids Mode, a library tab opens a Kids Mode screen with only the titles within the age
  limit (the server filters them). The Favourites tab is hidden in Kids Mode; the Kids Mode Home has a filtered
  Favourites row.
- **Settings sync:** a changed setting is sent 5 seconds after the change. Upstream's subtitle look (size, colours,
  weight, position) and skip actions now sync too.
- **Ratings on the Classic details screen**, on the same line as the year and runtime.
- **OLED black** now reaches the older guide screen's panels (programme cells keep their colours).

## Looked into, and why not
- **Dolby Vision Profile 7:** converting to 8.1 on the TV isn't possible with Media3. Upstream already has a
  Profile 7 setting (Enable or Disable) that covers it. docs/dolby-vision-7.md says how to check on the TV.
- **Thumbnail and full-screen trickplay:** Leanback's seek bar doesn't expose which frame is selected, so a single
  large frame can't follow it without replacing the seek bar. The filmstrip stays.
- **True carousel rows and Quick Look as a pop-up:** both are visual reworks of Leanback screens that the emulator
  tests can't judge. Carousel stays as larger posters, and Quick Look stays as a compact screen.
- **Rating sort inside library grids:** library grids are sorted by the server, which doesn't know the plugin's
  ratings. The Top rated screen does this instead.
- **Kids Mode big-button player:** not built; the normal player is used.
- **TMDB trailers:** TMDB's trailers are YouTube videos. Playing them would need YouTube's player, an outside
  service the app doesn't use. Local trailers still preview.
- **Audio language sync:** the app has no audio language setting of its own to sync.
- **iptv-org streams in tests:** the device tests use a local test channel, because public streams come and go and
  would make the tests fail for reasons outside the app.

## Checked
- Plugin: 232 unit tests, including the new holiday dates and the one-time addition to saved holiday lists.
- App: unit tests for the timeshift playlist (sliding window, caps, restarts, keys, discontinuities), the stall
  watchdog (timings, pause, limits), seek limits, the PIN pad, series recording options and the second subtitle
  look. CI build, unit tests, detekt, Android Lint, and the device tests on the Android TV emulator.
- Not checked on your TV: the new screens' look, the remote's media keys on a real channel, and storage use of the
  buffer. Please check: a channel start, CH+, number entry, the mini guide, a DVD menu title, and, after switching
  them on, pause/rewind and the Kids Mode library tabs.

## Dashboard additions (Player and Live TV)
| Switch | Default |
|---|---|
| Pause and rewind live channels | off |
| Rewind up to (minutes) | 30 |
| Buffer size on the TV (MB) | 1024 |
| Restart a stalled live channel automatically | off |

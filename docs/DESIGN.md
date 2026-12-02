# Home Media TV — design doc (fork of jellyfin-androidtv v0.20.1 + companion plugin for Jellyfin 12.4)

## Context
The family TV (TCL C8L, Google TV) should get a Jellyfin client that looks like the "Glass" web theme, has faster Live TV navigation (country rows, recent/favourite rows, number entry, channel up/down, a mini guide) and starts channels much faster than today's 20–30 s. It installs next to the official app. A companion server plugin gives it per-channel country data, theme tokens, admin layout settings and fast-start data. The app still works without the plugin.

Repo: **github.com/codemastervy/jellyfin-custom-tv** (public, GPL-2.0, plugin in `/server-plugin`). You asked me to pick the name. App ID `org.homemedia.tv`, app name "Home Media Server".

---

## 0. Changes to the brief — APPROVED, with your conditions
All of 0.1–0.6 are approved. Your conditions are now part of the design:
- **C1 Keep-warm (TV):**
  - Candidates are the top N channels from Recent. If Recent has fewer than N, Favourites fill the gap.
  - Opening a warm channel always starts at the live edge; stale preloaded segments are never played (see 3.6).
  - Preload is capped per channel at about 10 s of media or about 20 MB, whichever comes first.
  - Preloading stops after 10 min with no remote input, and on background or screensaver. It resumes on the next key press.
  - Warm channels and bandwidth are reported in the heartbeat.
- **C2 Probe cache:** no writes to Jellyfin's cache folder, and no `IMediaSourceProvider`.
- **C3 Direct play:**
  - Must work away from home over Tailscale. It plays the public CDN URL, so it doesn't depend on the LAN. Fast-start info comes from whatever server address the TV uses (LAN IP, jellyfin.home or the Tailscale address).
  - Nothing in the fast-start path assumes a fixed LAN address.
  - Keeps the 8 s fallback to the normal Jellyfin path.
  - Always reports playback start/stop to Jellyfin.
- **C4 Headers:**
  - Per-channel `#EXTVLCOPT` headers are attached only to requests whose host is that channel's stream host or a host reached by redirect from it (tracked per playback session).
  - Every other request (Jellyfin, logos, other channels) never gets them.
  - Tests check this.
- **C5 Theme:**
  - The static XML "HomeMedia" theme gets extra care on the Live TV Guide grid: cell, header, focus, now-line and the colours for the current programme.
  - THEME.md lists exactly which screens follow the web theme live and which use the static theme.
- **C6 Dashboard ordering:** ▲/▼ buttons.
- **C7 Unofficial notice:** "Unofficial, not affiliated with the Jellyfin project." goes at the top of the README and in the app's About screen.

Original reasoning for each change:

1. **Keep-warm moves from the server to the TV (10c).** In Jellyfin 12.4, a `.m3u8` channel opens as a plain `LiveStream` that only stores the origin URL (`M3UTunerHost.GetChannelStream`). Only MPEG-TS sources get the shared buffered `SharedHttpStream`. If the plugin held an HLS channel "open", no data would flow and nothing would be saved, because each player still runs its own ffmpeg against the CDN. Instead, the app pre-buffers the top N recent channels (default 2, max 5) straight from the CDN with Media3's `DefaultPreloadManager`. That loads data only, with no hardware decoder. It runs only while the app is in the foreground, so it is "only while a TV is on" by construction, and it stops when the app goes to the background or the screensaver starts. The TV reports warm channels and bandwidth in its heartbeat, so the dashboard status table still shows them. The plugin keeps the N limit and the on/off settings.
2. **"Skip Jellyfin's re-probe" (10a) mostly exists already.** `LiveStreamHelper` caches probe results in `{cache}/mediainfo/{md5(openToken)}.json` for 30 days, so only the first start of a channel pays the 3 s wait plus ffprobe. The supported hook (`IMediaSourceProvider`) would add a second, duplicate source to every channel. Writing into Jellyfin's cache folder is not a supported API. **I recommend neither.** The plugin's cached stream info (final URL, headers, codecs) is used where it pays off: the app's direct-play decision.
3. **Direct play (10b) is the main speed fix.** Jellyfin 12.x forces `SupportsDirectPlay=false` for `.m3u8` channels, so every start goes through ffmpeg remux plus segment waits. The app plays the CDN URL itself and falls back to the normal Jellyfin path on any error within 8 s.
4. **Per-channel `#EXTVLCOPT` headers** are dropped by Jellyfin's M3U parser, which only uses the tuner-wide User-Agent. The plugin reads them, so with the plugin those channels can also play directly. Without the plugin, those channels always use the Jellyfin path.
5. **Theme coverage.** Compose screens (top bar, new rows, cards, overlays, settings) follow the web theme at runtime. Some upstream Leanback/XML screens (the guide grid, old browse grids) use XML theme attributes that cannot be changed at runtime. They get a new static "HomeMedia" XML theme that matches the current web theme, plus runtime background and accent where it is easy. A web theme change shows fully on Compose screens and partly on those legacy screens.
6. **Dashboard "drag to order"** becomes ▲/▼ buttons. Jellyfin's dashboard controls have no drag and drop, and the brief asks for normal controls.
7. **CSS `@import`s for fonts** (fonts.googleapis.com) are skipped, because Inter is bundled. Only theme CSS imports are followed.
8. **The countries JSON at `http://your-server:8080/assets/jellyfin-countries.json` returns 404 today** (port 8080 is Homer). The fallback chain still works: plugin, then that URL (cached), then the built-in table.
9. **Timing measurement** is the first build step (you chose this), with an API key you create. The design numbers below come from the code plus the CDN timings I measured.

---

## 1. Why channels take 20–30 s (code analysis + CDN timing)
The CDN side, measured from your LAN against public NZ channels like the ones in your M3U: master playlist 0.1–0.7 s, variant playlist 0.1–0.8 s, first segment 0.2–1.5 s. **The CDN accounts for about 1–3 s.**

The server side, per Jellyfin 12.4 code, for an `.m3u8` channel:

| Step | Cost | Where |
|---|---|---|
| PlaybackInfo + `OpenLiveStream`, serialized by one global lock | ~0.1 s, more if another open is running | MediaSourceManager `_liveStreamLocker` |
| First start / after 30 days: fixed delay + ffprobe (fetches the HLS) | 3 s + 2–5 s | LiveStreamHelper.AddMediaInfoWithProbe |
| BufferMs delay before ffmpeg | 1.5 s | TranscodeManager.AcquireResources |
| ffmpeg opens the origin HLS again (`-analyzeduration` 3 s) | 2–4 s | EncodingHelper |
| Wait for the playlist plus minimum segments (3 s segments, produced in real time; `-re` adds more) | 6–12 s | DynamicHlsController / HlsHelpers |
| ExoPlayer fetches the Jellyfin HLS and buffers | 1–3 s | app |

**Estimate: ~15–30 s on a first start, ~10–20 s for a recently probed channel.** Direct play removes every server row except PlaybackInfo, giving about 2–5 s. Warm preload also removes the CDN fetch, giving about 0.5–2 s. Real before/after numbers get measured in step B0.

Server settings that may help (documented, never changed by the plugin): tuner "Read at native frame rate" off, "Allow fMP4 transcoding container" on, and the `JELLYFIN_FFmpeg__analyzeduration`/`probesize` environment variables.

---

## 2. Repository and rebase strategy
- `main` = upstream tag + our commits. Upstream is merged by tag (no rebasing of published history). The `upstream` remote points to jellyfin/jellyfin-androidtv.
- New app code lives in **`app/src/main/java/org/homemedia/tv/**`**: `theme/`, `toolbar/`, `livetv/`, `faststart/`, `home/`, `update/`, `plugin/` (API client), `settings/`.
- Upstream edits are limited to small hooks, mostly one or two lines that call into `org.homemedia.tv`. Each is listed in `CUSTOMIZATIONS.md`.
- Version: `versionName = <upstream>-homemedia.N`. `versionCode = upstreamCode*1000 + N`, using upstream's own `getVersionCode`, so 0.20.1 → 200199000+N. It always goes up when upstream bumps, as long as N < 1000.

### Upstream files touched (planned)
| File | Why |
|---|---|
| `app/build.gradle.kts`, `buildSrc/.../VersionUtils.kt` | applicationId `org.homemedia.tv`, version scheme, signing from env, Inter font, ACRA removed |
| `AndroidManifest.xml` | banner/icon/label, REQUEST_INSTALL_PACKAGES, FileProvider for the APK |
| `res/values/strings.xml` (`app_name_release`), `res/drawable/app_logo.xml`, `app_banner*`, `app_icon*`, `mipmap-*` | branding (replaced files) |
| `JellyfinApplication.kt` | remove `TelemetryService.init` (no analytics), register the HomeMedia Koin module |
| `di/AppModule.kt` (or a new module list entry) | Koin bindings for `org.homemedia.tv` |
| `ui/base/JellyfinTheme.kt` / `MainActivity.kt` / `StartupActivity.kt` | pass the runtime `ColorScheme`/shapes/typography from `HomeMediaThemeProvider` |
| `preference/constant/AppTheme.kt`, `util/ActivityThemeExtensions.kt`, new `res/values/theme_homemedia.xml` | add `HOMEMEDIA` theme (default); upstream themes stay selectable |
| `ui/home/HomeFragment.kt` | swap `MainToolbar` for `HomeMediaTopBar`; add slideshow above the rows |
| `ui/home/HomeRowsFragment.kt` | append HomeMedia rows (recent, favourite channels, country rows) by layout config |
| `ui/browsing/BrowseViewFragment.java` (LIVETV case) | pill buttons row + recent/favourite/country rows after the built-in rows |
| `ui/playback/PlaybackController.java` (`playInternal` live branch, `onError`) | direct-play seam + fallback |
| `ui/playback/VideoManager.java` | `setMediaStreamInfo` overload with headers / preloaded MediaSource |
| `ui/playback/overlay/CustomPlaybackOverlayFragment.java` (`keyListener`) | delegate digits/CH±/OK/recall to `LiveTvKeyHandler` first |
| `ui/startup/fragment/ServerAddFragment.kt` | prefill `http://your-server:8096` (editable) |
| `ui/settings/screen/SettingsMainScreen.kt`, `about/SettingsAboutScreen.kt` | "Home Media TV" settings entry, update check, "based on Jellyfin for Android TV" credit; `ic_jellyfin` only in About |
| `ui/screensaver/InAppScreensaver.kt` / `integration/dream/DreamViewModel.kt` | HomeMedia screensaver content (clock + date in Pacific/Auckland, backdrops or gradient) |
| `ui/shared/toolbar/Toolbar.kt` `Logo()` | HomeMedia wordmark |
| `.github/workflows/*` | replace publish (no repo.jellyfin.org upload), add release, plugin, upstream-sync, dependabot |

---

## 3. Feature design (app)

**3.1 Branding.** As above. New 320×180 banner and icon with "Home Media Server". No Jellyfin logo outside About. The About screen shows "Unofficial, not affiliated with the Jellyfin project." and "Based on Jellyfin for Android TV" with the GPL notice and a source link (C7). The LeanbackChannelWorker stays (it uses our app ID).

**3.2 Web theme bridge (`org.homemedia.tv.theme`).**
- `CssFetcher`. If the plugin is present, `GET /HomeMediaTv/Theme`. Otherwise `GET /Branding/Css` (no auth), then follow `@import url(...)` one level deep (skipping font hosts). Fetched at most hourly, the last good result is cached to disk, then the built-in defaults are used.
- `CssParser`. A tolerant tokenizer: comments, `@import`, `@media` (skipped), `@keyframes` (skipped), rules and declarations. It never throws: on bad input it returns a partial result.
- `TokenResolver`. Cascade order is import first, then the custom CSS. It resolves `var()` with fallbacks and cycle protection. It parses colour (`#rgb`, `#rrggbb`, `rgb()`/`rgba()`, `white`/`black`), length (px/em/rem, 1em=16px→dp), and gradients (linear and radial; drawn statically).
- `mapping-spec.json` (shared at `/spec/theme-mapping.json`, copied into app assets and the plugin's embedded resources by the build). It lists, per token, the variables and/or `selector → property` to read, in priority order. For example `cardRadius: [rule(".cardBox","border-radius"), var("--jt-card-radius")]`, which gives 14px from your `--gr`. `playButtonBg: rule(".btnPlay.detailButton","background")`. `progress: rule(".itemProgressBarForeground","background")`. `logo: var("--jt-logo")` as a data-URI SVG rendered with AndroidSVG, or a URL loaded with Coil. `--jt-footer`/`--jt-mascot-*` are ignored. The focus ring and glow come from the card hover rule.
- `HomeMediaThemeProvider` exposes a `StateFlow<HomeMediaTokens>`. Those feed the Compose `ColorScheme`/shapes/typography, Inter (bundled, OFL) with system fallback, and a few View-side helpers (window background gradient drawable, focus ring drawable). No blur, no animation of gradients.
- Static XML `Theme.HomeMedia` (C5) mirrors the current tokens. The Live TV Guide gets its own pass on `LiveTvGuideFragment`, `ProgramGridCell`, `GuideChannelHeader` and `LiveProgramDetailPopup`: cell fill and border, a focused cell in solid white with black text, channel header style, the now-line in the accent colour, and a 14dp corner radius where the view allows it. That is done via theme attrs and drawables, so the Java edits stay minimal. Before/after screenshots of the guide are included.
- THEME.md has a table of every screen: "live web theme" (Compose: top bar, pills, HomeMedia rows and cards, mini guide, starting screen, slideshow, screensaver, HomeMedia settings) or "static HomeMedia theme" (Leanback/XML: guide grid, upstream browse grids, details, player overlay, upstream settings).
- Fixture: today's `/Branding/Css` plus the Nebula CSS committed under `spec/fixtures/`, used by both the app and plugin tests.

**3.3 Top bar and pills (`org.homemedia.tv.toolbar`).**
- `HomeMediaTopBar` (Compose): wordmark | pill tabs "Favorites", "Live TV", then one pill per user view from `userViewsApi.getUserViews` in server order with the same names | search, avatar.
- Pills: translucent fill, 1dp light border. Focused pill is solid accent with black text. The current section keeps a highlighted fill.
- `PillRow` is reused for the Live TV buttons (Programs/Guide/Channels/Recordings/Schedule/Series, icon above label, routed to the existing upstream destinations) and the library tab pills. Focus: left/right moves along pills, down goes into content, back goes to the top bar (via the existing HomeFragment focus-exit pattern).
- "Favorites" and library tabs open the upstream browse screens with the chosen tab.

**3.4 Channel data and country rows (`org.homemedia.tv.livetv`).**
- `ChannelRepository`: one `getLiveTvChannels(addCurrentProgram=true)` call, cached in memory for 2 min and refreshed on resume.
- `CountryResolver`: plugin `/HomeMediaTv/Countries`, then the configurable JSON URL (cached), then the built-in table (`floor(n/100)`: 0→NZ, 1–49→India, 50+→World).
- `ChannelGrouper`: groups by country, applies the order and visibility from layout, sorts by number, caps each row at 80.
- `ChannelCard` (Compose inside a Leanback row via the existing `CardPresenter`-style Compose presenter): 16:9, logo or name, number badge, now-playing title + channel name, progress bar. Click plays now. Long-press opens a menu with Add/Remove favourite (`ItemMutationRepository.setFavorite`) and Guide.
- Row header shows flag, name and count.

**3.5 Faster navigation.**
- `RecentChannelsStore`: 30 entries, newest first, de-duplicated, saved in DataStore. Synced via `POST/GET /HomeMediaTv/Recent` when the plugin is present. The row shows 10 plus "See all".
- Favourite channels row: `isFavorite=true`.
- `NumberEntryController`: takes digits, shows the number box, jumps after the debounce (default 1.5 s), and finds the exact match or the nearest higher number. Hooked into the player key listener and the Live TV screen.
- `LiveTvKeyHandler`: CH±/D-pad up/down step to the next/previous number. LAST_CHANNEL key or long-press Back toggles to the previous channel (upstream `TvManager.getPrevLiveTvChannel`). OK/down opens `MiniGuideOverlay` (Compose: channel, now/next, horizontal strip of nearby channels). This replaces upstream's quick channel changer when Live TV is playing. **Note:** upstream uses D-pad down for the quick channel changer and up/down for overlay navigation. In this design, up/down while the overlay is hidden changes channel, down while overlay is open navigates, and OK opens the mini guide.
- "Open straight into" setting (Home / Live TV / Last channel). The server default comes from the plugin layout and is applied in the startup route.

**3.6 Fast start (`org.homemedia.tv.faststart`).**
- `FastStartRepository`: the persisted per-channel `{url, headers, container, vcodec, acodec, w, h, bitrate, checkedAt}` from the plugin (`/HomeMediaTv/FastStart/{id}`). Without the plugin it uses `PlaybackInfo` with `autoOpenLiveStream=false`, reading `MediaSource.Path` + `RequiredHttpHeaders`. **Unsure:** whether 12.4 returns `Path` to non-admin users. This gets checked in B0. If it doesn't, no-plugin mode goes without direct play.
- `DirectPlayDecider` (pure, tested): direct play if enabled, the URL is http(s) HLS or TS, the codecs are H.264/HEVC + AAC/AC3/E-AC3, and the channel has no recent failure.
- Seam: `PlaybackController.playInternal` live branch calls `HomeMediaLiveStart.tryDirect(item)`. If it says yes, it builds a synthetic `StreamInfo` and the `VideoManager` overload with an `HlsMediaSource` and a headers `DataSource`. An 8 s watchdog plus `onError` mark the attempt failed and call the unchanged upstream `getVideoStreamInfo` path. Reporting: `reportStart`/`reportStopped` with `playMethod=DirectPlay` and no `liveStreamId`, so sessions and recent channels stay correct.
- `HeaderScopedDataSource` (C4): wraps the OkHttp data source. It keeps an allow-set per channel session, starting with the stream URL's host and extended with each redirect target's host from OkHttp's redirect chain. Headers are added only when `request.url.host` is in that set. Unit-tested with redirects, other channels' hosts, the Jellyfin host and logo hosts.
- `WarmManager` (C1):
  - Uses `DefaultPreloadManager`. Candidates are the top N from Recent, then Favourites to fill. Only direct-playable channels are warmed. Foreground only.
  - The preload target is a `LoadControl`/`TargetPreloadStatusControl` capped at about 10 s of media or 20 MB per channel.
  - `IdleGate` stops all warming after 10 min without a key event (from `InteractionTrackerViewModel.notifyInteraction`), and on `onStop` or screensaver.
  - Live-edge rule: a warm source is used only if its playlist was refreshed in the last ~2 target durations. Playback is prepared with `C.TIME_UNSET`, which is the default live position for HLS, and never seeks into old preloaded segments. If the playlist is stale, the warm source is released and a fresh one is prepared; the connection reuse and resolved URL still save time.
  - Warm list and bytes/s go in the heartbeat.
- Focus prefetch: a card focused ≥1 s gets fast-start info and a playlist + first segment preload, under the same caps and live-edge rule. It is cancelled when focus moves. The previous channel's source stays warm for 60 s, so "last channel" is instant.
- Tailscale (C3): direct play uses the CDN URL, so it works on any network. The plugin endpoints are reached through the configured server address. The 8 s fallback covers a CDN that is unreachable from where the TV is.
- `StartingChannelOverlay`: logo, name, spinner, elapsed seconds. Shown on every live start. Back or channel keys still work during it.

**3.7 Slideshow.** Shown at the top of Home when `getItems(Movie,Series, random, limit 10, has backdrop)` is non-empty. Otherwise it is not added at all. Advances every 8 s, pauses while focused. Play/More info use the upstream `ItemLauncher`. Setting toggle.

**3.8 Screensaver.** Reuse upstream `InAppScreensaver` + `InteractionTrackerViewModel` (idle timer, playback lock already handled). Add `HomeMediaDreamContent`: large clock + date in Pacific/Auckland, library backdrops if any, otherwise the static theme gradient. The timeout comes from the existing pref, defaulted from the plugin layout.

**3.9 Updates.** `UpdateChecker`: plugin `/HomeMediaTv/Version`, otherwise GitHub `releases/latest` for this repo. Runs at most daily, plus manually. A semver compare that understands `-homemedia.N`. Shows a banner. Downloads the APK via `DownloadManager` to app storage, then a `FileProvider` + `ACTION_VIEW` installer, after a screen explaining the "install unknown apps" permission.

**3.10 Plugin client.** `PluginDetector`: `GET /HomeMediaTv/Version`, where 404 means absent, re-checked on start. `LayoutRepository` fetches `/HomeMediaTv/Layout` on start and every 30 min. Per-TV overrides apply only where the admin allows them. Heartbeat `POST /HomeMediaTv/Heartbeat` every 60 s while in the foreground.

**Network calls the app makes (complete list):** Jellyfin server API; `/Branding/Css` + its theme `@import`s; the countries JSON URL; GitHub Releases API + APK download (only without the plugin / for the download); channel stream URLs (direct play/preload). No analytics: ACRA is removed.

---

## 4. Companion plugin (`/server-plugin`, `Jellyfin.Plugin.HomeMediaTv`)
- net10.0, `Jellyfin.Controller`/`Jellyfin.Model` 12.4.0 (`ExcludeAssets=runtime`), targetAbi `12.4.0.0` (to verify against a real install in B6). No dependency on other plugins.
- `M3uSourceReader` reads the tuner `Url` from `GetConfiguration<LiveTvOptions>("livetv").TunerHosts` (file path or URL; read-only). It parses `#EXTINF` (group-title, tvg-id, tvg-chno, name, url) and `#EXTVLCOPT:http-user-agent/http-referrer`. Matches to Jellyfin channels by the same id rule as `M3uParser` (`channel-id_tvg-id`, else prefix + MD5(url)), with number+name as a backup match.
- `CountryRules`: "NZ" → New Zealand, "World - X" → X, otherwise India; admin overrides; flags table.
- Refreshed on `ITaskManager.TaskCompleted` for the Refresh Guide task, and daily via its own `IScheduledTask`.
- `ThemeResolver`: the same mapping spec + fixture tests as the app, C# port of the parser.
- `RecentStore`: per user, 30 entries, fed by `POST /Recent` and `ISessionManager.PlaybackStart` for TvChannel items.
- `FastStartCache` for the union of users' recent channels (default 30): follow redirects to the final URL, fetch master/variant playlists, read `CODECS`/`RESOLUTION`/`BANDWIDTH` from the playlist, and use ffprobe (`IMediaEncoder`) only when CODECS is missing. Re-checked every 30 min while a TV is active and on a reported failure. Drops entries after 7 days. Stored as JSON in the plugin data folder.
- `HeartbeatTracker`: active TVs, warm channels, reported bandwidth. Background re-checks pause 2 min after the last heartbeat, so nothing runs overnight.
- API (`[Authorize]` read, `Policies.RequiresElevation` write): `GET Countries, Theme, Layout, Version, Recent, FastStart/{id}`; `POST Recent, Heartbeat, FastStart/{id}/failed`; admin `POST Layout, FastStart/clear`.
- Config page "TV app" (`IHasWebPages`, standard `emby-*` controls): start screen, home rows (tick + ▲/▼), country rows (order/show/rename/flag/max), Live TV options, fast-start settings + status table + Clear cache, screensaver, theme (follow web / manual + swatch), allow per-TV overrides.
- Outbound calls: theme `@import` CSS, GitHub Releases API (cached 6 h), stream URLs. Never writes Jellyfin config.
- Distribution: a workflow builds the zip on tag, computes md5, and updates `manifest.json` on GitHub Pages. README gives the repo URL `https://codemastervy.github.io/jellyfin-custom-tv/manifest.json`.

---

## 5. Build order (small commits, tests first for logic)
- **B0 Measure:** you create an API key. A script times PlaybackInfo, open, first `main.m3u8` segment and ExoPlayer first frame for 5 channels (first start, repeat start) and closes each stream. It also checks whether `Path` is visible to a normal user. Results go into FASTSTART.md.
- **B1 Fork:** create the repo, branding, app ID, version scheme, ACRA removed, CI (build/test/lint, signed release on tag, dependabot, SHA-pinned actions, least-privilege), CLAUDE.md, CUSTOMIZATIONS.md.
- **B2 Theme bridge:** spec, parser, resolver, mapper with tests on the fixture and malformed CSS, theme provider, Inter, XML HomeMedia theme.
- **B3 Top bar + pills + Live TV pill row.**
- **B4 Channel repo, countries, grouping, cards, rows on Live TV and Home, favourites menu.**
- **B5 Recent store, number entry, CH±/recall, mini guide, start-into setting.**
- **B6 Plugin:** skeleton, M3U reader, countries, theme, layout, recent, version, config page, manifest workflow.
- **B7 Fast start:** plugin cache + app direct play + fallback + starting screen + warm/prefetch + heartbeat. Re-measure.
- **B8 Slideshow, screensaver, updater.**
- **B9 Weekly upstream-sync workflow, docs (README, UPDATING, THEME, FASTSTART), screenshots, final summary.**

## 6. Test plan
- **App unit (kotest + mockk, upstream style):** HeaderScopedDataSource (headers only to the stream host + redirects), WarmManager (candidates Recent then Favourites, N cap, idle stop after 10 min, live-edge/stale rule, per-channel size cap), CssParser/TokenResolver/mapper (real fixture, malformed, var cycles, unknown units), CountryResolver chain + JSON parser, ChannelGrouper sort/cap/order, RecentChannelsStore (limit 30, ordering, persistence), NumberEntryController (debounce, nearest match), slideshow hidden when empty, version compare (`0.20.1-homemedia.3` < `0.20.2-homemedia.1`), DirectPlayDecider + fallback state machine, prefetch cancel on focus change, plugin present/absent paths with a fake API.
- **Plugin (xUnit):** M3U + EXTVLCOPT parser and country rules (your trimmed tv.m3u sample, still needed from you), theme resolver on the same fixture, layout serialization, recent per user, fast-start expiry/refresh, warm limits/heartbeat timeout.
- **Instrumented (new `androidTest`, API 34 TV emulator, MockWebServer fake Jellyfin + a local test HLS stream):** home/top bar/Live TV/country row render and take D-pad focus; number entry jumps; a recent channel starts via direct play.
- **Tailscale check:** direct play + fallback with the TV (or emulator) pointed at the Tailscale server address and the LAN IP unreachable.
- **Manual on the TCL:** install next to the official app, sign in, compare against the web client, before/after start times (recent / warm / never watched; targets warm < 3 s, recent with direct play < 6 s), and check that nothing streams once the app is closed (router/heartbeat status).
- **Screenshots:** emulator screenshots (home, Live TV, focused country row, details, mini guide, starting screen, screensaver) next to web client screenshots taken via Chrome, plus the plugin dashboard page.

## 7. Things I'm unsure about
- Whether `MediaSource.Path` is returned to normal users (affects direct play without the plugin).
- That targetAbi `12.4.0.0` is accepted (the template is stale at 10.11).
- How much the TCL's Media3 preload costs in memory with 5 warm channels. Max 5 is allowed, but the default stays 2.
- Mapping legacy Leanback screens to the theme is approximate (see 0.5).
- Scope: this is a multi-week build. I'll stop after each B-step that changes something you can see, so you can check it.

## Needed from you
- An API key for B0 (Dashboard > API Keys).
- A trimmed tv.m3u sample (about 20 lines with group-title and some #EXTVLCOPT) for the plugin parser fixture.
- To create the keystore + secrets when we reach B1 (exact steps will be in the README).

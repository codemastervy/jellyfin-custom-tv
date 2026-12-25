# Changes to upstream files

Home Media TV is jellyfin-androidtv **v0.20.2** plus our own code. Almost all of it lives in places upstream never
touches:

- `app/src/main/java/org/homemedia/tv/**` and `app/src/test/kotlin/org/homemedia/**`: the app features
- `app/src/androidTest/**`: on-device tests
- `server-plugin/**`: the Home Media TV Companion plugin
- `spec/**`: the theme mapping shared by the app and the plugin, plus test fixtures
- `tools/**`, `docs/**`, and the `.md` files at the root

This file lists **every upstream file we changed**, with the reason. When an upstream merge conflicts,
look the file up here (see UPDATING.md). Most hooks are a single line that calls into `org.homemedia.tv`, and
they do nothing unless the HomeMedia theme is active (`HomeMediaTheme.active != null`), so the upstream themes
behave exactly as before.

Command to check this list is complete:
`git diff --name-status v0.20.2..HEAD -- . ':!app/src/main/java/org/homemedia' ':!app/src/test/kotlin/org/homemedia' ':!app/src/androidTest' ':!server-plugin' ':!spec' ':!tools' ':!docs'`

## Build and project

| File | Change | Why |
|---|---|---|
| `app/build.gradle.kts` | App ID, APK name, `SELF_UPDATE` and extra `res` folder from the branding folder (`branding/public` or `-Pbranding.dir`); `getHomeMediaVersionCode`; APK name `homemedia-tv-v…`; resValues use the applicationId; spec folder as assets and as a test system property; instrumented test runner and deps | Installs next to the official app; the version scheme `<upstream>-homemedia.N`; the shared theme spec; device tests |
| `buildSrc/src/main/kotlin/HomeMediaVersion.kt` (new) | `versionCode = upstreamCode × 1000 + N` | Version codes always go up across upstream releases |
| `gradle/libs.versions.toml` | `androidx.test` runner and ext-junit | Device tests |
| `.gitignore` | `__pycache__/` | Python release scripts |
| `README.md` | Rewritten for Home Media TV (unofficial notice first, upstream credit kept) | Condition C7; install and release steps |
| `CLAUDE.md` (new) | Project rules | |
| `third_party/inter/OFL.txt` (new) | Inter font licence | The web theme's font is bundled |

## App start, DI, settings

| File | Change | Why |
|---|---|---|
| `JellyfinApplication.kt` | `TelemetryService.init` commented out; `HomeMediaRuntime.onCreate(this)` | No crash reporting/analytics; starts HomeMedia background work (plugin sync, keep-warm, update check) |
| `di/KoinInitializer.kt` | adds `homemediaModule` | Koin bindings for `org.homemedia.tv` |
| `preference/UserPreferences.kt` | default `appTheme = AppTheme.HOMEMEDIA` | The web-theme look is the default (upstream themes stay selectable) |
| `preference/constant/AppTheme.kt` | new `HOMEMEDIA` entry | Theme that follows the server's web theme |
| `util/ActivityThemeExtensions.kt` | `HOMEMEDIA -> R.style.Theme_HomeMedia` | The static XML theme for Leanback screens |
| `ui/settings/routes.kt` | `Routes.HOMEMEDIA` → `HomeMediaSettingsScreen` | Home Media TV settings page |
| `ui/settings/screen/SettingsMainScreen.kt` | The "crash reporting" entry becomes "Home Media TV" | Crash reporting is disabled; the slot opens our settings |
| `ui/settings/screen/about/SettingsAboutScreen.kt` | Unofficial notice + "Based on Jellyfin for Android TV" credit; version text | Condition C7; GPL credit; the only place the Jellyfin logo is shown |
| `ui/settings/screen/authentication/SettingsAuthenticationScreen.kt` | `ic_jellyfin` icon → `ic_info` | No Jellyfin logo outside About |
| `ui/startup/StartupActivity.kt` | With no requested destination, uses `StartRoute.destination(api)` | "Open straight into" Home / Live TV / Last channel |
| `ui/startup/fragment/ServerAddFragment.kt` | Prefills `brand_default_server` from the branding folder when it is not empty (editable) | A private build can prefill its home server |
| `ui/startup/fragment/SelectServerFragment.kt` | Version text "Home Media TV …" | Branding |
| `AndroidManifest.xml` | `REQUEST_INSTALL_PACKAGES`; FileProvider `${applicationId}.updates` | In-app updates |

## Look (theme bridge)

| File | Change | Why |
|---|---|---|
| `ui/base/colorScheme.kt`, `ui/base/shapes.kt`, `ui/base/typography.kt` | Default `CompositionLocal` value comes from `HomeMediaTheme.*Or(upstream default)` | Compose screens follow the web theme at runtime |
| `ui/background/AppBackground.kt` | Web-theme page gradient; no blur while that theme is active | Web look; no blur on slow TVs |
| `ui/shared/toolbar/MainToolbar.kt` | Returns `HomeMediaTopBar` while the HomeMedia theme is active | Web-style top bar with pills |
| `ui/livetv/LiveTvGuideFragment.java` | `GuideStyler.styleGuide(root)` | Condition C5: guide grid styling |
| `ui/ProgramGridCell.java`, `ui/GuideChannelHeader.java` | `GuideStyler` on bind and on focus change | Condition C5: glass cells, white focused cell, accent "now" outline |
| `integration/dream/composable/DreamView.kt` | Theme fallback content and NZ clock/date header | Screensaver |
| `res/values/strings.xml` | `app_name_release`, `app_name_debug`, `welcome_title` removed | They come from the branding folder (`branding/*/res/values/branding.xml`) |
| `res/drawable/app_logo.xml`, `app_banner_*`, `app_icon_*`, `res/mipmap-*/app_banner.png`, `app_icon.png` | Moved to `branding/public/res` (generated by `tools/branding/make_branding.py`) | Each branding folder brings its own |
| `res/drawable-v24/app_logo.xml` | Deleted | It overrode the new logo on API 24+ |
| `res/values/theme_homemedia.xml`, `strings_homemedia.xml`, `ids_homemedia.xml`, `res/drawable/homemedia_page_background.xml`, `res/font/inter_*.ttf`, `res/xml/homemedia_update_paths.xml` (new) | Our resources in upstream folders | Android only reads resources from `res/` |

## Live TV, Home, playback

| File | Change | Why |
|---|---|---|
| `ui/home/HomeFragment.kt` | `FeaturedSlideshow()` under the top bar, shown while the first row (or the slideshow) has focus | Featured slideshow; the rows get the full screen further down |
| `ui/home/HomeFragmentViewsRow.kt` | "My media" uses `LibraryTiles.presenterOrNull()` (with the item position) while the HomeMedia theme is active | Library tiles take the web theme's My Media gradients and icons |
| `ui/home/HomeFragmentLiveTVRow.kt` | Uses `HomeLiveTvButtons.adapterOrNull()` while the HomeMedia theme is active | Home's Live TV row shows the web's pills (Programs, Guide, Channels, Recordings, Manage when the recordings manager is on, Schedule, Series) |
| `ui/presentation/CardPresenter.kt` | Card content wrapped in a `Box` with `CardLabels(item.baseItem)` top-right | Poster labels (NEW, 4K, DV, HDR, Atmos) |
| `ui/navigation/Destinations.kt` | `itemDetails` asks `DetailStyles.destinationOrNull` first (Spotlight / Quick Look), upstream details otherwise | Detail screen styles |
| `ui/home/HomeRowsFragment.kt` | (see also Kids Mode below) `SetupWizard.maybeShow()`, `HomeRowStyles.install(…)` (per-row card styles), `SeasonalHomeRow.attach(…)` and `ChartHomeRows.attach(…)` (chart rows) after the upstream rows; `ChartHomeRows.onItemClicked` in the click listeners (cards of titles not in the library); attaches recent/favourite channel rows (top) and country rows (bottom); `onViewCreated` → `HomeMediaHomeRows.setUp(grid)` (room for the first row title, selected-row tracking); when the channel rows arrive, a selection they pushed down goes back to the top row; `HomeLiveTvButtons.onClick` handles the Programs and Channels pills first | Faster channel access from Home |
| `ui/search/SearchFragment.kt` | After each result update: `SmartSearchRow.show(…)` adds a "Smart results" row on top | Smart Search (Phase 2) |
| `ui/browsing/BrowseViewFragment.java` | Live TV screen: pill buttons row and our channel rows; first row selected when they arrive | Live TV screen layout from the brief |
| `ui/playback/CustomPlaybackOverlayFragment.java` | `LiveTvPlayerHelper` gets keys first: digits, CH±, recall, OK = mini guide, starting screen | Faster navigation while watching |
| `ui/playback/PlaybackController.java` | Live TV branch: `HomeMediaLiveStart.start(…)` with the unchanged upstream start as the fallback `Runnable`; player errors during a direct start fall back instead of retrying; `stop()` tells `HomeMediaLiveStart` | Direct play with fallback after the dashboard time, default 8 s (condition C3) |
| `ui/playback/VideoManager.java` | `setMediaStreamInfo`: a `DirectStreamInfo` goes straight to `setMediaSource` + `prepare` | Plays the channel's own stream with scoped headers |
| `ui/itemdetail/FullDetailsFragment.java` | After Play: `DvdMenuDetails.addButton(…)` (hidden "Disc menu" button, shown when the DVD Menus plugin has a menu for the movie; Play opens it when that is the user's server setting) | DVD menus (feature/dvd-menus) |
| `ui/playback/VideoQueueManager.kt` | Disc stream fields (`setDiscStreams`, reset with every new queue) | The audio/subtitle tracks a disc menu chose |
| `ui/playback/PlaybackController.java` | Disc audio/subtitle indexes win in `buildExoPlayerOptions`, `startItem` and `setDefaultAudioIndex`; `refreshCurrentPosition` and `stop()` tell `DvdMenuPlayback` the position | Disc menu tracks; the server's libdvdnav follows the real movie position |
| `ui/playback/CustomPlaybackOverlayFragment.java` | `DvdMenuPlayback.hookKey` gets keys first (Menu/Guide/long-press Back → disc menu, only while a disc title plays); `onResume`/`onPause` attach the player's close action | Back to the disc menu from the movie; the disc can end a title by itself |
| `ui/playback/segment/MediaSegmentAction.kt` | New `SKIP_AFTER_COUNTDOWN` action ("Skip after 3 seconds") | Segment skipping extras (Phase 3) |
| `ui/playback/segment/MediaSegmentRepository.kt` | The dashboard's segment defaults apply until this TV changes its skip settings; `HomeMediaSegments.effective(…)` turns the countdown into "Ask to skip" when the extras are off; the countdown keeps the 3 s minimum | Admin defaults for skipping |
| `ui/playback/PlaybackControllerHelper.kt` | `SKIP_AFTER_COUNTDOWN` shows the skip button with a countdown; credits offer "Next episode" when there is one | Segment skipping extras |
| `ui/playback/CustomPlaybackOverlayFragmentHelper.kt` | `askToSkip(…)` passes the countdown and "Next episode" flags to the skip overlay | Segment skipping extras |
| `ui/playback/overlay/SkipOverlayView.kt` | Countdown that skips by itself (Back cancels); draws `HomeMediaSkipButton` in the chosen style when the extras are on, upstream's button otherwise | Skip button styles |
| `ui/playback/CustomPlaybackOverlayFragment.java` | OK on the skip button and the end of the countdown call `homemediaSkipNow()` (seek, or play the next episode); `onDestroyView` clears the second subtitle | Segment skipping extras, two subtitle tracks |
| `ui/playback/overlay/action/ClosedCaptionsAction.kt` | "Second subtitle…" at the end of the subtitle menu when it's on; it opens `HomeMediaDualSubs.showMenu(…)` | Two subtitle tracks (Phase 3) |
| `util/sdk/SdkPlaybackHelper.kt` | When Cinema Mode is on, `HomeMediaCinema.intros(…)` replaces the server's intros | Cinema Mode |
| `ui/playback/PlaybackLauncher.kt` | When Cinema Mode has pre-rolls, `CinemaPrerollFragment` plays them first, then opens the player | Cinema Mode |
| `ui/startup/StartupActivity.kt` | `openNextActivity` asks `ProfilePin.gate(…)` first; when it's cancelled the session ends and the user picker shows | Profile PINs (Phase 4) |
| `ui/home/HomeRowsFragment.kt` | In Kids Mode the upstream sections are skipped and `KidsHome.attach(…)` adds the Kids Mode rows instead | Kids Mode (Phase 4) |
| `integration/MediaContentProvider.kt` | In Kids Mode the TV's own search gets no titles from the app | Kids Mode |
| `ui/playback/PlaybackLauncher.kt` | In Kids Mode, `KidsMode.intercept(…)` checks the age limit with the server before a video plays | Kids Mode (Phase 4) |
| `ui/presentation/MyDetailsOverviewRowPresenter.kt` | After the info row is filled, `ClassicRatings.attach(…)` adds the ratings line | Ratings on the Classic details screen |
| `ui/livetv/LiveTvGuideFragment.java` | After inflating, `Oled.guide(…)` turns the guide's panels black when OLED black is on | OLED black on the guide |
| `ui/playback/PlaybackController.java` | `onPrepared` (Live TV) attaches `LiveTvExtras` to the player with a restart action; `stop()` detaches it | Pause/rewind and stall recovery for live channels (both off by default) |

## CI

| File | Change | Why |
|---|---|---|
| `.github/workflows/app-build.yaml`, `app-lint.yaml`, `app-test.yaml`, `gradlew-validate.yaml` | Branch `master` → `main` | Our default branch |
| `.github/workflows/app-publish.yaml` | Deleted | It uploads to repo.jellyfin.org; replaced by `homemedia-release.yaml` |
| `.github/workflows/homemedia-*.yaml`, `.github/dependabot.yml` (new) | Release, plugin tests, device tests on an Android TV emulator, weekly upstream check, dependency updates | See README › Releases and UPDATING.md |
| `.github/workflows/repo-*.yaml` | Unchanged | They only run when the owner is `jellyfin` |

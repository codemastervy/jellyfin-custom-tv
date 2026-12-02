# Changes to upstream files

Bhullar TV is jellyfin-androidtv **v0.20.1** plus our own code. Almost all of it lives in places upstream never
touches:

- `app/src/main/java/org/bhullar/tv/**` and `app/src/test/kotlin/org/bhullar/**`: the app features
- `app/src/androidTest/**`: on-device tests
- `server-plugin/**`: the Bhullar TV Companion plugin
- `spec/**`: the theme mapping shared by the app and the plugin, plus test fixtures
- `tools/**`, `docs/**`, and the `.md` files at the root

This file lists **every upstream file we changed**, with the reason. When an upstream merge conflicts,
look the file up here (see UPDATING.md). Most hooks are a single line that calls into `org.bhullar.tv`, and
they do nothing unless the Bhullar theme is active (`BhullarTheme.active != null`), so the upstream themes
behave exactly as before.

Command to check this list is complete:
`git diff --name-status v0.20.1..HEAD -- . ':!app/src/main/java/org/bhullar' ':!app/src/test/kotlin/org/bhullar' ':!app/src/androidTest' ':!server-plugin' ':!spec' ':!tools' ':!docs'`

## Build and project

| File | Change | Why |
|---|---|---|
| `app/build.gradle.kts` | `applicationId = "org.bhullar.tv"`; `getBhullarVersionCode`; APK name `bhullar-tv-v…`; resValues use the applicationId; spec folder as assets and as a test system property; instrumented test runner and deps | Installs next to the official app; the version scheme `<upstream>-bhullar.N`; the shared theme spec; device tests |
| `buildSrc/src/main/kotlin/BhullarVersion.kt` (new) | `versionCode = upstreamCode × 1000 + N` | Version codes always go up across upstream releases |
| `gradle/libs.versions.toml` | `androidx.test` runner and ext-junit | Device tests |
| `.gitignore` | `__pycache__/` | Python release scripts |
| `README.md` | Rewritten for Bhullar TV (unofficial notice first, upstream credit kept) | Condition C7; install and release steps |
| `CLAUDE.md` (new) | Project rules | |
| `third_party/inter/OFL.txt` (new) | Inter font licence | The web theme's font is bundled |

## App start, DI, settings

| File | Change | Why |
|---|---|---|
| `JellyfinApplication.kt` | `TelemetryService.init` commented out; `BhullarRuntime.onCreate(this)` | No crash reporting/analytics; starts Bhullar background work (plugin sync, keep-warm, update check) |
| `di/KoinInitializer.kt` | adds `bhullarModule` | Koin bindings for `org.bhullar.tv` |
| `preference/UserPreferences.kt` | default `appTheme = AppTheme.BHULLAR` | The Bhullar look is the default (upstream themes stay selectable) |
| `preference/constant/AppTheme.kt` | new `BHULLAR` entry | Theme that follows the server's web theme |
| `util/ActivityThemeExtensions.kt` | `BHULLAR -> R.style.Theme_Bhullar` | The static XML theme for Leanback screens |
| `ui/settings/routes.kt` | `Routes.BHULLAR` → `BhullarSettingsScreen` | Bhullar TV settings page |
| `ui/settings/screen/SettingsMainScreen.kt` | The "crash reporting" entry becomes "Bhullar TV" | Crash reporting is disabled; the slot opens our settings |
| `ui/settings/screen/about/SettingsAboutScreen.kt` | Unofficial notice + "Based on Jellyfin for Android TV" credit; version text | Condition C7; GPL credit; the only place the Jellyfin logo is shown |
| `ui/settings/screen/authentication/SettingsAuthenticationScreen.kt` | `ic_jellyfin` icon → `ic_info` | No Jellyfin logo outside About |
| `ui/startup/StartupActivity.kt` | With no requested destination, uses `StartRoute.destination(api)` | "Open straight into" Home / Live TV / Last channel |
| `ui/startup/fragment/ServerAddFragment.kt` | Prefills `http://192.168.68.51:8096` (editable) | The family server |
| `ui/startup/fragment/SelectServerFragment.kt` | Version text "Bhullar TV …" | Branding |
| `AndroidManifest.xml` | `REQUEST_INSTALL_PACKAGES`; FileProvider `${applicationId}.updates` | In-app updates |

## Look (theme bridge)

| File | Change | Why |
|---|---|---|
| `ui/base/colorScheme.kt`, `ui/base/shapes.kt`, `ui/base/typography.kt` | Default `CompositionLocal` value comes from `BhullarTheme.*Or(upstream default)` | Compose screens follow the web theme at runtime |
| `ui/background/AppBackground.kt` | Bhullar page gradient; no blur while the Bhullar theme is active | Web look; no blur on slow TVs |
| `ui/shared/toolbar/MainToolbar.kt` | Returns `BhullarTopBar` while the Bhullar theme is active | Web-style top bar with pills |
| `ui/livetv/LiveTvGuideFragment.java` | `GuideStyler.styleGuide(root)` | Condition C5: guide grid styling |
| `ui/ProgramGridCell.java`, `ui/GuideChannelHeader.java` | `GuideStyler` on bind and on focus change | Condition C5: glass cells, white focused cell, accent "now" outline |
| `integration/dream/composable/DreamView.kt` | Bhullar fallback content and NZ clock/date header | Screensaver |
| `res/values/strings.xml` | `app_name_release`, `app_name_debug`, `welcome_title` | App name "Bhullar Family Media Server" |
| `res/drawable/app_logo.xml`, `app_banner_*`, `app_icon_*`, `res/mipmap-*/app_banner.png`, `app_icon.png` | Replaced (generated by `tools/branding/make_branding.py`) | Branding |
| `res/drawable-v24/app_logo.xml` | Deleted | It overrode the new logo on API 24+ |
| `res/values/theme_bhullar.xml`, `strings_bhullar.xml`, `ids_bhullar.xml`, `res/drawable/bhullar_page_background.xml`, `res/font/inter_*.ttf`, `res/xml/bhullar_update_paths.xml` (new) | Our resources in upstream folders | Android only reads resources from `res/` |

## Live TV, Home, playback

| File | Change | Why |
|---|---|---|
| `ui/home/HomeFragment.kt` | `FeaturedSlideshow()` under the top bar, shown while the first row (or the slideshow) has focus | Featured slideshow; the rows get the full screen further down |
| `ui/home/HomeRowsFragment.kt` | Attaches recent/favourite channel rows (top) and country rows (bottom); `onViewCreated` → `BhullarHomeRows.setUp(grid)` (room for the first row title, selected-row tracking); when the channel rows arrive, a selection they pushed down goes back to the top row | Faster channel access from Home |
| `ui/browsing/BrowseViewFragment.java` | Live TV screen: pill buttons row and our channel rows; first row selected when they arrive | Live TV screen layout from the brief |
| `ui/playback/CustomPlaybackOverlayFragment.java` | `LiveTvPlayerHelper` gets keys first: digits, CH±, recall, OK = mini guide, starting screen | Faster navigation while watching |
| `ui/playback/PlaybackController.java` | Live TV branch: `BhullarLiveStart.start(…)` with the unchanged upstream start as the fallback `Runnable`; player errors during a direct start fall back instead of retrying; `stop()` tells `BhullarLiveStart` | Direct play with fallback after the dashboard time, default 8 s (condition C3) |
| `ui/playback/VideoManager.java` | `setMediaStreamInfo`: a `DirectStreamInfo` goes straight to `setMediaSource` + `prepare` | Plays the channel's own stream with scoped headers |

## CI

| File | Change | Why |
|---|---|---|
| `.github/workflows/app-build.yaml`, `app-lint.yaml`, `app-test.yaml`, `gradlew-validate.yaml` | Branch `master` → `main` | Our default branch |
| `.github/workflows/app-publish.yaml` | Deleted | It uploads to repo.jellyfin.org; replaced by `bhullar-release.yaml` |
| `.github/workflows/bhullar-*.yaml`, `.github/dependabot.yml` (new) | Release, plugin tests, weekly upstream check, dependency updates | See README › Releases and UPDATING.md |
| `.github/workflows/repo-*.yaml` | Unchanged | They only run when the owner is `jellyfin` |

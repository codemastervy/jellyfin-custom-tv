# Home Media TV – project rules

Fork of jellyfin-androidtv (GPL-2.0) plus the "Home Media TV Companion" server plugin in /server-plugin.
Unofficial, not affiliated with the Jellyfin project.

## Rules
- The repo, releases, commits and screenshots stay free of personal details (family names, home addresses,
  private server addresses). Personal branding lives only in a private branding folder outside the repo
  (branding/README.md, tools/build-family.sh). tools/check-no-personal.sh enforces a word list kept outside
  the repo.
- Keep upstream diffs minimal. New app code goes in app/src/main/java/org/homemedia/tv/**.
  Every change to an upstream file must be listed in CUSTOMIZATIONS.md with the reason.
- Run all tests before every commit:
    ./gradlew :app:testDebugUnitTest
    ~/.dotnet/dotnet test server-plugin
- Write tests before code for parsers, mappers, caches and grouping logic.
- Small commits. Commit as the repo owner only (no co-author trailers).
- No features outside the brief. The approved design (with the agreed deviations) is docs/DESIGN.md.
- Never add network calls beyond these:
  App: the Jellyfin server API; /Branding/Css and its theme @imports; the countries JSON URL;
       the GitHub Releases API and release APK download; channel stream URLs (direct play / preload).
  Plugin: theme @import CSS; the GitHub Releases API; the M3U tuner playlist URL configured in Jellyfin
          (read-only, for countries and #EXTVLCOPT headers); channel stream URLs (fast-start checks);
          api.mdblist.com, api.themoviedb.org and image.tmdb.org (ratings, charts, images cached on disk);
          the Radarr, Sonarr and Seerr URLs set on the dashboard (allow-listed calls only; see Arr/ArrClient.cs).
- API keys (MDBList, TMDB, Radarr, Sonarr, Seerr) live only in the plugin configuration, never in the layout or the APK.
- Radarr/Sonarr adds only put a title on the list: searching stays off, and no indexer, download-client,
  command or release endpoint is ever called.
- Per-channel #EXTVLCOPT headers are only ever sent to that channel's stream host and its redirect targets.
- No analytics, tracking or ads. ACRA crash reporting stays disabled.
- No blur effects and no animated gradients (TVs are slow).
- The plugin never writes Jellyfin's own config or cache files.

## Toolchain
- JDK 21 (JAVA_HOME=~/.jdks/jdk-21*/Contents/Home), Android SDK in ~/Library/Android/sdk.
- .NET 10 SDK in ~/.dotnet (plugin targets net10.0, Jellyfin.Controller 12.4.0).

# Phase 2 report: Ratings and discovery

Released as v0.20.1-homemedia.2 (PR 13; plugin 1.2001.2.0).

## Done
- **Ratings:** MDBList (IMDb, Rotten Tomatoes critics and audience, Metacritic, Letterboxd, Trakt) and TMDB ratings,
  cached by the plugin for 7 days (30 days for titles over 2 years old). Shown as text chips on Spotlight and
  Quick Look. A nightly task ("Fill Home Media TV ratings", 3 AM) fills the cache within 80 % of the MDBList daily
  limit, so the TVs keep the rest.
- **Personal ratings:** like/dislike, 5 stars in halves, or out of 10 (Settings › Home Media TV › My ratings use).
  Stored per Jellyfin user in the plugin's data folder. "Rate" button on Spotlight and Quick Look.
- **Top rated screen** (top-bar pill): sort by IMDb, Rotten Tomatoes, TMDB or My rating, with a minimum score
  (6+, 7+, 8+) and a movies/shows filter. Uses cached ratings only, so it fills in as the cache does.
- **Chart rows on Home:** TMDB trending movies and shows (this week), popular movies (TMDB region, default NZ) and
  shows, and an IMDb Top list from MDBList. Titles you own use the normal cards; others get a dimmed
  "Not in library" card that opens a details screen with the overview and ratings.
- **Add to Radarr/Sonarr** on those details screens (off by default, admins only by default). Adding only puts the
  title on the list: monitored, with your quality profile and root folder, and searching switched off. The plugin's
  Radarr/Sonarr client can only call: system status, quality profiles, root folders, lookups, existing titles,
  the calendar, and add movie/series. Tests check every URL and body.
- **Calendar** (top-bar pill): upcoming Radarr (cinema, digital, physical dates) and Sonarr episodes for the next
  30 days, grouped by day in the TV's time zone. Titles in the library open their details.
- **Smart Search** (off by default): a local rule-based parser, with no model and no cloud. It understands decades
  and years, "with/starring" and "directed by" people (spelling slips allowed), genre words (funny → Comedy,
  scary → Horror), movie/show/episode, unwatched, kids, short / under 90 minutes, rated over 7, languages
  (Hindi, Punjabi, Tamil…) and studios. A "Smart results" row shows what it understood above the normal results.
- **Seerr:** built and hidden until a Seerr URL and API key are set. Then Seerr's trending and upcoming rows appear
  on Home, and the details screen offers Request (made as the Seerr user linked to the Jellyfin user).

## Changes from the design
- The **Classic** details screen doesn't show ratings yet; Spotlight and Quick Look do, and Classic is one click
  away from both. Classic's info rows are drawn once by an upstream presenter, so a ratings line needs a bigger
  upstream change than a one-line hook.
- The Top rated screen covers all libraries (a top-bar pill) rather than replacing the sort inside each library grid.
- The IMDb Top chart needs an MDBList list name on the dashboard (user/list-name), because MDBList has no fixed
  "IMDb Top 250" address. Until one is set, that row stays hidden.
- Seerr requests make Radarr/Sonarr search (that is how Seerr works). They still only use your own indexer, but
  they aren't "add only" like the Radarr/Sonarr button.
- Fixed a Phase 1 bug on the way: clicking a card in the seasonal row would have crashed the app (wrong adapter
  type for upstream's click handler).

## Checked
- Plugin: 197 unit tests, including recorded MDBList, TMDB, Radarr and Sonarr replies, the cache lifetime and
  daily limit, per-user rating files, the Radarr/Sonarr and Seerr allow-lists, and 48 Smart Search sentences.
- App: unit tests for the rating scales, calendar grouping (Pacific/Auckland), feature switches and replies. CI build,
  unit tests, detekt and Android Lint all pass.
- Not checked: the TV and the TV emulator. This phase was built in a cloud session that can't reach your TV, your
  server or an Android emulator. Everything new stays switched off or idle until keys are set, and the old plugin
  simply returns no features, so Home, Live TV and playback take the same paths as before. Please check on the TV:
  Home rows, a recent channel start, CH+, number entry, the mini guide and a DVD menu title.
- Not checked: live MDBList/TMDB/Radarr/Sonarr calls with your keys (tested against recorded replies).

## Dashboard (Plugins › Home Media TV Companion)
| Switch | Default |
|---|---|
| MDBList / TMDB ratings | on (idle until a key is set) |
| Personal ratings | on |
| Chart rows (each chart can be switched off and reordered) | on (idle until the TMDB key is set) |
| Calendar (days ahead: 30) | on (idle until Radarr or Sonarr is set up) |
| Add to Radarr/Sonarr (who: admins only) | off |
| Smart Search | off |
| Seerr | hidden until a URL and key are set |

"Services and keys" holds the MDBList key and daily limit, the IMDb Top list name, the TMDB key (v3 key or read
access token) and region, and the Radarr, Sonarr and Seerr addresses and keys. "Save and test connections" checks
them and fills the Radarr/Sonarr quality profile and root folder pickers.

## For you after the release
1. Update Home Media TV Companion on the server (Plugins › Updates).
2. Enter the MDBList and TMDB keys under "Services and keys", then press "Save and test connections".
3. For Radarr/Sonarr: enter their addresses and API keys and test. If `http://radarr:7878` can't be reached, the
   Jellyfin container isn't on their Docker network; use the server's IP address and port instead. Then pick a
   quality profile and root folder for each, and switch on "Add to Radarr/Sonarr" if you want it.
4. On the TV: the chart rows, Top rated and Calendar appear on their own. Smart Search needs its dashboard switch.

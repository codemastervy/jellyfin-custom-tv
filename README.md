# Home Media TV

**Unofficial, not affiliated with the Jellyfin project.**

Home Media TV ("Home Media Server" on the TV) is a family build of
[Jellyfin for Android TV](https://github.com/jellyfin/jellyfin-androidtv) v0.20.2, plus a small companion plugin for
the Jellyfin 12.4 server. It installs next to the official app (`org.homemedia.tv`).

What it adds:

- **The web theme on the TV.** The app reads the server's Custom CSS (the "Glass" theme) and follows its
  colours, corners, focus style, page gradient and logo. See [THEME.md](THEME.md).
- **Faster Live TV:**
  - Recent and favourite channel rows at the top of Home.
  - Channel rows per country (New Zealand, India, World …) on Home and Live TV.
  - Number entry, CH+/CH−, previous channel (recall), and a mini guide on OK.
  - Pill buttons for Programs, Guide, Channels, Recordings and more.
  - An "Open straight into" setting: Home, Live TV or the last channel.
- **Channels start in 1–3 s instead of 20–30 s.** The app plays a channel's own stream directly, keeps your
  top channels warm, and falls back to the normal Jellyfin path within 8 s if anything goes wrong. See
  [FASTSTART.md](FASTSTART.md).
- A featured slideshow on Home, a screensaver with a New Zealand clock, and in-app updates.
- **Ratings and discovery (with the plugin):** IMDb, Rotten Tomatoes, Metacritic and TMDB ratings on the details
  screens, your own ratings, a Top rated screen, chart rows (trending, popular, IMDb Top), a calendar of upcoming
  Radarr and Sonarr releases, Smart Search for plain sentences, and optional Seerr requests. The plugin holds every
  key and makes every outside call; the TV never does. See [docs/reports/phase-2.md](docs/reports/phase-2.md).
- **Player and Live TV (with the plugin):** skip after 3 seconds, skip button styles, "Next episode" on credits,
  Cinema Mode pre-rolls, a second subtitle track and a recordings manager. See
  [docs/reports/phase-3.md](docs/reports/phase-3.md).
- **Family (with the plugin):** profile PINs on the user picker, Kids Mode with an age limit, messages from the
  dashboard, and settings that follow each user to their other TVs. See [docs/reports/phase-4.md](docs/reports/phase-4.md).
  Kids Mode can have viewing hours (Dashboard › TV app › Family and sync); what is already playing may finish.
- No analytics, tracking or crash reporting.

What's still to come is in [docs/UPCOMING_FEATURES.md](docs/UPCOMING_FEATURES.md).

The app works without the plugin. The plugin adds per-channel stream headers, the admin "TV app" page
(row order, countries, start screen, fast-start settings, screensaver, theme), Recent synced across TVs, and a
status table of the TVs that are on.

## Screenshots

From the Android TV emulator against a test server.

| | |
|---|---|
| ![Home](docs/screenshots/home.jpg) Home: slideshow and recent channels | ![Live TV](docs/screenshots/live-tv.jpg) Live TV: pill buttons and channel rows |
| ![Country rows](docs/screenshots/country-rows.jpg) Channel rows per country | ![Guide](docs/screenshots/guide.jpg) Guide in the web theme |
| ![Mini guide](docs/screenshots/mini-guide.jpg) Mini guide while watching (OK) | ![Settings](docs/screenshots/settings-homemedia-tv.jpg) Home Media TV settings |

## Install the app on the TV (TCL / Google TV)

1. On the TV: **Settings › System › About › Android TV OS build**, press OK 7 times to turn on developer options.
2. Install the **Downloader** app from the Play Store. In **Settings › Apps › Security › Install unknown apps**,
   allow Downloader.
3. In Downloader, open the latest release page,
   `https://github.com/codemastervy/jellyfin-custom-tv/releases/latest`, and download
   `homemedia-tv-v….-release.apk`. Install it.
4. Open **Home Media Server**, enter your Jellyfin server's address (for example `http://192.0.2.10:8096`, or its
   Tailscale address when you are away from home) and sign in.

After that the app updates itself (it checks that a download is this app, signed with the same key): **Settings › Home Media TV › Updates** (also checked daily). The first update
asks once to allow "install unknown apps" for Home Media TV.

From a computer instead: `adb connect <tv-ip>` then `adb install homemedia-tv-v…-release.apk`.

## Install the plugin on the server

1. Jellyfin: **Dashboard › Plugins › Repositories › +**
   - Name: `Home Media TV`
   - URL: `https://codemastervy.github.io/jellyfin-custom-tv/manifest.json`
2. **Dashboard › Plugins › Catalog › Home Media TV Companion › Install**, then restart Jellyfin.
3. Settings are on **Dashboard › TV app**.

The plugin only reads the M3U playlist and channel streams. It never changes Jellyfin's own settings or cache.

## Build

Needs JDK 21 and the Android SDK; the plugin needs the .NET 10 SDK.

```
./gradlew :app:assembleDebug                 # debug APK, installs as "Home Media TV Debug"
./gradlew :app:testDebugUnitTest             # app tests
dotnet test server-plugin/HomeMediaTv.slnx     # plugin tests
tools/device-tests.sh                        # on-device tests (emulator or TV connected with adb)
```

A release build is signed when these environment variables are set: `KEYSTORE_FILE`, `KEYSTORE_PASSWORD`,
`SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD`. Without them the APK is unsigned.

## Releases

Releases are built by GitHub Actions when you push a tag like `v0.20.1-homemedia.1`. The **HomeMedia / Release**
workflow:

- Runs the tests.
- Builds the signed APK.
- Builds the plugin zip.
- Creates the GitHub release with checksums.
- Updates the plugin repository manifest on GitHub Pages.

### One-time setup

**1. Create the signing key** (keep it safe: every update must be signed with the same key):

```
mkdir -p ~/.android-keys
keytool -genkeypair -v -keystore ~/.android-keys/homemedia-tv.jks -alias homemedia-tv \
    -keyalg RSA -keysize 4096 -validity 10000
```

Choose a strong password when asked. Back the file up somewhere outside this computer.

**2. Add the GitHub secrets.** Run these from the repo folder. Each `gh secret set` asks for the value, so nothing
lands in your shell history:

```
base64 -i ~/.android-keys/homemedia-tv.jks | gh secret set KEYSTORE
gh secret set KEYSTORE_PASSWORD
gh secret set KEY_ALIAS          # homemedia-tv
gh secret set KEY_PASSWORD       # same as the keystore password unless you chose another
```

**3. Make the first release:**

```
git tag v0.20.1-homemedia.1
git push origin v0.20.1-homemedia.1
```

**4. Turn on GitHub Pages** (after the first release, which creates the `gh-pages` branch): repo
**Settings › Pages › Build and deployment › Deploy from a branch › `gh-pages` / root › Save**. The manifest is
then at `https://codemastervy.github.io/jellyfin-custom-tv/manifest.json`.

## Your own name and icons

The app's name, app ID, icons and the server address prefilled on "Add server" all come from one branding
folder. `branding/public` is the default and is what GitHub releases use. To make a build with your own name
(for your own TV), copy that folder somewhere **outside the repo**, edit it, and run:

```
BRANDING_DIR=/path/to/my-branding tools/build-family.sh <tv-address>
```

That builds, signs and installs it on the TV over adb. A build with its own app ID installs as a separate app and
does not update itself from GitHub; Settings › Updates says when a new release is out, and you run the script
again. Details: [branding/README.md](branding/README.md).

## Keeping up with upstream

A weekly workflow opens an issue when jellyfin-androidtv has a new release. [UPDATING.md](UPDATING.md) has the
steps. [CUSTOMIZATIONS.md](CUSTOMIZATIONS.md) lists every upstream file we changed and why.

## Credits and licence

Based on [Jellyfin for Android TV](https://github.com/jellyfin/jellyfin-androidtv) by the Jellyfin contributors.

Feature ideas from [Moonfin](https://github.com/Moonfin-Client) (no Moonfin code is used; everything here is written
fresh) and the media bar concept from MakD's Jellyfin Media Bar. Ratings come from [MDBList](https://mdblist.com) and
[TMDB](https://www.themoviedb.org); this product uses the TMDB API but is not endorsed or certified by TMDB.
Jellyfin and its logo belong to the Jellyfin project; this app is not made, checked or supported by them.

Licensed under the GNU General Public License v2.0, like upstream (see [LICENSE](LICENSE)). The Inter font is
under the SIL Open Font License ([third_party/inter/OFL.txt](third_party/inter/OFL.txt)).


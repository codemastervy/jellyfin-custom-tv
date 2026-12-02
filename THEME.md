# Theme: how the TV follows the web theme

The web client's look comes from **Dashboard › General › Custom CSS** (the "Glass" CSS) and the
theme it `@import`s (Nebula). The TV reads the same CSS and turns it into a small set of **tokens**:
colours, corner radii, focus style, the page gradient and the logo.

## Where the CSS comes from

1. **From the server's CSS (always first):** the app fetches `/Branding/Css` itself (no sign-in needed) and follows its
   theme `@import`s one level deep, then resolves it with the shared mapping. This is exactly what the web uses, so
   the TV matches the web whatever plugin version is installed. Font hosts (fonts.googleapis.com and similar) are
   skipped, because Inter is bundled.
2. **The plugin's copy (fallback):** `GET /HomeMediaTv/Theme`, used only when the CSS can't be read. The dashboard's
   "TV app" page can also switch to a **manual** accent, background and logo; that applies either way.
3. If nothing can be read, the app uses the **last good result** (cached on disk), and failing that the
   built-in defaults (`spec/shared/default-theme.json`). The defaults have no logo: the top bar then shows the name
   from the branding folder (`brand_wordmark` + `brand_wordmark_light`).

The app reads the theme from the server every time it starts (and signs in). A newly read theme is used straight away on the live
screens below (so a fresh install shows the server's theme within seconds of signing in).

## How CSS becomes tokens

- `spec/shared/theme-mapping.json` is the **single mapping** used by both the app (Kotlin) and the plugin
  (C#). For each token it lists where to look, in order: a CSS variable (`--jt-accent`), or a rule such as
  `.cardBox { border-radius }`. Example: `cardRadius` comes from `.cardBox` border-radius, which is 14px from
  `--gr`.
- The parser is tolerant: it handles comments, `@import`, `@media` (skipped) and `@keyframes` (skipped), and
  it never throws. `var()` is resolved with fallbacks and cycle protection. Colours can be `#rgb`,
  `#rrggbb`, `#rrggbbaa`, `rgb()`/`rgba()` (comma or space syntax) or named; lengths can be px, em or rem.
- Golden test: `spec/fixtures/nebula.css` + `branding-custom.css` (copies of the real CSS) must give exactly
  `spec/fixtures/expected-tokens.json`, in **both** the app tests and the plugin tests. If you change the
  mapping, regenerate that file and both test suites must still agree.
- No blur and no animated gradients (TVs are slow): gradients are drawn statically, and the web's backdrop
  blur becomes a translucent fill.
- The logo comes from `--jt-logo` (an SVG data URI) or a URL. A small fix keeps the space in
  "Home Media Server", which AndroidSVG would otherwise drop (`svgForAndroid`).

## Which screens follow the web theme live

| Screen | Follows the web theme | How |
|---|---|---|
| Top bar (wordmark, pills, search, settings, avatar, clock) | **Live** | Compose, tokens |
| Home: featured slideshow | **Live** | Compose |
| Channel cards in Recent / Favourite / country rows (Home, Live TV, Favorites) | **Live** | Compose cards in Leanback rows |
| Live TV pill buttons (Programs, Guide, Channels, Recordings, …) on Live TV and Home | **Live** | Compose |
| Home "My media" tiles (gradient per position, shine, icon per library type) | **Live** | Compose tiles; gradients from `.section0 .card:nth-child(N) .cardImageContainer` (`libraryTile1…4`, `libraryTileShine`) |
| Mini guide, number entry box, "Starting channel" screen | **Live** | Compose overlays |
| Screensaver (NZ clock, backdrops or page gradient) | **Live** | Compose |
| Home Media TV settings, About, other upstream Compose settings screens | **Live** | Upstream Compose components read the token colour scheme, shapes and typography |
| Page background behind every screen | **Live** | `AppBackground` draws the token gradient |
| **Live TV Guide grid** (cells, channel headers, focus, "now" outline) | **On open** | `GuideStyler` applies the tokens when the guide opens (condition C5) |
| Upstream Leanback rows on Home / libraries (media cards, row titles) | Static | `Theme.HomeMedia` XML theme |
| Library grids, item details, people, search results | Static | `Theme.HomeMedia` XML theme |
| Video player overlay (seek bar, buttons) | Static | `Theme.HomeMedia` XML theme |
| Upstream preference/legacy dialogs | Static | `Theme.HomeMedia` XML theme |

- **Live:** a change to the web theme shows the next time the app reads the CSS (on start, or within an
  hour).
- **On open:** the guide picks up the new tokens the next time it is opened.
- **Static:** `res/values/theme_homemedia.xml` matches today's web theme: dark blue page, white accent,
  14dp card corners, white focus. A big change to the web theme (for example a red accent) shows on the Live
  screens but not on these legacy screens until `theme_homemedia.xml` is updated by hand. This is the
  limitation agreed in the design (§0.5).

## Testing

- App: `./gradlew :app:testDebugUnitTest --tests 'org.homemedia.tv.theme.*'` (parser, resolver, colours, malformed
  CSS, golden file).
- Plugin: `~/.dotnet/dotnet test server-plugin` (`ThemeTests`, the same golden file).

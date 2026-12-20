# Phase 1 report: Home and look (v0.20.1-homemedia.1)

## Done
- Featured media bar: Full-bleed, Card and Minimal layouts; sources Random, New releases, Recently added, Favourites.
- NEW labels (movies: added in the last 14 days, or premiered in the last 30 and unplayed; episodes: added in the last 7 days and unplayed).
- Muted local-trailer preview after 4 s of focus (off by default; never on low-RAM devices).
- Home row styles Classic / Modern / Carousel, for all rows or per row (Settings › Home Media TV).
- Poster labels 4K, Dolby Vision, HDR, Atmos from the media streams in Jellyfin (plugin `POST /HomeMediaTv/Labels`), plus NEW.
- Detail screen styles: Classic (upstream), Spotlight, Quick Look. Spotlight keeps Resume, From start, Disc menu, Trailer, Favourite, Watched, and More… (opens Classic).
- Seasonal row from your own library: Christmas, Halloween, Diwali, Valentine's Day, Easter (editable on the dashboard; `GET /HomeMediaTv/Seasonal`).
- OLED true black on top of the web theme.
- Live preview in the Look settings, and a first-run setup wizard (once per user per TV, can be skipped, can be re-run from settings) using artwork from your library.

## Changes from the design
- Quick Look is a compact details screen (poster plus info), not a pop-up over the card.
- Row styles are keyed by the row title. Carousel uses larger posters; it is not a true carousel.
- OLED black covers the Compose screens and the page background. Older XML screens (the guide) keep their own cell colours.
- No inline TMDB trailers (they are YouTube links). Only local trailers preview.
- Diwali dates for 2026–2036 are built in; please check them on the dashboard.
- Holi, Lunar New Year and Eid are not built in yet; they can be added as dashboard entries.

## Checked
- Unit tests (app and plugin) and CI. On-device tests on a TV emulator: direct play and the 8 s fallback.
- On the TV: wizard, Card media bar, Modern rows, Spotlight, recent channels, channel start, CH+, number entry, mini guide.
- Not re-checked by hand this phase: the DVD menu on a disc title, the screensaver, the update check (that code is unchanged).

## Dashboard (Plugins › Home Media TV Companion › Look)
| Switch | Default |
|---|---|
| Media bar (layout Full-bleed, source Random) | on |
| New releases source / NEW labels | on |
| Trailer preview | off |
| Row styles (default Classic) | on |
| Poster labels | on |
| Detail styles (default Classic) | on |
| Seasonal row | on |
| OLED available (user default off) | on |
| First-run wizard | on |

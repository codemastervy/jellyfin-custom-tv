# Fast channel start

Starting a Live TV channel in the official app takes 20–30 s on the family server. Home Media TV usually
starts it in 1–3 s. This file explains where the time goes, what the app does differently, and how to
measure it on your own server.

## Where the time goes on the normal path

For an `.m3u8` channel, Jellyfin 12.x does not let the client play the stream directly. Every start goes
through the server:

1. `PlaybackInfo` opens the live stream (one global lock). The first start of a channel also waits 3 s and
   runs ffprobe. The result is cached for 30 days.
2. ffmpeg opens the channel's HLS again, analyses it (about 3 s) and starts remuxing.
3. The server waits until it has written enough segments, in real time, before the playlist lists one.
4. The TV downloads the server's playlist and segments and buffers.

The CDN itself is fast: master playlist, variant playlist and first segment together take about 1–3 s.

## What Home Media TV does

**Direct play.** The TV plays the channel's own stream URL with Media3, so steps 1–3 are skipped.

- **Where the URL comes from:**
  - The plugin's fast-start data (`GET /HomeMediaTv/FastStart/{id}`): final URL after redirects, per-channel
    `#EXTVLCOPT` headers, codecs from the playlist's `CODECS`.
  - Without the plugin: `PlaybackInfo` with `autoOpenLiveStream=false`, which returns the stream `Path` and
    the tuner's User-Agent. This works for **normal (non-admin) users** too (checked on Jellyfin 12.4 with a non-admin test user).
    Channels that need per-channel `#EXTVLCOPT` headers only play directly with the plugin.
- **When it is used:** direct play is on, the URL is http(s) HLS or MPEG-TS, the codecs are H.264/HEVC with
  AAC/AC-3/E-AC-3, and the channel did not fail recently.
- **Fallback (condition C3):** if there is no picture within the dashboard's "fall back after" time
  (default **8 s**, 3–30), or the player reports an error, the app silently starts the channel the normal
  way. A failed channel is skipped for direct play for a while.
- **Reporting:** start and stop are always reported to Jellyfin (`PlayMethod=DirectPlay`), so "Now playing",
  activity and Recent stay correct. Each start time (direct or server) is also sent to the plugin and shown on
  the dashboard status table.
- **Headers (condition C4):** a channel's `#EXTVLCOPT` headers (Referer, User-Agent) are sent only to the
  stream host and hosts it redirects to. Jellyfin, logos and other channels never get them. Tested by unit
  tests (app and plugin) and by the device test below.
- **Away from home (condition C3):** the stream URL is the public CDN, so direct play does not need the LAN.
  Fast-start data comes from whatever server address the TV uses (LAN IP, `jellyfin.home` or the Tailscale
  address). Nothing in this path assumes a fixed LAN address.

**Keep-warm (condition C1).** While the app is in the foreground, the TV pre-loads the top channels so the
next start is almost instant:

- Candidates: the top N from Recent (default 2, max 5), then Favourites if Recent has fewer.
- Capped at about 10 s of media or 20 MB per channel.
- Always starts at the live edge. Old pre-loaded segments are never played; a stale playlist is fetched fresh.
- Stops after 10 min with no remote key press, when the app goes to the background, and while the
  screensaver runs. It resumes on the next key press.
- Warm channels and bandwidth are sent in the heartbeat and shown on the dashboard ("TVs on now").

**Focus prefetch.** A channel card that keeps focus for 1 s gets its playlist and first segment fetched,
under the same caps. The channel you just left is the newest Recent entry that is not playing, so it stays
warm and "last channel" is instant.

**What the plugin does not do (condition C2).** It never writes to Jellyfin's cache folder and adds no media
source provider. It only reads the M3U and the stream playlists, and keeps its own data in
`<config>/plugins/configurations/HomeMediaTv/` (`recent.json`, `faststart.json`).

Deviation from the design: the plugin reads codecs from the playlist's `CODECS` attribute and assumes H.264
when it is missing. It does not run ffprobe. Every channel on the family M3U has `CODECS`; if one turns out
not to, the 8 s fallback still covers it.

## Measured

Dev server (Jellyfin 12.4 on a Mac, the same public NZ/world channels as the family M3U), measured with
`tools/measure/measure_channel_start.py`, 3 channels × 2 starts each:

| Channel | Start | Normal path: first segment ready | Direct: first segment ready |
|---|---|---|---|
| 1 | first | 12.6 s | 3.3 s |
| 1 | repeat | 11.6 s | 2.8 s |
| 2 | first | 12.7 s | 2.8 s |
| 2 | repeat | 13.0 s | 2.8 s |
| 3 | first (cold probe) | 26.3 s | 2.6 s |
| 3 | repeat | 11.8 s | 2.6 s |

The script measures up to the first segment only. In the app, picture appears soon after:

| In the app (Android TV emulator) | Time to picture |
|---|---|
| Direct play, plugin data (release build) | 1.28 s |
| Direct play, plugin data (debug build) | 1.15 s |
| Direct play, local test stream (device test) | 0.59 s |
| Normal Jellyfin path | 12–25 s |

**On the family server and the TCL TV this still needs measuring** (see "Measure on your server" below).
Targets from the design: warm channel under 3 s, recent channel with direct play under 6 s.

## Measure on your server

1. In Jellyfin: **Dashboard › API Keys › +**, name it "measure".
2. Save the key in a file, not on the command line:
   `printf '%s' 'PASTE-KEY' > ~/.homemedia-api-key && chmod 600 ~/.homemedia-api-key`
   (or open the file in an editor and paste it there).
3. Run (from the repo):
   ```
   python3 tools/measure/measure_channel_start.py --server http://your-server:8096 \
       --api-key-file ~/.homemedia-api-key --channels 1,101,5000 --repeat 2 --m3u /path/to/tv.m3u
   ```
   `--m3u` is optional; with it the script also times the direct CDN path, with each channel's
   `#EXTVLCOPT` headers. It closes every stream it opens and changes nothing on the server.
4. Results print as a table and go to `measure-results.json`. Paste the table here.
5. Delete the key afterwards (Dashboard › API Keys).

On the TV, the dashboard's **TV app › Fast start** status table shows the last direct and server start time
for each channel.

## Server settings that may help the normal path

These are optional. The plugin never changes them.

- Live TV › Tuner: **Read at native frame rate** off.
- Playback › Transcoding: **Allow fMP4 transcoding container** on.
- Environment variables `JELLYFIN_FFmpeg__analyzeduration` and `JELLYFIN_FFmpeg__probesize` (smaller =
  faster ffmpeg start, less reliable stream detection).

## Tests

- App unit tests: `org.homemedia.tv.faststart.*` (decider, fallback state machine, header scope with
  redirects, warm candidates and caps, idle gate, live-edge rule, prefetch cancel).
- Plugin: `HttpScopeTests` (headers only to the stream host and its redirects, on a real local HTTP server),
  `ServiceTests` (CODECS parsing, expiry).
- Device: `tools/device-tests.sh` runs `DirectPlayDeviceTest` on a connected TV or emulator. A local live HLS
  stream that needs a Referer redirects from an origin host to an edge host. The test checks that real
  ExoPlayer starts with video through the direct-play data path, that the headers reach the origin and edge,
  and that a request to another host carries none of them.

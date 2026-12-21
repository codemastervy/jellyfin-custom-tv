# Dolby Vision Profile 7 on the TV

Profile 7 is the dual-layer Dolby Vision format on UHD Blu-ray rips (a base layer, an enhancement layer and
dynamic metadata). Converting it to Profile 8.1 while it plays would mean rewriting the video stream's Dolby Vision
metadata on the fly; Media3 has no such step, so the app doesn't convert it.

The app already has the choice that matters (from upstream v0.20.1): **Settings › Playback › HDR › Dolby Vision
Profile 7**.

- **Automatic** (default): the app plays Profile 7 directly only when the TV reports that it can.
- **Enable**: the app tells the server it can play Profile 7, so the file plays directly. Many MediaTek TVs, like the
  TCL C8L, decode the base layer and metadata and ignore the enhancement layer, which looks like Profile 8.1.
- **Disable**: the server gets the file's HDR10 base layer instead (removing the Dolby Vision parts, or transcoding
  with Quick Sync when it has to).

To check your TV: play a Profile 7 file with **Enable**. If the picture is correct (the TV shows its Dolby Vision
badge and the colours look right), keep it. If the picture is purple or green, or playback fails, choose
**Disable**.

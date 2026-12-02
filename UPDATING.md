# Updating to a new upstream release

Home Media TV follows jellyfin-androidtv by **merging release tags** into `main`. Published history is never
rebased. Our code lives in its own folders, and upstream files only get small hooks (listed in
CUSTOMIZATIONS.md), so most merges are clean.

## You get told

Every Monday morning (Sunday 18:00 UTC) the **HomeMedia / Check upstream** workflow looks for a newer upstream release. When there is one, it
test-merges it (nothing is pushed), runs all tests and opens an issue **"Upstream vX.Y.Z available"**. The
issue says either "merges cleanly, tests pass" or lists the files that conflict. You can also run it by hand:
**Actions › HomeMedia / Check upstream › Run workflow**.

## Steps

1. **Start clean** on `main`: `git switch main && git pull`.
2. **Merge into a new branch:**
   ```
   tools/sync-upstream.sh v0.20.2
   ```
   This creates `upstream-sync/v0.20.2`, merges the upstream tag and runs both test suites.
3. **If there are conflicts**, the script lists the files. For each one:
   - Look it up in CUSTOMIZATIONS.md to see what we changed and why.
   - Take upstream's new version, then put our hook back (usually one line calling `org.homemedia.tv`).
   - If upstream moved or rewrote the code, put the hook in the matching new place, and update the row in
     CUSTOMIZATIONS.md.
   - `git add` the file. When all are done, `git commit`.
4. **Run all tests** (the script does this when the merge is clean; after fixing conflicts, run them
   yourself):
   ```
   ./gradlew :app:testDebugUnitTest
   ~/.dotnet/dotnet test server-plugin/HomeMediaTv.slnx
   python3 -I tools/release/test_release_tools.py
   ```
   With the emulator or TV connected, also run `tools/device-tests.sh`.
5. **Try it:** `./gradlew :app:installDebug` on the emulator or TV. Check Home, Live TV, the guide, starting
   a channel, and Settings › About.
6. **Merge and release:**
   ```
   git switch main && git merge --ff-only upstream-sync/v0.20.2 && git push
   git tag v0.20.2-homemedia.1 && git push origin v0.20.2-homemedia.1
   ```
   The **HomeMedia / Release** workflow builds the signed APK and the plugin zip, makes the GitHub release and updates
   the plugin manifest. TVs see the update in Settings › Home Media TV › Updates.

## Version numbers

- App: `versionName = <upstream>-homemedia.N`, for example `0.20.2-homemedia.1`. `N` starts at 1 for each upstream
  version and goes up for our own releases on top of it (`-homemedia.2`, …).
- `versionCode = upstream versionCode × 1000 + N`, so it always goes up, even across upstream releases.
- Plugin: the tag `v0.20.2-homemedia.1` becomes plugin version `1.2002.1.0`.
- A release of only our own changes: `git tag v0.20.1-homemedia.2`.

## When the Jellyfin server is upgraded

The plugin targets Jellyfin **12.4** (`targetAbi 12.4.0.0`, `Jellyfin.Controller 12.4.0`). After a major server
upgrade:

1. Change the package versions in `server-plugin/Jellyfin.Plugin.HomeMediaTv/Jellyfin.Plugin.HomeMediaTv.csproj`,
   and `targetAbi` in `server-plugin/build.yaml`.
2. `~/.dotnet/dotnet test server-plugin/HomeMediaTv.slnx`, then tag a new release.

Until then the app keeps working without the plugin. It just loses plugin-only extras (per-channel headers,
dashboard layout, synced Recent).

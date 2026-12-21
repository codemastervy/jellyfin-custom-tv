# Phase 4 report: Family and sync

Released as v0.20.1-homemedia.4 (PR 15; plugin 1.2001.4.0).

## Done
- **Profile PINs** (on, no effect until a user sets one). Each user can set a 4 to 8 digit PIN in Settings ›
  Home Media TV › Family › Profile PIN. The plugin stores it hashed (PBKDF2-SHA256, random 16-byte salt,
  210,000 iterations) in its own data folder and never sends it back. When that user is picked on the TV, or the
  app starts into them, Home waits for the PIN; "Switch user" goes back to the user picker. Five wrong PINs lock
  that user out for 60 s, doubling each time (up to an hour). An admin can remove a user's PIN on the dashboard.
- **Kids Mode** (off by default). With the dashboard switch on and a profile PIN set, Settings › Home Media TV ›
  Family › Kids Mode switches one TV into it:
  - Home shows only Continue watching, Favourites and the newest titles in each kids library, all within the
    age limit (default PG; titles with no rating are blocked by default);
  - the top bar shows only the kids libraries and Favourites, with no Settings, no user switching, and by default
    no Live TV or Search;
  - every video is checked against the age limit with the server before it plays;
  - the "Leave Kids Mode" button in the top bar asks for the PIN. The TV keeps its own hash of the PIN, so this
    works when the server is offline. Five wrong PINs lock it for 60 s, doubling each time.
- **Server messages** (on). The dashboard's Family section sends a message (title, text, kind, everyone or one
  user, optional expiry). A TV shows unseen messages when it's next used, and checks every 2 minutes while it's
  on. Each TV marks a message seen for itself, so a TV that was off still gets it. The dashboard lists messages
  with how many TVs saw them, and can delete them.
- **Settings sync** (off by default). Each user's Home Media TV settings (start screen, media bar, row and detail
  styles, ratings, skip style, Cinema Mode and the other per-TV switches) are kept in the plugin and follow the
  user to other TVs. For each setting the newest change wins. "Use a TV profile" keeps one TV's settings apart.
  On the dashboard you can set defaults (for users who haven't chosen) and push values to everyone or one user;
  a push is applied once on each TV. Kids Mode, PINs and caches never sync, and Jellyfin's own display
  preferences are never touched.

## Changes from the design
- The PIN prompt is a dialog with a hidden number field (the remote's number keys work), not a full-screen pad.
- Kids Mode has no big-button player overlay; the normal player is used.
- Kids Mode needs the Home Media TV theme, because it hides Settings through that theme's top bar.
- Inside a kids library, the library grid itself isn't filtered by age; playback is. Pick kids libraries that
  only hold children's titles, or leave the list empty (then no library tabs show in Kids Mode).
- Settings sync runs when the app comes to the front and every 2 minutes, not 5 seconds after each change.
  Upstream settings (subtitle style, audio language, skip actions) don't sync yet; the dashboard's skip defaults
  from Phase 3 cover the last one.
- The TV's own copy of the Kids Mode PIN uses 20,000 PBKDF2 iterations, to keep unlocking quick on the TV.

## Honest limits
Profile PINs and Kids Mode lock the TV app's screens on one TV. They don't stop someone using the same Jellyfin
account in another app. For a lock the server enforces, make a separate Jellyfin user for the children with
parental controls (Dashboard › Users); the dashboard's Family section says the same.

## Checked
- Plugin: 226 unit tests, including settings merge (newest wins, future times, bad keys), push versions and
  targeting, PIN hashing, the lockout timing and admin reset, message targeting, expiry and per-TV seen, and the
  age-limit rule.
- App: unit tests for the PBKDF2 code (published test vectors), the local PIN hash, the Kids Mode lock, the Kids
  Mode top bar, settings sync planning (first sync, conflicts, TV profile, defaults, pushes), and the settings
  that must never sync. CI build, unit tests, detekt and Android Lint.
- Not checked: the TV and the emulator. Everything here is off or idle until it's switched on or a PIN is set,
  so the startup path only adds one quick PIN status call. Please check on the TV: signing in and switching users,
  Home, a recent channel start, CH+, number entry and a DVD menu title.

## Dashboard (Plugins › Home Media TV Companion › Family and sync)
| Switch | Default |
|---|---|
| Sync each user's TV settings | off |
| Profile PINs (no effect until a user sets one) | on |
| Server messages | on |
| Kids Mode available on the TVs | off |
| Kids Mode: highest age rating | PG |
| Kids Mode: block titles with no age rating | on |
| Kids Mode: hide Live TV / hide Search | on / on |
| Kids Mode libraries | none ticked (Home rows from all libraries, no library tabs) |

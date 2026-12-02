# Branding

Everything that names the app lives in one folder, so the same code can be built under another name:

- `branding.properties`: `applicationId`, `apkName` (APK file name prefix) and `selfUpdate` (true = the app
  downloads and installs new GitHub releases; false = it only says a new version exists).
- `res/`: app name, welcome text, short name (settings), top bar wordmark used when the server's theme has no
  logo, the server address prefilled on "Add server", and the launcher icon, banner and logo.

`branding/public` is the default and is what GitHub releases use. To build with your own branding, copy
`branding/public` somewhere outside the repo, change it, and build with `-Pbranding.dir=/path/to/folder`
(or the `BRANDING_DIR` environment variable). `tools/build-family.sh` does that, signs the APK and installs it
on a TV with adb. A build with a different `applicationId` installs as a separate app.

`tools/branding/make_branding.py --line1 … --line2 … --out <folder>/res` regenerates the icon, banner and logo.

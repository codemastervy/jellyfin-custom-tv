#!/usr/bin/env bash
# Merge a jellyfin-androidtv release into a new branch, run all tests, and leave it for review.
# usage: tools/sync-upstream.sh v0.20.2      (see UPDATING.md)
set -euo pipefail

tag="${1:?usage: tools/sync-upstream.sh <upstream tag, e.g. v0.20.2>}"
[[ "$tag" =~ ^v[0-9]+\.[0-9]+\.[0-9]+$ ]] || { echo "not an upstream release tag: $tag" >&2; exit 2; }
cd "$(git rev-parse --show-toplevel)"
[ -z "$(git status --porcelain)" ] || { echo "commit or stash your changes first" >&2; exit 1; }

git remote get-url upstream >/dev/null 2>&1 || git remote add upstream https://github.com/jellyfin/jellyfin-androidtv.git
git fetch --no-tags upstream "+refs/tags/$tag:refs/tags/upstream/$tag"
git switch main
git switch -c "upstream-sync/$tag"

if ! git merge --no-ff -m "Merge upstream $tag" "upstream/$tag"; then
  echo
  echo "Conflicts. Each conflicting file is listed in CUSTOMIZATIONS.md with what we changed and why:"
  git diff --name-only --diff-filter=U | sed 's/^/  /'
  echo "Resolve them, commit, then run the tests (UPDATING.md step 4)."
  exit 1
fi

echo "Merged. Running all tests..."
./gradlew :app:testDebugUnitTest
"${DOTNET:-$HOME/.dotnet/dotnet}" test server-plugin/HomeMediaTv.slnx
echo
echo "All tests pass on upstream-sync/$tag. Next: build, try it on the TV, then merge into main and tag"
echo "v${tag#v}-homemedia.1 (see UPDATING.md)."

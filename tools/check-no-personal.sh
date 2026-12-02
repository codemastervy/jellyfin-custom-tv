#!/usr/bin/env bash
# Fail if any tracked file (or a built APK) contains a word from a private word list.
# The list lives outside the repo so the words themselves are never published:
#   PERSONAL_WORDS_FILE (default ~/.config/tv-app/personal-words.txt), one word or phrase per line.
# usage: tools/check-no-personal.sh [apk ...]
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"
list="${PERSONAL_WORDS_FILE:-$HOME/.config/tv-app/personal-words.txt}"
[ -f "$list" ] || { echo "no word list at $list - nothing to check"; exit 0; }
found=0
while IFS= read -r word; do
  [ -z "$word" ] && continue
  if git grep -I -q -i -F -- "$word"; then echo "tracked files contain a listed word:"; git grep -I -l -i -F -- "$word" | sed 's/^/  /'; found=1; fi
  if git ls-files | grep -q -i -F -- "$word"; then echo "a file path contains a listed word"; found=1; fi
  for apk in "$@"; do
    if unzip -p "$apk" | LC_ALL=C grep -a -q -i -F -- "$word"; then echo "$apk contains a listed word"; found=1; fi
  done
done < "$list"
[ "$found" = 0 ] && echo "No listed words found."
exit "$found"

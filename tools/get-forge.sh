#!/usr/bin/env bash
# mtg-table — install the pinned Forge engine under var/forge-engine/<version>/.
# Copyright (C) 2026 mtg-table contributors.
# SPDX-License-Identifier: GPL-3.0-or-later
#
# D556 (report 14 §5.2).  tools/forge-engine.json is the pin: one official
# Forge release, its archive's and its jar's bytes and sha256.  This script
# makes
#
#     <repo>/var/forge-engine/<version>/
#         <jarName>              the desktop fat jar, checked by bytes and sha256
#         res/                   the release's res/, beside the jar (make-forge-home.sh
#                                and forge_home_make derive res/ from the jar's directory)
#         build.txt, LICENSE.txt
#         .verified              written last, after every check passed
#
# and nothing else.  Never anything under ~/forge or ~/.forge, never outside
# the checkout's var/ (a guard, tested by tools/get-forge-selftest.sh), and
# never a version the pin does not name: a new engine is a hand edit of
# tools/forge-engine.json, reviewed like code.
#
# Usage (from the repo root, hard rule 9):
#   ./tools/get-forge.sh                 install the pinned engine (a no-op when it is verified:
#                                        the jar's sha256, no symlink, res/'s file count -- about
#                                        0.2 s on every build; res/'s contents are --check's)
#   ./tools/get-forge.sh --check         verify what is there; change nothing; exit 1 if it is not the pin
#   ./tools/get-forge.sh --if-pinned     do it only when the jar in use is config.json's and config.json
#                                        names the pinned engine (bridge/build.sh, make-forge-home.sh,
#                                        play.sh, spectate.sh and the lab runner's prepare call this;
#                                        while config.json names ~/forge/... it does nothing, silently)
#   --from <checkout>                    another checkout to take a verified copy from (repeatable);
#                                        also MTGTABLE_ENGINE_FROM=<dir>[:<dir>...]
#   --no-download                        never use the network: fail if no local source has it
#   --no-hardlink                        copy from another checkout with a plain copy, never hard links
#
# Where the engine comes from, in this order, each verified before use:
#   a. an archive already at var/forge-engine/<asset> whose bytes and sha256 are the pin's
#      (left where it is afterwards: this script did not put it there);
#   b. a verified copy in another checkout: every --from and MTGTABLE_ENGINE_FROM directory,
#      then every other worktree of this repository (`git worktree list`), whose
#      var/forge-engine/<version>/.verified exists and whose jar's sha256 is the pin's --
#      hard-linked where the filesystem allows (one copy on disk for every checkout), a
#      plain copy otherwise;
#   c. the pin's URL, with curl -fL, into var/forge-engine/<asset>.part; the archive is
#      removed once the engine it held is verified.
# From an archive only the jar, res/, build.txt and LICENSE.txt are extracted.
# Everything is built in var/forge-engine/<version>.part/ and moved into place with
# one rename; on any failure the .part directory is removed and the exit is non-zero.
# The last line says what happened, OK or FAILED, either way.
set -euo pipefail

. "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/config.sh"
cd "$REPO_ROOT"

MODE=install
IF_PINNED=0
DOWNLOAD=1
HARDLINK=1
FROM=()
while [ $# -gt 0 ]; do
  case "$1" in
    --check)       MODE=check; shift ;;
    --if-pinned)   IF_PINNED=1; shift ;;
    --from)        [ $# -ge 2 ] || { echo "get-forge: --from needs a directory" >&2; exit 2; }; FROM+=("$2"); shift 2 ;;
    --no-download) DOWNLOAD=0; shift ;;
    --no-hardlink) HARDLINK=0; shift ;;
    --help|-h)     sed -n '5,/^set -euo pipefail/p' "$0" | sed '$d'; exit 0 ;;
    *)             echo "get-forge: unknown argument: $1 (--help)" >&2; exit 2 ;;
  esac
done
if [ -n "${MTGTABLE_ENGINE_FROM:-}" ]; then
  IFS=: read -r -a _env_from <<< "$MTGTABLE_ENGINE_FROM"
  for d in "${_env_from[@]}"; do if [ -n "$d" ]; then FROM+=("$d"); fi; done
fi

fail() { echo "get-forge: FAILED -- $*" >&2; exit 1; }

# --if-pinned: only when the jar in use is config.json's, and config.json names
# the pinned engine.  Anything else is someone else's engine and none of ours.
if [ "$IF_PINNED" = 1 ] && ! forge_jar_is_pinned; then
  exit 0
fi

# ---------------------------------------------------------------- the pin
pin() { forge_pin_get "$1" || fail "tools/forge-engine.json has no \"$1\""; }
VERSION="$(pin version)"
IMPL="$(pin implementationVersion)"
URL="$(pin url)"
ARCHIVE_BYTES="$(pin archiveBytes)"
ARCHIVE_SHA="$(pin archiveSha256)"
JAR_NAME="$(pin jarName)"
JAR_BYTES="$(pin jarBytes)"
JAR_SHA="$(pin jarSha256)"
BUILD_TXT="$(forge_pin_get buildTxt 2>/dev/null || true)"
ASSET="${URL##*/}"
[[ "$VERSION" =~ ^[0-9A-Za-z][0-9A-Za-z._+-]*$ ]] && [[ "$VERSION" != *..* ]] || fail "the pin's version is not a plain version: $VERSION"
[[ "$JAR_NAME" =~ ^[0-9A-Za-z][0-9A-Za-z._+-]*\.jar$ ]] || fail "the pin's jarName is not a plain file name: $JAR_NAME"
[[ "$ASSET" =~ ^[0-9A-Za-z][0-9A-Za-z._+-]*\.tar\.bz2$ ]] || fail "the pin's url does not end in a plain .tar.bz2 name: $URL"
[[ "$URL" =~ ^(https|file):// ]] || fail "the pin's url is neither https:// nor file://: $URL"
[[ "$ARCHIVE_SHA" =~ ^[0-9a-f]{64}$ && "$JAR_SHA" =~ ^[0-9a-f]{64}$ ]] || fail "the pin's sha256s are not 64 lower-case hex digits"
[[ "$ARCHIVE_BYTES" =~ ^[0-9]+$ && "$JAR_BYTES" =~ ^[0-9]+$ ]] || fail "the pin's byte counts are not whole numbers"

# ---------------------------------------------------------------- the guard
# The target must resolve to <the checkout's var/, symlinks resolved>/forge-engine/
# <version>, with no symlink below var/, and neither it nor var/ may lie under
# ~/forge or ~/.forge (the user's real install and decks: CLAUDE.md, "Never write
# outside this repo").  A lane of the lab runner whose var/ is a link to lane 1's
# resolves through that link, which is why var/ is resolved first.
VAR_REAL="$(realpath -m -- "$REPO_ROOT/var")"
REPO_REAL="$(realpath -m -- "$REPO_ROOT")"
ENGINE_ROOT="$REPO_ROOT/var/forge-engine"
DEST="$ENGINE_ROOT/$VERSION"
PART="$ENGINE_ROOT/$VERSION.part"
FORBIDDEN=("$HOME/forge" "$HOME/.forge")
_pw_home="$(getent passwd "$(id -un)" 2>/dev/null | cut -d: -f6 || true)"
if [ -n "$_pw_home" ]; then FORBIDDEN+=("$_pw_home/forge" "$_pw_home/.forge"); fi
under() {   # under <path> <root>: the resolved path is the root or inside it
  local p r
  p="$(realpath -m -- "$1")"; r="$(realpath -m -- "$2")"
  [ "$p" = "$r" ] || [ "${p#"$r"/}" != "$p" ]
}
guard() {   # guard <path> <what it must resolve to>
  local f
  [ "$(realpath -m -- "$1")" = "$2" ] \
    || fail "refusing $1: it resolves to $(realpath -m -- "$1"), not $2 (a symlink under var/ points outside it)"
  for f in "${FORBIDDEN[@]}"; do
    if under "$1" "$f" || under "$VAR_REAL" "$f"; then
      fail "refusing $1: it resolves under $f, the user's own Forge install or profile, which nothing here ever writes"
    fi
  done
  case "$VAR_REAL" in /|"$(realpath -m -- "$HOME")") fail "refusing $1: var/ resolves to $VAR_REAL";; esac
  # Only under a checkout of this repository: this one's own var/, or -- a lab
  # runner lane, whose var/ is a link to lane 1's (docs/guides/lab-runner.md,
  # *Lanes*) -- the var/ of another checkout of it, i.e. a directory named var
  # whose parent holds .git and this script.  A linked worktree has its own var/.
  if ! under "$VAR_REAL" "$REPO_REAL"; then
    local owner="${VAR_REAL%/var}"
    if [ "$owner/var" != "$VAR_REAL" ] || [ ! -e "$owner/.git" ] || [ ! -f "$owner/tools/get-forge.sh" ]; then
      fail "refusing $1: var/ resolves to $VAR_REAL, which is neither inside this checkout ($REPO_REAL) nor another checkout's var/"
    fi
  fi
}
guard "$ENGINE_ROOT"         "$VAR_REAL/forge-engine"
guard "$DEST"                "$VAR_REAL/forge-engine/$VERSION"
guard "$PART"                "$VAR_REAL/forge-engine/$VERSION.part"
guard "$ENGINE_ROOT/$ASSET"  "$VAR_REAL/forge-engine/$ASSET"
REL_DEST="var/forge-engine/$VERSION"

# ---------------------------------------------------------------- the checks
sha() { sha256sum -- "$1" | cut -d' ' -f1; }
bytes() { stat -c %s -- "$1"; }
zip_names() {
  if command -v unzip >/dev/null 2>&1; then unzip -Z1 -- "$1"
  else python3 -I -c 'import sys,zipfile;print("\n".join(zipfile.ZipFile(sys.argv[1]).namelist()))' "$1"; fi
}
zip_cat() {
  if command -v unzip >/dev/null 2>&1; then unzip -p -- "$1" "$2"
  else python3 -I -c 'import sys,zipfile;sys.stdout.buffer.write(zipfile.ZipFile(sys.argv[1]).read(sys.argv[2]))' "$1" "$2"; fi
}
# The manifest's Implementation-Version, its continuation lines joined.
manifest_version() {
  zip_cat "$1" META-INF/MANIFEST.MF | tr -d '\r' | awk '
    /^ / { if (k == "Implementation-Version") v = v substr($0, 2); next }
    { k = $0; sub(/:.*/, "", k); if (k == "Implementation-Version") { v = $0; sub(/^[^:]*: ?/, "", v) } }
    END { print v }'
}
# A digest of res/'s listing: every file's size and path, sorted.  Cheap (no
# content read), and enough to see a truncated copy or a file gone or added.
res_digest() { (cd "$1/res" && find . -type f -printf '%s %P\n' | LC_ALL=C sort) | sha256sum | cut -d' ' -f1; }
res_count() { find "$1/res" -type f | wc -l | tr -d ' '; }
# has_link <dir>: a symlink anywhere in the tree.  An engine holds none (the
# release archive has none, and extraction refuses one); a link could point a
# reader of res/ anywhere on the machine, and res_digest's `-type f` never sees one.
has_link() { [ -n "$(find "$1" -type l -print -quit 2>/dev/null)" ]; }
verified_get() { sed -n "s/^$2=//p" "$1/.verified" | head -n 1; }

# jar_ok <dir>: the jar's bytes, sha256, the IGuiGame class and the manifest.
# Prints nothing and returns 0, or prints the reason and returns 1.
jar_ok() {
  local j="$1/$JAR_NAME"
  [ -f "$j" ] || { echo "no $JAR_NAME"; return 1; }
  [ "$(bytes "$j")" = "$JAR_BYTES" ] || { echo "$JAR_NAME is $(bytes "$j") bytes, the pin says $JAR_BYTES"; return 1; }
  [ "$(sha "$j")" = "$JAR_SHA" ] || { echo "$JAR_NAME's sha256 is $(sha "$j"), the pin says $JAR_SHA"; return 1; }
  zip_names "$j" | grep -x 'forge/gui/interfaces/IGuiGame.class' >/dev/null || { echo "$JAR_NAME carries no forge.gui.interfaces.IGuiGame"; return 1; }
  local mv; mv="$(manifest_version "$j")"
  [ "$mv" = "$IMPL" ] || { echo "$JAR_NAME's manifest says Implementation-Version $mv, the pin says $IMPL"; return 1; }
}
# tree_ok <dir>: jar_ok, and build.txt, LICENSE.txt and res/ are there.
tree_ok() {
  if has_link "$1"; then echo "it holds a symlink ($(find "$1" -type l -print -quit))"; return 1; fi
  jar_ok "$1" || return 1
  [ -d "$1/res" ] || { echo "no res/"; return 1; }
  [ -f "$1/LICENSE.txt" ] || { echo "no LICENSE.txt"; return 1; }
  [ -f "$1/build.txt" ] || { echo "no build.txt"; return 1; }
  if [ -n "$BUILD_TXT" ] && [ "$(tr -d '\r\n' < "$1/build.txt")" != "$BUILD_TXT" ]; then
    echo "build.txt says $(tr -d '\r\n' < "$1/build.txt"), the pin says $BUILD_TXT"; return 1
  fi
}
# verified_ok <dir>: .verified is there and names this pin, the jar is the pin's,
# no symlink is in the tree, and res/ holds as many files as were verified.  Quick
# (one sha256 of the jar and two directory walks, about 0.2 s): it is the path every
# build takes, and the check a source checkout must pass.  It trusts .verified for
# res/'s contents -- a file changed in place at the same count is --check's to find
# (res/'s listing of sizes and paths against .verified's digest).
verified_ok() {
  [ -f "$1/.verified" ] || { echo "no .verified"; return 1; }
  [ "$(verified_get "$1" version)" = "$VERSION" ] && [ "$(verified_get "$1" jarSha256)" = "$JAR_SHA" ] \
    || { echo ".verified names another engine"; return 1; }
  [ -f "$1/$JAR_NAME" ] || { echo "no $JAR_NAME"; return 1; }
  [ "$(sha "$1/$JAR_NAME")" = "$JAR_SHA" ] || { echo "$JAR_NAME's sha256 is not the pin's"; return 1; }
  [ -d "$1/res" ] || { echo "no res/"; return 1; }
  if has_link "$1"; then echo "it holds a symlink ($(find "$1" -type l -print -quit))"; return 1; fi
  [ "$(res_count "$1")" = "$(verified_get "$1" resFiles)" ] \
    || { echo "res/ holds $(res_count "$1") files, $(verified_get "$1" resFiles) were verified"; return 1; }
}
# full_ok <dir>: everything --check promises -- verified_ok, tree_ok, and res/'s
# listing is the one .verified recorded.
full_ok() {
  verified_ok "$1" || return 1
  tree_ok "$1" || return 1
  [ "$(res_digest "$1")" = "$(verified_get "$1" resDigest)" ] \
    || { echo "res/ is not what was verified ($(res_count "$1") files; a file changed size, went or came)"; return 1; }
}

# ---------------------------------------------------------------- --check
if [ "$MODE" = check ]; then
  if why="$(full_ok "$DEST")"; then
    echo "get-forge: OK -- $REL_DEST is the pinned engine $VERSION ($IMPL), jar sha256 ${JAR_SHA:0:12}..., res/ $(res_count "$DEST") files as verified"
    exit 0
  fi
  echo "get-forge: NOT OK -- $REL_DEST: $why (run ./tools/get-forge.sh)" >&2
  exit 1
fi

# ---------------------------------------------------------------- install
mkdir -p "$ENGINE_ROOT"
exec 9> "$ENGINE_ROOT/.lock"
if command -v flock >/dev/null 2>&1; then
  flock -w 1800 9 || fail "another get-forge has held $ENGINE_ROOT/.lock for 30 minutes"
fi

# Idempotent: a verified engine whose jar is still the pin's is left alone.
if verified_ok "$DEST" >/dev/null; then
  echo "get-forge: OK -- $REL_DEST already verified ($IMPL)"
  exit 0
fi

DOWNLOADED=""
cleanup() {
  local rc=$?
  rm -rf -- "$PART"
  [ -n "$DOWNLOADED" ] && rm -f -- "$DOWNLOADED"
  exit "$rc"
}
trap cleanup EXIT
trap 'exit 130' INT TERM

if [ -e "$DEST" ] || [ -L "$DEST" ]; then
  echo "get-forge: $REL_DEST is there but not the verified pin ($(verified_ok "$DEST" || true)); replacing it"
  rm -rf -- "$DEST"
fi
rm -rf -- "$PART"

# finish <source words>: check the .part tree, write .verified last, move it into place.
finish() {
  local why
  why="$(tree_ok "$PART")" || fail "$why ($1)"
  {
    echo "# written by tools/get-forge.sh after every check passed (D556); --check reads it"
    echo "version=$VERSION"
    echo "implementationVersion=$IMPL"
    echo "jarName=$JAR_NAME"
    echo "jarBytes=$JAR_BYTES"
    echo "jarSha256=$JAR_SHA"
    echo "archiveSha256=$ARCHIVE_SHA"
    echo "resFiles=$(res_count "$PART")"
    echo "resDigest=$(res_digest "$PART")"
    echo "source=$1"
    echo "verifiedAt=$(date -u +%Y-%m-%dT%H:%M:%SZ)"
  } > "$PART/.verified.tmp"
  # A rename, never a write through: from a hard-linked source, .verified is
  # removed first, so the source checkout's own file is never written.
  rm -f -- "$PART/.verified"
  mv -f -- "$PART/.verified.tmp" "$PART/.verified"
  mv -T -- "$PART" "$DEST"
  echo "get-forge: OK -- $REL_DEST installed and verified from $1 ($IMPL, jar sha256 ${JAR_SHA:0:12}..., res/ $(res_count "$DEST") files)"
  exit 0
}

# extract <archive> <words>: the four members, into .part, then finish.
extract() {
  local z=bzip2 names
  command -v lbzip2 >/dev/null 2>&1 && z=lbzip2
  mkdir -p -- "$PART"
  tar -x -f "$1" -I "$z" -C "$PART" --no-same-owner --no-same-permissions \
      -- "$JAR_NAME" res build.txt LICENSE.txt \
    || fail "could not extract $JAR_NAME, res/, build.txt and LICENSE.txt from $1"
  names="$(cd "$PART" && find . -mindepth 1 -maxdepth 1 -printf '%P\n' | LC_ALL=C sort | tr '\n' ' ')"
  [ "$names" = "$(printf '%s\n' LICENSE.txt build.txt "$JAR_NAME" res | LC_ALL=C sort | tr '\n' ' ')" ] \
    || fail "the archive's members are not the four expected: $names"
  if [ -n "$(find "$PART" -type l -print -quit)" ]; then fail "the archive holds a symlink; refusing it"; fi
  find "$PART" -type f -exec chmod a-w {} +    # read-only, so a hard-linked copy elsewhere cannot be edited through this one
  finish "$2"
}

# archive_ok <file>: its bytes and sha256 are the pin's.
archive_ok() {
  [ -f "$1" ] || return 1
  [ "$(bytes "$1")" = "$ARCHIVE_BYTES" ] || { echo "$1 is $(bytes "$1") bytes, the pin says $ARCHIVE_BYTES"; return 1; }
  [ "$(sha "$1")" = "$ARCHIVE_SHA" ] || { echo "$1's sha256 is $(sha "$1"), the pin says $ARCHIVE_SHA"; return 1; }
}

# a. An archive already at var/forge-engine/<asset>.
if [ -f "$ENGINE_ROOT/$ASSET" ]; then
  if why="$(archive_ok "$ENGINE_ROOT/$ASSET")"; then
    extract "$ENGINE_ROOT/$ASSET" "the archive at var/forge-engine/$ASSET"
  fi
  echo "get-forge: ignoring var/forge-engine/$ASSET: $why"
fi

# b. A verified copy in another checkout.
candidates=()
for d in "${FROM[@]+"${FROM[@]}"}"; do candidates+=("$d"); done
while IFS= read -r wt; do if [ -n "$wt" ]; then candidates+=("$wt"); fi; done \
  < <(git -C "$REPO_ROOT" worktree list --porcelain 2>/dev/null | sed -n 's/^worktree //p')
for c in "${candidates[@]+"${candidates[@]}"}"; do
  src="$c/var/forge-engine/$VERSION"
  [ -d "$src" ] || continue
  [ "$(realpath -m -- "$src")" = "$(realpath -m -- "$DEST")" ] && continue   # ourselves (a lane shares var/)
  skip=""
  for f in "${FORBIDDEN[@]}"; do if under "$src" "$f"; then skip="it lies under $f"; fi; done
  if [ -z "$skip" ]; then skip="$(verified_ok "$src")" || true; fi
  if [ -z "$skip" ] && has_link "$src"; then skip="it holds a symlink"; fi
  if [ -z "$skip" ] && [ -z "$(verified_get "$src" resDigest)" ]; then skip="its .verified records no res/ digest"; fi
  if [ -z "$skip" ]; then
    mkdir -p -- "$PART"
    how="hard links"
    if [ "$HARDLINK" != 1 ] || ! cp -al -- "$src/." "$PART/" 2>/dev/null; then
      rm -rf -- "$PART"; mkdir -p -- "$PART"
      cp -a -- "$src/." "$PART/" || fail "could not copy $src"
      how="a plain copy"
    fi
    rm -f -- "$PART/.verified"
    for x in "$PART"/* "$PART"/.[!.]*; do
      [ -e "$x" ] || continue
      case "${x##*/}" in "$JAR_NAME"|res|build.txt|LICENSE.txt) ;; *) rm -rf -- "$x" ;; esac
    done
    if [ "$(res_digest "$PART")" = "$(verified_get "$src" resDigest)" ]; then
      finish "the verified copy in $c ($how)"
    fi
    rm -rf -- "$PART"
    skip="its res/ is not what that checkout verified"
  fi
  [ -n "$skip" ] && echo "get-forge: not taking $src: $skip"
done

# c. The pin's URL.
[ "$DOWNLOAD" = 1 ] || fail "no local source holds the pinned engine $VERSION and --no-download was given (put $ASSET in var/forge-engine/, or pass --from <a checkout that has it>)"
command -v curl >/dev/null 2>&1 || fail "curl is not installed; download $URL into var/forge-engine/ by hand and run this again"
DOWNLOADED="$ENGINE_ROOT/$ASSET.part"
echo "get-forge: downloading $URL ($ARCHIVE_BYTES bytes)"
curl -fL --retry 3 --retry-delay 5 --silent --show-error -o "$DOWNLOADED" "$URL" || fail "curl could not download $URL"
why="$(archive_ok "$DOWNLOADED")" || fail "the download is not the pinned archive: $why"
extract "$DOWNLOADED" "$URL"

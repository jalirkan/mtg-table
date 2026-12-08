#!/usr/bin/env bash
# mtg-table — tools/get-forge.sh's negative controls (D556).
# Copyright (C) 2026 mtg-table contributors.
# SPDX-License-Identifier: GPL-3.0-or-later
#
# A tiny fake engine -- a jar of two entries, a res/ of three files, build.txt,
# LICENSE.txt and one member that must NOT be extracted -- packed as a
# .tar.bz2 in a scratch folder, var/get-forge-selftest/, with a pin written
# from its real bytes.  Every case runs the real tools/get-forge.sh (copied with
# tools/config.sh into a scratch checkout of its own, as the script finds its
# repo root from its own location) with HOME pointed at a scratch home, so
# "~/forge" and "~/.forge" are scratch folders here and the real ones are never
# named.  No network: the pin's URL is a file:// URL, which curl reads like any
# other.  git never climbs out of the scratch folder (GIT_CEILING_DIRECTORIES).
#
# The cases: the happy path (the download, the four members and nothing else,
# .verified, no .part left), idempotence, --check (passes, fails on a changed
# res/ file, changes nothing either way), a changed jar replaced, an archive
# already in var/forge-engine/ (used, and left there), a wrong archive hash, a
# wrong jar hash, a wrong manifest, a jar without IGuiGame, an archive holding a
# symlink, --no-download with
# no source, the refusals (var/forge-engine a link into ~/forge, var/ a link
# into ~/.forge, var/forge-engine/<version> a link outside var/), a verified
# copy from --from by hard links (same inode), from another worktree found by
# `git worktree list`, by a plain copy (--no-hardlink: another inode), a source
# whose jar is not the pin's skipped, --if-pinned doing nothing when config.json
# names another jar or FORGE_JAR overrides it, a stale .part replaced; and from
# the review: a source holding a symlink never copied, an installed tree holding
# one failing --check and replaced, a deleted res/ file noticed by the quick
# path, a var/ linked outside any checkout refused and a lab lane's var/ (a link
# to another checkout's) accepted.
#
# Usage:  ./tools/get-forge-selftest.sh        # about two seconds; exit 1 on the first failure
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"
S="$REPO_ROOT/var/get-forge-selftest"
rm -rf "$S"
mkdir -p "$S"
export GIT_CEILING_DIRECTORIES="$S"
export HOME="$S/home"
mkdir -p "$HOME/forge" "$HOME/.forge"
unset FORGE_JAR MTGTABLE_ENGINE_FROM MTG_TABLE_CONFIG
GIT=(git -c user.name=selftest -c user.email=selftest@invalid -c init.defaultBranch=main -c advice.detachedHead=false)

N=0
ok() { N=$((N + 1)); echo "ok $N - $*"; }
bad() { echo "get-forge-selftest: FAIL -- $*" >&2; [ -f "$S/last.log" ] && sed 's/^/    | /' "$S/last.log" >&2; exit 1; }
sha() { sha256sum -- "$1" | cut -d' ' -f1; }
V=9.9.9
JAR=x-$V.jar
IMPL="$V-SNAPSHOT-01.01"
BUILD="2026-01-01 00:00:00"

# ---------------------------------------------------------------- the fake engine
# pack <dir> <with IGuiGame: 1|0>: <dir>/fake-<V>.tar.bz2
pack() {
  local d="$1" b="$1/build"
  mkdir -p "$b/META-INF" "$b/forge/gui/interfaces" "$b/res/cardsfolder" "$b/res/editions"
  # The manifest wraps Implementation-Version over two lines, as Maven's does past 72 bytes.
  printf 'Manifest-Version: 1.0\r\nImplementation-Title: Forge\r\nImplementation-Version: %s\r\n %s\r\n\r\n' "${IMPL:0:6}" "${IMPL:6}" > "$b/META-INF/MANIFEST.MF"
  [ "$2" = 1 ] && printf 'not really a class' > "$b/forge/gui/interfaces/IGuiGame.class"
  printf 'filler' > "$b/forge/gui/interfaces/Other.class"
  (cd "$b" && zip -q -X -r "$b/$JAR" META-INF forge)
  printf 'Name:A\n' > "$b/res/cardsfolder/a.txt"
  printf 'Name:B\n' > "$b/res/cardsfolder/b.txt"
  printf '[metadata]\n' > "$b/res/editions/e.txt"
  printf '%s' "$BUILD" > "$b/build.txt"
  printf 'GNU GENERAL PUBLIC LICENSE\n' > "$b/LICENSE.txt"
  printf '#!/bin/sh\n' > "$b/forge.sh"
  tar -c -j -f "$d/fake-$V.tar.bz2" -C "$b" "$JAR" res build.txt LICENSE.txt forge.sh
}
mkdir -p "$S/dl" "$S/dl-noclass"
pack "$S/dl" 1
pack "$S/dl-noclass" 0
ARCHIVE="$S/dl/fake-$V.tar.bz2"

# pin_json <archive> <jar> [key=value overrides...]
pin_json() {
  local a="$1" j="$2"; shift 2
  node -e '
    const [a, j, url, ab, as, jb, js, impl, build, ...kv] = process.argv.slice(1);
    const p = { version: "9.9.9", implementationVersion: impl, buildTxt: build, url,
      archiveBytes: Number(ab), archiveSha256: as, jarName: "x-9.9.9.jar", jarBytes: Number(jb), jarSha256: js,
      retrieved: "2026-01-01", licence: "GPL-3.0 (test)" };
    for (const x of kv) { const i = x.indexOf("="); p[x.slice(0, i)] = x.slice(i + 1); }
    process.stdout.write(JSON.stringify(p, null, 2) + "\n");
  ' "$a" "$j" "file://$a" "$(stat -c %s "$a")" "$(sha "$a")" "$(stat -c %s "$j")" "$(sha "$j")" "$IMPL" "$BUILD" "$@"
}
PIN="$(pin_json "$ARCHIVE" "$S/dl/build/$JAR")"

# mkrepo <name> [forgeJar] [pin json]: a scratch checkout, committed (for the worktree case).
mkrepo() {
  local r="$S/$1"
  mkdir -p "$r/tools"
  cp tools/get-forge.sh tools/config.sh "$r/tools/"
  printf '%s\n' "${3:-$PIN}" > "$r/tools/forge-engine.json"
  printf '{ "forgeJar": "%s" }\n' "${2:-var/forge-engine/$V/$JAR}" > "$r/config.json"
  printf 'var/\n' > "$r/.gitignore"
  "${GIT[@]}" -C "$r" init -q
  "${GIT[@]}" -C "$r" add -A
  "${GIT[@]}" -C "$r" commit -q -m scratch
  echo "$r"
}
# run <repo> <args...>: get-forge's exit code, its output in last.log.
run() { local r="$1"; shift; local rc=0; (cd "$r" && ./tools/get-forge.sh "$@") > "$S/last.log" 2>&1 || rc=$?; echo "$rc"; }
listing() { (cd "$1" && find . -printf '%P %s %i %T@\n' | LC_ALL=C sort); }
no_part() { ! ls -A "$1/var/forge-engine" 2>/dev/null | grep -q '\.part$'; }

# ---------------------------------------------------------------- the cases
A="$(mkrepo a)"
[ "$(run "$A")" = 0 ] || bad "the happy path (download from the pin's URL) failed"
grep -q '^get-forge: OK -- var/forge-engine/9.9.9 installed and verified from file://' "$S/last.log" || bad "the happy path's last line"
[ "$(cd "$A/var/forge-engine/$V" && ls -A | LC_ALL=C sort | tr '\n' ' ')" = ".verified LICENSE.txt build.txt res $JAR " ] \
  || bad "the install holds $(ls -A "$A/var/forge-engine/$V" | tr '\n' ' '), not exactly the jar, res/, build.txt, LICENSE.txt and .verified (forge.sh must not be extracted)"
[ "$(sha "$A/var/forge-engine/$V/$JAR")" = "$(sha "$S/dl/build/$JAR")" ] || bad "the installed jar is not the archive's"
[ "$(find "$A/var/forge-engine/$V/res" -type f | wc -l)" = 3 ] || bad "res/ is not the archive's three files"
grep -q '^resDigest=[0-9a-f]\{64\}$' "$A/var/forge-engine/$V/.verified" || bad ".verified records no res/ digest"
no_part "$A" || bad "a .part is left behind after the happy path"
[ ! -e "$A/var/forge-engine/fake-$V.tar.bz2" ] || bad "the downloaded archive was kept"
ok "happy path: downloaded (file://), the four members and .verified, nothing else, no .part, the download removed"

before="$(listing "$A/var/forge-engine/$V")"
[ "$(run "$A")" = 0 ] || bad "the second run failed"
grep -q 'already verified' "$S/last.log" || bad "the second run did not say it was already verified"
[ "$(listing "$A/var/forge-engine/$V")" = "$before" ] || bad "the second run changed the install"
ok "idempotent: a second run is a no-op and touches nothing"

before="$(listing "$A/var")"
[ "$(run "$A" --check)" = 0 ] || bad "--check failed on a good install"
grep -q '^get-forge: OK -- var/forge-engine/9.9.9 is the pinned engine' "$S/last.log" || bad "--check's OK line"
f="$A/var/forge-engine/$V/res/cardsfolder/a.txt"; chmod u+w "$f"; printf 'more' >> "$f"
before="$(listing "$A/var")"
[ "$(run "$A" --check)" = 1 ] || bad "--check passed a res/ file that changed size"
grep -q 'NOT OK' "$S/last.log" || bad "--check's NOT OK line"
[ "$(listing "$A/var")" = "$before" ] || bad "--check changed something"
ok "--check: OK on the install, NOT OK on a changed res/ file, and it changes nothing"

j="$A/var/forge-engine/$V/$JAR"; chmod u+w "$j"; printf 'x' >> "$j"
[ "$(run "$A")" = 0 ] || bad "a changed jar was not replaced"
grep -q 'not the verified pin' "$S/last.log" || bad "the replacement did not say why"
[ "$(sha "$j")" = "$(sha "$S/dl/build/$JAR")" ] || bad "the replaced jar is not the pin's"
[ "$(run "$A" --check)" = 0 ] || bad "--check after the replacement"
ok "a jar that no longer matches is replaced from a source, and verifies"

C="$(mkrepo c)"; mkdir -p "$C/var/forge-engine"; cp "$ARCHIVE" "$C/var/forge-engine/"
[ "$(run "$C" --no-download)" = 0 ] || bad "an archive already in var/forge-engine/ was not used"
grep -q 'from the archive at var/forge-engine/fake-9.9.9.tar.bz2' "$S/last.log" || bad "the archive source's line"
[ -f "$C/var/forge-engine/fake-$V.tar.bz2" ] || bad "an archive this script did not put there was removed"
ok "source a: an archive already in var/forge-engine/ is used, and left where it was"

D="$(mkrepo d "" "$(pin_json "$ARCHIVE" "$S/dl/build/$JAR" archiveSha256=0000000000000000000000000000000000000000000000000000000000000000)")"
[ "$(run "$D")" = 1 ] || bad "a wrong archive hash passed"
grep -q 'not the pinned archive' "$S/last.log" || bad "a wrong archive hash: the reason"
[ ! -e "$D/var/forge-engine/$V" ] && no_part "$D" && [ ! -e "$D/var/forge-engine/fake-$V.tar.bz2.part" ] || bad "a wrong archive hash left files"
ok "a wrong archive sha256 fails, and leaves no install, no .part and no download"

E="$(mkrepo e "" "$(pin_json "$ARCHIVE" "$S/dl/build/$JAR" jarSha256=1111111111111111111111111111111111111111111111111111111111111111)")"
[ "$(run "$E")" = 1 ] || bad "a wrong jar hash passed"
grep -q "sha256 is .*, the pin says 1111" "$S/last.log" || bad "a wrong jar hash: the reason"
[ ! -e "$E/var/forge-engine/$V" ] && no_part "$E" || bad "a wrong jar hash left files"
ok "a wrong jar sha256 fails, and leaves no install and no .part"

M="$(mkrepo m "" "$(pin_json "$ARCHIVE" "$S/dl/build/$JAR" implementationVersion=9.9.9)")"
[ "$(run "$M")" = 1 ] || bad "a wrong manifest version passed"
grep -q "Implementation-Version $IMPL, the pin says 9.9.9" "$S/last.log" || bad "the manifest's continuation line was not joined, or the reason is missing"
ok "a manifest Implementation-Version (read across its continuation line) that is not the pin's fails"

NC="$(mkrepo noclass "" "$(pin_json "$S/dl-noclass/fake-$V.tar.bz2" "$S/dl-noclass/build/$JAR")")"
[ "$(run "$NC")" = 1 ] || bad "a jar without IGuiGame passed"
grep -q 'carries no forge.gui.interfaces.IGuiGame' "$S/last.log" || bad "a jar without IGuiGame: the reason"
ok "a jar that does not carry forge.gui.interfaces.IGuiGame fails, even with the pin's hashes"

mkdir -p "$S/dl-link"; cp -a "$S/dl/build" "$S/dl-link/"; ln -s "$S/elsewhere-target" "$S/dl-link/build/res/cardsfolder/link.txt"
tar -c -j -f "$S/dl-link/fake-$V.tar.bz2" -C "$S/dl-link/build" "$JAR" res build.txt LICENSE.txt
SL="$(mkrepo symlink "" "$(pin_json "$S/dl-link/fake-$V.tar.bz2" "$S/dl-link/build/$JAR")")"
[ "$(run "$SL")" = 1 ] || bad "an archive holding a symlink passed"
grep -q 'holds a symlink' "$S/last.log" && [ ! -e "$SL/var/forge-engine/$V" ] && no_part "$SL" || bad "an archive holding a symlink: the reason, or files left"
ok "an archive that holds a symlink is refused, even with the pin's hashes, and leaves nothing"

O="$(mkrepo offline)"
[ "$(run "$O" --no-download)" = 1 ] || bad "--no-download with no source passed"
grep -q -- '--no-download was given' "$S/last.log" || bad "--no-download: the reason"
ok "--no-download with no local source fails and says how to give it one"

F="$(mkrepo forge)"; mkdir -p "$F/var" "$HOME/forge/engines"; ln -s "$HOME/forge/engines" "$F/var/forge-engine"
[ "$(run "$F")" = 1 ] || bad "var/forge-engine linked into ~/forge was not refused"
grep -q 'refusing' "$S/last.log" || bad "the ~/forge refusal: the reason"
[ -z "$(ls -A "$HOME/forge/engines")" ] || bad "something was written under ~/forge"
G="$(mkrepo dotforge)"; mkdir -p "$HOME/.forge/v"; ln -s "$HOME/.forge/v" "$G/var"
[ "$(run "$G")" = 1 ] || bad "var/ linked into ~/.forge was not refused"
grep -q "under $HOME/.forge" "$S/last.log" || bad "the ~/.forge refusal: the reason"
[ -z "$(ls -A "$HOME/.forge/v")" ] || bad "something was written under ~/.forge"
H="$(mkrepo outside)"; mkdir -p "$H/var/forge-engine" "$S/elsewhere"; ln -s "$S/elsewhere" "$H/var/forge-engine/$V"
[ "$(run "$H")" = 1 ] || bad "var/forge-engine/<version> linked outside var/ was not refused"
grep -q 'points outside it' "$S/last.log" || bad "the outside-var/ refusal: the reason"
[ -z "$(ls -A "$S/elsewhere")" ] || bad "something was written outside var/"
[ "$(run "$H" --check)" = 1 ] || bad "--check followed a link outside var/"
ok "refused: var/forge-engine into ~/forge, var/ into ~/.forge, var/forge-engine/<version> outside var/ -- nothing written there"

L="$(mkrepo linked)"
[ "$(run "$L" --no-download --from "$A")" = 0 ] || bad "--from a verified checkout failed"
grep -q "from the verified copy in $A (hard links)" "$S/last.log" || bad "--from: not by hard links"
[ "$(stat -c %i "$L/var/forge-engine/$V/$JAR")" = "$(stat -c %i "$A/var/forge-engine/$V/$JAR")" ] || bad "--from: the jar is not the same inode"
[ "$(stat -c %i "$L/var/forge-engine/$V/.verified")" != "$(stat -c %i "$A/var/forge-engine/$V/.verified")" ] || bad "--from: .verified is shared with the source"
[ "$(run "$L" --check)" = 0 ] && [ "$(run "$A" --check)" = 0 ] || bad "--from: --check on either copy"
ok "source b: --from a verified checkout, by hard links (one inode), each with its own .verified"

"${GIT[@]}" -C "$A" worktree add -q "$S/a-wt" >/dev/null 2>&1 || bad "git worktree add"
[ "$(run "$S/a-wt" --no-download)" = 0 ] || bad "another worktree's verified copy was not found"
grep -q "from the verified copy in $A (hard links)" "$S/last.log" || bad "the worktree source's line"
[ "$(stat -c %i "$S/a-wt/var/forge-engine/$V/$JAR")" = "$(stat -c %i "$A/var/forge-engine/$V/$JAR")" ] || bad "the worktree copy is not the same inode"
ok "source b: another worktree of the repository, found by git worktree list, hard-linked"

P="$(mkrepo plain)"
[ "$(run "$P" --no-download --no-hardlink --from "$A")" = 0 ] || bad "--no-hardlink failed"
grep -q '(a plain copy)' "$S/last.log" || bad "--no-hardlink: not a plain copy"
[ "$(stat -c %i "$P/var/forge-engine/$V/$JAR")" != "$(stat -c %i "$A/var/forge-engine/$V/$JAR")" ] || bad "--no-hardlink: the same inode"
ok "source b: a plain copy where hard links are not wanted (or the filesystem refuses them)"

K="$S/k"; mkdir -p "$K/var/forge-engine"; cp -a "$A/var/forge-engine/$V" "$K/var/forge-engine/"
chmod u+w "$K/var/forge-engine/$V/$JAR"; printf 'x' >> "$K/var/forge-engine/$V/$JAR"
J="$(mkrepo skip)"
[ "$(run "$J" --from "$K")" = 0 ] || bad "a bad source was not skipped for the next one"
grep -q "not taking $K/var/forge-engine/$V" "$S/last.log" && grep -q 'from file://' "$S/last.log" || bad "the bad source's skip, then the download"
ok "a checkout whose jar is not the pin's is skipped, and the next source is used"

Q="$(mkrepo other "~/forge/forge-gui-desktop-2.0.14-jar-with-dependencies.jar")"
[ "$(run "$Q" --if-pinned)" = 0 ] && [ ! -s "$S/last.log" ] && [ ! -e "$Q/var" ] || bad "--if-pinned acted on a config.json that names another jar"
R="$(mkrepo override)"
[ "$(cd "$R" && FORGE_JAR=/elsewhere/y.jar ./tools/get-forge.sh --if-pinned > "$S/last.log" 2>&1; echo $?)" = 0 ] && [ ! -e "$R/var" ] \
  || bad "--if-pinned acted under a FORGE_JAR override"
[ "$(run "$R" --if-pinned --no-download --from "$A")" = 0 ] && grep -q 'installed and verified' "$S/last.log" || bad "--if-pinned did not act on the pinned config"
ok "--if-pinned: nothing when config.json names another jar or FORGE_JAR overrides it; the install when it names the pin"

T="$(mkrepo stale)"; mkdir -p "$T/var/forge-engine/$V.part/junk"
[ "$(run "$T" --no-download --from "$A")" = 0 ] && no_part "$T" && [ ! -e "$T/var/forge-engine/$V/junk" ] || bad "a stale .part was not replaced"
ok "a .part left by an interrupted run is removed, never moved into place"

mkdir -p "$S/outside-target"
LK="$S/linked-src"; mkdir -p "$LK/var/forge-engine"; cp -a "$A/var/forge-engine/$V" "$LK/var/forge-engine/"
chmod u+w "$LK/var/forge-engine/$V/res"; ln -s "$S/outside-target" "$LK/var/forge-engine/$V/res/evil"
LT="$(mkrepo link-taker)"
[ "$(run "$LT" --no-download --from "$LK")" = 1 ] || bad "a source holding a symlink was taken"
grep -q "not taking $LK/var/forge-engine/$V: it holds a symlink" "$S/last.log" || bad "a source holding a symlink: the reason"
[ ! -e "$LT/var/forge-engine/$V" ] || bad "a source holding a symlink left an install"
ok "a source checkout whose engine holds a symlink is never copied, even with a valid .verified"

IL="$(mkrepo installed-link)"
[ "$(run "$IL" --no-download --from "$A")" = 0 ] || bad "the install for the planted-link case"
chmod u+w "$IL/var/forge-engine/$V/res"; ln -s "$S/outside-target" "$IL/var/forge-engine/$V/res/evil"
[ "$(run "$IL" --check)" = 1 ] && grep -q 'holds a symlink' "$S/last.log" || bad "--check passed an installed tree holding a symlink"
[ "$(run "$IL" --no-download --from "$A")" = 0 ] && grep -q 'not the verified pin' "$S/last.log" \
  && [ ! -L "$IL/var/forge-engine/$V/res/evil" ] || bad "the quick path kept an installed tree holding a symlink"
ok "an installed tree with a planted symlink fails --check, and the next run replaces it"

DL="$(mkrepo deleted)"
[ "$(run "$DL" --no-download --from "$A")" = 0 ] || bad "the install for the deleted-file case"
chmod u+w "$DL/var/forge-engine/$V/res/cardsfolder"; rm -f "$DL/var/forge-engine/$V/res/cardsfolder/b.txt"
[ "$(run "$DL" --no-download --from "$A")" = 0 ] && grep -q 'not the verified pin (res/ holds 2 files, 3 were verified)' "$S/last.log" \
  || bad "the quick path called a tree with a res/ file deleted verified"
ok "the quick path counts res/: a deleted file is noticed and the tree replaced"

OV="$(mkrepo outside-var)"; mkdir -p "$S/not-a-checkout/var"; ln -s "$S/not-a-checkout/var" "$OV/var"
[ "$(run "$OV" --no-download --from "$A")" = 1 ] && grep -q 'neither inside this checkout' "$S/last.log" \
  && [ -z "$(ls -A "$S/not-a-checkout/var")" ] || bad "a var/ linked to a directory outside any checkout was written"
LN="$(mkrepo lane2)"; ln -s "$A/var" "$LN/var"
[ "$(run "$LN" --no-download)" = 0 ] && grep -q 'already verified' "$S/last.log" || bad "a lab lane's var/, a link to another checkout's, was refused"
ok "var/ may resolve only inside this checkout or to another checkout's var/ (a lab lane): an outside directory is refused"

# The fixtures are scratch: give them back (read-only files need no chmod for rm -f).
rm -rf "$S"
echo "get-forge-selftest: OK ($N cases)"

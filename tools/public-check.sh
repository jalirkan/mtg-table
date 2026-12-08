#!/usr/bin/env bash
# mtg-table — tools/public-check.sh: no tracked file names this machine, its owner's home or a personal address.
# Copyright (C) 2026 mtg-table contributors.
# SPDX-License-Identifier: GPL-3.0-or-later
#
# D516, D557.  The repository is public; D515's public-repo check found 93 tracked files naming the owner's home
# folder, and D516 made every live one machine-neutral (config.json's forgeJar is ~/forge/..., docs say ~/).
# This keeps it that way.  Every TRACKED text file (`git grep`: what `git ls-files` lists, never var/,
# never personal/, never an untracked or ignored file, never a binary) is searched for
#
#   on every machine alike (they depend on no machine):
#   /home/          an absolute Linux home-folder path: write ~/ or $HOME, or a repo-relative path
#   /Users/<x>/     an absolute macOS home-folder path (D557; no tracked file outside ALLOW had one)
#   @gmail.         a personal mail address (the commit history's author field is the owner's to keep, D516;
#                   a file's text is not)
#
#   and the running machine's own names, read here at run time and written nowhere:
#   its home folder's name ($HOME's last part; PUBLIC_CHECK_USER overrides it) and its host name (`hostname`;
#                   PUBLIC_CHECK_HOST), each as a substring ignoring case -- unless the name is in ORDINARY below.
#                   GitHub's runners are the account `runner`, an ordinary word here (the lab runner,
#                   tools/runner.sh): banning it failed CI on 1,360 innocent lines (D557).
#
# So the owner's own names are guarded where the owner's machine runs this -- the gate's step 2c, which every merge
# to main passes -- and CI guards only the machine-free shapes plus its own runner's names.  That is the weaker guard
# on CI, accepted in D557: a committed description of the owner's names (hashes) was tried and rejected, because it
# matched less than this substring search and its committed salt made it a checker for guesses of a name the
# repository never spells.
#
# and exits 1 with the file:line of every hit.  A tracked SYMLINK (mode 120000) is checked too, by its committed
# target (`git cat-file` on its blob, which `git grep` never reads), against the same strings, printed as
# path:symlink:target -- a lane that committed web/node_modules as a link to the main checkout's (D527's review)
# published a home path that way.  /mnt/e/ is ALLOWED: config.json's labArchiveRoot names the
# lab's archive drive (`/mnt/e/forgecoach-archive`, tools/lab/archive.py's setting), a mount point that says nothing about anyone's home
# and that tools/lab/ reads as configuration; ~/ cannot stand in for it.
#
# Every exemption is a repo-relative PATH in ALLOW, with its reason.  The list is meant to stay short: a new
# entry is a decision, not a formality.  Prefer rewording a sentence so it no longer spells the string.
#
#   ./tools/public-check.sh              check this checkout (about 0.1 s)
#   ./tools/public-check.sh --selftest   plant each banned string in a scratch repository under var/ and
#                                        require a hit for each, the allowed paths quiet and a clean tree passing
#
# The gate runs both as step 2c; CI's `redaction` job runs both too.

set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

BANNED_FIXED=('/home/' '@gmail.')
BANNED_RE=('/Users/[^/[:space:]]+/')

# The running machine's names that are NOT banned: account or host names of shared machines that are ordinary
# words of this repository.  A name here is a decision (D557).
ORDINARY=(
  "runner	GitHub Actions' account (its home is the runner's): the lab runner, tools/runner.sh, is a word of this repository"
  "root	a container's account, and a word"
)
ordinary() {
  local spec
  for spec in "${ORDINARY[@]}"; do [ "${1,,}" = "${spec%%	*}" ] && return 0; done
  return 1
}

# path <TAB> reason.  Repo-relative paths, never a bare file name.
ALLOW=(
  "tools/public-check.sh	this file: it spells the path and address shapes it bans"
  "web/test/lab-runner.test.ts	planted leaks: the lab runner's public status must scrub a home path, and these fixtures are the proof that it does (a made-up home-folder name since D557, so the running machine's names are checked here too)"
  "tools/atlas/tests/test_atlas.py	planted leaks: the dataset release's scrub check must fail on a home path and a personal address, and these plants are the proof that it does"
)

# check DIR -- print every hit as file:line:text, return 1 when there is one
check() {
  local dir="$1" host spec user
  local -a fixed=() re=() names=() excl=()
  for spec in "${BANNED_FIXED[@]}"; do fixed+=(-e "$spec"); done
  for spec in "${BANNED_RE[@]}"; do re+=(-e "$spec"); done
  user="${PUBLIC_CHECK_USER:-$(basename "${HOME:-/}")}"
  if [ "${#user}" -ge 4 ] && ! ordinary "$user"; then names+=(-e "$user"); fi
  host="${PUBLIC_CHECK_HOST:-$(hostname 2>/dev/null || true)}"
  if [ "${#host}" -ge 6 ] && [ "${host,,}" != "localhost" ] && ! ordinary "$host"; then names+=(-e "$host"); fi
  for spec in "${ALLOW[@]}"; do excl+=(":(exclude)${spec%%	*}"); done
  excl+=(':(exclude)var/' ':(exclude)personal/')
  local hits=0 out
  # the shapes, everywhere but ALLOW
  out="$( { git -C "$dir" grep -I -n -F "${fixed[@]}" -- . "${excl[@]}"; git -C "$dir" grep -I -n -E "${re[@]}" -- . "${excl[@]}"; } | sort -u || true)"
  if [ -n "$out" ]; then printf '%s\n' "$out"; hits=1; fi
  # the running machine's names, ignoring case, everywhere but this file (ALLOW's fixtures carry made-up names)
  if [ "${#names[@]}" -gt 0 ]; then
    out="$(git -C "$dir" grep -I -n -i -F "${names[@]}" -- . ':(exclude)tools/public-check.sh' ':(exclude)var/' ':(exclude)personal/' || true)"
    if [ -n "$out" ]; then printf '%s\n' "$out"; hits=1; fi
  fi
  # symlinks: git grep reads none of them; their committed targets, the same strings
  local mode sha stage path target
  while IFS=$' \t' read -r mode sha stage path; do
    case "$path" in var/*|personal/*) continue ;; esac
    target="$(git -C "$dir" cat-file -p "$sha")"
    if printf '%s\n' "$target" | grep -q -F "${fixed[@]}" \
        || printf '%s\n' "$target" | grep -q -E "${re[@]}" \
        || { [ "${#names[@]}" -gt 0 ] && printf '%s\n' "$target" | grep -q -i -F "${names[@]}"; }; then
      printf '%s:symlink:%s\n' "$path" "$target"; hits=1
    fi
  done < <(git -C "$dir" ls-files -s | grep '^120000' || true)
  return "$hits"
}

selftest() {
  local s="$REPO_ROOT/var/public-check-selftest" fails=0 out f
  rm -rf "$s"
  mkdir -p "$s/docs" "$s/web/test" "$s/var" "$s/img"
  git -C "$s" init -q
  printf 'clean text, ~/forge and $HOME/code and /mnt/e/forgecoach-archive and /Users/ alone\n' > "$s/docs/clean.md"
  git -C "$s" add -A
  if ! check "$s" >/dev/null; then echo "SELFTEST FAIL: a clean tree (~/, \$HOME, /mnt/e/, a bare /Users/) was flagged"; fails=1; fi
  printf 'see /home/someone/x\n' > "$s/docs/a.md"
  printf 'the folder test-user-7\n' > "$s/docs/b.md"
  printf 'mail someone@gmail.com\n' > "$s/docs/c.md"
  printf 'built on Test-Host-Name-7\n' > "$s/docs/d.md"
  printf 'a mac at /Users/someone/code\n' > "$s/docs/e.md"
  printf 'glued: xTEST-USER-72 and test-host-name-7.local\n' > "$s/docs/f.md"   # substring, any case
  printf 'planted /home/x\nplanted test-user-7\n' > "$s/web/test/lab-runner.test.ts"   # an allowed path: line 1 quiet, line 2 (the machine's name) caught
  printf '/home/x\n' > "$s/var/untracked-anyway.txt"                 # var/ is never read
  printf '\0/home/binary\n' > "$s/img/x.jpg"                         # a binary is never read
  ln -s /home/someone/node_modules "$s/docs/link"                     # a symlink's target: caught
  ln -s ../../test-user-7/x "$s/docs/name-link"                       # a symlink naming the machine's user: caught
  ln -s ../img/x.jpg "$s/docs/rel-link"                               # a repo-relative symlink: quiet
  # D557: GitHub's account is `runner`; the lab runner is a word of this repository and must stay one
  printf "the runner's journal, tools/runner.sh and the Runner\n" > "$s/docs/r.md"
  git -C "$s" add docs web img
  git -C "$s" add -f var/untracked-anyway.txt
  out="$(PUBLIC_CHECK_HOST=test-host-name-7 PUBLIC_CHECK_USER=test-user-7 check "$s" || true)"
  for f in docs/a.md:1 docs/b.md:1 docs/c.md:1 docs/d.md:1 docs/e.md:1 docs/f.md:1 docs/link:symlink docs/name-link:symlink web/test/lab-runner.test.ts:2; do
    case "$out" in *"$f:"*) ;; *) echo "SELFTEST FAIL: no hit for $f"; fails=1 ;; esac
  done
  for f in web/test/lab-runner.test.ts:1 var/untracked-anyway.txt img/x.jpg docs/clean.md docs/rel-link docs/r.md; do
    case "$out" in *"$f:"*) echo "SELFTEST FAIL: a hit for $f, which must stay quiet"; fails=1 ;; esac
  done
  # CI's own machine: HOME the runner's, USER=runner, a host name of its own -- `runner` is no finding there
  out="$(HOME=/home/runner USER=runner PUBLIC_CHECK_USER='' PUBLIC_CHECK_HOST=runnervm-ci-0 check "$s" || true)"
  case "$out" in *"docs/r.md:"*) echo "SELFTEST FAIL: HOME=/home/runner made the word 'runner' a finding"; fails=1 ;; esac
  case "$out" in *"docs/a.md:1"*) ;; *) echo "SELFTEST FAIL: on CI's machine a home path was not caught"; fails=1 ;; esac
  rm -rf "$s"
  if [ "$fails" = 0 ]; then echo "public-check selftest: OK (9 plants caught: a Linux and a macOS home path, an address, the machine's user and host in any case and glued, 2 symlink targets, the machine's name in an allowed file; an allowed path, var/, a binary, a clean file, a relative symlink and 'runner' -- also with HOME=/home/runner -- quiet)"; fi
  return "$fails"
}

case "${1:-}" in
  --selftest) selftest ;;
  "")
    if out="$(check "$REPO_ROOT")"; then
      echo "public-check: OK -- no tracked file or symlink target names a home folder, this machine or a personal address (${#ALLOW[@]} allowed paths)"
    else
      printf '%s\n' "$out"
      echo "public-check: FAILED -- $(printf '%s\n' "$out" | wc -l) line(s) above name a home folder, this machine or a personal address; write ~/ or \$HOME, or reword (D516)" >&2
      exit 1
    fi
    ;;
  *) echo "usage: tools/public-check.sh [--selftest]" >&2; exit 2 ;;
esac

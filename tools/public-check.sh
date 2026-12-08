#!/usr/bin/env bash
# mtg-table — tools/public-check.sh: no tracked file names this machine, its owner's home or a personal address.
# Copyright (C) 2026 mtg-table contributors.
# SPDX-License-Identifier: GPL-3.0-or-later
#
# D516.  The repository is public; D515's public-repo check found 93 tracked files naming the owner's home
# folder, and D516 made every live one machine-neutral (config.json's forgeJar is ~/forge/..., docs say ~/).
# This keeps it that way.  Every TRACKED text file (`git grep`: what `git ls-files` lists, never var/,
# never personal/, never an untracked or ignored file, never a binary) is searched for
#
#   /home/          an absolute home-folder path: write ~/ or $HOME, or a repo-relative path
#   @gmail.         a personal mail address (the commit history's author field is the owner's to keep, D516;
#                   a file's text is not)
#   the names in tools/public-check-names.txt -- the owner's home-folder name and the PC's host name, each a
#                   salted sha256 and never the name (D557), found as a word or a run of a word's parts by
#                   tools/public-check-names.mjs: a fixed, committed description, so this PC and GitHub's runners
#                   give one verdict on one tree
#   and, on top, the running machine's own home-folder name ($HOME's last part; PUBLIC_CHECK_USER overrides it)
#                   and host name (`hostname`; PUBLIC_CHECK_HOST), so a contributor's machine bans its own --
#                   unless the name is in ORDINARY below: GitHub's runners are the account `runner`, an ordinary
#                   word here (the lab runner, tools/runner.sh), and banning it failed CI on 1,360 innocent lines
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

# The running machine's own names are banned too, on top of the list -- except these, which are account or
# host names of shared machines and ordinary words of this repository.  A name here is a decision (D557).
ORDINARY=(
  "runner	GitHub Actions' account (HOME=/home/runner): the lab runner, tools/runner.sh, is a word of this repository"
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
  "web/test/lab-runner.test.ts	planted leaks: the lab runner's public status must scrub a home path, the owner's home-folder name and the owner's name, and these fixtures are the proof that it does"
  "tools/atlas/tests/test_atlas.py	planted leaks: the dataset release's scrub check must fail on a home path and a personal address, and these plants are the proof that it does"
)

# check DIR -- print every hit as file:line:text, return 1 when there is one
check() {
  local dir="$1" host spec user
  local -a args=() excl=() plain=()
  for spec in "${BANNED_FIXED[@]}"; do args+=(-e "$spec"); done
  user="${PUBLIC_CHECK_USER:-$(basename "${HOME:-/}")}"
  if [ "${#user}" -ge 4 ] && ! ordinary "$user"; then args+=(-e "$user"); fi
  for spec in "${ALLOW[@]}"; do excl+=(":(exclude)${spec%%	*}"); plain+=("${spec%%	*}"); done
  excl+=(':(exclude)var/' ':(exclude)personal/')
  local hits=0 out
  out="$(git -C "$dir" grep -I -n -F "${args[@]}" -- . "${excl[@]}" || true)"
  if [ -n "$out" ]; then printf '%s\n' "$out"; hits=1; fi
  # the owner's names, hashed (D557): what the check refuses on every machine, in tracked text files and symlink
  # targets alike (PUBLIC_CHECK_NAMES points the selftest at a planted list); exit 1 is a hit, anything else a fault
  local rc=0
  node "$REPO_ROOT/tools/public-check-names.mjs" check "$dir" "${PUBLIC_CHECK_NAMES:-$REPO_ROOT/tools/public-check-names.txt}" "${plain[@]}" var/ personal/ || rc=$?
  case "$rc" in 0) ;; 1) hits=1 ;; *) echo "public-check: tools/public-check-names.mjs failed (exit $rc)" >&2; return 2 ;; esac
  host="${PUBLIC_CHECK_HOST:-$(hostname 2>/dev/null || true)}"
  if ordinary "$host"; then host=""; fi
  if [ "${#host}" -ge 6 ] && [ "${host,,}" != "localhost" ]; then
    out="$(git -C "$dir" grep -I -n -i -F -e "$host" -- . "${excl[@]}" || true)"
    if [ -n "$out" ]; then printf '%s\n' "$out"; hits=1; fi
  fi
  # symlinks: git grep reads none of them; their committed targets, the same strings (the host name ignoring case)
  local mode sha stage path target
  while IFS=$' \t' read -r mode sha stage path; do
    case "$path" in var/*|personal/*) continue ;; esac
    target="$(git -C "$dir" cat-file -p "$sha")"
    if printf '%s\n' "$target" | grep -q -F "${args[@]}" \
        || { [ "${#host}" -ge 6 ] && [ "${host,,}" != "localhost" ] && printf '%s\n' "$target" | grep -q -i -F -e "$host"; }; then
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
  printf 'clean text, ~/forge and $HOME/code and /mnt/e/forgecoach-archive\n' > "$s/docs/clean.md"
  git -C "$s" add -A
  if ! check "$s" >/dev/null; then echo "SELFTEST FAIL: a clean tree (~/, \$HOME, /mnt/e/) was flagged"; fails=1; fi
  printf 'see /home/someone/x\n' > "$s/docs/a.md"
  printf 'the folder test-user-7\n' > "$s/docs/b.md"
  printf 'mail someone@gmail.com\n' > "$s/docs/c.md"
  printf 'built on Test-Host-Name-7\n' > "$s/docs/d.md"
  printf 'planted /home/x\n' > "$s/web/test/lab-runner.test.ts"     # an allowed path: quiet
  printf '/home/x\n' > "$s/var/untracked-anyway.txt"                 # var/ is never read
  printf '\0/home/binary\n' > "$s/img/x.jpg"                         # a binary is never read
  ln -s /home/someone/node_modules "$s/docs/link"                     # a symlink's target: caught
  ln -s ../img/x.jpg "$s/docs/rel-link"                               # a repo-relative symlink: quiet
  git -C "$s" add docs web img
  git -C "$s" add -f var/untracked-anyway.txt
  # D557: the hashed list.  A planted list names plant-home-9 and plant-host-x-9 by their hashes alone; each is
  # caught where a path, a scratchpad folder, a host and a symlink spell it, and a longer word is not it.
  node "$REPO_ROOT/tools/public-check-names.mjs" hash plant-home-9 | sed 's/$/ home planted/' > "$s/names.txt"
  node "$REPO_ROOT/tools/public-check-names.mjs" hash plant-host-x-9 | sed 's/$/ host planted/' >> "$s/names.txt"
  printf 'a scratchpad at /tmp/s/-home-Plant-Home-9-code-mtg/x\n' > "$s/docs/e.md"
  printf 'ssh plant-host-x-9.local\n' > "$s/docs/f.md"
  printf 'plant-home-90 and plant-host-x-91 are other words\n' > "$s/docs/g.md"
  ln -s ../../plant-home-9/x "$s/docs/hash-link"
  # D557: GitHub's account is `runner`; the lab runner is a word of this repository and must stay one
  printf "the runner's journal, tools/runner.sh and the runner\n" > "$s/docs/r.md"
  git -C "$s" add docs web img
  git -C "$s" add -f var/untracked-anyway.txt
  out="$(PUBLIC_CHECK_NAMES="$s/names.txt" PUBLIC_CHECK_HOST=test-host-name-7 PUBLIC_CHECK_USER=test-user-7 check "$s" || true)"
  for f in docs/a.md:1 docs/b.md:1 docs/c.md:1 docs/d.md:1 docs/link:symlink docs/e.md:1 docs/f.md:1 docs/hash-link:symlink; do
    case "$out" in *"$f:"*) ;; *) echo "SELFTEST FAIL: no hit for $f"; fails=1 ;; esac
  done
  for f in web/test/lab-runner.test.ts var/untracked-anyway.txt img/x.jpg docs/clean.md docs/rel-link docs/g.md docs/r.md; do
    case "$out" in *"$f:"*) echo "SELFTEST FAIL: a hit for $f, which must stay quiet"; fails=1 ;; esac
  done
  # CI's own machine: HOME=/home/runner, USER=runner, a host name of its own -- `runner` is no finding there either
  out="$(PUBLIC_CHECK_NAMES="$s/names.txt" HOME=/home/runner USER=runner PUBLIC_CHECK_USER='' PUBLIC_CHECK_HOST=runnervm-ci-0 check "$s" || true)"
  case "$out" in *"docs/r.md:"*) echo "SELFTEST FAIL: HOME=/home/runner made the word 'runner' a finding"; fails=1 ;; esac
  case "$out" in *"docs/e.md:1"*) ;; *) echo "SELFTEST FAIL: on CI's machine the hashed home name was not caught"; fails=1 ;; esac
  # the committed list: it parses, and names a home folder and a host
  if ! grep -Eq '^sha256:[0-9a-f]{64} home ' "$REPO_ROOT/tools/public-check-names.txt" \
      || ! grep -Eq '^sha256:[0-9a-f]{64} host ' "$REPO_ROOT/tools/public-check-names.txt"; then
    echo "SELFTEST FAIL: tools/public-check-names.txt names no home folder or no host"; fails=1
  fi
  rm -rf "$s"
  if [ "$fails" = 0 ]; then echo "public-check selftest: OK (8 plants caught, 3 of them by hash alone and 2 symlink targets; an allowed path, var/, a binary, a clean file, a relative symlink, a longer word and 'runner' -- also with HOME=/home/runner -- quiet)"; fi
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

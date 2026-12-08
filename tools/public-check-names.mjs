#!/usr/bin/env node
// mtg-table — tools/public-check-names.mjs: the public check's hashed half (D557).
// Copyright (C) 2026 mtg-table contributors.
// SPDX-License-Identifier: GPL-3.0-or-later
//
// tools/public-check.sh bans the owner's home-folder name and this PC's host name.  It used to read them from the
// machine running it ($HOME, `hostname`), which on GitHub's runners is the account `runner` -- an ordinary word of
// this repository (the lab runner, tools/runner.sh) -- so CI failed on 1,360 innocent lines while this PC passed.
// What the check refuses is now a FIXED, COMMITTED description: tools/public-check-names.txt holds a salted sha256 of
// each name, never the name, so the same tree gets the same verdict on every machine and the list publishes nothing a
// reader can grep for.
//
// How a name is found.  Every tracked text file is lower-cased and cut into words -- runs of [a-z0-9] joined by '.',
// '_' or '-' -- and every contiguous run of up to MAX_PARTS of a word's parts, with its own separators, is hashed and
// looked up: so a home path's `<name>/x`, `-home-<name>-code-x` (a scratchpad folder), `<name>.local` and `<host>-ssh`
// are all found, the way a path, a host or an address spells a name.  A name glued to other letters (`x<name>y`) is
// not; the fixed shapes the shell half greps for (a home-folder path, a mail domain) do not depend on this.
//
//   node tools/public-check-names.mjs check <repo> <names.txt> [<excluded path prefix>...]
//        every hit as file:line:text (symlink targets as path:symlink:target); exit 1 on a hit, 0 when clean
//   node tools/public-check-names.mjs hash <word>
//        the line to add to a names file for <word> (lower-cased first)
//
// Run by tools/public-check.sh; not meant to be run alone.

import { createHash } from 'node:crypto';
import { execFileSync } from 'node:child_process';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';

const SALT = 'mtg-table public-check v1\0';
const MAX_PARTS = 8;   // this PC's host name is seven parts; `hash` refuses a name the matcher could not find
const MIN_LEN = 4;
const WORD = /[a-z0-9]+(?:[._-][a-z0-9]+)*/g;

const hashOf = (s) => createHash('sha256').update(SALT + s.toLowerCase()).digest('hex');

function readNames(file) {
  const set = new Set();
  for (const raw of readFileSync(file, 'utf8').split('\n')) {
    const line = raw.trim();
    if (!line || line.startsWith('#')) continue;
    const m = /^sha256:([0-9a-f]{64})\s+(\S+)/.exec(line);
    if (!m) throw new Error(`${file}: not a 'sha256:<hex> <kind> ...' line: ${line}`);
    set.add(m[1]);
  }
  if (set.size === 0) throw new Error(`${file}: no names`);
  return set;
}

/** Does this lower-cased text hold a banned name as a word run?  `seen` memoises every word already looked at. */
function makeMatcher(names) {
  const seen = new Map();
  const wordHits = (w) => {
    let r = seen.get(w);
    if (r !== undefined) return r;
    r = false;
    const parts = [];
    const re = /[a-z0-9]+/g;
    let m;
    while ((m = re.exec(w))) parts.push([m.index, m.index + m[0].length]);
    for (let i = 0; i < parts.length && !r; i++) {
      for (let j = i; j < parts.length && j < i + MAX_PARTS; j++) {
        const s = w.slice(parts[i][0], parts[j][1]);
        if (s.length >= MIN_LEN && /[a-z]/.test(s) && names.has(hashOf(s))) { r = true; break; }
      }
    }
    seen.set(w, r);
    return r;
  };
  return (text) => {
    const lower = text.toLowerCase();
    WORD.lastIndex = 0;
    let m;
    while ((m = WORD.exec(lower))) if (wordHits(m[0])) return true;
    return false;
  };
}

function check(repo, namesFile, excluded) {
  const hits = readNames(namesFile);
  const holds = makeMatcher(hits);
  const out = [];
  const isExcluded = (p) => excluded.some((e) => (e.endsWith('/') ? p.startsWith(e) : p === e));
  const listing = execFileSync('git', ['-C', repo, 'ls-files', '-s', '-z'], { encoding: 'utf8', maxBuffer: 1 << 28 });
  for (const entry of listing.split('\0')) {
    if (!entry) continue;
    const m = /^(\d+) ([0-9a-f]+) \d+\t(.*)$/s.exec(entry);
    if (!m) continue;
    const [, mode, sha, path] = m;
    if (isExcluded(path)) continue;
    if (mode === '120000') {
      const target = execFileSync('git', ['-C', repo, 'cat-file', '-p', sha], { encoding: 'utf8' });
      if (holds(target)) out.push(`${path}:symlink:${target}`);
      continue;
    }
    if (mode === '160000') continue;   // a submodule: no content here
    let buf;
    try { buf = readFileSync(join(repo, path)); } catch { continue; }   // deleted in the worktree: nothing to publish from it
    if (buf.subarray(0, 8000).includes(0)) continue;                  // binary, as git grep -I decides
    const text = buf.toString('utf8');
    if (!holds(text)) continue;
    text.split('\n').forEach((line, i) => { if (holds(line)) out.push(`${path}:${i + 1}:${line}`); });
  }
  if (out.length) process.stdout.write(out.join('\n') + '\n');
  return out.length ? 1 : 0;
}

const [cmd, ...args] = process.argv.slice(2);
if (cmd === 'check' && args.length >= 2) process.exit(check(args[0], args[1], args.slice(2)));
else if (cmd === 'hash' && args.length === 1) {
  const w = args[0].toLowerCase();
  const parts = w.match(/[a-z0-9]+/g) ?? [];
  if (!new RegExp(`^${WORD.source}$`).test(w) || w.length < MIN_LEN || !/[a-z]/.test(w) || parts.length > MAX_PARTS) {
    console.error(`public-check-names: '${args[0]}' is not a word the check can find (letters and digits joined by . _ -, at least ${MIN_LEN} characters, at most ${MAX_PARTS} parts)`);
    process.exit(2);
  }
  console.log(`sha256:${hashOf(w)}`);
}
else { console.error('usage: public-check-names.mjs check <repo> <names.txt> [excluded...] | hash <word>'); process.exit(2); }

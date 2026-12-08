/*
 * mtg-table — web/test/corpus.ts: the two committed corpora (D555).
 * Copyright (C) 2026 mtg-table contributors.
 * SPDX-License-Identifier: GPL-3.0-or-later
 *
 * `fixtures/games/` is the LIVING corpus: Forge 2.0.16's recordings (the pinned
 * engine), re-recorded when the engine moves.  Everything that sweeps the corpus
 * or compares against the engine reads it.
 *
 * `fixtures/games-2.0.14/` is the FROZEN corpus: the 22 recordings as they were
 * on Forge 2.0.14, byte for byte, never re-recorded and never added to.  It is
 * read only by the tests that pin PARTICULAR frames or games (a frame number, a
 * card at a moment, a digest of a film over those games); they reach it through
 * `frozen()` below, so this file is the one place that says where it is.  A test
 * moved off it onto the living corpus is progress.
 */

import { readdirSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

/** `fixtures/`, the root every test's `FIXTURES` already names. */
export const FIXTURES_ROOT = fileURLToPath(new URL('../../fixtures/', import.meta.url));

/** The frozen corpus's directory name under `fixtures/`. */
export const FROZEN_DIR = 'games-2.0.14';

/**
 * A fixture path relative to `fixtures/` (`games/g1.jsonl`, or `games/g1.jsonl@316`
 * for the tests that name a frame) re-pointed at the frozen corpus.  Anything not
 * under `games/` is returned as it is.
 */
export function frozen(rel: string): string {
  return rel.startsWith('games/') ? `${FROZEN_DIR}/${rel.slice('games/'.length)}` : rel;
}

/**
 * `fixtures/pinned/`: a root whose `games/` is the frozen corpus (a symlink to
 * `../games-2.0.14`) and whose `synthetic/` is the real one.  A frame-pinning test
 * file sets its `FIXTURES` to this instead of `fixtures/`, and changes nothing else:
 * its `games/…` names, labels and pinned frames read exactly as they did.
 */
export const PINNED_FIXTURES = `${FIXTURES_ROOT}pinned/`;

/** The frozen corpus's absolute directory, with a trailing slash. */
export const FROZEN_GAMES = `${FIXTURES_ROOT}${FROZEN_DIR}/`;

/**
 * The absolute path a frame-pinning test reads for a fixture path relative to
 * `fixtures/` (a directory like `games/` or a file like `games/g1.jsonl`): the
 * frozen corpus for `games/`, `fixtures/<rel>` for anything else.  The test keeps
 * naming its files `games/…`, so its labels and its pinned frames read as before.
 */
export function pinned(rel: string): string {
  return FIXTURES_ROOT + frozen(rel);
}

/** Which corpus a swept file belongs to. */
export type Corpus = 'frozen' | 'living';

/** One recording of a sweep over both corpora. */
export interface CorpusFile {
  corpus: Corpus;
  /** Absolute path. */
  path: string;
  /** `games/<name>` or `synthetic/<name>`, as the frame-pinning tests name files. */
  rel: string;
  /** `<corpus>:<rel>`, for assertion messages. */
  label: string;
}

/**
 * The recordings of BOTH corpora (D555, the skeptic's item 1): the frozen 2.0.14
 * `games/` and the living 2.0.16 `games/`, plus `synthetic/` once (with the frozen
 * pass, as the frame-pinning tests had it).  For the sweeps that must hold on
 * every frame a client is sent -- the hidden-information sweeps and the
 * every-frame-does-not-throw sweeps -- so the arena is tested on what the engine
 * sends today as well as on the frozen games.  Frame-pinned tests do not use it.
 */
export function bothCorpora(dirs: readonly string[] = ['games/', 'synthetic/']): CorpusFile[] {
  const out: CorpusFile[] = [];
  for (const corpus of ['frozen', 'living'] as const) {
    for (const dir of dirs) {
      if (corpus === 'living' && dir !== 'games/') continue;
      const root = corpus === 'frozen' ? pinned(dir) : FIXTURES_ROOT + dir;
      for (const name of readdirSync(root).filter((n) => n.endsWith('.jsonl')).sort()) {
        out.push({ corpus, path: root + name, rel: dir + name, label: `${corpus}:${dir}${name}` });
      }
    }
  }
  return out;
}

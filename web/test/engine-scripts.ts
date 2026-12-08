/*
 * mtg-table — web/test/engine-scripts.ts: Forge's card scripts, for the few web tests that need the engine (D557).
 * SPDX-License-Identifier: GPL-3.0-or-later
 *
 * A test that reads Forge's card scripts imports this file and asks `engineSkip` whether it may run.  Three places
 * run the web tests, and each gets a definite answer:
 *
 *  - CI's `web` job has no engine (it is the fast, engine-free half): the test SKIPS, saying why and where it runs;
 *  - CI's `bridge` job installs the pinned engine (tools/get-forge.sh, D556) and runs every file that imports this one
 *    with MTGTABLE_REQUIRE_ENGINE=1, where a missing engine FAILS instead of skipping;
 *  - the gate (tools/check-all.sh step 13) installs the engine before its first job and sets the same variable, so on
 *    the owner's PC every one of them runs, always.
 *
 * web/test/engine-tests-ci.test.ts holds the workflow to that: every importer of this file is named in the bridge
 * job's engine step, that step requires the engine, and the gate's node half sets the variable.
 */

import { existsSync } from 'node:fs';
import { join } from 'node:path';

import { defaultScriptsZip } from '../../tools/cubelab/deckcensus.ts';

/** Set by CI's bridge job and the gate: a missing engine is a failure, never a skip. */
export const ENGINE_REQUIRED = process.env.MTGTABLE_REQUIRE_ENGINE === '1';

/** The engine's card-script zip: beside $FORGE_JAR or config.json's forgeJar (the pin), else forge-home/res's; null when neither exists. */
export function engineScriptsZip(repo: string): string | null {
  let pinned: string | null = null;
  try { pinned = defaultScriptsZip(repo); } catch { pinned = null; }
  if (pinned && existsSync(pinned)) return pinned;
  const home = join(repo, 'forge-home', 'res', 'cardsfolder', 'cardsfolder.zip');
  return existsSync(home) ? home : null;
}

/**
 * false when the engine's resources are here (run the test); else the reason to skip it -- or, when
 * MTGTABLE_REQUIRE_ENGINE=1, an Error thrown, because there a skip would hide the only run the test gets.
 */
export function engineSkip(present: boolean, what: string): string | false {
  if (present) return false;
  if (ENGINE_REQUIRED) throw new Error(`${what}: MTGTABLE_REQUIRE_ENGINE=1 and no Forge card scripts here -- run ./tools/get-forge.sh and ./tools/make-forge-home.sh (D556, D557)`);
  return `${what}: no Forge card scripts (the pinned engine is not installed: ./tools/get-forge.sh); CI's bridge job runs it with the engine (D557)`;
}

/*
 * mtg-table — web/test/engine-note.ts: the last line of `npm test`'s node half when the engine's tests were skipped (D557).
 * SPDX-License-Identifier: GPL-3.0-or-later
 *
 * The web tests that read Forge's card scripts (every importer of ./engine-scripts.ts) skip where the engine is not
 * installed, each with its reason -- but among two thousand results a skip is easy to miss.  node's test runner has
 * no hook a test file can use to add a line to the run's own summary (each file runs in a child process, and a
 * reporter would have to replace `spec`), so package.json runs this after `node --test`: one loud line when the
 * scripts are absent, nothing when they are here.
 */

import { existsSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';

import { engineScriptsZip } from './engine-scripts.ts';

const REPO = fileURLToPath(new URL('../../', import.meta.url));
const pinned = engineScriptsZip(REPO);
const home = existsSync(join(REPO, 'forge-home', 'res', 'cardsfolder', 'cardsfolder.zip'));
const missing = [pinned ? null : 'the pinned engine (./tools/get-forge.sh)', home ? null : 'forge-home/res (./tools/make-forge-home.sh)'].filter(Boolean);
if (missing.length) {
  console.log(`\n*** ENGINE TESTS SKIPPED: this checkout lacks ${missing.join(' and ')}, so the web tests that read Forge's card scripts`
    + ` (the deck census, LAB_DATA_DIR's lab job, the workshop's engine facts) were skipped above.  Install them and run again,`
    + ` or set MTGTABLE_REQUIRE_ENGINE=1 to make a skip a failure; CI runs them in its bridge job (D557). ***\n`);
}

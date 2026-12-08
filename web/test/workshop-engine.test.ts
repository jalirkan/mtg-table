/*
 * mtg-table — web/test/workshop-engine.test.ts
 * SPDX-License-Identifier: GPL-3.0-or-later
 *
 * The workshop catalog's engine facts (web/src/workshop/catalog.json's `engine` cards) are what the engine's own
 * card scripts say, read again from forge-home/res (tools/make-forge-home.sh links it to the pinned engine's res/).
 * Moved out of workshop.test.ts (D557) so that it imports nothing but the catalog and its fact reader: CI's
 * `bridge` job, which installs the engine and has no web/node_modules, runs it with MTGTABLE_REQUIRE_ENGINE=1;
 * CI's `web` job, which has no engine, skips it and says so (./engine-scripts.ts).
 */

import assert from 'node:assert/strict';
import { test } from 'node:test';
import { fileURLToPath } from 'node:url';

import catalogJson from '../src/workshop/catalog.json' with { type: 'json' };
import { factsFromScript, type CardFacts } from '../src/workshop/catalogBuild.ts';
import { openForgeScripts } from '../../tools/forge-scripts.ts';
import { engineSkip } from './engine-scripts.ts';

const scripts = openForgeScripts(fileURLToPath(new URL('../../forge-home/res/cardsfolder/cardsfolder.zip', import.meta.url)));
const skip = engineSkip(scripts !== null, 'workshop engine facts (forge-home/res: ./tools/make-forge-home.sh)');

test('workshop: the engine facts are the engine’s card scripts, read again wherever the engine’s resources are', { skip }, () => {
  assert.ok(scripts !== null);
  const committed = catalogJson as unknown as { engine: string[]; cards: Record<string, CardFacts> };
  assert.ok(committed.engine.length > 0, 'catalog.json names engine cards');
  for (const name of committed.engine) {
    const script = scripts.scriptOf(name);
    assert.ok(script !== null, `${name}: no script in ${scripts.path}`);
    assert.deepEqual(factsFromScript(script), committed.cards[name], `${name}: catalog.json's engine facts are not the script's — run node tools/build-workshop-catalog.ts`);
  }
});

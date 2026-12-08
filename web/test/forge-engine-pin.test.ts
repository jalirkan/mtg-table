/*
 * mtg-table — web/test/forge-engine-pin.test.ts
 * SPDX-License-Identifier: GPL-3.0-or-later
 *
 * **tools/forge-engine.json is the one source of the engine pin** (D556). It
 * names one official Forge release -- its version, its manifest's
 * Implementation-Version, the release asset's URL, the archive's and the jar's
 * bytes and sha256 -- and `tools/get-forge.sh` installs it under
 * `var/forge-engine/<version>/`, `tools/check-forge.sh` asserts it, and CI reads
 * it. Held here, with no engine and no network:
 *
 *  - the pin is whole and names an official release: a `forge-<version>` tag on
 *    Card-Forge/forge, never `daily-snapshots` (D109, D110), and its jar name,
 *    manifest version and digests have the shapes the scripts check;
 *  - config.json and CI cannot disagree about the engine: config.json names the
 *    pinned jar (`var/forge-engine/<version>/<jarName>`) exactly when the
 *    workflow's `bridge` job reads tools/forge-engine.json, and a job that reads
 *    it spells no digest, asset or `FORGE_JAR` of its own -- so the pins in the
 *    workflow cannot drift from the file (a forgeJar under var/forge-engine/
 *    that is not the pin's path fails too);
 *  - until the switch commit, `docs/research/patches/engine-pin-ci-2.0.16.patch`
 *    (the workflow's half of that commit) still applies to the tree.
 */

import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { existsSync, readFileSync } from 'node:fs';
import { join } from 'node:path';
import { test } from 'node:test';
import { fileURLToPath } from 'node:url';

const REPO = fileURLToPath(new URL('../../', import.meta.url));
const PIN_FILE = join(REPO, 'tools/forge-engine.json');
const WORKFLOW = join(REPO, '.github/workflows/checks.yml');
const CI_PATCH = join(REPO, 'docs/research/patches/engine-pin-ci-2.0.16.patch');

interface Pin {
  version: string; implementationVersion: string; buildTxt?: string; url: string;
  archiveBytes: number; archiveSha256: string; jarName: string; jarBytes: number; jarSha256: string;
  retrieved: string; licence: string;
}
const pin = JSON.parse(readFileSync(PIN_FILE, 'utf8')) as Pin;
const config = JSON.parse(readFileSync(join(REPO, 'config.json'), 'utf8')) as { forgeJar?: string };
const pinnedJar = `var/forge-engine/${pin.version}/${pin.jarName}`;
const configPinned = config.forgeJar === pinnedJar;

/** The workflow's `bridge:` job, as text: from its key to the next job at the same indent. */
function bridgeJob(): string {
  const text = readFileSync(WORKFLOW, 'utf8');
  const m = /^ {2}bridge:\n([\s\S]*?)(?=^ {2}[A-Za-z0-9_-]+:\n|(?![\s\S]))/m.exec(text);
  assert.ok(m, 'checks.yml has a bridge job');
  return m[1] ?? '';
}
const readsPin = (job: string): boolean => /tools\/forge-engine\.json/.test(job.split('\n').filter((l) => !/^\s*#/.test(l)).join('\n'));

test('tools/forge-engine.json is a whole pin of one official Forge release (D556; D109, D110)', () => {
  assert.match(pin.version, /^\d+\.\d+\.\d+$/);
  assert.equal(pin.url, `https://github.com/Card-Forge/forge/releases/download/forge-${pin.version}/forge-installer-${pin.version}.tar.bz2`,
    'the asset of the tagged forge-<version> release, as get-forge.sh downloads it');
  assert.doesNotMatch(pin.url, /daily-snapshots/);
  assert.equal(pin.jarName, `forge-gui-desktop-${pin.version}-jar-with-dependencies.jar`);
  assert.ok(pin.implementationVersion.startsWith(pin.version), `the manifest's Implementation-Version (${pin.implementationVersion}) is the version's`);
  for (const k of ['archiveSha256', 'jarSha256'] as const) assert.match(pin[k], /^[0-9a-f]{64}$/, k);
  for (const k of ['archiveBytes', 'jarBytes'] as const) assert.ok(Number.isInteger(pin[k]) && pin[k] > 1_000_000, k);
  assert.match(pin.retrieved, /^\d{4}-\d{2}-\d{2}$/);
  assert.match(pin.licence, /GPL-3\.0/);
  if (pin.buildTxt !== undefined) assert.match(pin.buildTxt, /^\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}$/);
});

test('config.json names the pinned engine exactly when CI reads the pin, and never another engine under var/forge-engine/', () => {
  const job = bridgeJob();
  if (config.forgeJar?.startsWith('var/forge-engine/')) {
    assert.equal(config.forgeJar, pinnedJar, 'config.json\'s forgeJar under var/forge-engine/ must be tools/forge-engine.json\'s engine');
  }
  assert.equal(readsPin(job), configPinned,
    configPinned
      ? 'config.json names the pinned engine but the workflow\'s bridge job does not read tools/forge-engine.json: apply docs/research/patches/engine-pin-ci-2.0.16.patch in the same commit'
      : 'the workflow\'s bridge job reads tools/forge-engine.json but config.json does not name the pinned engine: CI would build another engine than the gate');
});

test('a bridge job that reads the pin spells no engine of its own', (t) => {
  const job = bridgeJob();
  if (!readsPin(job)) { t.skip('the bridge job still pins the engine in its own env block (before the switch commit)'); return; }
  const code = job.split('\n').filter((l) => !/^\s*#/.test(l)).join('\n');
  assert.doesNotMatch(code, /[0-9a-f]{64}/, 'no digest in the job');
  assert.doesNotMatch(code, /forge-installer-|jar-with-dependencies/, 'no asset or jar name in the job');
  assert.doesNotMatch(code, /FORGE_JAR/, 'no FORGE_JAR: config.json names the engine, so check-forge.sh asserts the pin');
  assert.match(code, /\.\/tools\/get-forge\.sh/, 'the engine comes from tools/get-forge.sh');
});

test('until the switch, the workflow\'s half of it still applies (docs/research/patches/engine-pin-ci-2.0.16.patch)', (t) => {
  if (configPinned || !existsSync(CI_PATCH)) { t.skip('the switch commit has applied it'); return; }
  const r = spawnSync('git', ['apply', '--check', CI_PATCH], { cwd: REPO, encoding: 'utf8' });
  assert.equal(r.status, 0, `git apply --check ${CI_PATCH}: ${r.stderr}`);
});

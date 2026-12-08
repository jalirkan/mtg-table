/*
 * mtg-table — web/test/engine-tests-ci.test.ts
 * SPDX-License-Identifier: GPL-3.0-or-later
 *
 * **A web test that needs the engine is run with the engine somewhere** (D557).  Such a test imports
 * ./engine-scripts.ts, which skips it where Forge's card scripts are absent (CI's `web` job) and fails it where
 * MTGTABLE_REQUIRE_ENGINE=1 says they must be present.  A skip is only honest if some run does not skip, so this
 * holds the workflow and the gate to that, with no engine and no network:
 *
 *  - CI's `bridge` job has one step that sets MTGTABLE_REQUIRE_ENGINE to "1" and runs `node --test` over exactly the
 *    importers of engine-scripts.ts -- a new one not listed fails here, and so does a listed file that no longer
 *    imports it -- after the job installs the pinned engine (tools/get-forge.sh) and links forge-home/res
 *    (tools/make-forge-home.sh), with Node 24 set up (the tests are .ts);
 *  - CI's `web` job never sets the variable (it has no engine: there the tests skip, saying so);
 *  - the gate's web test commands (tools/check-all.sh step 13, serial and parallel) set it, so on the owner's PC
 *    every one of them runs;
 *  - the controls: the checker rejects a planted job missing a file, without the variable, or with the step before
 *    the engine is installed.
 */

import assert from 'node:assert/strict';
import { readdirSync, readFileSync } from 'node:fs';
import { join } from 'node:path';
import { test } from 'node:test';
import { fileURLToPath } from 'node:url';

const REPO = fileURLToPath(new URL('../../', import.meta.url));
const WORKFLOW = readFileSync(join(REPO, '.github/workflows/checks.yml'), 'utf8');

/** A job of checks.yml, as text: from its key to the next job at the same indent. */
function jobText(name: string, text = WORKFLOW): string {
  const m = new RegExp(`^ {2}${name}:\\n([\\s\\S]*?)(?=^ {2}[A-Za-z0-9_-]+:\\n|(?![\\s\\S]))`, 'm').exec(text);
  assert.ok(m, `checks.yml has a ${name} job`);
  return m[1] ?? '';
}
const code = (job: string): string => job.split('\n').filter((l) => !/^\s*#/.test(l)).join('\n');

/** web/test/*.test.ts files that import ./engine-scripts.ts, as repo-relative paths. */
function importers(): string[] {
  const dir = join(REPO, 'web/test');
  return readdirSync(dir).filter((f) => f.endsWith('.test.ts'))
    .filter((f) => /from '\.\/engine-scripts\.ts'/.test(readFileSync(join(dir, f), 'utf8')))
    .map((f) => `web/test/${f}`).sort();
}

/** What is wrong with a bridge job's engine step, for these importers: [] when nothing. */
function engineStepProblems(job: string, want: string[]): string[] {
  const c = code(job);
  const steps = c.split(/^ {6}- /m);
  const engine = steps.filter((s) => /MTGTABLE_REQUIRE_ENGINE:\s*"1"/.test(s));
  if (engine.length !== 1) return [`${engine.length} steps set MTGTABLE_REQUIRE_ENGINE: "1" (want exactly one)`];
  const step = engine[0] as string;
  const run = /run:\s*node --test ([^\n]+)/.exec(step);
  if (!run) return ['the engine step does not run `node --test <files>`'];
  const listed = (run[1] as string).trim().split(/\s+/).sort();
  const problems: string[] = [];
  for (const f of want) if (!listed.includes(f)) problems.push(`${f} imports engine-scripts.ts and is not run by the engine step`);
  for (const f of listed) if (!want.includes(f)) problems.push(`${f} is run by the engine step and does not import engine-scripts.ts`);
  const at = steps.indexOf(step);
  const before = steps.slice(0, at).join('\n');
  if (!/run:[^\n]*\.\/tools\/get-forge\.sh/.test(before)) problems.push('the engine step comes before tools/get-forge.sh installs the engine');
  if (!/run:[^\n]*\.\/tools\/make-forge-home\.sh/.test(before)) problems.push('the engine step comes before tools/make-forge-home.sh links forge-home/res');
  if (!/uses: actions\/setup-node@[^\n]*\n\s+with:\n\s+node-version: 24\b/.test(before)) problems.push('no Node 24 before the engine step');
  return problems;
}

test('every web test that needs the engine runs in CI\'s bridge job, with the engine required (D557)', () => {
  const want = importers();
  assert.ok(want.length >= 3, `the engine's web tests: ${want.join(', ')}`);
  assert.deepEqual(engineStepProblems(jobText('bridge'), want), []);
});

test('CI\'s web job never requires the engine (it has none: the engine\'s tests skip there, saying so)', () => {
  assert.doesNotMatch(code(jobText('web')), /MTGTABLE_REQUIRE_ENGINE/);
  assert.doesNotMatch(code(jobText('web')), /get-forge\.sh|forge-engine/);
});

test('the gate\'s web tests require the engine, serial and parallel (tools/check-all.sh step 13)', () => {
  const gate = readFileSync(join(REPO, 'tools/check-all.sh'), 'utf8');
  for (const fn of ['s13_web', 's13_node']) {
    const body = new RegExp(`^${fn}\\(\\) \\{\\n([\\s\\S]*?)^\\}`, 'm').exec(gate)?.[1] ?? '';
    assert.match(body, /MTGTABLE_REQUIRE_ENGINE=1 [^\n]*npm (test|run test:node)/, `${fn} runs the web tests with MTGTABLE_REQUIRE_ENGINE=1`);
  }
});

test('controls: a planted bridge job missing a file, without the variable, or before the install is caught', () => {
  const want = importers();
  const job = jobText('bridge');
  const first = want[0] as string;
  assert.ok(engineStepProblems(job.replace(` ${first}`, ''), want).some((p) => p.startsWith(first)), 'a file left out');
  assert.ok(engineStepProblems(job.replace(/MTGTABLE_REQUIRE_ENGINE: "1"/, 'MTGTABLE_REQUIRE_ENGINE: "0"'), want).length > 0, 'the variable unset');
  assert.ok(engineStepProblems(job, [...want, 'web/test/planted.test.ts']).some((p) => p.startsWith('web/test/planted.test.ts')), 'an importer not listed');
  const moved = job.replace(/(\n {6}- name: tools\/get-forge\.sh[^\n]*\n {8}run:[^\n]*\n)/, '\n');
  assert.notEqual(moved, job, 'the control found the install step to remove');
  assert.ok(engineStepProblems(moved, want).some((p) => /before tools\/get-forge\.sh/.test(p)), 'no install before it');
});

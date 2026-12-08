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
import { join, relative } from 'node:path';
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

/** Does this source import engine-scripts.ts (from any folder, either quote, with or without .ts)? */
function importsEngine(text: string): boolean {
  return /(?:from|import)\s*\(?\s*['"](?:\.{1,2}\/)+(?:[^'"]*\/)?engine-scripts(?:\.ts)?['"]/.test(text);
}

/** The .test.ts files under web/test/ (subfolders too) that import engine-scripts.ts, as repo-relative paths. */
function importers(): string[] {
  const root = join(REPO, 'web/test');
  const walk = (dir: string): string[] => readdirSync(dir, { withFileTypes: true }).flatMap((e) =>
    e.isDirectory() ? walk(join(dir, e.name)) : e.name.endsWith('.test.ts') ? [join(dir, e.name)] : []);
  const self = fileURLToPath(import.meta.url);   // this file plants import lines as controls
  return walk(root).filter((f) => f !== self && importsEngine(readFileSync(f, 'utf8'))).map((f) => relative(REPO, f)).sort();
}

/** What is wrong with a bridge job's engine step, for these importers: [] when nothing. */
function engineStepProblems(job: string, want: string[]): string[] {
  const c = code(job);
  const [header = '', ...rest] = c.split(/^ {4}steps:\n/m);
  const steps = rest.join('').split(/^ {6}- /m);
  const problems: string[] = [];
  if (/^ {4}(if|continue-on-error):/m.test(header)) problems.push('the bridge job has a job-level if: or continue-on-error:');
  const tests = steps.filter((s) => /run:\s*node --test\b/.test(s));
  if (tests.length !== 1) return [...problems, `${tests.length} steps run node --test (want exactly one: the engine step)`];
  const step = tests[0] as string;
  const jobEnv = /^ {4}env:\n(?: {6}[^\n]*\n)*? {6}MTGTABLE_REQUIRE_ENGINE:\s*"?1"?\s*$/m.test(header);
  const stepEnv = /MTGTABLE_REQUIRE_ENGINE:\s*"?1"?\s*$/m.test(step);
  const stepUnset = /MTGTABLE_REQUIRE_ENGINE:\s*"?(?!1"?\s*$)[^\n]*$/m.test(step);
  if (!(stepEnv || (jobEnv && !stepUnset))) problems.push('the engine step does not run with MTGTABLE_REQUIRE_ENGINE=1 (step or job env)');
  if (/^ {8}(if|continue-on-error):/m.test(step)) problems.push('the engine step has an if: or continue-on-error: (it could be skipped or its failure ignored)');
  const run = /run:\s*node --test ([^\n]+)/.exec(step);
  const listed = (run?.[1] ?? '').trim().split(/\s+/).filter(Boolean).sort();
  for (const f of want) if (!listed.includes(f)) problems.push(`${f} imports engine-scripts.ts and is not run by the engine step`);
  for (const f of listed) if (!want.includes(f)) problems.push(`${f} is run by the engine step and does not import engine-scripts.ts`);
  const before = steps.slice(0, steps.indexOf(step)).join('\n');
  if (!/run:[^\n]*\.\/tools\/get-forge\.sh/.test(before)) problems.push('the engine step comes before tools/get-forge.sh installs the engine');
  if (!/run:[^\n]*\.\/tools\/make-forge-home\.sh/.test(before)) problems.push('the engine step comes before tools/make-forge-home.sh links forge-home/res');
  if (!/uses: actions\/setup-node@[^\n]*\n\s+with:\n\s+node-version: 24\b/.test(before)) problems.push('no Node 24 before the engine step');
  for (const s of steps.slice(0, steps.indexOf(step))) {
    if (/run:[^\n]*\.\/tools\/(get-forge|make-forge-home)\.sh/.test(s) && /^ {8}(if|continue-on-error):/m.test(s)) problems.push('an install step before the engine step has an if: or continue-on-error:');
  }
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

test('controls: a planted bridge job missing a file, without the variable, skippable, or before the install is caught', () => {
  const want = importers();
  const job = jobText('bridge');
  const first = want[0] as string;
  const caught = (planted: string, re: RegExp, what: string): void => {
    assert.notEqual(planted, job, `the control planted something: ${what}`);
    assert.ok(engineStepProblems(planted, want).some((p) => re.test(p)), what);
  };
  caught(job.replace(` ${first}`, ''), new RegExp(first.replace(/[.]/g, '\\.')), 'a file left out');
  caught(job.replace(/MTGTABLE_REQUIRE_ENGINE: "1"/, 'MTGTABLE_REQUIRE_ENGINE: "0"'), /MTGTABLE_REQUIRE_ENGINE=1/, 'the variable "0"');
  assert.ok(engineStepProblems(job, [...want, 'web/test/planted.test.ts']).some((p) => p.startsWith('web/test/planted.test.ts')), 'an importer not listed');
  caught(job.replace(/(\n {6}- name: tools\/get-forge\.sh[^\n]*\n {8}run:[^\n]*\n)/, '\n'), /before tools\/get-forge\.sh/, 'no install before it');
  // the step skippable or its failure ignored (the review's plants)
  const engineName = /\n( {6}- name: the web tests that need the engine[^\n]*\n)/;
  caught(job.replace(engineName, '\n$1        continue-on-error: true\n'), /continue-on-error/, 'continue-on-error: true on the step');
  caught(job.replace(engineName, '\n$1        if: \${{ false }}\n'), /if:/, 'if: \${{ false }} on the step');
  caught(job.replace(/^ {4}steps:\n/m, '    continue-on-error: true\n    steps:\n'), /job-level/, 'continue-on-error at job level');
  // the variable at job level is recognised; unset in the step, it is not
  const atJob = job.replace(/\n {8}env:\n {10}MTGTABLE_REQUIRE_ENGINE: "1"\n/, '\n').replace(/^ {4}steps:\n/m, '    env:\n      MTGTABLE_REQUIRE_ENGINE: "1"\n    steps:\n');
  assert.notEqual(atJob, job, 'the control moved the variable to the job');
  assert.deepEqual(engineStepProblems(atJob, want), [], 'the variable set at job level counts');
  caught(job.replace(/^ {4}steps:\n/m, '    env:\n      MTGTABLE_REQUIRE_ENGINE: "1"\n    steps:\n').replace(/MTGTABLE_REQUIRE_ENGINE: "1"\n(?=[\s\S]*node --test)/g, (m, off: number) => off > 200 ? 'MTGTABLE_REQUIRE_ENGINE: "0"\n' : m), /MTGTABLE_REQUIRE_ENGINE=1/, 'job level 1, step 0');
  // importers in a subfolder, with double quotes, or by dynamic import are recognised
  assert.ok(importsEngine("import { engineSkip } from './engine-scripts.ts';"));
  assert.ok(importsEngine('import { engineSkip } from "./engine-scripts.ts";'), 'double quotes');
  assert.ok(importsEngine("import { engineSkip } from '../engine-scripts.ts';"), 'from a subfolder');
  assert.ok(importsEngine("const m = await import('./engine-scripts.ts');"), 'a dynamic import');
  assert.ok(!importsEngine("import { x } from './not-engine-scripts.ts';") && !importsEngine('// engine-scripts.ts is a file'), 'other files and prose are not importers');
});

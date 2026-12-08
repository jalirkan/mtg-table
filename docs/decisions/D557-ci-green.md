## D557 — CI is made green honestly: the public check refuses a committed, hashed description of the owner's names; the engine's web tests skip where there is no engine and run, required, in the bridge job; three tests stop depending on the machine they run on

*Branch `pc/ci-green`, off main `7a17bbee5` (D553–D556's merge), in the worktree `mtg-table-ci`. D557 was reserved
for this lane by the main session. No file under `bridge/src` changes; no check is removed, loosened past its own
stated bound, or skipped unconditionally.*

**2026-12-08**

**Context.** GitHub's `checks` workflow had been red on `main` for every push read (runs `47988975506`,
`44981276964`, `44075993852`, `44071250810`, `43904231294`, `43685758282`, `42231413342`, `41446864937`; from
2026-10-12 to 2026-10-31 GitHub started no job at all, a billing refusal), so it carried no signal. Read from the
logs, five causes, every one about the machine and none about the code under test:

1. **`redaction`, `public-check.sh`: 1,360 lines.** D516's check banned the running machine's home-folder name
   (`basename $HOME`) and host name. On GitHub's runners the home folder is `~` of the account `runner`, so the word `runner` — the lab
   runner, `tools/runner.sh`, *the runner's journal* — was a finding on 1,360 lines, while this PC passed. The
   check gave two verdicts on one tree.
2. **`redaction`, `hint-runner-selftest.mjs`**, hidden behind 1 since D516 (it failed on 2026-11-02 and 2026-11-06,
   before the public check existed): `createHintRunner`'s default availability is `bridge/out/mtgtable/grade`
   existing, and that job builds no bridge, so the selftest's runner over a FAKE `coach-grade.sh` answered *the
   search hint is off here*.
3. **`web`: four tests need Forge's card scripts** — `cubelab-deck-census.test.ts` (the whole file, which threw at
   import), and the two cases of *LAB_DATA_DIR: a lab job writes under it…* (`cubelab-record-cake.test.ts`,
   whose `decks` job reads the scripts beside the pinned jar). The web job has no engine. A fifth,
   `workshop.test.ts`'s *the engine facts are the engine's card scripts*, already skipped there and ran nowhere
   else.
4. **`web`: D521's `runner.sh budget` test** read this machine's memory through the CLI: on GitHub's 16 GB runner
   the lab has 6.3 GB for heavy jobs, so `--mem-gb 11` was refused as *more than the lab's* before the jobs' needs
   it meant to test were read.
5. **`ml`, `test_distill`'s `test_golden_files_are_numpys`, intermittently** (failed 2026-11-02, -06, -17, -22;
   passed 2026-11-15, 2026-12-08, with numpy 2.5.4 and 2.5.5 and no change to `distill.py` since 2026-10-14). It
   compared `golden.json` byte for byte, and its scores are BLAS dot products whose last bits follow the CPU kernel
   OpenBLAS picks. Measured here: `OPENBLAS_CORETYPE=Haswell`, `Zen`, `Prescott`, `Nehalem` and `Sandybridge` each
   write other bytes (up to 4.9e-15 relative; the decisions and argmax identical), `SkylakeX` and the native kernel
   this file's. GitHub's runners are Intel or AMD by draw, so it recurs.

And one more no run had shown: `web`'s `npm test` is `node --test … && vitest run`, so the 161 vitest render tests
had not run on CI since the census file first failed.

**Decision.**

1. **The public check refuses a fixed, committed description of the owner's names.**
   `tools/public-check-names.txt` holds, for the owner's home-folder name (`home`) and this PC's host name
   (`host`), a sha256 of `mtg-table public-check v1\0` plus the lower-cased name — never the name, so the file
   publishes nothing a reader can grep for, which is what D516's *this script spells no name* was for.
   `tools/public-check-names.mjs` cuts every tracked text file and symlink target (the same files: not `var/`,
   `personal/`, a binary, or the three ALLOW paths) into words — runs of `[a-z0-9]` joined by `.`, `_`, `-` — and
   hashes every run of up to eight of a word's parts, so `<name>/x`, `-home-<name>-code-x` (a scratchpad folder),
   `<host>.local` are found; a name glued to other letters is not, and the fixed shapes (a home-folder path, a Gmail domain) stay
   a plain grep. One tree, one verdict, on this PC and on CI. On top, the running machine's own names are still
   banned — a contributor's machine bans its own — unless `ORDINARY` lists them: `runner` (GitHub's account, a
   word here) and `root`. About 1.7 s where it was 0.1 s: the hashing reads 194 MB of tracked text.
   The selftest keeps every D516 plant and adds three caught by hash alone (a scratchpad folder, a host, a symlink
   target), a longer word that must stay quiet (`plant-home-90`), the line *the runner's journal, tools/runner.sh*
   quiet with the user `test-user-7` and again with HOME the runner's home folder, `USER=runner` and a GitHub-shaped host,
   and the committed list's shape (a `home` and a `host` entry).
2. **`hint-runner-selftest.mjs`'s runners over the fake engine say they are available** (`available: () => true`
   on the three that drive `FAKE`); the bridge-not-built branch keeps its own check (`off`).
3. **A web test that needs the engine imports `web/test/engine-scripts.ts`** and asks `engineSkip`: where the
   engine's card scripts are absent it is skipped with the reason and where it runs (CI's `web` job); where
   `MTGTABLE_REQUIRE_ENGINE=1` it fails instead. The census file skips as one (never a fallback to printed
   colours); the LAB_DATA_DIR job test skips when the pinned jar's scripts are absent; the workshop's engine-facts
   test moved to `web/test/workshop-engine.test.ts`, which imports only `catalog.json` and its fact reader (no
   React). **They run in the `bridge` job**, which already installs and caches the pinned engine (D556): after
   `./bridge/build.sh`, Node 24, `tools/make-forge-home.sh` (it links `forge-home/res` and writes under `var/`),
   then `node --test` over the three files with `MTGTABLE_REQUIRE_ENGINE: "1"`. The gate's step 13 (`s13_web`,
   `s13_node`) sets the variable too, so on this PC every one of them runs, always.
   `web/test/engine-tests-ci.test.ts` holds it: the bridge job's one engine step lists exactly the importers, sets
   the variable, comes after `get-forge.sh` and `make-forge-home.sh` with Node 24; the web job never sets it; the
   gate's two commands do; and planted jobs (a file left out, the variable `"0"`, an importer not listed, the
   install step removed) are each caught.
4. **D521's budget test scales its jobs' needs to the machine** — `waits = min(12, floor(heavyGb))`, the running
   job two below, the cap tried one below — which on this PC is the old 12, 10 and 11; a machine whose lab cannot
   hold a cap between 4 GB and a need fails a stated precondition, not a confusing match.
5. **`test_golden_files_are_numpys` compares the decisions exactly and the scores to 1e-9 relative**, the bound
   `DistillSelfTest` holds the Java scorer to against the same file; `model.json` (rounded seeded draws) stays byte
   for byte.

**Rejected.**

- **Engine tests in the web job, by restoring the bridge job's cache there too.** One key, but two jobs restoring
  370 MB on every push, a second download on every miss (both jobs start together), and the web job — the slow one
  — slower. The three files need no `web/node_modules`, so the bridge job runs them for about ten seconds.
- **Skipping the engine tests wherever no engine is installed, and nothing more.** A skip with no run behind it is
  the failure this decision is about; hence the required variable and the test that holds the workflow to it.
- **`GITHUB_ACTIONS` turning the machine-derived names off.** A check that behaves differently on CI is what made
  it lie; `ORDINARY` is a committed list that applies on every machine.
- **Writing the owner's names into the check in clear**, or **building them at run time from parts.** The first
  publishes them; the second hides them from nobody and from the check's own reader.
- **A fixed `--reserve-gb` in D521's test** to fake a big machine: the flag's meaning is the slice's reserve, and
  a negative one to make 16 GB look like 30 would test arithmetic nobody runs.
- **Pinning `OPENBLAS_CORETYPE` in the ml job.** It would hide that the golden file is machine-dependent, and on
  this PC forcing `Haswell` segfaults `test_tiny_data_still_writes_json` (on `main` too): not a setting to lean on.

**Verification.** A scratch imitation of CI under `$TMPDIR`: fresh `git clone`s of the branch (and of `main` for
the before), no `var/`, no `bridge/out`, no `forge-home/res`, run under `env -i` with `HOME` a scratch folder named
`runner`, `USER=runner`, `LOGNAME=runner`, `CI=true`, and a `hostname` on `PATH` printing a GitHub-shaped host name (the check then bans that name too, and it caught this line when it spelled it). How
close: the same Node 24 major (24.20.0 here, 24.22 there), Python 3.12.3, this PC's JRE where CI has Temurin's JDK,
`web/node_modules` copied from another checkout built from the same `package-lock.json` (no `npm ci`: no
registry), the engine hard-linked from this checkout's verified install (CI's cache hit; no download), numpy 2.5.3
from this PC's user site (CI's venv has 2.5.5), one CPU (Zen 5) where CI draws Intel or AMD.

- **redaction**, all 24 steps: on `main`, `public-check.sh` fails with **exactly 1,360 lines**, as on CI; on the
  branch every step passes (`hint-runner-selftest` failed in the imitation before 2: 2 failures and a TypeError, as
  in CI's 2026-11-06 log).
- **web**: `npm --prefix web run build` OK; `npm --prefix web test`: node 1,950 tests, 1,916 pass, 0 fail, 34
  skipped — 29 the engine's (27 census, LAB_DATA_DIR, workshop engine facts, each saying why), 3 relief (no
  likeness venv), the switch patch, the lab-data cube regeneration — then vitest 161 of 161.
- **bridge**: lint selftest, lint, get-forge selftest, `get-forge.sh && --check`, `check-forge.sh`,
  `bridge/build.sh`, `make-forge-home.sh`, then the engine step: 42 tests, 42 pass, 0 skipped, 11 s. The same
  step in a clone with no engine: 3 files, 3 failures, each naming `MTGTABLE_REQUIRE_ENGINE=1`.
- **ml**: the whole suite with numpy and zstandard: 304 tests, OK (3 skipped, none for numpy or zstandard), 152 s; the golden test
  under `OPENBLAS_CORETYPE` native, Prescott, Haswell, Zen and SkylakeX: OK (before: Haswell and Zen FAILED).
- In this worktree, engine installed: `MTGTABLE_REQUIRE_ENGINE=1 npm --prefix web test`: 1,953 tests, 1,949 pass,
  0 fail, 4 skipped (3 relief, the switch patch), vitest 161 of 161; `./tools/public-check.sh` and `--selftest`
  OK; the D521 tests 14 of 14.

What the imitation cannot prove: GitHub's own hostname, CPU draw and Temurin JDK, `npm ci` from the registry,
the cache restore and a cache miss's download, and `actions/setup-node`'s Node 24 alongside the bridge job's
Java. The first real run after the merge is the proof; read its bridge job's engine step (42 tests, no skips) and
the web job's skip count.

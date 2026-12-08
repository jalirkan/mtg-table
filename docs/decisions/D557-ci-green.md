## D557 — CI is made green honestly: the public check stops banning CI's account name and guards the owner's names on the owner's PC; the engine's web tests skip where there is no engine and run, required, in the bridge job; four tests stop depending on the machine they run on

*Branch `pc/ci-green`, off main `7a17bbee5` (D553–D556's merge), in the worktree `mtg-table-ci`. D557 was reserved
for this lane by the main session. No file under `bridge/src` changes; no check is removed, loosened past its own
stated bound, or skipped unconditionally. Amended in the lane after an independent review (below, *The review*).*

**2026-12-08**

**Context.** GitHub's `checks` workflow had been red on `main` for every push read (runs `47988975506`,
`44981276964`, `44075993852`, `44071250810`, `43904231294`, `43685758282`, `42231413342`, `41446864937`; from
2026-10-12 to 2026-10-31 GitHub started no job at all, a billing refusal), so it carried no signal. Read from the
logs, five causes, every one about the machine and none about the code under test:

1. **`redaction`, `public-check.sh`: 1,360 lines.** D516's check banned the running machine's home-folder name
   (`basename $HOME`) and host name. On GitHub's runners the home folder is the account `runner`'s, so the word
   `runner` — the lab runner, `tools/runner.sh`, *the runner's journal* — was a finding on 1,360 lines, while this
   PC passed.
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

1. **The public check: the machine-free shapes everywhere, the running machine's own names except the ordinary
   ones, and the owner's names guarded on the owner's PC.** On every machine alike it greps for a Linux
   home path and a Gmail address (D516's two) and, new, a macOS home path (`/Users/` and a name: measured, no tracked line
   outside the ALLOW list had one, so it needs no new exemption). On top, the running machine's home-folder name
   and host name, read at run time and written nowhere, now **ignoring case** (the user name was case-sensitive),
   unless a committed `ORDINARY` list holds them: `runner` (GitHub's account, a word here) and `root`. The machine's
   names are now checked in the ALLOW list's files too — those files are exempt from the shapes they plant, never
   from a real machine's name — so `web/test/lab-runner.test.ts` is covered for the owner's names for the first
   time.
   **CI is the weaker guard for the owner's own names, and that is accepted:** CI does not know them and checks
   only the shapes and its own runner's names; the owner's names are refused by the gate's step 2c, which reads
   them on the owner's PC and which every merge to `main` passes (D201). A tree that names the owner's home folder
   cannot reach `main` without that gate failing.
   The selftest plants a Linux and a macOS home path, an address, the machine's user and host in another case and
   glued to other letters, a symlink target of each kind, and the machine's name inside an ALLOW-listed file
   (caught) beside a planted home path there (quiet); and *the runner's journal, tools/runner.sh and the Runner*
   stays quiet with the user `test-user-7` and again with HOME the runner's, `USER=runner` and a GitHub-shaped host.
2. **The owner's home-folder name leaves the repository.** It stood in clear on 19 lines of
   `web/test/lab-runner.test.ts` (fixture text for the public status's scrub, an allowed path since D516). It is
   now a made-up `pat-q`; the scrub under test is generic (paths, addresses, names in its own lists) and does not
   depend on it. The runner's refusal text *still names Justin's checkout* (`tools/runner/runner.ts`) is now
   *still names the home checkout*, and its test with it. `git grep -i` of the owner's home-folder name and of this
   PC's host name over tracked files now finds nothing anywhere, the ALLOW list's files included.
   `lab-runner.test.ts` stays on the ALLOW list: it still plants home-folder paths (under the made-up `pat-q`) that the
   scrub must remove.
3. **`hint-runner-selftest.mjs`'s runners over the fake engine say they are available** (`available: () => true`
   on the three that drive `FAKE`); the bridge-not-built branch keeps its own check (`off`), and the real default
   is now tested too, on a scratch repo root without and then with `bridge/out/mtgtable/grade` (hint 0, then 1).
4. **A web test that needs the engine imports `web/test/engine-scripts.ts`** and asks `engineSkip`: where the
   engine's card scripts are absent it is skipped with the reason and where it runs (CI's `web` job); where
   `MTGTABLE_REQUIRE_ENGINE=1` it fails instead. The census file skips as one (never a fallback to printed
   colours); the LAB_DATA_DIR job test skips when the pinned jar's scripts are absent; the workshop's engine-facts
   test moved to `web/test/workshop-engine.test.ts`, which imports only `catalog.json` and its fact reader (no
   React). **They run in the `bridge` job**, which already installs and caches the pinned engine (D556): after
   `./bridge/build.sh`, Node 24, `tools/make-forge-home.sh` (it links `forge-home/res` and writes under `var/`),
   then `node --test` over the three files with `MTGTABLE_REQUIRE_ENGINE: "1"`. The gate's step 13 (`s13_web`,
   `s13_node`) sets the variable too, so on this PC every one of them runs, always. Run by hand without the
   engine, `npm test`'s node half ends with one loud line naming what is missing and what was skipped
   (`web/test/engine-note.ts`, run by `package.json` after `node --test`: node's runner gives a test file no hook
   into the run's own summary — each file is a child process — and a custom reporter would have to replace
   `spec`).
   `web/test/engine-tests-ci.test.ts` holds it: exactly one bridge step runs `node --test`, over exactly the
   importers (found in subfolders of `web/test/` too, by either quote or a dynamic import), with the variable set
   in the step or at job level and not unset in the step, after `get-forge.sh` and `make-forge-home.sh` and Node
   24, with no `if:` or `continue-on-error:` on it, on those install steps or on the job; the web job never sets
   the variable; the gate's two commands do. Each of those has a planted control.
5. **D521's budget test scales its jobs' needs to the machine**: `waits = min(12, ceil(heavyGb) - 1)`, strictly
   below the machine's heavy-job memory (a cap equal to it is no cap, and the status says `install`, not
   *budget.json caps it*), which on this PC is the old 12; it now exercises both refusals its name promises, below
   a waiting job's need and below a running job's hold; a machine too small for the case fails a stated
   precondition first.
6. **`test_golden_files_are_numpys` compares the decisions exactly and the scores to 1e-9 relative**, the bound
   `DistillSelfTest` holds the Java scorer to against the same file; the same keys at the top level and in every
   case (an extra key fails, as it did under the byte comparison); `model.json` (rounded seeded draws) stays byte
   for byte.

**Rejected.**

- **A committed description of the owner's names: salted hashes** (`tools/public-check-names.txt` and a matcher
  over words and runs of a word's parts). Built in this lane and taken out at the owner-side review: (1) it did not
  give one verdict on the PC and CI — the review planted names it missed and the PC's substring search catches (a
  name glued to a digit or letter, `name2`, `xname`, `NameCode`; a URL-encoded tilde; JSON-escaped text,
  `"one\nname"`; a host joined with other separators or glued at either end); (2) the salt is committed, so the
  file is a guess-checker, about 1.2 million tries a second on one core, for a host name the repository had never
  spelled anywhere; (3) the gate on the owner's PC already refuses the real names and publishes nothing.
- **Engine tests in the web job, by restoring the bridge job's cache there too.** One key, but two jobs restoring
  370 MB on every push, a second download on every miss (both jobs start together), and the web job — the slow one
  — slower. The three files need no `web/node_modules`, so the bridge job runs them for about ten seconds.
- **Skipping the engine tests wherever no engine is installed, and nothing more.** A skip with no run behind it is
  the failure this decision is about; hence the required variable and the test that holds the workflow to it.
- **`GITHUB_ACTIONS` turning the machine-derived names off.** `ORDINARY` is a committed list that applies on every
  machine.
- **A fixed `--reserve-gb` in D521's test** to fake a big machine: the flag's meaning is the slice's reserve, and
  a negative one to make 16 GB look like 30 would test arithmetic nobody runs.
- **Pinning `OPENBLAS_CORETYPE` in the ml job.** It would hide that the golden file is machine-dependent, and on
  this PC forcing `Haswell` segfaults `test_tiny_data_still_writes_json` (on `main` too): not a setting to lean on.

**The review.** An independent skeptic read the lane: no blockers; the engine-test arrangement and the ml
tolerance hold. Its findings, all fixed here: the hashed half (rejected above, by the main session's decision);
the owner's home-folder name in `lab-runner.test.ts` (point 2); D521's `floor` leaving a whole-number machine on
the `install` branch (point 5); the guard test passing with `continue-on-error: true` or `if: ${{ false }}`, not
seeing a job-level variable, subfolders or double quotes (point 4); nothing testing the hint runner's real default
(point 3); quiet skips by hand (point 4's note); an extra golden key ignored (point 6). Its note that `CLAUDE.md`
states 62 gate jobs: it states 63 and 47 serially, which is what `tools/check-all.sh`'s table registers (55 `job`
lines, the ten-games row line once per its 14 seeds, less the three `*-skipped` alternatives; 63 in parallel, 47
serially); *the 62nd and 46th* is D516's historical ordinal, true as written.

**Verification.** A scratch imitation of CI: fresh `git clone`s of the branch (and of `main` for the before), no
`var/`, no `bridge/out`, no `forge-home/res`, run under `env -i` with `HOME` a scratch folder named `runner`,
`USER=runner`, `LOGNAME=runner`, `CI=true`, and a `hostname` on `PATH` printing a GitHub-shaped host name. How
close: the same Node 24 major (24.20.0 here, 24.22 there), Python 3.12.3, this PC's JRE where CI has Temurin's JDK,
`web/node_modules` copied from another checkout built from the same `package-lock.json` (no `npm ci`: no
registry), the engine hard-linked from this checkout's verified install (CI's cache hit; no download), numpy 2.5.3
from this PC's user site (CI's venv has 2.5.5), one CPU (Zen 5) where CI draws Intel or AMD.

- **redaction**, all 24 steps: on `main`, `public-check.sh` fails with **exactly 1,360 lines**, as on CI; on the
  branch every step passes.
- **web** (before the review's amendments): build OK; node 1,950 tests, 1,916 pass, 0 fail, 34 skipped — 29 the
  engine's, each saying why — then vitest 161 of 161.
- **bridge**: lint selftest, lint, get-forge selftest, `get-forge.sh && --check`, `check-forge.sh`,
  `bridge/build.sh`, `make-forge-home.sh`, then the engine step: 42 tests, 42 pass, 0 skipped, 11 s. The same
  step in a clone with no engine: 3 files, 3 failures, each naming `MTGTABLE_REQUIRE_ENGINE=1`.
- **ml**: the whole suite with numpy and zstandard: 304 tests, OK (3 skipped, none for numpy or zstandard), 152 s;
  the golden test under `OPENBLAS_CORETYPE` native, Prescott, Haswell, Zen and SkylakeX: OK (before: Haswell and
  Zen FAILED); a planted extra key in a case or at the top level: FAILED.

What the imitation cannot prove: GitHub's own hostname, CPU draw and Temurin JDK, `npm ci` from the registry,
the cache restore and a cache miss's download, and `actions/setup-node`'s Node 24 alongside the bridge job's
Java. The first real run after the merge is the proof; read its bridge job's engine step (42 tests, no skips) and
the web job's skip count and its closing *ENGINE TESTS SKIPPED* line.

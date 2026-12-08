## D556 — The engine is pinned in the repository: tools/forge-engine.json is the one pin, tools/get-forge.sh installs it under var/forge-engine/<version>/, and every entry point installs it without a human

*Branch `pc/engine-pin`, off main `2cad9fe9e`, in the worktree `mtg-table-engine-pin`. D556 was reserved for
this lane (D557 is its spare, unused). The mechanism only: `config.json` still names Forge 2.0.14 at `~/forge`, so
nothing here is on until the switch commit, and no file under `bridge/src` changes.*

**2026-12-07**

**Context.** The owner said *"go, switch the engine"* on 2026-12-07: Forge's tagged `forge-2.0.16` release ships
Reality Fracture. Report 14 §5.2 (2026-09-27) specified what the day needs and the tree did not have: a
committed pin, an installer under `var/`, a relative `forgeJar`, and pin assertions in `check-forge.sh`. Until now
the engine was a machine-local install named by path (`~/forge/...`, D516), which a fresh clone, a new worktree and
the lab runner's own clones cannot reproduce; this repository is used from about a dozen worktrees and a separate
clone, and none of them should download 300 MB or hold a second 370 MB. A separate lane ports the bridge
(`pc/engine-2.0.16`); the main session merges both and makes the switch commit.

The release, measured from the bytes on the day: `forge-installer-2.0.16.tar.bz2`, 301,074,823 bytes, sha256
`feb1338c2f4a8c62e9289b6270caa7fcc38f2441d5ec4d7cff237c2c1a3b15d0`; at its top level
`forge-gui-desktop-2.0.16-jar-with-dependencies.jar`, 32,204,893 bytes, sha256
`16b954c64eeb8444e99b109d91ec9c57ca394a0a07041b01b83b268e92d81a75`, manifest `Implementation-Version:
2.0.16-SNAPSHOT-11.11`; `build.txt` `2026-11-11 01:23:23` (19 bytes, no newline); `LICENSE.txt` (GNU GPL version
3); `res/` (21,843 files, 370 MB installed with the jar); and members we do not take (the mobile and adventure
jars, launchers, `docs/`). Every member is a regular file or a directory, none with a `./` prefix. The jar carries
`forge.gui.interfaces.IGuiGame`, and `check-forge.sh`'s eight classes, seven members and four event classes all
pass on it (`FORGE_JAR=` run, 2026-12-07).

**Decision.**

1. **`tools/forge-engine.json` is the pin, and its only copy.** Version, `implementationVersion`, `buildTxt`,
   `url`, `archiveBytes`, `archiveSha256`, `jarName`, `jarBytes`, `jarSha256`, `retrieved`, `licence`, written by
   hand from the bytes above. `config.json` carries only the path: on the switch, `"forgeJar":
   "var/forge-engine/2.0.16/forge-gui-desktop-2.0.16-jar-with-dependencies.jar"`. The pin is ON exactly when
   config.json's `forgeJar` resolves to `var/forge-engine/<version>/<jarName>` of the json and `FORGE_JAR` names
   no other file (`forge_jar_is_pinned` in `tools/config.sh`). A new engine is a hand edit of the json, reviewed
   like code; nothing updates it.
2. **A relative `forgeJar` is the repo root's.** `tools/config.sh` resolves it against `REPO_ROOT` (`~/` is still
   `$HOME`, D516; an absolute path is as written; `~user/` is not expanded and is therefore relative), which is the
   rule `Config.forgeJar()` already applied (`Config.path`, against `repoRoot` in a gate job's config). The other
   readers follow: `tools/cubelab/census.ts` and `deckcensus.ts` (against the repo they are given),
   `tools/leaks/cli.ts` (the config's `repoRoot`, else its folder), `tools/ml/rollout_labels.py` (the working
   directory, where it reads `config.json`); `tools/audit-deck.mjs` already resolved against the config's folder.
   `FORGE_JAR` in the environment still wins (hard rule 9). Because a script that sourced `config.sh` exports
   `FORGE_JAR` to its children, "is `FORGE_JAR` set" no longer means "was config.json overridden":
   `forge_jar_overridden` compares the two files, symlinks resolved.
3. **`tools/get-forge.sh` installs the pin, and only into `var/forge-engine/<version>/`.** The jar, `res/`,
   `build.txt`, `LICENSE.txt` and `.verified` (version, digests, a digest of `res/`'s listing of sizes and paths,
   the source, the time) — built in `<version>.part/`, `.verified` written last, moved into place with one
   rename; any failure removes the `.part` and exits non-zero, and the last line says OK or FAILED. Sources, each
   checked by bytes and sha256 before use: (a) an archive already at `var/forge-engine/<asset>` (left there); (b)
   a verified copy in another checkout — `--from <dir>`, `MTGTABLE_ENGINE_FROM`, then every other worktree from
   `git worktree list` — hard-linked (`cp -al`) where the filesystem allows, a plain copy otherwise or under
   `--no-hardlink`, its `res/` listing compared with the source's `.verified`; (c) the pin's URL with `curl -fL`,
   the download removed once its engine is verified. The checks: the jar's bytes, sha256, the `IGuiGame` entry and
   the manifest's `Implementation-Version` (continuation lines joined); `build.txt` against `buildTxt`; `res/`,
   `LICENSE.txt` present; exactly the four members extracted and no symlink. Installed files are made read-only, so
   no checkout edits another's through a hard link, and `.verified` is always replaced by a rename, never written
   through. `--check` verifies (the jar in full, and `res/` against `.verified`'s digest) and changes nothing;
   the default run is a sha256 of the jar when `.verified` is there (0.2 s); `--if-pinned` does nothing unless
   decision 1's switch is on; `--no-download` never uses the network. A `flock` on `var/forge-engine/.lock` keeps
   two lanes from installing at once.
4. **The guard is code, with a test.** The target must resolve, through symlinks, to `<var/, resolved>/
   forge-engine/<version>` (and `.part`, and the archive's path), and neither it nor `var/` may lie under
   `~/forge` or `~/.forge` — `$HOME`'s and the passwd entry's both; a source under them is never taken either. A
   lab lane, whose `var/` is a link to lane 1's, resolves through that link and passes; a `var/forge-engine` that
   links into `~/forge`, a `var/` that links into `~/.forge` and a `<version>` that links outside `var/` are
   refused with nothing written, each planted by the self-test.
5. **`check-forge.sh` asserts the pin** (§5.2), after its class and member checks: when the pin is on, the jar's
   sha256 against `jarSha256` and its manifest against `implementationVersion`, each failure naming
   `tools/get-forge.sh`; a `forgeJar` under `var/forge-engine/` that is not the pin's path fails; a missing pinned
   jar says to run `get-forge.sh`; an explicit `FORGE_JAR=` naming another file prints `UNPINNED ENGINE: …` and is
   never a failure (that is how `audit-deck.mjs` measures the next release). While `config.json` names
   `~/forge/...` its output is what it was.
6. **Nobody is stranded.** `bridge/build.sh`, `tools/make-forge-home.sh`, `scripts/play.sh` and
   `scripts/spectate.sh` (before `check-forge`) run `get-forge.sh --if-pinned`. `bridge/build.sh` also re-runs
   `make-forge-home.sh` when `forge-home/res` exists and is not the `res/` beside the configured jar (not under a
   `FORGE_JAR` override): a checkout set up on 2.0.14 and built after the switch would otherwise boot the 2.0.16
   jar over 2.0.14's card scripts. The lab runner's prepare (`tools/runner/runner.ts`) runs, after the checkout,
   `get-forge.sh --if-pinned --from <the home mtg-table checkout>` when the commit has the script, and
   `make-forge-home.sh` whenever `forge-home/res` is not this commit's jar's `res/` (it was `[ -e forge-home/res ]
   ||`, once per clone) — so a job at a pre-switch commit after a post-switch one gets its own engine's card
   scripts back too.
7. **Gate step 2d and CI.** `tools/get-forge-selftest.sh` (twenty-two cases since the review, over a fake engine packed in
   `var/get-forge-selftest/`, `HOME` a scratch home, the URL `file://`, git held inside the scratch folder; about
   four seconds) is gate job `02d-getforge` (depends on `01-forge` like 2c; the gate is 63 jobs, 47 serially) and
   a step of CI's `bridge` job. CI's half of the switch is `docs/research/patches/engine-pin-ci-2.0.16.patch`:
   the `bridge` job loses its `env` block of 2.0.14's tag, asset, digests and jar name, reads `version` and both
   digests from `tools/forge-engine.json` for its cache key, caches the installed `var/forge-engine/<version>/`
   (the whole engine, about 370 MB unpacked — `build.sh`'s `--if-pinned` wants a verified install, not a bare
   jar), runs `get-forge.sh` and `--check`, and `check-forge.sh` with no `FORGE_JAR`, so CI asserts the pin
   itself. `web/test/forge-engine-pin.test.ts` holds the pin's shape (a `forge-<version>` tag on Card-Forge/forge,
   never `daily-snapshots`), fails a tree in which `config.json` names the pinned jar and the bridge job does not
   read the json or the reverse, fails a job that reads it and still spells a digest, an asset or `FORGE_JAR`,
   and `git apply --check`s the patch until the switch.

**Where this departs from report 14 §5.2, and why.**

- **No `forgeJarSha256` / `forgeVersion` in `config.json`.** §5.2 put the jar's hash and version in config.json
  beside the path; they would be a second copy of the json's, and two copies must agree where one cannot
  disagree. The pin switches on by the path instead (decision 1).
- **`IGuiGame` is checked as a jar entry, not by `javap`.** Listing the zip needs no JVM and lets the self-test's
  fake jar carry a fake class; `check-forge.sh` still runs `javap` over the real jar, with every class and member
  it always checked.
- **More than "about 60 lines".** The sources besides the URL (an archive already there, another checkout by hard
  links), `--check`, `--if-pinned`, the lock and the guard over symlinks were requirements of the day that §5.2
  did not have; the URL path is §5.2's.
- **`.verified` is written last inside `.part`, then the rename publishes it.** §5.2 had the move first and
  `.verified` after; this way no reader ever sees a directory at the final path without `.verified`.
- **`build.txt` and `LICENSE.txt` are extracted too**, and `build.txt` is checked against the pin.
- **`check-forge.sh`'s "came from config" test compares files**, not "is `FORGE_JAR` set" (decision 2), because
  `play.sh`, `spectate.sh` and the gate source `config.sh` and export `FORGE_JAR` before they call it.

**Rejected.**

- **The pin in `config.json` alone, or in both files with a test that they agree** — two sources (above).
- **A download on every fresh checkout, or a copy per worktree** — 300 MB from GitHub and 370 MB on disk a
  checkout, for a repository used from a dozen worktrees and two clones. Hard links make one copy serve every
  checkout on the disk.
- **Fetching from `config.sh` when it is sourced** — every script and every lab game sources it; a network side
  effect there would be invisible and slow. The fetch lives in the entry points that build or start the engine.
- **Keeping only the jar in CI's cache** — on a hit, `bridge/build.sh`'s `get-forge.sh --if-pinned` would find no
  verified install and download the archive every run.
- **Flipping CI in a commit on this branch** — no green state holds it before the ported bridge and the
  `config.json` flip, so it is a ready patch the switch applies.
- **Checking `res/` by content on every run** — 370 MB read for each build; the idempotent run checks the jar's
  sha256, `--check` checks the jar and `res/`'s listing, and an archive install checks the archive's sha256, which
  covers every byte of `res/`.

**What the switch commit still changes.** `config.json`'s `forgeJar` to
`var/forge-engine/2.0.16/forge-gui-desktop-2.0.16-jar-with-dependencies.jar`; `git apply
docs/research/patches/engine-pin-ci-2.0.16.patch` and `git rm` it (the pin test fails the commit otherwise); and
every live statement that the engine is 2.0.14 at `~/forge` (root `CLAUDE.md`'s *Environment*, hard rules 5 and 7,
*Never write outside this repo* and its docs table; `tools/CLAUDE.md`'s CI paragraph; `README.md`'s quickstart,
`docs/handbook.md`'s *Getting the engine* and *Continuous integration*, `NOTICE`, `CONTRIBUTING.md`,
`docs/guides/java-for-typescript-people.md` and `move-atlas.md`). Recordings under `fixtures/` name their engine
in their own headers and are re-recorded only by report 14 §5.4's separate decision.

**The lab runner after the switch.** The runner runs from its own clone at its installed commit, which this lane
does not move. Until `tools/runner.sh install` is run again from a commit that has D556, its prepare is the old
one: `[ -e forge-home/res ] || ./tools/make-forge-home.sh` (skipped: the clone's link exists, to `~/forge/res`),
then `./bridge/build.sh` from the job's commit. That build runs `get-forge.sh --if-pinned`, which finds no archive
in the clone's `var/forge-engine/`, no `--from` and no other worktree (the lab clones are separate clones, not
worktrees), so it downloads the release from GitHub once (301 MB, about 12 s to extract), verifies it and installs
it in lane 1's `var/`, which every lane and the light clone share; then `build.sh` sees `forge-home/res` pointing at
2.0.14's `res/`, re-runs `make-forge-home.sh`, and compiles against 2.0.16. What can fail: GitHub unreachable at
that moment — `get-forge.sh` exits 1 and the job's prepare fails without D391's retry, which only knows git's exit
128; a job at a commit from before the switch, run after one from after it under the old runner, finds
`forge-home/res` already pointing at 2.0.16's `res/`, skips `make-forge-home.sh`, and its old `build.sh` does not
re-check, so anything of that job that boots through the clone's default `forge-home/` reads 2.0.16's card scripts
under the 2.0.14 jar (the cube lab and the bench build a Forge home per worker from the jar's own directory,
`forge_home_make`, and are not affected). After `install` from a D556 commit, the prepare passes `--from` the home
checkout (hard links, no network, once that checkout holds a verified engine) and re-makes `forge-home/` for every
commit, which closes both.

**Verification** (2026-12-07, this worktree):

1. The real release: `./tools/get-forge.sh --no-download` with the archive in `var/forge-engine/` — the first run
   failed on `grep -q` under `pipefail` (SIGPIPE on the zip listing; fixed, and the failure path left no `.part`),
   then installed and verified in 12.4 s (21,843 files in `res/`); a second run 0.2 s (`already verified`);
   `--check` OK in 0.2 s; a scratch checkout with `--from` this one: hard links (link count 2), `check-forge.sh`
   in pinned mode OK (`pinned engine: 2.0.16 (2.0.16-SNAPSHOT-11.11), sha256 matches`), and its three failures
   (missing jar; a jar sha256 or a manifest version that is not the pin's; a `forgeJar` under
   `var/forge-engine/2.0.17/`) each with its message.
2. `check-forge.sh` on 2.0.14 unchanged (`forge jar OK`, `3c0a7c38…`); with `FORGE_JAR=` the 2.0.16 jar: `UNPINNED
   ENGINE`, every class and member present, OK.
3. `tools/get-forge-selftest.sh`: seventeen cases OK; `GATE_ONLY=02d-getforge ./tools/check-all.sh` 4.0 s.
4. `bridge/build.sh` on 2.0.14 (build OK); with `forge-home/res` pointed at 2.0.16's `res/`, it re-ran
   `make-forge-home.sh` back to `~/forge/res`.
5. `web/test/forge-jar-path.test.ts` (5), `web/test/forge-engine-pin.test.ts` (3 pass, 1 skipped before the switch;
   with only `config.json` flipped it fails, with only the patch applied it fails, with both it passes and
   `check-forge.sh` runs pinned), `web/test/lab-runner.test.ts` (132), `tsc --noEmit` over web and tools,
   `web/test/claude-md.test.ts` after regenerating `docs/claude-md-rules.txt`.
6. `sha1sum` of the `~/forge` jar (`62207d14…b1b`, the 2.0.14 jar) and of the `~/.forge/decks/constructed/` tree
   before and after: unchanged.
7. The gate, `./tools/check-all.sh` from a deleted `bridge/out`, `WSPORT=9844` (clear of the live 8642–8646 and of
   another gate on 9650): **check-all OK** at `GATE_JOBS=2`, wall 956.6 s for 63 jobs whose seconds sum to 1858.4 s,
   load 15.2 to 19.0 beside other sessions' work (run 20261207-195611-436714). Two earlier runs are not the one
   this stands on: the first failed at 12e because this worktree had no `var/cards/cards.sqlite` (copied in from
   another checkout, as 12e's message says to provide one); the second, at `GATE_JOBS=4` and load 17, failed at
   10g alone — game 3 of the three ended with `OVER WITHOUT A gameOver STATE` right after `NEW GAME 3`, the
   next-game race of report 14 §4.1 that D114's queue narrows, on the 2.0.14 engine and an unchanged bridge
   (D135: reported, not retried as if it had not happened).

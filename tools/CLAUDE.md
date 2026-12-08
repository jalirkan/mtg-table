# tools/CLAUDE.md — the gate, the checkers, the card library and the personal tier

These load when you work under `tools/`, on top of the root `CLAUDE.md`, whose
*The gate, in one paragraph* is the short version of the first section here.
`tools/README.md` is every script in this directory in one table.

## The gate, step by step

`check-forge.sh` is the gate for everything below it. Run it first when something
behaves strangely. **`check-all.sh` is what you run before saying you are done**,
and **since the gate-speed lane it runs its steps CONCURRENTLY** (**D129–D135**).
Every step is a JOB — a function run in a subshell of its own, whose output goes
to `var/check-all/<run>/<job>.log` — and a scheduler keeps **`GATE_JOBS`** of them
running: default `min(4, nproc/4)`, so four here; **`GATE_JOBS=1` is the serial
gate**, the steps below one after another in the old order, each job's log
streamed to the console as it runs — the old log's lines, but **not** its bytes:
every job runs under `2>&1 | tee`, so `die`'s stderr arrives on stdout (PLAN.md's
gate-speed follow-up 5), 10g prints three new `was played` lines (D134), and the
timing table follows `check-all OK`. A job starts once every job it depends on
has passed, and the dependencies ARE the ordering rules: check-forge, lint (with 2b, its self-test, 2c, the public check, and 2d, the engine pin's installer) and build first and
alone; step 6 after step 5's recording; 6b's comparison after its two
recordings; 9c's report after its fourteen rows (`tools/ten-games.sh --run-row
N`, each row a job of the gate's own pool with all its assertions;
`ten-games.sh --jobs N` is the same thing standalone); 9c's rows and 9e after
Smoke, so an engine that cannot boot fails once; `node --test` after the six
step-10 jobs whose logs `MTGTABLE_WS_LOGS` names, while `npm run build` and `vitest run` start at once (D131); step 11's fresh half
and 12d after every recorder. Step 10's eight servers listen on **`WSPORT+0` ..
`WSPORT+7`** (all on `WSPORT` serially), 10i's table on `WSPORT+8` and
`WSPORT+18` (`WSPORT` and `WSPORT+10` serially), and 10j and 10k on `WSPORT+9`
and `WSPORT+10` (`WSPORT` serially). **Every job boots Forge in a home of its
own** (D129, amended at merge): `var/check-all/<run>/<job>/`, built as the job
starts by `tools/config.sh`'s `forge_home_make` — a `forge-home/` whose `res/` is
the jar's, a `userDir` and `cacheDir` of its own, an empty card overlay (D554: the game loads no custom card script), and a
`config.json` that is `config.json` with `forgeHome` pointed there and
`repoRoot` naming the checkout, so `Config.root()` (`var/games/`, `--deck
decks/…`, the header's deck `path`) resolves exactly as before; the job exports
it as `MTG_TABLE_CONFIG`. `tools/ten-games.sh` gives each row one of its own
(`var/ten-games/home-<seed>/`), serially and under `--jobs` alike; 12c keeps its
scratch home. Before it every JVM of a parallel gate shared `var/forge/`, whose
`achievements/constructed.xml` a JVM that exits mid-save leaves EMPTY for the next
reader (a caught `SAXParseException`; `docs/evidence/gate-speed.md` §3.2). Every
home starts with no preferences file, and a job fails if any JVM of it saved one
— so every JVM in the gate is under the preferences check, not only 9c's rows and
9e. The console prints a line as each job starts and ends, then the **TIMING TABLE** — every job's start and end in seconds
since the gate began, its seconds, its status and the 1-minute load average at
its end, and the run's wall time against the sum of its jobs' seconds —
also written to `var/check-all/<run>/timing.txt`; `var/check-all/<run>/gate.log`
is every job's log in the serial order, i.e. the log `GATE_JOBS=1` prints.
**Only the last `GATE_KEEP_RUNS` runs are kept** (default **20**, this one
included; polish-1, closing gate speed's follow-up 4): a run is ~4 MB since
every job keeps its Forge home in it, so the gate prunes the oldest as it
starts and prints `keeping the last 20 runs … (N there, K pruned)`. Only
directories named like a run id (`YYYYmmdd-HHMMSS-<pid>`, so name order is start
order) are removed, never the running one; anything else under `var/check-all/`
is left alone. A
failure starts no new job, TERMs every running job's whole process tree (found
through `ps --ppid`: only what this gate started), prints the failed job's log
tail, the table and a `check-all FAILED at step N` line — even for a job that
died of `set -e` without one, so D113's silent 141 cannot recur (D130) — and
exits 1. **Nothing is retried** (**D135**): a step that fails under the gate's
own load and never serially is a finding, reported with its log. What it runs, in the serial order,
is **thirteen numbered steps** (plus **twenty-seven** lettered sub-steps — **2b**, **2c**, **2d**, **6b**,
9b, 9c, **9d**, **9e**, 10f, **10g**, **10h**, **10i**, **10j**, **10k**, **12b**, **12c**, **12d**, **12e**, **12f**, **12g**, **12h**, 12i, 12j, 12k, 12l, 12m and **12n**; 9d and 10g
added by **M6**, 10h by **D291**, 10i by **D402**, 10j and 10k by **D428**, 12f by **D292**, 12g by **D296**, 12h by **D305**, 12i–12m by D352, D355, D371, D413 and D486's addendum (each one's header in `check-all.sh` says what it holds), 12n by **D515**, 2c by **D516**, 2d by **D556**, 9e by **match setup**, 12b and 12c by the 2026-09-27 hardening
pass, 6b by **spectating**, 12d by **the narrator**, 2b and 12e by **the guards
lane** — so the numbering and every
reference to "10d" stayed correct when they were added): lint
→ **2b**, the lint's self-test (`tools/lint-bridge-selftest.sh`, **D180**: every
rule the lint declares fires on a planted snippet, and a rule with no case
fails; about a second) → **2c**, the public check (`tools/public-check.sh`, **D516**: no
tracked text file names a home-folder path (Linux or macOS) or a personal mail address, on every machine, nor
the running machine's own home-folder name or host name unless its `ORDINARY` list holds them (CI's account,
`runner`, a word of this repository; **D557**) -- so the owner's names are guarded here, on the owner's PC, and
CI is the weaker guard for them -- but the three paths its ALLOW list names with their reasons (exempt from the
shapes, never from the machine's names), and its selftest
catches each planted; well under a second, and the build does not wait for it) → **2d**, the engine pin's installer (`tools/get-forge-selftest.sh`, **D556**: `tools/get-forge.sh` over a fake engine in `var/`, HOME a scratch home, the URL `file://` — the install, `--check`, the wrong hashes, the refusals under `~/forge`, `~/.forge` and outside `var/`, the hard-linked copy; a few seconds, no engine, no network, and the build does not wait for it either) → build → `Smoke` → a fresh `RecordMatch` into `var/` → **step 6, the value-level
drift check** (`tools/wire-drift.mjs` against `fixtures/games/g1.jsonl`: the same
non-state frames, event stream, phase walk and final board, every board cut at a
turn, phase or outcome event (`priority` and mid-game `combat` among it), and the
stack wherever both recordings caught the same items on it, flush boundaries
aside — **D113**, because under load the same game cuts its event stream into
different frames; the ids inside a `stats` event compared as a set in both modes,
**D121**, because their order follows HotSpot identity hashes;
`tools/wire-drift-selftest.mjs` runs first and must still reject fifteen drifts
and accept a reordered `stats` event; a key a later amendment added that g1
predates — amendment **M49**'s `keywords` — is removed from the fresh file and
said so, and an encoding g1 predates — amendment **M52**'s unblocked attacker,
`blockerIds: []` where g1 has the attacker itself — is read as the new one in
both files and said so, until g1 is re-recorded on purpose; `STRICT_G1=1` is the old byte-for-byte
diff) → **6b** (**spectating**, amendment **M47**, ~20 s): `./scripts/spectate.sh
--no-serve` records seed 5 of your deck against the villain deck PACED from seat 0
and at engine speed from seat 1 — `paceMs`, both handshakes' `match` with each
seat's own `yourProfile`, the recorder's dwells, redaction — and
`tools/same-game.mjs` must call the two the same game and a one-life-point mutant
not
→ three fresh `MtgTable` sessions (`--transport null`, the scripted
`--transport console` smoke, and `--transport auto --seed 11`) → **9b**, the
ADVISORY fixture-drift check (`tools/fixture-multiset-diff.mjs`: re-record seed 42
and compare it against `fixtures/games/human-auto-42.jsonl` as a multiset with
`seq` stripped, because the fixtures are stable in content and not in frame order;
never an exit code unless you pass `DRIFT_FATAL=1`, skipped by `SKIP_DRIFT=1`) →
**9c**, **M5's exit criterion** (`tools/ten-games.sh`: ten consecutive
`--transport auto` games at seeds 1..10 alternating `decks/pacho-shield.dck` and
the five probe decks, eight assertions each plus **M6's 6b**, which requires
every seat recording of the run to carry the comfort block — see that file's own
header — and the single most expensive thing in the gate; `SKIP_TEN=1` skips it,
and skipping it means the exit criterion did NOT run; **match setup added rows
11–14**, your deck against `decks/doom-legion.dck` — named once, in
`tools/villain-deck.sh`, which 9e sources too — under four of the engine's six AI
profiles (Default, Cautious, Reckless, Experimental; Forge 2.0.16 also ships Hard and Hardest, D553), each asserting the profile's values read back from the in-game AI and
no Forge preferences file touched; they prove the profile reaches the engine, not
that it changes the play, `docs/evidence/match-setup.md` §P) → **9d** (**M6**), the
**`sideboard` ask**, which needs a session that survives `over`
(`--probe --games 2` on `decks/sideboard-probe.dck`: the ask fires between the
two games and is answered with a legal, main-sized, non-identity deck) → **9e**
(**match setup**, amendment **M44**), one game of your deck against the villain
deck under `--ai-profile Reckless` — `over`, zero UNIMPL, redaction,
`hello_ok.match` equal field for field to one rebuilt from the two `.dck` files,
the profile's values read back from the in-game AI, **no Forge preferences file
touched** (`~/.forge/preferences/`, `var/forge/preferences/` and the job's own
home's fingerprinted before and after), and `--ai-profile NoSuchProfile` refused before
`FModel.initialize`, naming the engine's six profiles; it runs even under `SKIP_TEN=1` →
**eight fresh `--transport ws` servers** — the `ws-smoke` doorstep test (10a), its
`--disconnect-mid-ask` variant (10b), a whole game through
`tools/ws-auto-play.mjs` (10c) — which since **D291** is also the observer step:
a `tools/ws-observe.mjs` follower joins before the session exists and its whole
stream must be the bridge log's s2c frames, same `seq`, `type` and body bytes, no
gap, no duplicate, nothing out of band, and agree with the seat's client log
(`ws-observe --check`, which also accepts a late joiner only with the catch-up
M50 promises); and the seat runs `--observe-at-ask`, holding its first `ask`
unanswered while a second observer joins, which must be caught up on that ask
byte for byte (exit 10 otherwise; with `admitObserver`'s ask loop removed it
fails while the build's self-tests stay green) — that same client with `--refuse-first-ask` (10d),
which drops the socket on the first `ask` FRAME and is the only thing in the repo
that exercises `ReplyPool.cancelAll()` with a game thread actually parked (the
gate asserts the server's own `cancelling 1 pending ask(s)` line), and
`ws-smoke --concede-before-input` (**10e**), which concedes from inside the
`hello_ok` handler before the engine has asked this seat anything and is the only
thing that reaches amendment **M11**'s `over`-with-no-`gameOver`-`state` branch,
asserting `OVER WITHOUT A gameOver STATE` and `CONCEDE BEFORE START` on the
server's stderr and deliberately NOT running `check-redaction.mjs`, because a
four-line session has no `state` frame and the checker calls that a failure (see
PLAN's M4 follow-up 8), and **10f** (M5), `ws-auto-play --probe` at seed 42,
which is the only thing anywhere that sends the `clickAbility` **act** from a
client rather than answering an `ability_menu` by index (asserted `>= 1`, and
none of them unresolvable), and **10g** (**M6**), the milestone's own command:
**three games back to back over one socket** (`--games 3 --comfort`), which is
the only step where a session outlives an `over`, exercises both
`HostedMatch.continueMatch()` and `restartMatch()`, and asserts M6's five typed
acts by the **effect** each had on the next `state` (`passPriority` is a count
and the step says so). **It plays `decks/yield-probe.dck`** — 22 Thallids, one
mandatory upkeep trigger each — and passes `--require-yield-repeat`, which is
what turned auto-yield's *behavioural* half from a printed number into an
assertion: the same `yieldKey` comes back to the top of the stack every turn,
and after `yielded:"yes"` the engine must raise **no** `input` carrying
`buttons.ok.enabled` while it is there (`chooseSpellAbilityToPlay` returns null
without raising an `InputPassPriority` at all). Measured at seed 13:
`repeats=4`, `promptsWhileOnTop=0`. **Since D136** 10g also holds the undo window
(`MTGTABLE_HOLD_UNDO_WINDOW_MS=1000`) and passes `--require-late-undo` — the
server's `undo window` line and, since polish-1, the client's `undo(late)=ok`
are each grepped, so dropping either half fails the step: an
`undo` sent on the state a mana payment flushes must draw `notice {title:"Not
now"}`, and `undo`'s effect is proven by a second undo that floats one of the
seat's lands at priority and undoes it while the engine is parked. **Since the 2026-09-27 hardening pass 10g's
server runs with `MTGTABLE_HOLD_GAME_END_MS=2000`** (**D114**, amendment **M45**):
each game's thread is held 2 s after its `over`, so the client's instant
`newGame` always arrives before Forge has finished the game, and the step asserts
the bridge QUEUED it and RELEASED it (`NEW GAME QUEUED` / `NEW GAME RELEASED`),
that no game ended with `OVER WITHOUT A gameOver STATE`, and that every game's
log carries a `gameOver` state — the window that, unheld, ended game 3 at once
once in two runs; `ws-auto-play` itself exits **8** on an `over` with no
`gameOver` state in front of it. **10h** (**D286**, **D291**) is the idle limit:
a `--idle-timeout 3` session with nobody in the seat and an observer attached
must print `ABANDONED`, exit 1 without `MTGTABLE OK` and close the observer, and
a second one whose seat `ws-smoke --hold 6` takes before the session exists and
holds idle for twice the limit must end in its concede's `over`; about 25 s, on
`WSPORT+7`. **10i** (**D402**, **D403**, amendment M59) is a table of two: two
automated seats (`--humans 2 --transport auto`) play a whole game, both seat
logs through `check-redaction.mjs` and then `tools/check-seat-pair.mjs` against
each other (since D406 that game is game 2 of a best of three: the previous
game's loser is the one asked to play or draw and takes turn 1, both handshakes
say 2 of 3 with the score from their side, the headers carry each seat's
consent and `result.json` names the winner), and `tools/ws-two-humans.mjs` plays three scripted two-client games
on the table port (`concede`, `claim`, `timeout`), each auditing its pair the
same way; about two and a half minutes. **10j** (**D428**) is the adversarial
seat: `tools/adversary/adversary.mjs` plays amount-probe, search-probe and
number-probe (seed 7) answering every ask first with the illegal answers
`tools/adversary/answers.mjs` builds from its wire fields — each must come back
as the same question with a `reason` (M67/M68) — then legally, and once a turn per
input class sends an act the engine must refuse; a leak, a legal answer refused
or a required kind never refused fails it. **10k** (**D427**) runs
`tools/ws-cost-probe.mjs` on `decks/cost-probe.dck` (a click on a permanent is a
menu first, every give-up cost prompt has a Cancel that undoes the activation,
a land still taps) and then the adversary on the same deck. Each of 10a–10g and 10h's second session is asserted for exactly one `over`,
`over` last, and its log through `check-redaction.mjs` — including the CLIENT
log, which is a different shape on purpose. Then `check-redaction.mjs` over the
committed fixtures (`games/` **and** `synthetic/`; `games/` is the living corpus,
and the frozen `games-2.0.14/` is read only where `web/CLAUDE.md`'s *Two corpora*
says, D555) *and* every fresh recording →
`check-redaction-selftest.mjs` and `check-seat-pair-selftest.mjs` → **12b**, `node tools/build-workshop-catalog.ts
--check` (the workshop's generated `catalog.json` is byte for byte what `decks/`,
`fixtures/games/` and `cues.json`'s card names make; it needs no `node_modules`,
so it runs under `SKIP_WEB=1` too) → **12c**, `tools/check-engine-crash.sh`
(**D115**: a card script no Forge can build — the ApiType `NoSuchApiType`, D553 — placed in a SCRATCH Forge
home under `var/crash-probe/` through `MTG_TABLE_CONFIG`, must fail both
`MtgTable --transport null` and `RecordMatch` — exit 1, promptly, `ENGINE
CRASHED` and the cause on stderr, and a frame log that ends in an error `notice`
and a null `over` and never names the card; twenty assertions, about 8 s, and it runs under `SKIP_WEB=1` and `SKIP_TEN=1` too) → **12d**,
`tools/narrate-selftest.mjs` (**D123**: the narrator over every fixture and every
log this run recorded, 6b's two spectate recordings among them, named one by one
rather than globbed out of `var/`, each client log paired with the bridge's log of
the same game; about a second) → **12e**, `node tools/build-deck.ts --check`
(**D183**: every AI deck is byte for byte what its `decks/specs/*.json` builds,
every name re-resolved against the local card index `var/cards/cards.sqlite` —
which only `node tools/card-library/build.ts` makes, so a checkout without it
FAILS 12e with that command, and `SKIP_DECKS=1` skips it and says so; about a
tenth of a second) → **12f**, `tools/coach-helper-selftest.mjs` (**D292**: the
coach helper ForgeCoach calls instead of the Claude API, against a FAKE `claude`
first on its PATH — never the real CLI, so no login and no network; about seven
seconds) → **12g**, `tools/cubelab.sh` at its smallest (**D296**: two grid drafts
of the synergy cube at seed 7, one game each on one worker, then the report —
four legal lab decks, a winner per game, turn 1 where it was forced; about 30 s,
its worker homes under the job's own) → **12h**, `python3 -m unittest discover -s tools/ml/tests` (**D305**:
the ML dataset's encoder over every committed recording with the hidden zones
scrambled, which must change no feature; the numpy half is skipped, and says
so, where numpy is missing; about thirty seconds) → **12n**, `python3 -m unittest discover -s
tools/atlas/tests` (**D515**: the move atlas's `labels.py` and `compare.py` over `fixtures/atlas/night`
against golden counts, a release built from it clean and byte-identical twice, and the release's scrub check
failing on each planted machine path, name and rules text; and, since **D538**, `agreement.py`'s read of the label
probe's rows, over rows its test writes itself; a second or two) → `npm run build && npm test`.
`SKIP_TEN=1` skips 9c, about six of the serial gate's fifteen minutes.
**The gate runs on the pinned engine or not at all** (D556, the review): it
refuses to start when `forge_jar_is_pinned` is false — a `FORGE_JAR` left in
the shell naming another jar, or a `config.json` naming one — unless
`GATE_UNPINNED_OK=1` says the run measures another engine on purpose, and the
first line of the console and of `gate.log` names the engine either way
(`check-all: engine: pinned Forge …` or `… UNPINNED …`). No merge stands on an
unpinned run. A `FORGE_JAR` holding the pinned jar's own path is pinned (the
check compares files), so nothing the repo itself runs trips it.
**The gate's ports are not the live ones:** `WSPORT` defaults to **9644**, so a
parallel gate's step 10 takes 9644..9654 and 9662, clear of 8642..8646 (the
bridge, the coach helper, the draft room, the lab runner's status server and the
table), and `check-all.sh` refuses a `WSPORT` whose span `WSPORT` .. `WSPORT+18`
covers one of those (the base was 8644 until 2026-10-19, when a parallel gate's
10b landed on the lab runner's 8645). Pass `WSPORT=<n>` to run two gates at once
— step 10 starts **eight** servers: on `WSPORT`, one after another, serially; on
`WSPORT` .. `WSPORT+7`, at once, in parallel.
**`GATE_ONLY="<job> …"` runs those jobs alone** (**D291**), over a build you
already made — their dependencies are not run — and says it was a partial run:
it is for re-running a step while you work on it, and it is never the gate.
**Adding a step is adding a JOB** (D129): a function that prints its own `===`
header and calls `die`, one `job <id> <step> both <function> "<deps>"` line in the
table at the bottom of `tools/check-all.sh`, in the serial order — and then the
three questions the scheduler cannot answer for you. What must pass before it
reads anything (its deps)? Does it write a frame log (add it to `RECORDERS`, so
step 11's fresh half and 12d wait for it — and to 12d's list)? Does it need a
port or a `var/` path another job uses (give it its own: two jobs never share a
game id, a log name or a port)? Its Forge home comes with the job (`job_home`),
so a new JVM step needs nothing for that. A job reads no variable another job sets — a
path more than one job needs is a constant at the top of the file.
**Every JVM step runs under `timeout`** (`GAME_TIMEOUT`, default 300 s,
overridable in the environment): a gate whose failure mode is "hangs until
someone notices" cannot catch the one defect class M2's threading work is most
exposed to.

**CI runs the gate's engine-free half, and only that**
(`.github/workflows/checks.yml`, on every push to `main` and every pull request;
`docs/handbook.md`'s *Continuous integration*). Four jobs on `ubuntu-latest`: **`web`**
(`npm ci`, `npm --prefix web run build`, `npm --prefix web test` on Node 24 —
hermetic because `MTGTABLE_WS_LOGS` is unset and `web/public/art.json` is absent,
and every reader of it already falls back to the empty index), **`bridge`**
(`tools/lint-bridge-selftest.sh`, `tools/lint-bridge.sh`, 2d's `tools/get-forge-selftest.sh`, `tools/check-forge.sh`, then `./bridge/build.sh` — javac
and its eight self-tests, on Temurin 21's JDK: this machine's Ubuntu JRE happens
to carry `jdk.compiler` and `jdk.jdeps`, and a Temurin JRE image is not built
to) and **`redaction`** (`check-redaction.mjs` over `fixtures/games/` and `fixtures/synthetic/`, the
checker's selftest, 12d's `narrate-selftest.mjs`, step 6's
`wire-drift-selftest.mjs`, 12b's catalog check, 2c's public check, 12f's coach helper, 12h's
standard-library half and 12n's atlas tests; not 12e, whose card index only
the network build makes — D183) and `ml` (12h in full: the `tools/ml` suite with
numpy and zstandard in a venv, failing if one of their tests skips — D383). **It installs the engine the way a
checkout does, and the pin holds there**: the bridge job reads the version and both
digests from `tools/forge-engine.json` (D556) for its cache key, restores or installs
`var/forge-engine/<version>/` with `tools/get-forge.sh` — Forge's tagged official release,
never `daily-snapshots` (D109, D110), every byte checked against the pin — runs `get-forge.sh
--check`, then `check-forge.sh` with no `FORGE_JAR`, so the pin's own assertions run (hard
rule 9: `config.json` names the engine). The installed engine (jar, `res/`, `.verified`) is
cached in the Actions cache under a key naming the version and both digests — never in git,
never as an artifact; `res/` comes with it because `bridge/build.sh`'s `get-forge.sh
--if-pinned` wants a verified install, not because a self-test reads it. The build needs no
`make-forge-home.sh`: none of the eight self-tests boots an engine or reads `res/` (measured:
`OverRaceSelfTest` and `ActGuardSelfTest` pass over an empty Forge home with no profile and
write nothing outside `var/`); **a self-test that starts needing a Forge home fails CI first**.
The job runs `make-forge-home.sh` after the build, for the web tests that read Forge's card
scripts (D557): every importer of `web/test/engine-scripts.ts` skips in the `web` job, which
has no engine, and runs here under Node 24 with `MTGTABLE_REQUIRE_ENGINE=1`, where a missing
engine fails instead; the gate's step 13 sets the same variable, and
`web/test/engine-tests-ci.test.ts` holds the list and both settings. Everything that plays — Smoke, the recordings,
the drift check against them, 6b, 7–9e, step 10's servers, 12c and every check
over what they produce — and `tools/arena-bench.mjs` stay local. **A green CI run
is a subset of a green gate, never a substitute: `check-all.sh` is still what you
run before saying you are done.**

## The engine pin — the conventions D556 added

`tools/forge-engine.json` pins the engine by its bytes, `tools/get-forge.sh`
installs it under `var/forge-engine/<version>/`, and `docs/decisions/D556-engine-pin.md`
is the decision. It is on while `config.json`'s `forgeJar` names
`var/forge-engine/<version>/<jarName>` (relative paths are the repo root's), as
it has since the switch to Forge 2.0.16 (2026-12-07, D553); a `forgeJar` that
names any other jar turns every piece of it off. Five rules:

1. **The pin has one source: `tools/forge-engine.json`.** `config.json` carries
   the path and nothing else — no `forgeJarSha256`, no `forgeVersion` (report 14
   §5.2 had them; two copies of a hash must agree, one cannot disagree).
   `check-forge.sh` reads the json; CI reads the json;
   `web/test/forge-engine-pin.test.ts` fails a tree whose `config.json` names the
   pinned jar while the workflow does not read the json, or the reverse, and a
   workflow that reads it and still spells a digest. A new engine is a hand edit
   of that file from the release's real bytes, reviewed like code; nothing
   updates it.
2. **`get-forge.sh` writes only `var/forge-engine/`.** Its guard resolves the
   target through symlinks (a lane's `var/` is a link to lane 1's) and refuses
   anything that is not `<var/, resolved>/forge-engine/<version>` or that lies
   under `~/forge` or `~/.forge`; `get-forge-selftest.sh` plants each case.
   Every source — an archive in `var/forge-engine/`, another checkout's verified
   copy, the URL — is checked by bytes and sha256 before use; only the jar,
   `res/`, `build.txt` and `LICENSE.txt` are extracted; `.verified` is written
   last and the tree moves into place with one rename.
3. **One copy on disk.** Another checkout's verified engine is hard-linked, never
   copied, where the filesystem allows; the installed files are read-only so no
   checkout can edit another's through a link, and `.verified` is always the
   checkout's own file.
4. **Every entry point installs it, nobody types it.** `bridge/build.sh`,
   `make-forge-home.sh`, `play.sh`, `spectate.sh` and the lab runner's prepare
   run `get-forge.sh --if-pinned`, a sha256 of the jar once verified; and
   `bridge/build.sh` (and the runner's prepare) re-make `forge-home/` when its
   `res/` is not the configured jar's, so a checkout never boots one engine's jar
   over another's card scripts.
5. **`FORGE_JAR=` stays the way to measure another engine.** An explicit
   override of another file prints `UNPINNED ENGINE` in `check-forge.sh` and
   turns `--if-pinned` off; it is never a failure, so `audit-deck.mjs` against the
   next release keeps working (report 14 §0).

## The redaction checker's flags

**Never pass `--pre-amendment` to `check-redaction.mjs`.** It downgrades a
missing `owner` / `token` / `alt` / `library.cards` to a warning, and those four
absences are exactly what the gate exists to catch. It is there to read a log
recorded before 2026-09-11, and nothing in the repo is one.

**`--client-log` is different and is safe to pass** (amendment M17): it relaxes
the `seq` continuity rule, and nothing else, for a log a *client* wrote
(`tools/ws-auto-play.mjs --log`), where a verbatim re-delivery and a forward gap
are amendment M10 rather than a dropped frame. It is auto-detected from the
header's `recordedBy:"client"`, so you rarely have to type it; every content
assertion is unchanged either way, and a bridge log under `var/games/` keeps the
hard monotonic rule.

**And never pass `--opponent-library-ok`,** which gets the identical treatment:
it downgrades "a seat other than the viewer has full cards in `library.cards`" —
the single largest hidden-information surface in the game — from a failure to a
warning. The shape is legitimately reachable (Opposition Agent, Bribery, Gonti)
and **nothing in the repo passes it**, so the day a recording needs it is the day
someone types it on the command line and says why in the commit message.

`--partial` is the watch runner's flag (D440, `tools/watch-runner.mjs`) and is
safe to pass only on a prefix of a game still being written. It skips the three
coverage checks (no state frames, nothing redacted, no named card in the
viewer's hand) and leaves undecided the complaints a later line could cure (A4/A6
on a last `state` whose `ask` may be the next line; an M55 decision whose next
state is not written yet); every leak rule and every exact-shape rule fails a
prefix as it fails a whole file. Exit 0 is a full pass, 3 a pass that stops at
`decided=<bytes>` or skipped a coverage check, 1 a failure. A finished recording
is still checked without it. `check-redaction-selftest.mjs` holds every control
to the same verdict under it and sweeps prefixes of the committed recordings.

`--empty-hand-ok` is the move atlas's flag (D460), passed by
`tools/cubelab/atlas.ts` for its branch logs and by nothing else. A branch
forked late in a game can end with the opponent's hand empty in every frame,
so "not one card was redacted" (or, from that seat, "the viewer never saw a
named card") has nothing to find. The flag makes either one a WARN only where
the file itself proves the hand in question was empty: hand count 0 in every
state, every state listing every seat (D463), and for the opponent no `library.cards` entry and no card in a hand or
library they own listed in any frame — except the one top card rule A3 itself
vouches for while a "play with the top card revealed" permanent is listed on
their battlefield (D501: J181's Oracle of Mul Daya beside an empty hand; D513:
the zone's player, not the card's `controller` field, which leads the listing by
a frame while a control exchange resolves), which is public, and
then the WARN says their library listed only its revealed top card (A3). A full
opponent card, a non-zero count with no stub, or a library card A3 does not
vouch for still fails under it, and every leak rule is unchanged;
`check-redaction-selftest.mjs` holds both.

Rule A9 also admits hideaway's look -- an opponent's face-down card whose latest move into exile came from its owner's library as the dig of one entry of a permanent, whoever owns it (an entry is a zone event onto the battlefield, a flicker included, or a first listing after a state without it, never in the log's first frame): a trigger's `cast` naming that permanent, the card owner's (the cast's `controller`: hideaway digs "your library"), in the entry's frame or the next (after its entry in event order, or with it listed the frame before; a creature spell's own cast never) came before the dig, and the `resolved` paired with that cast (a permanent's newest open trigger cast; an `unstacked` with no `resolved` before it closes a countered one) follows the dig in its frame or comes in the next, is not `fizzled`, and comes within 10 state frames of a cast in the entry's frame or 3 of one in the next (`RESOLVE_WITHIN`, the survey's longest) -- timed from the trigger's resolution, never from the entry alone -- and it is the only dig of the log tied to that entry (one per entry, not per id: a flicker is a new entry with its own card), carrying its `alt` from the frame in which (or the one after which) the viewer took that permanent from the card's owner -- a change of its controller from that player to the viewer, the viewer's own permanent taken back included -- or from the one before, when that frame carries the `attach` onto the permanent of a card whose stack item, the viewer's, is still on the stack, and the next state frame lists that take (the snapshot cut inside the aura's resolution; the complaint waits for that frame, undecided under `--partial` while no later state is in the prefix), and keeping it while the card stays in exile, in consecutive frames, with no zone event naming it -- whoever controls that permanent afterwards, and whether or not it is still on the battlefield (J182: Burglar's Plot exchanging the opponent's Watcher for Tomorrow; J183: the Watcher given back, or dead, and the alt kept until its card moves -- CR 702.75a's "any player who has controlled", which Forge keeps in the card's `mayLookFaceDownExile` until it moves, `ForgetOnMoved$ Exile`; J187: the opponent reanimated the viewer's own Watcher, its dig the opponent's, and the viewer's Control Magic took it back, the alt a frame ahead of the listed take in one log) -- counted in the `alt blocks` stats as *an opponent's hideaway card*; a card exiled from a hand (foretold), dug with no host trigger or no resolution after it, dug after its trigger's resolution or before its cast, dug beside another permanent's entry or the log's start, moved while granted, named again after a frame without its alt with no new take, named with no take or under a take from a player other than the card's owner, or ahead of the take without that attach, two frames ahead of it, or ahead of a take that never comes, never; and the bridge's own gate is `canFaceDownBeShownTo` (D502, D505, D512).

An M55 decision may name an id no state frame lists when, as of the first state frame after the decision, the zone events show a token born onto the viewer's own battlefield and last there or in its graveyard, or a card moved from the viewer's own hand onto the stack with no stack instance — counted as *entered between frames*, never a problem; anything else stays a failure (D481).
It may also name the viewer's own token that ceased to exist before the decision — born onto the viewer's battlefield in that window or listed there by a state in it as its own token (`token`, controller and owner the viewer), its latest move from the viewer's battlefield into the viewer's own graveyard or hand — a stale target Forge's AI left on a play, counted as *ceased to exist*; exile, a library or another seat's zone never (D485).
It may also name a spell copy on the stack, either seat's (a replicate, storm or Fork copy, made on the stack and so in no zone) — a `cast` event names it in the state frames up to the first one after the decision that records any event, no state lists it as a stub or lists it at all before that cast, every zone event naming it goes from and to only the stack, a battlefield, a graveyard or nowhere (a null zone), and no `unstacked` event took it off before the decision's state — counted as *spell copies on the stack*; a hand, a library, exile or a stub never (D495).
It may also name a card the engine revealed to the seat and then moved where the seat sees it — a `reveal` line of the seat (protocol M78: `{seat, cardIds, zone, owner}`, Forge's `PlayerController.reveal` as the seat's recorder writes it, with no flush) strictly after the decision's state frame and strictly before the decision names the id, a zone event in the states after that frame up to the first one after the decision moves it into a battlefield, a graveyard, the stack, the command zone, exile or the viewer's own hand, and neither the decision's state nor the next lists it as a stub (a cascade's "cast it?" asked inside the resolution whose frame the recorder held) — counted as *revealed to the seat, then moved where it sees them*; a reveal alone (a peek), before that state frame, after the decision, or of another seat never, and whether the card hid again before the ask is the bridge's own gate (D496).
It may also name another seat's token that ceased to exist -- listed by a state in the window as that seat's own token on its own battlefield (`token`, owner and controller that seat), its latest move from that battlefield into that seat's own graveyard or hand, or straight off it to nowhere, and neither the decision's state nor the next lists it as a stub (J182's Goat Token, offered by Eye for an Eye's "choose a source" by last known information) -- counted as *ceased to exist, another seat's token*; a birth alone, exile, a library, another seat's zone or a stub never, and the bridge's own gate is `Decisions.visible` (D503).
It may also name another seat's spell cast from its hand while the recorder held the batch -- the decision's state lists it as a stub in that hand, its latest move in the window takes it from that hand onto the stack after that state, a `cast` event names it from that move's state up to the first state after the decision, and neither the next state nor that one lists it as a stub (J182's Kormus Bell, targeted by Force of Negation) -- counted as *entered between frames, an opponent's cast*; no cast, a move into a library or exile, a move from another zone or an id never a stub there never, and the bridge's own gate is `Decisions.visible` (D504).
A target record's part left empty answers `target:none`, listed only beside the record's `min` -- 0, or 1 and more with `complete: false` and `why: "NO_TARGET"` (M76); a null answer fails, except J171's legacy shape -- `target`, `forge`, `targets`, two or more `target:<id>` or `target:p<id>` options and no `target:none`, none of `min`, `why`, `complete`, `hidden`, `explore`, `search`, in a log whose header carries `lab.atlas` and a `startedAt` before `LEGACY_NULL_TARGET_BEFORE` (2026-10-26T18:00Z) -- counted as *legacy null target records* (D487).

## The coach helper — the conventions D292 added

`tools/coach-helper.mjs` lets ForgeCoach coach through the Claude Code CLI the
owner is already logged in to, with no API key; `scripts/play.sh` starts it on
`coachPort` (8643) beside the bridge. Its header is the contract ForgeCoach is
built against, and five things about it are rules:

1. **The contract changes in both repositories or not at all.** The paths, the
   JSON shapes, the NDJSON lines (exactly one terminal `done` or `error`), the
   port and the Origin and token rules are what ForgeCoach's code reads; a change
   is a new decision and a change on ForgeCoach's side in the same breath.
2. **Claude runs with nothing to act with.** `--tools ""`, `--strict-mcp-config`
   with no config, `--no-session-persistence`, `--permission-mode dontAsk`,
   `--max-turns 1`, an empty temp working directory, the user text on stdin.
   **Never `--dangerously-skip-permissions`** or `bypassPermissions`, and never a
   tool: a coach needs none to answer, and a call with no tool cannot read the
   disk, the engine's logs or anything past the redacted prompt it is handed —
   so it is no way around hard rule 8.
3. **It is M50's and M51's door, not a new one**: the Origin list is
   `wsAllowedOrigins`, read the way the bridge reads it; `--lan` takes the
   bridge's own token (in the environment, never argv) and the token is never
   logged.
4. **Its self-test never runs the real CLI.** `coach-helper-selftest.mjs` (gate
   12f, CI) puts a fake `claude` first on PATH; a real call costs the owner's
   usage and needs a login CI does not have, so it is measured by hand
   (D292's *Measured*).
5. **One `claude` at a time; the rest queue** (**D325**). `/coach` runs one
   question and queues up to `--queue-max` more (a 429 past that). Anything the
   queue adds to the stream (`queued`, `running`, the `superseded` error's
   `code`) is a line an older client ignores, and anything it adds to `/health`
   is a new key: a D292 client must keep working unchanged.

`POST /vision` (D362) is `/coach` with images, for ForgeCoach's photo to
pool: the images go to the CLI on stdin as one stream-json user message
(`--input-format stream-json`), so rules 2 to 5 hold for it unchanged — no
tool, no file, nothing in argv, the same queue.

The match launcher (D303, amendment M53) is the helper's second route:
`GET`/`POST /match` in `tools/match-launcher.mjs`, contract
`docs/match-launcher.md`. The first four rules above hold for it — rule 1 in
particular: its shapes change in both repositories or not at all. Beyond them:
the helper only writes `var/match/` and signals `play.sh`, which alone stops
and starts the engine and never lets two run; browser text goes into `.dck`
files through the strict name patterns and never into a path or a command
line; and the AI's deck leaves the helper as a name and a count, as on the
wire. Its self-test, `tools/match-launcher-selftest.mjs`, drives the real
`play.sh` against a fake engine (`MTGTABLE_TEST_FAKE_ENGINE`, a test seam
nothing else may set) and runs in 12f and CI beside the helper's own.

With the launcher on, the engine ending does not end `play.sh` (D308): in
`--engine-only` and `--lan`, when the bridge exits (a finished match, D286's
idle limit, a crash) `play.sh` falls asleep with no JVM, keeps the helper, and
starts the bridge again on the next `POST /match`; `/health` says `"engine":
"running"|"idle"`. It gives up by itself after `--idle-exit-after <minutes>`
(240; 0 never), and Ctrl-C and SIGTERM stop everything as before. Without the
launcher (`--no-match`, `--no-coach`) and in the bare board mode the old exit
stays. `POST /engine/start` wakes it on the last setup (plain Play; D381: an
optional `{"aiProfile"}` body swaps the setup's profile, never its decks; D384:
every wake a fresh `--seed` unless the body names `{"seed"}`), and a
second `play.sh --engine-only` beside a live helper wakes the first and exits 0
instead of clashing on its ports. The self-test's fake engine takes the bridge's own `--idle-timeout` to
exit on cue.

Watching two bots (D440) is the helper's `/watch`, in `tools/watch-runner.mjs`,
contract `docs/watch-bots.md`: it starts `tools/cubelab.sh watch` (one grid
draft by the lab's drafters, then a paced best of three from seat 0's eyes) one
at a time, and serves its `draft.json`, `match.json` and game logs. Rule 1 holds
for its shapes. Nothing from the request but a checked cube id, numbers and
drafter and player ids from the runner's own lists (D443) reaches a path or the
command line; an `llm:` drafter runs under the helper's per-watch cap and the
fallback stop (D442); it writes only `var/spectate/watch-*/`,
its own Forge home and the redaction check's scratch copies (`var/watch-check/`,
removed after each check); a game route sends only lines that already passed
`check-redaction.mjs` (it checks the log's complete-lines prefix whenever a
request needs bytes past the last check), and a game that fails is refused from
then on and stops the watch; a GET starts and stops nothing. Its self-test, `tools/watch-runner-selftest.mjs`,
drives a fake watch and runs in 12f and CI.

## The cube lab — the conventions D293–D297 added

`tools/cubelab.sh` drafts a two-player cube with two Forge AIs, builds their
decks and plays them, for the owner's cube design; `docs/guides/cube-lab.md` is
the manual (every flag, every weight, the JSONL), `docs/evidence/cube-lab.md`
what was measured, PLAN.md's *The cube lab* the status. Five things about it
are rules:

1. **The lab is a tool beside the game** (**D293**). Nothing the engine, the
   bridge, the wire, the board or the arena reads comes from it, and it opens no
   socket. Its one Java file, `tools/cubelab/CubeLab.java`, boots the engine
   through `mtgtable.Bootstrap`, seats every AI through
   `Bootstrap.createAiPlayer` (or `createAiSeat` when it records, for the
   decision records, or a seat spec names a policy: D347), reads decks with `DeckSerializer.fromFile`, names
   no `CardView`, starts no thread and hops onto no game thread — each game is
   started from `main` with `GameAction.invoke`, as `RecordMatch` starts its
   one; the lint scans it like every `tools/**/*.java`. Everything else is
   TypeScript under `tools/cubelab/`, pure where it can be, tested in
   `web/test/cubelab.test.ts` (and the evolve loop, D299–D300, in
   `web/test/cubelab-evolve.test.ts`).
2. **A draft and its decks are a function of the seed** (**D294**). Every
   random choice of a draft goes through `tools/cubelab/rng.ts` seeded from the
   draft's seed — never `Math.random`, never the clock, never the worker that
   plays it — so the same seed gives the same picks and decks under any
   `--jobs`. Only the games may differ between runs.
3. **Every worker JVM has a Forge home of its own** (`forge_home_make`, under
   `var/cubelab/homes/<k>/` or `CUBELAB_HOME_ROOT`), and a run that finds a
   saved preferences file in one fails (hard rule 11, D107).
4. **Every number the lab decides by is a named weight** in
   `tools/cubelab/weights.ts`, documented in the guide's table and recorded in
   the run's `run.json`. A new knob is a weight, a row in that table and a line
   in the defaults, in the same change — never a literal in the logic. The
   evolve loop's thresholds and fit weights are the same kind of thing in a
   table of their own, `EVOLVE_DEFAULTS` in `tools/cubelab/evolve.ts` (D299),
   with a row each in the guide's *The evolve knobs*.
5. **`meta.json` schema 1 is ForgeCoach's contract** (**D297**). Its keys and
   their meaning (`tools/cubelab/meta.ts`'s header; the guide's *meta.json*)
   change in both repositories or not at all: a field may be added, while a
   renamed, removed or redefined one is schema 2 and a change on ForgeCoach's
   side in the same breath. `fixtures/cubelab/mini/meta.golden.json` holds it.

The move atlas's second half, from a finished spine folder to label rows, the night's reads and the public
dataset, is `tools/atlas/` (D515): the eleven scripts the atlas nights wrote into their job files, moved
byte for byte but for their paths and their scan stamp, then `release.py` and `make_fixture.py`, each header
the script's manual. `docs/guides/move-atlas.md` is the guide (the method cited, one spine on another
machine, the label row's field dictionary, the release), and gate step 12n runs its tests over
`fixtures/atlas/`.

## The narrator

**The narrator (D123) tells a frame log as a story, and it is hard rule 8's
third reader.** Its one implementation is `web/src/story/narrate.ts` (**D124**:
pure, erasable TypeScript, no import at all), and `tools/narrate.mjs` is a shell
over it that reads the file (Node 24 imports the `.ts` by type stripping): the
`events` of each `state` say what happened and when, the
snapshots say what each id is, and one function, `faceOf()`, reads a card's face
— a stub yields nothing whatever else is on it, a face-down card with no `alt`
yields "a face-down card". **A name is read from the event's own frame or the one
before it and never remembered**; a zone move names the card from its source in
the frame before, and everything else takes the **latest view** — if this frame
holds the card concealed, it is concealed (protocol invariant 10;
`disjoint.jsonl`'s face-down Ashcloud Phoenix is the case that made it a rule).
`tools/narrate-selftest.mjs` holds that over every fixture and every log the gate
records — ids concealed in every appearance are never named, no card name in
`decks/*.dck` that the log never shows is ever printed, every name is backed by
its two frames — with six negative controls, a client log whose verbatim
re-deliveries (M10) must narrate nothing twice and whose skip rule may drop no
frame it holds (the pair check runs both ways since polish-1: a moment is
excused only when its frame never reached the client — before it connected, in
a gap its story counts, or after it left; 12d pairs each of step 10's
client logs with the bridge's own log of that game), and two golden files under
`fixtures/narrate/`. **A change to the narration is a `--write-golden` and a read
diff, never a hand edit of the goldens.** The same module is the `#story` page's
narrator (D125, `web/CLAUDE.md`'s *The story page*), so a sentence changed for one reader is
changed for both, and the CLI's output did not move by a byte when it moved there
(D124, `docs/evidence/story.md` §1).

## Card library — the conventions D90–D94 added

Six, and the thesis is one sentence: **public card data, a tool beside the game,
and nothing the game depends on.** On the user's request of 2026-09-27 README's
card-library NON-GOAL was lifted *in part* (**D90**): a local index of every card
(`tools/card-library/`) and a browser for it (`#cards`, `web/src/cards/`) exist as
dev-server tools. Report 03 §4 is the spec, `tools/card-library/README.md` the
manual, `docs/evidence/card-library.md` what was measured, and PLAN.md's *The card
library and the card browser* the status and twelve follow-ups. Hard rule 8 is the
engine wire's and does not govern public card data — but the web client's own
conventions all still hold, and the list below is where they bite.

1. **It is a tool, not a package, and the game never reads it** (**D90**,
   **D91**). No `package.json`, no npm dependency: `node:sqlite` with FTS5, `fetch`,
   `node:zlib` and type stripping, run from the repo root (hard rule 9). Everything
   it writes is under the gitignored `var/cards/`; the only Scryfall data in git is
   `fixtures/cards/`, **reduced to the fields the library reads** and regenerated
   by `make-fixture.ts`, never hand-edited (whether it is committed at all is
   PLAN.md question 15). The engine, the bridge, the board and the arena do not
   import it, and the board still draws from `art.json` — a board that needed the
   library would need a dev-only route to render a game.
2. **One door to Scryfall.** `tools/card-library/scryfall.ts`'s `ScryfallClient`
   is the only thing in the library that makes a request: `config.json`'s
   `scryfallUserAgent` plus `Accept: application/json` on every API call, 2 req/s
   on `/cards/search|named|random|collection` and 10 elsewhere, a 429 honoured for
   its `Retry-After`, and a request log every run prints as measured rates. A new
   call goes through it, never through a bare `fetch`. Anything at scale is the
   bulk file; set icons are downloaded, never hotlinked; `query.ts` has **no
   network in it**, so a search never reaches Scryfall. The committed User-Agent
   still carries a placeholder contact (question 16) and the tools say so on every
   run that talks to Scryfall.
3. **A build writes a fresh file** (**D91**): `cards.sqlite.building`, then
   `rename()`, with a `content_sha256` in `meta`. Never edit the index in place and
   never migrate it — a schema change is a rebuild (`build.ts --offline`). Two
   builds from the same data must carry the same digest; that is the idempotence
   check.
4. **The route is dev-only, and it never fetches** (**D92**). `/cards/api/*` and
   `/cards/img/*` are mounted in `vite.config.ts`'s `configureServer` and nowhere
   else — not `vite preview`, not the build (`cards-ui.test.ts` asserts it). An
   image miss is a **404**; the page then hot-links the CDN URL itself, and with
   neither draws a text frame. A route that fetched on a miss would be a Scryfall
   proxy, which is what the terms warn against and what D90 kept out. `devApi.ts`
   is Node-only — no browser module imports it — and loads `query.ts` with a
   runtime `import()`, so a missing or half-built index is a **state**, never a
   crash. **Every filter goes into the SQL before the scan cap**
   (`CardLibrary.search`'s `sets`, `oracleIds`, `colorsAny`): filtering after the
   1,000-hit cap made `creature` over MSH + MSC answer 1 card and `creature` in the
   deck 0, and `cards-api` holds the fix with an injected cap (negative-controlled:
   with the filters taken back out of the SQL, three of its tests fail). A new
   filter goes into the library first, and the page tests `approximate` before
   `total === 0`.
5. **The image cache is keyed by Scryfall id + size + face** (**D93**).
   `store.ts`'s `imagePathFor` is THE path — `var/cards/images/<id>/<size>[.back].<ext>`
   — and throws on anything that is not a UUID; `model.ts`'s `imageSides` is THE
   multi-face rule (top-level `image_uris` first, the faces only when it is
   absent; faces-first is a negative control that fails three tests). Never key
   an image by name. `.part` then `rename()`, never fetched twice. The browser
   shows **whole card images only** (`normal`, never `art_crop`), never cropped,
   stretched or filtered, with `Illus. <artist>` under **every** image, the
   copyright line in the detail, and a credit bar that wraps rather than clips.
6. **`CardView` is the browser's card renderer, and it is not `CardTile`**
   (**D94**). Nothing under `cards/` imports `render/CardTile.tsx` (its importer
   list stays closed at ten), anything from `render/` or `arena/`, or a stylesheet,
   and from `workshop/` only `links.ts` (the detail panel's *View in 3D*, **D102**:
   it imports nothing but the generated `catalog.json`); `Board.tsx`,
   `CardTile.tsx` and `Arena.tsx` never reach into `cards/`; `main.tsx` reaches the
   browser only through `lazy()` — all asserted by `cards-ui.test.ts` (and the
   `links.ts` half by `workshop.test.ts`).
   The browser keeps the client's rules **per surface**: its own keymap table
   (`cards/keys.ts` — `web/src/keys.ts` is the board's and the arena's, and
   `keys.test.ts` would demand its chords in the board's `?` overlay), its rules
   appended to `styles.css`, its logic in pure `.ts` for `node --test`, and its
   components in `hooks-order.test.ts`'s scan. **`#cards` unmounts the mode app**
   rather than hiding it, because a hidden board's `window` keydown listeners would
   press OK or Cancel in a live game from under the browser; the socket is
   page-scoped, a replay resumes at its frame (`replayCursors`), and the back link
   returns to the view you came from — the board, the arena or the workshop.

What stays a no, from D90: a package, a production route, any proxy of Scryfall,
any deck editing (the *copy .dck line* button copies; nothing writes a deck, and
it writes `|SET` only for MSH and MSC, the two sets whose code is checked against
Forge's), and any rules logic — legalities are Scryfall's data, displayed. The real
build needs the network and is **not** in `check-all.sh`; the four suites
(`cards-lib`, `cards-api`, `cards-ui` and the vitest `cards-render`) run
offline inside `npm --prefix web test` over `fixtures/cards/`.

## The personal tier — the conventions D190–D198 added

Seven, and the thesis is the user's own sentence: **"this can never ever ever be
sold or published."** The personal tier is `personal/models/<slug>/` — rigged
models of the actual characters that the USER downloaded for their own use —
and it sits beside the CC0 repository tier (**D54**, unchanged) without ever
entering it. `docs/guides/personal-tier.md` is the manual,
`docs/evidence/personal-tier.md` is the eight downloads run through it, and
PLAN.md's *The personal tier* has the status and the follow-ups. Phase 1 is the
folder, the manifest and the pipeline, `tools/personal/`; phase 2 (D194–D198) is
the loader — the dev route `web/src/personal/devRoute.ts`, the arena's
`arena/personal.ts` and `scene/personalModels.ts`, whose conventions are
`web/src/arena/CLAUDE.md`'s *The personal tier*. Its half of hard rule 8 is in the
root `CLAUDE.md`.

1. **It is never committed, and the ignore rule is anchored** (**D190**).
   `.gitignore` names `/personal/`; an unanchored `personal/` also hides
   `tools/personal/`, the committed pipeline. `web/test/personal-tier.test.ts`
   holds both halves with `git check-ignore --no-index` (without it git never
   calls a tracked file ignored, and the unanchored rule slipped past once the
   pipeline was committed) and fails if git tracks a file under `personal/`.
   A picture of a personal model stays in its folder (or the gitignored `var/`),
   and only the Vite dev server serves it (**D92**'s rule): `devRoute.ts`, mounted
   in `configureServer` alone, never `vite preview` or a build — the arena names
   the route only behind `import.meta.env.DEV`, and `web/test/personal.test.ts`
   greps a build for the route and every slug.
2. **Claude never sources a model.** The user downloads, with their own account,
   under a licence they read; the tools read what is on disk, fetch nothing,
   accept nothing and refuse nothing (game-asset name patterns are flagged, not
   refused). No model of a real character, and no picture of one, goes anywhere
   in the repo — the test builds its own fixtures, a box on two bones and a
   figure of boxes.
3. **A tool writes only inside its slug's folder.** Every path goes through
   `tools/personal/lib.mjs`'s `insideSlug`; `prepare.mjs` writes `model.glb` and
   `manifest.json` and nothing else. So does the browser `check.mjs` starts for
   the previews (**D192**): its profile is
   `personal/models/<slug>/.preview-profile/`, made fresh for the run and deleted
   after it, every answer is `no-store`, and its own net log must show no
   connection, byte, DNS query or answer beyond 127.0.0.1 — a profile under
   `var/` once kept a copy of `model.glb` in its cache. **Since D193 the HTTP
   cache and the profile are measured too**: every entry the cache keyed (the
   net log's `SET_KEY` and `ENTRY_IMPL` events) must be for 127.0.0.1, and the
   profile, read before it is deleted, must hold no copy of the model (three
   64-byte cuts of its binary chunk); `AimServerRequestOnStartupEnabled` is off,
   because the omnibox's AI-mode eligibility request keyed a `www.google.com`
   entry even though the resolver refused it. The one write outside the folder
   is the snap Chromium LAUNCHER's, which no flag reaches and any Chromium start
   makes (`tools/arena-bench.mjs` too): it rewrites the 40-byte
   `~/snap/chromium/common/chromium/Crash Reports/settings.dat` and re-links
   `~/snap/chromium/<revision>/.config/ibus/bus` to `~/.config/ibus/bus`, and
   neither holds a byte of the model. The slug is the card's name lowercased,
   accents folded, everything but letters, digits, spaces and hyphens dropped,
   spaces to hyphens. `manifest.json` (`validateManifest` is its schema) says what
   the model dresses — a `card` by exact name and/or a duelist `seat` — and how it
   was made.
4. **A prepared model speaks OUR rig** (**D191**). `prepare.mjs` rebuilds the
   skeleton as `root` + the 22 joints `tools/build-figures.mjs` retargets (never
   the source's own hierarchy — Auto-Rig Pro's deform bones hang from the rig's
   root), at the source's positions and in the `agent` body's bind rotations,
   turns an A-pose to our T and bakes it (inverse bind matrices rewritten, so the
   skin is the identity at rest), skins an unskinned cloak by height
   (`spine_03` / `spine_02` / `pelvis`), decimates with the meshoptimizer the CLI
   pins, keeps base colour ≤ 1024 px (normal maps kept until the paint step
   drops them, an atlas ≤ 2048 px — **D194**, **D240**), and runs meshopt last. The
   automatic rig map knows Auto-Rig Pro, Mixamo, Unreal, VRM and Character
   Creator; `bones.json` beside the model overrides it joint by joint.
5. **There is one retarget, and it is proven.** `tools/personal/retarget.mjs` is
   the build's `humanClips` world-space delta as a function (the build cannot be
   imported: it builds on import). `check.mjs` and the test hold the copy to the
   build: `agent`'s baked clips carried onto `hero` must reproduce `hero`'s own
   (worst joint 0.77°, the clip compression; a mutant with the bind offset
   dropped is 8.5° off). Change the build's retarget and this copy together, or
   factor them (PLAN.md follow-up). **Those rotations prove the retarget, never
   the rig map**: prepare builds every skeleton in the `agent`'s bind rotations,
   so they hold for ANY map, and under `--pose t` it turns each arm link onto the
   agent's direction too. A map is judged against the `agent` body by where the
   weight goes and where the joints stand (`judgeBody`, **D192**: weight on every
   core joint, sides, the feet in front of the ankles, the branches and the toes)
   and by its LIMBS (`judgeLimbs`, **D193**): each link of the spine, the arms and
   the legs points within 25° (45° for the spine and the neck) of the agent's,
   each limb keeps the agent's proportion of its two links within 1/1.6–1.6×,
   each limb joint's vertices lie ahead of it along its link, and at attack
   t = 0.5 the hands, the feet and the head move the agent's way. A swap of two
   joints of a chain — the forearm and the hand — passed D192's checks; it fails
   the proportion (0.52×) and the flesh (−0.42). `check.mjs`'s closing OK line
   lists what was judged and nothing else, and `personal-tier.test.ts` runs the
   whole pipeline on a figure of boxes and fails every wrong map that once
   passed.

6. **The verdict gates the game** (**D194**, **D195**). `check.mjs` writes
   `check.json` — pass or fail, what was judged, the sha256 of the `model.glb`
   it judged — and the dev route loads a model only when its manifest is version
   2, it is not `disabled` (true or a reason), and `check.json` passed THAT file.
   A model that fails the check, or was prepared again since, is never loaded; the
   dev server prints every skip with its reason. **Prepare bakes our clip set in**
   (the `agent`'s twelve clips through `retarget.mjs`, the hip scaled — the
   rotations would bind as they are, the absolute hip would not) and runs **the
   paint step** — since **D240** ONE skinned primitive under ONE material: several
   paints are regions of one atlas of at most `ATLAS_MAX` (2048) px, a repeating
   paint laid out over the whole UV tiles it spans (`lib.mjs`'s `uvSpanOf`,
   `packAtlas`, `tileTexels`), base colour only — so the arena loads a file that
   already speaks its rig, clips and draw-call budget (one call a figure) and
   retargets nothing; `check.mjs` fails a file that draws more, and the dev route
   counts the primitives in the very file it serves. **`--joints bind|rest` reads the
   joints and the vertices in ONE pose** — phase 1 read them in two, and a model
   whose rest is not its bind came out with folded arms or a backwards foot.
7. **Prepare exposes the paint, once, in the file** (**D198**). The arena draws a
   personal model unlit, so its base colour is what the table shows; a texture
   made for a lit renderer (Doom's: p90 0.027 in linear luminance) read as
   shadow. prepare measures the painted surface (area-weighted) and, under
   `--exposure auto`, multiplies every paint by ONE gain in linear light until
   its 90th percentile is 0.2 — at most ×8, each texel's hue held (`lib.mjs`'s
   `exposeTexels`), a surface already bright enough kept — and records both
   measures and the gain in `paint.exposure`. `--exposure off` keeps the texture;
   a number is the gain. The dev server prints each model's gain, and says
   "prepare it again" for a model prepared before this step.

```bash
node tools/personal/import.mjs <download.zip|.gltf|.glb|.vrm> <slug>   # unpack + inspect.json
node tools/personal/prepare.mjs <slug> --card "<name>" [--seat villain] [--budget 6000] [--joints bind|rest] [--exposure auto|off|<gain>] [--disabled "<why>"]
node tools/personal/check.mjs <slug>          # our clips on it, the map judged, previews (headless Chromium), check.json
node tools/personal/relief.mjs --all          # the relief cache (D225): every card's depth map -> personal/relief/
```

**The relief cache is the tier's second folder** (**D225**): `personal/relief/`,
a depth map of every card's painting and its back layer's image for the
workshop's inspect view (D226–D228), made to a recipe recorded per map (a
changed recipe makes a map stale; version 3 since the map's blue became the
front's keep mask, D228), written by `relief.mjs` alone through its own
write guard (`insideRelief`), its
images from the card library's cache or fetched through its `ScryfallClient` at
no more than 10 a second, its depth from a Python venv the tool never installs
into and never lets download (`HF_HUB_OFFLINE`). Card-art-derived, so it is the
personal tier's by the same rule as the models: gitignored, served by the dev
route alone, never committed. `docs/guides/personal-tier.md`'s *The relief cache*
is its manual. The day the GTX 1080 is replaced, `docs/guides/gpu-day.md` is the
guide for this tier's GPU half and the likeness venv's: the driver, the venv's
torch and `nvcc`, what to run again, and how to roll back. Until that venv's torch
is replaced, `relief.mjs` wants `--device cpu`; the maps themselves stay current.

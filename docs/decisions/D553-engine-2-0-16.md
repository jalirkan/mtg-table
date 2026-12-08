## D553 — The bridge is ported to Forge 2.0.16, the official release that ships Reality Fracture: the seam's ten lost members mapped, the zone hint restored from the selection, and four engine changes left for the owner

*Branch `pc/engine-2.0.16`, off main `2cad9fe9e` (D552's merge). `node tools/decisions.mjs next` printed D553; D554 and
D555 are reserved with it and unused. The engine: Forge 2.0.16's release archive `forge-installer-2.0.16.tar.bz2`
(301,074,823 bytes, sha256 `feb1338c…c1a3b15d0`), unpacked under `var/forge-engine/2.0.16/` — the jar
`forge-gui-desktop-2.0.16-jar-with-dependencies.jar`, 32,204,893 bytes, sha256
`16b954c64eeb8444e99b109d91ec9c57ca394a0a07041b01b83b268e92d81a75`, `Implementation-Version 2.0.16-SNAPSHOT-11.11`,
`build.txt` 2026-11-11 01:23:23, its `res/` beside it. The owner's word: "go, switch the engine" (2026-12-07). This
lane is the port; the pin (`config.json`, `tools/config.sh`, `tools/check-forge.sh`, CI) is another lane's and the
switch commit the main session's. Everything below was run with `FORGE_JAR` set to that jar, in a forge home made from
it (`tools/make-forge-home.sh`).*

**Status: the bridge builds and its self-tests pass on 2.0.16; it plays (games below); the gate passes every job but
six, each classified below. Four of those six are the owner's to decide (*Open*). Not merged.**

**2026-12-07**

**Context.** Report 14 (§0, §5) is the plan for this day. Its saved port to the `2.0.15-SNAPSHOT-09.27` daily build is
a guide: the release's seam drifted further (`tools/javap-seam-diff.sh`, 139 classes). The bridge did not compile:
22 javac errors in `HeadlessGuiBase`, `RecordMatch` and `WireGuiGame`.

**Decision.**

1. **The abstract set is 27, not 37** — 26 `IGuiGame` members `AbstractGuiGame` leaves open, plus its own
   `updateCurrentPlayer` (javap; report 07's recipe). `MtgTable`'s run summary says `of 27`.
2. **`setSelection(Selection)` replaces five members** — `setSelectables`, `clearSelectables`, `setHighlighted`,
   `setWeaklySelectable`, `clearWeaklySelectable`. A `Selection` is a whole replacement
   (`AbstractGuiGame.setSelection`), so the wire's `input` fields are replaced, not accumulated: `cards`/`min`/`max` →
   `selectable.cardIds/min/max`; `chosen` → `highlighted` (cards and players, `GameEntityView`s only — a chosen stack
   entry has no wire id, as on 2.0.14); `actionable` → `weak` (a set, as before). `targets` is not written:
   `selectable.playerIds` stays `InputPeek`'s (M66). The push reads `getId()` and nothing else. The call goes through
   `engineInput` every time, because **every input's `stop()` now calls `setSelection` before it counts its latch
   down** (`InputSyncronizedBase.stop`, javap) — the ordering D22's and D39's hop arguments and D136's condition 4
   stand on, which on 2.0.14 was `InputPassPriority.onStop` → `clearActionableCards` → `clearWeaklySelectable`. The
   comments that carry those arguments now cite it.
3. **The zone hint is restored from the selection.** 2.0.16 deleted `tempShowZones`, `hideZones` and
   `restoreOldZones`, and `openZones` is a `default void` with no `backupLastZones` flag. Forge's desktop now opens the
   zones holding a selection's cards from `setSelection` (`CMatchUI.setSelection` → `getZonesHolding`, every zone but
   the battlefield) and closes them when the selection empties. The bridge does the same: a new game-thread index,
   `Snap.zoneIndex` (each card's player and zone outside the battlefield and the stack, built with the last snapshot
   beside `cardIndex`), feeds `setSelection`, which adds the zones of a picking selection's cards (`max > 0`) to
   `input.openZones` and removes exactly those when a selection with no cards arrives. `openZones` keeps 2.0.14's one
   surviving caller (the exile hint from `FControlGameEventHandler`). **The wire shape is unchanged**: the committed
   corpus's `{hand}` hint (23 frames) is back in fresh logs (`var/games/ten-*`, `check-all-auto`, …), which the
   09-27 patch had written off as lost.
4. **`act: passPriority`** calls `InputPassPriority.passPriority()` on the seat's input when it is one, and does
   nothing otherwise — `IGameController.passPriority()` is gone, and 2.0.16's `onOk` accepts a yield *suggestion*
   first, so OK is no substitute. Same input read as 2.0.14 (`getInputProxy().getInput()`).
5. **`getGamestate` is gone** (both GUIs); **`IGuiBase.getUserAgent()`** is new and returns a label (this process
   downloads nothing); **`updateShards` is no longer UNIMPL** — `FControlGameEventHandler` now calls it for every
   player after an undo restores a snapshot (`GameEventSnapshotRestored`), so it fires in ordinary games.
6. **New defaults are left as defaults**: `showRevealedCards`/`hideRevealedCards` (2.0.16 calls them on every reveal;
   the reveal itself still arrives as `reveal`, D13), `showCoinFlip`, `showFlipOntoBattlefield`,
   `endFlipOntoBattlefield`, `onSnapshotRestored`, `updateCard`, the seven-argument `updateButtons` (it delegates to
   the six-argument one), `awaitInput`, and `canPickStackTargets` (`false`: stack targets keep arriving as an ask, as
   before). None of them reaches the wire.
7. **Tooling the engine broke, fixed without relaxing a check**: the cube lab's `ForcedFirst` (D295) — 2.0.16 fires
   `GameEventFlipCoin` *after* the toss and wraps every generator handed to `MyRandom.setRandom` in a `CountingRandom`
   that calls the delegate's no-argument `nextInt()`; the lab now arms at the last opening shuffle and answers that
   call (12g passes). `check-engine-crash.sh` (D115) built its crash from the ApiType `Empower`, which 2.0.16 has; it
   now uses `NoSuchApiType` (all 20 assertions pass). `match-launcher-selftest.mjs` used `Hard` as a profile that does
   not exist; 2.0.16 ships `Hard.ai` and `Hardest.ai`, so it uses `NoSuchProfile`. The workshop's `catalog.json` is
   regenerated (purely additive: 24 FRA cards move from `missing` to `engine`).

**Hidden information (hard rule 8) and threads (hard rule 3).** No file other than the three on the lint's list names
`CardView`; the lint is unchanged (33 rules, its self-test 79 firing cases). `setSelection` reads `getId()` on each
`CardView` / `TrackableObject`, as the five members it replaces did; `Snap.zoneIndex` is a game-thread walk asserting
it, writing ids, player ids and zone names; the hint names a player's zone, never a card, and only for an id the
selection already put on the wire (2.0.14's `tempShowZones` sent the same hint for the same choices). No new
`invokeInGameThread` (`HOP_ALLOW` is still three). None of the new defaults that take a `CardView` is overridden, so
none reaches a frame. The two reflected fields were checked with `javap -p` on the 2.0.16 jar: `InputSelectTargets`'s
`targets`, `sa`, `filter`, `mustTargetFiltered` and `Card.paperCard` exist with 2.0.14's types; `InputPeek`'s
`targetsReadable()` and 12l's selection checks pass, and the search seat's copies (D497's write) run (a RecordMatch
with a search seat: 525 rollouts, no `COPIER:` line). Every frame log of the lane passes `check-redaction.mjs`
except 10j's, where A10 flags a notice naming Manamorphose (card 51) that the previous `state` shows on the stack —
public; report 14 §4.5's known checker gap (`lastZoneOf` is never fed from `stackCards`), reached because 2.0.16 sends
"Forge AI picked {R}{R}" for it.

**Under D509: the atlas's seat changes.** The engine is the seat's engine: every seeded game deals differently on
2.0.16 (gate step 6, 12m), so the atlas's next population is a new one. The bridge's seat code (`bridge/src/mtgtable/ai`)
is untouched; `tools/cubelab/CubeLab.java` changes only who-plays-first's mechanism (point 7).

**Open — the owner's, and why each blocks a green gate.**

- **Undo (gate 10g).** 2.0.16 replaced mana-ability undo with a game-snapshot `UndoManager`, on by default
  (`UI_UNDO_MODE` = free): Cancel at priority reads `Undo` after most actions, and `undo` now rewinds to the previous
  priority prompt (a cast included), stopping at barriers Forge sets on hidden information (a draw, a reveal, scry,
  random draws, the opponent's declarations, a new phase). The wire's `undo.can` is `canUndoLastAction()` (the new
  manager) while `undo.depth` is still `MagicStack.getUndoStackSize()` (the old stack), so they no longer agree
  (`{can:true, depth:0}` 11 times, `{can:false, depth:1}` 12 times in 10g's log) and 10g's undo step is never
  reached. `UndoManager.depth()` exists. Mapping `depth` to it, and rewording the board's "rolls back mana abilities,
  never a cast", is a protocol amendment to the comfort block's meaning (M6) — not made here.
- **Two new AI profiles (gate 9e).** `Hard.ai` and `Hardest.ai` ship in `res/ai/`; `--ai-profile`, the match launcher
  and the watch bots offer whatever is there, and 9e asserts the refusal names exactly the four. Whether to offer
  them, and how to name them under "a profile is not a difficulty", is a product question.
- **Replays.** `UI_RECORD_REPLAYS` is new and on: every game with one human seat writes a replay file under the
  profile's `userDir` (`var/forge/replays/`) through a `ProtocolGuiGame`, which logs ~450 INFO lines a game on stdout.
  Turning it off in memory would be a fourth bootstrap preference (hard rule 11's list).
- **The fixtures (gate 6, 12m; 9b advisory).** The same seed deals a different opening hand on 2.0.16 (g1's first
  state: different hands, before any decision), so every seeded recording is a different game. Re-recording is
  report 14 §5.4's separate decision.

Also not the owner's but not done here: 12l's D507 negative control needs Forge's ghost-card bug, which 2.0.16 no
longer has (the AI's failed cast leaves nothing in the stack zone); the guard's positive checks pass.

**Rejected.** Deleting the five selection overrides and relying on `AbstractGuiGame`'s state (the wire would carry
nothing). Restoring the zone hint by reading `CardView.getZone()` in the push, as `getZonesHolding` does (a view walk
off the game thread). Setting `UI_UNDO_MODE` to `off` (no undo at all — 2.0.16 has no mana-only mode). Applying the
09-27 patch (written for a different seam).

**Verification** (the lane, `var/` logs named): the build from a deleted `bridge/out` (lint + self-test, javac, every
build self-test); `MtgTable --transport auto --seed 7` (Pacho mirror, 11 turns, Forge AI wins, `UNIMPL none`, members
13 of 27); the same with both FRA decks (15 turns, Forge AI wins, redaction PASS); `RecordMatch` FRA vs FRA seed 1 (24
turns, seat 1 wins, PASS); a search seat (`MtgTable --ai-policy search`, 11 turns; `RecordMatch --ai-policy search`
seed 3, 17 turns, the search's counters printed); a three-game session (`--games 3`: continue, then restart, three
`over`s, each log PASS); the gate's jobs as listed in the report.

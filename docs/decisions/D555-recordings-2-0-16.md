## D555 — The committed recordings are 2.0.16's: `fixtures/games/` is re-recorded on the pinned engine as the LIVING corpus, and the 2.0.14 recordings are kept byte for byte as a FROZEN corpus for the tests that pin their frames

*Branch `pc/engine-2.0.16`, the engine switch (D553, D556); reserved with D553. The coordinator's decisions of
2026-12-07 (report 14 §5.4's separate decision).*

**2026-12-07**

**Context.** On Forge 2.0.16 every seeded recording plays a different game from its first state (D553 point 9). The
cause is setup, not rules: the same seed draws the same 39 numbers at the same call (`Player.shuffle` from
`Match.prepareAllZones`), but 2.0.16 loads an art-less basic land line (`7 Plains|MSH`) spread over the set's
arts as separate pool entries in hash order, so the library is built in another order before the shuffle. Determinism
holds (the same seed and flags give the same game twice: `same-game.mjs`, `wire-drift`, four `seat-identity` runs).
Re-recording every file changes 40 web tests' worth of content: corpus statistics, games' particular frames, and
three premises that 2.0.16's legal behaviour breaks.

**Decision.**

1. **`fixtures/games/` is the living corpus, and it is 2.0.16's.** All 22 recordings are re-recorded at their own
   seeds and flags (the recipes below), after D553's bridge changes (undo, replays, setYield, the priority Cancel's
   `Undo (n)`) and D554. Every reader that compares against the engine or sweeps the corpus reads it: gate step 6 and
   the drift steps, `check-redaction.mjs` over the fixtures, the eval golden (`tools/ml/eval_golden.py`), the
   narrator's golden, the workshop catalog and the corpus statistics; among the web tests, the 2D board's, the
   caption's, the story page's, `fixtures`, `playable` and `workshop`. The 3D arena's hidden-information sweeps and
   its does-not-throw sweeps read **both** corpora; its frame-pinned tests and two negative controls read the frozen
   one (point 2). All 22 pass `check-redaction.mjs` with no flags. *(Corrected 2026-12-07 after the lane's review:
   this point first said "the render-every-fixture tests" read the living corpus, which for the arena was false.)*
2. **`fixtures/games-2.0.14/` is the frozen corpus**: the 22 files of `main` at `2cad9fe9e`, copied from the blobs
   (`git show`), each sha256 equal to main's. Never re-recorded, never added to; its README says so. It is read by
   the web tests that pin particular frames or games, through `web/test/corpus.ts` (`FROZEN_GAMES`, `FROZEN_DIR`,
   `PINNED_FIXTURES`) and `fixtures/pinned/` (`games` a symlink to `../games-2.0.14`, `synthetic` to
   `../synthetic`), so those tests changed their path and nothing else: `anchors`, `attach`, `clips`,
   `figure-pose`, `motion`, `replay-cues`, `tiles`, `traits`, `arena-hud` (whole files); `caption` and
   `arena-caption` (g1@208), `story` (the page over g1), `hud` (Quake's targeting prompt), `personal`, `standee`,
   `status`; `CoachGrade`'s self-test default (frame 941 of `human-trample-7`); the ML tests that fit or read particular games (`tools/ml/tests/test_eval.py`, `test_fit_saves_first.py`, `test_human.py`, and `test_search_errors.py`'s review of `human-auto-42` through its data file's `log`). And by one tool:
   `tools/build-workshop-catalog.ts` reads it only for a name the living corpus never shows face up (a token one
   game happened to make: Doctor Doom's Doombots), so the workshop and `cues.json`'s `Doombot` entry keep their
   card; a living name always takes the living facts. **Moving a test off the frozen corpus is future work, and
   progress.**
3. **Statistics are records of the living corpus**, updated where they are stated: `stack` (854 stack frames, 185
   combat-freeze frames, 654 resolutions, 102 tethers, deepest stack 8; on 2.0.14 531, 87, 723, 83, 4),
   `arena-caption`'s sweep floor (over 4,000 captioned cursors: 4,145), `workshop`'s engine-fact list for the
   Masters of Evil (four names; Titania is drawn on 2.0.16).
4. **Premises made true for 2.0.16's legal behaviour**, each with a comment:
   - *A revealed opponent's hand card a frame before its reveal ask* (`fixtures.test.ts`): on 2.0.16 "search for a
     basic, reveal it, put it into your hand" moves the card into the hand before the reveal, and the state the ask
     flushes first shows it. Allowed for exactly the cards the next s2c frame, an `ask {reveal: true}`, lists — the
     checker's A6 one-frame rule. The board shows that card in the hand in the same instant the reveal modal names it.
   - *Future Sight's public top card* (`fixtures.test.ts`): `MayLookAt$ Player`; an opponent who controls a face-up
     top-revealing permanent has exactly one library card listed — D315's rule, the checker's `REVEALS_OWN_TOP`.
   - *M61* (`playable.test.ts`): split — "every recording predates the key" stays true of the frozen corpus; on the
     living corpus a seat's recording carries the key on every state (`null` off its priority), each entry its own
     card, and an AI-vs-AI recording reads `null`.
   - The workshop's D196 comparison drops `keywords` (the living corpus is recorded after M49) and checks them
     (`VIGILANCE` for `K:Vigilance`).
5. **Seeds and purposes.** `human-trample-7` no longer dispatches `assign_damage` on 2.0.16; seeds 1–11 do not
   either, seed 12 does: the living file is `human-trample-12.jsonl` (its users: `human-seat.test.ts`,
   `ws-log.test.ts`, `picker.test.ts`'s comment, `tools/coach-grade.sh`'s smoke,
   `tools/ten-games.sh`'s comment); the frozen corpus keeps `human-trample-7.jsonl`. Every other purpose recording
   still exercises its thing, checked by the ask kinds and acts it carries: ability 8 `ability_menu` + 8
   `clickAbility`; amount 9 `assign_amount` + 10 `useMana`; number 5 `text`; search 5 `choose_entities`; scry 10
   scry/surveil events and library reveals; sideboard 1 `sideboard`; comfort and yield every M6 act
   (`setPhaseStop`, `yieldTo`, `setYield`, `undo`, `passPriority`) asserted by effect by `ws-auto-play --comfort`;
   morph 683 face-down cards, 474 alt blocks; future-sight 1,530 library reveals; disjoint two different decks.
6. **The tools that glob `fixtures/`** read `fixtures/games/` (or `fixtures/synthetic/`) by name, never the tree,
   so none re-checks the frozen directory: `check-redaction.mjs`'s sweeps, `wire-drift`, `fixture-multiset-diff`,
   the narrator, the ML tests, `eval_golden.py`. The statement "every committed recording names the pinned build"
   becomes: every recording in `fixtures/games/` names the pinned 2.0.16 build; the frozen ones name 2.0.14.
   `wire-drift-selftest.mjs` builds its pre-M49 and pre-M52 controls from g1 (g1 itself now carries both), and
   two of its re-partition cases pick their frames by rule; `narrate-selftest.mjs`'s N4 control is looked for in
   the corpus and constructed when no recording has the case; the narrator drops an engine effect's id from its
   name (`Okoye, Mighty and Adored (25)'s Effect`, a trigger's source on 2.0.16).

**The table** (turns, winner seat, state frames; 2.0.14 → 2.0.16):

| recording | 2.0.14 | 2.0.16 |
|---|---|---|
| g1 (RecordMatch pacho, 42) | 25, 0, 374 | 15, 0, 313 |
| g2 (7) | 15, 1, 223 | 26, 0, 556 |
| g3 (2026) | 18, 1, 274 | 16, 1, 324 |
| morph (morph-probe, 42) | 16, 1, 233 | 17, 0, 322 |
| future-sight (future-sight-probe, 42) | 16, 1, 224 | 57, 1, 970 |
| disjoint (pacho vs morph-probe, 99) | 18, 0, 273 | 14, 0, 280 |
| villain-doom-248 | 24, 0, 398 | 19, 1, 404 |
| villain-hulk-family-261 | 28, 0, 435 | 14, 0, 288 |
| villain-masters-of-evil-33 | 30, 0, 479 | 32, 0, 689 |
| villain-wakanda-232 | 35, 0, 531 | 17, 0, 374 |
| human-auto-42 / 7 / 2026 | 22 / 13 / 14 | 18 / 11 / 14 |
| human-ability-42 (`--probe`) | 22, 233 | 18, 430 |
| human-amount-7 / number-7 / search-7 (`--probe`, deck2 morph-probe) | 15 / 19 / 15 | 13 / 17 / 13 |
| human-scry-7 (deck2 morph-probe) | 15 | 13 |
| human-trample-7 → human-trample-12 | 17 | 18 |
| human-sideboard-7 (game 2 of `--probe --games 2`) | 30 | 16 |
| human-comfort-13 / human-yield-13 (ws + `ws-auto-play --comfort`) | 15 / 13 | 17 / 15 |

Every human-seat game is won by Forge AI on both engines. Human-seat recordings carry about 1.8x the state frames.

**Rejected.** Re-baselining the frame-pinning tests onto new frames tonight (each is a judgment about which frame
shows the thing; moving them is future work). Keeping only the frozen corpus (the client would never be tested on
what the engine now sends). A catalog from the living corpus alone (the workshop would lose Doctor Doom's
Doombots, a card the game still makes).

**Open.** Four arena properties fail on frames only the living corpus has, while their tests read the frozen corpus:
a station covers 15.5% of a figure from the table view (`human-ability-42` #420, a cocoon over figure 60) and 66 attachments without a clickable strip (`attach.test.ts`); a carrier covers 93.8% of a figure
(`g2`, carrier 34 over figure 4; `figure-pose.test.ts`); the status strip's lowest pixel 0.9 px below a head
(`disjoint` #200, A.I.M. Scientists; `status.test.ts`). They are layout limits the 2.0.14 games never reached, not
the switch's; moving those tests onto the living corpus means fixing them.

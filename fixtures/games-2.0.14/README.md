# fixtures/games-2.0.14/ — the frozen corpus

These 22 files are the wire recordings that were `fixtures/games/` until the engine switch to Forge 2.0.16
(decision D555), copied byte for byte from `main` at `2cad9fe9e` (each file's sha256 checked against the blob there).
They were made on **Forge 2.0.14** (`forgeJarSha256` `3c0a7c38…8e5dd9` in every session header) and are valid under
the protocol.

- **Frozen.** Never re-recorded, never edited, never added to.
- **Read only by the tests that pin particular frames or particular games** (a frame number, a card at a moment, a
  digest of a film over these games). Those tests load this directory through `web/test/corpus.ts` (and
  `fixtures/pinned/`, whose `games` is a symlink here, for the files that keep naming `games/…`); every
  other user — the gate's drift steps, `check-redaction.mjs` over the fixtures, the 2D board's render-every-fixture
  tests, the eval and narrate goldens, the corpus statistics — reads the living corpus, `fixtures/games/`, which is
  2.0.16's. The arena's hidden-information sweeps and its does-not-throw sweeps read BOTH corpora
  (`bothCorpora()` in `web/test/corpus.ts`), so the arena is tested on what the engine sends today.
- **A test moved off this directory onto the living corpus is progress.** When the last one moves, this directory goes.

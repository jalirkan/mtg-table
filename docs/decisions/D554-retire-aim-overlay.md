## D554 — D14's A.I.M. Scientists overlay is retired on Forge 2.0.16, and with it ALLOW_CUSTOM_CARDS_IN_DECKS_CONFORMANCE: the game loads no custom card script (amends D14 and D111)

*Branch `pc/engine-2.0.16`, the engine switch (D553, D556). Reserved with D553.*

**2026-12-07**

**Context.** D14 overrode Forge 2.0.14's `a/a_i_m_scientists.txt` from `forge-home/custom-cards/` because its
`K:Trample` contradicted the printed card and the script's own `Oracle:` line, and turned on
`ALLOW_CUSTOM_CARDS_IN_DECKS_CONFORMANCE` because `StaticData.loadCustomCards()` marks what it loads custom and
`DeckFormat.getDeckConformanceProblem` rejects a deck with a custom card in it. D111 kept that folder at exactly one
file. Forge 2.0.16's own script (`res/cardsfolder/cardsfolder.zip`, `a/a_i_m_scientists.txt`) is the overlay's card
lines byte for byte: no `K:Trample` (compared on the release's zip, 2026-12-07).

**Decision.**

1. `forge-home/custom-cards/a_i_m_scientists.txt` is deleted, and with it the folder: **the game loads no custom
   card script, and none is ever added** (this replaces D111's "exactly one file"; D111's rule against a
   hand-written script or a copy of a newer Forge's scripts stands unchanged).
2. `Bootstrap` no longer sets `ALLOW_CUSTOM_CARDS_IN_DECKS_CONFORMANCE` (Forge's default stands). The
   `LOAD_CARD_SCRIPTS_LAZILY` assertion stays: every recording was made under eager loading, and gate 12c's
   scratch overlay (a stock card overridden on purpose, in `var/crash-probe/`) relies on custom-over-stock.
3. `tools/make-forge-home.sh` refuses a `forge-home/custom-cards/*.txt`, empties `var/forge/custom/cards/` (so a
   checkout made before this does not keep loading its old copy) and prints `custom = … (empty: no card script,
   D554)`; `tools/config.sh`'s `forge_home_make`, `tools/audit-deck.mjs` and `tools/check-engine-crash.sh` copy
   nothing in.
4. `Smoke`'s audit now proves the opposite of before: no custom card script loaded, A.I.M. Scientists from the stock
   cardsfolder (`isCustom()` false), no Trample, the deck legal under Forge's default conformance. It also counts
   distinct card *names* rather than pool entries (2.0.16 spreads an art-less basic land line over the set's
   arts, D553), which `tools/check-deck.mjs`'s engine pass compares.

**Verification.** `node tools/audit-deck.mjs decks/pacho-shield.dck`: 40 ok, 0 missing, 0 broken, A.I.M.
Scientists `stock`, `overlay 0 card script(s)`. `mtgtable.Smoke`: `custom card scripts = 0`, `custom=false`,
`keywords=[TypeCycling:Basic:2]`, `no Trample: OK`, conformance legal, a game played. `MtgTable --transport auto
--seed 42` with the deck: 18 turns, Forge AI wins, `UNIMPL none`, redaction PASS. `tools/check-engine-crash.sh`:
OK (20 assertions). `node tools/check-deck.mjs decks/pacho-shield.dck`: PASS.

**Rejected.** Keeping the overlay as a harmless duplicate: it keeps the conformance relaxation, which lets *every*
custom card through, for nothing.

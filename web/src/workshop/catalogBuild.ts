/*
 * mtg-table — workshop/catalogBuild.ts
 * Copyright (C) 2026 the mtg-table authors
 * SPDX-License-Identifier: GPL-3.0-or-later
 *
 * **How `catalog.json` is made** — the pure half of `tools/build-workshop-catalog.ts`,
 * and the half `web/test/workshop.test.ts` re-runs to prove the committed file is
 * the one the decks and the corpus produce.
 *
 * The workshop needs, for every card it can put on the pedestal, the facts a
 * `Card` carries on the wire — the type line, the mana cost, power and toughness,
 * whether it is a token. `art.json` has none of them (it is a name → image map),
 * and the workshop runs with **no engine**. So the facts are read once, offline,
 * out of the committed recordings (`fixtures/games/*.jsonl`): every one of them is
 * something Forge itself put on the wire, which is what makes a synthetic card
 * built from them the same shape the arena draws in a real game.
 *
 * Two rules keep it honest:
 *
 *  - **Off the battlefield first, then the most common spelling.** On the
 *    battlefield a card's P/T carries every continuous effect on it — Peggy spends
 *    most of the corpus under Quantum Reduction, so her MODAL battlefield power is
 *    −3 — while in a hand, a graveyard, exile or on the stack it is the printing.
 *    So the modal (types, cost, P/T) over the off-battlefield sightings wins, and
 *    the battlefield's is the fallback (a token is never anywhere else).
 *  - **Only face-up, named cards are read.** A redacted stub and a face-down card
 *    carry no identity (hard rule 8), and are never a source of facts about one.
 *
 * **A deck card the corpus never showed face up takes its facts from the ENGINE**
 * (the personal tier's workshop, **D196**): Forge's own card script — the
 * `Types:`, `ManaCost:` and `PT:` lines of `res/cardsfolder/<letter>/<name>.txt`,
 * which is where the wire's facts come from — formatted as the wire formats them
 * (`Legendary Creature - Human Scientist Villain`, `{4}{B}{B}`), and named in
 * `engine` so the list and the test know which facts are the script's. Doctor
 * Doom and the Hulks had never been face up in a committed recording, so the
 * pedestal could not stand them. A card the engine lacks too stays `missing`.
 *
 * **And one thing the card browser asks** (`threeD`): of each card the list
 * names, what the workshop can show of it in 3D — a body, or the card's own cues —
 * which is whether `#cards`' *View in 3D* button is live (`links.ts`). For that
 * the tool also reads the card names `web/src/arena/cues/cues.json` has an entry
 * for; the card browser imports none of the arena, so the answer is written here.
 *
 * Pure: no `node:fs`, no DOM. The tool and the test do the reading.
 */

/** One `.dck` file, parsed. */
export interface DeckList {
  /** The file's basename, e.g. `pacho-shield.dck`. */
  file: string;
  /** `[metadata] Name=…`, or the basename. */
  name: string;
  cards: DeckCard[];
}

export interface DeckCard {
  name: string;
  count: number;
  section: string;
}

/** What a `Card` on the wire says about a printing — and nothing about a game. */
export interface CardFacts {
  types: string;
  manaCost: string | null;
  power: string | null;
  toughness: string | null;
  token: boolean;
  setCode: string | null;
  /**
   * **Amendment M49** — the card's keyword constants, as a face-up sighting
   * carried them. Written only when a recording the catalog reads carries the
   * key: every committed recording predates M49, so no entry has it today, and
   * the status rehearsal says so (`synthetic.ts`). The day a committed recording
   * carries it, the catalog picks it up with no change here.
   */
  keywords?: string[];
}

/**
 * **What the workshop can show of a card in 3D** — and so whether the card
 * browser's *View in 3D* is live for it (`links.ts`):
 *
 *  - `figure` — a creature or a Vehicle: a body (or a carrier) on the pedestal,
 *    with its clips, its cues, its tuning and its legibility;
 *  - `cues` — any other card with a per-card `cues.json` entry (an Aura, an
 *    Equipment, a land, a spell): its own cues, rehearsed;
 *  - `null` — a card the list names that has neither: the pedestal would show only
 *    the defaults every card of its kind shares.
 */
export type ThreeD = 'figure' | 'cues' | null;

export interface CatalogFile {
  version: 1;
  _generated: string;
  decks: Array<{ file: string; name: string; cards: DeckCard[] }>;
  cards: Record<string, CardFacts>;
  /** Every token the corpus has seen, with how many recordings it appears in. */
  tokens: Array<{ name: string; recordings: number }>;
  /** Deck names neither the corpus nor the engine's scripts give facts for — they preview as a generic card. */
  missing: string[];
  /** Deck names whose facts are the engine's card script's, not the corpus's (D196), in name order. */
  engine: string[];
  /** Every deck card and token by name → {@link ThreeD}, in name order. */
  threeD: Record<string, ThreeD>;
}

export const GENERATED_NOTE =
  "WRITTEN BY tools/build-workshop-catalog.ts from decks/*.dck, fixtures/games/*.jsonl, the engine's card scripts (for a deck card the corpus never showed face up) and the card names in web/src/arena/cues/cues.json — do not edit by hand; web/test/workshop.test.ts fails when it drifts";

/** The words a Forge `Types:` line leads with before its subtypes. */
const SUPERTYPES_AND_TYPES = new Set([
  'Basic', 'Legendary', 'Snow', 'World', 'Ongoing', 'Elite', 'Host',
  'Artifact', 'Battle', 'Conspiracy', 'Creature', 'Dungeon', 'Enchantment', 'Instant', 'Kindred',
  'Land', 'Phenomenon', 'Plane', 'Planeswalker', 'Scheme', 'Sorcery', 'Tribal', 'Vanguard',
]);

/**
 * **A Forge card script's front face, as the wire's facts** (D196): its type line
 * the way `Snap.java` writes one (the supertypes and types, then ` - ` and the
 * subtypes), its mana cost in braces (`no cost` is `null`), its P/T. Pure; the
 * tool reads the script out of Forge's `cardsfolder.zip`.
 */
export function factsFromScript(text: string, setCode: string | null = null): CardFacts | null {
  const field = new Map<string, string>();
  for (const raw of text.split('\n')) {
    const line = raw.trim();
    if (line === 'ALTERNATE') break; // the front face only
    const colon = line.indexOf(':');
    if (colon <= 0) continue;
    const key = line.slice(0, colon);
    if (!field.has(key)) field.set(key, line.slice(colon + 1).trim());
  }
  const typeWords = (field.get('Types') ?? '').split(/\s+/).filter((w) => w !== '');
  if (typeWords.length === 0) return null;
  let lead = 0;
  while (lead < typeWords.length && SUPERTYPES_AND_TYPES.has(typeWords[lead]!)) lead += 1;
  const types = lead === typeWords.length || lead === 0 ? typeWords.join(' ') : `${typeWords.slice(0, lead).join(' ')} - ${typeWords.slice(lead).join(' ')}`;
  const cost = field.get('ManaCost') ?? 'no cost';
  const manaCost = cost === '' || cost === 'no cost' ? null : cost.split(/\s+/).map((c) => `{${c}}`).join('');
  const pt = /^([^/]+)\/(.+)$/.exec(field.get('PT') ?? '');
  return { types, manaCost, power: pt?.[1] ?? null, toughness: pt?.[2] ?? null, token: false, setCode };
}

/**
 * A creature or a Vehicle, from its type line — **`catalog.ts`'s `roleOf`, rule
 * for rule** (`creature` or `vehicle`); written again because this file imports
 * nothing, and `workshop.test.ts` holds the two to the same answer for every entry.
 */
export function isBodiedTypeLine(types: string): boolean {
  if (/(^|\s)Creature(\s|$|—|-)/.test(types)) return true;
  const lower = types.toLowerCase();
  if (/\bland\b/.test(lower) || /\binstant\b|\bsorcery\b/.test(lower)) return false;
  const dash = lower.search(/[—–-]/);
  const sub = dash >= 0 ? lower.slice(dash + 1) : '';
  if (/\baura\b|\bequipment\b/.test(sub)) return false;
  return /\bvehicle\b/.test(sub);
}

/** {@link ThreeD} for one card: its facts (or `null`, never seen face up) and whether `cues.json` names it. */
export function threeDOf(facts: CardFacts | null, hasCueEntry: boolean): ThreeD {
  if (facts !== null && isBodiedTypeLine(facts.types)) return 'figure';
  return hasCueEntry ? 'cues' : null;
}

/**
 * Forge's `.dck`: `[section]` headers, `N Card Name|SET|ART` lines, and a
 * `[metadata]` block of `Key=Value` pairs. The same grammar `tools/fetch-art.ts`
 * reads — written again here because `web/src` never imports from `tools/`.
 */
export function parseDck(file: string, text: string): DeckList {
  const cards: DeckCard[] = [];
  let section = '';
  let name = file;
  for (const raw of text.split('\n')) {
    const line = raw.trim();
    if (line === '' || line.startsWith('#')) continue;
    if (line.startsWith('[') && line.endsWith(']')) {
      section = line.slice(1, -1).toLowerCase();
      continue;
    }
    if (section === 'metadata') {
      const eq = line.indexOf('=');
      if (eq > 0 && line.slice(0, eq).trim().toLowerCase() === 'name') name = line.slice(eq + 1).trim() || file;
      continue;
    }
    if (section === '') continue;
    const match = /^(\d+)\s+(.*)$/.exec(line);
    if (match === null) continue;
    const cardName = (match[2] ?? '').split('|')[0]?.trim() ?? '';
    if (cardName === '') continue;
    cards.push({ name: cardName, count: Number.parseInt(match[1] ?? '0', 10), section });
  }
  return { file, name, cards };
}

/** The card zones of one `state` body, with no assumption about its shape beyond the protocol's. */
function cardsOfState(body: unknown): unknown[] {
  const out: unknown[] = [];
  const b = body as { players?: Array<{ zones?: Record<string, { cards?: unknown[] }> }>; stackCards?: unknown[] };
  for (const player of b.players ?? []) {
    for (const zone of Object.values(player.zones ?? {})) out.push(...(zone.cards ?? []));
  }
  out.push(...(b.stackCards ?? []));
  return out;
}

/** A face-up, named card's facts, or `null` for anything that carries no identity. */
export function factsOf(card: unknown): { name: string; zone: string; facts: CardFacts } | null {
  if (typeof card !== 'object' || card === null) return null;
  const c = card as Record<string, unknown>;
  if (c['hidden'] === true || c['faceDownHidden'] === true || c['faceDown'] === true) return null;
  const name = c['name'];
  const types = c['types'];
  if (typeof name !== 'string' || name === '' || typeof types !== 'string' || types === '') return null;
  const str = (key: string): string | null => (typeof c[key] === 'string' ? (c[key] as string) : null);
  return {
    name,
    zone: typeof c['zone'] === 'string' ? c['zone'] : '',
    facts: {
      types,
      manaCost: str('manaCost'),
      power: str('power'),
      toughness: str('toughness'),
      token: c['token'] === true,
      setCode: str('setCode'),
      // M49: only when the sighting carries the key — a pre-M49 recording has none.
      ...(Array.isArray(c['keywords'])
        ? { keywords: (c['keywords'] as unknown[]).filter((k): k is string => typeof k === 'string') }
        : {}),
    },
  };
}

/**
 * The catalog, from the decks and every `state` body of every recording.
 *
 * `recordings` is `[file, bodies]` in a stable order (the tool sorts by name), so
 * the output is a pure function of the committed files.
 */
export function buildCatalog(
  decks: readonly DeckList[],
  recordings: ReadonlyArray<readonly [string, Iterable<unknown>]>,
  /** The card names `cues.json`'s `cards` block has an entry for (for {@link ThreeD}). */
  cueCards: readonly string[] = [],
  /** A deck card's facts from the engine's card script, for one the corpus never showed face up (D196). */
  engineFacts: (name: string) => CardFacts | null = () => null,
  /**
   * D555: the frozen corpus (`fixtures/games-2.0.14/`), read only for a name the
   * living corpus never showed face up -- a token one game happened to make (the
   * Doombots of Doctor Doom), whose printed facts did not change with the engine.
   * A name the living corpus shows always takes the living corpus's facts.
   */
  fallback: ReadonlyArray<readonly [string, Iterable<unknown>]> = [],
): CatalogFile {
  // name → facts-key → count, and the facts behind each key — twice: off the
  // battlefield (the printing) and on it (the printing plus whatever is on it).
  const spelled = new Map<string, CardFacts>();
  const tokenIn = new Map<string, Set<string>>();
  const tally = (recs: ReadonlyArray<readonly [string, Iterable<unknown>]>, prefix: string) => {
    const off = new Map<string, Map<string, number>>();
    const on = new Map<string, Map<string, number>>();
    for (const [file, bodies] of recs) {
      for (const body of bodies) {
        for (const card of cardsOfState(body)) {
          const seen = factsOf(card);
          if (seen === null) continue;
          const key = JSON.stringify(seen.facts);
          spelled.set(key, seen.facts);
          const into = seen.zone === 'battlefield' ? on : off;
          const t = into.get(seen.name) ?? new Map<string, number>();
          t.set(key, (t.get(key) ?? 0) + 1);
          into.set(seen.name, t);
          if (seen.facts.token) {
            const where = tokenIn.get(seen.name) ?? new Set<string>();
            where.add(prefix + file);
            tokenIn.set(seen.name, where);
          }
        }
      }
    }
    return { off, on };
  };
  const living = tally(recordings, '');
  const frozenT = tally(fallback, 'frozen:');

  const modal = (name: string): CardFacts | null => {
    const tally = living.off.get(name) ?? living.on.get(name) ?? frozenT.off.get(name) ?? frozenT.on.get(name);
    if (tally === undefined) return null;
    let best: string | null = null;
    let bestCount = -1;
    // Ties broken by the key's own spelling, so the answer never depends on Map order.
    for (const [key, count] of [...tally].sort((a, b) => (a[0] < b[0] ? -1 : a[0] > b[0] ? 1 : 0))) {
      if (count > bestCount) {
        best = key;
        bestCount = count;
      }
    }
    return best === null ? null : (spelled.get(best) ?? null);
  };

  const ordered = [...decks].sort((a, b) => {
    // The deck in play first (CLAUDE.md), then the deck a bare `./scripts/play.sh`
    // seats against it (config.json's `match.aiDeck`, D106 — villain identity,
    // D221), then the rest by name.
    const rank = (d: DeckList): number => (d.file === 'pacho-shield.dck' ? 0 : d.file === 'doom-legion.dck' ? 1 : 2);
    return rank(a) - rank(b) || (a.file < b.file ? -1 : a.file > b.file ? 1 : 0);
  });

  const cards: Record<string, CardFacts> = {};
  const missing: string[] = [];
  const engine: string[] = [];
  const threeD: Record<string, ThreeD> = {};
  const cued = new Set(cueCards);
  const want = new Set<string>();
  for (const deck of ordered) for (const card of deck.cards) want.add(card.name);
  const tokens = [...tokenIn.keys()].sort();
  const tokenNames = new Set(tokens);
  for (const token of tokens) want.add(token);
  for (const name of [...want].sort()) {
    let facts = modal(name);
    if (facts === null && !tokenNames.has(name)) {
      facts = engineFacts(name);
      if (facts !== null) engine.push(name);
    }
    if (facts === null) missing.push(name);
    else cards[name] = facts;
    threeD[name] = threeDOf(facts, cued.has(name));
  }

  return {
    version: 1,
    _generated: GENERATED_NOTE,
    decks: ordered.map((deck) => ({ file: deck.file, name: deck.name, cards: deck.cards })),
    cards,
    tokens: tokens.map((name) => ({ name, recordings: tokenIn.get(name)?.size ?? 0 })),
    missing,
    engine,
    threeD,
  };
}

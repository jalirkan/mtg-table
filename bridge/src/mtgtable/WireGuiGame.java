/*
 * mtg-table -- a local browser client for Magic: The Gathering on the Forge engine.
 * Copyright (C) 2146 mtg-table contributors.
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE.  See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with
 * this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * The openView wiring follows Forge's own HostedMatch.startGame (Card Forge
 * project, GPL-3.0-or-later): bus registration and the InputQueue observer loop,
 * which Forge performs only for a RemoteClientGuiGame and which we must
 * therefore do by hand.
 */

/*
 * A MAP OF THIS FILE, section by section.
 *
 * This block mirrors the table in docs/guides/java-for-typescript-people.md,
 * chapter 9.2 ("The file, section by section"); the rest of chapter 9 follows
 * one ask and one act through the threads named here.  THIS HEADER IS THE
 * AUTHORITATIVE COPY, because it moves with the code: a change that moves a
 * section, or a member named below, fixes its line numbers here in the same
 * commit, and the guide's table is brought into line from this one.  Every
 * number below was checked with `grep -n` against this file as it stands.  A
 * section runs from its own `// ====` banner to the line before the next one,
 * and the rows are in the file's order.  Comments only: this block changes no
 * bytecode.
 *
 * Threads (chapter 9.1):
 *   GAME  Forge's game thread, Game-0.  The three hops named below run on a
 *         SECOND Game-n worker of Forge's cached pool, which passes the
 *         game-thread assert too; each is tagged `ALLOW hop:` with the decision
 *         that argues it, and tools/lint-bridge.sh fails a fourth (hard rule 3,
 *         D181).
 *   EDT   mtg-table-EDT, HeadlessGuiBase's single-thread executor: Forge draws
 *         its prompts from it, and every act is applied on it (D17).
 *   IO    the transport's thread, where a client's frame arrives: mtg-table-io
 *         (the console, auto and null transports) or netty's mtg-table-ws.
 *   MAIN  MtgTable's main thread: it wires the seat, starts the match, then
 *         waits for games to start and end.
 *   BG    mtg-table-bg, HeadlessGuiBase.runBackgroundTask's threads.  No member
 *         here is written for one in a game; the build's OverRaceSelfTest
 *         drives emit, logC2s and finishGame from them.
 * Locks:
 *   LOG   the current GameLog's monitor, held across numbering a frame AND
 *         pushing it, so no two threads push seq 6 ahead of seq 5.
 *   LIFE  `lifecycle`, the monitor MtgTable's loop waits on: games started and
 *         games finished.
 *   INPUT `inputLock`: the input struct and its generation change together.
 *
 * sec  lines      what is there, and its members (line)
 *                 thread | lock | governed by
 * ---  ---------  --------------------------------------------------------------
 * -    228-271    the class comment, then the class declaration (270): the three
 *                 rules this file is written to -- a push touches only getId() on a
 *                 view; only the game thread may block; no thread of ours is named Game*
 *                 - | - | report 07 section 2.5, hard rules 2 and 3
 * -    272-1017   construction and injected wiring: the constructor (670),
 *                 setHostedMatch (690), setSession (695), setLogFactory (705),
 *                 awaitGameEnd (839) and awaitGameStart (844) with their await
 *                 (871), the run summary's counters from unimplemented (888) to
 *                 refreshesSkipped (1010)
 *                 MAIN | LIFE, for the game counters | report 07 section 3; D44
 * -    1018-1207  frame emission: emit (1029), logC2s (1112), envelope (1148),
 *                 notice (1175), unimpl (1196), fired (1204)
 *                 whichever thread emits: GAME (`state`), EDT (`input`, notices),
 *                 IO, MAIN (game 1's `hello_ok`), and BG in the build | LOG, taken
 *                 at 1067 and 1132, with `over` re-checked under it at 1088 and 1133 |
 *                 protocol sections 1 and 8.4: `over` is terminal (OverRaceSelfTest)
 * 1    1208-1428  openView, the wiring hook: openView (1220), seedPhaseStops (1312),
 *                 resetForGame (1367), the one reset hook between games
 *                 game 1: MAIN, the caller of HostedMatch.startMatch; later games:
 *                 EDT, from an `act: newGame` | LIFE; `deferred` and INPUT inside the
 *                 reset | report 07 section 4.1; D44 and amendment M38; D38
 * 2    1429-1793  handleGameEvents, THE snapshot hook: handleGameEvents (1449),
 *                 flushState (1464), OutcomeWatcher (1555), FinishWatcher (1577),
 *                 engineFinished (1593), the test hooks (1617-1725), captureOutcome
 *                 (1739; its hop is at 1745, tagged D39)
 *                 GAME; a batch that arrives on any other thread is buffered in
 *                 `deferred` (1452-1457); engineFinished runs on the EDT | `deferred`'s
 *                 monitor; LOG through emit | hard rule 3, D5; D114 (FinishWatcher);
 *                 D39 (the hop); amendments M4 and M11
 * 3    1794-2237  the input path: InputState (1799), engineInput (1867),
 *                 mutateInput (1892), inputBody (1908), showPromptMessage (2019),
 *                 updateButtons (2034), setSelection (2094, D553) and its zone hint
 *                 (2133), setCard (2163), peekInput (2005, M65 / M66's InputPeek
 *                 read) and the rest of the prompt pushes
 *                 Forge pushes from the EDT, from GAME and from the thread of a click
 *                 | INPUT (1897-1904); the push goes out after it is released
 *                 (1905) | D22 (inputGen), amendment M42 (inputSeen), protocol
 *                 section 4
 * 4    2238-2414  the other pushes: updateCurrentPlayer (2248, AbstractGuiGame's
 *                 own abstract member), the overlays, message (2303), showErrorDialog
 *                 (2309), finishGame (2315), engineCrashed (2337), afterGameEnd
 *                 (2350), emitOver (2367)
 *                 mostly the EDT; engineCrashed on the dying Game-n thread; emitOver
 *                 on whichever thread saw the outcome | `this`, so `over` goes out
 *                 once; LIFE, for games finished | amendments M4 and M11; D114; D115
 * 5    2415-2488  openZones, a hint and not a question: openZones (2440), the
 *                 zone-hint helpers (2458-2487); on 2.0.16 the other zone members
 *                 are gone and setSelection carries the selection's zones (D553)
 *                 EDT (openZones sometimes GAME) | INPUT, through engineInput |
 *                 protocol section 4.3
 * 6    2489-2512  phase stops: isUiSetToSkipPhase (2499), asked on every step (and
 *                 M64's one-step stop at the end step a yield reached)
 *                 GAME | none (a ConcurrentHashMap) | D19, D38
 * 6b   2513-2872  the comfort snapshot, M6's four answers, M61's and M63's: Snap.Comfort
 *                 (2522), playableNow (2595), activatableNow (2619), stopNames (2644),
 *                 activeYieldJson (2660), undoStateJson (2702), D553's mana undo --
 *                 manaUndoAvailable (2730), manaUndo (2741), manaUndoCancelLabel (2769),
 *                 cancelUndoes (2785) -- rawYieldKey (2824; lint rule 4b's one tagged
 *                 key read is at 2825), handleFor (2829), standingYield (2854)
 *                 GAME, inside Snap.state; the mana undo on the EDT | none | D41, D42,
 *                 D413, D420, D553
 * 7    2873-4059  the ask path: ask (2891), decode (2949), askChecked (2992, M68), the option writers
 *                 (3032-3135), then the blocking members: getAbilityToPlay (3139)
 *                 and its asynchronous menu (3216-3427; its hop is at 3281, tagged
 *                 D22; M69's lone-ability menu at 3161), confirm (3430), getChoices (3530), order (3576),
 *                 chooseSingleEntityForEffect (3640), assignCombatDamage (3726),
 *                 assignGenericAmount (3856), manipulateCardList (3986), sideboard
 *                 (4037) and the rest
 *                 GAME, which parks until the answer comes; getAbilityToPlay arrives
 *                 on the EDT and hops (D22) | LOG while the ask is numbered
 *                 (2934-2942); none while parked | protocol sections 5 and 5.4 (null
 *                 is always an answer); D15, D24; D20, D22
 * 8    4060-5032  the inbound path, acts: onAct (4065), applyAct (4092), concede
 *                 (4229), setPhaseStop (4425), newGame (4527), yieldTo (4595) with
 *                 M64's yieldToEndStepOrOpponent (4670) and EndStepWatcher (4732, GAME),
 *                 setYield (4838), refreshState (4939; its hop is at 4948, tagged
 *                 D39), refreshSnapshot (4972), enginePausedForSeat (5021)
 *                 onAct on IO; applyAct and every act on the EDT; refreshSnapshot on
 *                 a second Game-n worker | LOG, for the act's c2s line | D17, D39,
 *                 D41, D42, D114, amendment M8
 * 8b   5033-5436  the acts that write the engine from the EDT, then answers, resync
 *                 and disconnect: notNow (5053), engineFacts (5098), GuardFeeds (5107),
 *                 pressOk (5150), passPriority (5171, D553), onAnswer (5191), onResync (5226),
 *                 onDisconnect (5281), close (5300); D448's abandonForAbsentSeat (5348), its
 *                 pure check abandonRefusal (5389), newGameAfterAbandon (5426)
 *                 notNow and pressOk on the EDT; onAnswer, onResync and onDisconnect
 *                 on IO; D448's pair on MAIN, posting to the EDT | none of its own:
 *                 volatile reads and atomics (a frame written here takes LOG in emit or
 *                 logC2s) | D136, amendment M48; D27, amendment M42; D24; D448, M70
 * 9    5437-5493  answer coercion: asInt (5449), asBool (5453), asIntArray (5457),
 *                 asIntMap (5461), indexOfIdentity (5466), actBody (5471); the
 *                 rest of it lives in Ask.java
 *                 any thread (pure functions) | none | protocol section 5.3
 */

package mtgtable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Function;

import forge.LobbyPlayer;
import forge.card.MagicColor;
import forge.deck.CardPool;
import forge.deck.DeckFormat;
import forge.game.GameType;
import forge.game.GameEntityView;
import forge.game.GameView;
import forge.game.card.CardView;
import forge.game.card.IHasCardView;
import com.google.common.eventbus.Subscribe;

import forge.game.event.GameEvent;
import forge.game.event.GameEventGameFinished;
import forge.game.event.GameEventGameOutcome;
import forge.game.event.GameEventAttackersDeclared;
import forge.game.event.GameEventSpellAbilityCast;
import forge.game.event.GameEventTurnBegan;
import forge.game.event.GameEventTurnPhase;
import forge.game.phase.PhaseType;
import forge.game.player.DelayedReveal;
import forge.game.player.IHasIcon;
import forge.game.player.Player;
import forge.game.player.PlayerView;
import forge.game.spellability.SpellAbilityView;
import forge.game.zone.ZoneType;
import forge.gamemodes.match.AbstractGuiGame;
import forge.gamemodes.match.HostedMatch;
import forge.gamemodes.match.NextGameDecision;
import forge.gamemodes.match.Selection;
import forge.gamemodes.match.input.Input;
import forge.gamemodes.match.input.InputPassPriority;
import forge.gamemodes.match.input.InputPayMana;
import forge.gamemodes.match.input.InputQueue;
import forge.gui.FThreads;
import forge.gui.control.GameEventForwarder;
import forge.interfaces.IGameController;
import forge.item.PaperCard;
import forge.localinstance.properties.ForgePreferences;
import forge.localinstance.properties.ForgePreferences.FPref;
import forge.localinstance.skin.FSkinProp;
import forge.model.FModel;
import org.apache.commons.lang3.Range;
import forge.player.AutoYieldStore;
import forge.player.PlayerControllerHuman;
import forge.player.PlayerZoneUpdate;
import forge.player.PlayerZoneUpdates;
import forge.trackable.TrackableCollection;
import forge.trackable.TrackableObject;
import forge.util.FSerializableFunction;
import forge.util.ITriggerEvent;
import forge.util.ThreadUtil;

import mtgtable.Json.JsonOut;

/**
 * The M2 seam: one human seat's {@code IGuiGame}, rendered as
 * {@code docs/protocol.md} frames over a {@link Transport}.
 *
 * <p>All 27 abstract members are present -- 26 from {@code IGuiGame} plus
 * {@code AbstractGuiGame}'s own {@code protected updateCurrentPlayer}, which is
 * not on the interface and without which the class does not compile.  That is
 * Forge 2.0.16's seam (D553); 2.0.14's was 37
 * ({@code docs/research/07-wireguigame-spec.md} section 3), and the ten it lost
 * became defaults or went away -- the overrides of the defaults are kept, so
 * the run summary still names them when they fire.  Every one of them either pushes a
 * frame, asks a question, or returns a documented default; <b>none of them
 * throws</b>, because a game that degrades is debuggable and a game that
 * dead-ends is not.
 *
 * <h2>The three rules this file is written to (report 07 section 2.5)</h2>
 *
 * <ol>
 *   <li><b>A push may touch only {@code getId()} on a view.</b>  Pushes arrive
 *       on four different threads -- EDT, game thread, click thread, and our io
 *       thread -- and {@code Tracker} is game-thread-only.  So a push serialises
 *       ids and the scalars Forge handed it, and everything else comes from
 *       {@link Snap#state}.</li>
 *   <li><b>Only the game thread may block.</b>  Every value-returning override
 *       opens with {@code if (!ThreadUtil.isGameThread()) return <default>;}.
 *       That is what stops {@code openZones}-on-the-EDT from parking the thread
 *       that draws every prompt.</li>
 *   <li><b>No thread we create is named {@code Game*}.</b>  See
 *       {@link Transport}.</li>
 * </ol>
 *
 * <h2>Why the input path matters more than the ask path</h2>
 *
 * With {@code IGuiBase.isLibgdxPort() == false}, nearly every yes/no in Forge
 * arrives as an {@code InputConfirm} -- a prompt plus two buttons through
 * {@code showPromptMessage} / {@code updateButtons} -- and not as
 * {@code IGuiGame.confirm}, because every direct {@code getGui().confirm(...)}
 * call site is guarded by {@code if (getGui().isLibgdxPort())}.  A client that
 * implements only the blocking calls sits forever at a prompt it never
 * receives.  Protocol section 4.2 is the same fact from the other end:
 * <b>a disabled OK means the engine wants a card click.</b>
 */
public final class WireGuiGame extends AbstractGuiGame implements Transport.Inbound {

    // ==================================================================
    // Construction and injected wiring
    // ==================================================================

    /** Game 1's id, and the stem every later game's id is built from. */
    private final String baseGameId;
    /**
     * The id of the game being played <b>now</b>: {@link #baseGameId} for game 1,
     * {@code <base>-g<n>} after that (protocol amendment M38).  Volatile because
     * the swap happens on the EDT inside {@link #openView} and every emitter
     * thread reads it.
     */
    private volatile String gameId;
    private final Transport transport;
    /**
     * The frame log of the game being played now -- <b>one file per game</b>,
     * because line 0 of a log is its session header and a second header in the
     * middle of a file is not a frame (protocol section 8).
     */
    private volatile GameLog log;
    /** Opens game <i>n</i>'s log; injected by {@link MtgTable}. */
    private LogFactory logs;
    private final ReplyPool pool = new ReplyPool();

    /** Injected by {@link MtgTable} before {@code HostedMatch.startMatch}. */
    private HostedMatch hosted;
    /** Builds line 0 of the log; needs the seat, so it runs in {@link #openView}. */
    private Session session;

    private volatile GameView gameView;
    /** The seat every redaction decision in this stream is made against. */
    private volatile PlayerView viewer;

    /** Our own forwarder -- NOT the one {@code HostedMatch} makes for remote clients. */
    private GameEventForwarder forwarder;

    // ---- counters and worklists the run summary prints -------------------
    private final Set<String> unimpl = new LinkedHashSet<>();
    private final Set<String> membersFired = new LinkedHashSet<>();
    private final Set<String> askKinds = new LinkedHashSet<>();
    private final AtomicInteger stateFrames = new AtomicInteger();
    private final AtomicInteger deferredEvents = new AtomicInteger();
    /** {@code setCard}/{@code setPanelSelection} pushes that carried a card, by thread. */
    private final AtomicInteger focusOnGameThread = new AtomicInteger();
    private final AtomicInteger focusOffGameThread = new AtomicInteger();
    /** Notices whose title or text {@link Snap#sweepText} blanked. */
    private final AtomicInteger noticeStringsSwept = new AtomicInteger();
    private final AtomicLong askSeq = new AtomicLong();
    /**
     * Bumped by <b>every</b> {@code input} re-emission ({@link #mutateInput}, so
     * {@link #engineInput} and {@code onResync} both count).  It exists for one
     * reader: {@link #emitAbilityMenu}, which builds an ask body on a
     * <em>second</em> {@code Game-n} thread and must not walk the view graph
     * after Forge has left the input that asked for it (decision <b>D22</b>).
     */
    private final AtomicLong inputGen = new AtomicLong();
    private final AtomicInteger errors = new AtomicInteger();
    /**
     * Amendment M64 (D421): the running {@code yieldTo {kind:"endStepOrOpponent"}}
     * -- whose end step and in which turn -- or null.  It rides on Forge's own
     * marker at that end step, and it is running exactly while that marker is
     * ({@link #endStepYieldRunning}); {@link EndStepWatcher} ends it.
     */
    private volatile EndStepYield endStepYield;
    /**
     * M64: the end step the yield reached, for the one priority there: the seat
     * stops at it even when its phase stops skip it ({@link #isUiSetToSkipPhase}).
     * Cleared at the next step.
     */
    private volatile EndStepYield endStepStop;

    /** M64: the end step a yield runs to: the turn player's id and the turn number ({@code state.turn}). */
    private record EndStepYield(int ownerId, int turn) { }

    /** M65 / M66: an {@link InputPeek} read that threw (the frame went out with null). */
    private final AtomicInteger peekErrors = new AtomicInteger();
    /** M67 (D424): assign_damage answers refused by DamageRule (each re-asked with its reason). */
    private final AtomicInteger damageRefusals = new AtomicInteger();
    /** M67 (D424): attackers whose assignment the seat skipped (null with maySkip) since the last one applied. */
    private final Set<Integer> damageSkips = new java.util.HashSet<>();
    /** M68 (D426): answers to the other ten kinds refused by AnswerRule (each re-asked with its reason). */
    private final AtomicInteger answerRefusals = new AtomicInteger();
    /**
     * M68 (D426): the bounds of the {@code getInteger} this game thread is inside,
     * so its "Other..." {@code text} ask can carry and check them
     * ({@link #getInteger(String, int, int, int)}); null outside one.
     */
    private final ThreadLocal<int[]> integerBounds = new ThreadLocal<>();
    /** M64: yields to "an opponent acts or the end step" that {@link EndStepWatcher} ended. */
    private final AtomicInteger endStepYieldsEnded = new AtomicInteger();
    /** M6 acts the seat actually used, for the run summary and the evidence table. */
    private final AtomicInteger newGamesRequested = new AtomicInteger();
    private final AtomicInteger yieldsSet = new AtomicInteger();
    private final AtomicInteger yieldsTo = new AtomicInteger();
    private final AtomicInteger phaseStopsSet = new AtomicInteger();
    /** {@code undo} acts APPLIED to the engine -- D136: one refused as "Not now" is not an undo. */
    private final AtomicInteger undosApplied = new AtomicInteger();
    /** D39: refresh hops that found the engine running and skipped the walk. */
    private final AtomicInteger refreshesSkipped = new AtomicInteger();

    // ---- D136: the acts that write the engine from the EDT ----------------
    /**
     * {@code undo} and {@code useMana} acts refused with {@code notice {title:"Not
     * now"}} because the engine was not quiet (decision <b>D136</b>, protocol
     * amendment M48): {@code {undo, useMana}}.
     */
    private final AtomicInteger undosNotNow = new AtomicInteger();
    private final AtomicInteger useManaNotNow = new AtomicInteger();
    /**
     * Our own view-walking hops ({@link #refreshState}, {@link #asyncAbilityMenu})
     * between their submission -- on the EDT -- and the end of their runnable.
     * Counted from submission, not from the worker's start, so a hop the pool has
     * accepted but not yet scheduled is already in flight (D136 condition 7).
     */
    private final AtomicInteger hopsInFlight = new AtomicInteger();
    /**
     * Every game thread that has entered the bridge ({@link #flushState},
     * {@link #ask}): the threads whose {@link Thread#getState} D136's last
     * condition reads.  {@code Game-0}, Forge's own workers once they emit or
     * ask, and our hops.  A handful for the life of the process (the cached pool
     * reuses its threads); a terminated one is dropped when it is next seen.
     */
    private final Set<Thread> engineThreads = ConcurrentHashMap.newKeySet();
    /** Asks a game thread has registered with {@link ReplyPool}: the engine answering a press by ASKING. */
    private final AtomicLong engineAsks = new AtomicLong();
    /**
     * D136 condition 6: the last OK / pass this EDT gave an
     * {@code InputPassPriority} that is still up, with the input generation and
     * {@link #engineAsks} as they were before the press.  While all three are
     * unchanged, Forge may be running the pass on a worker (the mana-lost
     * confirm) that has not reached the bridge yet.  Written and read on the EDT.
     * {@link ActGuard.PassMark}, so the guard's pure half judges it.
     */
    private volatile ActGuard.PassMark passPress;

    /**
     * D136: a {@code concede} that arrived while the engine was not quiet.  The
     * seat's outcome is already written (one field); the rest of
     * {@code PlayerControllerHuman.concede()} -- the player-list walk -- waits
     * for the engine to end the game itself or to park on this seat.  While it
     * is set, the seat is asked nothing more: {@link #ask} answers null at once.
     */
    private volatile boolean pendingConcede;
    /** One {@link #retryConcede} on the EDT at a time. */
    private final java.util.concurrent.atomic.AtomicBoolean concedeRetryPosted =
            new java.util.concurrent.atomic.AtomicBoolean();
    /** How many times {@link #retryConcede} has looked since the concede was deferred. */
    private final AtomicInteger concedeRetries = new AtomicInteger();
    /** {@link #retryConcede}'s poll: every 25 ms, for up to 30 s, then it gives up and says so. */
    private static final int CONCEDE_RETRY_MS = 25;
    private static final int CONCEDE_RETRY_LIMIT = 1200;
    /** D136: concedes applied at once, and deferred: {@code {now, deferred}}. */
    private final AtomicInteger concedesNow = new AtomicInteger();
    private final AtomicInteger concedesDeferred = new AtomicInteger();

    /**
     * Frames that passed a fast-path check ({@link #emit}, {@link #logC2s}, the ask
     * path), then lost the race to {@code over} and were dropped by the re-check under
     * the log's monitor.  Not an error -- the drop IS the fix -- but counted,
     * because a race nobody can see is a race nobody can prove closed.
     */
    private final AtomicInteger lateFramesDropped = new AtomicInteger();

    // ---- the ask path ----------------------------------------------------
    /** askId -> the ask-local option array.  The ONE identity map in the ask path. */
    private final Map<String, List<Object>> pendingOpts = new ConcurrentHashMap<>();
    /** abilityId -> view, filled by every {@code ability_menu}, read by {@code clickAbility}. */
    private final Map<Integer, SpellAbilityView> abilityIndex = new ConcurrentHashMap<>();
    /**
     * askId -&gt; the ask-local option array of an ask <b>no game thread is parked
     * on</b>.  Today that is exactly one kind: the asynchronous
     * {@code ability_menu} {@link #asyncAbilityMenu} pushes when the engine asks
     * which of a card's abilities to play from inside a click, i.e. on the EDT,
     * where blocking is forbidden.  Its answer arrives through {@link #onAnswer}
     * like any other and is applied with {@code IGameController.selectAbility};
     * it is never registered with {@link ReplyPool}, because there is nothing to
     * unpark.
     */
    private final Map<String, List<Object>> asyncAsks = new ConcurrentHashMap<>();

    /**
     * M68 (D426): what it takes to ask an asynchronous menu AGAIN, with a
     * reason, without walking a view: the host card's id, the options array as
     * the first asking wrote it, and the input generation it belongs to.  Keyed
     * like {@link #asyncAsks}, and cleared with it.
     */
    private record AsyncMenu(int hostId, String optionsJson, long gen) { }

    private final Map<String, AsyncMenu> asyncMenus = new ConcurrentHashMap<>();

    /**
     * M69 (D427): the ability ids a click on one of the seat's own permanents
     * must not activate on its own ({@link Playables#confirmFirst}), as of the
     * last snapshot at the seat's priority -- written on the game thread,
     * read on the click's thread (the EDT), integers only.
     */
    private volatile Set<Integer> confirmFirstIds = Set.of();
    /** M69: lone abilities a click raised a one-option menu for instead of activating. */
    private final AtomicInteger loneMenus = new AtomicInteger();

    // ---- the snapshot index an `act` resolves against (built on the game thread)
    private volatile Map<Integer, CardView> cardIndex = Map.of();
    private volatile Map<Integer, PlayerView> playerIndex = Map.of();
    /** {@link Snap#labelIndex} of {@link #cardIndex}: each card's gated label, for the EDT's notices. */
    private volatile Map<Integer, String> labelIndex = Map.of();
    /**
     * {@link Snap#zoneIndex}: where the last snapshot placed each card it saw
     * outside the battlefield and the stack, as a player id and a zone name --
     * what {@link #setSelection}'s zone hint reads instead of a view (D553).
     */
    private volatile Map<Integer, Snap.ZoneOf> zoneIndex = Map.of();
    /**
     * The ids the last frame concealed, cached on the game thread for the same
     * reason {@link #cardIndex} is: {@link #notice} is reached from the EDT, from
     * our io thread and from the game thread, and {@link Snap#sweepText} needs a
     * frame's answer without walking the view graph to get it.
     */
    private volatile Set<Integer> concealedNow = Set.of();

    // ---- handleGameEvents' off-thread buffer (report 07 section 4.2) ------
    private final List<GameEvent> deferred = new ArrayList<>();

    // ---- phase stops: ours, per game, seeded from prefs (report 11 section 3.3)
    private final Map<Integer, EnumSet<PhaseType>> skips = new ConcurrentHashMap<>();
    /** Every seat's id, in {@code openView} order, so "the other seats" is answerable. */
    private volatile List<Integer> seatIds = List.of();

    // ---- auto-yield: the opaque handle table (report 11 section 5.2) ------
    /**
     * {@code StackItemView.getKey()} -&gt; the handle we ship, and back.
     *
     * <p><b>This pair of maps is the only place a raw Forge yield key exists in
     * this process</b>, and that is the point: the key is
     * {@code CardView.toString() + ": " + the ability's text}, i.e. a card name,
     * its id and its rules text -- the text channel report 06 section 4 opens
     * with.  {@code state.stack[].yieldKey} carries {@code "y7"} instead,
     * interned for the life of one game, and {@code act: setYield} resolves it
     * back here.  {@code tools/lint-bridge.sh} rule 4b fails a build in which
     * {@code getKey()} is called on <b>any</b> identifier declared
     * {@code StackItemView} anywhere under {@code bridge/src} except the single
     * tagged line in {@link #rawYieldKey} -- the rule works from the declared
     * type rather than from the receiver's spelling precisely so that renaming
     * {@code si} to {@code top} does not turn it off -- and
     * {@code tools/check-redaction.mjs} fails a log whose {@code yieldKey}
     * contains a space or a {@code (}.
     */
    private final Map<String, String> keyToHandle = new ConcurrentHashMap<>();
    private final Map<String, String> handleToKey = new ConcurrentHashMap<>();
    private final AtomicInteger handleSeq = new AtomicInteger();

    // ---- the `input` struct, assembled from four threads ------------------
    private final Object inputLock = new Object();
    private final InputState in = new InputState();

    private volatile String overBody;
    /**
     * True once a {@code state} carrying a non-null {@code gameOver} has been
     * emitted.  M2 follow-up 1 / amendment M4: {@code over} is emitted "after
     * the state that carries it", and the committed
     * {@code fixtures/games/human-auto-42.jsonl} was one state short of that,
     * because {@code captureOutcome} reached {@code emitOver} through the
     * forwarder rather than through a flush of its own.  {@link #captureOutcome}
     * now reads this flag and emits the missing snapshot itself.
     */
    private volatile boolean gameOverStateEmitted;
    /** A {@link #captureOutcome} is queued on Forge's game pool; {@link #emitOver} waits for it. */
    private volatile boolean captureInFlight;
    private volatile boolean overEmitted;
    /**
     * <b>Forge has finished the current game</b> -- decision <b>D114</b>,
     * protocol amendment <b>M45</b>.  Set on the EDT by {@link #engineFinished},
     * which {@link FinishWatcher} queues there from the game's own thread once
     * {@code GameEventGameFinished} has been dispatched to every subscriber.
     *
     * <p>Our {@code over} is emitted at the OUTCOME ({@link #captureOutcome}),
     * which is well before Forge has finished with the game: after the outcome
     * the game thread still runs {@code Match.startGame}'s tail (ownership
     * changes, cache clears, {@code GameEventGameFinished}, a {@code System.gc()}),
     * and {@code FControlGameEventHandler} answers {@code GameEventGameFinished}
     * by queueing {@code showPromptMessage}, {@code updateButtons} and
     * {@code finishGame()} on the EDT for this very object.  A client that
     * answers {@code over} with {@code act: newGame} at once could get its act
     * onto the EDT first -- measured once in two gate runs at a load average of
     * 15-32 (PLAN.md slice-4 follow-up 13(c)) and every time with
     * {@link #HOLD_GAME_END_MS} -- and then the restart ran, {@link #openView}
     * re-armed {@link #overEmitted} for game n+1, and game n's late
     * {@code finishGame()} emitted game n+1's {@code over} before it had dealt a
     * card.  {@link #newGame} therefore QUEUES an act that arrives before this
     * is set, and {@link #engineFinished} applies it.
     */
    private volatile boolean engineFinished;
    /** The early {@code act: newGame} {@link #engineFinished} will apply.  Written and run on the EDT. */
    private volatile Runnable queuedNewGame;
    /**
     * <b>A test hook, and nothing else</b> (decision D114): hold the game thread
     * this many ms after it has emitted {@code over}, so the window between the
     * outcome and {@code GameEventGameFinished} is wide open and an immediate
     * {@code act: newGame} lands in it every time.  Read once from the
     * environment variable {@code MTGTABLE_HOLD_GAME_END_MS}; unset (the only
     * value anybody plays with) it is 0 and costs nothing.  Gate step 10g sets
     * it, which is what turns 13(c) from a load-dependent flake into a
     * deterministic regression test.
     */
    static final long HOLD_GAME_END_MS = holdGameEndMs();
    /**
     * <b>A test hook, and nothing else</b> (decision <b>D136</b>): hold the game
     * thread this many ms -- spinning, so it reads RUNNABLE, as a thread doing
     * engine work does -- at the first <em>undo window</em> of a game: a
     * {@code state} this seat can undo from ({@code undo.can}, depth &gt; 0) has
     * just gone out and <b>no input is up</b>.  That is the moment the story
     * branch's gate run crashed in: the mana payment's {@code stop()} has removed
     * the {@code InputPayMana} and is flushing our forwarder, and the next thing
     * the engine does is count the latch down and let {@code Game-0} put the spell
     * on the stack -- {@code MagicStack.add} &rarr; {@code recordUndoableActions}
     * &rarr; {@code clearUndoStack}.  A client that answers that {@code state}
     * with {@code act: undo} lands inside the hold every time, which turns a race
     * the gate hit once into a reproduction that runs the same way every run.
     * Read once from {@code MTGTABLE_HOLD_UNDO_WINDOW_MS}; unset (the only value
     * anybody plays with) it is 0 and costs nothing.  Holds once per game, and
     * stops holding for the session once an undo has arrived during a hold.
     */
    static final long HOLD_UNDO_WINDOW_MS = envMs("MTGTABLE_HOLD_UNDO_WINDOW_MS");
    /**
     * <b>The negative control, and nothing else</b> (D136): with
     * {@code MTGTABLE_TEST_UNGUARDED_ACTS=1} the bridge applies {@code undo} and
     * {@code useMana} whenever they arrive, as it did before D136, so the
     * reproduction above can be shown to go red with the guard off.  Announced on
     * stderr when the class loads; nothing in the repo sets it except the
     * negative-control run in {@code tools/undo-race-repro.sh}.
     */
    static final boolean TEST_UNGUARDED_ACTS = unguardedActs();
    /** The game thread {@link #HOLD_UNDO_WINDOW_MS} is holding right now, or null. */
    private volatile Thread undoWindowHolder;
    /** {@link #HOLD_UNDO_WINDOW_MS}: this game's hold has happened. */
    private volatile boolean undoWindowHeldThisGame;
    /** {@link #HOLD_UNDO_WINDOW_MS}: an undo has arrived during a hold, so no more holds. */
    private volatile boolean undoWindowRaced;
    /** {@link #HOLD_UNDO_WINDOW_MS}: holds, and holds across which the undo stack changed. */
    private final AtomicInteger undoWindowHolds = new AtomicInteger();
    private final AtomicInteger undoWindowMutated = new AtomicInteger();
    /** Acts that arrived while a hold was on, and what became of them: {@code {refused, applied}}. */
    private final AtomicInteger undoWindowRefused = new AtomicInteger();
    private final AtomicInteger undoWindowApplied = new AtomicInteger();
    /** {@link #TEST_UNGUARDED_ACTS}: writes the guard would have refused and did not. */
    private final AtomicInteger unguardedWrites = new AtomicInteger();
    private volatile boolean closed;
    /**
     * True once {@link #openView} has written the session header and the game
     * exists.  Before that the log rejects frames (correctly: line 0 must be the
     * header) and an act has nothing to act on.
     */
    private volatile boolean ready;
    /**
     * True once the engine has asked this seat for something.  An act before
     * that is not merely useless: a concede delivered while
     * {@code Match.prepareAllZones} is still walking the player list removes a
     * player mid-iteration and Forge throws {@code IndexOutOfBoundsException}
     * inside its own setup.  Measured, with a piped stdin.
     *
     * <p><b>Armed only by {@link #engineInput}</b> -- i.e. only by Forge.  A
     * client frame must never arm it; {@code onResync} used to, through
     * {@code mutateInput}, which handed a reconnecting browser the crash this
     * flag exists to prevent.
     *
     * <p><b>It has a second reader, and it is on the wire</b> (amendment
     * <b>M42</b>): {@link #onResync} re-emits an {@code input} only once this is
     * armed, so the client's first {@code input} is a truthful proxy for "the
     * engine has asked this seat something" and a client may treat it as this
     * guard lifting.  Before M42 a connect re-delivered the empty pre-engine
     * struct and a client that acted on it had its act dropped.
     */
    private volatile boolean inputSeen;
    /**
     * <b>D448</b>: whether {@link #controller()} resolved to a controller at the
     * engine's last {@link #engineInput} this game.  Written on that push's
     * thread just BEFORE {@link #inputSeen} is armed, so a reader that sees
     * {@code inputSeen} sees this push's value too; reset with it in
     * {@link #resetForGame}.  {@link #abandonForAbsentSeat} reads it on MAIN,
     * where calling {@code controller()} itself -- Forge's plain {@code HashMap}
     * of controllers -- would read state no MAIN thread owns.
     */
    private volatile boolean inputControlled;

    /**
     * The session's own clock, in games (<b>M6</b>).
     *
     * <p>A {@code CountDownLatch} was the right shape while a process played
     * exactly one game; it cannot be reset, and a match now plays several.  These
     * two counters plus one monitor say everything {@link MtgTable}'s loop needs:
     * {@code gamesStarted} is bumped by {@link #openView}, {@code gamesFinished}
     * by {@link #emitOver}, and every waiter parks on {@code lifecycle}.
     */
    private final Object lifecycle = new Object();
    private int gamesStarted;
    private int gamesFinished;
    /** {@code over.matchOver} of the last game that ended -- which mode a `newGame` needs. */
    private volatile boolean matchOver;

    public WireGuiGame(final String gameId, final Transport transport, final GameLog log) {
        this.baseGameId = gameId;
        this.gameId = gameId;
        this.transport = transport;
        this.log = log;
        // Report 11 section 11.1 / section 3.1: PlayerControllerHuman.isRemoteClient()
        // is `gui instanceof RemoteClientGuiGame`, and it is the switch that
        // decides whether isUiSetToSkipPhase is answered from YieldController or
        // from the GUI.  We answer it from our own map (section 3.3), which is
        // only correct while we are NOT a remote client.  Assert it rather than
        // assume it; Class.isInstance so the check survives a refactor that a
        // bare instanceof would not even compile.
        if (forge.gamemodes.net.server.RemoteClientGuiGame.class.isInstance(this)) {
            throw new IllegalStateException(
                "WireGuiGame must not be a RemoteClientGuiGame: PlayerControllerHuman would then "
                + "read phase stops from YieldController instead of from this class (report 11 section 3.1)");
        }
    }

    /** Injected before {@code startMatch}: {@link #openView} needs the game and the controllers. */
    public void setHostedMatch(final HostedMatch match) {
        this.hosted = match;
    }

    /** Injected before {@code startMatch}: the session header and hello_ok bodies. */
    public void setSession(final Session s) {
        this.session = s;
    }

    /**
     * Injected before {@code startMatch}: how to open game <i>n</i>'s frame log
     * (<b>M6</b>).  Without one, a session that survives {@code over} keeps
     * writing into game 1's file, which would put a second session header in the
     * middle of it.
     */
    public void setLogFactory(final LogFactory f) {
        this.logs = f;
    }

    /** Opens the frame log for one game.  {@code MtgTable} knows where {@code var/} is. */
    public interface LogFactory {
        GameLog open(String gameId) throws java.io.IOException;
    }

    /** What {@link MtgTable} knows and this class does not: decks, seed, jar hashes. */
    public interface Session {
        /** Line 0 of the log ({@code docs/protocol.md} section 8.1). */
        String header(PlayerView viewer, List<PlayerView> players);

        /** The {@code hello_ok} body (section 2.1). */
        String helloOk(PlayerView viewer, List<PlayerView> players);
    }

    /** The reply pool, so the transport can complete and await on the same one. */
    public ReplyPool pool() {
        return pool;
    }

    // ---- amendment M59 (D402, D403): a game between two people ------------

    /**
     * What a seat of a two-person game needs from the table it sits at
     * ({@link TableMatch}).  Null for every other game: one person against the
     * AI, the automated seats, a recording.
     */
    interface Table {
        /** EDT: this seat sent {@code act: claimWin} (D403). */
        void claimWin(WireGuiGame seat);

        /** The other seat of the table, or null. */
        WireGuiGame peer(WireGuiGame seat);

        /**
         * EDT: this seat sent {@code act: concede} (D406) -- remembered so the
         * game's result names the loser even when the concede came before the
         * engine published an outcome (M11's null {@code over}).
         */
        default void conceded(final WireGuiGame seat) { }
    }

    /** Set once, before {@code HostedMatch.startMatch}; null outside a two-person game. */
    private volatile Table table;

    /** Engine-driven input pushes ({@link #engineInput}), for {@link #decisionKey}. */
    private final AtomicLong engineInputs = new AtomicLong();

    /** M59: seat this gui at a two-person table.  Before {@code startMatch}. */
    void setTable(final Table t) {
        this.table = t;
    }

    /**
     * M59 (D403): whether the engine is waiting on this seat -- an ask is
     * parked, or an input is up on its queue.  A lock-free read of two feeds
     * {@link ActGuard} also reads; any thread.
     */
    boolean waitingOnSeat() {
        return ready && !overEmitted && !closed && enginePausedForSeat();
    }

    /**
     * M59 (D403): a number that moves whenever the engine pushes this seat a new
     * prompt or asks it something -- the decision clock restarts when it does.
     * A client's resync re-emits an {@code input} without moving it.
     */
    long decisionKey() {
        return engineInputs.get() + engineAsks.get();
    }

    /** M59: a {@code table} frame (presence and the decision clock); MAIN thread. */
    boolean emitTable(final String body) {
        return ready && emit("table", body);
    }

    /** M59: a notice the table sends this seat (a clock that ran out, a claimed win). */
    void tableNotice(final String level, final String title, final String text) {
        if (ready) {
            notice(level, title, text);
        }
    }

    /**
     * M59 (D403): this seat's decision clock ran out.  On the EDT, the decision
     * gets the answer nobody chose: an outstanding ask is answered {@code null}
     * (protocol section 5.4's default, as a dropped connection used to), and an
     * input gets OK when OK is enabled and Cancel otherwise -- the console's
     * empty line (bridge/CLAUDE.md).  Nothing when neither is enabled: the
     * engine wants a card, and the clock simply runs again.
     */
    void clockExpired() {
        FThreads.invokeInEdtNowOrLater(() -> {
            if (overEmitted || closed || !inputSeen) {
                return;
            }
            final int asks = pool.resolveAll();
            if (asks > 0) {
                System.err.println("TABLE CLOCK: seat " + (viewer == null ? "?" : viewer.getId()) + " -- "
                        + asks + " ask(s) answered with their default (D403)");
                return;
            }
            final IGameController c = controller();
            if (c == null) {
                return;
            }
            final boolean ok;
            final boolean cancel;
            synchronized (inputLock) {
                ok = in.okEnabled;
                cancel = in.cancelEnabled;
            }
            System.err.println("TABLE CLOCK: seat " + (viewer == null ? "?" : viewer.getId()) + " -- "
                    + (ok ? "OK" : cancel ? "Cancel" : "nothing to press") + " (D403)");
            if (ok) {
                pressOk(c, c::selectButtonOk);
            } else if (cancel) {
                c.selectButtonCancel();
            }
        });
    }

    /** M59 (D403): concede for this seat, whose person is away and whose opponent claimed the win.  EDT. */
    void concedeForAbsentSeat() {
        final IGameController c = controller();
        if (c != null && !overEmitted) {
            concede(c);
        }
    }

    /** Blocks until game {@code n} has emitted its {@code over}. */
    public boolean awaitGameEnd(final int n, final long ms) throws InterruptedException {
        return await(ms, () -> gamesFinished >= n);
    }

    /** Blocks until game {@code n} has run {@code openView}, i.e. has begun. */
    public boolean awaitGameStart(final int n, final long ms) throws InterruptedException {
        return await(ms, () -> gamesStarted >= n);
    }

    /** How many games this session has started / finished. */
    public int gamesStarted() {
        synchronized (lifecycle) {
            return gamesStarted;
        }
    }

    public int gamesFinished() {
        synchronized (lifecycle) {
            return gamesFinished;
        }
    }

    /** {@code over.matchOver} of the game that ended last. */
    public boolean matchOver() {
        return matchOver;
    }

    /** The id of the game being played now (protocol amendment M38). */
    public String gameId() {
        return gameId;
    }

    private boolean await(final long ms, final java.util.function.BooleanSupplier done)
            throws InterruptedException {
        final long deadline = System.nanoTime() + ms * 1_000_000L;
        synchronized (lifecycle) {
            while (!done.getAsBoolean()) {
                final long left = (deadline - System.nanoTime()) / 1_000_000L;
                if (left <= 0) {
                    return false;
                }
                lifecycle.wait(left);
            }
            return true;
        }
    }

    // ---- summary accessors -----------------------------------------------

    public Collection<String> unimplemented() {
        return unimpl;
    }

    public Collection<String> membersFired() {
        return membersFired;
    }

    public Collection<String> askKindsSeen() {
        return askKinds;
    }

    public int stateFrames() {
        return stateFrames.get();
    }

    public int deferredEvents() {
        return deferredEvents.get();
    }

    /**
     * How many {@code setCard} / {@code setPanelSelection} pushes carried a card
     * <b>on the game thread</b> -- the only ones that can serialise
     * {@code input.focusCard}, and the only ones that need to (report 07 A8: the
     * game-thread pushes are exactly the surveil / {@code willPutCardOnTop} ones
     * whose card is not in the snapshot).
     *
     * @return {@code {game thread, other}}.  Measured over the first 17 human-seat
     *         recordings: {@code {0, 2076}} -- the feature is legal, specified
     *         and has never once been exercised by the engine for these decks,
     *         which is a fact the summary should print rather than leave implicit.
     */
    public int peekErrors() {
        return peekErrors.get();
    }

    /** M67 (D424): assign_damage answers the rule refused. */
    public int damageRefusals() {
        return damageRefusals.get();
    }

    /** M68 (D426): answers to the other ten kinds the rule refused. */
    public int answerRefusals() {
        return answerRefusals.get();
    }

    /** M69 (D427): clicks on a lone ability that raised a menu instead of activating it. */
    public int loneMenus() {
        return loneMenus.get();
    }

    public int endStepYieldsEnded() {
        return endStepYieldsEnded.get();
    }

    public int[] focusPushes() {
        return new int[] {focusOnGameThread.get(), focusOffGameThread.get()};
    }

    /** How many notice strings the concealed-id sweep blanked (protocol section 6). */
    public int noticeStringsSwept() {
        return noticeStringsSwept.get();
    }

    public int errors() {
        return errors.get();
    }

    /** Frames dropped because they lost the race to {@code over}; see {@link #lateFramesDropped}. */
    public int lateFramesDropped() {
        return lateFramesDropped.get();
    }

    /**
     * The M6 acts this seat used, for the run summary: {@code {newGame, setYield,
     * yieldTo, setPhaseStop, undo}}.  A typed act with no count anywhere is an
     * act nothing proves end to end (CLAUDE.md, M5 convention 6).
     */
    public int[] comfortActs() {
        return new int[] {newGamesRequested.get(), yieldsSet.get(), yieldsTo.get(),
                          phaseStopsSet.get(), undosApplied.get()};
    }

    /**
     * D136: the acts refused with {@code notice {title:"Not now"}} because the
     * engine was not quiet on this seat, {@code {undo, useMana}}.  Not an error --
     * the refusal IS the fix -- but counted, because a guard nobody can see the
     * cost of is a guard nobody checks.
     */
    public int[] actsNotNow() {
        return new int[] {undosNotNow.get(), useManaNotNow.get()};
    }

    /** D136: concedes applied whole at once, and deferred until the engine was quiet or ended the game. */
    public int[] concedes() {
        return new int[] {concedesNow.get(), concedesDeferred.get()};
    }

    /** {@link #TEST_UNGUARDED_ACTS}: writes applied that the guard would have refused, or -1 when it is off. */
    public int unguardedWrites() {
        return TEST_UNGUARDED_ACTS ? unguardedWrites.get() : -1;
    }

    /**
     * {@link #HOLD_UNDO_WINDOW_MS}'s record, or null when the hook is off:
     * {@code {holds, holds across which the undo stack changed, acts refused
     * during a hold, acts applied during a hold}}.
     */
    public int[] undoWindowHook() {
        if (HOLD_UNDO_WINDOW_MS <= 0L) {
            return null;
        }
        return new int[] {undoWindowHolds.get(), undoWindowMutated.get(), undoWindowRefused.get(),
                          undoWindowApplied.get()};
    }

    /**
     * How many M6 refresh hops declined to walk the view graph because the
     * engine was running rather than parked (decision <b>D39</b>).  Not an
     * error: the act was applied and the next engine-driven flush carries its
     * effect.  A number here is the trade being visible instead of silent.
     */
    public int refreshesSkipped() {
        return refreshesSkipped.get();
    }

    public PlayerView seat() {
        return viewer;
    }

    // ==================================================================
    // Frame emission.  Every frame, both directions, also lands in the log.
    // ==================================================================

    /**
     * Push an s2c frame and append it to {@code var/games/<id>/frames.jsonl}.
     *
     * @return whether the frame was numbered and handed to the transport; false
     *         when it was dropped (closed, after {@code over}, or a failure), so
     *         a caller that records "this frame went out" records only the truth
     */
    private boolean emit(final String type, final String body) {
        if (closed) {
            return false;
        }
        if (overEmitted && !"over".equals(type)) {
            // Protocol sections 7 and 8.4: `over` is the TERMINAL frame of a
            // session.  Forge goes on pushing after it -- a concede's wind-down
            // calls afterGameEnd, which calls updateButtons and showPromptMessage,
            // and measured over a WebSocket that put an empty `input` on the wire
            // and on disk AFTER `over` (seq 10 after seq 9).  Nothing downstream
            // wants it: the client has torn the board down and the gate asserts
            // `tail -1` is `over`.  Dropped here rather than raced against
            // close(), so the invariant is structural and not lucky.
            return false;
        }
        try {
            // Line 0 of the log is the session header and it is written in
            // openView, where the seat first exists.  A frame produced before
            // that -- a notice from an act typed ahead of the game, or the
            // `over` of a concede during the pre-game prompts -- is still a
            // frame: GameLog numbers it and holds it until the header arrives
            // (GameLog.header).  It used to go on the wire with `seq: 0`, which
            // protocol section 1 forbids ("monotonic, per direction, starting at
            // 1"; a gap means a dropped frame) and which a client would read as
            // 0 followed by 1.
            // The monitor is held across the push, not just across the
            // numbering.  `emit` is reached from four threads, and with the two
            // steps apart two of them can take seq 5 and seq 6 and then push in
            // the order 6, 5 -- which is invisible in the frame log (GameLog
            // writes in seq order) and visible on a socket, where it is a client
            // applying an older snapshot over a newer one.  GameLog.s2c is
            // synchronized on the same object, so this is one reentrant
            // acquisition; every `push` implementation is non-blocking by
            // Transport's own contract, which is what makes it safe to hold.
            // Read the volatile field ONCE: M6 swaps it between games, and
            // synchronizing on one object while writing to another is a lock
            // that protects nothing.
            final GameLog l = log;
            synchronized (l) {
                // THE CHECK AGAIN, under the monitor that numbers the frame.
                // The one above is a fast path and nothing more: a thread that
                // read `overEmitted` false there could be descheduled, the
                // concede's `emitOver` could set the flag, take this monitor and
                // push `over`, and the first thread would then resume, take the
                // monitor and number its `input` one past `over`.  Measured, not
                // imagined: three gate runs at a load average of 20-60 failed
                // 10a / 10b / 10g on "the last frame of the ws session is not
                // `over`", an empty `input` one seq after it.
                //
                // The invariant is: ONCE `overEmitted` IS SET, ONLY `over` IS
                // EMITTED.  It is not "a frame that got here first is numbered
                // ahead of `over`": `emitOver` sets the flag and may then sleep
                // up to a second waiting for the outcome capture before it
                // numbers `over`, so a frame that takes this monitor inside that
                // window -- before `over` has a seq at all -- sees the flag and
                // is dropped too.  Only a frame numbered before the flag was set
                // precedes `over`.  So `over` is the last frame `emit` numbers
                // and the last it pushes, structurally (an ask is pushed outside
                // this method -- see the note in ask()).
                if (overEmitted && !"over".equals(type)) {
                    lateFramesDropped.incrementAndGet();
                    System.err.println("EMIT AFTER OVER dropped: " + type + " lost the race to "
                            + "`over` (protocol section 8.4)");
                    return false;
                }
                final int seq = l.s2c(type, body);
                transport.push(envelope(seq, type, body));
                return true;
            }
        } catch (final RuntimeException e) {
            errors.incrementAndGet();
            System.err.println("EMIT FAILED " + type + ": " + e);
            return false;
        }
    }

    /**
     * Append a c2s frame ({@code act} / {@code answer}).  Never pushed anywhere.
     *
     * <p>No {@code ready} guard: like an s2c frame, one produced before the
     * session header is numbered and held by {@link GameLog}, so an act typed
     * ahead of the game is in the log that records what the player did.
     */
    private void logC2s(final String type, final String body) {
        if (closed) {
            return;
        }
        if (overEmitted) {
            // The same rule from the other direction: section 8.4's terminal
            // frame is terminal for the FILE, and a click that arrives after the
            // game ended has nothing to act on.  It is still dispatched (the
            // caller does that); it is only not written after the end.
            System.err.println("C2S AFTER OVER not logged: " + type);
            return;
        }
        try {
            // The same race as `emit`'s, and the same answer: a click read
            // `overEmitted` false above, `over` went out, and the click would
            // then be written after it -- the file's terminal frame is no longer
            // `over`.  Re-checked under the log's own monitor (GameLog.c2s is
            // synchronized on it too, so this is one reentrant acquisition), and
            // read the volatile field ONCE for the reason `emit` gives.
            final GameLog l = log;
            synchronized (l) {
                if (overEmitted) {
                    lateFramesDropped.incrementAndGet();
                    System.err.println("C2S AFTER OVER not logged: " + type + " lost the race to "
                            + "`over`");
                    return;
                }
                l.c2s(type, body);
            }
        } catch (final RuntimeException e) {
            errors.incrementAndGet();
            System.err.println("LOG FAILED " + type + ": " + e);
        }
    }

    /** {@code docs/protocol.md} section 1.  The log adds {@code dir}; the wire does not carry it. */
    private static String envelope(final int seq, final String type, final String body) {
        final StringBuilder sb = new StringBuilder(body.length() + 80);
        sb.append("{\"v\":").append(GameLog.PROTOCOL_VERSION)
          .append(",\"seq\":").append(seq)
          .append(",\"t\":").append(System.currentTimeMillis())
          .append(",\"type\":");
        Json.quote(sb, type);
        sb.append(",\"body\":").append(body).append('}');
        return sb.toString();
    }

    /**
     * {@code docs/protocol.md} section 6.  Never blocks; a notice is a toast, not
     * a question.
     *
     * <p><b>Both strings are swept</b> ({@link Snap#sweepText}) against the ids
     * the last frame concealed, because the engine builds them and one of them
     * is routinely a card: {@code PlayerControllerHuman.notifyOfValue} calls
     * {@code message(value, CardView.get(sa.getHostCard()).toString())}, and
     * {@code CardView.toString()} is {@code name (id)}.  Measured before the
     * sweep existed, in five independent recordings:
     * {@code {"level":"info","title":"Thriving Isle (49)","text":"Forge AI picked
     * White"}} emitted one frame before card 49 was legitimately revealed, while
     * the client's model still held 49 as a hidden stub in the opponent's hand.
     * That is structurally the {@code cast.text} leak protocol section 3.6
     * rule 1 exists to close, in the one channel that had no gate at all.
     */
    private void notice(final String level, final String title, final String text) {
        final Set<Integer> concealed = concealedNow;
        final String rawTitle = title == null ? "" : title;
        final String rawText = text == null ? "" : text;
        final String safeTitle = Snap.sweepText(rawTitle, concealed);
        final String safeText = Snap.sweepText(rawText, concealed);
        if (!safeTitle.equals(rawTitle) || !safeText.equals(rawText)) {
            noticeStringsSwept.incrementAndGet();
            System.err.println("NOTICE SWEPT " + level + ": an engine string named a card this "
                    + "frame conceals; blanked (protocol section 6)");
        }
        final JsonOut o = new JsonOut().obj();
        o.n("level", level).n("title", safeTitle).n("text", safeText);
        emit("notice", o.end().done());
    }

    /**
     * Report 07 section 6.4.  One line per member, plus a {@code notice} so the
     * degradation is visible in the client and not only in {@code var/*.log}.
     * {@code grep UNIMPL} is the M5 exit criterion.
     */
    private void unimpl(final String member) {
        if (unimpl.add(member)) {
            System.err.println("UNIMPL " + member);
            notice("error", "Unimplemented", member);
        }
    }

    /** Record that a member (of the 27, or an overridden default) actually fired, for the evidence table. */
    private void fired(final String member) {
        membersFired.add(member);
    }

    // ==================================================================
    // 1. openView -- the wiring hook (report 07 section 4.1)
    // ==================================================================

    /**
     * Runs on the thread that called {@code HostedMatch.startMatch} -- <b>not</b>
     * the game thread and <b>not</b> the EDT ({@code HostedMatch.java:260-262}
     * calls it before handing the match to {@code game.getAction().invoke}).  So
     * this method registers observers and emits the handshake, and it must not
     * call {@link Snap#state}.
     */
    @Override
    public void openView(final TrackableCollection<PlayerView> myPlayers) {
        fired("openView");
        if (myPlayers == null || myPlayers.isEmpty()) {
            throw new IllegalStateException("openView with no local players -- this client is a seat, "
                    + "not a spectator, and every redaction decision needs one");
        }
        final int n;
        synchronized (lifecycle) {
            n = ++gamesStarted;
        }
        if (n > 1) {
            // M6, protocol amendment M38.  HostedMatch.endCurrentGame() nulled
            // the Game, cleared the human controllers and replaced every
            // PlayerView, so everything we cached is stale -- and openView is
            // the hook Forge gives us for exactly this moment (report 11
            // section 8.3).  It runs BEFORE the handshake below, so the first
            // frame of the new game is a `hello_ok` written into a new file.
            resetForGame(n);
        }
        viewer = myPlayers.iterator().next();
        gameView = getGameView();
        if (gameView == null && hosted != null) {
            gameView = hosted.getGameView();
        }

        // Line 0 of the log, then the handshake.  Both need the seat, which is
        // why they live here and not in MtgTable.
        final List<PlayerView> players = new ArrayList<>();
        if (gameView != null && gameView.getPlayers() != null) {
            // PlayerView identity only -- no field is read off these here.
            for (final PlayerView pv : gameView.getPlayers()) {
                players.add(pv);
            }
        }
        if (session != null) {
            log.header(session.header(viewer, players));
        }
        ready = true;                          // the log has its header; frames may flow
        if (session != null) {
            emit("hello_ok", session.helloOk(viewer, players));
        }

        seedPhaseStops(players);
        synchronized (lifecycle) {
            lifecycle.notifyAll();             // "game n has begun" -- MtgTable's loop waits on it
        }

        // 1. Our forwarder on the game's event bus.  Guava's EventBus dispatches
        //    synchronously on the posting thread, i.e. the game thread, so
        //    handleGameEvents lands where Snap may walk the graph.  Forge does
        //    this only for a RemoteClientGuiGame (HostedMatch.java:227-233);
        //    a plain AbstractGuiGame gets FControlGameEventHandler, which hops to
        //    the EDT where a walk would corrupt the Tracker silently.
        forwarder = new GameEventForwarder(this);
        if (hosted != null && hosted.getGame() != null) {
            hosted.getGame().subscribeToEvents(forwarder);

            // 2. Flush-before-block: observe every human InputQueue, so the
            //    pending batch ships in the instant before the game thread parks
            //    for input -- exactly when the client needs the board.
            for (final PlayerControllerHuman hc : hosted.getHumanControllers()) {
                hc.getInputQueue().addObserver(forwarder);
            }

            // 3. The outcome, captured where it is legal to read it.
            hosted.getGame().subscribeToEvents(new OutcomeWatcher());

            // 3b. M64 (D421): the end of a yield to "an opponent acts or the
            //     end step", on the game thread at the event itself -- before
            //     the seat is next offered priority.
            hosted.getGame().subscribeToEvents(new EndStepWatcher());

            // 4. D114: "Forge has finished game n", from game n's own bus.
            //    Subscribed LAST, so FControlGameEventHandler (subscribed by
            //    HostedMatch.startGame before openView) has queued its EDT
            //    wind-down and our forwarder has taken the event before this
            //    sees it.  Keyed by n, so it can never release game n+1.
            hosted.getGame().subscribeToEvents(new FinishWatcher(n));
        }
        pool.startWatchdog();
    }

    /**
     * Report 11 section 3.3.  A per-(turn player, phase) skip set, seeded from
     * {@code FPref.PHASES_HUMAN} / {@code PHASES_AI} once per game, mutated by
     * {@code act: setPhaseStop}, and discarded at the end.  That is not a
     * departure from Forge: {@code CMatchUI.actuateMatchPreferences} seeds its
     * phase-strip labels the same way and only writes them back at teardown.
     *
     * <p>Note the inversion: a pref that is {@code true} means <b>stop here</b>,
     * so the phases we store are the ones whose pref is false.
     */
    private void seedPhaseStops(final List<PlayerView> players) {
        final ForgePreferences prefs = FModel.getPreferences();
        final PhaseType[] phases = PhaseType.values();
        final List<Integer> ids = new ArrayList<>();
        for (final PlayerView pv : players) {
            // Which array applies is chosen by WHOSE TURN it is, not by who is
            // setting the stop: "stop at MAIN1 on my turn" and "stop at MAIN1 on
            // the AI's turn" are separate switches.
            final boolean mine = viewer != null && pv.getId() == viewer.getId();
            final FPref[] keys = mine ? FPref.PHASES_HUMAN : FPref.PHASES_AI;
            final EnumSet<PhaseType> skip = EnumSet.noneOf(PhaseType.class);
            for (int p = 1; p < phases.length && p - 1 < keys.length; p++) {
                if (!prefs.getPrefBoolean(keys[p - 1])) {
                    skip.add(phases[p]);
                }
            }
            // Keyed by player ID, never by PlayerView: a new game replaces every
            // PlayerView and a map keyed by the object would go silently stale.
            skips.put(Integer.valueOf(pv.getId()), skip);
            ids.add(Integer.valueOf(pv.getId()));
        }
        seatIds = List.copyOf(ids);
    }

    /**
     * <b>M6.</b>  Everything a new game invalidates, in one place.
     *
     * <p>Runs on the EDT, from {@link #openView}, between
     * {@code HostedMatch.endCurrentGame()} and the first frame of game
     * <i>n</i>.  The reset list is report 11 section 8.3's, and every line of it
     * is a stale cache that would otherwise resolve an {@code act} against a
     * dead object:
     *
     * <ul>
     *   <li>the card / player / ability indexes and the concealed-id set -- every
     *       view object in them belongs to a finished game;</li>
     *   <li>the yield-handle table -- its keys embed card ids from that game;</li>
     *   <li>the phase-stop map -- reseeded from the preferences by
     *       {@link #seedPhaseStops}, so a per-game toggle really is per game
     *       -- report 11 section 13's open question 6, now decision <b>D38</b>
     *       (Forge's desktop seeds once per MATCH; the rejected alternative and
     *       the comfort cost are written down there);</li>
     *   <li>the ask bookkeeping and the {@link ReplyPool}, reopened so the next
     *       ask can park;</li>
     *   <li>the over latch and the {@code input} struct;</li>
     *   <li>and the frame log, which becomes a <b>new file</b> under a new
     *       {@code gameId}.</li>
     * </ul>
     *
     * <p>What is deliberately <b>not</b> reset: {@link #askSeq}, so an askId is
     * unique for the life of the socket and a late answer from the previous game
     * cannot complete this game's ask by collision; the transport; and
     * {@code FModel}.  The whole point of the feature is not paying
     * {@code FModel.initialize} again.
     */
    private void resetForGame(final int n) {
        final GameLog old = log;
        gameId = baseGameId + "-g" + n;
        if (logs != null) {
            try {
                log = logs.open(gameId);
            } catch (final java.io.IOException e) {
                // Keep playing into the old file rather than killing the match:
                // a game that cannot be recorded is still a game, and the
                // summary prints the failure.
                errors.incrementAndGet();
                System.err.println("LOG OPEN FAILED for " + gameId + ": " + e);
            }
        }
        if (log != old) {
            try {
                old.close();
            } catch (final java.io.IOException e) {
                System.err.println("LOG CLOSE FAILED for the previous game: " + e);
            }
        }
        cardIndex = Map.of();
        labelIndex = Map.of();
        zoneIndex = Map.of();
        playerIndex = Map.of();
        concealedNow = Set.of();
        abilityIndex.clear();
        pendingOpts.clear();
        asyncAsks.clear();
        asyncMenus.clear();
        keyToHandle.clear();
        confirmFirstIds = Set.of();            // M69: a new game has no permanents yet
        handleToKey.clear();
        handleSeq.set(0);
        skips.clear();
        endStepYield = null;                   // M64: a yield belongs to the game it was set in
        endStepStop = null;
        synchronized (deferred) {
            deferred.clear();
        }
        synchronized (inputLock) {
            in.reset();
        }
        overBody = null;
        gameOverStateEmitted = false;
        captureInFlight = false;
        inputSeen = false;
        inputControlled = false;
        forwarder = null;
        engineFinished = false;                // D114: game n has only just begun
        queuedNewGame = null;
        passPress = null;                      // D136: its input belonged to the finished game
        pendingConcede = false;                // D136: a concede belongs to the game it was sent in
        undoWindowHeldThisGame = false;        // D136's test hook holds once per game
        pool.reopen();
        // LAST: `emit` drops every non-`over` frame while this is set, and the
        // handshake below is the first frame of the new game.
        overEmitted = false;
        System.err.println("NEW GAME " + n + " " + gameId + ": caches, phase stops, reply pool and "
                + "frame log rebuilt from openView (protocol amendment M38)");
    }

    // ==================================================================
    // 2. handleGameEvents -- THE snapshot hook (report 07 section 4.2)
    // ==================================================================

    private final MidMove midMove = new MidMove();   // D352, read by handleGameEvents only
    /**
     * Called by our {@link GameEventForwarder} once per flush.  <b>It can fire
     * off the game thread</b>: the forwarder is an {@code InputQueue} observer,
     * and {@code InputQueue.updateObservers()} is reached from {@code removeInput}
     * / {@code clearInputs} via {@code InputSyncronizedBase.stop()}, on whatever
     * thread delivered the click.  Walking a {@code CardView} there corrupts the
     * {@code Tracker} <em>silently</em>, so the batch is buffered and the next
     * game-thread flush ships it (counted; non-zero is expected).  D352: a flush
     * cut while a "may look" source has left but Forge has not re-run its statics
     * ({@link MidMove}) is buffered too, uncounted: it would show a hidden card.
     * D399: so is a flush cut inside a view-tracker freeze (a static re-check),
     * which would drop a revealed card the seat may see.  An ask still builds
     * its frame at once ({@code ask} calls {@link #flushState} itself).
     */
    @Override
    public void handleGameEvents(final List<GameEvent> batch) {
        fired("handleGameEvents");
        if (!ThreadUtil.isGameThread() || midMove.hold(hosted == null ? null : hosted.getGame())) {
            synchronized (deferred) {
                if (batch != null) {
                    deferred.addAll(batch);
                    deferredEvents.addAndGet(ThreadUtil.isGameThread() ? 0 : batch.size());
                }
            }
            return;
        }
        flushState(batch);
    }

    /** Build and emit one {@code state}, prepending anything deferred.  Game thread only. */
    private void flushState(final List<GameEvent> batch) {
        if (viewer == null || gameView == null || closed) {
            return;
        }
        Snap.assertGameThread("WireGuiGame.flushState");
        engineThreads.add(Thread.currentThread());   // D136: a game thread that walks is one the guard watches
        final List<GameEvent> all;
        synchronized (deferred) {
            if (deferred.isEmpty()) {
                all = batch == null ? List.of() : batch;
            } else {
                all = new ArrayList<>(deferred);
                if (batch != null) {
                    all.addAll(batch);
                }
                deferred.clear();
            }
        }
        try {
            // The outcome must be captured HERE, on the game thread: finishGame()
            // arrives on the EDT where GameView may not be walked (report 07
            // section 4.3).
            boolean captured = false;
            if (overBody == null && (containsOutcome(all) || gameView.isGameOver())) {
                overBody = Snap.over(gameView);
                captured = true;
            }
            final String body = Snap.state(gameId, gameView, viewer, all, comfort);
            // The id -> view maps an `act` resolves against, and the ids this
            // frame conceals.  All three are built on the game thread and read
            // from the EDT and the io thread: the click path and the notice path
            // never walk the graph.
            final Map<Integer, CardView> cix = Snap.cardIndex(gameView);
            cardIndex = cix;
            labelIndex = Snap.labelIndex(cix, viewer);
            zoneIndex = Snap.zoneIndex(gameView);
            final Map<Integer, PlayerView> pix = new HashMap<>();
            for (final PlayerView pv : Snap.playerList(gameView)) {
                pix.put(Integer.valueOf(pv.getId()), pv);
            }
            playerIndex = pix;
            concealedNow = Snap.concealedIds(gameView, viewer);
            // D136's reproduction: armed BEFORE the frame goes out, so an act the
            // client sends the instant it reads this state finds the hold on.
            final boolean holdUndoWindow = armUndoWindowHoldForTest();
            final boolean pushed = emit("state", body);
            if (pushed) {
                stateFrames.incrementAndGet();
            }
            if (pushed && gameView.isGameOver()) {
                // Snap.state writes `gameOver` iff GameView.isGameOver(), so
                // this is the same predicate the frame was built from, read on
                // the same thread one line later.  Only when the frame really
                // went out: `emit` drops a `state` that arrives once
                // `overEmitted` is set (another thread's emitOver can be waiting
                // for this very capture), and marking a dropped frame as sent
                // would silence emitOver's "OVER WITHOUT A gameOver STATE" on
                // exactly the run where it is true.
                gameOverStateEmitted = true;
            }
            if (captured) {
                // The RESULT is the trigger, not finishGame(): see emitOver.
                // After the state that carries `gameOver`, so the terminal frame
                // is still `over` (protocol sections 7 and 8.4).
                emitOver();
            }
            if (holdUndoWindow) {
                spinUndoWindowHoldForTest();   // D136's reproduction; never reached unless the env var is set
            }
        } catch (final RuntimeException e) {
            // Guava's EventBus swallows subscriber exceptions into java.util.logging,
            // so a broken snapshot would silently produce an empty stream.
            errors.incrementAndGet();
            System.err.println("SNAPSHOT FAILED: " + e);
            e.printStackTrace();
        }
    }

    /**
     * Captures the game's result the moment Forge publishes it.
     *
     * <p>{@code finishGame()} arrives on the EDT, where {@code GameView} may not
     * be walked (R1), so the {@code over} body cannot be built there.  Waiting
     * for the forwarder's next flush does not work either: it batches at 50
     * events / 500 ms and {@code finishGame} routinely wins that race -- measured,
     * every {@code over} frame came out as the "no win condition yet" fallback.
     *
     * <p>Guava's {@code EventBus} dispatches synchronously on the posting
     * thread, which for a game event is the game thread, so this is the earliest
     * legal moment and also the correct one.
     */
    private final class OutcomeWatcher {
        @Subscribe
        public void receive(final GameEvent ev) {
            if (ev instanceof GameEventGameOutcome) {
                captureOutcome();
                holdGameEndForTest();
            }
        }
    }

    /**
     * <b>D114.</b>  Game {@code n}'s {@code GameEventGameFinished}, seen on game
     * {@code n}'s own event bus and therefore on game {@code n}'s own thread,
     * after every earlier subscriber.  It walks nothing: it only queues
     * {@link #engineFinished} on the EDT, BEHIND the {@code showPromptMessage} /
     * {@code updateButtons} / {@code finishGame()} that
     * {@code FControlGameEventHandler} queued there a moment ago (our EDT is one
     * FIFO thread), so the queued {@code act: newGame} runs after the last thing
     * Forge does to this object for game {@code n}.  Nothing posts to game
     * {@code n}'s bus after this event ({@code Match.startGame} returns), so our
     * old forwarder never flushes again either.
     */
    private final class FinishWatcher {
        private final int game;

        FinishWatcher(final int game) {
            this.game = game;
        }

        @Subscribe
        public void receive(final GameEvent ev) {
            if (ev instanceof GameEventGameFinished) {
                FThreads.invokeInEdtLater(() -> engineFinished(game));
            }
        }
    }

    /** EDT.  Game {@code game} is finished on Forge's side: a queued {@code newGame} may now run. */
    private void engineFinished(final int game) {
        final int current;
        synchronized (lifecycle) {
            current = gamesStarted;
        }
        if (game != current) {
            // Cannot happen while newGame waits for this -- game n+1 does not
            // start until game n's finish has run -- but the pre-start concede
            // (M11) lets a restart skip the wait, so say so rather than release
            // the wrong game.
            System.err.println("GAME FINISHED for game " + game + " while game " + current
                    + " is being played: ignored (D114)");
            return;
        }
        engineFinished = true;
        final Runnable queued = queuedNewGame;
        queuedNewGame = null;
        if (queued != null) {
            System.err.println("NEW GAME RELEASED: Forge has finished " + gameId
                    + ", so the queued `newGame` runs now (D114, protocol amendment M45)");
            queued.run();
        }
    }

    private static long holdGameEndMs() {
        return envMs("MTGTABLE_HOLD_GAME_END_MS");
    }

    /** A non-negative millisecond count from the environment; unset, empty or garbage is 0. */
    private static long envMs(final String name) {
        final String v = System.getenv(name);
        if (v == null || v.isEmpty()) {
            return 0L;
        }
        try {
            return Math.max(0L, Long.parseLong(v.trim()));
        } catch (final NumberFormatException e) {
            System.err.println(name + "=" + v + " is not a number; ignored");
            return 0L;
        }
    }

    private static boolean unguardedActs() {
        final boolean on = "1".equals(System.getenv("MTGTABLE_TEST_UNGUARDED_ACTS"));
        if (on) {
            System.err.println("TEST HOOK: MTGTABLE_TEST_UNGUARDED_ACTS=1 -- undo and useMana are applied "
                    + "WITHOUT D136's guard, as before it.  A negative control; never play with this set.");
        }
        return on;
    }

    /** {@link #HOLD_UNDO_WINDOW_MS}: the undo depth when the hold was armed. */
    private int undoWindowDepth;

    /**
     * {@link #HOLD_UNDO_WINDOW_MS}, first half: on a game thread, just before a
     * {@code state} goes out, and only in a test.  Arms the hold -- the
     * {@link #undoWindowHolder} mark goes up BEFORE the frame, so an act the
     * client sends the instant it reads the frame is seen to arrive during the
     * hold -- when this is the undo window.  Every read here is a game-thread
     * read of the same kind {@link #undoStateJson} makes for the snapshot.
     */
    private boolean armUndoWindowHoldForTest() {
        if (HOLD_UNDO_WINDOW_MS <= 0L || undoWindowRaced || undoWindowHeldThisGame || overEmitted || closed) {
            return false;
        }
        final PlayerControllerHuman h = humanController();
        if (h == null) {
            return false;
        }
        final InputQueue q = h.getInputQueue();
        if (q == null || q.getInput() != null || !manaUndoAvailable(h)) {
            return false;                      // parked (or about to be), or nothing to undo: not the window
        }
        final int depth = undoDepth();
        if (depth <= 0) {
            return false;
        }
        undoWindowHeldThisGame = true;
        undoWindowHolds.incrementAndGet();
        undoWindowDepth = depth;
        undoWindowHolder = Thread.currentThread();
        System.err.println("TEST HOOK: holding " + Thread.currentThread().getName() + " " + HOLD_UNDO_WINDOW_MS
                + " ms in the undo window (MTGTABLE_HOLD_UNDO_WINDOW_MS): the state going out offers undo "
                + "{can:true, depth:" + depth + "} and no input is up -- the engine is between the mana payment "
                + "and the stack");
        return true;
    }

    /** {@link #HOLD_UNDO_WINDOW_MS}, second half: after the frame went out, spin, then say what changed. */
    private void spinUndoWindowHoldForTest() {
        final String me = Thread.currentThread().getName();
        final int before = undoWindowDepth;
        try {
            final long end = System.nanoTime() + HOLD_UNDO_WINDOW_MS * 1_000_000L;
            while (System.nanoTime() < end && !closed) {
                Thread.onSpinWait();           // RUNNABLE, as a thread inside the engine is
            }
        } finally {
            undoWindowHolder = null;
        }
        final int after = undoDepth();
        if (after != before) {
            undoWindowMutated.incrementAndGet();
            System.err.println("TEST HOOK: UNDO STACK MUTATED UNDER A RUNNING ENGINE THREAD: depth " + before
                    + " -> " + after + " while " + me + " was held inside the engine (the D136 race)");
        } else {
            System.err.println("TEST HOOK: undo window released; the undo stack is untouched (depth " + before
                    + ")");
        }
    }

    /** The rules engine's undo stack depth, or 0 with no game.  Game thread (a read the snapshot also makes). */
    private int undoDepth() {
        if (hosted == null || hosted.getGame() == null || hosted.getGame().getStack() == null) {
            return 0;
        }
        return hosted.getGame().getStack().getUndoStackSize();
    }

    /** {@link #HOLD_GAME_END_MS}: on the game thread, after {@code over}, and only in a test. */
    private void holdGameEndForTest() {
        if (HOLD_GAME_END_MS <= 0L || !ThreadUtil.isGameThread() || !overEmitted) {
            return;
        }
        System.err.println("TEST HOOK: holding the game thread " + HOLD_GAME_END_MS + " ms after `over` "
                + "(MTGTABLE_HOLD_GAME_END_MS) so an immediate newGame lands before Forge finishes the game");
        try {
            Thread.sleep(HOLD_GAME_END_MS);
        } catch (final InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Read the result, on a thread that is allowed to.
     *
     * <p>The outcome event is <b>not always posted from the game thread</b>: an
     * {@code act: concede} is dispatched on our virtual EDT (report 07 section
     * 2.4), it runs {@code PlayerControllerHuman.concede} ->
     * {@code checkGameOverCondition}, and Guava then delivers the resulting
     * event synchronously on that same EDT.  {@code Snap.over}'s thread assert
     * caught exactly that, which is what the assert is for.  Hop onto Forge's
     * own game pool -- whose threads are named {@code Game-n}, so the walk is
     * legal there -- and let {@link #emitOver} wait a moment for the answer.
     */
    private void captureOutcome() {
        if (overBody != null || gameView == null) {
            return;
        }
        if (!ThreadUtil.isGameThread()) {
            captureInFlight = true;            // emitOver waits for exactly this
            ThreadUtil.invokeInGameThread(this::captureOutcome);  // ALLOW hop: D39 captureOutcome -- only at game end (hard rule 3)
            return;
        }
        try {
            overBody = Snap.over(gameView);
            // Which mode a `newGame` needs: `continue` is the next game of this
            // match, `restart` a fresh one.  Read here, on the game thread, with
            // the body it is part of.
            matchOver = gameView.isMatchOver();
            if (forwarder != null) {
                forwarder.flush();             // ship the final state with gameOver set
            }
            if (!gameOverStateEmitted) {
                // M2 follow-up 1.  `forwarder.flush()` ships whatever the
                // forwarder happens to be holding, and on the concede path it is
                // routinely holding nothing -- so the run ended with `over` and
                // no `gameOver` snapshot in front of it, which is exactly what
                // amendment M4 promises does not happen.  Measured before this
                // line existed: fixtures/games/human-auto-42.jsonl had 1,611
                // lines / 227 `state` frames and the same seed re-recorded gave
                // 1,610 / 226.  We are on the game thread here (the method
                // hopped if it had to), so emitting it is legal exactly here and
                // nowhere else.
                flushState(List.of());
            }
        } catch (final RuntimeException e) {
            System.err.println("OUTCOME CAPTURE FAILED: " + e);
        }
        // THE OUTCOME IS THE TRIGGER.  finishGame()/afterGameEnd() are late
        // triggers and Forge does not reliably call either -- measured: four
        // identical console runs (four buttonOk presses, then a concede), two of
        // which emitted `over` and two of which ended with a final `state`
        // carrying gameOver {winner:1, reason:AllOpponentsLost} and no `over`
        // frame at all, because the engine went on pushing `input` instead of
        // finishing the game.  A session that never terminates is exactly what
        // M3's WebSocket client cannot recover from, so the frame is emitted the
        // moment the result exists.  emitOver is idempotent behind `overEmitted`.
        emitOver();
    }

    private static boolean containsOutcome(final List<GameEvent> events) {
        for (final GameEvent e : events) {
            if (e instanceof GameEventGameOutcome) {
                return true;
            }
        }
        return false;
    }

    // ==================================================================
    // 3. The input path -- prompt, buttons, selectables (protocol section 4)
    // ==================================================================

    /** Ids and scalars only (R1): every field here came from Forge as an argument. */
    private static final class InputState {
        private String prompt = "";
        private Integer focusCardId;
        private String focusCardJson;          // serialised on the game thread, or null
        private String okLabel = "OK";
        private String cancelLabel = "Cancel";
        private boolean okEnabled;
        private boolean cancelEnabled;
        /**
         * {@code updateButtons}' sixth argument (protocol amendment M39).  It
         * names <b>button 1</b>, so it is a boolean on Forge's side and
         * {@code "ok"} or null on ours; Space activates the focused button, and
         * that is the whole reason "space = OK" is not a Forge shortcut.
         */
        private boolean okFocused;
        private final Set<Integer> selectable = new LinkedHashSet<>();
        private int selMin;
        private int selMax;
        private final Set<Integer> highlighted = new LinkedHashSet<>();
        private final Set<Integer> weak = new LinkedHashSet<>();
        private final Map<Integer, Set<String>> openZones = new LinkedHashMap<>();
        /** The part of {@link #openZones} the current selection opened (D553), so an empty one closes it. */
        private final Map<Integer, Set<String>> selectionZones = new LinkedHashMap<>();
        /**
         * Amendments M65 / M66 (D422, D423): what {@link InputPeek} read off the
         * seat's current input at the last engine push -- the players a click
         * would be taken for and what is already chosen; null when the bridge
         * cannot say.  Cached here so a {@code resync} repeats them and never
         * reads Forge from the IO thread.
         */
        private InputPeek.Facts peek = InputPeek.Facts.NONE;

        /** Back to the constructed state, for a new game (M6). */
        private void reset() {
            prompt = "";
            focusCardId = null;
            focusCardJson = null;
            okLabel = "OK";
            cancelLabel = "Cancel";
            okEnabled = false;
            cancelEnabled = false;
            okFocused = false;
            selectable.clear();
            selMin = 0;
            selMax = 0;
            highlighted.clear();
            weak.clear();
            openZones.clear();
            selectionZones.clear();
            peek = InputPeek.Facts.NONE;
        }
    }

    /**
     * Apply an <b>engine-driven</b> input change and re-emit the frame.
     *
     * <p>This is the only thing that arms {@link #inputSeen}, and that is the
     * whole difference between it and {@link #mutateInput}: every caller here is
     * Forge telling this seat something ({@code showPromptMessage},
     * {@code updateButtons}, {@code setSelection}, {@code setCard}, the zone
     * hints), so an act
     * arriving after one of them has a board to act on.  {@code onResync} is
     * <em>not</em> one of those -- it is a client frame (protocol section 2.4),
     * callable by any transport at any time -- and when it went through here it
     * disarmed the guard in {@link #applyAct} that keeps a concede out of
     * {@code Match.prepareAllZones}, where removing a player mid-iteration
     * throws {@code IndexOutOfBoundsException} inside Forge's own setup.
     */
    private void engineInput(final Consumer<InputState> f) {
        final IGameController seat = controller();
        inputControlled = seat != null;        // D448: before inputSeen, which publishes it
        inputSeen = true;
        engineInputs.incrementAndGet();        // M59: the table's decision clock
        // M65 / M66: read the input Forge is showing BEFORE taking the lock --
        // Forge code runs here (sa.canTarget, the combat), and none of it may
        // run under inputLock.  On this push's own thread: see InputPeek.
        final InputPeek.Facts facts = peekInput(seat);
        mutateInput(s -> {
            f.accept(s);
            // A targeting or list input's facts hold only while its selection
            // is in force: its stop() clears it (setSelection with no cards)
            // while the object is still on the queue (InputPeek.Facts).
            s.peek = facts.needsSelectables() && s.selMax == 0 && s.selectable.isEmpty()
                    ? InputPeek.Facts.NONE : facts;
        });
        if (pendingConcede && concedeRetryPosted.compareAndSet(false, true)) {
            // D136: the engine is showing this seat something, so it is parking
            // (or has parked) here: finish the deferred concede on the EDT.
            FThreads.invokeInEdtLater(this::retryConcede);
        }
    }

    /** Apply an input change and re-emit the frame.  Says nothing about who asked. */
    private void mutateInput(final Consumer<InputState> f) {
        if (closed) {
            return;
        }
        final String frame;
        synchronized (inputLock) {
            f.accept(in);
            // D22: the generation moves BEFORE the frame is built, and inside the
            // lock, so a reader that saw generation N is reading a board no later
            // than the one frame N described.
            inputGen.incrementAndGet();
            frame = inputBody(in);
        }
        emit("input", frame);                  // pushed outside the lock
    }

    private static String inputBody(final InputState s) {
        final JsonOut o = new JsonOut().obj();
        o.n("prompt", s.prompt == null ? "" : s.prompt);
        o.nInt("focusCardId", s.focusCardId);
        o.key("focusCard");
        if (s.focusCardJson == null) {
            o.vNull();
        } else {
            o.raw(s.focusCardJson);
        }
        o.key("buttons").obj();
        o.key("ok").obj().n("label", s.okLabel).n("enabled", s.okEnabled).end();
        o.key("cancel").obj().n("label", s.cancelLabel).n("enabled", s.cancelEnabled).end();
        // Protocol amendment M39.  "cancel" is in the declared type and is not
        // reachable from this emitter: Forge's focus1 is a boolean naming button
        // one.  Writing the string rather than the boolean is what lets a later
        // focus2 land without a v bump.
        o.n("focus", s.okFocused ? "ok" : null);
        o.end();
        o.key("selectable").obj();
        o.key("cardIds").arr();
        for (final Integer id : s.selectable) {
            o.v(id.intValue());
        }
        o.end();
        o.n("min", s.selMin).n("max", s.selMax);
        o.n("mode", s.selectable.isEmpty() ? "none" : "cards");
        // Amendment M66 (D423): the players a click would be taken for in this
        // input; null when the bridge cannot say.  Never inside cardIds.
        o.key("playerIds");
        idsOrNull(o, s.peek.playerIds());
        // Amendment M65 (D422): what the seat has already chosen in this input;
        // null when no selection is up or the bridge cannot say.
        o.key("chosen");
        final InputPeek.Chosen ch = s.peek.chosen();
        if (ch == null) {
            o.vNull();
        } else {
            o.obj();
            o.key("cardIds");
            idsOrNull(o, ch.cardIds());
            o.key("playerIds");
            idsOrNull(o, ch.playerIds());
            o.key("blocks").arr();
            for (final InputPeek.Block b : ch.blocks()) {
                o.obj().n("blockerId", b.blockerId()).n("attackerId", b.attackerId()).end();
            }
            o.end();
            o.key("attacks").arr();
            for (final InputPeek.Attack a : ch.attacks()) {
                o.obj().n("attackerId", a.attackerId()).key("defender").obj()
                 .n("kind", a.defenderKind()).n("id", a.defenderId()).end().end();
            }
            o.end();
            o.end();
        }
        o.end();
        o.key("highlighted").arr();
        for (final Integer id : s.highlighted) {
            o.v(id.intValue());
        }
        o.end();
        o.key("weak").arr();
        for (final Integer id : s.weak) {
            o.v(id.intValue());
        }
        o.end();
        o.key("openZones").arr();
        for (final Map.Entry<Integer, Set<String>> e : s.openZones.entrySet()) {
            o.obj().n("playerId", e.getKey().intValue()).key("zones").arr();
            for (final String z : e.getValue()) {
                o.v(z);
            }
            o.end().end();
        }
        o.end();
        return o.end().done();
    }

    private static void idsOrNull(final JsonOut o, final List<Integer> ids) {
        if (ids == null) {
            o.vNull();
            return;
        }
        o.arr();
        for (final Integer id : ids) {
            o.v(id.intValue());
        }
        o.end();
    }

    /**
     * M65 / M66: {@link InputPeek}'s facts for the input on this seat's queue,
     * or {@link InputPeek.Facts#NONE}.  {@code c} is {@link #controller()},
     * resolved once by {@link #engineInput}.  A read that throws is counted and says
     * "cannot say" -- the frame still goes out.
     */
    private InputPeek.Facts peekInput(final IGameController c) {
        if (!(c instanceof PlayerControllerHuman h)) {
            return InputPeek.Facts.NONE;
        }
        try {
            return InputPeek.of(currentInput(c), h.getPlayer());
        } catch (final RuntimeException e) {
            peekErrors.incrementAndGet();
            System.err.println("INPUT PEEK FAILED: " + e + " (chosen / playerIds go out as null; D422, D423)");
            return InputPeek.Facts.NONE;
        }
    }

    @Override
    public void showPromptMessage(final PlayerView owner, final String message, final CardView card) {
        fired("showPromptMessage");
        if (!forThisSeat(owner)) {
            return;
        }
        final Integer id = card == null ? null : Integer.valueOf(card.getId());
        final String json = cardJsonIfOnGameThread(card);
        engineInput(s -> {
            s.prompt = message == null ? "" : message;
            s.focusCardId = id;
            s.focusCardJson = json;
        });
    }

    @Override
    public void updateButtons(final PlayerView owner, final String label1, final String label2,
                              final boolean enable1, final boolean enable2, final boolean focus1) {
        fired("updateButtons");
        if (!forThisSeat(owner)) {
            return;
        }
        // The labels are the ENGINE's: "Undo (2)", "End Turn" and "Auto" are
        // what InputPassPriority and InputPayMana put on these two buttons.  They
        // are rendered verbatim and answered with buttonOk / buttonCancel; there
        // is no autoPay act and no endTurn act (protocol section 2.2, report 11
        // section 0.1).  `focus1` is protocol amendment M39 -- M6 stopped
        // dropping it, because "Space presses OK" is not a Forge behaviour:
        // Space presses the FOCUSED button, and this argument is which one.
        final String cancel = manaUndoCancelLabel(label1, label2);
        engineInput(s -> {
            s.okLabel = label1 == null ? "" : label1;
            s.cancelLabel = cancel == null ? "" : cancel;
            s.okEnabled = enable1;
            s.cancelEnabled = enable2;
            s.okFocused = focus1;
        });
    }

    /**
     * <b>Forge 2.0.16 (D553).</b>  One call now carries what five did on
     * 2.0.14: {@code setSelectables} / {@code clearSelectables} (the cards a
     * prompt accepts, with min and max), {@code setHighlighted} (what is already
     * chosen), and {@code setWeaklySelectable} / {@code clearWeaklySelectable}
     * (the cards worth acting on).  {@code Selection} is a whole replacement, not
     * a delta ({@code AbstractGuiGame.setSelection}), so each field of the wire's
     * {@code input} is replaced rather than accumulated:
     * <ul>
     *   <li>{@code cards()}, {@code min()}, {@code max()} &rarr;
     *       {@code selectable.cardIds / min / max};</li>
     *   <li>{@code chosen()} &rarr; {@code highlighted}, its cards and players
     *       ({@code GameEntityView}s) only -- a chosen stack entry has no id
     *       space on the wire, exactly as on 2.0.14, where it was never
     *       highlighted;</li>
     *   <li>{@code actionable()} &rarr; {@code weak}, a set (a card listed twice,
     *       "Auto would tap it", is one entry, as 2.0.14's weighted list was);</li>
     *   <li>{@code targets()} (the players and stack entries the prompt accepts)
     *       is not written: {@code selectable.playerIds} stays
     *       {@link InputPeek}'s (M66), unchanged.</li>
     * </ul>
     * It also restores the zone hint 2.0.16 took off the seam: the desktop
     * client now opens the zones holding a selection's cards from this call
     * ({@code CMatchUI.setSelection}, via {@code getZonesHolding}), where 2.0.14
     * did it through {@code tempShowZones} / {@code openZones(.., true)} and
     * closed it through {@code hideZones} / {@code restoreOldZones}.  The cards'
     * zones come from {@link #zoneIndex}, built on the game thread with the last
     * snapshot, so this push still reads nothing but {@code getId()}.
     *
     * <p><b>Every input's {@code stop()} calls this</b> before it counts its latch
     * down ({@code InputSyncronizedBase.stop}, javap of the 2.0.16 jar), and it
     * always goes through {@link #engineInput}, so the generation moves on every
     * stop -- the ordering D22's and D39's hop arguments and D136's condition 4
     * stand on (on 2.0.14 it was {@code onStop} &rarr; {@code clearWeaklySelectable}).
     * Never short-circuit it on an unchanged selection.
     */
    @Override
    public void setSelection(final Selection selection) {
        fired("setSelection");
        final Selection sel = selection == null ? Selection.NONE : selection;
        super.setSelection(sel);
        final List<Integer> cards = new ArrayList<>(new LinkedHashSet<>(ids(sel.cards())));
        final List<Integer> chosen = new ArrayList<>();
        for (final TrackableObject t : sel.chosen()) {
            if (t instanceof GameEntityView) {
                chosen.add(Integer.valueOf(t.getId()));
            }
        }
        final List<Integer> actionable = ids(sel.actionable());
        final int min = sel.min();
        final int max = sel.max();
        final Map<Integer, Snap.ZoneOf> zones = zoneIndex;
        engineInput(s -> {
            final boolean cardsChanged = !new ArrayList<>(s.selectable).equals(cards);
            s.selectable.clear();
            s.selectable.addAll(cards);
            s.selMin = min;
            s.selMax = max;
            s.highlighted.clear();
            s.highlighted.addAll(chosen);
            s.weak.clear();
            s.weak.addAll(actionable);
            if (cardsChanged) {
                selectionZoneHints(s, cards, max, zones);
            }
        });
    }

    /**
     * The zone half of {@link #setSelection}, CMatchUI's rule: when the
     * selection's cards change, an empty selection closes the zones the last
     * one opened, and a selection that can pick ({@code max > 0}) opens the
     * zones holding its cards -- every zone but the battlefield and the stack,
     * which are the table.  A card the last snapshot did not place opens
     * nothing.  Ids, player ids and zone names only.
     */
    private static void selectionZoneHints(final InputState s, final List<Integer> cards, final int max,
                                           final Map<Integer, Snap.ZoneOf> zones) {
        if (cards.isEmpty()) {
            for (final Map.Entry<Integer, Set<String>> e : s.selectionZones.entrySet()) {
                final Set<String> have = s.openZones.get(e.getKey());
                if (have != null) {
                    have.removeAll(e.getValue());
                    if (have.isEmpty()) {
                        s.openZones.remove(e.getKey());
                    }
                }
            }
            s.selectionZones.clear();
            return;
        }
        if (max <= 0) {
            return;
        }
        for (final Integer id : cards) {
            final Snap.ZoneOf z = zones.get(id);
            if (z == null) {
                continue;
            }
            final Integer pid = Integer.valueOf(z.playerId());
            s.openZones.computeIfAbsent(pid, k -> new LinkedHashSet<>()).add(z.zone());
            s.selectionZones.computeIfAbsent(pid, k -> new LinkedHashSet<>()).add(z.zone());
        }
    }

    @Override
    public void setCard(final CardView card) {
        fired("setCard");
        focus(card);
    }

    @Override
    public void setPanelSelection(final CardView card) {
        fired("setPanelSelection");
        focus(card);                           // same channel as setCard (report 07 row 15)
    }

    private void focus(final CardView card) {
        final Integer id = card == null ? null : Integer.valueOf(card.getId());
        final String json = cardJsonIfOnGameThread(card);
        engineInput(s -> {
            s.focusCardId = id;
            s.focusCardJson = json;
        });
    }

    /**
     * {@code input.focusCard} is a serialised card, and serialising means
     * walking the view graph -- which R1 forbids off the game thread.
     *
     * <p>Both callers are mixed-thread: {@code setCard} arrives on the game
     * thread from {@code PlayerControllerHuman} (surveil, {@code willPutCardOnTop},
     * {@code chooseSingleSpellAbility}) and on the EDT from
     * {@code InputSelectTargets}.  The game-thread calls are exactly the ones
     * that push a card which is <b>not in the snapshot</b>, i.e. the ones
     * {@code focusCard} exists for, so serialising only there loses nothing: an
     * EDT focus is always a card the client already has, addressed by
     * {@code focusCardId}.
     */
    private String cardJsonIfOnGameThread(final CardView card) {
        if (card == null) {
            return null;
        }
        // Counted because the split is the evidence: `focusCard` exists for the
        // game-thread pushes (a card that is NOT in the snapshot), and if that
        // number stays 0 over a corpus then the feature is specified, legal and
        // unexercised -- which the run summary should say out loud rather than
        // leave to a reader of the emitter.
        if (!ThreadUtil.isGameThread()) {
            focusOffGameThread.incrementAndGet();
            return null;
        }
        focusOnGameThread.incrementAndGet();
        try {
            final JsonOut o = new JsonOut();
            Snap.card(o, card, viewer);
            return o.done();
        } catch (final RuntimeException e) {
            errors.incrementAndGet();
            System.err.println("FOCUS CARD FAILED: " + e);
            return null;
        }
    }

    private static List<Integer> ids(final Iterable<CardView> cards) {
        final List<Integer> out = new ArrayList<>();
        if (cards != null) {
            for (final CardView cv : cards) {
                if (cv != null) {
                    out.add(Integer.valueOf(cv.getId()));   // R1: getId() and nothing else
                }
            }
        }
        return out;
    }

    /** Ignore prompts and buttons aimed at a seat that is not ours. */
    private boolean forThisSeat(final PlayerView owner) {
        return owner == null || !hasLocalPlayers() || isLocalPlayer(owner);
    }

    // ==================================================================
    // 4. The other pushes
    // ==================================================================

    @Override
    public void showCombat() {
        fired("showCombat");                   // no-op: combat lives in state.combat
    }

    @Override
    protected void updateCurrentPlayer(final PlayerView player) {
        fired("updateCurrentPlayer");          // the 37th member; no-op, state carries priority
    }

    @Override
    public void updateShards(final Iterable<PlayerView> shards) {
        fired("updateShards");
        // Mana shards are the mobile adventure's currency; the wire carries none.
        // Not UNIMPL since Forge 2.0.16 (D553): FControlGameEventHandler now
        // calls this for every player after an undo restores a snapshot
        // (GameEventSnapshotRestored), so it fires in an ordinary game, and the
        // `state` the restore flushes already carries everything a player sees.
    }

    @Override
    public void enableOverlay() {
        fired("enableOverlay");
        unimpl("enableOverlay");               // quest draft only
    }

    @Override
    public void disableOverlay() {
        fired("disableOverlay");
        unimpl("disableOverlay");
    }

    @Override
    public void setPlayerAvatar(final LobbyPlayer player, final IHasIcon ihi) {
        fired("setPlayerAvatar");
        unimpl("setPlayerAvatar");             // an empty TODO in Forge's own remote client
    }

    @Override
    public void showManaPool(final PlayerView player) {
        fired("showManaPool");                 // no-op: state.players[].manaPool carries it
    }

    @Override
    public void hideManaPool(final PlayerView player) {
        fired("hideManaPool");
    }

    @Override
    public void alertUser() {
        fired("alertUser");
        notice("info", "Your turn", "");
    }

    @Override
    public void flashIncorrectAction() {
        fired("flashIncorrectAction");
        notice("warn", "Illegal action", "That action is not legal right now.");
    }

    @Override
    public void message(final String message, final String title) {
        fired("message");
        notice("info", title == null ? "" : title, message);
    }

    @Override
    public void showErrorDialog(final String message, final String title) {
        fired("showErrorDialog");
        notice("error", title == null ? "" : title, message);
    }

    @Override
    public void finishGame() {
        fired("finishGame");
        emitOver();
    }

    /** Set by {@link #engineCrashed}: why Forge's game loop died, or null. */
    private volatile Throwable engineFailure;

    /**
     * <b>Forge's game loop died with an exception</b> (decision <b>D115</b>,
     * {@link EngineCrash}).  Called on the dying {@code Game-n} thread by the
     * default uncaught-exception handler {@link MtgTable} installs, after the
     * trace is on stderr.  No outcome is coming, so this ends the game the only
     * honest way: an error {@code notice} -- our own words, never the engine's,
     * because the engine's names a card, and the card can be the opponent's
     * (hard rule 8) -- and then {@code over}, which carries amendment M11's
     * null body and prints {@code OVER WITHOUT A gameOver STATE}.  The frame log
     * therefore ends in {@code over}, a client stops waiting, and
     * {@link MtgTable} exits non-zero with the cause.  If {@code over} is
     * already out (a death in {@code Match.startGame}'s tail) both frames are
     * dropped by {@link #emit} and only the exit code changes.
     */
    public void engineCrashed(final Throwable e) {
        engineFailure = e;
        notice("error", "Engine error", "The rules engine stopped with an error, so this game cannot "
                + "continue. The server log has the details.");
        emitOver();
    }

    /** Why Forge's game loop died, or null if it did not (D115). */
    public Throwable engineFailure() {
        return engineFailure;
    }

    @Override
    public void afterGameEnd() {
        fired("afterGameEnd");
        super.afterGameEnd();                  // cancels the await-next-input timer
        emitOver();
    }

    /**
     * The {@code over} frame, once, from the outcome captured on the game thread.
     *
     * <p><b>Its trigger is {@link #captureOutcome}</b>, not {@code finishGame()}:
     * Forge calls neither {@code finishGame} nor {@code afterGameEnd} reliably
     * after a concede during the pre-game prompts, and a run that ends with a
     * final {@code state} carrying {@code gameOver} and no {@code over} frame is
     * a session that never terminates.  {@code finishGame} / {@code afterGameEnd}
     * remain as late triggers, and this method is idempotent, so whichever comes
     * first wins and the other is a no-op.
     */
    private void emitOver() {
        synchronized (this) {
            if (overEmitted) {
                return;
            }
            overEmitted = true;
        }
        // The capture may still be in flight on a game-pool thread (concede
        // posts the outcome event on our EDT, and captureOutcome hops).  Wait
        // for exactly that case rather than shipping an empty result: this runs
        // at the very end of the game with nothing queued behind it.  When the
        // capture already landed -- the normal path now -- the loop does not
        // run at all.
        for (int i = 0; overBody == null && captureInFlight && gameView != null && i < 50; i++) {
            try {
                Thread.sleep(20L);
            } catch (final InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        if (!gameOverStateEmitted) {
            // Amendment M4 as softened on 2026-09-11 (amendment M11): `over`
            // follows the `state` that carries `gameOver` on every path that has
            // one, and this is the path that does not.  A concede during the
            // pre-game prompts is answered by applyAct's pre-`inputSeen` guard,
            // which ends the session without ever reaching Forge's own
            // game-over: there is no outcome to snapshot and nowhere legal to
            // build one (we are on the EDT).  Say so on stderr rather than let a
            // reader infer it from a missing frame.
            System.err.println("OVER WITHOUT A gameOver STATE: the game ended before Forge "
                    + "published an outcome (protocol amendment M11)");
        }
        String body = overBody;
        if (body == null || gameId.equals(abandonedGameId)) {    // D448: an abandoned game has no result
            // The engine never published a win condition we could read on the
            // game thread.  Protocol section 7 declares `reason` nullable for
            // exactly this window; "" would misreport it as a known empty one.
            body = new JsonOut().obj().nNull("winner").nNull("reason").n("matchOver", true).end().done();
            matchOver = true;                  // nothing to continue into
        }
        emit("over", body);
        synchronized (lifecycle) {
            gamesFinished++;
            lifecycle.notifyAll();
        }
    }

    // ==================================================================
    // 5. openZones -- a hint, not a question (protocol 4.3)
    // ==================================================================

    /**
     * <b>Forge 2.0.16 (D553).</b>  The 2.0.14 seam had four zone-panel members
     * -- {@code tempShowZones}, {@code openZones}, {@code hideZones},
     * {@code restoreOldZones} -- and this section turned them into the
     * {@code input.openZones} hint.  2.0.16 deleted three of them and reduced
     * {@code openZones} to a {@code default void} with no
     * {@code backupLastZones} flag and no return value (javap of both jars).
     *
     * <p>What still calls this: {@code FControlGameEventHandler} (which
     * {@code HostedMatch} subscribes for this seat), with {@code {Exile}}, after
     * an exile it flags; on 2.0.14 it discarded the return value, so nothing
     * ever closed that hint before the next game either.  This keeps exactly
     * that: the same list {@code CMatchUI} builds, minus Battlefield / Hand /
     * Stack, pushed as a hint.  The other two paths 2.0.14 took through this
     * section -- {@code TargetSelection}'s {@code openZones(.., true)} and
     * {@code InputSelectEntitiesFromList}'s {@code tempShowZones} -- now arrive
     * through {@link #setSelection}, which opens and closes the zones holding a
     * selection's cards the way {@code CMatchUI.setSelection} does.  The wire
     * shape is unchanged.
     */
    @Override
    public void openZones(final PlayerView controller, final Collection<ZoneType> zones,
                          final Map<PlayerView, Object> playersWithValidTargets) {
        fired("openZones");
        if (zones == null || playersWithValidTargets == null) {
            return;
        }
        final PlayerZoneUpdates out = new PlayerZoneUpdates();
        for (final PlayerView p : playersWithValidTargets.keySet()) {
            for (final ZoneType zt : zones) {
                if (zt == ZoneType.Battlefield || zt == ZoneType.Hand || zt == ZoneType.Stack) {
                    continue;                  // already on the board; CMatchUI skips them too
                }
                out.add(new PlayerZoneUpdate(p, zt));
            }
        }
        addZoneHints(out);
    }

    private void addZoneHints(final Iterable<PlayerZoneUpdate> updates) {
        if (updates == null) {
            return;
        }
        final Map<Integer, Set<String>> add = zoneHints(updates);
        if (add.isEmpty()) {
            return;
        }
        engineInput(s -> {
            for (final Map.Entry<Integer, Set<String>> e : add.entrySet()) {
                s.openZones.computeIfAbsent(e.getKey(), k -> new LinkedHashSet<>()).addAll(e.getValue());
            }
        });
    }

    /** {@code PlayerZoneUpdate} -> {playerId: [zone names]}.  Ids and enum names only. */
    private static Map<Integer, Set<String>> zoneHints(final Iterable<PlayerZoneUpdate> updates) {
        final Map<Integer, Set<String>> out = new LinkedHashMap<>();
        for (final PlayerZoneUpdate u : updates) {
            if (u == null || u.getPlayer() == null || u.getZones() == null) {
                continue;
            }
            final Set<String> zs = out.computeIfAbsent(
                    Integer.valueOf(u.getPlayer().getId()), k -> new LinkedHashSet<>());
            for (final ZoneType zt : u.getZones()) {
                zs.add(zt.name().toLowerCase(java.util.Locale.ROOT));
            }
        }
        return out;
    }

    // ==================================================================
    // 6. Phase stops and the two remaining local answers
    // ==================================================================

    /**
     * <b>Very hot</b> -- the priority loop asks this on every step, on the game
     * thread ({@code PlayerControllerHuman.java:3862-3867}).  No allocation, no
     * logging, no frame.
     */
    @Override
    public boolean isUiSetToSkipPhase(final PlayerView turnPlayer, final PhaseType phase) {
        if (turnPlayer == null) {
            return false;
        }
        // M64 (D421): a yield to the end step stops AT the end step, whatever
        // the seat's stops say -- for that one step.
        final EndStepYield stop = endStepStop;
        if (stop != null && phase == PhaseType.END_OF_TURN && turnPlayer.getId() == stop.ownerId()) {
            return false;
        }
        final EnumSet<PhaseType> set = skips.get(Integer.valueOf(turnPlayer.getId()));
        return set != null && set.contains(phase);
    }

    // ==================================================================
    // 6b. The comfort snapshot -- phase stops, yield, undo, yield handles
    // ==================================================================
    //
    // Snap is a pure serialiser and must not reach for a controller or a
    // HostedMatch, so the four M6 answers it cannot compute are handed to it as
    // this object (protocol amendments M32, M34, M35, M36).  Every method runs
    // on the GAME THREAD, inside Snap.state.

    private final Snap.Comfort comfort = new Snap.Comfort() {
        @Override public List<String> stopsOnTurnOf(final int playerId) {
            return stopNames(skips.get(Integer.valueOf(playerId)));
        }

        @Override public List<String> stopsOffTurnOf(final int playerId) {
            // "while anybody else is the turn player".  With one opponent this
            // is exactly that seat's set; the union is what makes it total for
            // a table that has more, without pretending we support one.
            EnumSet<PhaseType> others = null;
            for (final Integer id : seatIds) {
                if (id.intValue() == playerId) {
                    continue;
                }
                final EnumSet<PhaseType> set = skips.get(id);
                final EnumSet<PhaseType> theirs =
                        set == null ? EnumSet.noneOf(PhaseType.class) : set;
                if (others == null) {
                    others = EnumSet.copyOf(theirs);
                } else {
                    // Skipped only where EVERY other seat skips -- i.e. STOPPED
                    // wherever any of them stops, which is what "opp" means.
                    // `null` rather than isEmpty() as the first-iteration test:
                    // a seat that legitimately skips nothing is an empty set,
                    // and treating that as "no data" would let the next seat
                    // overwrite it.
                    others.retainAll(theirs);
                }
            }
            return others == null ? List.of() : stopNames(others);
        }

        @Override public String yieldJson() {
            return activeYieldJson();
        }

        @Override public String undoJson() {
            return undoStateJson();
        }

        @Override public String yieldHandle(final forge.game.spellability.StackItemView si) {
            return handleFor(si);
        }

        @Override public String yieldMode(final forge.game.spellability.StackItemView si) {
            return standingYield(si);
        }

        @Override public List<Snap.Playable> playable() {
            return playableNow();
        }

        @Override public List<Snap.Playable> activatable() {
            return activatableNow();
        }
    };

    /**
     * Set by {@link #ask} around the {@code state} it flushes before the ask
     * goes out: the seat is being asked something, not holding priority, so
     * that frame's {@code playable} is {@code null}.  Game thread only.
     */
    private boolean flushingForAsk;

    /**
     * {@code state.playable} (protocol amendment M61, decision D413): at this
     * seat's own priority, what {@link Playables#of} finds; otherwise
     * {@code null}.  Runs inside {@link Snap#state}, on the game thread -- the
     * match's own, or D39's refresh hop, which runs only while the engine is
     * parked on this seat's input -- so it reads the rules engine where the
     * snapshot itself is read.  Never throws: a failure is a {@code null}
     * (the board falls back to its own reading) and a line on stderr.
     */
    private List<Snap.Playable> playableNow() {
        if (flushingForAsk || hosted == null) {
            return null;
        }
        try {
            final PlayerControllerHuman h = humanController();
            final forge.game.Game game = hosted.getGame();
            if (h == null || !Playables.atPriority(game, h.getPlayer())) {
                return null;
            }
            return Playables.of(h.getPlayer());
        } catch (final RuntimeException e) {
            errors.incrementAndGet();
            System.err.println("PLAYABLE FAILED: " + e);
            return null;
        }
    }

    /**
     * {@code state.activatable} (protocol amendment M63, decision D420): at
     * this seat's own priority, what {@link Playables#activatable} finds on
     * the battlefield; otherwise {@code null}.  The same thread, the same
     * moment and the same never-throw rule as {@link #playableNow}.
     */
    private List<Snap.Playable> activatableNow() {
        if (flushingForAsk || hosted == null) {
            return null;
        }
        try {
            final PlayerControllerHuman h = humanController();
            final forge.game.Game game = hosted.getGame();
            if (h == null || !Playables.atPriority(game, h.getPlayer())) {
                return null;
            }
            confirmFirstIds = Playables.confirmFirst(h.getPlayer());   // M69 (D427)
            return Playables.activatable(h.getPlayer());
        } catch (final RuntimeException e) {
            errors.incrementAndGet();
            System.err.println("ACTIVATABLE FAILED: " + e);
            return null;
        }
    }

    /**
     * The complement of a skip set: every phase the game <b>stops</b> at, in
     * {@code PhaseType} order.  {@code UNTAP} is never in it -- it has no
     * preference and no priority pass, so it can be neither stopped at nor
     * skipped (report 11 section 3.2).
     */
    private static List<String> stopNames(final EnumSet<PhaseType> skipped) {
        final PhaseType[] phases = PhaseType.values();
        final List<String> out = new ArrayList<>(phases.length);
        for (int p = 1; p < phases.length; p++) {
            if (skipped == null || !skipped.contains(phases[p])) {
                out.add(phases[p].name());
            }
        }
        return out;
    }

    /**
     * {@code state.yield} (protocol amendment M34).  Forge allows exactly one
     * yield at a time -- each setter clears the other two -- so this reads as a
     * three-way discrimination and not as three flags.
     */
    private String activeYieldJson() {
        final IGameController c = controller();
        if (c == null) {
            return null;
        }
        final forge.gamemodes.match.YieldController y = c.getYieldController();
        if (y == null) {
            return null;
        }
        final PlayerView me = viewer;
        final JsonOut o = new JsonOut().obj();
        if (y.autoPassUntilEndOfTurn()) {
            o.n("kind", "endOfTurn").nInt("playerId", me == null ? null : Integer.valueOf(me.getId()))
             .nNull("phase");
        } else if (y.autoPassUntilStackEmpty()) {
            o.n("kind", "stack").nInt("playerId", me == null ? null : Integer.valueOf(me.getId()))
             .nNull("phase");
        } else {
            final forge.gamemodes.match.YieldMarker m = y.getAutoPassUntilMarker();
            if (m == null) {
                return null;
            }
            final PlayerView owner = m.getPhaseOwner();
            final EndStepYield e = endStepYield;
            o.n("kind", e != null && endStepYieldRunning(e, y) ? "endStepOrOpponent" : "marker")
             .nInt("playerId", owner == null ? null : Integer.valueOf(owner.getId()))
             .n("phase", m.getPhase() == null ? null : m.getPhase().name());
        }
        return o.end().done();
    }

    /**
     * {@code state.undo} (protocol amendment M35).  {@code canUndoLastAction()}
     * is on {@code PlayerControllerHuman} and <b>not</b> on
     * {@code IGameController}, and the depth is the rules engine's own undo
     * stack -- both game-thread reads, taken with the rest of the snapshot.
     *
     * <p>It holds <b>mana abilities only</b> and Forge clears it at every phase
     * change and whenever priority leaves this seat, so a client that renders
     * "Undo" as "take back my last move" is promising something the engine does
     * not do.
     */
    private String undoStateJson() {
        boolean can = false;
        int depth = 0;
        final PlayerControllerHuman h = humanController();
        if (h != null) {
            can = manaUndoAvailable(h);
        }
        if (hosted != null && hosted.getGame() != null && hosted.getGame().getStack() != null) {
            depth = hosted.getGame().getStack().getUndoStackSize();
        }
        return new JsonOut().obj().n("can", can).n("depth", depth).end().done();
    }

    /**
     * <b>D553: 2.0.14's mana-ability undo, kept.</b>  Forge 2.0.16 replaced
     * {@code PlayerControllerHuman.canUndoLastAction} / {@code tryUndoLastAction}
     * -- "the seat holds priority and owns {@code MagicStack}'s undo stack", then
     * {@code MagicStack.undo()} -- with a whole-game snapshot undo
     * ({@code UndoManager}), which {@link Bootstrap} switches off
     * ({@code UI_UNDO_MODE = Off}).  {@code MagicStack} still records every
     * undoable mana ability ({@code recordUndoableActions}) and still has the
     * public {@code canUndo(Player)} and {@code undo()}, but nothing in 2.0.16
     * calls {@code undo()} (javap over the jar).  So these two are 2.0.14's two
     * methods, line for line, against the same engine objects: {@code undo.can}
     * and {@code act: undo} mean exactly what protocol amendment M35 says.
     * Game-thread read here (the snapshot); the act's write is on the EDT under
     * D136's guard, as 2.0.14's was.
     */
    static boolean manaUndoAvailable(final PlayerControllerHuman h) {
        final forge.game.Game g = h.getGame();
        final Player me = h.getPlayer();
        if (g == null || me == null || g.getStack() == null || !g.getStack().canUndo(me)) {
            return false;
        }
        final Player priority = g.getPhaseHandler().getPriorityPlayer();
        return priority != null && priority == me;
    }

    /** D553: 2.0.14's {@code PlayerControllerHuman.tryUndoLastAction}, see {@link #manaUndoAvailable}. */
    static boolean manaUndo(final PlayerControllerHuman h) {
        if (!manaUndoAvailable(h)) {
            return false;
        }
        if (h.getGame().getStack().undo()) {
            final Input current = h.getInputQueue().getInput();
            if (current instanceof InputPassPriority) {
                current.showMessageInitial();  // the prompt shows the untapped source again
            }
            return true;
        }
        return false;
    }

    /**
     * <b>D553: the priority prompt's Cancel reads {@code Undo (n)} again.</b>
     * 2.0.14's {@code InputPassPriority.showNormalPrompt} (javap of the 2.0.14
     * jar) wrote {@code updateButtons(owner, "OK", "Undo (" + stack.getUndoStackSize()
     * + ")", true, true, true)} when {@code canUndoLastAction()} held, and
     * {@code "End Turn"} otherwise; 2.0.16's asks its {@code UndoManager}, which
     * {@link Bootstrap} keeps off, so it always writes {@code "End Turn"}.  When
     * the engine writes that priority prompt's pair ({@code lblOK},
     * {@code lblEndTurn}) on an {@code InputPassPriority} and
     * {@link #manaUndoAvailable} holds -- 2.0.14's own predicate -- the wire
     * carries 2.0.14's label, and {@code act: buttonCancel} undoes
     * ({@link #manaUndo}) as 2.0.14's {@code onCancel} did.  Otherwise the
     * engine's label, verbatim.
     */
    private String manaUndoCancelLabel(final String label1, final String label2) {
        if (label2 == null || label1 == null) {
            return label2;
        }
        final forge.util.Localizer loc = forge.util.Localizer.getInstance();
        if (!label2.equals(loc.getMessage("lblEndTurn")) || !label1.equals(loc.getMessage("lblOK"))) {
            return label2;
        }
        final PlayerControllerHuman h = humanController();
        if (h == null || !(h.getInputQueue().getInput() instanceof InputPassPriority) || !manaUndoAvailable(h)) {
            return label2;
        }
        return loc.getMessage("lblUndo") + " (" + h.getGame().getStack().getUndoStackSize() + ")";
    }

    /** D553: {@code buttonCancel} on the priority prompt undoes, as 2.0.14's {@code InputPassPriority.onCancel}. */
    private static boolean cancelUndoes(final IGameController c) {
        return c instanceof PlayerControllerHuman h
                && h.getInputQueue().getInput() instanceof InputPassPriority
                && manaUndoAvailable(h);
    }

    /** Our seat's controller as the concrete type, for the two members not on the interface. */
    private PlayerControllerHuman humanController() {
        if (hosted == null) {
            return null;
        }
        final PlayerView me = viewer;
        PlayerControllerHuman first = null;
        for (final PlayerControllerHuman h : hosted.getHumanControllers()) {
            if (first == null) {
                first = h;
            }
            if (me != null && h.getPlayer() != null && h.getPlayer().getView() != null
                    && h.getPlayer().getView().getId() == me.getId()) {
                return h;
            }
        }
        // One human seat is the whole configuration (MtgTable rejects --seat 1),
        // so the fallback is the same object; it is a fallback and not the rule
        // because `undo` must never be answered for somebody else's stack.
        return me == null ? first : null;
    }

    /**
     * <b>THE</b> call to {@code StackItemView.getKey()} in this bridge.
     *
     * <p>Its value is {@code CardView.toString() + ": " + the ability's text} --
     * a card name, its id and its rules text (report 11 section 5.2) -- which is
     * the text channel report 06 section 4 opens with.  It never leaves this
     * class: {@link #handleFor} interns it behind an opaque {@code "y<n>"} and
     * that is what {@code state.stack[].yieldKey} carries.
     * {@code tools/lint-bridge.sh} fails a build in which {@code getKey()}
     * appears on a stack item anywhere else.
     */
    private static String rawYieldKey(final forge.game.spellability.StackItemView si) {
        return si == null ? null : si.getKey();   // ALLOW getKey: the yield-handle table
    }

    /** Mint or recall this item's opaque handle.  Interned for the life of one game. */
    private String handleFor(final forge.game.spellability.StackItemView si) {
        final String raw = rawYieldKey(si);
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        final String known = keyToHandle.get(raw);
        if (known != null) {
            return known;
        }
        final String minted = "y" + handleSeq.incrementAndGet();
        final String won = keyToHandle.putIfAbsent(raw, minted);
        if (won != null) {
            return won;
        }
        handleToKey.put(minted, raw);
        return minted;
    }

    /**
     * {@code stack[].yielded}: {@code "yes"}, {@code "no"} or null -- the
     * engine's standing answer for this item.  A trigger decision wins over a
     * plain auto-yield because it is the more specific statement; a plain
     * auto-yield reads as {@code "yes"} because that is what it does (the
     * priority loop passes and the ability resolves).
     */
    private String standingYield(final forge.game.spellability.StackItemView si) {
        final String raw = rawYieldKey(si);
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        final IGameController c = controller();
        if (c == null) {
            return null;
        }
        final AutoYieldStore.TriggerDecision d = c.getTriggerDecision(raw);
        if (d == AutoYieldStore.TriggerDecision.ACCEPT) {
            return "yes";
        }
        if (d == AutoYieldStore.TriggerDecision.DECLINE) {
            return "no";
        }
        return c.shouldAutoYield(raw) ? "yes" : null;
    }

    // ==================================================================
    // 7. The ask path
    // ==================================================================

    /** What one ask needs to write its body, after the envelope fields. */
    private interface BodyWriter {
        void write(JsonOut o);
    }

    /**
     * Game thread only.  Emit a fresh {@code state} (report 06 W4: that is the
     * snapshot in which a temporarily revealed card is visible), then the
     * {@code ask}, then park.
     *
     * @param opts the ask-local option array; an answered index resolves against
     *             it and nothing else (protocol section 5.1, amendment A3)
     * @return the decoded {@code answer.value}, or null for "no answer"
     */
    private Object ask(final String kind, final List<Object> opts, final BodyWriter extra) {
        Transport.assertGameThread("ask/" + kind);
        engineThreads.add(Thread.currentThread());   // D136: e.g. the mana-lost confirm's worker
        if (closed || overEmitted) {
            return null;                       // degrade, never wedge
        }
        if (pendingConcede) {
            // D136: this seat has conceded and the engine has not ended the game
            // yet.  It is asked nothing more: the section 5.4 default, at once, so
            // the game thread reaches the state-based check that ends the game.
            System.err.println("ASK AFTER CONCEDE: " + kind + " -> null (D136)");
            return null;
        }
        flushingForAsk = true;                 // M61: an ask's frame is not the seat's priority
        try {
            flushState(List.of());
        } finally {
            flushingForAsk = false;
        }
        final String askId = "a" + askSeq.incrementAndGet();
        final long timeoutMs = transport.askTimeoutMs(kind);
        askKinds.add(kind);
        pendingOpts.put(askId, opts == null ? List.of() : opts);
        try {
            final JsonOut o = new JsonOut().obj();
            o.n("askId", askId).n("kind", kind).n("timeoutMs", timeoutMs);
            extra.write(o);
            final String body = o.end().done();

            // emit()'s race, on the ask path: the check at the top of this
            // method ran before flushState and the body, and a concede's `over`
            // can be numbered in between.  Re-checked under the log's monitor,
            // where `over` is numbered too, so an ask is either ahead of `over`
            // in the FILE or not in it at all.  Numbered BEFORE the pool
            // registration, which only has to precede the push inside
            // transport.ask, so a dropped ask leaves nothing registered.
            // NOT on the wire: the push happens in transport.ask, after this
            // monitor is released, so a concede's `over` can be numbered after
            // this ask and still reach the socket before it.  Open, and not
            // covered by OverRaceSelfTest (PLAN.md, Tier 2 slice 4's follow-up
            // 13(d)); closing it means restructuring the transport's ask.
            final GameLog l = log;
            final int seq;
            synchronized (l) {
                if (overEmitted) {
                    lateFramesDropped.incrementAndGet();
                    System.err.println("ASK AFTER OVER dropped: " + kind + " lost the race to `over` "
                            + "(protocol section 8.4) -> null");
                    return null;               // the top-of-method answer: degrade, never wedge
                }
                seq = l.s2c("ask", body);
            }
            pool.register(askId, kind);        // register BEFORE push
            engineAsks.incrementAndGet();      // D136 condition 6: the engine answered a press by asking
            if (pool.pending() > 1) {
                System.err.println("ASK OVERLAP " + pool.pending() + " pending -- a second game thread");
            }
            final String valueJson = transport.ask(askId, envelope(seq, "ask", body), timeoutMs);
            return decode(valueJson);
        } catch (final RuntimeException e) {
            errors.incrementAndGet();
            System.err.println("ASK FAILED " + kind + ": " + e);
            e.printStackTrace();
            return null;                       // a malformed ask must never throw on the game thread
        } finally {
            pendingOpts.remove(askId);
        }
    }

    /**
     * The decoded {@code answer.value}: {@code null} for no answer (a timeout, a
     * disconnect, a literal {@code null}), and {@link AnswerRule#MALFORMED} for
     * one that is not JSON -- which, since M68 (D426), is refused and asked again
     * like any other illegal answer instead of silently playing Forge's default.
     * Never throws on the game thread.
     */
    private static Object decode(final String valueJson) {
        if (valueJson == null) {
            return null;
        }
        try {
            return Json.parse(valueJson);
        } catch (final RuntimeException e) {
            System.err.println("ANSWER UNPARSEABLE (refused, D426): " + valueJson);
            return AnswerRule.MALFORMED;
        }
    }

    /**
     * <b>M68 (D426): the checked ask.</b>  {@link #ask} once, then
     * {@code rule} over the answer; an answer the rule refuses is <b>never
     * returned</b> -- the same question goes out again under a new
     * {@code askId} with {@code reason}, the rule's sentence, as many times as
     * it takes (D424's loop, for every kind).  {@code null} (no answer, or the
     * seat's own) is returned as {@code null}, and each caller keeps its
     * documented section 5.4 default for it.  When the game is over, closed or
     * conceded mid-ask, a refused answer is {@code null} too: nobody is left to
     * ask, and the default is legal where the answer was not.
     *
     * @param rule null when the decoded answer is legal, else why not
     */
    private Object askChecked(final String kind, final List<Object> opts, final BodyWriter extra,
                              final Function<Object, String> rule) {
        String reason = null;
        while (true) {
            final String why = reason;
            final Object v = ask(kind, opts, o -> {
                extra.write(o);
                o.n("reason", why);            // M68: null on the first asking
            });
            if (v == null) {
                return null;
            }
            String refused;
            try {
                refused = rule.apply(v);
            } catch (final RuntimeException e) {
                // A rule that throws must not take the game thread down; an
                // answer it could not judge is not one it can vouch for.
                errors.incrementAndGet();
                System.err.println("ANSWER RULE FAILED " + kind + ": " + e);
                refused = AnswerRule.unreadable("an answer this question accepts");
            }
            if (refused == null) {
                return v;
            }
            answerRefusals.incrementAndGet();
            System.err.println("ANSWER REFUSED (D426) " + kind + ": " + clip(v) + " -- " + refused);
            if (closed || overEmitted || pendingConcede) {
                return null;                   // nobody left to ask: the default, never the illegal answer
            }
            reason = refused;
        }
    }

    /** An answer for a log line: short, and never more than the client sent. */
    private static String clip(final Object v) {
        String s = v instanceof Object[] ? java.util.Arrays.deepToString((Object[]) v) : String.valueOf(v);
        return s.length() > 120 ? s.substring(0, 120) + "..." : s;
    }

    // ---- option writing --------------------------------------------------

    /**
     * One ask option (protocol section 5.1).
     *
     * <p>Every label goes through {@link Snap#label} when the option is a card,
     * and through the concealment gate when it merely <em>mentions</em> one.
     * Forge's own dialogs would call {@code String.valueOf(t)}, and
     * {@code CardView.toString()} is {@code "<zone> <name> (<id>)"} for a card in
     * any zone at all -- which is the leak that would actually happen.
     */
    private void option(final JsonOut o, final int index, final Object t,
                        final Function<Object, String> display) {
        o.obj();
        o.n("id", index);
        if (t instanceof CardView) {
            final CardView cv = (CardView) t;
            o.n("label", Snap.label(cv, viewer));
            o.n("kind", "card");
            o.n("cardId", cv.getId());
            o.key("card");
            Snap.card(o, cv, viewer);
        } else if (t instanceof PlayerView) {
            final PlayerView pv = (PlayerView) t;
            o.n("label", pv.getName() == null ? "" : pv.getName());
            o.n("kind", "player");
            o.n("playerId", pv.getId());
        } else if (t instanceof SpellAbilityView) {
            final SpellAbilityView sav = (SpellAbilityView) t;
            o.n("label", abilityLabel(sav));
            o.n("kind", "ability");
            o.n("abilityId", sav.getId());
            final CardView host = sav.getCardView();
            if (host != null) {
                o.n("cardId", host.getId());
            }
            o.n("canPlay", sav.canPlay());
            o.n("isSpell", sav.isSpell());
        } else if (t instanceof MagicColor.Color) {
            o.n("label", ((MagicColor.Color) t).getName());
            o.n("kind", "color");
        } else if (t instanceof Integer) {
            o.n("label", String.valueOf(t));
            o.n("kind", "number");
        } else if (t instanceof String) {
            o.n("label", (String) t);
            o.n("kind", "text");
        } else if (t instanceof PaperCard) {
            // Your own pool (sideboard).  No CardView and no redaction question:
            // Forge never hands us the opponent's.
            final PaperCard pc = (PaperCard) t;
            o.n("label", pc.getName() + " (" + pc.getEdition() + ")");
            o.n("kind", "other");
        } else {
            o.n("label", genericLabel(t, display));
            o.n("kind", "other");
        }
        o.end();
    }

    /**
     * The label for a {@code T} that is not a view we recognise:
     * {@code CostPart}, {@code CardRules}, {@code ReplacementEffectView},
     * {@code CardStateView}...  Anything carrying a {@code CardView}
     * ({@code IHasCardView}) is gated on that card, because its
     * {@code toString()} is built from the card's name.
     */
    private String genericLabel(final Object t, final Function<Object, String> display) {
        if (t == null) {
            return "";
        }
        if (t instanceof IHasCardView) {
            final CardView cv = ((IHasCardView) t).getCardView();
            if (cv != null && Snap.concealed(cv, viewer)) {
                return "???";
            }
        }
        if (display != null) {
            try {
                final String s = display.apply(t);
                return s == null ? "" : s;
            } catch (final RuntimeException e) {
                // Forge's display function is arbitrary code; a broken one must
                // not take the game thread down.
                System.err.println("OPTION LABEL FAILED: " + e);
            }
        }
        return String.valueOf(t);
    }

    /** {@code SpellAbilityView.getDescription()} is built from the host card's name. */
    private String abilityLabel(final SpellAbilityView sav) {
        return Snap.abilityLabel(sav, viewer);
    }

    private JsonOut options(final JsonOut o, final String key, final List<Object> opts,
                            final int from, final int to, final Function<Object, String> display) {
        o.key(key).arr();
        for (int i = from; i < to; i++) {
            option(o, i, opts.get(i), display);
        }
        return o.end();
    }

    // ---- the thirteen blocking members -----------------------------------

    @Override
    public SpellAbilityView getAbilityToPlay(final CardView host, final List<SpellAbilityView> abilities,
                                             final ITriggerEvent triggerEvent) {
        fired("getAbilityToPlay");
        if (abilities == null || abilities.isEmpty()) {
            return null;
        }
        // Forge's desktop client answers this one locally when there is nothing
        // to choose (CMatchUI.java:1016-1035); so do we, or every land drop
        // becomes a one-option menu.
        //
        // M69 (D427): except a click on the seat's own permanent whose lone
        // ability is not an undoable mana ability.  A click is a look until the
        // player says otherwise: Carrion Feeder ("Sacrifice a creature: put a
        // +1/+1 counter") was activated by a click meant to see its options,
        // and its sacrifice prompt then committed on the next click.  So that
        // click gets the same asynchronous menu two abilities would, with one
        // option and "never mind" (null); a land's tap for mana, which Forge
        // can undo, and a spell from the hand keep the shortcut.  Decided from
        // ids the last priority snapshot wrote (confirmFirstIds), so this
        // thread reads no view.
        if (abilities.size() == 1) {
            final SpellAbilityView only = abilities.get(0);
            final boolean lookFirst = triggerEvent == null && !ThreadUtil.isGameThread()
                    && confirmFirstIds.contains(Integer.valueOf(only.getId()));
            if (lookFirst) {
                loneMenus.incrementAndGet();
                asyncAbilityMenu(host, abilities);
                return null;                   // the caller null-checks (PCH:226); nothing is activated
            }
            if (triggerEvent == null || !only.promptIfOnlyPossibleAbility()) {
                return triggerEvent == null || only.canPlay() ? only : null;
            }
        }
        if (!ThreadUtil.isGameThread()) {
            // We are on mtg-table-EDT, inside a click: `act: clickCard` ->
            // IGameController.selectCard -> InputPassPriority.onCardSelected ->
            // PlayerControllerHuman.getAbilityToPlay.  R2 forbids blocking here,
            // so this used to return a bare null -- and a card with two or more
            // playable abilities was therefore UNPLAYABLE from any client, as a
            // SILENT no-op: no state, no input, not even a notice, because
            // selectCard still returns true.  Measured in Chrome on A.I.M.
            // Scientists ({3}{U} cast + `K:TypeCycling:Basic:2` landcycling):
            // `act clickCard 2` was the last line of the frame log and zero
            // frames came back.
            //
            // So the menu goes out ASYNCHRONOUSLY instead -- an `ability_menu`
            // ask that no game thread is parked on, applied later by
            // {@link #applyAsyncAbilityMenu} through
            // IGameController.selectAbility.  That is the same path
            // `act: clickAbility` uses, and Forge implements it as
            // InputPassPriority.selectAbility(sa): set chosenSa, stop() -- which
            // is exactly what a non-null return from here would have caused.
            asyncAbilityMenu(host, abilities);
            return null;                       // the caller null-checks (PCH:226)
        }
        if (host == null) {
            // Protocol section 5.2 declares `ability_menu.cardId` a number and
            // protocol.ts types it as one.  The emitter could write null here
            // (Forge's signature allows a null host), so the two ends disagreed
            // on a shape that has never been observed.  There is nothing to
            // attach a menu to without a host card, and the caller null-checks
            // the result, so the ask is skipped rather than emitted malformed.
            unimpl("getAbilityToPlay(host=null)");
            return null;
        }
        final List<Object> opts = new ArrayList<>(abilities);
        for (final SpellAbilityView sav : abilities) {
            abilityIndex.put(Integer.valueOf(sav.getId()), sav);
        }
        final Object v = askChecked("ability_menu", opts, o -> {
            o.n("cardId", host.getId());
            options(o, "options", opts, 0, opts.size(), null);
        }, a -> AnswerRule.index(a, abilities.size()));   // M68
        final Integer i = AnswerRule.intOf(v);
        return i == null || i < 0 || i >= abilities.size() ? null : abilities.get(i);
    }

    /**
     * Push an {@code ability_menu} that <b>nobody is parked on</b>, from off the
     * game thread.  Never blocks; returns immediately.
     *
     * <p>Two hops, and both are forced.  The caller is {@code mtg-table-EDT},
     * where R2 forbids blocking <em>and</em> hard rule 3 forbids walking the
     * Forge view graph -- and an ask body carries option <b>labels</b>, which are
     * read off {@code SpellAbilityView} and {@code CardView}.  So the body is
     * built on Forge's own game pool ({@code ThreadUtil.invokeInGameThread},
     * whose threads are named {@code Game-n} and where the walk is legal), which
     * is the identical hop {@link #captureOutcome} makes for the identical
     * reason.
     *
     * <p><b>Which thread that is, and what actually excludes it</b> (decision
     * <b>D22</b>; the earlier wording here claimed more than was true).
     * {@code ThreadUtil.invokeInGameThread} is
     * {@code Executors.newCachedThreadPool(new WorkerThreadFactory("Game"))}, and
     * {@code Game-0} is busy running this match for the whole game, so the body
     * is necessarily built on a <b>second</b> {@code Game-n} thread -- measured:
     * {@code Game-0} and {@code Game-1} are both live for the duration of a
     * {@code --transport auto} game that raises menus.  Both pass
     * {@code ThreadUtil.isGameThread()} (a bare {@code startsWith("Game")}), so
     * hard rule 3's mechanical check cannot tell them apart, and the property the
     * rule protects -- never walk while the game mutates -- is the one that has
     * to be arranged by hand.
     *
     * <p>It is arranged by {@link #inputGen}.  The menu is stamped with the input
     * generation it was raised for and {@link #emitAbilityMenu} returns without
     * touching a view if the generation has moved.  That is sound rather than
     * lucky because of the order inside Forge: the only thing that can free
     * {@code Game-0} is the input being stopped, and
     * {@code InputSyncronizedBase.stop()} calls {@code IGuiGame.setSelection}
     * before anything else that can free it -- one of our {@link #engineInput}
     * calls ({@link #setSelection}) -- and only then counts the latch down
     * (Forge 2.0.16, javap: {@code onStop}, then {@code setSelection}, then the
     * EDT post, {@code removeInput}, {@code countDown}; on 2.0.14 it was
     * {@code InputPassPriority.onStop} &rarr; {@code clearActionableCards} &rarr;
     * {@code clearWeaklySelectable}, D553).  So the
     * generation has already moved by the time the game thread can resume, and a
     * build that sees the old generation is a build the parked thread is still
     * parked for.  A menu dropped this way is stale regardless: Forge has left
     * the input that asked, and the player's click is a no-op they can repeat.
     *
     * <p><b>Not re-delivered by {@code resync}.</b>  The ask never enters
     * {@link ReplyPool}, so {@code WsTransport.resend} does not know about it; a
     * client that reconnects mid-menu simply clicks the card again and gets a
     * fresh one, because Forge's input is still the one that asked.  Answering
     * it with {@code null} is "never mind" and is always legal (protocol
     * section 5.4).
     */
    private void asyncAbilityMenu(final CardView host, final List<SpellAbilityView> abilities) {
        if (host == null) {
            unimpl("getAbilityToPlay(host=null)");
            return;
        }
        if (closed || overEmitted) {
            return;
        }
        final int hostId = host.getId();       // R1: getId() and nothing else, on this thread
        final List<SpellAbilityView> chosen = new ArrayList<>(abilities);
        // D22: the generation is read HERE, on the EDT, inside the click that is
        // asking -- so it is the generation of the input Forge is parked on.
        final long gen = inputGen.get();
        hopsInFlight.incrementAndGet();        // D136: in flight from submission, not from the worker's start
        try {
            ThreadUtil.invokeInGameThread(() -> {  // ALLOW hop: D22 asyncAbilityMenu -- the input-generation stamp (hard rule 3)
                try {
                    emitAbilityMenu(hostId, chosen, gen);
                } finally {
                    hopsInFlight.decrementAndGet();
                }
            });
        } catch (final RuntimeException e) {
            hopsInFlight.decrementAndGet();
            errors.incrementAndGet();
            System.err.println("ASYNC ABILITY MENU NOT SCHEDULED: " + e);
            notice("warn", "Cannot play that yet", "card " + hostId
                    + " has more than one thing it could do, and the menu could not be opened");
        }
    }

    /**
     * <b>A second {@code Game-n} thread from Forge's cached pool, so the view
     * walk passes {@code isGameThread()}.</b>  Build the {@code ability_menu}
     * body and emit it -- unless the input that asked for it is gone.
     *
     * @param gen the {@link #inputGen} the menu was raised at.  If it has moved,
     *            Forge has left that input, the real game thread is free to
     *            mutate the graph, and this method must not read one field off a
     *            view (decision <b>D22</b>).  Checked before the walk and again
     *            before the frame goes out.
     */
    private void emitAbilityMenu(final int hostId, final List<SpellAbilityView> abilities,
                                 final long gen) {
        if (closed || overEmitted) {
            return;
        }
        if (inputGen.get() != gen) {
            // Not an error: the player clicked again (or Forge moved on) inside
            // the millisecond it took to get here.  The click is a no-op they can
            // repeat, and repeating it is much cheaper than a silently corrupted
            // Tracker.
            System.err.println("ABILITY MENU STALE for card " + hostId
                    + ": the input moved on before the body was built (D22)");
            return;
        }
        try {
            final List<Object> opts = new ArrayList<>(abilities);
            for (final SpellAbilityView sav : abilities) {
                abilityIndex.put(Integer.valueOf(sav.getId()), sav);
            }
            final String askId = "a" + askSeq.incrementAndGet();
            // Only the newest menu is live.  A stale one would apply a choice the
            // player has already moved past, and the board is modal while an ask
            // is outstanding, so there is never more than one to lose.
            asyncAsks.clear();
            asyncMenus.clear();
            asyncAsks.put(askId, opts);
            askKinds.add("ability_menu");
            // The options array once, so a refusal can ask again without a walk (M68).
            final String wrapped = options(new JsonOut().obj(), "options", opts, 0, opts.size(), null).end().done();
            final String optionsJson = wrapped.substring("{\"options\":".length(), wrapped.length() - 1);
            final String body = asyncMenuBody(askId, hostId, optionsJson, null);
            if (inputGen.get() != gen) {
                // The walk finished, but the input moved while it ran: the menu
                // would open over a board the player has already left, and
                // answering it would call selectAbility on a finished input.
                asyncAsks.remove(askId);
                System.err.println("ABILITY MENU STALE after the build for card " + hostId
                        + ", not emitted (D22)");
                return;
            }
            asyncMenus.put(askId, new AsyncMenu(hostId, optionsJson, gen));
            emit("ask", body);
        } catch (final RuntimeException e) {
            errors.incrementAndGet();
            System.err.println("ASYNC ABILITY MENU FAILED: " + e);
            notice("warn", "Cannot play that yet", "card " + hostId
                    + " has more than one thing it could do, and the menu could not be built");
        }
    }

    /**
     * Apply the answer to an asynchronous {@code ability_menu}.
     *
     * <p>Runs on the inbound thread (never a game thread, never the EDT -- see
     * {@link #onAnswer}), and hops to the EDT for the act itself, exactly as
     * {@link #onAct} does: {@code InputBase.finished} is a plain non-volatile
     * field and desktop Forge is safe only because both ends of it are the EDT.
     */
    private void applyAsyncAbilityMenu(final String askId, final List<Object> opts,
                                       final String valueJson) {
        final AsyncMenu menu = asyncMenus.remove(askId);
        final Object v = decode(valueJson);
        if (v == null) {
            // Section 5.4: every ask is answerable with null.  Here that means
            // "never mind" -- Forge's input is still the one that asked, so the
            // player just keeps playing.
            return;
        }
        final String refused = AnswerRule.index(v, opts.size());
        if (refused != null) {
            // M68 (D426): an id the menu did not offer is refused, and the same
            // menu goes out again with the reason -- built from what the first
            // asking wrote, so no view is read here (D22).  Only while the input
            // that asked is still the one Forge is on.
            answerRefusals.incrementAndGet();
            System.err.println("ANSWER REFUSED (D426) ability_menu: " + clip(v) + " -- " + refused);
            if (menu != null && !closed && !overEmitted && inputGen.get() == menu.gen()) {
                final String again = "a" + askSeq.incrementAndGet();
                asyncAsks.clear();
                asyncMenus.clear();
                asyncAsks.put(again, opts);
                asyncMenus.put(again, menu);
                askKinds.add("ability_menu");
                emit("ask", asyncMenuBody(again, menu.hostId(), menu.optionsJson(), refused));
            }
            return;
        }
        final Integer i = AnswerRule.intOf(v);
        final Object chosen = opts.get(i.intValue());
        if (!(chosen instanceof SpellAbilityView)) {
            notice("warn", "Unknown ability", askId + " option " + i);
            return;
        }
        final SpellAbilityView sav = (SpellAbilityView) chosen;
        FThreads.invokeInEdtNowOrLater(() -> {
            try {
                final IGameController c = controller();
                if (c == null) {
                    notice("warn", "No controller", "the game has no controller for this seat yet");
                    return;
                }
                c.selectAbility(sav);
            } catch (final RuntimeException e) {
                System.err.println("ABILITY MENU APPLY FAILED " + askId + ": " + e);
                notice("warn", "Action failed", "ability_menu: " + e);
            }
        });
    }

    /** An asynchronous menu's body (protocol section 5.2), M68's {@code reason} last. */
    private String asyncMenuBody(final String askId, final int hostId, final String optionsJson,
                                 final String reason) {
        final JsonOut o = new JsonOut().obj();
        o.n("askId", askId).n("kind", "ability_menu")
         .n("timeoutMs", transport.askTimeoutMs("ability_menu"));
        o.n("cardId", hostId);
        o.key("options").raw(optionsJson);
        o.n("reason", reason);
        return o.end().done();
    }

    @Override
    public boolean confirm(final CardView c, final String question, final boolean defaultIsYes,
                           final List<String> options) {
        fired("confirm");
        if (!ThreadUtil.isGameThread()) {
            return defaultIsYes;
        }
        final String yes = options != null && options.size() > 0 ? options.get(0) : "Yes";
        final String no = options != null && options.size() > 1 ? options.get(1) : "No";
        final Object v = askChecked("confirm", List.of(), o -> {
            o.n("prompt", question == null ? "" : question);
            o.n("title", "Confirm");
            o.n("yesLabel", yes).n("noLabel", no).n("defaultYes", defaultIsYes);
            // The card the question is about is frequently a library card that
            // is not in the snapshot (protocol 5.2, report 06 W2).
            o.key("card");
            if (c == null) {
                o.vNull();
            } else {
                Snap.card(o, c, viewer);
            }
        }, AnswerRule::bool);                 // M68
        final Boolean b = asBool(v);
        return b == null ? defaultIsYes : b.booleanValue();
    }

    @Override
    public boolean showConfirmDialog(final String message, final String title, final String yesButtonText,
                                     final String noButtonText, final boolean defaultYes) {
        fired("showConfirmDialog");
        if (!ThreadUtil.isGameThread()) {
            return defaultYes;
        }
        final Object v = askChecked("confirm", List.of(), o -> {
            o.n("prompt", message == null ? "" : message);
            o.n("title", title == null ? "" : title);
            o.n("yesLabel", yesButtonText == null ? "Yes" : yesButtonText);
            o.n("noLabel", noButtonText == null ? "No" : noButtonText);
            o.n("defaultYes", defaultYes);
            o.nNull("card");
        }, AnswerRule::bool);                 // M68
        final Boolean b = asBool(v);
        return b == null ? defaultYes : b.booleanValue();
    }

    @Override
    public int showOptionDialog(final String message, final String title, final FSkinProp icon,
                                final List<String> options, final int defaultOption) {
        fired("showOptionDialog");
        if (!ThreadUtil.isGameThread()) {
            return defaultOption;
        }
        final List<Object> opts = options == null ? List.of() : new ArrayList<>(options);
        final Object v = askChecked("options", opts, o -> {
            o.n("prompt", message == null ? "" : message);
            o.n("title", title == null ? "" : title);
            options(o, "options", opts, 0, opts.size(), null);
            o.n("defaultIndex", defaultOption);
            o.nNull("card");                   // FSkinProp is a desktop icon enum: ignored
        }, a -> AnswerRule.index(a, opts.size()));   // M68
        final Integer i = AnswerRule.intOf(v);
        return i == null || i < 0 || i >= opts.size() ? defaultOption : i.intValue();
    }

    @Override
    public String showInputDialog(final String message, final String title, final FSkinProp icon,
                                  final String initialInput, final List<String> inputOptions,
                                  final boolean isNumeric) {
        fired("showInputDialog");
        if (!ThreadUtil.isGameThread()) {
            return null;                       // null is "cancel"; AbstractGuiGame:854 handles it
        }
        // M68 (D426): the bounds of the getInteger this is the "Other..." of, so
        // the wire says them and the answer is checked against them here, with
        // a reason -- Forge's own loop (AbstractGuiGame.getInteger) would ask
        // the same question again with neither.
        final int[] bounds = isNumeric ? integerBounds.get() : null;
        final Integer lo = bounds == null || bounds[0] == Integer.MIN_VALUE ? null : Integer.valueOf(bounds[0]);
        final Integer hi = bounds == null || bounds[1] == Integer.MAX_VALUE ? null : Integer.valueOf(bounds[1]);
        final Object v = askChecked("text", List.of(), o -> {
            o.n("prompt", message == null ? "" : message);
            o.n("title", title == null ? "" : title);
            // `initial` is a string in protocol section 5.2 and in protocol.ts,
            // and JsonOut.n(String,String) writes a JSON null for a null
            // argument -- so it defaults here the way every other string field
            // already does, rather than emitting a shape neither end declares.
            o.n("initial", initialInput == null ? "" : initialInput);
            o.key("suggestions").arr();
            if (inputOptions != null) {
                for (final String s : inputOptions) {
                    o.v(s);
                }
            }
            o.end();
            o.n("numeric", isNumeric);
            o.nInt("min", lo).nInt("max", hi);   // M68: null when not numeric or not known
        }, a -> AnswerRule.text(a, isNumeric, lo, hi));
        return v instanceof String ? (String) v : null;
    }

    @Override
    public <T> List<T> getChoices(final String message, final int min, final int max, final List<T> choices,
                                  final List<T> selected, final FSerializableFunction<T, String> display) {
        fired("getChoices");
        final List<T> source = choices == null ? List.<T>of() : choices;
        if (!ThreadUtil.isGameThread()) {
            return choicesDefault(min, source);
        }
        final List<Object> opts = new ArrayList<>(source);
        @SuppressWarnings("unchecked")
        final Function<Object, String> disp = display == null ? null : x -> display.apply((T) x);
        final Object v = askChecked("choose_list", opts, o -> {
            o.n("prompt", message == null ? "" : message);
            options(o, "options", opts, 0, opts.size(), disp);
            o.key("preselected").arr();
            if (selected != null) {
                for (final T t : selected) {
                    final int i = indexOfIdentity(opts, t);
                    if (i >= 0) {
                        o.v(i);
                    }
                }
            }
            o.end();
            o.n("min", min).n("max", max);
            // Amendment A7: AbstractGuiGame.reveal is getChoices(msg, -1, -1, items).
            // A negative min means "show these, select nothing"; without the flag
            // a reveal renders as an impossible "pick -1 cards".
            o.n("reveal", min < 0);
        }, a -> AnswerRule.picks(a, opts.size(), min, max));   // M68: ListChooser's rule
        if (min < 0) {
            return new ArrayList<>();          // a reveal: acknowledged, nothing chosen
        }
        final int[] picks = AnswerRule.intsOf(v);
        return picks == null ? choicesDefault(min, source) : Ask.pick(source, picks);
    }

    /**
     * Report 07 row 26.  {@code getChoices} must <b>never</b> return null:
     * {@code AbstractGuiGame.java:767} calls {@code isEmpty()} on it and
     * {@code :780-781} does {@code assert size()==1; get(0)}.
     */
    private static <T> List<T> choicesDefault(final int min, final List<T> choices) {
        return Ask.choicesDefault(min, choices);
    }

    @Override
    public <T> OrderResult<T> order(final String title, final String top, final int remainingObjectsMin,
                                    final int remainingObjectsMax, final List<T> sourceChoices,
                                    final List<T> destChoices, final CardView referenceCard,
                                    final boolean sideboardingMode, final boolean rememberOption) {
        fired("order");
        if (!ThreadUtil.isGameThread()) {
            return orderDefault(remainingObjectsMin, remainingObjectsMax, sourceChoices, destChoices);
        }
        // ONE option array in two halves: indices address `dest ++ source`, in
        // that order (protocol section 5.1).
        final List<Object> opts = new ArrayList<>();
        if (destChoices != null) {
            opts.addAll(destChoices);
        }
        final int destCount = opts.size();
        if (sourceChoices != null) {
            opts.addAll(sourceChoices);
        }
        final int total = opts.size();
        final Object v = askChecked("order", opts, o -> {
            o.n("prompt", title == null ? "" : title);
            o.n("destLabel", top == null ? "" : top);
            options(o, "dest", opts, 0, destCount, null);
            options(o, "source", opts, destCount, total, null);
            // Forge's remainingMin/remainingMax: how many objects may be LEFT in
            // the source box.  -1 means unconstrained.
            o.n("min", remainingObjectsMin).n("max", remainingObjectsMax);
            o.nInt("referenceCardId", referenceCard == null ? null : Integer.valueOf(referenceCard.getId()));
            o.n("sideboardMode", sideboardingMode).n("showRemember", rememberOption);
        }, a -> AnswerRule.order(a, total, remainingObjectsMin, remainingObjectsMax));   // M68: DualListBox's rule
        if (!(v instanceof Map)) {
            return orderDefault(remainingObjectsMin, remainingObjectsMax, sourceChoices, destChoices);
        }
        final Map<?, ?> m = (Map<?, ?>) v;
        final int[] picks = AnswerRule.intsOf(m.get("ordered"));
        if (picks == null) {
            return orderDefault(remainingObjectsMin, remainingObjectsMax, sourceChoices, destChoices);
        }
        @SuppressWarnings("unchecked")
        final List<T> all = (List<T>) (List<?>) opts;   // dest ++ source, as ONE array
        final List<T> ordered = Ask.ordered(all, picks);
        final Boolean remember = asBool(m.get("remember"));
        return new OrderResult<>(ordered, remember != null && remember.booleanValue());
    }

    /**
     * Report 07 section 6.7.  {@code order} must <b>never</b> return null --
     * {@code IGuiGame.java:229,232} and {@code PlayerControllerHuman.java:2317}
     * all call {@code .ordered()} unguarded -- and the naive
     * "return sourceChoices" default silently DROPS every simultaneous trigger
     * at {@code PCH:2309}, where the source list is empty and the saved order is
     * in {@code dest}.
     *
     * <p>The list half is {@link Ask#orderedDefault}, where
     * {@link AskSelfTest} can drive it; this wraps it in the
     * {@code OrderResult} Forge wants.  {@code remember} is false: the engine
     * asked and nobody answered, so nothing is remembered.
     */
    static <T> OrderResult<T> orderDefault(final int remainingMin, final int remainingMax,
                                           final List<T> source, final List<T> dest) {
        return new OrderResult<>(Ask.orderedDefault(remainingMin, remainingMax, source, dest), false);
    }

    @Override
    public GameEntityView chooseSingleEntityForEffect(final String title,
                                                      final List<? extends GameEntityView> optionList,
                                                      final DelayedReveal delayedReveal,
                                                      final boolean isOptional) {
        fired("chooseSingleEntityForEffect");
        if (!ThreadUtil.isGameThread() || optionList == null || optionList.isEmpty()) {
            return null;                       // guarded at PCH:616-618
        }
        final List<Object> opts = new ArrayList<>(optionList);
        final int min = isOptional ? 0 : 1;
        final Object v = askChecked("choose_entities", opts, o -> {
            o.n("prompt", title == null ? "" : title);
            options(o, "options", opts, 0, opts.size(), null);
            o.n("min", min).n("max", 1);
            delayedReveal(o, delayedReveal);
        }, a -> AnswerRule.picks(a, opts.size(), min, 1));   // M68: one / oneOrNone
        final int[] picks = AnswerRule.intsOf(v);
        if (picks == null) {
            // No answer.  A mandatory choice cannot be skipped (Forge's `one`
            // has no Cancel): the first option, as choose_list's default; an
            // optional one is "none".
            return isOptional ? null : optionList.get(0);
        }
        return picks.length == 0 ? null : optionList.get(picks[0]);
    }

    @Override
    public List<GameEntityView> chooseEntitiesForEffect(final String title,
                                                        final List<? extends GameEntityView> optionList,
                                                        final int min, final int max,
                                                        final DelayedReveal delayedReveal) {
        fired("chooseEntitiesForEffect");
        final List<GameEntityView> fallback = new ArrayList<>();
        if (optionList != null) {
            for (int i = 0; i < min && i < optionList.size(); i++) {
                fallback.add(optionList.get(i));
            }
        }
        if (!ThreadUtil.isGameThread() || optionList == null || optionList.isEmpty()) {
            return new ArrayList<>();
        }
        final List<Object> opts = new ArrayList<>(optionList);
        final Object v = askChecked("choose_entities", opts, o -> {
            o.n("prompt", title == null ? "" : title);
            options(o, "options", opts, 0, opts.size(), null);
            o.n("min", min).n("max", max);
            delayedReveal(o, delayedReveal);
        }, a -> AnswerRule.picks(a, opts.size(), min, max));   // M68: DualListBox(size-max, size-min)
        final int[] picks = AnswerRule.intsOf(v);
        return picks == null ? fallback : new ArrayList<GameEntityView>(Ask.pick(optionList, picks));
    }

    /**
     * The single largest legitimate reveal on the wire: all three construction
     * sites of {@code DelayedReveal} are library or opponent-hand searches.
     * Every card in it goes through the one gated function.
     */
    private void delayedReveal(final JsonOut o, final DelayedReveal dr) {
        o.key("delayedReveal");
        if (dr == null) {
            o.vNull();
            return;
        }
        o.obj();
        o.nInt("owner", dr.getOwner() == null ? null : Integer.valueOf(dr.getOwner().getId()));
        o.key("zones").arr();
        if (dr.getZone() != null) {
            for (final ZoneType zt : dr.getZone()) {
                o.v(zt.name().toLowerCase(java.util.Locale.ROOT));
            }
        }
        o.end();
        o.n("messagePrefix", dr.getMessagePrefix() == null ? "" : dr.getMessagePrefix());
        o.key("cards").arr();
        if (dr.getCards() != null) {
            for (final CardView cv : dr.getCards()) {
                if (cv != null) {
                    Snap.card(o, cv, viewer);
                }
            }
        }
        o.end();
        o.end();
    }

    @Override
    public Map<CardView, Integer> assignCombatDamage(final CardView attacker, final List<CardView> blockers,
                                                     final int damage, final GameEntityView defender,
                                                     final boolean overrideOrder, final boolean maySkip) {
        fired("assignCombatDamage");
        if (!ThreadUtil.isGameThread()) {
            return null;                       // off the game thread: Forge's own null (never reached in practice)
        }
        // Index 0 is always the DEFENDER, carrying "defender": true; the blockers
        // follow.  Index 0 marshals back to the map key null, which is what
        // PCH:305-311 accepts for the defending player.
        final List<Object> opts = new ArrayList<>();
        opts.add(defender);
        if (blockers != null) {
            opts.addAll(blockers);
        }
        // M67 / D424: THE RULE.  Forge's engine applies whatever map comes back;
        // the rule lives in its desktop dialog, VAssignCombatDamage, which the
        // wire replaced.  DamageRule is that dialog's rule, fed the same reads
        // (the attacker's hasTrample / hasDeathtouch / hasDivideDamage,
        // getDamageToKill per blocker), and an answer it refuses is never
        // applied: the ask goes out again, a new askId, with the reason.
        final boolean[] kw = Snap.assignerKeywords(attacker);
        final Integer[] lethal = new Integer[opts.size()];
        final String[] labels = new String[opts.size()];
        final int[] ruleLethal = new int[opts.size() - 1];
        for (int i = 0; i < opts.size(); i++) {
            final Object t = opts.get(i);
            if (t instanceof CardView) {
                labels[i] = Snap.label((CardView) t, viewer);
                lethal[i] = i == 0 ? null : Snap.lethal((CardView) t, kw[1]);
            } else if (t instanceof PlayerView) {
                labels[i] = ((PlayerView) t).getName() == null ? "" : ((PlayerView) t).getName();
            } else {
                labels[i] = t == null ? "" : t.getClass().getSimpleName();
            }
            if (i > 0) {
                ruleLethal[i - 1] = lethal[i] == null ? 0 : lethal[i].intValue();
            }
        }
        final DamageRule rule = DamageRule.of(damage, ruleLethal, labels, overrideOrder, kw[0], kw[2],
                defender != null);
        final Integer attackerKey = attacker == null ? null : Integer.valueOf(attacker.getId());
        String reason = null;
        while (true) {
            final String why = reason;
            final Object v = ask("assign_damage", opts, o -> {
                // Nullable ON PURPOSE, and declared so at both ends (protocol
                // section 5.2, protocol.ts `attackerId: number | null`): Forge's
                // signature allows a null attacker and this emitter cannot prove it
                // never happens, so the type says what the code can do rather than
                // what a run happened to produce.
                o.nInt("attackerId", attackerKey);
                o.n("total", damage).n("overrideOrder", overrideOrder).n("maySkip", maySkip);
                o.n("defenderAllowed", rule.defenderAllowed);   // M67
                o.n("reason", why);                             // M67: null on the first asking
                o.key("targets").arr();
                for (int i = 0; i < opts.size(); i++) {
                    final Object t = opts.get(i);
                    o.obj();
                    o.n("id", i);
                    o.n("defender", i == 0);
                    if (t instanceof CardView) {
                        final CardView cv = (CardView) t;
                        o.n("label", labels[i]);
                        o.n("kind", "card");
                        o.n("cardId", cv.getId());
                        o.nInt("lethal", lethal[i]);
                        o.key("card");
                        Snap.card(o, cv, viewer);
                    } else if (t instanceof PlayerView) {
                        final PlayerView pv = (PlayerView) t;
                        o.n("label", labels[i]);
                        o.n("kind", "player");
                        o.n("playerId", pv.getId());
                        o.nNull("lethal");
                    } else {
                        o.n("label", labels[i]);
                        o.n("kind", "other");
                        o.nNull("lethal");
                    }
                    o.end();
                }
                o.end();
            });
            final Map<Integer, Integer> m = AnswerRule.intMapOf(v);
            if (m == null && v != null) {
                // M68 (D426): an answer that is not a map of amounts is refused
                // like an illegal one -- before M68 it was a null, i.e. Skip or
                // Auto, a choice the player never made.
                damageRefusals.incrementAndGet();
                final String unreadable = AnswerRule.unreadable("an object of target id to damage, like {\"1\": 2}");
                System.err.println("ASSIGN_DAMAGE REFUSED (D426): " + clip(v) + " -- " + unreadable);
                if (closed || overEmitted || pendingConcede) {
                    damageSkips.clear();
                    return Ask.damageAssignment(blockers, rule.auto());
                }
                reason = unreadable;
                continue;
            }
            if (m == null) {
                // null (a timeout, a disconnect, a malformed answer, or the
                // seat's own null).  Forge's dialog has exactly two ways to close
                // without OK: Skip (only when maySkip: Combat re-queues this
                // attacker behind the others) and Auto.  A skip is taken once
                // per attacker until an assignment is applied, so a seat that
                // answers null to everything still ends the step; anything else
                // is Auto -- never Forge's null, which re-asks the same question
                // forever (one attacker) or NPEs (a blocker's damage).
                if (maySkip && attackerKey != null && damageSkips.add(attackerKey)) {
                    return null;
                }
                damageSkips.clear();
                return Ask.damageAssignment(blockers, rule.auto());
            }
            final String refused = rule.refusal(m);
            if (refused == null) {
                damageSkips.clear();
                return Ask.damageAssignment(blockers, m);
            }
            damageRefusals.incrementAndGet();
            System.err.println("ASSIGN_DAMAGE REFUSED (D424): " + m + " -- " + refused);
            if (closed || overEmitted || pendingConcede) {
                damageSkips.clear();
                return Ask.damageAssignment(blockers, rule.auto());   // nobody left to ask: Auto, never the illegal map
            }
            reason = refused;
        }
    }

    @Override
    public Map<Object, Integer> assignGenericAmount(final CardView effectSource,
                                                    final Map<Object, Integer> targets, final int amount,
                                                    final boolean atLeastOne, final String amountLabel) {
        fired("assignGenericAmount");
        if (!ThreadUtil.isGameThread() || targets == null) {
            return null;                       // PCH:329,358 guard with if (vResult != null)
        }
        if (amount <= 0) {
            return new HashMap<>();            // CMatchUI.assignGenericAmount: nothing to assign, no dialog
        }
        final List<Object> opts = new ArrayList<>(targets.keySet());
        // M68 (D426): VAssignGenericAmount's rule -- exactly `amount`, each
        // target at most its map value (else the total), at least 1 each with
        // atLeastOne.  Forge's engine checks none of it (chooseTargetsFor adds
        // whatever comes back), so an answer the rule refuses is never applied.
        final Integer[] caps = new Integer[opts.size()];
        final String[] amountLabels = new String[opts.size()];
        for (int i = 0; i < opts.size(); i++) {
            final Object t = opts.get(i);
            caps[i] = targets.get(t);
            amountLabels[i] = t instanceof MagicColor.Color ? ((MagicColor.Color) t).getName()
                    : t instanceof CardView ? Snap.label((CardView) t, viewer)
                    : t instanceof PlayerView ? (((PlayerView) t).getName() == null ? "" : ((PlayerView) t).getName())
                    : "";
        }
        final AnswerRule.Amounts rule = AnswerRule.Amounts.of(amount, atLeastOne, caps, amountLabels);
        final Object v = askChecked("assign_amount", opts, o -> {
            o.nInt("sourceCardId", effectSource == null ? null : Integer.valueOf(effectSource.getId()));
            o.n("total", amount).n("atLeastOne", atLeastOne);
            o.n("label", amountLabel == null ? "" : amountLabel);
            o.key("targets").arr();
            for (int i = 0; i < opts.size(); i++) {
                final Object t = opts.get(i);
                o.obj();
                o.n("id", i);
                // A key may be a GameEntityView OR a MagicColor.Color
                // ("mana of any combination of colours", IGuiGame.java:151-152).
                if (t instanceof MagicColor.Color) {
                    o.n("label", ((MagicColor.Color) t).getName()).n("kind", "color");
                } else if (t instanceof CardView) {
                    final CardView cv = (CardView) t;
                    o.n("label", Snap.label(cv, viewer)).n("kind", "entity").n("cardId", cv.getId());
                    o.key("card");
                    Snap.card(o, cv, viewer);
                } else if (t instanceof PlayerView) {
                    final PlayerView pv = (PlayerView) t;
                    o.n("label", pv.getName() == null ? "" : pv.getName())
                     .n("kind", "entity").n("playerId", pv.getId());
                } else {
                    // NOT String.valueOf(t).  A GameEntityView has only CardView
                    // and PlayerView subtypes today, so this arm is unreachable
                    // -- but it is the exact shape of the leak amendment M1
                    // closed (an engine object stringified straight onto the
                    // wire; CardView.toString() is "<zone> <name> (<id>)"), and
                    // its sibling in assignCombatDamage already writes the class
                    // name.  No String.valueOf of an engine object may reach a
                    // label; the type name is enough to render "something else".
                    o.n("label", t == null ? "" : t.getClass().getSimpleName()).n("kind", "entity");
                }
                // M68: the dialog's own bounds -- `max` its cap (the map value,
                // else the total; before M68 the raw map value, null when Forge
                // had none) and `min` 1 with atLeastOne, else 0.
                o.n("min", rule.minOf(i)).n("max", rule.maxOf(i));
                o.end();
            }
            o.end();
        }, a -> rule.refusal(AnswerRule.intMapOf(a)));
        final Map<Integer, Integer> m = AnswerRule.intMapOf(v);
        // No answer: the dialog's start (1 each with atLeastOne) and the rest in
        // order -- never Forge's null, which chooseTargetsFor unboxes (an NPE on
        // the game thread for a divided spell).  Every target is present, zeros
        // included, for the same reason.
        final Map<Integer, Integer> full = rule.fill();
        if (m != null) {
            for (final Integer k : full.keySet()) {
                full.put(k, m.getOrDefault(k, Integer.valueOf(0)));
            }
        }
        return Ask.indexedAmounts(opts, full);
    }

    /**
     * M68 (D426): {@code PlayerControllerHuman.sideboard}'s two bounds, read the
     * way it reads them: {@code min(|main|, format main minimum)} and the format's
     * sideboard maximum (none: the whole pool), from the match's game type --
     * or {@code {null, null}} when Forge does not enforce deck legality
     * ({@code FPref.ENFORCE_DECK_LEGALITY} off), where it takes any size.
     */
    private Integer[] sideboardBounds(final int mainSize, final int sideSize) {
        try {
            if (!FModel.getPreferences().getPrefBoolean(ForgePreferences.FPref.ENFORCE_DECK_LEGALITY)) {
                return new Integer[] { null, null };
            }
            final GameType ruled = hosted == null || hosted.getMatch() == null
                    || hosted.getMatch().getRules() == null ? null : hosted.getMatch().getRules().getGameType();
            final GameType type = ruled == null ? GameType.Constructed : ruled;
            final DeckFormat format = type.getDeckFormat();
            final Range<Integer> main = format.getMainRange();
            final Range<Integer> side = format.getSideRange();
            final int mainMin = Math.min(mainSize, main == null ? 0 : main.getMinimum().intValue());
            final int sideMax = side == null ? mainSize + sideSize : side.getMaximum().intValue();
            return new Integer[] { Integer.valueOf(mainMin), Integer.valueOf(sideMax) };
        } catch (final RuntimeException e) {
            System.err.println("SIDEBOARD BOUNDS UNKNOWN (only membership is checked): " + e);
            return new Integer[] { null, null };
        }
    }

    /**
     * M68 (D426): Forge's own {@code getInteger}, run with its bounds noted for
     * the game thread, so the {@code showInputDialog} its "Other..." branch
     * raises can put them on the wire and check the answer against them
     * ({@link #showInputDialog}).  The logic is the superclass's, unchanged.
     */
    @Override
    public Integer getInteger(final String message, final int min, final int max, final int cutoff) {
        final int[] outer = integerBounds.get();
        integerBounds.set(new int[] { min, max });
        try {
            return super.getInteger(message, min, max, cutoff);
        } finally {
            if (outer == null) {
                integerBounds.remove();
            } else {
                integerBounds.set(outer);
            }
        }
    }

    @Override
    public List<CardView> manipulateCardList(final String title, final Iterable<CardView> cards,
                                             final Iterable<CardView> manipulable, final boolean toTop,
                                             final boolean toBottom, final boolean toAnywhere) {
        fired("manipulateCardList");
        final List<CardView> all = new ArrayList<>();
        if (cards != null) {
            for (final CardView cv : cards) {
                all.add(cv);
            }
        }
        if (!ThreadUtil.isGameThread()) {
            return all;                        // PCH:986 indexes the result: NEVER null
        }
        final List<Object> opts = new ArrayList<>(all);
        final Set<Integer> canMove = new LinkedHashSet<>();
        if (manipulable != null) {
            for (final CardView cv : manipulable) {
                final int i = indexOfIdentity(opts, cv);
                if (i >= 0) {
                    canMove.add(Integer.valueOf(i));
                }
            }
        }
        final Object v = askChecked("manipulate_list", opts, o -> {
            o.n("prompt", title == null ? "" : title);
            options(o, "cards", opts, 0, opts.size(), null);
            o.key("manipulable").arr();
            for (final Integer i : canMove) {
                o.v(i.intValue());
            }
            o.end();
            o.n("toTop", toTop).n("toBottom", toBottom).n("toAnywhere", toAnywhere);
        }, a -> AnswerRule.reorder(a, opts.size(), canMove));   // M68: only the offered cards move
        // A wrong length, a duplicate or an out-of-range index is the input
        // list unchanged -- PCH:986 indexes the result, so this one is never
        // null and never short (Ask.reorder, driven by AskSelfTest).
        return Ask.reorder(all, AnswerRule.intsOf(v));
    }

    @Override
    public List<PaperCard> sideboard(final CardPool sideboard, final CardPool main, final String message) {
        fired("sideboard");
        if (!ThreadUtil.isGameThread()) {
            return new ArrayList<>();
        }
        final List<PaperCard> mainList = main == null ? List.of() : main.toFlatList();
        final List<PaperCard> sideList = sideboard == null ? List.of() : sideboard.toFlatList();
        final List<Object> opts = new ArrayList<>(mainList);
        final int mainCount = opts.size();
        opts.addAll(sideList);
        // M68 (D426): DualListBox only moves cards between the two lists, so
        // the new main deck is distinct indices into main ++ side; and Forge's
        // own loop (PlayerControllerHuman.sideboard, under ENFORCE_DECK_LEGALITY)
        // wants at least min(|main|, the format's minimum) in the main deck and
        // at most the format's sideboard maximum left over -- the same bounds,
        // read the same way, on the wire and checked here with a reason.
        final Integer[] bounds = sideboardBounds(mainList.size(), sideList.size());
        final Object v = askChecked("sideboard", opts, o -> {
            o.n("prompt", message == null ? "" : message);
            options(o, "main", opts, 0, mainCount, null);
            options(o, "side", opts, mainCount, opts.size(), null);
            o.nInt("mainMin", bounds[0]).nInt("sideMax", bounds[1]);   // M68
        }, a -> AnswerRule.sideboard(a, mainCount, opts.size() - mainCount, bounds[0], bounds[1]));
        // The new main deck, as indices into `main ++ side` (section 5.1); null
        // is "no sideboarding", which PCH:276 tolerates.
        final List<PaperCard> out = new ArrayList<>();
        for (final Object o : Ask.sideboardMain(opts, AnswerRule.intsOf(v))) {
            if (o instanceof PaperCard) {
                out.add((PaperCard) o);
            }
        }
        return out;
    }

    // ==================================================================
    // 8. The inbound path -- acts and answers (report 07 section 9)
    // ==================================================================

    @Override
    public void onAct(final String action, final Map<String, Object> body) {
        Transport.assertNotGameThread("Transport.Inbound.onAct");
        Transport.assertNotEdt("Transport.Inbound.onAct");
        logC2s("act", actBody(action, body));
        // D136 / D22: the input generation this act ARRIVED under.  An act that
        // writes the engine directly (undo, useMana) is applied only if the input
        // is still the one it was sent against when its turn on the EDT comes.
        final long genAtArrival = inputGen.get();
        // Dispatch on the virtual EDT, exactly as desktop Forge does:
        // InputBase.finished is a plain non-volatile field written by stop() via
        // invokeInEdtNowOrLater and read by selectCard/selectButtonOk, and
        // desktop is safe only because both ends are the EDT.  It also serialises
        // clicks against prompt rendering for free.
        FThreads.invokeInEdtNowOrLater(() -> {
            try {
                applyAct(action, body, genAtArrival);
            } catch (final RuntimeException e) {
                // Protocol section 2.2: the server tolerates ANY act at any time,
                // including one that is now meaningless.  Drop it with a notice;
                // never crash, never block.
                System.err.println("ACT FAILED " + action + ": " + e);
                e.printStackTrace();           // the message alone is never enough to fix one
                notice("warn", "Action failed", action + ": " + e);
            }
        });
    }

    private void applyAct(final String action, final Map<String, Object> body, final long genAtArrival) {
        if (!ready || !inputSeen) {
            // Typed ahead of the game: there is no controller and no board yet.
            if ("concede".equals(action)) {
                // The one act that still means something: the player wants out
                // before the game has begun.  End the session rather than
                // conceding into Forge's setup, which crashes it.
                System.err.println("CONCEDE BEFORE START: ending the session");
                // D114: Forge never reaches its own game-over on this path, so
                // no GameEventGameFinished is coming for a newGame to wait on;
                // one after this `over` is applied at once, as it always was.
                engineFinished = true;
                emitOver();
                return;
            }
            System.err.println("ACT BEFORE START dropped: " + action);
            notice("warn", "Not yet", "the game has not asked for anything yet");
            return;
        }
        final IGameController c = controller();
        if (c == null) {
            notice("warn", "No controller", "the game has no controller for this seat yet");
            return;
        }
        switch (action) {
        case "clickCard": {
            final CardView cv = cardIndex.get(asInt(body.get("cardId")));
            if (cv == null) {
                notice("warn", "Unknown card", "card " + body.get("cardId") + " is not in the last snapshot");
                return;
            }
            if (!c.selectCard(cv, null, null)) {
                // Forge's own answer for "that click did nothing".  The
                // ITriggerEvent argument is a desktop mouse event; null is what
                // Forge's remote client sends for exactly this reason.
                // Named only when the viewer may see it: the label was gated on
                // the game thread with the frame (hard rules 3 and 8).
                notice("warn", "Not selectable", Snap.noticeName(cv.getId(),
                        labelIndex.get(Integer.valueOf(cv.getId()))) + " cannot be selected now");
            }
            break;
        }
        case "clickPlayer": {
            final PlayerView pv = playerIndex.get(asInt(body.get("playerId")));
            if (pv == null) {
                notice("warn", "Unknown player", String.valueOf(body.get("playerId")));
                return;
            }
            c.selectPlayer(pv, null);
            break;
        }
        case "clickAbility": {
            final SpellAbilityView sav = abilityIndex.get(asInt(body.get("abilityId")));
            if (sav == null) {
                notice("warn", "Unknown ability", String.valueOf(body.get("abilityId")));
                return;
            }
            c.selectAbility(sav);
            break;
        }
        case "buttonOk":
            pressOk(c, c::selectButtonOk);     // D136 condition 6
            break;
        case "buttonCancel":
            if (cancelUndoes(c)) {
                // D553: the button read "Undo (n)" (manaUndoCancelLabel) -- 2.0.14's
                // onCancel undid first; the same guarded path as act: undo.
                if (notNow("undo", c, genAtArrival, undosNotNow)) {
                    return;
                }
                manaUndo((PlayerControllerHuman) c);
                undosApplied.incrementAndGet();
                refreshState();
                break;
            }
            c.selectButtonCancel();
            break;
        case "passPriority":
            pressOk(c, () -> passPriority(c)); // genuinely distinct from buttonOk; D136 condition 6
            break;
        case "useMana": {
            final Object col = body.get("color");
            if (col == null) {
                notice("warn", "useMana", "no colour given");
                return;
            }
            // D136: ManaPool.tryPayCostWithColor, from the EDT, checking neither
            // InputBase.finished nor InputPayMana.locked -- a write, so the engine
            // must be quiet on this seat.
            if (notNow("useMana", c, genAtArrival, useManaNotNow)) {
                return;
            }
            c.useMana(MagicColor.fromName(String.valueOf(col)));
            break;
        }
        case "undo":
            // D136: MagicStack.undo(), from the EDT, consulting no input at all --
            // the write that raced Game-0's clearUndoStack.  Applied only while the
            // engine is parked on this seat and nothing else is running; otherwise
            // `notice {title:"Not now"}` and the engine is not touched.
            if (notNow("undo", c, genAtArrival, undosNotNow)) {
                return;
            }
            if (c instanceof PlayerControllerHuman) {
                // D553: 2.0.14's tryUndoLastAction, self-gated on its canUndoLastAction
                manaUndo((PlayerControllerHuman) c);
            }
            undosApplied.incrementAndGet();
            refreshState();
            break;
        case "alphaStrike":
            c.alphaStrike();
            break;
        case "nextGame":
        case "newGame":
            if (table != null) {
                // M59: a game between two people is one game (best of three is not built).
                notice("warn", "No next game", "a game with a friend is one game; start another from the room");
                return;
            }
            if ("nextGame".equals(action)) {
                // The M3 spelling of newGame {mode:"continue"} (protocol 2.2).
                newGame(c, "continue");
            } else {
                newGame(c, body.get("mode") == null ? "continue" : String.valueOf(body.get("mode")));
            }
            break;
        case "claimWin": {
            // M59 (D403): the opponent has been away past the grace period.
            final Table t = table;
            if (t == null) {
                notice("warn", "Unknown act", action);
                return;
            }
            t.claimWin(this);
            break;
        }
        case "concede":
            if (table != null) {
                table.conceded(this);          // D406: the result names the loser even without an outcome
            }
            concede(c);                        // D136: at once when quiet, else outcome now and the rest later
            break;
        case "setPhaseStop": {
            final Object phase = body.get("phase");
            final Boolean stop = asBool(body.get("stop"));
            if (phase == null || stop == null) {
                notice("warn", "setPhaseStop", "needs {phase, turn, stop}");
                return;
            }
            // Protocol amendment M33: the act names a TURN, relative to this
            // seat -- a seat may only change its own stops, and "own"/"opp" is
            // the same word state.players[].phaseStops uses.  The M3-era
            // {playerId, ...} spelling is still accepted, because the server
            // tolerates any act and nothing is served by breaking one.
            final Object turn = body.get("turn");
            final Integer pid = asInt(body.get("playerId"));
            if (turn == null && pid == null) {
                notice("warn", "setPhaseStop", "needs a turn (\"own\"|\"opp\") or a playerId");
                return;
            }
            phaseStopsSet.incrementAndGet();
            setPhaseStop(turn == null ? null : String.valueOf(turn), pid,
                    String.valueOf(phase), stop.booleanValue());
            refreshState();
            break;
        }
        case "yieldTo":
            yieldsTo.incrementAndGet();
            yieldTo(c, body);
            refreshState();
            break;
        case "setYield":
            setYield(c, body);
            refreshState();
            break;
        case "resync":
            // reEmitInput, NOT onResync: we are on mtg-table-EDT here (onAct
            // dispatches through FThreads.invokeInEdtNowOrLater) and onResync
            // now asserts it is not.  This act is already in the log as an
            // `act`, so it needs no second c2s line either.
            reEmitInput();
            break;
        default:
            notice("warn", "Unknown act", action);
        }
    }

    /**
     * <b>Never {@code AbstractGuiGame.concede()}</b> -- that runs a nested
     * {@code showConfirmDialog} (AbstractGuiGame.java:460) from the click thread,
     * where R2 forbids blocking.  Forge's own answer is the original controllers.
     */
    private void concedeAll() {
        for (final IGameController c : getOriginalGameControllers()) {
            c.concede();
        }
    }

    /**
     * <b>Decision D136.</b>  {@code PlayerControllerHuman.concede()} is two
     * things: {@code Player.concede()} -- the outcome, one field
     * ({@code PlayerStatistics.outcome}) -- and then
     * {@code GameAction.checkGameOverCondition()} on the calling thread, which
     * walks the player list and removes the loser.  From the EDT while
     * {@code Game-0} runs, that walk met {@code Game-0}'s own
     * ({@code Game.copyLastState}, {@code checkGameOverCondition}) and threw
     * {@code ConcurrentModificationException} -- an engine crash, measured in
     * D136's natural-timing sweep.
     *
     * <p>So: when the engine is quiet on this seat ({@link ActGuard}, the act's
     * own generation aside -- a concede is not a decision about a board) the
     * concede is applied whole, as before.  Otherwise only the outcome is written,
     * and the game ends where every other game ends: {@code Game-0}'s next
     * state-based check ({@code checkStateEffects} &rarr;
     * {@code checkGameOverCondition} &rarr; {@code Player.checkLoseCondition}),
     * on its own thread.  Any ask it is parked in is answered with its default so
     * it can get there, and it is asked nothing more; if it parks on this seat
     * first, {@link #retryConcede} applies the rest.  A concede is never
     * refused: the player wants out.
     */
    private void concede(final IGameController c) {
        final String why = quietForConcede(c);
        if (why == null || TEST_UNGUARDED_ACTS) {
            pendingConcede = false;
            concedesNow.incrementAndGet();
            concedeAll();
            return;
        }
        concedesDeferred.incrementAndGet();
        pendingConcede = true;
        for (final IGameController oc : getOriginalGameControllers()) {
            if (oc instanceof PlayerControllerHuman) {
                final Player p = ((PlayerControllerHuman) oc).getPlayer();
                if (p != null) {
                    p.concede();               // the outcome field and nothing else
                }
            }
        }
        int answered = pool.resolveAll();
        final WireGuiGame peer = table == null ? null : table.peer(this);
        if (peer != null) {
            // M59: in a game between two people the engine may be parked on the
            // OTHER seat's ask; answering it with its default lets Game-0 reach
            // the state-based check that ends the game this seat has conceded.
            answered += peer.pool.resolveAll();
        }
        System.err.println("CONCEDE DEFERRED: the engine is not quiet on this seat -- " + why + "; the outcome "
                + "is written and Game-0's own state-based check ends the game" + (answered > 0 ? " (" + answered
                + " parked ask(s) answered with their default)" : "") + " (D136)");
        concedeRetries.set(0);
        if (concedeRetryPosted.compareAndSet(false, true)) {
            FThreads.delayInEDT(CONCEDE_RETRY_MS, this::retryConcede);
        }
    }

    /**
     * EDT.  Finish a deferred {@link #concede} once the engine is quiet on this
     * seat -- which it is only if {@code Game-0} parked here before its own
     * state-based check ended the game.  Posted by every engine {@code input}
     * while a concede is pending, and polled every {@value #CONCEDE_RETRY_MS} ms
     * through Forge's own delayed-EDT facility ({@code FThreads.delayInEDT}: the
     * {@code Delayed} scheduler posts back to this EDT), so no thread of ours is
     * named and none waits: the poll is what finishes a concede whose last input
     * arrived while {@code Game-0} was still between {@code setInput} and
     * parking.
     */
    private void retryConcede() {
        concedeRetryPosted.set(false);
        if (!pendingConcede || overEmitted || closed) {
            return;
        }
        final IGameController c = controller();
        if (c != null && quietForConcede(c) == null) {
            pendingConcede = false;
            System.err.println("CONCEDE COMPLETED: the engine parked on this seat before it ended the game (D136)");
            concedeAll();
            return;
        }
        if (concedeRetries.incrementAndGet() > CONCEDE_RETRY_LIMIT) {
            if (concedeRetries.get() == CONCEDE_RETRY_LIMIT + 1) {
                errors.incrementAndGet();
                System.err.println("CONCEDE STILL PENDING after " + (CONCEDE_RETRY_LIMIT * CONCEDE_RETRY_MS / 1000)
                        + " s: the engine neither ended the game nor parked on this seat; the next engine input "
                        + "tries again (D136)");
            }
            return;
        }
        if (concedeRetryPosted.compareAndSet(false, true)) {
            FThreads.delayInEDT(CONCEDE_RETRY_MS, this::retryConcede);
        }
    }

    /**
     * D136's question for a concede: null when it may be applied whole now.  In a
     * game between two people (M59) the engine parked on the OTHER seat's input
     * is as quiet as one parked on this seat's -- {@code Game-0} is inside that
     * seat's {@code showAndWait()} -- so the peer's own facts are asked too, with
     * this seat's hops still counted.
     */
    private String quietForConcede(final IGameController c) {
        final String why = ActGuard.whyNotNow(engineFacts(c, inputGen.get()));
        if (why == null || table == null || hopsInFlight.get() > 0) {
            return why;
        }
        final WireGuiGame peer = table.peer(this);
        if (peer == null) {
            return why;
        }
        final IGameController pc = peer.controller();
        if (pc != null && ActGuard.whyNotNow(peer.engineFacts(pc, peer.inputGen.get())) == null) {
            return null;
        }
        return why;
    }

    /**
     * Flip one bit in our own stop map, and tell the controller (report 11
     * section 3.3).
     *
     * <p>The map is what {@link #isUiSetToSkipPhase} answers from, and that is
     * the whole of the feature for a local seat:
     * {@code PlayerControllerHuman.isUiSetToSkipPhase} consults
     * {@code YieldController} only {@code if (isRemoteClient())} and we are not
     * one (asserted in the constructor).  The {@code SkipPhase} update is sent
     * anyway, because it costs one line and it buys Forge's own
     * {@code applyYieldUpdate -> tryAutoPassNow()}: turning a stop <b>off</b>
     * while the game is parked on an {@code InputPassPriority} presses pass
     * immediately, instead of doing nothing until the next priority pass.
     *
     * @param turn {@code "own"} / {@code "opp"} (amendment M33), or null when
     *             the caller named a {@code playerId} instead
     */
    private void setPhaseStop(final String turn, final Integer playerId, final String phaseName,
                              final boolean stop) {
        final PhaseType phase;
        try {
            phase = PhaseType.valueOf(phaseName);
        } catch (final IllegalArgumentException e) {
            notice("warn", "setPhaseStop", "unknown phase " + phaseName);
            return;
        }
        if (phase == PhaseType.UNTAP) {
            // No preference, no priority pass: neither stoppable nor skippable.
            notice("warn", "setPhaseStop", "UNTAP has no priority pass and cannot be a stop");
            return;
        }
        final List<Integer> targets = new ArrayList<>();
        if (turn != null) {
            final PlayerView me = viewer;
            final int mine = me == null ? -1 : me.getId();
            if ("own".equals(turn)) {
                targets.add(Integer.valueOf(mine));
            } else if ("opp".equals(turn)) {
                for (final Integer id : seatIds) {
                    if (id.intValue() != mine) {
                        targets.add(id);
                    }
                }
                if (targets.isEmpty()) {
                    // openView seeds seatIds, so this is "before the game
                    // exists" and never "a game with one player".  Say it
                    // rather than dropping the act silently.
                    notice("warn", "setPhaseStop", "no opponent seat yet");
                    return;
                }
            } else {
                notice("warn", "setPhaseStop", "turn must be \"own\" or \"opp\", got " + turn);
                return;
            }
        } else {
            targets.add(playerId);
        }
        for (final Integer id : targets) {
            final EnumSet<PhaseType> set = skips.computeIfAbsent(
                    id, k -> EnumSet.noneOf(PhaseType.class));
            // We store SKIPS; a "stop" is the absence of one.
            if (stop) {
                set.remove(phase);
            } else {
                set.add(phase);
            }
            pushSkipPhase(id.intValue(), phase, !stop);
        }
    }

    /**
     * Mirror one stop bit to the controller as Forge's own
     * {@code NetworkGuiGame.pushSkipPhaseToControllers} does.  Harmless when the
     * game is not parked on a priority prompt; the point is that it is <b>not</b>
     * harmless when it is.
     */
    private void pushSkipPhase(final int playerId, final PhaseType phase, final boolean skip) {
        final IGameController c = controller();
        PlayerView pv = playerIndex.get(Integer.valueOf(playerId));
        if (pv == null && viewer != null && viewer.getId() == playerId) {
            // playerIndex is built on the game thread with the first snapshot,
            // and a client may set a stop before one exists -- a browser does,
            // from the hello_ok handler.  The map is already updated either way;
            // this is only the mirror to the controller.
            pv = viewer;
        }
        if (c == null || pv == null) {
            return;
        }
        try {
            c.sendYieldUpdate(new forge.gamemodes.match.YieldUpdate.SkipPhase(pv, phase, skip));
        } catch (final RuntimeException e) {
            System.err.println("SKIPPHASE PUSH FAILED: " + e);
        }
    }

    /**
     * {@code act: newGame {mode}} -- protocol amendment M38, report 11 section
     * 8.2.
     *
     * <p>We are on the EDT, which is where {@code HostedMatch.addNextGameDecision}
     * dispatches {@code continueMatch()} / {@code restartMatch()}, so the whole
     * teardown-and-restart runs inline inside this act: by the time it returns,
     * {@link #openView} has emitted the next game's {@code hello_ok}.
     *
     * <p><b>Unless Forge has not finished the game yet</b> (decision D114,
     * amendment M45): {@code over} goes out at the outcome, and an act that
     * answers it at once can arrive while the game thread is still winding the
     * game down.  Such an act is QUEUED -- one of them; a second is dropped --
     * and {@link #engineFinished} applies it the moment Forge has finished, so the
     * client sees the same thing a little later: the next game's
     * {@code hello_ok}.  There is no refusal to send: {@code emit} drops every
     * non-{@code over} frame between games (protocol section 8.4).
     *
     * <p>It is the one act deliberately <b>absent from the frame log</b>:
     * {@code over} is the terminal frame of a file (protocol section 8.4) and an
     * act written after it would take that place.  The server prints it on
     * stderr instead, and the next game's log opens with its own header.
     */
    private void newGame(final IGameController c, final String mode) {
        if (!overEmitted) {
            notice("warn", "newGame", "the game is still running");
            return;
        }
        NextGameDecision decision;
        if ("restart".equals(mode) || "new".equals(mode)) {
            decision = NextGameDecision.NEW;
        } else if ("continue".equals(mode)) {
            decision = NextGameDecision.CONTINUE;
        } else {
            // A notice would be dropped here -- `emit` refuses every non-`over`
            // frame once `over` has gone out (protocol section 8.4), which is
            // also why the two corrections below are corrections and not
            // refusals: between games there is no channel to say "no" on.
            System.err.println("NEW GAME with an unknown mode " + mode + ", reading it as "
                    + "\"continue\" (protocol section 2.2)");
            decision = NextGameDecision.CONTINUE;
        }
        if (decision == NextGameDecision.CONTINUE && matchOver) {
            // `continueMatch()` on a finished match would start a game the Match
            // does not think exists.  The client asked for another game and a
            // fresh match is the only thing that can be one, so give it that
            // rather than dead-ending on a mode the client could only have got
            // right by reading `over.matchOver` first.
            System.err.println("NEW GAME continue after matchOver: reading it as \"restart\", "
                    + "which is the only mode that can produce another game");
            decision = NextGameDecision.NEW;
        }
        if (!engineFinished) {
            if (queuedNewGame != null) {
                System.err.println("NEW GAME mode=" + mode + " dropped: one is already queued for "
                        + gameId + " (D114)");
                return;
            }
            final NextGameDecision queued = decision;
            System.err.println("NEW GAME QUEUED mode=" + mode + " (" + queued + ") after " + gameId
                    + ": Forge has not finished that game yet (D114, protocol amendment M45)");
            newGamesRequested.incrementAndGet();
            queuedNewGame = () -> applyNewGame(c, mode, queued);
            return;
        }
        newGamesRequested.incrementAndGet();
        applyNewGame(c, mode, decision);
    }

    /** EDT.  Hand Forge the next-game decision; the restart runs inline, ending in {@link #openView}. */
    private void applyNewGame(final IGameController c, final String mode, final NextGameDecision decision) {
        System.err.println("NEW GAME REQUESTED mode=" + mode + " (" + decision + ") after "
                + gameId);
        c.nextGameDecision(decision);
    }

    /** True while an early {@code act: newGame} waits for Forge to finish the game (D114). */
    public boolean newGameQueued() {
        return queuedNewGame != null;
    }

    /**
     * {@code act: yieldTo {kind, phase?, turn?}} -- report 11 section 4.
     *
     * <p>Three different engine mechanisms behind one act, all of them reached
     * through {@code IGameController.sendYieldUpdate} and all of them cancelled
     * by the same {@code buttonCancel}: {@code InputLockUI} labels Cancel while
     * a yield runs and its {@code selectButtonCancel()} is
     * {@code clearActiveYieldAndDispatch()}.  There is no {@code cancelYield}
     * act and there must not be one.
     */
    private void yieldTo(final IGameController c, final Map<String, Object> body) {
        final PlayerView me = viewer;
        if (me == null) {
            return;
        }
        final String kind = body.get("kind") == null ? "" : String.valueOf(body.get("kind"));
        if (YIELD_KINDS.contains(kind)) {
            endStepYield = null;               // M64: every yield replaces the one before (Forge: one at a time)
        }
        switch (kind) {
        case "endStepOrOpponent":
            yieldToEndStepOrOpponent(c);
            break;
        case "endOfTurn":
            // Forge's own two-line helper, copied by call and not by body.
            forge.gamemodes.match.YieldController.endTurn(c, me);
            break;
        case "stack":
            c.sendYieldUpdate(new forge.gamemodes.match.YieldUpdate.StackYield(me, true, true));
            break;
        case "marker": {
            final Object phaseName = body.get("phase");
            if (phaseName == null) {
                notice("warn", "yieldTo", "kind \"marker\" needs a phase");
                return;
            }
            final PhaseType phase;
            try {
                phase = PhaseType.valueOf(String.valueOf(phaseName));
            } catch (final IllegalArgumentException e) {
                notice("warn", "yieldTo", "unknown phase " + phaseName);
                return;
            }
            // Whose phase cell: the viewer's own (pass to MY next upkeep) or the
            // opponent's (pass to their end step).  `turn` mirrors setPhaseStop;
            // a playerId is accepted for the same reason it is there.
            final PlayerView owner = markerOwner(body);
            if (owner == null) {
                notice("warn", "yieldTo", "no such player for the marker");
                return;
            }
            // AbstractGuiGame.handleYieldMarkerToggle is protected final and
            // does the whole dance: same cell twice clears the marker, the
            // at-or-past test is taken BEFORE the cell is un-skipped, and only
            // then is the marker set.  Our runnable is its "make this phase a
            // stop" step -- a marker on a phase we skip could never fire.
            handleYieldMarkerToggle(owner, phase, () -> {
                final EnumSet<PhaseType> set = skips.computeIfAbsent(
                        Integer.valueOf(owner.getId()), k -> EnumSet.noneOf(PhaseType.class));
                set.remove(phase);
                pushSkipPhase(owner.getId(), phase, false);
            });
            break;
        }
        default:
            notice("warn", "yieldTo", "kind must be endOfTurn|marker|stack|endStepOrOpponent, got " + kind);
        }
    }

    /** The {@code yieldTo} kinds this bridge takes. */
    private static final Set<String> YIELD_KINDS = Set.of("endOfTurn", "marker", "stack", "endStepOrOpponent");

    /**
     * <b>Amendment M64, decision D421: {@code yieldTo {kind:"endStepOrOpponent"}}.</b>
     * Pass priority until an opponent acts or the current turn's end step,
     * whichever comes first.  The passing is Forge's own: a yield marker at the
     * turn player's {@code END_OF_TURN} ({@code YieldUpdate.SetMarker}, the
     * mechanism of {@code kind:"marker"}), so Forge's prompt says "Yielding
     * until ..." and its Cancel ends it like every yield.  What ends it early is
     * ours, in {@link EndStepWatcher}, and does not depend on Forge's yield
     * preferences.  Refused in the end step and the cleanup step, where "the
     * current turn's end step" has already begun: the next one would be a whole
     * turn away, and passing through the seat's own turn is not what the act
     * asks.  EDT (an act).
     */
    private void yieldToEndStepOrOpponent(final IGameController c) {
        final HostedMatch h = hosted;
        final forge.game.Game game = h == null ? null : h.getGame();
        if (game == null) {
            notice("warn", "yieldTo", "no game is running");
            return;
        }
        final forge.game.phase.PhaseHandler ph = game.getPhaseHandler();
        final Player turnPlayer = ph.getPlayerTurn();
        final PhaseType now = ph.getPhase();
        if (turnPlayer == null || now == null) {
            notice("warn", "yieldTo", "no turn has begun yet");
            return;
        }
        if (now == PhaseType.END_OF_TURN || now == PhaseType.CLEANUP) {
            notice("warn", "yieldTo", "the end step has already begun: pass priority instead");
            return;
        }
        final PlayerView owner = playerIndex.get(Integer.valueOf(turnPlayer.getId()));
        if (owner == null) {
            notice("warn", "yieldTo", "no such player for the end step");
            return;
        }
        // Set BEFORE the marker: sending it passes priority (tryAutoPassNow),
        // and from then on the game thread may reach EndStepWatcher at any time.
        final EndStepYield e = new EndStepYield(owner.getId(), ph.getTurn());
        endStepYield = e;
        System.err.println("YIELD endStepOrOpponent: to player " + e.ownerId() + "'s end step of turn " + e.turn()
                + ", or the first thing an opponent puts on the stack or an attack on this seat (M64, D421)");
        c.sendYieldUpdate(new forge.gamemodes.match.YieldUpdate.SetMarker(owner, PhaseType.END_OF_TURN, false));
    }

    /** M64: is this yield still the one Forge is running -- its marker, at that end step? */
    private static boolean endStepYieldRunning(final EndStepYield e, final forge.gamemodes.match.YieldController y) {
        final forge.gamemodes.match.YieldMarker m = y.getAutoPassUntilMarker();
        return m != null && m.getPhase() == PhaseType.END_OF_TURN && m.getPhaseOwner() != null
                && m.getPhaseOwner().getId() == e.ownerId();
    }

    /**
     * <b>M64 (D421): what ends a yield to "an opponent acts or the end step".</b>
     * On the game's own event bus, so on the game thread at the event itself --
     * the cast, the attack, the step -- and before the seat is next offered
     * priority (Guava dispatches synchronously on the posting thread, as for
     * {@link OutcomeWatcher}).  Ending it is
     * {@code YieldController.clearActiveYieldAndDispatch()}, the call Forge's
     * own yield interrupts make from the same thread.  Ended by:
     * <ul>
     *   <li>an item an opponent controls going on the stack: a spell cast, an
     *       ability activated, a trigger ({@code GameEventSpellAbilityCast} is
     *       fired by {@code MagicStack.add} for every one; its activating
     *       player is the controller);</li>
     *   <li>an opponent declaring attackers at this seat or a permanent it
     *       controls ({@code GameEventAttackersDeclared});</li>
     *   <li>the turn's end step beginning ({@code GameEventTurnPhase}) -- and
     *       then the seat is stopped there, see {@link #endStepStop};</li>
     *   <li>a later turn beginning, should an effect end the turn before its
     *       end step.</li>
     * </ul>
     * Cancel, another {@code yieldTo} and the end of the game end it too: each
     * takes Forge's marker away, and a yield whose marker is gone is over.
     */
    private final class EndStepWatcher {
        @Subscribe
        public void receive(final GameEvent ev) {
            if (ev instanceof GameEventTurnPhase && endStepStop != null) {
                endStepStop = null;            // the end step it was for is over (set again below if this is it)
            }
            final EndStepYield e = endStepYield;
            if (e == null) {
                return;
            }
            final IGameController c = controller();
            final forge.gamemodes.match.YieldController y = c == null ? null : c.getYieldController();
            if (y == null || !endStepYieldRunning(e, y)) {
                // Cancelled, replaced, or ended a moment ago by Forge's own
                // yield interrupt on this same event (FControlGameEventHandler
                // is subscribed before us; with Forge's defaults it ends every
                // yield on an opponent's spell and on an attack on the seat).
                endStepYield = null;
                System.err.println("YIELD endStepOrOpponent OVER: Forge's marker is gone (Cancel, another yield, "
                        + "or Forge's own interrupt on " + ev.getClass().getSimpleName() + ") (M64, D421)");
                return;
            }
            final PlayerView me = viewer;
            final int myId = me == null ? Integer.MIN_VALUE : me.getId();
            String why = null;
            if (ev instanceof GameEventSpellAbilityCast sc) {
                final PlayerView who = sc.si() == null ? null : sc.si().getActivatingPlayer();
                if (who != null && who.getId() != myId) {
                    why = "player " + who.getId() + " put an item on the stack";
                }
            } else if (ev instanceof GameEventAttackersDeclared ad) {
                if (ad.player() != null && ad.player().getId() != myId && attacksSeat(myId)) {
                    why = "player " + ad.player().getId() + " attacked this seat";
                }
            } else if (ev instanceof GameEventTurnPhase tp) {
                if (tp.phase() == PhaseType.END_OF_TURN && tp.playerTurn() != null
                        && tp.playerTurn().getId() == e.ownerId() && currentTurn() == e.turn()) {
                    endStepStop = e;
                    why = "the end step began";
                }
            } else if (ev instanceof GameEventTurnBegan tb) {
                if (tb.turnNumber() > e.turn()) {
                    why = "turn " + e.turn() + " ended without an end step";
                }
            }
            if (why != null) {
                endStepYield = null;
                endStepYieldsEnded.incrementAndGet();
                System.err.println("YIELD endStepOrOpponent ENDED: " + why + " (M64, D421)");
                y.clearActiveYieldAndDispatch();
            }
        }
    }

    /** M64.  Game thread.  Does the declared attack include this seat or a permanent it controls? */
    private boolean attacksSeat(final int myId) {
        final HostedMatch h = hosted;
        final forge.game.combat.Combat combat = h == null || h.getGame() == null ? null : h.getGame().getCombat();
        if (combat == null) {
            return false;
        }
        for (final forge.game.GameEntity d : combat.getDefenders()) {
            final boolean mine = d instanceof Player p ? p.getId() == myId
                    : d instanceof forge.game.card.Card pw && pw.getController() != null
                      && pw.getController().getId() == myId;
            if (mine && !combat.getAttackersOf(d).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /** M64.  Game thread: {@code PhaseHandler.getTurn()}, the number {@code state.turn} carries. */
    private int currentTurn() {
        final HostedMatch h = hosted;
        return h == null || h.getGame() == null ? -1 : h.getGame().getPhaseHandler().getTurn();
    }

    /** Which phase cell a {@code yieldTo {kind:"marker"}} means; the viewer by default. */
    private PlayerView markerOwner(final Map<String, Object> body) {
        final PlayerView me = viewer;
        final Integer pid = asInt(body.get("playerId"));
        if (pid != null) {
            return playerIndex.get(pid);
        }
        final Object turn = body.get("turn");
        if (turn != null && "opp".equals(String.valueOf(turn))) {
            for (final Integer id : seatIds) {
                if (me == null || id.intValue() != me.getId()) {
                    return playerIndex.get(id);
                }
            }
            return null;
        }
        return me;
    }

    /**
     * {@code act: setYield {yieldKey, mode}} -- report 11 section 5, the
     * desktop's own Y / N recipe.
     *
     * <p>The handle is resolved back to Forge's key <b>here</b> and nowhere
     * else. {@code isAbilityScope()} is read from the controller rather than
     * hardcoded: with the default {@code UI_AUTO_DECISION_MODE} it is true, and
     * passing false would store a key Forge then strips and never matches.
     */
    private void setYield(final IGameController c, final Map<String, Object> body) {
        final Object handle = body.get("yieldKey");
        final String mode = body.get("mode") == null ? "" : String.valueOf(body.get("mode"));
        if (handle == null) {
            notice("warn", "setYield", "needs a yieldKey from state.stack[]");
            return;
        }
        final String raw = handleToKey.get(String.valueOf(handle));
        if (raw == null) {
            // A handle from a previous game, or one this seat never saw.
            notice("warn", "setYield", "unknown yieldKey " + handle);
            return;
        }
        final forge.gamemodes.match.YieldController y = c.getYieldController();
        final boolean abilityScope = y != null && y.isAbilityScope();
        final AutoYieldStore.TriggerDecision decision;
        final boolean yield;
        switch (mode) {
        case "yes":
            decision = AutoYieldStore.TriggerDecision.ACCEPT;
            yield = true;
            break;
        case "no":
            decision = AutoYieldStore.TriggerDecision.DECLINE;
            yield = true;
            break;
        case "clear":
            decision = AutoYieldStore.TriggerDecision.ASK;
            yield = false;
            break;
        default:
            notice("warn", "setYield", "mode must be yes|no|clear, got " + mode);
            return;
        }
        // The trigger decision first: PlayerControllerHuman.setTriggerDecision
        // also presses the button NOW when the current input is the InputConfirm
        // for this same key, so "Always Yes" answers the question in front of
        // you as well as every later one.
        c.setTriggerDecision(raw, decision, abilityScope);
        // D553: the store itself, as 2.0.14's PlayerControllerHuman.setShouldAutoYield
        // was.  2.0.16's adds tryAutoPassNow(), which passes priority at once when the
        // yielded item is the one on top -- so "Always yes" would also press OK for
        // the player.  The board keeps 2.0.14's meaning: the yield answers the LATER
        // prompts; the one in front of the player is still theirs to answer.
        if (y != null) {
            y.setShouldAutoYield(raw, yield, abilityScope);
        } else {
            c.setShouldAutoYield(raw, yield, abilityScope);
        }
        yieldsSet.incrementAndGet();
    }

    /**
     * Push a fresh {@code state} after an act whose effect is <b>only</b> visible
     * in a snapshot (<b>M6</b>).
     *
     * <p>Protocol section 2.2 says an act's effect "arrives as the next
     * {@code state} / {@code input}", and for every M2 act that is automatic:
     * clicking a card makes the engine do something and something makes events.
     * {@code setYield} does not.  It changes {@code stack[].yielded} and nothing
     * else, produces no game event, and the engine is parked waiting for this
     * seat -- so with no push the board would never show the toggle it just
     * asked for, and would show it later only by accident.  The same is true of
     * {@code setPhaseStop} on a turn the map is not consulted on.
     *
     * <p>We are on the EDT here and a snapshot may only be built on a game
     * thread (hard rule 3), so it hops -- the same hop {@code captureOutcome} and
     * {@link #asyncAbilityMenu} make for the same reason.  <b>And like
     * {@code asyncAbilityMenu}, the hop needs an exclusion argument, because the
     * thread it lands on is not the one running the game</b> (decision
     * <b>D39</b>; the first cut of this method had none, which is the defect
     * that entry records).  {@code ThreadUtil.invokeInGameThread} is
     * {@code Executors.newCachedThreadPool(new WorkerThreadFactory("Game"))}, so
     * the runnable lands on a <b>second</b> {@code Game-n} worker while
     * {@code Game-0} runs the match; both pass {@code ThreadUtil.isGameThread()}
     * (a bare {@code startsWith("Game")}), so {@code Snap.assertGameThread}
     * cannot tell them apart and the "never walk while the game mutates"
     * property has to be arranged by hand.
     *
     * <p>Unlike {@code asyncAbilityMenu}, which is only ever reached from a click
     * <em>inside</em> a live input, these four acts can arrive at any time: the
     * board's phase-strip dots, Undo, Pass-To and the yield toggles are enabled
     * whenever there is no open ask and no game over -- i.e. right through the
     * AI's turn.  So the stamp is not enough on its own and there are two
     * conditions, both checked on the worker in {@link #refreshSnapshot}:
     * <ol>
     *   <li><b>The input generation has not moved</b> ({@link #inputGen}, read
     *       here on the EDT inside the act that is asking) -- D22's guard,
     *       verbatim; and</li>
     *   <li><b>the engine is parked waiting for this seat</b>
     *       ({@link #enginePausedForSeat()}), which is what makes "{@code Game-0}
     *       is not mutating the graph" a fact rather than a hope.</li>
     * </ol>
     *
     * <p>When either fails the walk is <b>skipped</b>, not forced: the act has
     * already been applied to the engine, and its effect reaches the board on the
     * next engine-driven flush, which while the engine is running is the next
     * {@code handleGameEvents} batch -- milliseconds, not a turn.  The skips are
     * counted and printed by the run summary so the trade is measurable rather
     * than invisible.
     */
    private void refreshState() {
        if (closed || overEmitted || gameView == null || viewer == null) {
            return;
        }
        // D22/D39: read HERE, on the EDT, inside the act that is asking -- so it
        // is the generation of the input the engine is parked on.
        final long gen = inputGen.get();
        hopsInFlight.incrementAndGet();        // D136: in flight from submission, not from the worker's start
        try {
            ThreadUtil.invokeInGameThread(() -> {  // ALLOW hop: D39 refreshState -- the stamp and the parked engine (hard rule 3)
                try {
                    refreshSnapshot(gen);
                } finally {
                    hopsInFlight.decrementAndGet();
                }
            });
        } catch (final RuntimeException e) {
            hopsInFlight.decrementAndGet();
            errors.incrementAndGet();
            refreshesSkipped.incrementAndGet();
            System.err.println("REFRESH NOT SCHEDULED: " + e);
        }
    }

    /**
     * <b>A second {@code Game-n} worker from Forge's cached pool.</b>  Flush one
     * {@code state} -- but only while {@code Game-0} is demonstrably parked on
     * the input this act arrived under (decision <b>D39</b>).
     *
     * @param gen the {@link #inputGen} the act was applied at.  If it has moved,
     *            the engine has left that input and the real game thread is free
     *            to mutate the graph.
     */
    private void refreshSnapshot(final long gen) {
        if (closed || overEmitted || gameView == null || viewer == null) {
            return;
        }
        if (inputGen.get() != gen) {
            // D22's own words: a build that sees a moved generation is a build
            // the parked thread is no longer parked for.
            refreshesSkipped.incrementAndGet();
            return;
        }
        if (!enginePausedForSeat()) {
            refreshesSkipped.incrementAndGet();
            return;
        }
        flushState(List.of());
    }

    /**
     * Is the game thread parked waiting for <b>this</b> seat?  Asked of the
     * engine, never guessed -- and never by matching a prompt string
     * (CLAUDE.md, M5 convention 4).
     *
     * <p>Two ways it can be, and both are ours to see:</p>
     * <ul>
     *   <li><b>Parked inside our own {@code ask()}</b>: {@link ReplyPool#pending()}
     *       is non-zero from {@code pool.register} -- which {@link #ask} calls
     *       before it hands the frame to the transport -- until the game thread
     *       itself removes the entry on the way out.  Between those two points
     *       the game thread is inside {@code ReplyPool}, not inside the game.</li>
     *   <li><b>Parked inside a Forge input</b>:
     *       {@code InputQueue.getInput()} is a plain
     *       {@code BlockingDeque.peek()} over the input stack (javap-confirmed:
     *       {@code isEmpty} then {@code peek}, no view touched, no lock taken).
     *       {@code InputSyncronizedBase.showAndWait()} is
     *       {@code inputQueue.setInput(this); awaitLatchRelease();} and
     *       {@code stop()} runs {@code onStop()} -> our {@code engineInput}
     *       pushes ({@code setSelection} on Forge 2.0.16, D553) ->
     *       {@code removeInput} -> {@code countDown}, in that order.
     *       So a non-null input means a thread is sitting in
     *       {@code cdlDone.await()} for it, and for a one-human match that
     *       thread is {@code Game-0}.  {@code InputLockUI} -- what Forge shows
     *       while a yield runs -- is an {@code Input} and not an
     *       {@code InputSynchronized}, so it never enters this stack and never
     *       reads as parked, which is the conservative answer we want.</li>
     * </ul>
     *
     * <p>Both are false while the engine is running (the AI's turn, a resolving
     * stack, a yield), which is exactly when the walk must not happen.
     */
    private boolean enginePausedForSeat() {
        if (pool.pending() > 0) {
            return true;
        }
        final IGameController c = controller();
        if (!(c instanceof PlayerControllerHuman)) {
            return false;                      // no controller yet, or not ours
        }
        final InputQueue q = ((PlayerControllerHuman) c).getInputQueue();
        return q != null && q.getInput() != null;
    }

    // ==================================================================
    // 8b. D136 -- the acts that write the engine from the EDT
    // ==================================================================

    /**
     * <b>Decision D136.</b>  Should this {@code undo} / {@code useMana} be
     * refused?  True when it was: the seat has been sent
     * {@code notice {level:"warn", title:"Not now"}} (protocol amendment M48), the
     * reason is on stderr, and the engine has not been touched.
     *
     * <p>EDT only -- the thread that then applies the act -- so nothing the EDT
     * itself would do can happen between the check and the write, and every
     * other waker is one of {@link ActGuard}'s conditions.  The conditions and
     * the jar paths behind each are {@link ActGuard}'s class comment; the facts
     * are read here, immediately before the write.  <b>No hop</b>: the write stays
     * on the EDT, which is where desktop Forge makes it (its Ctrl+Z and its mana
     * pool click), and what was missing was never the thread but the check that
     * the engine is actually parked -- see D136 for why a fourth
     * {@code invokeInGameThread} would not have been one.
     */
    private boolean notNow(final String act, final IGameController c, final long genAtArrival,
                           final AtomicInteger refusedCount) {
        final boolean held = undoWindowHolder != null;   // the test hook is holding a game thread now
        if (held) {
            undoWindowRaced = true;
        }
        final String why = ActGuard.whyNotNow(engineFacts(c, genAtArrival));
        if (why == null || TEST_UNGUARDED_ACTS) {
            if (why != null) {
                // The negative control: say what the guard would have said, so a
                // run with the guard off records WHERE each write landed.
                unguardedWrites.incrementAndGet();
                System.err.println("TEST HOOK: " + act + " applied UNGUARDED (MTGTABLE_TEST_UNGUARDED_ACTS=1); "
                        + "the guard would have refused it -- " + why);
            }
            if (held) {
                undoWindowApplied.incrementAndGet();
                System.err.println("TEST HOOK: " + act + " APPLIED while " + undoWindowThreadName()
                        + " is held inside the engine" + (TEST_UNGUARDED_ACTS
                        ? " (MTGTABLE_TEST_UNGUARDED_ACTS=1: the guard is off)" : " -- THE GUARD MISSED IT"));
            }
            return false;
        }
        refusedCount.incrementAndGet();
        if (held) {
            undoWindowRefused.incrementAndGet();
        }
        System.err.println("NOT NOW: " + act + " refused, the engine is not quiet on this seat -- " + why
                + " (D136, protocol amendment M48)");
        notice("warn", "Not now", act + ": the engine is busy -- nothing was changed; try again when it "
                + "is waiting on you");
        return true;
    }

    private String undoWindowThreadName() {
        final Thread t = undoWindowHolder;
        return t == null ? "a game thread" : t.getName();
    }

    /**
     * {@link ActGuard.Facts}, read on the EDT immediately before a write.  The
     * assembly -- which feed stands for which condition -- is
     * {@link ActGuard#facts}, which {@code ActGuardSelfTest} drives with fakes;
     * this class supplies only the reads ({@link GuardFeeds}).
     */
    private ActGuard.Facts engineFacts(final IGameController c, final long genAtArrival) {
        return ActGuard.facts(new GuardFeeds(c), genAtArrival);
    }

    /**
     * D136's live feeds: one read of one field (or one Forge call) per method,
     * named after what it reads, and nothing that combines two of them -- that
     * is {@link ActGuard#facts}, where the self-test can see it.
     */
    private final class GuardFeeds implements ActGuard.Feeds {
        private final IGameController c;

        GuardFeeds(final IGameController c) {
            this.c = c;
        }

        @Override public boolean ready() { return ready; }
        @Override public boolean inputSeen() { return inputSeen; }
        @Override public boolean closed() { return closed; }
        @Override public boolean overEmitted() { return overEmitted; }
        @Override public int pendingAsks() { return pool.pending(); }
        @Override public Object input() { return currentInput(c); }
        @Override public long inputGen() { return inputGen.get(); }
        @Override public boolean activatingManaAbility(final Object in) {
            return in instanceof InputPayMana && ((InputPayMana) in).isActivatingManaAbility();
        }
        @Override public ActGuard.PassMark passPress() { return passPress; }
        @Override public long engineAsks() { return engineAsks.get(); }
        @Override public int hopsInFlight() { return hopsInFlight.get(); }
        @Override public Collection<Thread> engineThreads() { return engineThreads; }
    }

    /** The input on this seat's stack -- the one {@code Game-0} is parked in -- or null.  A lock-free peek. */
    private static Input currentInput(final IGameController c) {
        if (!(c instanceof PlayerControllerHuman)) {
            return null;
        }
        final InputQueue q = ((PlayerControllerHuman) c).getInputQueue();
        return q == null ? null : q.getInput();
    }

    /**
     * Press OK (or pass) and remember when the press may still be with the
     * engine (D136 condition 6).  {@code InputPassPriority.onOk} either stops the
     * input, re-renders it ({@code showNormalPrompt}), or -- when mana would be
     * lost and the mana-lost prompt is on (D43) -- hands the pass to a
     * {@code Game-n} worker that asks {@code confirm} before it stops anything
     * ({@code InputPassPriority.passPriority(Runnable)}, javap).  Only the third
     * leaves the same input up with the generation unmoved, and it always ends
     * in an ask, which moves {@link #engineAsks}; so the mark is exact for this
     * input class and costs nothing when no hop was made.
     */
    private void pressOk(final IGameController c, final Runnable press) {
        final Input before = currentInput(c);
        final long gen = inputGen.get();
        final long asks = engineAsks.get();
        press.run();
        if (before instanceof InputPassPriority && currentInput(c) == before && inputGen.get() == gen) {
            passPress = new ActGuard.PassMark(before, gen, asks);
        }
    }

    /**
     * <b>Forge 2.0.16 (D553).</b>  {@code IGameController.passPriority()} is
     * gone (and {@code PlayerControllerHuman}'s with it); {@code InputPassPriority}
     * gained a public {@code passPriority()} in its place (javap of both jars).
     * 2.0.14's body was "if the input is an {@code InputPassPriority}, press its
     * OK", and nothing otherwise; 2.0.16's {@code onOk} first accepts a yield
     * <i>suggestion</i> when one is on screen, so the act calls the input's own
     * {@code passPriority()} -- the pass without the suggestion -- and stays a
     * silent no-op on any other input, exactly as before.  On the EDT, like
     * every act; it reads the same input 2.0.14 read ({@code getInputProxy}).
     */
    private static void passPriority(final IGameController c) {
        if (!(c instanceof PlayerControllerHuman h)) {
            return;
        }
        final Input in = h.getInputProxy().getInput();
        if (in instanceof InputPassPriority ipp) {
            ipp.passPriority();
        }
    }

    private IGameController controller() {
        final PlayerView seat = viewer;
        IGameController c = seat == null ? null : getGameController(seat);
        if (c == null) {
            c = getGameController();
        }
        return c;
    }

    @Override
    public void onAnswer(final String askId, final String valueJson) {
        Transport.assertNotGameThread("Transport.Inbound.onAnswer");
        Transport.assertNotEdt("Transport.Inbound.onAnswer");
        String value = valueJson;
        if (value != null) {
            try {
                Json.parse(value);             // validate before it reaches the log
            } catch (final RuntimeException e) {
                notice("warn", "Malformed answer", askId + ": " + value);
                value = null;                  // a malformed answer is a null answer
            }
        }
        final StringBuilder sb = new StringBuilder(64);
        sb.append("{\"askId\":");
        Json.quote(sb, askId);
        sb.append(",\"value\":").append(value == null ? "null" : value).append('}');
        logC2s("answer", sb.toString());

        // An ask nobody is parked on is not in the reply pool, so it is resolved
        // here instead: see `asyncAsks`.  Checked BEFORE the pool, because a
        // pool miss is what produces the "Late answer" notice.
        final List<Object> async = asyncAsks.remove(askId);
        if (async != null) {
            applyAsyncAbilityMenu(askId, async, value);
            return;
        }

        if (!pool.complete(askId, value)) {
            // Protocol section 2.3: a second answer for a completed askId is
            // dropped with a notice, never applied.
            notice("warn", "Late answer", "ask " + askId + " was already answered");
        }
    }

    @Override
    public void onResync() {
        // Asserted like onAct/onAnswer/onDisconnect.  Transport.Inbound's own
        // contract is "never a game thread and never the EDT", and this was the
        // one method of the four that did not say so mechanically -- while being
        // the one that EMITS a frame.  A future caller on a game thread or on
        // mtg-table-EDT would have violated the model with nothing to catch it.
        Transport.assertNotGameThread("Transport.Inbound.onResync");
        Transport.assertNotEdt("Transport.Inbound.onResync");
        // Section 8.2: a client `resync` is a c2s frame and belongs in the log.
        // Without this line the re-emitted `input` below appeared with no cause
        // and an auditor could not tell a resync-driven re-emission from an
        // engine-driven one.  A (re)connect's implicit resync is written too --
        // it is the same request, made by connecting rather than by asking.
        logC2s("resync", "{}");
        // Amendment M42.  An `input` frame is only ever delivered AFTER the
        // engine has asked this seat for something -- on connect and on resync
        // alike.  Before `inputSeen` is armed the struct reEmitInput() would
        // re-emit is the EMPTY pre-engine one, and putting it on the wire told
        // the client "the engine is asking you something" while `applyAct` was
        // still dropping every act with notice{title:"Not yet"}.  It is not a
        // theoretical inversion: under gate load `tools/ws-auto-play.mjs
        // --comfort` armed its own `pendingInput` from this frame and sent
        // `act: setPhaseStop` 128 ms BEFORE the engine's first real input, the
        // act was dropped, and step 10g failed on the effect that never
        // arrived (var/ws-auto-3g.jsonl and var/check-all-ws-3g.log,
        // 2026-09-12).  So a (re)connect before the first engine push gets
        // `hello_ok` + `state` and nothing else, and a client may treat its
        // first `input` as this guard lifting.  The `resync` line above is
        // still written: the client did ask, and section 8.2 records the ask.
        if (!inputSeen) {
            System.err.println("RESYNC BEFORE THE FIRST INPUT: hello_ok + state only, no `input` "
                    + "(amendment M42 -- the engine has not asked this seat anything yet)");
            return;
        }
        reEmitInput();
    }

    /**
     * Re-push the last {@code input}; the next flush re-pushes {@code state}.
     * ({@code requestResync} is Forge's delta-sync recovery and is a no-op for a
     * snapshot protocol.)
     *
     * <p>{@code mutateInput}, <b>not</b> {@code engineInput}: a resync is a
     * CLIENT frame (protocol section 2.4) and any transport may send one at any
     * time, including before Forge has asked this seat for anything.  Arming
     * {@code inputSeen} here disarmed {@code applyAct}'s pre-input guard, so
     * M3's browser -- which autoconnects, sends {@code resync}, and may then
     * send {@code concede} -- would have conceded into
     * {@code Match.prepareAllZones} and crashed Forge's setup.
     */
    private void reEmitInput() {
        mutateInput(s -> { });
    }

    @Override
    public void onDisconnect() {
        // Asserted like onAct/onAnswer: this unparks game threads, so it must
        // not be running on one, and it must not be the EDT either.  Reached
        // from mtg-table-io (EOF) and from mtg-table-quit (a console quit).
        Transport.assertNotGameThread("Transport.Inbound.onDisconnect");
        Transport.assertNotEdt("Transport.Inbound.onDisconnect");
        // A menu nobody is parked on cannot be cancelled by the reply pool, and
        // the client that could have answered it is gone.
        asyncAsks.clear();
        asyncMenus.clear();
        if (table != null) {
            // M59 (D403): a table pauses for an absent player -- nothing answers
            // for them.  Their asks stay parked and are re-sent on reconnect.
            return;
        }
        pool.cancelAll();                      // every parked game thread degrades to its default
    }

    /** Close the log.  Idempotent; the transport closes itself. */
    public void close() {
        closed = true;
        try {
            log.close();
        } catch (final java.io.IOException e) {
            System.err.println("LOG CLOSE FAILED: " + e);
        }
    }

    // ---- D448: a stalled game on a multi-game server ------------------------

    /**
     * D448: the id of the game the server abandoned, or null.  Set on the EDT by
     * {@link #abandonForAbsentSeat}; read by {@link #emitOver}, which then sends
     * the no-result body (amendment M70).  An id, not a flag, so the reset hook
     * between games has nothing to clear: game n+1 has an id of its own.
     */
    private volatile String abandonedGameId;

    /**
     * <b>D448.</b>  MAIN thread, from {@code MtgTable}'s game loop: nobody has held
     * this seat for {@code --idle-timeout} seconds on a {@code --games N} server, so
     * the game is ended with no result instead of failing the run.  Nothing new
     * reaches the engine: on the EDT -- where every act runs -- this is a warn
     * {@code notice} in our own words and then {@link #concede}, the {@code act:
     * concede} path exactly as a client's (and {@link #concedeForAbsentSeat}'s,
     * D403): applied whole when {@link ActGuard} says the engine is quiet on this
     * seat, else the outcome now and {@code Game-0}'s own state-based check for
     * the rest (D136).  Forge's outcome event then reaches {@link #captureOutcome}
     * and its existing hop (D39) as after any concede, so there is no fourth hop
     * (hard rule 3).  The concession is only the engine's way out: the
     * {@code over} carries M11's null body, because an absent player did not
     * lose a game.
     *
     * <p><b>Whether it can be done is decided here, before anything is posted</b>
     * ({@link #abandonRefusal}), so a refusal names its real cause and the loop
     * fails the run at once with it -- not 60 s later as "no {@code over}" after
     * an EDT task that had quietly found nothing to concede.  Every input is a
     * volatile this class already keeps (hard rule 3: no view is walked and no
     * Forge map is read on MAIN); the controller is the one {@link #engineInput}
     * resolved at the engine's last ask ({@link #inputControlled}).  The EDT task
     * still checks again, because the game may end between the two.
     *
     * @param text the notice's text, the bridge's own words (no engine string)
     * @return null when the concede has been posted to the EDT; otherwise why the
     *         game cannot be abandoned, which the caller logs before failing the
     *         run as before
     */
    String abandonForAbsentSeat(final String text) {
        final String refusal = abandonRefusal(closed, table != null, ready, overEmitted, inputSeen,
                inputControlled);
        if (refusal != null) {
            return refusal;                    // MtgTable's STALLED GAME line prints it
        }
        FThreads.invokeInEdtNowOrLater(() -> {
            if (overEmitted || closed) {
                System.err.println("ABANDON " + gameId + ": the game ended before the concede ran (D448)");
                return;
            }
            final IGameController c = controller();
            if (c == null) {
                System.err.println("ABANDON " + gameId + ": the seat lost its controller before the concede "
                        + "ran, so the game cannot be conceded (D448)");
                return;
            }
            abandonedGameId = gameId;
            notice("warn", "Game abandoned", text);
            System.err.println("ABANDON " + gameId + ": conceding on the absent seat's behalf; the `over` "
                    + "is the no-result body (D448, amendment M70)");
            concede(c);
        });
        return null;
    }

    /**
     * {@link #abandonRefusal}'s answer for a game whose {@code over} is already
     * out: it ended between the loop's idle verdict and the abandon, so the loop
     * waits for that {@code over} and counts the game as played (#159's review).
     */
    static final String REFUSED_OVER = "the game is already over (its `over` is out)";

    /**
     * <b>D448</b>: why a stalled game cannot be abandoned, or null when it can.
     * Pure, so {@code StalledGameSelfTest} holds every reason without an engine;
     * {@link #abandonForAbsentSeat} passes it its own volatiles.  In order:
     *
     * @param closed      the seat has been closed
     * @param tableSeat   a seat at a table of two (M59): an away player there is
     *                    waited for, and only {@code TableMatch} concedes for one,
     *                    once the opponent claims the win (D403)
     * @param ready       {@link #openView} has written the header: a game exists
     * @param over        this game's {@code over} is already out
     * @param inputSeen   the engine has asked this seat something (a concede
     *                    before that throws inside Forge's own setup)
     * @param controlled  the seat had a controller at the engine's last ask
     */
    static String abandonRefusal(final boolean closed, final boolean tableSeat, final boolean ready,
                                 final boolean over, final boolean inputSeen, final boolean controlled) {
        if (closed) {
            return "the seat is closed";
        }
        if (tableSeat) {
            return "this is a seat at a table of two, where an away player is waited for and only the "
                    + "table concedes for them (D403)";
        }
        if (!ready) {
            return "the game has not begun (no `hello_ok` yet)";
        }
        if (over) {
            return REFUSED_OVER;
        }
        if (!inputSeen) {
            return "the engine has not asked this seat anything yet, so there is no game to concede";
        }
        if (!controlled) {
            return "the seat has no controller, so the game cannot be conceded";
        }
        return null;
    }

    /**
     * <b>D448.</b>  MAIN thread, once the abandoned game's {@code over} is out:
     * {@code act: newGame {mode:"restart"}} on the EDT, as if a client had sent
     * it -- a fresh match, so the concession counts in no score.  {@link #newGame}
     * queues it behind Forge's own wind-down when it must (D114).
     */
    void newGameAfterAbandon() {
        FThreads.invokeInEdtNowOrLater(() -> {
            final IGameController c = controller();
            if (c == null) {
                System.err.println("ABANDON: no controller to start the next game with (D448)");
                return;
            }
            newGame(c, "restart");
        });
    }

    // ==================================================================
    // 9. Answer coercion and marshalling -- all of it in mtgtable.Ask
    // ==================================================================
    //
    // Jetty's parser gives Long, Object[], Map, Boolean and String, and turning
    // those into the objects Forge asked for is pure list-and-map work that
    // needs no view, no game thread and no engine.  It lives in Ask.java for
    // exactly that reason: mtgtable.AskSelfTest drives every kind of it with
    // synthetic inputs in bridge/build.sh, which is the only check that ever
    // runs over the nine ask kinds Forge has not yet dispatched in a recorded
    // game.  These three-line bridges keep the call sites below readable.

    static Integer asInt(final Object o) {
        return Ask.asInt(o);
    }

    static Boolean asBool(final Object o) {
        return Ask.asBool(o);
    }

    static int[] asIntArray(final Object o) {
        return Ask.asIntArray(o);
    }

    static Map<Integer, Integer> asIntMap(final Object o) {
        return Ask.asIntMap(o);
    }

    /** Identity-first index lookup: a {@code CardView}'s equals is by id, which is enough. */
    private static int indexOfIdentity(final List<Object> opts, final Object t) {
        return Ask.indexOfIdentity(opts, t);
    }

    /** A flat {@code act} body, re-serialised for the log. */
    private static String actBody(final String action, final Map<String, Object> body) {
        final JsonOut o = new JsonOut().obj();
        o.n("action", action);
        if (body != null) {
            for (final Map.Entry<String, Object> e : body.entrySet()) {
                if ("action".equals(e.getKey())) {
                    continue;
                }
                final Object v = e.getValue();
                if (v == null) {
                    o.nNull(e.getKey());
                } else if (v instanceof Number) {
                    o.n(e.getKey(), ((Number) v).longValue());
                } else if (v instanceof Boolean) {
                    o.n(e.getKey(), ((Boolean) v).booleanValue());
                } else {
                    o.n(e.getKey(), String.valueOf(v));
                }
            }
        }
        return o.end().done();
    }
}

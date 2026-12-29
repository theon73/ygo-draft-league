import { type CSSProperties, type MouseEvent, type ReactNode, createContext, useCallback, useContext, useEffect, useLayoutEffect, useMemo, useRef, useState } from "react";
import { Link, useNavigate, useParams } from "react-router-dom";
import { useConfirm, useToast } from "../../components/Feedback";
import { usePlayingDuel } from "./duelFocus";
import { ApiError, apiGet, type CardDetail } from "../../api/client";
import {
  ATTRIBUTES, type Answer, type Board, type BoardCard, type CardRef, type DuelEvent, type DuelState, type DuelSummary, LOCATION, MSG, type Prompt, REASON,
  RACES, TYPE, bitNames, counterLabel, declared, duelApi, isFaceDown, matchApi, materialNames, phaseName,
} from "../../api/duel";
import CardImage, { useCardImages } from "../../components/CardImage";
import { TokenFace, drawnAsToken, useOwnTokenCards } from "./TokenCard";
import ActionMenu, { type MenuAt, type MenuItem, menuAt } from "./ActionMenu";
import { CardReader, Readable, ReaderContext, useReaderValue } from "./CardReader";
import { Click, click } from "./tapWord";
import { BANNER_MS, bannerWait, freshEvents, plan, prefersReducedMotion, speedScale } from "./animations";
import Field, { CardFace, type Mark, type Pile, cardKey, hasExtraMonsterZones } from "./Field";
import { chipsOf, frameOf, statsOf } from "./cardFacts";
import { AceIntro, LifeChanges, type Player, PlayerPanel, TurnMarker } from "./Hud";
import { CardPicker, Dialog, DialogBody, positionCard, UnselectPicker, where } from "./PromptDialog";
import {
  type Action, cardActions, leftmostZone, phaseMoveOf, phaseMoves, pickSpec, pickableZones, promptTitle, setZones, spotOf, togglePick,
  zoneAnswer,
} from "./prompts";
import { GROUP_KEYS, type SoundGroup, Sfx, type SoundName } from "./sound";
import { type Call, type Toss, useBoardAnimations } from "./useBoardAnimations";
import { type ServerRespond, useDuelSocket } from "./useDuelSocket";
import HandTestPanel from "./HandTestPanel";
import { type ReplayControls, useDuelReplay } from "./useDuelReplay";
import Select from "../../components/Select";
import { deckApi } from "../../api/decks";
import { numberOptions } from "../../components/selectOptions";
import { useWorkspace } from "../../hooks/useWorkspace";
import HeaderMenu, { type HeaderMenuItem } from "../../components/HeaderMenu";
import { useMediaQuery } from "../../hooks/useMediaQuery";
import { useSession } from "../../auth/session";
// The Arena's two typefaces (YGO-238), served from the site; loaded with this page only.
import { THEME_OPTIONS, type ThemeSetting, useTheme } from "../../theme";
import { currentAttack } from "./quietBattle";
import { CardBack, LooksContext, backSeat } from "../../components/Look";
import { type OthersUploads, useDuelLooks, useOthersUploadsSetting } from "./looks";

/** A phone held sideways (YGO-282): a short, wide screen with a finger for a pointer. Mirrored in styles.css. */
const SIDEWAYS = "(min-width: 761px) and (max-height: 500px) and (pointer: coarse)";

/**
 * The duel screen (YGO-112, reworked in YGO-114). You act on the board itself: a card with a lit outline opens a menu
 * of its actions where you click it; cards you can pick light up where they are; questions that aren't about a card on
 * the field open as a dialog over the board. The bar between the two sides says what's asked and holds the phases. The
 * side panel shows the card you last hovered. Everything comes from the duel service's `state` messages; answering
 * sends the prompt's answer and the next state follows.
 */
export default function DuelPage({ replay = false }: { replay?: boolean }) {
  const { duelId = "" } = useParams();
  // Someone else's practice duel against the bot (YGO-194): its link lets anyone signed in watch it.
  const [watching, setWatching] = useState<{ duelId: string; watch: Watching } | null>(null);
  if (!replay && watching?.duelId === duelId) return <WatchScreen duelId={duelId} watch={watching.watch} />;
  // Keyed by the duel, so moving to another (a hand test's "New hand") starts the screen afresh.
  return <DuelScreen key={duelId} duelId={duelId} replay={replay} onWatch={(watch) => setWatching({ duelId, watch })} />;
}

/**
 * Who the screen's two sides are, for its wording (YGO-193): to a player, "You" at the bottom and "Opponent" at the top;
 * to a spectator, the two players' names (the host at the bottom). `me` and `them` start a sentence ("You attacked",
 * "Alice attacked").
 */
export interface Sides { me: string; them: string; spectator: boolean }
const PLAYER_SIDES: Sides = { me: "You", them: "Opponent", spectator: false };
const SidesContext = createContext<Sides>(PLAYER_SIDES);
/** The bottom (`mine`) or top side's name, to start a sentence. */
const whoIs = (sides: Sides, mine: boolean) => (mine ? sides.me : sides.them);
/** Its possessive, to start a sentence: "Your", "Opponent's", "Alice's". */
const whose = (sides: Sides, mine: boolean) => (mine && !sides.spectator ? "Your" : `${whoIs(sides, mine)}'s`);
/** The same inside a sentence: "your", "opponent's", "Alice's". */
const whoseLower = (sides: Sides, mine: boolean) => (sides.spectator ? whose(sides, mine) : whose(sides, mine).toLowerCase());

/**
 * A spectator's screen (YGO-193): a game of match `code`, its host at the bottom. `after`: under the game's result. A
 * practice duel against the bot (YGO-194) has no `code`: its player is the host, the bot the guest, `deck` the bot's deck.
 */
export interface Watching { code?: string; host: string; guest: string; after?: string; deck?: string; hostAvatar?: number | null; guestAvatar?: number | null; hostTeam?: string | null; guestTeam?: string | null }

/**
 * A spectator's duel screen (YGO-193): a game of a match, live, from a neutral seat (the host's side at the bottom, no
 * hand or Set card shown), and nothing to answer. The watch page puts it under the match's score; a practice duel's own
 * link shows it on its own (YGO-194).
 */
export function WatchScreen({ duelId, watch, head }: { duelId: string; watch: Watching; head?: ReactNode }) {
  return <DuelScreen key={duelId} duelId={duelId} replay={false} watch={watch} head={head} />;
}

/**
 * A hand test (YGO-137): the duel's summary says so. Its "New hand" deals again from the same settings as a new duel
 * and moves the page there.
 */
function useHandTest(duelId: string, replay: boolean, watching = false, onWatch?: (watch: Watching) => void) {
  const navigate = useNavigate();
  const toast = useToast();
  const [summary, setSummary] = useState<DuelSummary | null>(null);
  const handTest = !replay && summary?.purpose === "HAND_TEST";
  const [dealing, setDealing] = useState(false);
  useEffect(() => {
    if (watching) return;   // a spectator's (YGO-193): the duel isn't theirs, and the watch page has the names
    let live = true;
    duelApi.get(duelId).then((d) => live && setSummary(d), (e) => {
      // Not your duel (YGO-193): a game of a match goes to the match's page, where anyone with the link watches. The
      // match link is the one to share; a game's link copied from a player's address bar leads there too. A practice
      // duel against the bot (YGO-194) is watched right here, on its own link (its replay is its player's alone).
      if (!(e instanceof ApiError && e.status === 404)) return;
      duelApi.watchable(duelId).then((w) => {
        if (!live) return;
        if (w.match) navigate(`/duels/match/${w.match}`, { replace: true });
        else if (replay) navigate(`/duels/${duelId}`, { replace: true });
        else onWatch?.({ host: w.player ?? "Player", guest: "Bot", deck: w.opponent ?? undefined, hostAvatar: w.playerAvatar });
      }, () => {});
    });
    return () => { live = false; };
  }, [duelId, watching]);
  /** Deals again: the same settings, or with the chosen hand or turn order changed (the Hand test tab). */
  const newHand = async (deal: { hand?: number[]; second?: boolean } = {}) => {
    setDealing(true);
    try {
      const { id } = await duelApi.newHand(duelId, deal);
      navigate(`/duels/${id}`, { replace: true });
    } catch (e) {
      setDealing(false);
      toast(e instanceof Error ? e.message : "Couldn't deal a new hand", "bad");
    }
  };
  /** The duel's summary: its purpose, opponent's name, and match (a game against a person, YGO-148). */
  return { handTest, dealing, newHand, summary };
}

/** `head`: the watch page's line about the match (YGO-202), first in the screen's top line. */
function DuelScreen({ duelId, replay, watch, onWatch, head }: {
  duelId: string; replay: boolean; watch?: Watching; onWatch?: (watch: Watching) => void; head?: ReactNode;
}) {
  useOwnTokenCards();   // which tokens are printed cards (YGO-146): shown as they are, the rest drawn as token cards
  usePlayingDuel(!replay && !watch);   // a challenge's pop-up waits till you're out of the duel (YGO-260)
  // The duel screen is a workspace (YGO-202, docs/ux-guidelines.md §3): from tablet width up it fills the window and the
  // board's zones size to the space left, so nothing scrolls but the side panel.
  useWorkspace();
  useDuelScreen();
  const [theme, setTheme] = useTheme();   // the site's theme, dark or light (YGO-238, YGO-246)
  // YGO-240: from tablet width up the board has a left column (the players, the turn, and the phases when the field's
  // middle row holds Extra Monster Zones). The same breakpoint as the stylesheet's workspace rules.
  const wide = useMediaQuery("(min-width: 761px)");
  // YGO-282: a phone held sideways. What's asked moves from under your hand to the right-hand column, so the field
  // gets the screen's whole height. The same query as the stylesheet's sideways rules.
  const sideways = useMediaQuery(SIDEWAYS);
  const { session } = useSession();
  const confirm = useConfirm();
  const watching = watch !== undefined;
  const hand = useHandTest(duelId, replay, watching, onWatch);
  const [speed, setSpeed] = useSpeed();
  const [motion, setMotion] = useMotionSetting();
  const [volume, setVolume] = useVolumeSetting();
  const [shake, setShake] = useShakeSetting();
  const [aceIntros, setAceIntros] = useAceSetting();
  // One sound player for the page (YGO-117); the slider sets its volume.
  const [sfx] = useState(() => new Sfx());
  sfx.volume = motion ? volume / 100 : 0;
  const animate = motion;
  const scale = speedScale(speed);
  // How long a state holds the screen before the next one and before your prompt (YGO-115): its animations, or at
  // least the new turn's banner, so nothing happens under it.
  const holdFor = useCallback((shown: DuelState | null, next: DuelState) =>
    (animate ? plan(shown, next, scale, aceIntros).duration : bannerWait(shown, next)), [animate, scale, aceIntros]);
  // How you're asked "respond?" (YGO-148, YGO-235: in every duel; Bluff only against a person), and their name.
  const [respond, setRespond] = useRespondSetting();
  const person = watching || hand.summary?.purpose === "PERSON";
  const inSeat = !replay && !watching;   // you play this duel: you can answer, concede, claim
  const respondMode: RespondMode = !inSeat || (respond === "bluff" && !person) ? "auto" : respond;
  const opponentName = watch ? watch.guest : person ? hand.summary?.opponent ?? "Opponent" : "Opponent";
  const sides: Sides = watch ? { me: watch.host, them: watch.guest, spectator: true } : PLAYER_SIDES;
  // A live duel over its socket, or a finished one's replay (YGO-125): the same screen, fed by one or the other. A
  // spectator's socket (YGO-193) is the same, with a spectator's token.
  const live = useDuelSocket(duelId, speed, holdFor, !replay, serverRespond(respondMode),
    watch ? () => (watch.code ? matchApi.watch(watch.code, duelId) : duelApi.watch(duelId)) : undefined);
  const replayed = useDuelReplay(duelId, replay, speed, holdFor);
  const { state, instant, error, connection, answer: send, concede, playing, animating, skip, cut, declarable, searchDeclarable,
    clearError } = replay ? replayed : live;
  // YGO-302: your answer is on its way and the duel service hasn't replied: with the hard bot, while it plays its turn.
  const sent = !replay && live.sent;
  const thinking = !replay && live.thinking;
  const boardRef = useRef<HTMLDivElement>(null);
  const fxRef = useRef<HTMLDivElement>(null);
  const cardImages = useCardImages();
  const fx = useBoardAnimations(boardRef, fxRef, state, instant, scale, animate, cardImages,
    { sfx, shake, aces: aceIntros });
  const [hovered, setHovered] = useState<CardRef | null>(null);
  const [menu, setMenu] = useState<MenuAt | null>(null);
  // "materials": an Xyz Monster's materials (YGO-188), the monster by place in `of`.
  const [pile, setPile] = useState<{ seat: number; pile: Pile | "materials"; of?: string } | null>(null);
  const togglePile = (seat: number, p: Pile) =>
    setPile((cur) => (cur && cur.seat === seat && cur.pile === p ? null : { seat, pile: p }));
  const navigate = useNavigate();
  const toast = useToast();
  /**
   * A replay's "Save to my decks" (YGO-154): the deck as that player brought it (not what's left of it), as a new deck of
   * yours, through the .ydk import.
   */
  const saveDeck = async (whose: "me" | "opponent") => {
    const d = replayed.decks?.[whose];
    if (!d) return;
    const ydk = ["#main", ...d.main, "#extra", ...d.extra, "!side"].join("\n");
    const name = whose === "me" ? "My deck (from a replay)" : `${hand.summary?.opponent ?? "Opponent"}'s deck (from a replay)`;
    try {
      const created = await deckApi.importDeck(name, null, ydk);
      toast(`Saved to your decks as “${name}”.`, "good", { label: "Open", onClick: () => navigate(`/decks/${created.id}`) });
    } catch (e) {
      toast(e instanceof Error ? e.message : "Couldn't save the deck", "bad");
    }
  };
  const [pickedZones, setPickedZones] = useState<string[]>([]);
  const [picked, setPicked] = useState<number[]>([]);
  /** A "respond?" prompt is first a question; after "Yes" the cards that can respond flash on the board. */
  const [chainPicking, setChainPicking] = useState(false);
  /** You just declared an attack: the card prompt that follows is the attack's target. */
  const [attacking, setAttacking] = useState(false);
  const [attacker, setAttacker] = useState<string | null>(null);
  /**
   * YGO-225: a Set you chose but haven't placed yet (its zones lit up), so it can still be cancelled; then the zone you
   * placed it in, answered for you when the core asks where.
   */
  const [setting, setSetting] = useState<{ action: Action; zones: Set<string> } | null>(null);
  const [setZone, setSetZone] = useState<string | null>(null);
  const log = useEventLog(state, replay ? replayed.controls.jumps : 0, sides);
  const peeks = usePeeks(state, replay ? replayed.controls.jumps : 0);
  const [tab, setTab] = useState<SideTab>("card");
  /** The newest log line you've seen: the Log tab counts the ones after it. */
  const [seenId, setSeenId] = useState(-1);
  const newestId = log[0]?.id ?? -1;
  useEffect(() => {
    if (tab === "log") setSeenId(newestId);
  }, [tab, newestId]);
  const unseen = log.filter((e) => e.id > seenId).length;

  const prompt = playing || animating || sent ? null : state?.prompt ?? null;
  const board = state?.board ?? null;
  /**
   * "No" during an attack (YGO-121): the battle as it stood, during which "respond?" stays quiet until it changes. A
   * free-chain card hinted for the Damage Step (Mask of Weakness) is otherwise offered at the declaration and again at
   * each Damage Step window. A change (a face-down monster flipped, ATK/DEF or a position changed) or a chain link
   * asks again: Theo's case, a Rush Recklessly held until the face-down target shows its DEF. Only an attack of this
   * turn's Battle Phase counts (YGO-235, `currentAttack`): the Start Step is always asked.
   */
  const [quietBattle, setQuietBattle] = useState<string | null>(null);
  const inBattle = board !== null && board.phase >= 0x8 && board.phase <= 0x80;
  const battle = board && inBattle ? battleState(log, board) : null;
  const quiet = quietBattle !== null && quietBattle === battle && (board?.chain.length ?? 0) === 0;
  const banner = useTurnBanner(board, sfx, sides);
  usePhaseSound(board, sfx);
  // YGO-279: each player's sleeve and mat, as you see them (your Settings, and the uploads you've reported hidden).
  const [othersUploads, setOthersUploads] = useOthersUploadsSetting();
  // The looks come by the league app's player; the board's seats are the engine's, and differ when player 1 goes first.
  const mySeat = board?.seat ?? 0;
  const duelLooks = useDuelLooks(duelId, { player: state?.player ?? 0, seat: mySeat }, watching ? null : mySeat, othersUploads);

  // A new prompt starts fresh. A forced chain (simultaneous mandatory effects) skips the question: one must be chained.
  useEffect(() => {
    setPickedZones([]);
    setPicked([]);
    setMenu(null);
    setSetting(null);
    setChainPicking(prompt?.kind === "SelectChain" && prompt.forced);
    if (prompt && prompt.kind !== "SelectCard" && prompt.kind !== "SelectYesNo") setAttacking(false);
    if (prompt?.kind === "SelectEffectYesNo") setHovered(prompt.card);   // its text in the side panel
    if (prompt?.kind === "SelectPosition") { const c = positionCard(prompt); if (c) setHovered(c); }   // YGO-224: Cyber Jar's monsters
  }, [state?.seq, prompt]);

  // Nothing to chain, or nothing whose timing fits now (the core's specialCount): answer "no" at once, as EDOPro does,
  // instead of asking about every moment of the duel. The duel service passes these too; this covers any that reach us.
  // And within an attack you said "not this attack" to, until something is chained.
  // Your Respond setting (YGO-148, YGO-235): Always asks them all; Never passes them all; Bluff (against a person)
  // passes them after a random pause, so a pause tells your opponent nothing.
  const passable = prompt?.kind === "SelectChain" && !prompt.forced && (prompt.chains.length === 0 || prompt.specialCount === 0);
  const neverAsked = prompt?.kind === "SelectChain" && !prompt.forced && respondMode === "never";
  useEffect(() => {
    if (prompt?.kind !== "SelectChain" || prompt.forced) return;
    const serverPasses = (passable && respondMode === "auto") || respondMode === "never";
    if (quiet && !serverPasses) {
      send({ pass: true });
      return;
    }
    if (respondMode === "manual" || (!passable && respondMode !== "never")) return;
    if (respondMode === "bluff") {
      const t = setTimeout(() => send({ pass: true }), BLUFF_MIN_MS + Math.random() * BLUFF_SPREAD_MS);
      return () => clearTimeout(t);
    }
    // Automatic and Never: the duel service passes these itself, also the one waiting when you connect, so passing at
    // once raced it and was refused as out of date (YGO-183). Only one it hasn't passed within a moment is passed here.
    const t = setTimeout(() => send({ pass: true }), AUTO_PASS_FALLBACK_MS);
    return () => clearTimeout(t);
  }, [prompt, send, quiet, passable, respondMode]);

  // The zone chosen for a Set (YGO-225), sent when the core asks for it; any other question drops it.
  useEffect(() => {
    if (!setZone || !prompt) return;
    if (prompt.kind === "SelectPlace" && prompt.count === 1 && pickableZones(prompt).has(setZone)) send({ zones: [zoneAnswer(setZone)] });
    setSetZone(null);
  }, [prompt]); // eslint-disable-line react-hooks/exhaustive-deps -- only a new question decides; setZone is set just before it
  useEffect(() => {
    if (!setting) return;
    const onKey = (e: KeyboardEvent) => { if (e.key === "Escape") setSetting(null); };
    document.addEventListener("keydown", onKey);
    return () => document.removeEventListener("keydown", onKey);
  }, [setting]);

  /** The last answer you gave by hand: while it's on its way, the phase button that sent it says so (YGO-302). */
  const [lastAnswer, setLastAnswer] = useState<Answer | null>(null);
  const pressed = sent ? phaseMoveOf(state?.prompt ?? null, lastAnswer) : null;
  const answer = useCallback((a: Answer) => {
    setMenu(null);
    setPile(null);
    setLastAnswer(a);
    send(a);
  }, [send]);
  const closeMenu = useCallback(() => setMenu(null), []);
  // YGO-283: a card full screen (held, or its Read strip in a sheet), over the board and any sheet.
  const [reading, setReading] = useState<CardRef | null>(null);
  const openReader = useCallback((c: CardRef) => { setMenu(null); setReading(c); }, []);
  const closeReader = useCallback(() => setReading(null), []);
  const reader = useReaderValue(openReader);

  const actions = useMemo(() => cardActions(prompt), [prompt]);
  const spec = useMemo(() => pickSpec(prompt), [prompt]);
  const zones = useMemo(() => pickableZones(prompt), [prompt]);

  if (!state || !board) {
    return (
      <div className="duel-page">
        {head && <div className="duel-topline">{head}</div>}
        <p className="muted">{connection === "reconnecting" ? "Can't reach the duel. Retrying…" : "Connecting to the duel…"}</p>
        {error && <p className="bad">{error}</p>}
      </div>
    );
  }

  // Which cards a "choose cards" prompt can be answered from on the board: all of them must be there.
  const unselect = prompt?.kind === "SelectUnselectCard" ? prompt : null;
  const pickCards = spec ? spec.cards : unselect ? [...unselect.select, ...unselect.unselect] : [];
  const pickOnBoard = pickCards.length > 0 && pickCards.every((c) => spotOf(c, board).kind === "board");

  // What's lit up on the board.
  const marks = new Map<string, Mark>();
  const actionMark: Mark = prompt?.kind === "SelectChain" ? "chain" : "action";
  for (const a of actions) {
    const spot = spotOf(a.card, board);
    if (spot.kind === "board") marks.set(cardKey(a.card), actionMark);
    else if (spot.kind === "pile") marks.set(spot.key, actionMark);
  }
  if (pickOnBoard && spec) {
    spec.cards.forEach((c, i) => marks.set(cardKey(c), picked.includes(i) ? "picked" : attacking ? "target" : "selectable"));
    if (attacking && attacker) marks.set(attacker, "picked");
  } else if (pickOnBoard && unselect) {
    unselect.select.forEach((c) => marks.set(cardKey(c), "selectable"));
    unselect.unselect.forEach((c) => marks.set(cardKey(c), "picked"));
  }
  const elsewhere = actions.filter((a) => spotOf(a.card, board).kind === "none");

  function openActions(card: CardRef, e: MouseEvent, list: Action[], extra: MenuItem[] = []) {
    // YGO-283: on a phone held upright the menu is a sheet with the card's text, so any card you know opens it.
    if (!list.length && !extra.length && (wide || !card.code)) return;
    const name = card.code ? card.name ?? "Card" : "Face-down card";
    setMenu(menuAt(e, name, card, [...list.map((a) => ({
      label: a.label,
      onSelect: () => {
        if (a.attack) {
          setAttacking(true);
          setAttacker(cardKey(a.card));
        }
        const zones = setZones(a, board!);
        if (zones) {
          setSetting({ action: a, zones });
          return;
        }
        answer(a.answer);
      },
    })), ...extra]));
  }

  function onCard(card: BoardCard, e: MouseEvent) {
    setHovered(card); // a tap on a phone shows the card too
    const key = cardKey(card);
    if (pickOnBoard && spec) {
      const i = spec.cards.findIndex((c) => cardKey(c) === key);
      if (i < 0) return;
      // One card to pick: the click is the answer (an attack's target, a single card), as long as it's a valid one.
      if (spec.max === 1 && spec.ok([i])) {
        setAttacking(false);
        answer({ cards: [i] });
      } else setPicked((p) => togglePick(p, i, spec.max));
      return;
    }
    if (pickOnBoard && unselect) {
      const s = unselect.select.findIndex((c) => cardKey(c) === key);
      const u = unselect.unselect.findIndex((c) => cardKey(c) === key);
      if (s >= 0) answer({ card: s });
      else if (u >= 0) answer({ card: unselect.select.length + u });
      return;
    }
    // YGO-188: an Xyz Monster's materials can always be looked at, yours or the opponent's, with or without a move to make.
    const materials = card.location === LOCATION.MZONE && !isFaceDown(card.position) ? card.materials ?? [] : [];
    const look: MenuItem[] = materials.length
      ? [{ label: `View Xyz Materials (${materials.length})`, onSelect: () => setPile({ seat: card.controller, pile: "materials", of: key }) }]
      : [];
    openActions(card, e, actions.filter((a) => cardKey(a.card) === key), look);
  }

  function onZone(key: string) {
    if (setting) {
      if (!setting.zones.has(key)) return;
      setSetZone(key);
      setSetting(null);
      answer(setting.action.answer);
      return;
    }
    if (prompt?.kind !== "SelectPlace") return;
    if (prompt.count === 1) {
      answer({ zones: [zoneAnswer(key)] });
      return;
    }
    setPickedZones((z) => (z.includes(key) ? z.filter((x) => x !== key) : z.length < prompt.count ? [...z, key] : z));
  }

  const myTurn = board.turnPlayer === board.seat;
  const finished = state.status !== "ACTIVE";

  // The dialog over the board, if the prompt is answered in one.
  let dialog: ReactNode = null;
  if (finished) {
    // After the last moves and Victory / Defeat have played (YGO-116).
    if (!animating) dialog = <ResultDialog state={state} match={hand.summary?.match ?? null} watch={watch}
      onNewHand={hand.handTest ? () => void hand.newHand() : undefined} />;
  } else if (prompt?.kind === "SelectChain" && !chainPicking && !quiet && !neverAsked
      && (!passable || respondMode === "manual")) {
    // YGO-121: the cards that can respond, as art: click one to chain it (a card with several effects opens its menu).
    // Manual (YGO-148) asks even with nothing to chain.
    const cards = chainCards(actions);
    // What the chain already aims at (YGO-252): the same badge as on the field, so you can tell which of two copies it is.
    const aimed = chainTargets(board);
    const pass = () => { if (battle) setQuietBattle(battle); answer({ pass: true }); };
    const passHint = battle ? "Not asked again this attack unless the battle changes or something is chained" : undefined;
    dialog = (
      <Dialog title={cards.length === 0 ? "Respond?" : `${cards.length} card${cards.length === 1 ? " can" : "s can"} be chained`}
        whenHidden={<button type="button" title={passHint} onClick={pass}>Don&apos;t respond</button>}>
        <ChainContext board={board} last={log[0]?.text} />
        <div className="duel-picker duel-chain-cards">
          {cards.map(({ card, list }) => (
            <Readable key={cardKey(card)} card={card}>
            <button type="button" className="duel-pick" title={list.map((a) => a.label).join("\n")}
              onMouseEnter={() => setHovered(card)} onFocus={() => setHovered(card)}
              onClick={(e) => (list.length === 1 ? answer(list[0].answer) : openActions(card, e, list))}>
              <span className="duel-pick-art">
                <CardFace card={card} />
                {aimed.has(cardKey(card)) && (
                  <span className="duel-targeted" title={`Targeted by Chain Link ${aimed.get(cardKey(card))!.join(", ")}`}>
                    ◎{aimed.get(cardKey(card))!.join(",")}
                  </span>
                )}
              </span>
              <small>{card.name ?? "Face-down card"}</small>
              {aimed.has(cardKey(card)) && <small className="duel-pick-aimed">Targeted by Chain Link {aimed.get(cardKey(card))!.join(", ")}</small>}
            </button>
            </Readable>
          ))}
        </div>
        <p className="muted">{cards.length === 0 ? "Nothing of yours can be chained now." : `${Click} a card to chain it.`}</p>
        <div className="duel-buttons">
          <button type="button" className="ghost" title={passHint} onClick={pass}>No</button>
        </div>
      </Dialog>
    );
  } else if (prompt && spec && !pickOnBoard) {
    dialog = (
      <Dialog title={promptTitle(prompt, board, attacking)}>
        <CardPicker spec={spec} picked={picked} setPicked={setPicked} board={board} answer={answer} onHover={setHovered} />
      </Dialog>
    );
  } else if (unselect && !pickOnBoard) {
    dialog = (
      <Dialog title={promptTitle(unselect, board)}>
        <UnselectPicker prompt={unselect} board={board} answer={answer} onHover={setHovered} />
      </Dialog>
    );
  } else if (prompt) {
    // Called, not rendered, so a prompt answered on the board gives no dialog at all.
    const body = DialogBody({ prompt, board, answer, onHover: setHovered, declarable, searchDeclarable });
    // An optional effect is the same kind of question as a chain (YGO-237): "no" from the folded dialog too.
    const no = prompt.kind === "SelectEffectYesNo"
      ? <button type="button" onClick={() => answer({ yes: false })}>Don&apos;t use it</button> : undefined;
    if (body) dialog = <Dialog title={promptTitle(prompt, board)} whenHidden={no}>{body}</Dialog>;
  }
  // YGO-183: cards an effect showed you, once nothing else is asked over the board.

  // YGO-284: the zone prompts' shortcut (Theo: keep asking for a zone, but make it quick on a phone).
  const freeZone = setting ? leftmostZone(setting.zones, board.seat)
    : prompt?.kind === "SelectPlace" && prompt.count === 1 && !playing ? leftmostZone(zones, board.seat) : null;
  const leftmost = freeZone ? () => onZone(freeZone) : null;
  const middle = (
    <MiddleBar prompt={prompt} playing={playing} finished={finished}
      error={error} clearError={clearError}>
      {setting ? (
        <>
          <span><strong>Set {setting.action.card.name ?? "the card"}</strong> <span className="muted">· {click} a highlighted zone</span></span>
          <span className="duel-middle-buttons">
            {leftmost && <button type="button" className="sm" onClick={leftmost}>Leftmost free</button>}
            <button type="button" className="sm ghost" onClick={() => setSetting(null)}>Cancel</button>
          </span>
        </>
      ) : <MiddleText replayLine={replay ? log[0]?.text ?? "" : undefined} watchLine={watch ? watchLine(state, playing, sides) : undefined}
        waitLine={sent ? (thinking ? (person ? "Sending" : "Your opponent is thinking") : "") : undefined} {...{ prompt, board, playing, finished, attacking, chainPicking, pickOnBoard, spec, picked, pickedZones,
        hasDialog: dialog !== null, elsewhere, hasActions: actions.length > 0, answer, setChainPicking, setAttacking, onHover: setHovered }}
        confirmPicks={() => answer({ cards: picked })} confirmZones={() => answer({ zones: pickedZones.map(zoneAnswer) })}
        openActions={openActions} leftmost={leftmost} />}
    </MiddleBar>
  );

  // YGO-240: the two players' panels. A spectator sees both names; a player sees their own name and picture, and the
  // opponent's name, or "Opponent" with its deck for a bot (a person's deck is never named: it's hidden information).
  // YGO-259: a person's picture shows on the other side too (and both to spectators): it isn't hidden, unlike a deck.
  // YGO-260: in a league match each player's roster name is the line under their name (Theo: the roster, never the
  // deck, so a deck's theme stays a surprise without anyone having to hide it).
  const botDeck = (name?: string | null) => name?.replace(/^\[Bot\]\s*/, "") || undefined;
  const players: { me: Player; them: Player } = watch
    ? {
      me: { name: watch.host, sub: watch.hostTeam ?? undefined, avatar: watch.hostAvatar },
      them: { name: watch.guest, sub: botDeck(watch.deck) ?? watch.guestTeam ?? undefined, avatar: watch.guestAvatar },
    }
    : {
      me: { name: session?.user?.displayName ?? "You", sub: hand.summary?.team ?? undefined, avatar: session?.user?.avatar },
      them: person ? { name: opponentName, sub: hand.summary?.opponentTeam ?? undefined, avatar: hand.summary?.opponentAvatar }
        : { name: "Opponent", sub: botDeck(hand.summary?.opponent) },
    };
  const turnLine = watching ? `${whoIs(sides, myTurn)}'s turn` : myTurn ? "Your turn" : person ? `${opponentName}'s turn` : "Opponent's turn";
  // The phases: on the line between the sides, or (Master Rule 4 and 5, whose middle row holds the Extra Monster Zones)
  // a rail in the left column from tablet width up and a column in your side's corner on a phone.
  const phases = <PhaseStrip board={board} prompt={playing ? null : prompt} answer={answer} pressed={pressed} />;
  const rail = wide && hasExtraMonsterZones(state.ruleset);
  // YGO-279: a Report button under a player's name while they show an upload (yours never; a spectator's for both).
  const reportFor = (seat: number, name: string) => {
    const theirs = duelLooks.reportable.filter((r) => r.seat === seat);
    if (theirs.length === 0) return undefined;
    const what = theirs.map((r) => r.what).join(" and ");
    const onReport = async () => {
      if (!(await confirm({
        title: `Report ${name}'s ${what}?`,
        message: `It's hidden for you on this device from now on, in every duel. A site admin looks at every report and takes down pictures that shouldn't be here.`,
        confirmLabel: "Report",
      }))) return;
      try {
        for (const r of theirs) await duelLooks.report(r.key);
        toast("Reported. Thanks for telling us.", "good");
      } catch (e) {
        toast(e instanceof Error ? `Hidden for you, but the report didn't send: ${e.message}` : "The report didn't send", "bad");
      }
    };
    return <button type="button" className="link duel-report" onClick={() => void onReport()} title={`Report ${name}'s uploaded ${what}`}>Report picture</button>;
  };

  const canConcede = !finished && inSeat && !hand.handTest;
  const askConcede = async () => {
    if (await confirm({ title: "Concede this duel?", message: "It counts as a loss.", confirmLabel: "Concede", danger: true })) concede();
  };

  return (
    <SidesContext.Provider value={sides}>
    <LooksContext.Provider value={duelLooks.looks}>
    <ReaderContext.Provider value={reader}>
    <div className={`duel-page ${watching ? "watching" : ""}`}>
      <div className="duel-topline">
        {head}
        {!watching && <BackLink match={hand.summary?.match ?? null} person={person} />}
        {watch && !watch.code && (
          <span className="duel-watching">
            Watching {watch.host} against the bot{watch.deck ? ` · the bot's deck: ${watch.deck.replace(/^\[Bot\]\s*/, "")}` : ""}
          </span>
        )}
        {/* The turn: here on a phone; from tablet width up the board's turn marker says it (YGO-240). */}
        <span className="duel-turn">Turn {board.turn} · {watching || (!myTurn && person) ? turnLine : turnLine.toLowerCase()}</span>
        {watching && !finished && <WatchBar state={state} sides={sides} />}
        {inSeat && !finished && <PersonBar state={state} name={opponentName} onClaim={async () => {
          if (await confirm({ title: "Claim the win?", message: `${opponentName} left the duel. It counts as a win for you.`,
            confirmLabel: "Claim the win" })) live.claim();
        }} />}
        {replay && <ReplayBar controls={replayed.controls} sealed={replayed.sealed} />}
        {connection === "reconnecting" && <span className="duel-badge warn">Reconnecting…</span>}
        {playing && <button type="button" className="sm ghost" onClick={skip}>Skip ▸▸</button>}
        {hand.handTest && !replay && <span className="duel-badge">Hand test</span>}
        {hand.summary?.hardBot && <span className="duel-badge" title="The bot plays its options out before it chooses">Hard bot</span>}
        {state.revealed && !replay && (
          <span className="duel-badge" title="You see the bot's hand, Set cards and Extra Deck, never its deck (site admins)">Revealed</span>
        )}
        {hand.handTest && !replay && (
          <span className="duel-new-hand">
            <button type="button" className="link sm" onClick={() => setTab("hand")}>Choose hand</button>
            <button type="button" className="sm" disabled={hand.dealing} onClick={() => void hand.newHand()}
                    title="Deal a new hand: the board clears and the duel starts again (your chosen cards stay chosen)">
              {hand.dealing ? "Dealing…" : "New hand"}
            </button>
          </span>
        )}
        {inSeat && hand.summary?.purpose === "PRACTICE" && <WatchLink duelId={duelId} />}
        {canConcede && <button type="button" className="link duel-concede" onClick={() => void askConcede()}>Concede</button>}
        {/* YGO-281: on a phone the site's top bar is gone during a duel; this menu holds what it and this line had. */}
        <DuelMenu duelId={inSeat && hand.summary?.purpose === "PRACTICE" ? duelId : null}
                  onConcede={canConcede ? () => void askConcede() : undefined} />
      </div>
      <RotateTip />

      <div className="duel-layout">
        <div className={`duel-board ${animate ? "" : "still"}`} ref={boardRef} style={{ "--fx-scale": scale } as CSSProperties}>
          {/* YGO-242: specks of light drifting up the sky behind the field (the stylesheet moves them; none when animations are off). */}
          <div className="duel-motes" aria-hidden="true">{MOTES.map((i) => <i key={i} />)}</div>
          <PlayerPanel player={players.them} mine={false} seat={1 - board.seat} lp={fx.lp[1 - board.seat] ?? board.lp[1 - board.seat]}
            active={!myTurn} pops={fx.pops} countMs={animate && !instant ? 500 * scale : 0} extra={reportFor(1 - board.seat, players.them.name)} />
          <TurnMarker turn={board.turn} whose={turnLine} mine={myTurn} rail={rail ? phases : undefined} />
          <Field board={board} ruleset={state.ruleset} spectator={watch ? { bottom: watch.host, top: watch.guest } : undefined} marks={marks} pickableZones={setting ? setting.zones : zones} pickedZones={new Set(pickedZones)} onCard={onCard}
            onHover={setHovered} onZone={onZone} middle={sideways ? null : middle} links={fx.links} peeks={peeks}
            linked={hovered ? relatedKeys(board, cardKey(hovered)) : undefined} targeted={chainTargets(board)}
            onPile={togglePile} phases={rail ? undefined : phases} />
          <PlayerPanel player={players.me} mine seat={board.seat} lp={fx.lp[board.seat] ?? board.lp[board.seat]}
            active={myTurn} pops={fx.pops} countMs={animate && !instant ? 500 * scale : 0}
            extra={watching ? reportFor(board.seat, players.me.name) : undefined} />
          <div className="duel-fx" ref={fxRef} aria-hidden="true" />
          <LifeChanges pops={fx.pops} seat={board.seat} />
          {pile && (
            <PileDialog board={board} {...pile} actions={actions} actionMark={actionMark} onClose={() => setPile(null)}
              onHover={setHovered} openActions={openActions} names={replayed.names}
              onSave={replay && replayed.decks?.[pile.seat === board.seat ? "me" : "opponent"]
                ? () => void saveDeck(pile.seat === board.seat ? "me" : "opponent") : undefined} />
          )}
          {dialog && !pile && <div className="duel-dialog-layer">{dialog}</div>}
          {banner && (
            <div key={banner.key} className={`duel-turn-banner ${banner.mine ? "mine" : ""}`} aria-live="polite">
              <span>{banner.text}</span>
            </div>
          )}
          {fx.toss && <TossStrip toss={fx.toss} mine={fx.toss.player === board.seat} />}
          {fx.call && <CallStrip call={fx.call} mine={fx.call.player === board.seat} />}
          {/* YGO-243: a player's ace, summoned for the first time. A click takes it down and stops waiting for it. */}
          {fx.ace && (
            <AceIntro key={fx.ace.id} ace={fx.ace} mine={fx.ace.seat === board.seat} art={cardImages}
              owner={fx.ace.seat === board.seat && !watching ? "Your ace" : `${(fx.ace.seat === board.seat ? players.me : players.them).name}'s ace`}
              onSkip={() => { fx.dismissAce(); cut(); }} />
          )}
          {fx.ending && <EndOverlay state={state} />}
        </div>

        {sideways && <div className="duel-side-ask">{middle}</div>}
        <aside className="duel-sidebar">
          <nav className="tabs small duel-tabs" aria-label="Side panel" role="tablist">
            {(hand.handTest && !replay ? HAND_TEST_TABS : SIDE_TABS).map(([id, label]) => (
              <button key={id} type="button" role="tab" aria-selected={tab === id} className={tab === id ? "active" : ""}
                onClick={() => setTab(id)}>
                {label}
                {id === "log" && unseen > 0 && <span className="tab-count">{unseen}</span>}
              </button>
            ))}
          </nav>
          {tab === "hand" && <HandTestPanel duelId={duelId} dealing={hand.dealing} onDeal={(h, second) => void hand.newHand({ hand: h, second })} />}
          {tab === "card" && <CardPreview card={hovered} board={board} />}
          {tab === "log" && <EventLog entries={log} />}
          {tab === "settings" && <Settings {...{ speed, setSpeed, motion, setMotion, volume, setVolume, shake, setShake, aceIntros, setAceIntros, theme, setTheme, othersUploads, setOthersUploads }}
            respond={inSeat ? { mode: respondMode, set: setRespond, person } : undefined}
            preview={(n: SoundName = "summon") => sfx.play(n)} />}
        </aside>
        {inSeat && !finished && <PhaseActions prompt={playing ? null : prompt} answer={answer} pressed={pressed} />}
      </div>
      {menu && <ActionMenu menu={menu} onClose={closeMenu} sheet={!wide}
        read={!wide && menu.card?.code ? <CardPreview card={menu.card} board={board} /> : undefined} />}
      {reading && <CardReader onClose={closeReader}><CardPreview card={reading} board={board} /></CardReader>}
    </div>
    </ReaderContext.Provider>
    </LooksContext.Provider>
    </SidesContext.Provider>
  );
}

/** The middle bar's line for a spectator (YGO-193): whose move it is. */
function watchLine(state: DuelState, playing: boolean, sides: Sides): string {
  const board = state.board;
  if (playing) return `${whoIs(sides, board.turnPlayer === board.seat)} plays…`;
  if (state.waitingFor === null) return "";
  return `${whoIs(sides, state.waitingFor === "you")} to play…`;
}

/**
 * A replay's controls (YGO-125): back and forward a step, play or pause (playing goes on into the next turn), and a turn
 * to jump to. Space plays or pauses; the arrow keys step.
 */
function ReplayBar({ controls: c, sealed }: { controls: ReplayControls; sealed?: "match" | "gauntlet" | null }) {
  useEffect(() => {
    const keys = (e: KeyboardEvent) => {
      if (e.target instanceof HTMLInputElement || e.target instanceof HTMLSelectElement) return;
      if (e.key === " ") { e.preventDefault(); if (c.paused) c.play(); else c.pause(); }
      else if (e.key === "ArrowRight") c.next();
      else if (e.key === "ArrowLeft") c.previous();
    };
    document.addEventListener("keydown", keys);
    return () => document.removeEventListener("keydown", keys);
  }, [c]);
  const atStart = c.turn <= 1 && c.step <= 0;
  const atEnd = c.atEnd;
  return (
    <span className="duel-replay-bar" role="group" aria-label="Replay">
      <span className="duel-badge">Replay</span>
      <button type="button" className="sm ghost" onClick={c.previous} disabled={atStart || c.loading} aria-label="Step back" title="Step back (←)">◀</button>
      {c.paused
        ? <button type="button" className="sm primary" onClick={c.play} disabled={c.loading} title="Play (space)">{atEnd ? "Replay again" : "Play"}</button>
        : <button type="button" className="sm" onClick={c.pause} title="Pause (space)">Pause</button>}
      <button type="button" className="sm ghost" onClick={c.next} disabled={atEnd || c.loading} aria-label="Step forward" title="Step forward (→)">▶</button>
      <label className="duel-replay-turn">
        Turn{" "}
        <Select className="compact sm" value={String(c.turn)} onChange={(v) => c.goToTurn(Number(v))} ariaLabel="Go to turn"
                options={numberOptions(Array.from({ length: c.turns }, (_, i) => i + 1))} />{" "}
        of {c.turns}
      </label>
      <span className="muted small">step {c.steps ? c.step + 1 : 0}/{c.steps}</span>
      {/* YGO-291 (Theo): what the opponent never showed stays hidden while the match, or the Gauntlet, goes on. */}
      {sealed && <span className="muted small">As you saw it: the rest shows once the {sealed === "match" ? "match" : "Gauntlet"} is over</span>}
    </span>
  );
}

// ---- the bar between the two sides

// `word`: the phase's name without "Phase", where there is room for it (YGO-240); `short` where there isn't (a phone).
const PHASES: { name: string; word: string; short: string; is: (p: number) => boolean }[] = [
  { name: "Draw Phase", word: "Draw", short: "DP", is: (p) => p === 0x1 },
  { name: "Standby Phase", word: "Standby", short: "SP", is: (p) => p === 0x2 },
  { name: "Main Phase 1", word: "Main 1", short: "M1", is: (p) => p === 0x4 },
  { name: "Battle Phase", word: "Battle", short: "BP", is: (p) => p >= 0x8 && p <= 0x80 },
  { name: "Main Phase 2", word: "Main 2", short: "M2", is: (p) => p === 0x100 },
  { name: "End Phase", word: "End", short: "EP", is: (p) => p === 0x200 },
];

/**
 * The two moves a turn is made of, as big buttons (YGO-240): on to the Battle Phase (or, from it, to Main Phase 2), and
 * ending the turn. The same moves as the phase track's buttons; greyed while they can't be made.
 */
function PhaseActions({ prompt, answer, pressed }: {
  prompt: Prompt | null; answer: (a: Answer) => void;
  /** The move just sent (YGO-302): its button stays lit, busy, until the duel service replies. */
  pressed: "BP" | "M2" | "EP" | null;
}) {
  const go = phaseMoves(prompt);
  const inBattle = prompt?.kind === "SelectBattleCmd" || pressed === "M2";
  const next = inBattle ? go.M2 : go.BP;
  const nextSent = pressed === (inBattle ? "M2" : "BP");
  const busy = <span className="spinner" aria-hidden="true" />;
  return (
    <div className="duel-actions">
      <button type="button" className={`duel-action-next${nextSent ? " sent" : ""}`} disabled={!next} aria-busy={nextSent || undefined}
        onClick={() => next && answer(next)} title={inBattle ? "Go to Main Phase 2" : "Go to the Battle Phase"}>
        {nextSent && busy}{inBattle ? "Main 2" : "Battle"}
      </button>
      <button type="button" className={`duel-action-end${pressed === "EP" ? " sent" : ""}`} disabled={!go.EP}
        aria-busy={pressed === "EP" || undefined} onClick={() => go.EP && answer(go.EP)}>
        {pressed === "EP" && busy}End turn
      </button>
    </div>
  );
}

/** A phase's word and its short name: the stylesheet shows the one there is room for. */
function phaseLabel(p: { word: string; short: string }) {
  return <><span className="duel-phase-word">{p.word}</span><span className="duel-phase-short">{p.short}</span></>;
}

/**
 * The turn's phases, the current one lit. On your turn the ones you can move to are buttons: Battle Phase from Main
 * Phase 1, Main Phase 2 from the Battle Phase, and End Phase (ending your turn) from either.
 */
function PhaseStrip({ board, prompt, answer, pressed }: {
  board: Board; prompt: Prompt | null; answer: (a: Answer) => void; pressed: "BP" | "M2" | "EP" | null;
}) {
  const go = phaseMoves(prompt);
  const mine = board.turnPlayer === board.seat;
  // A light behind the current phase that slides to the next (YGO-116), measured after each render.
  const list = useRef<HTMLOListElement>(null);
  const light = useRef<HTMLLIElement>(null);
  const placed = useRef(false);
  // `jump`: no slide (the first place, or the strip changed size, as when a phone turns: YGO-282).
  const place = useCallback((jump: boolean) => {
    const el = light.current, cur = list.current?.querySelector<HTMLElement>("li.current");
    if (!el) return;
    if (!cur) { el.style.opacity = "0"; return; }
    if (jump) el.style.transition = "none";
    el.style.opacity = "1";
    // A column of phases (YGO-154) or a row: the light follows either way.
    el.style.width = `${cur.offsetWidth}px`;
    el.style.height = `${cur.offsetHeight}px`;
    el.style.transform = `translate(${cur.offsetLeft}px, ${cur.offsetTop}px)`;
    if (jump) { void el.offsetWidth; el.style.transition = ""; }
  }, []);
  useLayoutEffect(() => {
    place(!placed.current);
    placed.current = true;
  });
  // Measured after each render, the light stayed where the phase had been when the screen changed size (YGO-282).
  useEffect(() => {
    const strip = list.current;
    if (!strip || typeof ResizeObserver === "undefined") return;
    const watch = new ResizeObserver(() => place(true));
    watch.observe(strip);
    return () => watch.disconnect();
  }, [place]);
  return (
    <ol ref={list} className={`duel-phases ${mine ? "mine" : "theirs"}`} aria-label="Phases">
      <li ref={light} className="duel-phase-light" aria-hidden="true" />
      {PHASES.map((p) => {
        const current = p.is(board.phase);
        const to = (go as Record<string, Answer | null>)[p.short] ?? null;
        const label = p.short === "EP" ? "End your turn" : `Go to the ${p.name}`;
        return (
          <li key={p.short} className={`${current ? "current" : ""}${pressed === p.short ? " sent" : ""}`} aria-current={current ? "step" : undefined}>
            {to ? (
              <button type="button" onClick={() => answer(to)} title={label} aria-label={label}>{phaseLabel(p)}</button>
            ) : (
              <span title={p.name}>{phaseLabel(p)}</span>
            )}
          </li>
        );
      })}
    </ol>
  );
}

function MiddleBar({ prompt, playing, finished, error, clearError, children }: {
  prompt: Prompt | null; playing: boolean; finished: boolean;
  error: string | null; clearError: () => void; children: ReactNode;
}) {
  return (
    <div className={`duel-middle ${prompt && !playing && !finished ? "asking" : ""}`}>
      <div className="duel-middle-text">
        {children}
        {error && (
          <p className="bad duel-error" role="alert">{error} <button type="button" className="link" onClick={clearError}>OK</button></p>
        )}
      </div>
    </div>
  );
}

function MiddleText(props: {
  prompt: Prompt | null; board: Board; playing: boolean; finished: boolean; attacking: boolean; chainPicking: boolean;
  pickOnBoard: boolean; spec: ReturnType<typeof pickSpec>; picked: number[]; pickedZones: string[]; hasDialog: boolean;
  elsewhere: Action[]; hasActions: boolean; answer: (a: Answer) => void; setChainPicking: (b: boolean) => void; setAttacking: (b: boolean) => void;
  onHover: (c: CardRef) => void; confirmPicks: () => void; confirmZones: () => void;
  openActions: (card: CardRef, e: MouseEvent, list: Action[]) => void;
  /** YGO-284: picks the leftmost free zone of a one-zone prompt (null when there's no such prompt). */
  leftmost: (() => void) | null;
  /** A replay (YGO-125): the bar says what just happened instead of waiting for anyone. */
  replayLine?: string;
  /** A spectator (YGO-193): the bar says whose move it is. */
  watchLine?: string;
  /**
   * Your answer is on its way (YGO-302): the bar says the bot is thinking (against a person, that it's sending) once
   * the wait shows; empty until then, so a quick reply doesn't flicker.
   */
  waitLine?: string;
}) {
  const { prompt, board, answer } = props;
  if (props.finished) return <strong>Duel over</strong>;
  if (props.replayLine !== undefined) return <span className="muted">{props.replayLine || "Replay"}</span>;
  if (props.watchLine !== undefined) return <span className="muted">{props.watchLine}</span>;
  if (props.playing) return <span className="muted">{board.turnPlayer === board.seat ? "Your opponent responds…" : "Your opponent's move…"}</span>;
  if (props.waitLine !== undefined) {
    return (
      <span className="duel-thinking" role="status">
        {props.waitLine ? <>{props.waitLine}<span className="duel-thinking-dots" aria-hidden="true"><i /><i /><i /></span></> : "\u00a0"}
      </span>
    );
  }
  if (!prompt) return <span className="muted">Waiting for your opponent…</span>;
  if (props.hasDialog) return <span className="muted">{promptTitle(prompt, board, props.attacking)}</span>;

  const others = props.elsewhere.length > 0 && (
    <span className="duel-elsewhere">
      {props.elsewhere.map((a, i) => (
        <button key={i} type="button" className="sm ghost" onMouseEnter={() => props.onHover(a.card)}
          onClick={(e) => props.openActions(a.card, e, [a])}>
          {a.card.name ?? "Card"} ({where(a.card, board)})
        </button>
      ))}
    </span>
  );

  switch (prompt.kind) {
    case "SelectIdleCmd":
    case "SelectBattleCmd":
      return (
        <>
          <span>
            <strong>{promptTitle(prompt, board)}</strong>{" "}
            <span className="muted">
              · {props.hasActions ? `${click} a card with a lit outline`
                : prompt.kind === "SelectBattleCmd" ? "nothing can attack: move on with the phases" : "nothing to play: move on with the phases"}
            </span>
          </span>
          {others}
        </>
      );
    case "SelectChain": {
      const link = board.chain.length + 1;
      return (
        <>
          {prompt.forced ? (
            <span>
              <strong>Mandatory effects:</strong>{" "}
              <span className="muted">{click} the one to make Chain Link {link}. The last one chained resolves first.</span>
            </span>
          ) : (
            <span><strong>{Click} a flashing card to chain it</strong> <span className="muted">· Chain Link {link}</span></span>
          )}
          {others}
          {!prompt.forced && (
            <span className="duel-middle-buttons">
              <button type="button" className="sm ghost" onClick={() => props.setChainPicking(false)}>Back</button>
              <button type="button" className="sm" onClick={() => answer({ pass: true })}>Don&apos;t respond</button>
            </span>
          )}
        </>
      );
    }
    case "SelectPlace":
      return (
        <>
          <span><strong>{promptTitle(prompt, board)}</strong> <span className="muted">· {click} a highlighted zone</span></span>
          {props.leftmost && (
            <span className="duel-middle-buttons">
              <button type="button" className="sm" onClick={props.leftmost}>Leftmost free</button>
            </span>
          )}
          {prompt.count > 1 && (
            <span className="duel-middle-buttons">
              <button type="button" className="sm primary" disabled={props.pickedZones.length !== prompt.count} onClick={props.confirmZones}>
                Confirm {props.pickedZones.length}/{prompt.count}
              </button>
            </span>
          )}
        </>
      );
    case "SelectUnselectCard":
      return (
        <>
          <span><strong>{promptTitle(prompt, board)}</strong> <span className="muted">· {click} the highlighted cards</span></span>
          {(prompt.finishable || prompt.cancelable) && (
            <span className="duel-middle-buttons">
              <button type="button" className="sm" onClick={() => answer({ finish: true })}>{prompt.finishable ? "Done" : "Cancel"}</button>
            </span>
          )}
        </>
      );
    default: {
      const spec = props.spec;
      if (!spec || !props.pickOnBoard) return <strong>{promptTitle(prompt, board)}</strong>;
      const instant = spec.max === 1;
      return (
        <>
          <span>
            <strong>{promptTitle(prompt, board, props.attacking)}</strong>{" "}
            <span className="muted">
              · {spec.status ? spec.status(props.picked) : instant ? `${click} one` : `${props.picked.length} picked`}
            </span>
          </span>
          <span className="duel-middle-buttons">
            {spec.cancelable && (
              <button type="button" className="sm ghost" onClick={() => { props.setAttacking(false); answer({ cancel: true }); }}>Cancel</button>
            )}
            {!instant && (
              <button type="button" className="sm primary" disabled={!spec.ok(props.picked)} onClick={props.confirmPicks}>Confirm</button>
            )}
          </span>
        </>
      );
    }
  }
}

/**
 * Why "respond?" is asked: the chain so far, or else the last thing that happened (the log's newest line: the moment
 * itself may have come in an earlier update) and when.
 */
function ChainContext({ board, last }: { board: Board; last?: string }) {
  const sides = useContext(SidesContext);
  if (board.chain.length) {
    return (
      <ol className="duel-chain">
        {board.chain.map((c, i) => (
          <li key={i}>
            <span className="muted">Chain Link {i + 1}:</span> {c.player === board.seat ? "you" : "opponent"} ·{" "}
            <strong>{c.name ?? "a card"}</strong>{c.descriptionText ? ` (${c.descriptionText})` : ""}
            {c.targets && c.targets.length > 0 && <span className="duel-chain-targets"> → {c.targets.map((t) => named(board, t, sides)).join(", ")}</span>}
          </li>
        ))}
      </ol>
    );
  }
  const when = `${whose(sides, board.turnPlayer === board.seat)} ${phaseName(board.phase)}`;
  return <p className="duel-context">{last ? `${last}. ` : ""}<span className="muted">{when}.</span></p>;
}

// ---- around the board

const MOTES = [0, 1, 2, 3, 4, 5, 6, 7, 8];

/** A soft tick as the turn moves to its next phase (YGO-242); a new turn has its own sound. */
function usePhaseSound(board: Board | null, sfx: Sfx) {
  const seen = useRef<string | null>(null);
  const turn = board?.turn ?? null, phase = board?.phase ?? null;
  useEffect(() => {
    if (turn === null) return;
    const [lastTurn] = seen.current?.split(":") ?? [];
    const changed = seen.current !== null && seen.current !== `${turn}:${phase}` && lastTurn === String(turn);
    seen.current = `${turn}:${phase}`;
    if (changed) sfx.play("phase");
  }, [turn, phase, sfx]);
}

/**
 * "Your turn" / "Opponent's turn" across the board for a moment when the turn changes (not when the page opens). Its
 * key restarts the CSS animation if turns change quickly (a skip).
 */
function useTurnBanner(board: Board | null, sfx: Sfx, sides: Sides = PLAYER_SIDES): { text: string; mine: boolean; key: number } | null {
  const [banner, setBanner] = useState<{ text: string; mine: boolean; key: number } | null>(null);
  const seen = useRef<number | null>(null);
  const turn = board?.turn ?? null;
  const mine = board ? board.turnPlayer === board.seat : false;
  useEffect(() => {
    if (turn === null) return;
    const first = seen.current === null;
    if (seen.current === turn) return;
    seen.current = turn;
    if (first) return;
    setBanner({ text: `${whose(sides, mine)} turn`, mine, key: turn });
    sfx.play(mine ? "yourTurn" : "theirTurn");
    const t = setTimeout(() => setBanner(null), BANNER_MS);
    return () => clearTimeout(t);
  }, [turn, mine, sfx, sides]);
  return banner;
}

/**
 * Coins or dice over the board (YGO-116): each spins, then shows its result, before the effect uses them. Whose toss
 * it is in the corner. The log keeps the results.
 */
function TossStrip({ toss, mine }: { toss: Toss; mine: boolean }) {
  const sides = useContext(SidesContext);
  const n = toss.results.length;
  const what = toss.coins ? (n === 1 ? "Coin toss" : `${n} coin tosses`) : (n === 1 ? "Die roll" : `${n} dice`);
  return (
    <div key={toss.id} className="duel-toss" role="status" style={{ "--toss-ms": `${toss.ms}ms` } as CSSProperties}>
      <span className="duel-toss-title">{whose(sides, mine)} {what.toLowerCase()}</span>
      <span className="duel-toss-items">
        {toss.results.map((r, i) => (
          <span key={i} className={`duel-toss-item ${toss.coins ? (r ? "heads" : "tails") : "die"}`}
            style={{ animationDelay: `${i * 120}ms` } as CSSProperties}>
            {toss.coins ? (r ? "Heads" : "Tails") : r}
          </span>
        ))}
      </span>
    </div>
  );
}

/** What the opponent called or declared for an effect (YGO-255), over the board like a coin toss. */
function CallStrip({ call, mine }: { call: Call; mine: boolean }) {
  const sides = useContext(SidesContext);
  return (
    <div key={call.id} className="duel-toss duel-call" role="status" style={{ "--toss-ms": `${call.ms}ms` } as CSSProperties}>
      <span className="duel-toss-title">{whose(sides, mine)} {call.declared ? "declaration" : "call"}</span>
      <span className="duel-call-text">{call.text}</span>
    </div>
  );
}

/** "Victory" / "Defeat" across the board when the duel ends, before the result dialog (YGO-116). */
function EndOverlay({ state }: { state: DuelState }) {
  const sides = useContext(SidesContext);
  const r = state.result;
  const you = state.player ?? 0;
  // A spectator (YGO-193) sees who won: the host is player 0, at the bottom.
  const text = !r ? "Duel over" : r.winner === null ? "Draw" : sides.spectator ? `${whoIs(sides, r.winner === 0)} wins`
    : r.winner === you ? "Victory" : "Defeat";
  const kind = !r || r.winner === null || sides.spectator ? "draw" : r.winner === you ? "win" : "lose";
  return (
    <div className={`duel-end ${kind}`} aria-live="polite">
      <span>{text}</span>
    </div>
  );
}

/** How a game ended, for a spectator (YGO-193): who won and how, then what comes next (the watch page's `after`). */
function WatchResult({ state, watch }: { state: DuelState; watch: Watching }) {
  const r = state.result;
  const name = (player: number) => (player === 0 ? watch.host : watch.guest);
  const winner = r?.winner ?? null;
  const loser = winner === null ? null : name(1 - winner);
  const heading = !r ? "Game over" : winner === null ? "Draw" : `${name(winner)} wins`;
  const how: Record<string, string> = {
    LP: "Life Points ran out", DECK_OUT: "couldn't draw", CARD_EFFECT: "a card's own win condition", DRAW: "a draw",
    CONCEDED: `${loser} conceded`, TIMEOUT: `${loser} ran out of time`, ABANDONED: `${loser} left the duel`,
  };
  return (
    <Dialog title={heading}>
      {r && <p className="muted">{how[r.reason]} · {r.turns} turn{r.turns === 1 ? "" : "s"}</p>}
      {watch.after && <p>{watch.after}</p>}
    </Dialog>
  );
}

/**
 * A practice duel's "Copy link to watch" (YGO-194): its own link, which anyone else signed in opens as a spectator
 * (neither hand nor Set card shown; the bot's moves played out like a person's).
 */
function useCopyWatchLink(duelId: string | null) {
  const toast = useToast();
  return async () => {
    if (!duelId) return;
    const link = `${location.origin}/duels/${duelId}`;
    try {
      await navigator.clipboard.writeText(link);
      toast("Link copied: anyone signed in who opens it watches this duel", "good");
    } catch {
      toast(`Couldn't copy: the link is ${link}`, "bad");
    }
  };
}

/**
 * While a duel is open (YGO-281): on a phone, held either way, the site's top bar and footer give their room to the
 * board (the stylesheet, `html.duel-screen`); the duel's own line and its menu take their place.
 */
function useDuelScreen() {
  useEffect(() => {
    document.documentElement.classList.add("duel-screen");
    // YGO-286: the whole screen. Without viewport-fit=cover, Safari on an iPhone with a notch holds the page in from both
    // sides when it's turned sideways (an iPhone 14's 844 px became about 750), under the sideways layout's 761, so the
    // upright layout showed at full width with a board taller than the screen. The stylesheet keeps the duel clear of
    // the notch and the home bar (env(safe-area-inset-*)). Other pages keep the inset view.
    const meta = document.querySelector<HTMLMetaElement>('meta[name="viewport"]');
    const before = meta?.content;
    if (meta && before && !before.includes("viewport-fit")) meta.content = `${before}, viewport-fit=cover`;
    return () => {
      document.documentElement.classList.remove("duel-screen");
      if (meta && before !== undefined) meta.content = before;
    };
  }, []);
}

/**
 * The duel's menu on a phone (YGO-281, Theo: the duel goes full screen there): the duel's own actions (copy the watch
 * link, concede) and the site's main pages, which the hidden top bar had. Wider screens keep the top bar, and the
 * line's own links, and never show it.
 */
function DuelMenu({ duelId, onConcede }: { duelId: string | null; onConcede?: () => void }) {
  const copy = useCopyWatchLink(duelId);
  const items: HeaderMenuItem[] = [];
  if (duelId) items.push({ kind: "button", label: "Copy link to watch", hint: "Anyone signed in can watch, without seeing your hand", onClick: () => void copy() });
  if (onConcede) items.push({ kind: "button", label: "Concede", hint: "It counts as a loss", danger: true, onClick: onConcede });
  if (items.length) items.push({ kind: "divider" });
  // The top bar's pages (App.tsx), in its order.
  items.push(
    { kind: "link", to: "/", label: "Home" },
    { kind: "link", to: "/gauntlets", label: "Gauntlet" },
    { kind: "link", to: "/duels", label: "Bot Duel" },
    { kind: "link", to: "/duels/players", label: "Player Duel" },
    { kind: "link", to: "/leagues", label: "Leagues" },
    { kind: "link", to: "/decks", label: "Decks" },
    { kind: "link", to: "/cards", label: "Card Database" },
  );
  return <HeaderMenu className="duel-phone-menu" label="Menu" align="right" items={items}
                     trigger={<>Menu <span className="menu-caret" aria-hidden="true" /></>} />;
}

/**
 * Once, on a phone held upright (YGO-282, Theo: "landscape best"): the board is bigger sideways. Only where turning the
 * phone gets the sideways layout (a screen at least 761px long); turning it, or the ✕, puts the tip away for good.
 */
function RotateTip() {
  const upright = useMediaQuery(UPRIGHT_PHONE);
  const sideways = useMediaQuery(SIDEWAYS);
  const [seen, setSeen] = useStored(ROTATE_TIP_KEY, readSeen, writeSeen);
  useEffect(() => { if (sideways && !seen) setSeen(true); }, [sideways, seen, setSeen]);
  const roomy = Math.max(window.screen.width, window.screen.height) >= 761;
  if (seen || !upright || !roomy) return null;
  return (
    <p className="duel-rotate-tip" role="note">
      <span className="duel-rotate-icon" aria-hidden="true">⟳</span>
      <span>Turn your phone for a bigger board</span>
      <button type="button" className="link" onClick={() => setSeen(true)} aria-label="Hide this tip">✕</button>
    </p>
  );
}
const UPRIGHT_PHONE = "(max-width: 760px) and (pointer: coarse) and (orientation: portrait)";
const ROTATE_TIP_KEY = "duel.rotateTip";
const readSeen = (s: string | null) => s === "seen";
const writeSeen = (v: boolean) => (v ? "seen" : "");

function WatchLink({ duelId }: { duelId: string }) {
  const copy = useCopyWatchLink(duelId);
  return (
    <button type="button" className="link sm duel-share" onClick={() => void copy()}
            title="Anyone signed in with the link can watch this duel live, without seeing your hand">
      Copy link to watch
    </button>
  );
}

/**
 * Back to where the duel came from: a game of a match against a person goes back to its match page (YGO-148), any other
 * duel against a person to Player Duel, the rest to the bot's Duels page.
 */
function BackLink({ match, person }: { match: string | null; person: boolean }) {
  if (match) return <Link to={`/duels/match/${match}`}>← The match</Link>;
  if (person) return <Link to="/duels/players">← Player Duel</Link>;
  return <Link to="/duels">← Duels</Link>;
}

function ResultDialog({ state, match, onNewHand, watch }: {
  state: DuelState; match: string | null; onNewHand?: () => void; watch?: Watching;
}) {
  const r = state.result;
  if (watch && state.status !== "VOID") return <WatchResult state={state} watch={watch} />;
  if (state.status === "VOID") {
    return (
      <Dialog title="This duel can't go on" hideable={false}>
        <p>The duel engine changed since it started, so it can't be resumed.</p>
        {match ? <Link to={`/duels/match/${match}`} className="button primary">Back to the match</Link>
          : <Link to="/duels" className="button">Back to duels</Link>}
      </Dialog>
    );
  }
  const you = state.player ?? 0; // player 0 of bot duels; a person's opponent may be player 0 (YGO-148)
  const won = r?.winner === you;
  const heading = !r ? "Duel over" : r.winner === null ? "Draw" : won ? "You win!" : "You lose";
  const how: Record<string, string> = {
    LP: "Life Points ran out", DECK_OUT: "couldn't draw", CARD_EFFECT: "a card's own win condition", DRAW: "a draw",
    CONCEDED: won ? "your opponent conceded" : "you conceded",
    TIMEOUT: won ? "your opponent ran out of time" : "you ran out of time",
    ABANDONED: won ? "your opponent left the duel" : "you left the duel",
  };
  return (
    <Dialog title={heading} tone={!r || r.winner === null ? undefined : won ? "win" : "lose"}>
      {r && <p className="muted">{how[r.reason]} · {r.turns} turn{r.turns === 1 ? "" : "s"}</p>}
      <div className="duel-buttons">
        {onNewHand && <button type="button" className="primary" onClick={onNewHand}>New hand</button>}
        {match ? <Link to={`/duels/match/${match}`} className="button primary">Back to the match</Link>
          : <Link to="/duels" className="button">Back to duels</Link>}
      </div>
    </Dialog>
  );
}

/** A Graveyard or banished pile, over the board: hover a card to read it; one with a lit outline has actions. */
function PileDialog({ board, seat, pile, of, actions, actionMark, onClose, onHover, openActions, names = {}, onSave }: {
  board: Board; seat: number; pile: Pile | "materials"; of?: string; actions: Action[]; actionMark: Mark; onClose: () => void;
  onHover: (c: CardRef) => void; openActions: (card: CardRef, e: MouseEvent, list: Action[]) => void;
  /** A replay's card names by passcode, for its decks' cards (YGO-154). */
  names?: Record<string, string>;
  /** A replay's deck (YGO-154): saves the deck as brought to the duel. */
  onSave?: () => void;
}) {
  const sides = useContext(SidesContext);
  const side = seat === board.seat ? board.me : board.opponent;
  const xyz = pile === "materials" ? side.monsters.find((c) => c && cardKey(c) === of) ?? null : null;
  // Your Deck, live (YGO-305): what's left, sorted like the deck editor; a replay's is in order instead (YGO-154).
  const contents = pile === "deck" && !side.deck;
  const cards = pile === "graveyard" ? side.graveyard : pile === "banished" ? side.banished : pile === "deck"
    ? (contents ? editorOrder(side.deckCards ?? []) : deckCards(side.deck ?? [], seat, names))
    : pile === "materials" ? materialCards(xyz) : side.extra ?? [];
  const what = pile === "graveyard" ? "Graveyard" : pile === "banished" ? "banished cards" : pile === "deck" ? "Deck"
    : "Extra Deck";
  // The opponent's Extra Deck shows its face-up cards only (YGO-188: Pendulum Monsters); the count is the whole pile's.
  const hidden = pile === "extra" && seat !== board.seat ? Math.max(0, side.extraCount - cards.length) : 0;
  const ownExtra = pile === "extra" && seat === board.seat;
  const title = pile === "materials" ? `Xyz Materials of ${xyz?.name ?? "a monster"} (${cards.length})`
    : `${whose(sides, seat === board.seat)} ${what} (${cards.length + hidden})`;
  const ownActions = (c: CardRef) =>
    actions.filter((a) => spotOf(a.card, board).kind === "pile" && cardKey(a.card) === cardKey(c));
  const anyActions = cards.some((c) => ownActions(c).length > 0);
  useEffect(() => {
    const esc = (e: KeyboardEvent) => e.key === "Escape" && onClose();
    document.addEventListener("keydown", esc);
    return () => document.removeEventListener("keydown", esc);
  }, [onClose]);
  return (
    <div className="duel-dialog-layer">
      <section className="duel-dialog" role="dialog" aria-label={title}>
        <header>
          <h2>{title}</h2>
          <button type="button" className="link" onClick={onClose}>Close</button>
        </header>
        {pile === "deck" && cards.length > 0 && <p className="muted small">{contents
          ? "Sorted like the deck editor, not in Deck order."
          : "In order: the first card is drawn next."}</p>}
        {pile === "materials" && cards.length > 1 && <p className="muted small">The top material first.</p>}
        {hidden > 0 && <p className="muted small">Face-up cards only: {hidden} face-down {hidden === 1 ? "card stays" : "cards stay"} hidden.</p>}
        {cards.length === 0 ? <p className="muted">Empty.</p> : (
          <div className="duel-picker">
            {(contents ? cards : [...cards].reverse()).map((c) => {
              const own = ownActions(c);
              return (
                <Readable key={c.sequence} card={c}>
                <button type="button" className={`duel-pick ${own.length ? actionMark : ""}`}
                  onMouseEnter={() => onHover(c)} onClick={(e) => { onHover(c); openActions(c, e, own); }}>
                  {/* Banished face-down (Different Dimension Capsule, YGO-141): a card back; yours keeps its name. Your own
                      Extra Deck shows every card's face, the face-up ones (Pendulum Monsters, YGO-188) marked. */}
                  {isFaceDown(c.position) && pile !== "deck" && !ownExtra ? <CardBack seat={backSeat(c)} /> : <CardFace card={c} />}
                  <small>{!c.known ? "Face-down card" : ownExtra ? `${c.name}${isFaceDown(c.position) ? "" : " (face-up)"}`
                    : `${c.name}${isFaceDown(c.position) && pile !== "deck" ? " (face-down)" : ""}`}</small>
                </button>
                </Readable>
              );
            })}
          </div>
        )}
        {anyActions && (
          <p className="muted">
            {actionMark === "chain" ? `Flashing cards can be chained: ${click} one.` : `Cards with a lit outline have something you can do now: ${click} one.`}
          </p>
        )}
        {onSave && pile === "deck" && (
          <footer className="duel-dialog-actions">
            <span className="muted small">The whole deck as brought to the duel, Extra Deck included.</span>
            <button type="button" className="sm" onClick={onSave}>Save to my decks</button>
          </footer>
        )}
      </section>
    </div>
  );
}

/** An Xyz Monster's materials (YGO-188) as pile cards, bottom first like a pile (the dialog lists the top first). */
function materialCards(xyz: BoardCard | null): BoardCard[] {
  if (!xyz) return [];
  return (xyz.materials ?? []).map((m, i) => ({
    code: m.code, name: m.name ?? "Card", controller: xyz.controller, location: LOCATION.MZONE | 0x80, sequence: i,
    position: 0x1, known: true,
    type: 0, level: 0, attribute: 0, race: 0, attack: 0, defense: 0, monster: true, spell: false, trap: false,
  })).reverse();
}

/**
 * What's left of your Deck (YGO-305) in the deck editor's order (decks/editor/deckState `sorted`): monsters, Spells,
 * Traps; higher Level or Rank first; then by name.
 */
function editorOrder(cards: BoardCard[]): BoardCard[] {
  const kind = (c: BoardCard) => (c.type & TYPE.MONSTER ? 0 : c.type & TYPE.SPELL ? 1 : 2);
  return [...cards].sort((a, b) => kind(a) - kind(b) || b.level - a.level || (a.name ?? "").localeCompare(b.name ?? "")
    || a.code - b.code || a.sequence - b.sequence);
}

/** A replay's deck order (YGO-154), passcodes bottom first, as pile cards (the dialog lists a pile top first). */
function deckCards(codes: number[], seat: number, names: Record<string, string>): BoardCard[] {
  return codes.map((code, sequence) => ({
    code, name: names[code] ?? "Card", controller: seat, location: LOCATION.DECK, sequence, position: 0x8, known: true,
    type: 0, level: 0, attribute: 0, race: 0, attack: 0, defense: 0, monster: false, spell: false, trap: false,
  }));
}

/**
 * The card you last hovered (or tapped), big, with its text: it stays until you hover another, like Dueling Nexus.
 * Face-down cards: yours show their face here (only you see it), the opponent's stay a card back.
 */
function CardPreview({ card, board }: { card: CardRef | null; board: Board }) {
  const sides = useContext(SidesContext);
  const [detail, setDetail] = useState<CardDetail | null>(null);
  const code = card?.code ?? 0;
  useEffect(() => {
    if (!code) return;
    let live = true;
    cachedDetail(code).then((d) => live && setDetail(d)).catch(() => live && setDetail(null));
    return () => {
      live = false;
    };
  }, [code]);
  if (!card) {
    return (
      <section className="duel-preview empty">
        <span className="duel-card-back" />
        <p className="muted">{click === "tap" ? "Tap a card to read it here." : "Hover over a card to read it here."}</p>
      </section>
    );
  }
  const onField = card.location === LOCATION.MZONE || card.location === LOCATION.SZONE;
  const set = onField && isFaceDown(card.position);
  if (!code) {
    return (
      <section className="duel-preview">
        <CardBack seat={backSeat(card)} />
        <div><h3>Face-down card</h3><p className="muted">{where(card, board)}</p></div>
      </section>
    );
  }
  const shown = detail && detail.passcodes.includes(code) ? detail : null;
  const live = onField && !set ? findCard(board, cardKey(card)) : null;
  const now = live && live.monster && shown ? changedTraits(live, shown) : [];
  const stats = shown ? statsOf(shown, live && live.monster ? { attack: live.attack, defense: live.defense } : null) : [];
  const relations = live ? cardRelations(board, live, sides) : [];
  return (
    <section className="duel-preview">
      {drawnAsToken(live) ? <TokenFace card={live!} detailed /> : <CardImage passcode={code} size="full" alt={card.name ?? "Card"} />}
      <div>
        <h3>{shown?.name ?? card.name}</h3>
        {set && <p className="duel-preview-set">Set: face-down, {card.controller === board.seat ? "only you can see it" : "shown to you as revealed"}</p>}
        {!onField && card.location === LOCATION.REMOVED && isFaceDown(card.position) && (
          <p className="duel-preview-set">Banished face-down: {card.controller === board.seat ? "only you can see it" : "shown to you as revealed"}</p>
        )}
        {shown && (
          <>
            <ul className="duel-card-chips" aria-label="Card type">
              <li className={`frame ${frameOf(shown.cardType)}`}>{shown.cardType}</li>
              {chipsOf(shown).map((c) => <li key={c}>{c}</li>)}
            </ul>
            {stats.length > 0 && (
              <dl className="duel-card-stats">
                {stats.map((s) => (
                  <div key={s.label} className={s.change ?? ""}>
                    <dt>{s.label}</dt>
                    <dd>{s.value}{s.change && <small>printed {s.printed}</small>}</dd>
                  </div>
                ))}
              </dl>
            )}
            {now.length > 0 && <p className="duel-preview-now">Now: {now.join(" · ")}</p>}
            {relations.length > 0 && (
              <ul className="duel-preview-relations">
                {relations.map((r) => <li key={r}>{r}</li>)}
              </ul>
            )}
            <p className="duel-card-text">{shown.description}</p>
          </>
        )}
      </div>
    </section>
  );
}

/**
 * What's on and around a card on the field (YGO-123): its counters, its turn count, the monster it's equipped to or
 * the Equip Cards on it, its continuing targets and what targets it, and chain links aimed at it.
 */
function cardRelations(board: Board, card: BoardCard, sides: Sides = PLAYER_SIDES): string[] {
  const out: string[] = [];
  const key = cardKey(card);
  if (card.counters?.length) out.push(`Counters: ${card.counters.map(counterLabel).join(", ")}`);
  if (card.turnCounter) out.push(`Turn count: ${card.turnCounter}`);
  if (card.materials?.length) out.push(`Xyz Materials (${card.materials.length}): ${materialNames(card)}`);
  if (card.equippedTo) out.push(`Equipped to ${named(board, card.equippedTo, sides)}`);
  const field = fieldCards(board);
  const equips = field.filter((c) => c.equippedTo && cardKey(c.equippedTo) === key);
  if (equips.length) out.push(`Equipped with ${equips.map((c) => named(board, c, sides)).join(", ")}`);
  if (card.targets?.length) out.push(`Targets ${card.targets.map((t) => named(board, t, sides)).join(", ")}`);
  const by = field.filter((c) => c.targets?.some((t) => cardKey(t) === key));
  if (by.length) out.push(`Targeted by ${by.map((c) => named(board, c, sides)).join(", ")}`);
  board.chain.forEach((l, i) => {
    if (l.targets?.some((t) => cardKey(t) === key)) out.push(`Targeted by Chain Link ${i + 1} (${l.name ?? "a card"})`);
  });
  return out;
}

/** Every card on the field, both sides. */
function fieldCards(board: Board): BoardCard[] {
  return [board.me, board.opponent].flatMap((s) => [...s.monsters, ...s.spells]).filter((c): c is BoardCard => c !== null);
}

/** A card named for a sentence: its name where you can see it, else what and whose it is ("opponent's Set card"). */
function named(board: Board, ref: CardRef, sides: Sides = PLAYER_SIDES): string {
  const c = findCard(board, cardKey(ref));
  if (c?.known && c.code) return c.name ?? "a card";
  const owner = whoseLower(sides, ref.controller === board.seat);
  if ((ref.location & 0x7f) === LOCATION.SZONE) return `${owner} Set card`;
  if ((ref.location & 0x7f) === LOCATION.MZONE) return `${owner} face-down monster`;
  return where(ref, board);
}

/**
 * The cards tied to the one at `key` (YGO-123), lit up while it's under the pointer: the monster it's equipped to, the
 * Equip Cards on it, its continuing targets and the cards that target it (Call of the Haunted and its monster).
 */
function relatedKeys(board: Board, key: string): Set<string> {
  const out = new Set<string>();
  const card = findCard(board, key);
  if (card?.equippedTo) out.add(cardKey(card.equippedTo));
  card?.targets?.forEach((t) => out.add(cardKey(t)));
  for (const c of fieldCards(board)) {
    if ((c.equippedTo && cardKey(c.equippedTo) === key) || c.targets?.some((t) => cardKey(t) === key)) out.add(cardKey(c));
  }
  out.delete(key);
  return out;
}

/** The cards the chain's links target, by card key: which links (YGO-123). */
function chainTargets(board: Board): Map<string, number[]> {
  const out = new Map<string, number[]>();
  board.chain.forEach((l, i) => l.targets?.forEach((t) => {
    const k = cardKey(t);
    out.set(k, [...(out.get(k) ?? []), i + 1]);
  }));
  return out;
}

/**
 * How a monster on the field differs from its printed card (YGO-121): its Attribute or Type changed by an effect
 * (Homunculus) and its Level. Empty when it's as printed. Its ATK and DEF now are in the stat tiles (cardFacts.statsOf).
 */
function changedTraits(live: BoardCard, printed: CardDetail): string[] {
  const out: string[] = [];
  const attribute = bitNames(ATTRIBUTES, live.attribute);
  if (live.attribute && printed.attribute && attribute.toUpperCase() !== printed.attribute.toUpperCase())
    out.push(`${attribute} (printed ${printed.attribute})`);
  const race = bitNames(RACES, live.race);
  if (live.race && printed.race && race.toLowerCase() !== printed.race.toLowerCase()) out.push(`${race} (printed ${printed.race})`);
  const level = live.level & 0xff;
  if (printed.level !== null && level && level !== printed.level) out.push(`Level ${level} (printed ${printed.level})`);
  return out;
}

const details = new Map<number, Promise<CardDetail>>();
function cachedDetail(passcode: number): Promise<CardDetail> {
  let p = details.get(passcode);
  if (!p) {
    p = apiGet<CardDetail>(`/explore/cards/by-passcode/${passcode}`);
    p.catch(() => details.delete(passcode));
    details.set(passcode, p);
  }
  return p;
}

// ---- the side panel's tabs: one thing at a time, so the card's text never moves under you

type SideTab = "card" | "log" | "settings" | "hand";
const SIDE_TABS: [SideTab, string][] = [["card", "Card"], ["log", "Log"], ["settings", "Settings"]];
/** A hand test (YGO-137) adds its own tab: the opening hand's slots and turn order. */
const HAND_TEST_TABS: [SideTab, string][] = [...SIDE_TABS, ["hand", "Hand test"]];

function Settings({ speed, setSpeed, motion, setMotion, volume, setVolume, shake, setShake, aceIntros, setAceIntros, theme, setTheme, othersUploads, setOthersUploads, preview, respond }: {
  speed: number; setSpeed: (n: number) => void; motion: boolean; setMotion: (on: boolean) => void;
  othersUploads: OthersUploads; setOthersUploads: (v: OthersUploads) => void;
  aceIntros: boolean; setAceIntros: (on: boolean) => void;
  theme: ThemeSetting; setTheme: (t: ThemeSetting) => void;
  volume: number; setVolume: (n: number) => void; shake: boolean; setShake: (on: boolean) => void; preview: (n?: SoundName) => void;
  /** How you're asked "respond?" (YGO-148, YGO-235); Bluff is offered only against a person. */
  respond?: { mode: RespondMode; set: (m: RespondMode) => void; person: boolean };
}) {
  return (
    <section className="duel-settings">
      {respond && (
        <>
          <h3 className="duel-settings-group">Play</h3>
          <label className="duel-settings-respond">
            <span className="duel-settings-label">Respond</span>
            <Select value={respond.mode} onChange={(v) => respond.set(v as RespondMode)} ariaLabel="How you're asked to respond"
              options={RESPOND_OPTIONS.filter((o) => o.value !== "bluff" || respond.person)} />
          </label>
          <p className="muted">
            Automatic only asks when you have a card that fits the moment{respond.person ? ", so a pause tells your opponent you had one" : ""}.
            Always asks every time; Never always passes{respond.person ? "; Bluff passes after a random pause" : ""}.
          </p>
        </>
      )}
      <h3 className="duel-settings-group">Board</h3>
      <label className="duel-settings-theme">
        <span className="duel-settings-label">Theme</span>
        <Select value={theme} onChange={(v) => setTheme(v as ThemeSetting)} ariaLabel="The site's theme" options={THEME_OPTIONS} />
      </label>
      <label>
        <span className="duel-settings-label">Speed <strong>{speed}%</strong></span>
        <input type="range" min={25} max={400} step={25} value={speed} onChange={(e) => setSpeed(Number(e.target.value))}
          onDoubleClick={() => setSpeed(100)} aria-valuetext={`${speed}%`} />
      </label>
      <p className="muted">Your opponent&apos;s moves and the animations. Double-click for 100%.</p>
      <label className="duel-settings-check">
        <input type="checkbox" checked={motion} onChange={(e) => setMotion(e.target.checked)} />
        <span>Animations</span>
      </label>
      {prefersReducedMotion() && <p className="muted">Your device asks for reduced motion, so they start off here.</p>}
      <label className="duel-settings-check">
        <input type="checkbox" checked={shake} disabled={!motion} onChange={(e) => setShake(e.target.checked)} />
        <span>Shake on big hits</span>
      </label>
      <label className="duel-settings-check">
        <input type="checkbox" checked={aceIntros} disabled={!motion} onChange={(e) => setAceIntros(e.target.checked)} />
        <span>Ace intros</span>
      </label>
      <p className="muted">A deck&apos;s ace is announced the first time it&apos;s summoned; {click} to skip. Choose the ace in the deck editor.</p>
      <label className="duel-settings-check">
        <input type="checkbox" checked={othersUploads === "show"} onChange={(e) => setOthersUploads(e.target.checked ? "show" : "standard")} />
        <span>Other players&apos; uploaded sleeves and mats</span>
      </label>
      <p className="muted">Off shows the standard look in their place. Card art and designs always show. Choose your own on your profile.</p>
      <h3 className="duel-settings-group">Sound</h3>
      <label className="duel-settings-sound">
        <span className="duel-settings-label">Master volume <strong>{volume ? `${volume}%` : "Off"}</strong></span>
        <input type="range" min={0} max={100} step={5} value={volume} disabled={!motion}
          onChange={(e) => setVolume(Number(e.target.value))} onPointerUp={() => preview()} onKeyUp={() => preview()}
          aria-valuetext={volume ? `${volume}%` : "Off"} />
      </label>
      {!motion ? <p className="muted">Sound plays with the animations: switch them on to hear it.</p> : volume > 0 && (
        <>
          <GroupVolume group="tunes" label="Tunes" sample="yourTurn" preview={preview} />
          <GroupVolume group="cards" label="Card sounds" sample="land" preview={preview} />
          <p className="muted">Tunes: turn starts, ace intros, winning and losing. The draft room uses these too.</p>
        </>
      )}
    </section>
  );
}

// ---- respond setting (YGO-148, YGO-235)

/**
 * How you're asked "respond?": Automatic (only when a card fits the moment), Always (stored as "manual", its name before
 * YGO-235), Never, Bluff (against a person: passes after a pause).
 */
type RespondMode = "auto" | "manual" | "never" | "bluff";
const RESPOND_OPTIONS: { value: RespondMode; label: string; hint: string }[] = [
  { value: "auto", label: "Automatic", hint: "asked only when a card fits the moment" },
  { value: "manual", label: "Always", hint: "asked every time" },
  { value: "never", label: "Never", hint: "always passes" },
  { value: "bluff", label: "Bluff", hint: "passes after a random pause" },
];
/** What the duel service is told: Always and Bluff are asked every "respond?" (Bluff's pause is this screen's). */
const serverRespond = (m: RespondMode): ServerRespond => (m === "manual" || m === "bluff" ? "every" : m === "never" ? "never" : "auto");
/** Bluff's pause before passing: from BLUFF_MIN_MS to BLUFF_MIN_MS + BLUFF_SPREAD_MS. */
const BLUFF_MIN_MS = 600, BLUFF_SPREAD_MS = 1800;

const readRespond = (s: string | null): RespondMode => (s === "manual" || s === "never" || s === "bluff" ? s : "auto");
const writeRespond = (m: RespondMode) => m;
function useRespondSetting() {
  return useStored<RespondMode>("duel.respond", readRespond, writeRespond);
}

/** The current time, every `ms`, for countdowns. */
function useNow(ms: number) {
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    const t = setInterval(() => setNow(Date.now()), ms);
    return () => clearInterval(t);
  }, [ms]);
  return now;
}

/** m:ss */
function clockText(ms: number) {
  const s = Math.max(0, Math.ceil(ms / 1000));
  return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, "0")}`;
}

/**
 * A spectator's bar (YGO-193): both players' turn clocks, the running one counting down, and who has left the duel and
 * how long ago (their opponent can claim the win after a while).
 */
function WatchBar({ state, sides }: { state: DuelState; sides: Sides }) {
  const now = useNow(500);
  const [received, setReceived] = useState(() => Date.now());
  useEffect(() => setReceived(Date.now()), [state]);
  const since = now - received;
  const c = state.clock;
  const host = c ? c.me - (c.running === "you" ? since : 0) : 0;
  const guest = c ? c.opponent - (c.running === "opponent" ? since : 0) : 0;
  const names = [sides.me, sides.them];
  const gone = (state.away ?? []).map((ms, player) => (ms == null ? null : { name: names[player], ms: ms + since }))
    .filter((x): x is { name: string; ms: number } => x !== null);
  return (
    <>
      {c && (
        <span className="duel-clock" title={`The turn clock: ${clockText(c.limit * 1000)} each per turn; running out loses the duel`}>
          <span className={`duel-clock-side ${c.running === "you" ? "running" : ""}`}>{sides.me} {clockText(host)}</span>
          <span className={`duel-clock-side ${c.running === "opponent" ? "running" : ""}`}>{sides.them} {clockText(guest)}</span>
        </span>
      )}
      {gone.map((g) => <span key={g.name} className="duel-away">{g.name} left {clockText(g.ms)} ago</span>)}
    </>
  );
}

/**
 * Against a person (YGO-148): the turn clock, each side's time left this turn, the running one counting down; and
 * when they've left, how long ago, with "Claim the win" once they've been away long enough.
 */
function PersonBar({ state, name, onClaim }: { state: DuelState; name: string; onClaim: () => void }) {
  const now = useNow(500);
  // The state's times are as of when it arrived.
  const [received, setReceived] = useState(() => Date.now());
  useEffect(() => setReceived(Date.now()), [state]);
  if (!state.opponentHuman) return null;
  const since = now - received;
  const c = state.clock;
  const mine = c ? c.me - (c.running === "you" ? since : 0) : 0;
  const theirs = c ? c.opponent - (c.running === "opponent" ? since : 0) : 0;
  const away = state.opponentAway == null ? null : state.opponentAway + since;
  const claimable = away !== null && away >= (state.claimAfter ?? 300) * 1000;
  return (
    <>
      {c && (
        <span className="duel-clock" title={`The turn clock: ${clockText(c.limit * 1000)} each per turn; running out loses the duel`}>
          <span className={`duel-clock-side ${c.running === "you" ? "running" : ""} ${c.running === "you" && mine < 30_000 ? "low" : ""}`}>
            You {clockText(mine)}
          </span>
          <span className={`duel-clock-side ${c.running === "opponent" ? "running" : ""}`}>{name} {clockText(theirs)}</span>
        </span>
      )}
      {away !== null && (
        <span className="duel-away">
          {name} left {clockText(away)} ago
          {claimable
            ? <button type="button" className="sm" onClick={onClaim}>Claim the win</button>
            : <span className="muted"> · you can claim the win after {Math.round((state.claimAfter ?? 300) / 60)} minutes</span>}
        </span>
      )}
    </>
  );
}

// ---- the speed of the opponent's moves, and the animations, sound and shake settings

/** A setting remembered in this browser under `key`; `read` turns the stored text back (null when unset). */
function useStored<T>(key: string, read: (stored: string | null) => T, write: (v: T) => string): [T, (v: T) => void] {
  const [value, set] = useState<T>(() => {
    try {
      return read(localStorage.getItem(key));
    } catch {
      return read(null);
    }
  });
  const setValue = useCallback((v: T) => {
    set(v);
    try { localStorage.setItem(key, write(v)); } catch { /* fine: not remembered */ }
  }, [key, write]);
  return [value, setValue];
}

const readVolume = (s: string | null) => (s !== null && Number(s) >= 0 && Number(s) <= 100 ? Number(s) : 50);
const writeNumber = (n: number) => String(n);
/** The sound volume in percent, 50 by default; 0 is off (YGO-117). */
function useVolumeSetting() {
  return useStored("duel.volume", readVolume, writeNumber);
}

/** A group's volume (YGO-248), a percent of the master volume, 100 by default: kept where the sound player reads it. */
function GroupVolume({ group, label, sample, preview }: {
  group: SoundGroup; label: string; sample: SoundName; preview: (n?: SoundName) => void;
}) {
  const [value, setValue] = useStored(GROUP_KEYS[group], readGroupVolume, writeNumber);
  const text = value ? `${value}%` : "Off";
  return (
    <label className="duel-settings-sound">
      <span className="duel-settings-label">{label} <strong>{text}</strong></span>
      <input type="range" min={0} max={100} step={5} value={value}
        onChange={(e) => setValue(Number(e.target.value))} onPointerUp={() => preview(sample)} onKeyUp={() => preview(sample)}
        aria-valuetext={text} />
    </label>
  );
}
const readGroupVolume = (s: string | null) => (s !== null && Number(s) >= 0 && Number(s) <= 100 ? Number(s) : 100);

const readShake = (s: string | null) => (s ? s !== "off" : !prefersReducedMotion());
const writeOnOff = (on: boolean) => (on ? "on" : "off");
/** Whether a big hit shakes the board: on unless the device asks for reduced motion, until you choose (YGO-117). */
function useShakeSetting() {
  return useStored("duel.shake", readShake, writeOnOff);
}

const readAces = (s: string | null) => s !== "off";
/** Whether ace intros play (YGO-243): on until you switch them off. */
function useAceSetting() {
  return useStored("duel.aceIntros", readAces, writeOnOff);
}

const MOTION_KEY = "duel.animations";

/**
 * Whether animations play, remembered in this browser. Until you choose, on unless the device asks for reduced motion
 * (an accessibility setting); your choice wins either way.
 */
function useMotionSetting(): [boolean, (on: boolean) => void] {
  const [on, set] = useState(() => {
    try {
      const stored = localStorage.getItem(MOTION_KEY);
      if (stored) return stored !== "off";
    } catch { /* not remembered: the default */ }
    return !prefersReducedMotion();
  });
  const setOn = useCallback((v: boolean) => {
    set(v);
    try { localStorage.setItem(MOTION_KEY, v ? "on" : "off"); } catch { /* fine: not remembered */ }
  }, []);
  return [on, setOn];
}

const SPEED_KEY = "duel.speed";

/** The playback speed in percent (100 by default), remembered in this browser. */
function useSpeed(): [number, (n: number) => void] {
  const [speed, set] = useState(() => {
    try {
      const n = Number(localStorage.getItem(SPEED_KEY));
      return n >= 25 && n <= 400 ? n : 100;
    } catch {
      return 100;
    }
  });
  const setSpeed = useCallback((n: number) => {
    set(n);
    try { localStorage.setItem(SPEED_KEY, String(n)); } catch { /* fine: not remembered */ }
  }, []);
  return [speed, setSpeed];
}

// ---- what happened

interface LogEntry {
  id: number;
  text: string;
  mine: boolean;
  /** An attack declaration: the attacker's and target's places, for "No" during an attack (YGO-121). */
  attack?: string[];
  /** A new turn: drawn as a divider. */
  turn?: boolean;
}

/**
 * The duel so far (since this page opened; a reload starts it again), as lines: turns, summons, activations and attacks. Each state carries the events since you last
 * answered (`board.recent`), a list that grows until you answer; only what's new since the last state is added.
 */
function useEventLog(state: DuelState | null, resetKey = 0, sides: Sides = PLAYER_SIDES): LogEntry[] {
  const [entries, setEntries] = useState<LogEntry[]>([]);
  const last = useRef<DuelEvent[] | null>(null);
  const nextId = useRef(0);
  // A replay's jump (YGO-125): the log starts over from the step shown, without what came before it (a step's recent
  // events reach back to your last move, before the point jumped to).
  const key = useRef(resetKey);
  const fromHere = useRef(false);
  if (key.current !== resetKey) {
    key.current = resetKey;
    fromHere.current = true;
  }
  useEffect(() => {
    if (!state) return;
    if (fromHere.current) {
      fromHere.current = false;
      last.current = state.board.recent;
      setEntries([]);
      return;
    }
    const fresh = freshEvents(last.current, state.board.recent);
    last.current = state.board.recent;
    const lines = fresh.map((e, i) => describe(e, state.board, fresh[i - 1], sides, fresh[i + 1])).filter((x): x is Omit<LogEntry, "id"> => x !== null);
    // The whole duel since the page opened: no cap (a long duel is a few hundred lines).
    if (lines.length) setEntries((es) => [...lines.map((l) => ({ ...l, id: nextId.current++ })).reverse(), ...es]);
  }, [state]);
  return entries;
}

function describe(e: DuelEvent, board: Board, previous?: DuelEvent, sides: Sides = PLAYER_SIDES, following?: DuelEvent): Omit<LogEntry, "id"> | null {
  const who = (seat: number) => whoIs(sides, seat === board.seat);
  switch (e.kind) {
    case "Move": {
      // YGO-254: what a card's effect did without a chain link (Meltiel destroying a card as a Counter Trap resolves).
      if (previous?.kind === "Cause") {
        const by = previous.by, to = e.to.location & 0x7f;
        const what = e.to.name ?? e.from.name ?? "a card";
        const did = (e.reason & REASON.DESTROY) !== 0 ? `destroyed ${what}`
          : to === LOCATION.REMOVED ? `banished ${what}` : to === LOCATION.HAND ? `returned ${what} to the hand`
          : to === LOCATION.GRAVE ? `sent ${what} to the Graveyard` : `moved ${what}`;
        return { text: `${by.name ?? "A card"}'s effect ${did}`, mine: by.controller === board.seat };
      }
      // A monster changing sides (YGO-254): Creature Swap's two at once, or one taken (Snatch Steal, Change of Heart).
      const changed = (m: DuelEvent | undefined): m is Extract<DuelEvent, { kind: "Move" }> => m?.kind === "Move"
        && (m.from.location & 0x7f) === LOCATION.MZONE && (m.to.location & 0x7f) === LOCATION.MZONE && m.from.controller !== m.to.controller;
      if (!changed(e)) return null;
      const name = (m: Extract<DuelEvent, { kind: "Move" }>) => m.to.name ?? m.from.name ?? "a face-down monster";
      if (changed(previous) && previous.from.controller === e.to.controller) return null; // the swap's second half: said with the first
      if (changed(following) && following.from.controller === e.to.controller) {
        // Whose swap it was isn't in the moves (the card that did it is in the log line above): told as theirs, like a rule's.
        return { text: `${name(e)} and ${name(following)} swapped control`, mine: false };
      }
      return { text: `${who(e.to.controller)} took control of ${name(e)}`, mine: e.to.controller === board.seat };
    }
    case "NewTurn":
      return { text: `Turn ${board.turn} · ${whose(sides, e.player === board.seat)} turn`, mine: e.player === board.seat, turn: true };
    case "Summoning": {
      const how = e.type === 62 ? "Special Summoned" : e.type === 64 ? "Flip Summoned" : "summoned";
      // YGO-243: the first summon of that player's ace, which the board announces, is marked in the log too.
      const mine = e.card.controller === board.seat;
      const ace = !e.ace ? "" : mine && !sides.spectator ? ", your deck's ace" : ", their deck's ace";
      return { text: `${who(e.card.controller)} ${how} ${e.card.name ?? "a face-down monster"}${ace}`, mine };
    }
    case "Chaining":
      return {
        text: `${who(e.player)} activated ${e.card.name ?? "a card"}${e.descriptionText ? `: ${e.descriptionText}` : ""}`,
        mine: e.player === board.seat,
      };
    case "LifePoints": {
      const you = e.player === board.seat;
      const text = e.type === MSG.RECOVER ? `${whoIs(sides, you)} gained ${e.amount} LP`
        : e.type === MSG.PAY_LPCOST ? `${whoIs(sides, you)} paid ${e.amount} LP`
        : `${whoIs(sides, you)} took ${e.amount} damage`;
      return { text, mine: you };
    }
    case "Toss": {
      const coins = e.type === MSG.TOSS_COIN;
      const n = e.results.length;
      const what = coins ? (n === 1 ? "a coin" : `${n} coins`) : (n === 1 ? "a die" : `${n} dice`);
      const results = e.results.map((r) => (coins ? (r ? "Heads" : "Tails") : String(r))).join(", ");
      return { text: `${who(e.player)} ${coins ? "tossed" : "rolled"} ${what}: ${results}`, mine: e.player === board.seat };
    }
    case "Hint":
      // What a player declared for an effect (Homunculus's Attribute, Reasoning's Level, Prohibition's card).
      return { text: `${who(e.player)} declared: ${declared(e)}`, mine: e.player === board.seat };
    case "Chose":
      // YGO-255: an option picked for an effect (the Type an Ordeal of a Traveler's attacker calls).
      return { text: `${who(e.player)} chose: ${declared(e)}`, mine: e.player === board.seat };
    case "RandomPick": {
      // YGO-255: Ordeal of a Traveler's attacker picks a card from the defender's hand at random.
      const n = e.cards.length, picker = e.player === board.seat;
      const theirs = e.cards.every((c) => c.controller !== e.player);
      const known = e.cards.filter((c) => c.code).map((c) => c.name ?? "a card");
      const cards = n === 1 ? "a card" : `${n} cards`;
      if (sides.spectator || !theirs) return { text: `${who(e.player)} picked ${cards} at random`, mine: picker };
      if (picker) return { text: `You picked ${n === 1 ? "one of the opponent's cards" : `${n} of the opponent's cards`} at random`, mine: true };
      return { text: `Opponent picked your ${known.length ? known.join(", ") : cards} at random`, mine: false };
    }
    case "Confirm": {
      // YGO-183: cards an effect showed one player.
      const names = (cs: CardRef[]) => cs.map((c) => c.name ?? "a card").join(", ");
      // A spectator (YGO-193) knows only what was public: who was shown how many cards.
      if (sides.spectator) {
        return { text: `${who(e.player)} was shown ${e.cards.length} card${e.cards.length === 1 ? "" : "s"}`, mine: e.player === board.seat };
      }
      const own = e.cards.filter((c) => c.controller === board.seat), theirs = e.cards.filter((c) => c.controller !== board.seat);
      // A draw from a turned-over deck (Convulsion of Nature): the core shows the drawn cards to the other player.
      if (previous?.kind === "Draw" && previous.player !== e.player
          && e.cards.every((c) => c.location === LOCATION.HAND && c.controller === previous.player)) {
        return e.player === board.seat
          ? { text: `Opponent drew ${names(theirs)} (face-up)`, mine: false }
          : { text: `You drew ${names(own)} (face-up: the opponent saw it)`, mine: true };
      }
      if (e.player === board.seat) {
        const parts = [theirs.length ? `the opponent's ${names(theirs)}` : "", own.length ? `your ${names(own)}` : ""].filter(Boolean);
        return { text: `You saw ${parts.join(" and ")}`, mine: true };
      }
      const seen = own.length ? `your ${names(own)}` : `${theirs.length} of their own card${theirs.length === 1 ? "" : "s"}`;
      return { text: `Opponent saw ${seen}`, mine: false };
    }
    case "Attack": {
      const attacker = findCard(board, cardKey(e.attacker));
      const target = e.target ? findCard(board, cardKey(e.target)) : null;
      const name = (c: BoardCard | null) => (c?.known ? c.name : "a monster");
      return {
        text: `${who(e.attacker.controller)} attacked ${e.target ? `${name(target)}` : "directly"} with ${name(attacker)}`,
        mine: e.attacker.controller === board.seat,
        attack: [cardKey(e.attacker), ...(e.target ? [cardKey(e.target)] : [])],
      };
    }
    default:
      return null;
  }
}

/** How long a shown card stays turned over (YGO-183), turning included. */
/** How long a "respond?" the duel service passes itself may wait before the page passes it (YGO-183). */
const AUTO_PASS_FALLBACK_MS = 1500;

const PEEK_MS = 2400;

/**
 * Face-down cards an effect just showed (YGO-183), by card key, for {@link PEEK_MS}: the opponent's cards shown to you
 * (Mind Haxorz, Seal of the Ancients, a card they drew face-up), and your Set cards shown to them. The field turns them
 * over for that long; the log keeps their names. Like the log, a replay's jump starts over from the step shown.
 */
function usePeeks(state: DuelState | null, resetKey = 0): Map<string, CardRef> {
  const [peeks, setPeeks] = useState<Map<string, CardRef>>(() => new Map());
  const last = useRef<DuelEvent[] | null>(null);
  const key = useRef(resetKey);
  const timers = useRef<ReturnType<typeof setTimeout>[]>([]);
  useEffect(() => () => timers.current.forEach(clearTimeout), []);
  useEffect(() => {
    if (!state) return;
    if (key.current !== resetKey) {
      key.current = resetKey;
      last.current = state.board.recent;
      setPeeks(new Map());
      return;
    }
    const fresh = freshEvents(last.current, state.board.recent);
    last.current = state.board.recent;
    const seat = state.board.seat;
    const shown = fresh.flatMap((e) => e.kind !== "Confirm" ? [] : e.cards.filter((c) => c.code && (e.player === seat
      ? c.controller !== seat
      : c.controller === seat && (c.location === LOCATION.MZONE || c.location === LOCATION.SZONE))));
    if (!shown.length) return;
    setPeeks((m) => new Map([...m, ...shown.map((c) => [cardKey(c), c] as const)]));
    timers.current.push(setTimeout(() => setPeeks((m) => {
      const n = new Map(m);
      for (const c of shown) if (n.get(cardKey(c)) === c) n.delete(cardKey(c));
      return n;
    }), PEEK_MS));
  }, [state, resetKey]);
  return peeks;
}

function EventLog({ entries }: { entries: LogEntry[] }) {
  return (
    <section className="duel-log">
      {!entries.length && <p className="muted">Nothing yet.</p>}
      <ol>{entries.map((e) => <li key={e.id} className={`${e.mine ? "mine" : ""} ${e.turn ? "turn" : ""}`}>{e.text}</li>)}</ol>
    </section>
  );
}

/**
 * The battle under way as a string that changes when it does (YGO-121): the attack (its log line), and each of its
 * monsters' card, position, ATK and DEF. A monster flipped face-up shows its card, so it changes too.
 */
function battleState(log: LogEntry[], board: Board): string | null {
  const attack = currentAttack(log, board.phase);
  if (!attack?.attack) return null;
  return [attack.id, ...attack.attack.map((key) => {
    const c = findCard(board, key);
    return c ? `${key}:${c.code}:${c.position}:${c.attack}:${c.defense}` : `${key}:gone`;
  })].join("|");
}

/** The prompt's actions by card, in order: one entry per card, with all its effects. */
function chainCards(actions: Action[]): { card: CardRef; list: Action[] }[] {
  const out = new Map<string, { card: CardRef; list: Action[] }>();
  for (const a of actions) {
    const key = cardKey(a.card);
    const entry = out.get(key) ?? { card: a.card, list: [] };
    entry.list.push(a);
    out.set(key, entry);
  }
  return [...out.values()];
}

function findCard(board: Board, key: string): BoardCard | null {
  const [controller, location, sequence] = key.split(":").map(Number);
  const side = controller === board.seat ? board.me : board.opponent;
  const list = location === LOCATION.MZONE ? side.monsters : location === LOCATION.SZONE ? side.spells
    : location === LOCATION.HAND ? side.hand : location === LOCATION.GRAVE ? side.graveyard
    : location === LOCATION.REMOVED ? side.banished : [];
  return list.find((c) => c && c.sequence === sequence) ?? null;
}

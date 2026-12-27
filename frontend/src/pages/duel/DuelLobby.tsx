import { useEffect, useRef, useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import { ApiError, type ExploreSummary } from "../../api/client";
import { type BanViolation, type BotFolder, type CardNotes, type DeckSource, type LobbySettings, type PracticeCheck, type PracticeDeck, type PracticeSettings,
  CURRENT_MASTER_RULE, MASTER_RULES, duelApi } from "../../api/duel";
import { useApi } from "../../hooks/useApi";
import { useSession } from "../../auth/session";
import DeckPicker, { type RandomChoices } from "./DeckPicker";
import { botChoice, botRules } from "./lobbyMemory";
import Select from "../../components/Select";
import InfoTip from "../../components/InfoTip";

const DEFAULT_LP = 8000;
// The backend's limits (Practice.MAX_LP and friends).
const MAX_LP = 100_000;
const MAX_HAND = 20;
const MAX_DRAW = 5;

const SOURCE_LABEL: Record<DeckSource, string> = { GAUNTLET: "Gauntlet", EDITOR: "Your deck", BOT: "Bot deck" };
const SOURCE_TAB: Record<DeckSource, string> = { BOT: "Bot decks", GAUNTLET: "Gauntlet decks", EDITOR: "Your decks" };

/**
 * The lobby's tabs (YGO-159, Theo): "Decks", your editor decks against the site's bot decks (the main one), and "Gauntlet",
 * your Gauntlet decks against other Gauntlet decks. Each tab's decks of yours, and where the bot's deck can come from
 * (its first is the default, the bot decks failing any).
 */
export type LobbyTab = "decks" | "gauntlet";
const TABS: { id: LobbyTab; label: string; mine: DeckSource; bot: DeckSource[] }[] = [
  { id: "decks", label: "Decks", mine: "EDITOR", bot: ["BOT", "EDITOR"] },
  { id: "gauntlet", label: "Gauntlet", mine: "GAUNTLET", bot: ["GAUNTLET", "BOT"] },
];
const tabOf = (id: LobbyTab) => TABS.find((t) => t.id === id)!;

/** A random bot deck when there are any (Theo, YGO-159: from every folder); else the tab's other category. */
const defaultRandom = (tab: LobbyTab, botDecks: boolean): DeckSource => tab === "gauntlet" ? "GAUNTLET" : botDecks ? "BOT" : "EDITOR";

/**
 * The deck to preselect among `decks` (YGO-159, Theo): the one you last duelled with (against the bot or a person: `recent`,
 * most recent first), else the first with cards.
 */
export function lastUsed(decks: PracticeDeck[], recent: string[]): PracticeDeck | undefined {
  for (const id of recent) {
    const d = decks.find((x) => x.id === id && x.cards > 0);
    if (d) return d;
  }
  return decks.find((d) => d.cards > 0) ?? decks[0];
}

const STATUS_LABEL: Record<BanViolation["status"], string> = {
  FORBIDDEN: "Forbidden", LIMITED: "Limited", SEMI_LIMITED: "Semi-Limited",
};

/** A tested pool's name as the duel service gives it ("tcg-2008-03-01") as people read it ("TCG March 2008"). */
function poolName(name: string): string {
  const m = /^tcg-(\d{4})-(\d{2})-(\d{2})$/.exec(name);
  if (!m) return name;
  return `TCG ${new Date(Number(m[1]), Number(m[2]) - 1, Number(m[3])).toLocaleDateString(undefined, { month: "long", year: "numeric" })}`;
}

/**
 * The duel lobby (YGO-127): your deck, the bot's (a random one of a category, or one you choose), a ban list both decks
 * must keep to, Life Points (the bot's can differ, as a handicap), starting hand, draws per turn and who goes first.
 * `initialDeck` preselects one of your decks (the Gauntlet's and the deck editor's "Duel a bot" link here with it).
 *
 * YGO-132: your editor decks and their variants are decks too, chosen with the DeckPicker (search and folders); the
 * check also reports cards the engine can't play (the duel can't start) and cards outside its tested pools (a note).
 *
 * YGO-150: the bot can play the site's bot decks, filed in folders by format: one you choose, or a random one from a
 * folder or from them all. A folder's ban list becomes the lobby's when you pick its deck or the folder (Theo: you can
 * still change it afterwards).
 *
 * YGO-159: two tabs (see TABS), each preselecting the deck of its kind you last duelled with. `tab` is the one chosen
 * (the URL's); null picks one: Gauntlet when `initialDeck` is a Gauntlet deck or you have only those, else Decks.
 *
 * The number fields keep their text as typed (a string), so clearing one to retype doesn't snap it back to 0; it's only
 * parsed when checking and sending.
 */
export default function DuelLobby({ initialDeck, tab: chosenTab, onTab }: {
  initialDeck: string | null; tab: LobbyTab | null; onTab: (tab: LobbyTab) => void;
}) {
  const navigate = useNavigate();
  const [decks, setDecks] = useState<PracticeDeck[] | null>(null);
  const [recent, setRecent] = useState<string[]>([]);
  const banLists = useApi<ExploreSummary>("/explore/summary").data?.banLists ?? [];

  const [deck, setDeck] = useState<string>("");
  const [opponents, setOpponents] = useState<PracticeDeck[] | null>(null);
  const [opponent, setOpponent] = useState<string | null>(null); // null: a random deck of the `random` category
  const [random, setRandom] = useState<DeckSource>("GAUNTLET");
  const [botFolders, setBotFolders] = useState<BotFolder[]>([]);
  const [botFolder, setBotFolder] = useState<string | null>(null); // random bot decks: from this folder (null: all)
  // Random bot decks of the ban list's folders (YGO-159), while there are any; it wins over botFolder.
  const [botFormat, setBotFormat] = useState(true);
  const [banList, setBanList] = useState<number | null>(null);
  // The bot's deck changed the ban list (YGO-159): said under it, with the list before it for Undo.
  const [banNote, setBanNote] = useState<{ text: string; before: number | null } | null>(null);
  const [lp, setLp] = useState(String(DEFAULT_LP));
  const [botLp, setBotLp] = useState(String(DEFAULT_LP));
  const [hand, setHand] = useState("5");
  const [draw, setDraw] = useState("1");
  const [first, setFirst] = useState<NonNullable<PracticeSettings["firstPlayer"]>>("COIN");
  const [masterRule, setMasterRule] = useState(CURRENT_MASTER_RULE);   // YGO-189
  const [moreRules, setMoreRules] = useState(false);   // the numbers, folded away (YGO-159)
  const [check, setCheck] = useState<PracticeCheck | null>(null);
  // Site admins (YGO-151): see the bot's hand and Set cards, to check its plays.
  const admin = !!useSession().session?.user?.admin;
  const [reveal, setReveal] = useState(false);
  const [hardBot, setHardBot] = useState(false);   // YGO-263
  const [starting, setStarting] = useState(false);
  // YGO-270: the last duel's settings, and the bot deck it played, to choose once the bot's decks for yours load.
  const [remembered, setRemembered] = useState<LobbySettings["bot"]>(null);
  const pendingOpponent = useRef<string | null>(null);
  const [error, setError] = useState<{ message: string; tooMany: boolean } | null>(null);

  // Everything at once: the bot deck folders (whether there are any bot decks decides the default category), your
  // decks, and the ones you last duelled with.
  useEffect(() => {
    Promise.all([
      duelApi.botFolders().catch(() => [] as BotFolder[]),
      duelApi.practiceDecks(),
      duelApi.recentDecks().catch(() => [] as string[]),
      duelApi.lobbySettings().then((l) => l.bot).catch(() => null),
    ]).then(([folders, list, last, bot]) => {
      setBotFolders(folders);
      setRecent(last);
      // YGO-270: the rules come back whichever deck is preselected (the ban list and the bot's deck: below).
      const r = botRules(bot, DEFAULT_LP);
      setLp(r.lp); setBotLp(r.botLp); setHand(r.hand); setDraw(r.draw);
      setFirst(r.first); setMasterRule(r.masterRule); setHardBot(r.hardBot); setReveal(r.reveal);
      setRemembered(bot);
      setDecks(list);
    }).catch(() => setDecks([]));
  }, []);

  const initial = decks?.find((d) => d.id === initialDeck);
  const tab: LobbyTab = chosenTab ?? (initial?.source === "GAUNTLET"
    || (!!decks && !decks.some((d) => d.source === "EDITOR") && decks.some((d) => d.source === "GAUNTLET")) ? "gauntlet" : "decks");
  const own = (decks ?? []).filter((d) => d.source === tabOf(tab).mine);

  // Each tab opens on the deck you came with (the Gauntlet's and the deck editor's links), else the one you last duelled with.
  useEffect(() => {
    if (!decks) return;
    const chosen = own.find((d) => d.id === initialDeck) ?? lastUsed(own, recent);
    if (chosen) {
      chooseDeck(chosen);
      // YGO-270: the deck of the last duel brings back its ban list and the bot's side.
      const c = botChoice(remembered, chosen.id, botFolders);
      if (c) {
        setBanList(c.banList);
        if (c.random) setRandom(c.random);
        setBotFolder(c.botFolder);
        setBotFormat(c.botFormat);
        pendingOpponent.current = c.opponent;
      }
    } else { setDeck(""); setOpponents(null); }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [decks, tab, initialDeck]);

  // The last duel's bot deck, once the bot's decks for yours are in (YGO-270); one that's gone leaves it random.
  useEffect(() => {
    const want = pendingOpponent.current;
    if (!opponents || !want) return;
    pendingOpponent.current = null;
    const o = opponents.find((x) => x.id === want);
    if (o) { setRandom(o.source); setOpponent(o.id); }
  }, [opponents]);

  // A new deck of yours: the decks the bot can play against it, its own ban list as the default, and its random category.
  function chooseDeck(d: PracticeDeck) {
    pendingOpponent.current = null;
    setDeck(d.id);
    setOpponent(null);
    setOpponents(null);
    setRandom(defaultRandom(tab, botFolders.some((f) => f.decks > 0)));
    setBotFolder(null);
    setBotFormat(true);
    setBanList(d.banListId);
    setBanNote(null);
    duelApi.practiceOpponents(d.id).then(setOpponents).catch(() => setOpponents([]));
  }

  const banName = (id: number | null) => id == null ? "no ban list"
    : banLists.find((b) => b.id === id)?.name ?? botFolders.find((f) => f.banListId === id)?.banList ?? "its ban list";
  // A bot deck, or a folder of them, brings its folder's ban list (YGO-150), and says so (YGO-159); other decks leave it.
  function bringBanList(id: number | null | undefined, whose: string) {
    if (id == null || id === banList) return;
    setBanNote({ text: `Ban list set to ${banName(id)}, ${whose} format.`, before: banList });
    setBanList(id);
  }
  function chooseOpponent(id: string) {
    setOpponent(id);
    const o = opponents?.find((x) => x.id === id);
    if (o?.source === "BOT") bringBanList(o.banListId, "this deck's");
  }
  function chooseSource(src: DeckSource) {
    setOpponent(null);
    setRandom(src);
  }
  function chooseBotFolder(id: string | null) {
    setOpponent(null);
    setRandom("BOT");
    setBotFolder(id);
    setBotFormat(false);
    const f = botFolders.find((x) => x.id === id);
    if (f) bringBanList(f.banListId, `the ${f.name} folder's`);
  }
  function chooseBotFormat() {
    setOpponent(null);
    setRandom("BOT");
    setBotFolder(null);
    setBotFormat(true);
  }
  function chooseBanList(id: number | null) {
    setBanList(id);
    setBanNote(null);
  }

  // YGO-159: the bot deck folders of the lobby's ban list. Drawing from them (the default) needs one; without, any folder.
  const formatFolders = banList == null ? [] : botFolders.filter((f) => f.decks > 0 && f.banListId === banList);
  const byFormat = random === "BOT" && botFormat && formatFolders.length > 0;
  const fromFolder = random === "BOT" && !byFormat ? botFolder : null;

  // The check (the ban list, and the cards the engine can play: YGO-132), again whenever a deck, the category or the list changes.
  useEffect(() => {
    setCheck(null);
    if (!deck) return;
    let cancelled = false;
    duelApi.checkPractice(deck, opponent, opponent ? null : random, banList, fromFolder, byFormat)
      .then((c) => { if (!cancelled) setCheck(c); })
      .catch(() => {});
    return () => { cancelled = true; };
  }, [deck, opponent, random, banList, fromFolder, byFormat]);

  if (decks === null) return <section className="panel duel-lobby"><h2>New duel</h2><p className="muted">Loading…</p></section>;
  if (decks.length === 0) {
    return (
      <section className="panel duel-lobby">
        <h2>New duel</h2>
        <p className="muted">
          You need a deck to duel: build one in <Link to="/decks">Decks</Link>, or draft one in a <Link to="/gauntlets">Gauntlet</Link>.
        </p>
      </section>
    );
  }

  const mine = own.find((d) => d.id === deck);
  // The bot's list shows one source at a time (and one folder's bot decks, when a folder is chosen).
  // The bot's list shows one source at a time; the bot decks by folder, each folder with its own "Random" row (YGO-159).
  const shownOpponents = (opponents ?? []).filter((o) => o.source === random);
  const folderName = botFolders.find((f) => f.id === fromFolder)?.name;
  const formatNames = formatFolders.map((f) => f.name);
  const inPool = (o: PracticeDeck) => random !== "BOT" || (byFormat ? formatNames.includes(o.folders[0]) : !folderName || o.folders[0] === folderName);
  const randomPool = shownOpponents.filter((o) => inPool(o) && o.id !== deck && o.cards > 0).length;
  const randomOn = opponent === null;
  const hint = (on: boolean) => on ? randomNote(randomPool, random, check) : undefined;
  const randomChoices: RandomChoices = random !== "BOT" ? {
    top: [{
      key: random, chosen: randomOn, onPick: () => setOpponent(null), hint: hint(randomOn),
      label: random === "GAUNTLET" ? `Random Gauntlet deck${mine?.source === "GAUNTLET" ? " from the same card pool" : ""}` : "Random deck of yours",
    }],
    chosen: null,
  } : {
    top: [
      ...(formatFolders.length > 0 ? [{
        key: "format", label: `Random bot deck for ${banName(banList)}`, chosen: randomOn && byFormat,
        hint: hint(randomOn && byFormat), onPick: chooseBotFormat,
      }] : []),
      // "Any format" only says something when the ban list's folders aren't all of them.
      ...(formatFolders.length < botFolders.filter((f) => f.decks > 0).length ? [{
        key: "any", label: formatFolders.length > 0 ? "Random bot deck, any format" : "Random bot deck",
        chosen: randomOn && !byFormat && !fromFolder, hint: hint(randomOn && !byFormat && !fromFolder), onPick: () => chooseBotFolder(null),
      }] : []),
    ],
    inFolder: (name) => {
      const f = botFolders.find((x) => x.name === name);
      if (!f) return undefined;
      const on = randomOn && !byFormat && fromFolder === f.id;
      return { key: `folder:${f.id}`, label: `Random ${f.name} deck`, chosen: on, hint: hint(on), onPick: () => chooseBotFolder(f.id) };
    },
    folderHint: (name) => botFolders.find((x) => x.name === name)?.banList ?? "no ban list",
    chosen: null,
  };
  if (randomOn) {
    // The closed picker says what the bot draws from (YGO-159): which decks, their format, how many.
    const label = random !== "BOT" ? randomChoices.top[0].label
      : byFormat ? `Random bot deck for ${banName(banList)}`
      : folderName ? `Random ${folderName} deck` : formatFolders.length > 0 ? "Random bot deck, any format" : "Random bot deck";
    const count = check?.opponent === null ? check.randomDecks : randomPool;
    const format = random !== "BOT" ? null
      : byFormat ? formatNames.join(", ") : folderName ? botFolders.find((f) => f.id === fromFolder)?.banList ?? "no ban list" : "every folder";
    randomChoices.chosen = { label, detail: [SOURCE_TAB[random], format, `${count} deck${count === 1 ? "" : "s"}`].filter(Boolean).join(" · ") };
  }
  const sources = tabOf(tab).bot;
  const sourceAvailable = (src: DeckSource) => src === "GAUNTLET" || (src === "BOT"
    ? botFolders.some((f) => f.decks > 0)
    : !!opponents?.some((o) => o.source === "EDITOR" && o.id !== deck && o.cards > 0));
  const numbers = { lp: whole(lp), botLp: whole(botLp), hand: whole(hand), draw: whole(draw) };
  const invalid = {
    lp: !inRange(numbers.lp, 1, MAX_LP),
    botLp: !inRange(numbers.botLp, 1, MAX_LP),
    hand: !inRange(numbers.hand, 0, MAX_HAND),
    draw: !inRange(numbers.draw, 0, MAX_DRAW),
  };
  const checking = check === null;
  // A random opponent is drawn from the decks that keep to the list (failing that, a copy of yours), so only a chosen one can break it.
  const legal = banList == null || (check !== null && check.deck.length === 0 && (check.opponent ?? []).length === 0);
  const unplayable = (check?.deckCards?.unplayable.length ?? 0) + (check?.opponentCards?.unplayable.length ?? 0) > 0;
  const canStart = !!mine && mine.cards > 0 && !starting && !checking && legal && !unplayable && !Object.values(invalid).some(Boolean);

  async function start() {
    setStarting(true);
    setError(null);
    try {
      const { id } = await duelApi.startPractice({
        deck, opponent, random: opponent ? null : random, botFolder: opponent ? null : fromFolder, botFormat: !opponent && byFormat, banList,
        startingLp: numbers.lp!, botLp: numbers.botLp!, startingHand: numbers.hand!, drawPerTurn: numbers.draw!,
        firstPlayer: first, reveal: admin && reveal, masterRule, hardBot,
      });
      navigate(`/duels/${id}`);
    } catch (e) {
      setError({ message: (e as Error).message, tooMany: e instanceof ApiError && e.status === 409 });
      setStarting(false);
    }
  }

  // A hand test (YGO-137): the deck against an opponent that does nothing, with a random hand going first; the duel page's
  // Hand test tab chooses the cards and turn order. No ban list or numbers: it's for trying starts.
  const ownUnplayable = (check?.deckCards?.unplayable.length ?? 0) > 0;
  const canHandTest = !!mine && mine.cards > 0 && !starting && !ownUnplayable;
  async function startHandTest() {
    setStarting(true);
    setError(null);
    try {
      const { id } = await duelApi.startHandTest(deck);
      navigate(`/duels/${id}`);
    } catch (e) {
      setError({ message: (e as Error).message, tooMany: e instanceof ApiError && e.status === 409 });
      setStarting(false);
    }
  }

  return (
    <section className="panel duel-lobby">
      <h2>New duel</h2>
      <nav className="tabs lobby-tabs" aria-label="Duel with">
        {TABS.map((t) => (
          <button key={t.id} type="button" className={t.id === tab ? "active" : ""} aria-pressed={t.id === tab} onClick={() => onTab(t.id)}>
            {t.label}
          </button>
        ))}
      </nav>
      <p className="muted small">
        {tab === "decks" ? "Your decks against the bot's. It doesn't count towards anything."
          : <>Your Gauntlet decks against the bot. Practice only: to play a Gauntlet duel that counts, challenge a player
            from the <Link to="/gauntlets">Gauntlet</Link>'s page.</>}
      </p>

      {own.length === 0 ? (
        <p className="muted lobby-empty">
          {tab === "decks"
            ? <>Build a deck in <Link to="/decks">Decks</Link> to duel with it{decks.some((d) => d.source === "GAUNTLET") && <>, or duel with a Gauntlet deck on the <button type="button" className="link" onClick={() => onTab("gauntlet")}>Gauntlet</button> tab</>}.</>
            : <>No finished Gauntlet decks yet: draft one in a <Link to="/gauntlets">Gauntlet</Link>.</>}
        </p>
      ) : <>
      <div className="lobby-decks">
        <div className="lobby-side">
          <h3>Your deck</h3>
          <DeckPicker key={tab} label="Your deck" decks={own} value={deck || null}
                      onChange={(id) => { const d = own.find((x) => x.id === id); if (d) chooseDeck(d); }} />
          {mine && <DeckLine deck={mine} />}
          {check && <Violations list={check.deck} whose="Your deck" />}
          {check?.deckCards && <EngineNotes notes={check.deckCards} pools={check.testedPools} whose="Your deck" />}
        </div>

        <div className="lobby-side">
          <h3>The bot's deck</h3>
          {/* YGO-150 (Theo): where the deck comes from first, then one list of only those decks, "Random" at its top. */}
          <span className="layout-toggle lobby-source" role="group" aria-label="Where the bot's deck comes from">
            {sources.map((src) => (
              <button key={src} type="button" className={random === src ? "on" : ""} aria-pressed={random === src}
                      disabled={!sourceAvailable(src)} onClick={() => chooseSource(src)}>
                {SOURCE_TAB[src]}
              </button>
            ))}
          </span>
          {/* YGO-159: one picker, the bot decks by folder (format) with "Random" rows; no separate folder control. */}
          {opponents && (
            <div className="lobby-field">
              <DeckPicker key={random} label="The bot's deck" decks={shownOpponents} value={opponent}
                          onChange={chooseOpponent} byOwner random={randomChoices} />
            </div>
          )}
          {opponent === null && opponents === null && <p className="muted small">…</p>}
          {opponent !== null && opponents && (() => { const o = opponents.find((x) => x.id === opponent); return o && <DeckLine deck={o} />; })()}
          {/* The closed picker counts the decks drawn from; only "none, so a mirror match" needs saying here. */}
          {randomOn && opponents && (check?.opponent === null ? check.randomDecks : randomPool) === 0 && (
            <p className="muted small">{randomNote(randomPool, random, check)}</p>
          )}
          {banNote && (
            <p className="muted small lobby-ban-note">
              {banNote.text}{" "}
              <button type="button" className="link" onClick={() => { setBanList(banNote.before); setBanNote(null); }}>Undo</button>
            </p>
          )}
          {check?.opponent && <Violations list={check.opponent} whose="The bot's deck" />}
          {check?.opponentCards && <EngineNotes notes={check.opponentCards} pools={check.testedPools} whose="The bot's deck" />}
        </div>
      </div>

      <h3>Rules</h3>
      <div className="form-grid lobby-rules">
        <label>
          Ban list
          <Select value={banList == null ? "" : String(banList)} onChange={(v) => chooseBanList(v === "" ? null : Number(v))} options={[
            { value: "", label: "No ban list" },
            ...banLists.map((b) => ({ value: String(b.id), label: b.name })),
          ]} />
        </label>
        <label>
          Who goes first
          <Select value={first} onChange={(v) => setFirst(v as typeof first)} options={[
            { value: "COIN", label: "Coin toss" }, { value: "ME", label: "You" }, { value: "BOT", label: "The bot" },
          ]} />
        </label>
      </div>
      {/* Theo (YGO-159): the numbers are rarely changed, so they're folded away; the summary says what they are. Open
          while one is out of range, since that's what stops the duel. */}
      <details className="lobby-more" open={moreRules || Object.values(invalid).some(Boolean)}
               onToggle={(e) => setMoreRules(e.currentTarget.open)}>
        <summary>
          More rules:{" "}
          <span className="muted small">
            {lp === botLp ? `${lp} LP each` : `${lp} LP, the bot ${botLp}`} · {hand}-card hand · {draw} drawn per turn
            {masterRule !== CURRENT_MASTER_RULE && ` · Master Rule ${masterRule}`}
          </span>
        </summary>
        <div className="form-grid lobby-rules">
          <NumberField label="Your Life Points" value={lp} onChange={setLp} invalid={invalid.lp} min={1} max={MAX_LP} step={100} />
          <NumberField label="The bot's Life Points" value={botLp} onChange={setBotLp} invalid={invalid.botLp} min={1} max={MAX_LP} step={100} />
          <NumberField label="Starting hand" value={hand} onChange={setHand} invalid={invalid.hand} min={0} max={MAX_HAND} />
          <NumberField label="Cards drawn per turn" value={draw} onChange={setDraw} invalid={invalid.draw} min={0} max={MAX_DRAW} />
          <MasterRuleField value={masterRule} onChange={setMasterRule} />
        </div>
      </details>
      {/* YGO-263: opt in to the hard bot. The tip sits outside the label, so opening it doesn't tick the box. */}
      <div className="lobby-hard-bot">
        <label className="check">
          <input type="checkbox" checked={hardBot} onChange={(e) => setHardBot(e.target.checked)} />
          Hard bot <span className="muted small">(its turns can take several seconds)</span>
        </label>
        <InfoTip label="Hard bot">
          The hard bot plays each of its options out a few times before choosing, so it thinks for several seconds on its
          turns. It knows your decklist, as every bot does, but never your hand or the order of your deck.
        </InfoTip>
      </div>
      {admin && (
        <label className="check lobby-reveal small" title="Site admins only: to check the bot's plays. Its deck stays hidden.">
          <input type="checkbox" checked={reveal} onChange={(e) => setReveal(e.target.checked)} />
          Show the bot's cards <span className="muted">(admin: its hand, Set cards and Extra Deck, never its deck)</span>
        </label>
      )}

      <div className="lobby-start">
        <button type="button" className="primary" disabled={!canStart} onClick={() => void start()}>
          {starting ? "Starting…" : "Start duel"}
        </button>
        <button type="button" disabled={!canHandTest} onClick={() => void startHandTest()}
                title="Your deck against an opponent that does nothing, to try your opening hands: a random hand, going first. Choose cards and turn order on the duel page.">
          Hand test
        </button>
        {checking && <span className="muted small">Checking the decks…</span>}
        {!checking && !legal && <span className="bad small">Both decks must keep to the ban list.</span>}
        {!checking && unplayable && <span className="bad small">The duel engine can't play every card yet.</span>}
        {mine && mine.cards === 0 && <span className="bad small">Your deck has no Main Deck cards.</span>}
      </div>
      {error && (
        <p className="bad small" role="alert">
          {error.message}{error.tooMany && <> See your duels below.</>}
        </p>
      )}
      </>}
    </section>
  );
}

export function DeckLine({ deck }: { deck: PracticeDeck }) {
  return (
    <p className="muted small lobby-deck-line">
      <span className="badge neutral">{SOURCE_LABEL[deck.source]}</span> {deck.cards} cards
      {!deck.mine && deck.owner && <> · {deck.owner}'s</>}
      {deck.source === "GAUNTLET" ? <> · card pool to {deck.tcgCutoff}</>
        : deck.source === "BOT" ? <> · {deck.folders[0]}</>
        : deck.tcgCutoff ? <> · format to {deck.tcgCutoff}</> : null}
      {deck.view && <> · <Link to={deck.view} target="_blank" rel="noopener" title="See this deck's cards (a new tab, view only)">View deck</Link></>}
    </p>
  );
}

/**
 * What the duel engine says about a deck's cards (YGO-132): those it can't play stop the duel; those outside the pools
 * it's tested against are allowed, with a note. The pools come from the duel service, so the note follows when one is
 * added.
 */
export function EngineNotes({ notes, pools, whose }: { notes: CardNotes; pools: string[]; whose: string }) {
  if (notes.unplayable.length === 0 && notes.untested.length === 0) return null;
  const tested = pools.length ? pools.map(poolName).join(", ") : "none yet";
  return (
    <div className="lobby-engine-notes">
      {notes.unplayable.length > 0 && (
        <p className="small danger-text" role="alert">
          {whose} has cards the duel engine can't play yet: {notes.unplayable.join(", ")}.
        </p>
      )}
      {notes.untested.length > 0 && (
        <p className="small muted" title={notes.untested.join(", ")}>
          {notes.untested.length <= 5 ? notes.untested.join(", ") : `${notes.untested.length} cards`}{" "}
          {notes.untested.length === 1 ? "is" : "are"} outside the pool{pools.length === 1 ? "" : "s"} the
          duel engine is tested against ({tested}): {notes.untested.length === 1 ? "it" : "they"} should work, and the bot may misplay
          {notes.untested.length === 1 ? " it" : " them"}.
        </p>
      )}
    </div>
  );
}

export function Violations({ list, whose }: { list: BanViolation[]; whose: string }) {
  if (list.length === 0) return null;
  return (
    <div className="lobby-violations" role="alert">
      <p className="small danger-text">{whose} breaks the ban list:</p>
      <ul className="small">
        {list.map((v) => (
          <li key={v.card}>
            {v.card} <span className={`badge ban-${v.status.toLowerCase()}`}>{STATUS_LABEL[v.status]}</span>{" "}
            <span className="muted">
              {v.copies} {v.copies === 1 ? "copy" : "copies"}{v.allowed > 0 && <>, {v.allowed} allowed</>}
            </span>
          </li>
        ))}
      </ul>
    </div>
  );
}

/** What a random draw picks from: the decks that keep to the ban list (the check's count), or failing any, a copy of yours. */
function randomNote(others: number, random: DeckSource, check: PracticeCheck | null): string {
  const what = random === "GAUNTLET" ? "Gauntlet deck" : random === "BOT" ? "bot deck" : "deck of yours";
  if (check && check.opponent === null) {
    return check.randomDecks === 0
      ? `No other ${what} keeps to the ban list and plays in the engine: the bot plays a copy of yours.`
      : `Drawn from ${check.randomDecks} ${what}${check.randomDecks === 1 ? " that keeps" : "s that keep"} to the ban list.`;
  }
  return others === 0 ? `No other ${what} yet: the bot plays a copy of yours.`
    : `Drawn from ${others} ${what}${others === 1 ? "" : "s"}.`;
}

export function NumberField({ label, value, onChange, invalid, min, max, step = 1 }: {
  label: string; value: string; onChange: (v: string) => void; invalid: boolean; min: number; max: number; step?: number;
}) {
  return (
    <label>
      {label}
      <input type="number" inputMode="numeric" value={value} min={min} max={max} step={step}
        aria-invalid={invalid} className={invalid ? "invalid" : ""} onChange={(e) => onChange(e.target.value)} />
      {invalid && <span className="bad small">{min} to {max.toLocaleString()}</span>}
    </label>
  );
}

export function whole(text: string): number | null {
  const n = Number(text);
  return text.trim() !== "" && Number.isInteger(n) ? n : null;
}

export function inRange(n: number | null, min: number, max: number): boolean {
  return n !== null && n >= min && n <= max;
}

/** The Master Rule a duel plays (YGO-189): the current one unless chosen, for a format from before it. */
export function MasterRuleField({ value, onChange }: { value: number; onChange: (n: number) => void }) {
  return (
    <label>
      Master Rule
      <Select value={String(value)} onChange={(v) => onChange(Number(v))}
        options={MASTER_RULES.map((r) => ({ value: String(r.value), label: r.label, hint: r.hint }))} />
    </label>
  );
}

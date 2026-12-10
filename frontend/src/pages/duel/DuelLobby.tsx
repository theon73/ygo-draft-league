import { useEffect, useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import { ApiError, type ExploreSummary } from "../../api/client";
import { type BanViolation, type BotFolder, type CardNotes, type DeckSource, type PracticeCheck, type PracticeDeck, type PracticeSettings, duelApi } from "../../api/duel";
import { useApi } from "../../hooks/useApi";
import { useSession } from "../../auth/session";
import DeckPicker from "./DeckPicker";
import Select from "../../components/Select";

const DEFAULT_LP = 8000;
// The backend's limits (Practice.MAX_LP and friends).
const MAX_LP = 100_000;
const MAX_HAND = 20;
const MAX_DRAW = 5;

const SOURCE_LABEL: Record<DeckSource, string> = { GAUNTLET: "Gauntlet", EDITOR: "Your deck", BOT: "Bot deck" };
const SOURCES: DeckSource[] = ["BOT", "GAUNTLET", "EDITOR"];
const SOURCE_TAB: Record<DeckSource, string> = { BOT: "Bot decks", GAUNTLET: "Gauntlet decks", EDITOR: "Your decks" };

/** The random category a deck defaults to. Theo: editor decks default to the site's bot decks once there are any (YGO-150). */
const defaultRandom = (d: PracticeDeck, botDecks: boolean): DeckSource => d.source === "EDITOR" && botDecks ? "BOT" : "GAUNTLET";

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
 * The number fields keep their text as typed (a string), so clearing one to retype doesn't snap it back to 0; it's only
 * parsed when checking and sending.
 */
export default function DuelLobby({ initialDeck }: { initialDeck: string | null }) {
  const navigate = useNavigate();
  const [decks, setDecks] = useState<PracticeDeck[] | null>(null);
  const banLists = useApi<ExploreSummary>("/explore/summary").data?.banLists ?? [];

  const [deck, setDeck] = useState<string>("");
  const [opponents, setOpponents] = useState<PracticeDeck[] | null>(null);
  const [opponent, setOpponent] = useState<string | null>(null); // null: a random deck of the `random` category
  const [random, setRandom] = useState<DeckSource>("GAUNTLET");
  const [botFolders, setBotFolders] = useState<BotFolder[]>([]);
  const [botFolder, setBotFolder] = useState<string | null>(null); // random bot decks: from this folder (null: all)
  const [banList, setBanList] = useState<number | null>(null);
  const [lp, setLp] = useState(String(DEFAULT_LP));
  const [botLp, setBotLp] = useState(String(DEFAULT_LP));
  const [hand, setHand] = useState("5");
  const [draw, setDraw] = useState("1");
  const [first, setFirst] = useState<NonNullable<PracticeSettings["firstPlayer"]>>("COIN");
  const [check, setCheck] = useState<PracticeCheck | null>(null);
  // Site admins (YGO-151): see the bot's hand and Set cards, to check its plays.
  const admin = !!useSession().session?.user?.admin;
  const [reveal, setReveal] = useState(false);
  const [starting, setStarting] = useState(false);
  const [error, setError] = useState<{ message: string; tooMany: boolean } | null>(null);

  // The bot deck folders first, since whether there are any bot decks decides an editor deck's default category.
  useEffect(() => {
    duelApi.botFolders().catch(() => [] as BotFolder[]).then((folders) => {
      setBotFolders(folders);
      return duelApi.practiceDecks().then((list) => {
        setDecks(list);
        const chosen = list.find((d) => d.id === initialDeck) ?? list.find((d) => d.cards > 0) ?? list[0];
        if (chosen) chooseDeck(chosen, folders);
      });
    }).catch(() => setDecks([]));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [initialDeck]);

  // A new deck of yours: the decks the bot can play against it, its own ban list as the default, and its random category.
  function chooseDeck(d: PracticeDeck, folders = botFolders) {
    setDeck(d.id);
    setOpponent(null);
    setOpponents(null);
    setRandom(defaultRandom(d, folders.some((f) => f.decks > 0)));
    setBotFolder(null);
    setBanList(d.banListId);
    duelApi.practiceOpponents(d.id).then(setOpponents).catch(() => setOpponents([]));
  }

  // A bot deck, or a folder of them, brings its folder's ban list (YGO-150); other decks leave the list as it is.
  function chooseOpponent(id: string) {
    setOpponent(id);
    const o = opponents?.find((x) => x.id === id);
    if (o?.source === "BOT" && o.banListId != null) setBanList(o.banListId);
  }
  function chooseSource(src: DeckSource) {
    if (src === "BOT") { chooseBotFolder(botFolder); return; }
    setOpponent(null);
    setRandom(src);
  }
  function chooseBotFolder(id: string | null) {
    setOpponent(null);
    setRandom("BOT");
    setBotFolder(id);
    const f = botFolders.find((x) => x.id === id);
    if (f?.banListId != null) setBanList(f.banListId);
  }

  // The check (the ban list, and the cards the engine can play: YGO-132), again whenever a deck, the category or the list changes.
  useEffect(() => {
    setCheck(null);
    if (!deck) return;
    let cancelled = false;
    duelApi.checkPractice(deck, opponent, opponent ? null : random, banList, botFolder)
      .then((c) => { if (!cancelled) setCheck(c); })
      .catch(() => {});
    return () => { cancelled = true; };
  }, [deck, opponent, random, banList, botFolder]);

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

  const mine = decks.find((d) => d.id === deck);
  // The bot's list shows one source at a time (and one folder's bot decks, when a folder is chosen).
  const folderName = botFolders.find((f) => f.id === botFolder)?.name;
  const inSource = (o: PracticeDeck) => o.source === random && (random !== "BOT" || !folderName || o.folders[0] === folderName);
  const shownOpponents = (opponents ?? []).filter(inSource);
  const randomPool = shownOpponents.filter((o) => o.id !== deck && o.cards > 0).length;
  const randomLabel = random === "BOT" ? `Random bot deck${folderName ? ` from ${folderName}` : ""}`
    : random === "GAUNTLET" ? `Random Gauntlet deck${mine?.source === "GAUNTLET" ? " from the same card pool" : ""}`
    : "Random deck of yours";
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
        deck, opponent, random: opponent ? null : random, botFolder: !opponent && random === "BOT" ? botFolder : null, banList,
        startingLp: numbers.lp!, botLp: numbers.botLp!, startingHand: numbers.hand!, drawPerTurn: numbers.draw!,
        firstPlayer: first, reveal: admin && reveal,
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
      <p className="muted small">Practice against the bot. It doesn't count towards anything.</p>

      <div className="lobby-decks">
        <div className="lobby-side">
          <h3>Your deck</h3>
          <DeckPicker label="Your deck" decks={decks} value={deck || null}
                      onChange={(id) => { const d = decks.find((x) => x.id === id); if (d) chooseDeck(d); }} />
          {mine && <DeckLine deck={mine} />}
          {check && <Violations list={check.deck} whose="Your deck" />}
          {check?.deckCards && <EngineNotes notes={check.deckCards} pools={check.testedPools} whose="Your deck" />}
        </div>

        <div className="lobby-side">
          <h3>The bot's deck</h3>
          {/* YGO-150 (Theo): where the deck comes from first, then one list of only those decks, "Random" at its top. */}
          <span className="layout-toggle lobby-source" role="group" aria-label="Where the bot's deck comes from">
            {SOURCES.map((src) => (
              <button key={src} type="button" className={random === src ? "on" : ""} aria-pressed={random === src}
                      disabled={!sourceAvailable(src)} onClick={() => chooseSource(src)}>
                {SOURCE_TAB[src]}
              </button>
            ))}
          </span>
          {random === "BOT" && (
            <label className="lobby-field">
              Folder
              <Select ariaLabel="Bot deck folder" value={botFolder ?? ""} onChange={(v) => chooseBotFolder(v === "" ? null : v)}
                options={[
                  { value: "", label: "Every folder", hint: `${botFolders.reduce((n, f) => n + f.decks, 0)} decks` },
                  ...botFolders.filter((f) => f.decks > 0).map((f) => ({
                    value: f.id, label: f.name, hint: `${f.decks} deck${f.decks === 1 ? "" : "s"}${f.banList ? ` · ${f.banList}` : ""}`,
                  })),
                ]} />
            </label>
          )}
          {opponents && (
            <label className="lobby-field">
              Deck
              <DeckPicker key={`${random}:${botFolder ?? ""}`} label="The bot's deck" decks={shownOpponents} value={opponent}
                          onChange={chooseOpponent} byOwner
                          random={{ label: randomLabel, hint: opponent === null ? randomNote(randomPool, random, check) : undefined,
                                    chosen: opponent === null, onPick: () => setOpponent(null) }} />
            </label>
          )}
          {opponent === null && opponents === null && <p className="muted small">…</p>}
          {opponent !== null && opponents && (() => { const o = opponents.find((x) => x.id === opponent); return o && <DeckLine deck={o} />; })()}
          {opponent === null && opponents && <p className="muted small">{randomNote(randomPool, random, check)}</p>}
          {check?.opponent && <Violations list={check.opponent} whose="The bot's deck" />}
          {check?.opponentCards && <EngineNotes notes={check.opponentCards} pools={check.testedPools} whose="The bot's deck" />}
        </div>
      </div>

      <h3>Rules</h3>
      <div className="form-grid lobby-rules">
        <label>
          Ban list
          <Select value={banList == null ? "" : String(banList)} onChange={(v) => setBanList(v === "" ? null : Number(v))} options={[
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
        <NumberField label="Your Life Points" value={lp} onChange={setLp} invalid={invalid.lp} min={1} max={MAX_LP} step={100} />
        <NumberField label="The bot's Life Points" value={botLp} onChange={setBotLp} invalid={invalid.botLp} min={1} max={MAX_LP} step={100} />
        <NumberField label="Starting hand" value={hand} onChange={setHand} invalid={invalid.hand} min={0} max={MAX_HAND} />
        <NumberField label="Cards drawn per turn" value={draw} onChange={setDraw} invalid={invalid.draw} min={0} max={MAX_DRAW} />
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
    </section>
  );
}

export function DeckLine({ deck }: { deck: PracticeDeck }) {
  return (
    <p className="muted small lobby-deck-line">
      <span className="badge neutral">{SOURCE_LABEL[deck.source]}</span> {deck.cards} cards
      {!deck.mine && <> · {deck.owner}'s</>}
      {deck.source === "GAUNTLET" ? <> · card pool to {deck.tcgCutoff}</>
        : deck.source === "BOT" ? <> · {deck.folders[0]}</>
        : deck.tcgCutoff ? <> · format to {deck.tcgCutoff}</> : null}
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

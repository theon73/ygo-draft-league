import { useEffect, useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import { ApiError, type ExploreSummary } from "../../api/client";
import { type BanViolation, type PracticeCheck, type PracticeDeck, type PracticeSettings, duelApi } from "../../api/duel";
import { useApi } from "../../hooks/useApi";

const DEFAULT_LP = 8000;
// The backend's limits (Practice.MAX_LP and friends).
const MAX_LP = 100_000;
const MAX_HAND = 20;
const MAX_DRAW = 5;

const SOURCE_LABEL: Record<PracticeDeck["source"], string> = { GAUNTLET: "Gauntlet" };
const STATUS_LABEL: Record<BanViolation["status"], string> = {
  FORBIDDEN: "Forbidden", LIMITED: "Limited", SEMI_LIMITED: "Semi-Limited",
};

/**
 * The duel lobby (YGO-127): your deck, the bot's (a random one of the same card pool, or one you choose), a ban list both
 * decks must keep to, Life Points (the bot's can differ, as a handicap), starting hand, draws per turn and who goes
 * first. `initialDeck` preselects one of your decks (the Gauntlet's "Duel a bot with this deck" links here with it).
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
  const [opponent, setOpponent] = useState<string | null>(null); // null: a random deck of the pool
  const [banList, setBanList] = useState<number | null>(null);
  const [lp, setLp] = useState(String(DEFAULT_LP));
  const [botLp, setBotLp] = useState(String(DEFAULT_LP));
  const [hand, setHand] = useState("5");
  const [draw, setDraw] = useState("1");
  const [first, setFirst] = useState<NonNullable<PracticeSettings["firstPlayer"]>>("COIN");
  const [check, setCheck] = useState<PracticeCheck | null>(null);
  const [starting, setStarting] = useState(false);
  const [error, setError] = useState<{ message: string; tooMany: boolean } | null>(null);

  useEffect(() => {
    duelApi.practiceDecks().then((list) => {
      setDecks(list);
      const chosen = list.find((d) => d.id === initialDeck) ?? list[0];
      if (chosen) chooseDeck(chosen);
    }).catch(() => setDecks([]));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [initialDeck]);

  // A new deck of yours: its pool's decks for the bot, and its Gauntlet's ban list as the default.
  function chooseDeck(d: PracticeDeck) {
    setDeck(d.id);
    setOpponent(null);
    setOpponents(null);
    setBanList(d.banListId);
    duelApi.practiceOpponents(d.id).then(setOpponents).catch(() => setOpponents([]));
  }

  // The ban list check, again whenever a deck or the list changes. Without a list there's nothing to break.
  useEffect(() => {
    setCheck(null);
    if (!deck || banList == null) return;
    let cancelled = false;
    duelApi.checkPractice(deck, opponent, banList)
      .then((c) => { if (!cancelled) setCheck(c); })
      .catch(() => {});
    return () => { cancelled = true; };
  }, [deck, opponent, banList]);

  if (decks === null) return <section className="panel duel-lobby"><h2>New duel</h2><p className="muted">Loading…</p></section>;
  if (decks.length === 0) {
    return (
      <section className="panel duel-lobby">
        <h2>New duel</h2>
        <p className="muted">
          You need a finished deck to duel. Draft one in a <Link to="/gauntlets">Gauntlet</Link>, then come back here.
        </p>
      </section>
    );
  }

  const mine = decks.find((d) => d.id === deck);
  const numbers = { lp: whole(lp), botLp: whole(botLp), hand: whole(hand), draw: whole(draw) };
  const invalid = {
    lp: !inRange(numbers.lp, 1, MAX_LP),
    botLp: !inRange(numbers.botLp, 1, MAX_LP),
    hand: !inRange(numbers.hand, 0, MAX_HAND),
    draw: !inRange(numbers.draw, 0, MAX_DRAW),
  };
  const checking = banList != null && check === null;
  // A random opponent is drawn from the decks that keep to the list (failing that, a copy of yours), so only a chosen one can break it.
  const legal = banList == null || (check !== null && check.deck.length === 0 && (check.opponent ?? []).length === 0);
  const canStart = !!mine && !starting && !checking && legal && !Object.values(invalid).some(Boolean);

  async function start() {
    setStarting(true);
    setError(null);
    try {
      const { id } = await duelApi.startPractice({
        deck, opponent, banList,
        startingLp: numbers.lp!, botLp: numbers.botLp!, startingHand: numbers.hand!, drawPerTurn: numbers.draw!,
        firstPlayer: first,
      });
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
          <select aria-label="Your deck" value={deck}
            onChange={(e) => { const d = decks.find((x) => x.id === e.target.value); if (d) chooseDeck(d); }}>
            {decks.map((d) => <option key={d.id} value={d.id}>{d.name} · {d.gauntlet}</option>)}
          </select>
          {mine && <DeckLine deck={mine} />}
          {check && <Violations list={check.deck} whose="Your deck" />}
        </div>

        <div className="lobby-side">
          <h3>The bot's deck</h3>
          <label className="check">
            <input type="radio" name="opponent" checked={opponent === null} onChange={() => setOpponent(null)} />
            A random deck from the same card pool
          </label>
          <label className="check">
            <input type="radio" name="opponent" checked={opponent !== null} disabled={!opponents?.length}
              onChange={() => opponents?.length && setOpponent(opponents.find((o) => o.id !== deck)?.id ?? opponents[0].id)} />
            Choose a deck
          </label>
          {opponent !== null && opponents && (
            <>
              <select aria-label="The bot's deck" value={opponent} onChange={(e) => setOpponent(e.target.value)}>
                {opponents.map((o) => (
                  <option key={o.id} value={o.id}>
                    {o.name}{o.mine ? " (yours)" : ` · ${o.owner}`} · {o.gauntlet}
                  </option>
                ))}
              </select>
              {(() => { const o = opponents.find((x) => x.id === opponent); return o && <DeckLine deck={o} />; })()}
            </>
          )}
          {opponent === null && (
            <p className="muted small">
              {opponents === null ? "…" : randomNote(opponents.filter((o) => o.id !== deck).length, check)}
            </p>
          )}
          {check?.opponent && <Violations list={check.opponent} whose="The bot's deck" />}
        </div>
      </div>

      <h3>Rules</h3>
      <div className="form-grid lobby-rules">
        <label>
          Ban list
          <select value={banList ?? ""} onChange={(e) => setBanList(e.target.value === "" ? null : Number(e.target.value))}>
            <option value="">No ban list</option>
            {banLists.map((b) => <option key={b.id} value={b.id}>{b.name}</option>)}
          </select>
        </label>
        <label>
          Who goes first
          <select value={first} onChange={(e) => setFirst(e.target.value as typeof first)}>
            <option value="COIN">Coin toss</option>
            <option value="ME">You</option>
            <option value="BOT">The bot</option>
          </select>
        </label>
        <NumberField label="Your Life Points" value={lp} onChange={setLp} invalid={invalid.lp} min={1} max={MAX_LP} step={100} />
        <NumberField label="The bot's Life Points" value={botLp} onChange={setBotLp} invalid={invalid.botLp} min={1} max={MAX_LP} step={100} />
        <NumberField label="Starting hand" value={hand} onChange={setHand} invalid={invalid.hand} min={0} max={MAX_HAND} />
        <NumberField label="Cards drawn per turn" value={draw} onChange={setDraw} invalid={invalid.draw} min={0} max={MAX_DRAW} />
      </div>

      <div className="lobby-start">
        <button type="button" className="primary" disabled={!canStart} onClick={() => void start()}>
          {starting ? "Starting…" : "Start duel"}
        </button>
        {checking && <span className="muted small">Checking the ban list…</span>}
        {!checking && !legal && <span className="bad small">Both decks must keep to the ban list.</span>}
      </div>
      {error && (
        <p className="bad small" role="alert">
          {error.message}{error.tooMany && <> See your duels below.</>}
        </p>
      )}
    </section>
  );
}

function DeckLine({ deck }: { deck: PracticeDeck }) {
  return (
    <p className="muted small lobby-deck-line">
      <span className="badge neutral">{SOURCE_LABEL[deck.source]}</span> {deck.cards} cards
      {!deck.mine && <> · {deck.owner}'s</>} · card pool to {deck.tcgCutoff}
    </p>
  );
}

function Violations({ list, whose }: { list: BanViolation[]; whose: string }) {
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

function randomNote(others: number, check: PracticeCheck | null): string {
  if (check && check.opponent === null) {
    return check.randomDecks === 0
      ? "No other deck of this pool keeps to the ban list: the bot plays a copy of yours."
      : `One of ${check.randomDecks} deck${check.randomDecks === 1 ? "" : "s"} that keep to the ban list.`;
  }
  return others === 0 ? "No other deck of this pool yet: the bot plays a copy of yours."
    : `One of ${others} deck${others === 1 ? "" : "s"}: ended Gauntlets' and your own.`;
}

function NumberField({ label, value, onChange, invalid, min, max, step = 1 }: {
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

function whole(text: string): number | null {
  const n = Number(text);
  return text.trim() !== "" && Number.isInteger(n) ? n : null;
}

function inRange(n: number | null, min: number, max: number): boolean {
  return n !== null && n >= min && n <= max;
}

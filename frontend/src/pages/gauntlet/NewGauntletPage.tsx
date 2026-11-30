import { useState } from "react";
import { useNavigate } from "react-router-dom";
import { apiPost, type CreateGauntletRequest, type ExploreSummary } from "../../api/client";
import { useSession } from "../../auth/session";
import { EmptyState, Loading } from "../../components/Feedback";
import InfoTip from "../../components/InfoTip";
import { useApi } from "../../hooks/useApi";

/** About 55% monsters, 25% spells, the rest traps (the backend's GauntletSettings.Proportions.defaultFor). */
function defaultProportions(size: number) {
  const monsters = Math.round(size * 0.55);
  const spells = Math.round(size * 0.25);
  return { monsters, spells, traps: size - monsters - spells };
}

// Starting a Gauntlet (YGO-43): a name, a format (an official ban list, whose date becomes the
// cutoff, or a cutoff of your own) and the settings Theo chose: deck size, balanced proportions
// or entirely random, and whether picks are public as they're made.
export default function NewGauntletPage() {
  const { session } = useSession();
  const navigate = useNavigate();
  const summary = useApi<ExploreSummary>("/explore/summary");
  const lists = summary.data?.banLists ?? [];

  const [name, setName] = useState("");
  const [banListId, setBanListId] = useState<string>("");
  const [cutoff, setCutoff] = useState("");
  const [deckSize, setDeckSize] = useState(40);
  const [balanced, setBalanced] = useState(true);
  const [props, setProps] = useState(defaultProportions(40));
  const [picksPublic, setPicksPublic] = useState(false);
  const [packages, setPackages] = useState(true);
  const [bundles, setBundles] = useState(true);
  const [bundleOdds, setBundleOdds] = useState(8);
  const [synergy, setSynergy] = useState(false);   // experimental; packages will replace most of it
  const [weight, setWeight] = useState(3);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  if (!session) return <Loading />;
  if (!session.user) return <EmptyState title="New Gauntlet"><p>Sign in to start a Gauntlet.</p></EmptyState>;

  // Choosing a list sets the cutoff to its date, the usual way to play a format; the cutoff can still be changed.
  const chooseList = (id: string) => {
    setBanListId(id);
    const list = lists.find((b) => String(b.id) === id);
    if (list) setCutoff(list.effectiveDate);
  };
  const chooseSize = (n: number) => {
    setDeckSize(n);
    if (n >= 20 && n <= 60) setProps(defaultProportions(n));
  };
  const total = props.monsters + props.spells + props.traps;
  const sizeOk = deckSize >= 20 && deckSize <= 60;
  const propsOk = !balanced || total === deckSize;
  const weightOk = !synergy || (weight >= 1 && weight <= 10);
  const oddsOk = !bundles || (bundleOdds >= 2 && bundleOdds <= 20);
  const ready = name.trim() !== "" && cutoff !== "" && sizeOk && propsOk && weightOk && oddsOk;

  const create = async () => {
    setBusy(true);
    setError(null);
    const body: CreateGauntletRequest = {
      name: name.trim(), tcgCutoff: cutoff, banListId: banListId ? Number(banListId) : null,
      settings: { deckSize, balanced, picksPublic, packages, bundles, ...(bundles && { bundleOdds }), synergy, ...(synergy && { synergyWeight: weight }), ...(balanced && { proportions: props }) },
    };
    try {
      const { id } = await apiPost<{ id: string }>("/gauntlets", body);
      navigate(`/gauntlets/${id}`);
    } catch (e) {
      setError((e as Error).message);
      setBusy(false);
    }
  };

  return (
    <section className="new-gauntlet">
      <h1>New Gauntlet</h1>
      <div className="panel form-stack">
        <label><span className="label-text">Name</span>
          <input value={name} onChange={(e) => setName(e.target.value)} maxLength={80} placeholder="e.g. Friday Goat Gauntlet" autoFocus />
        </label>

        <fieldset>
          <legend>Format <InfoTip>Only Main Deck cards released by the cutoff are offered (no Extra Deck yet). Forbidden cards are never offered, and Limited ones at most once.</InfoTip></legend>
          <div className="format-controls">
            <label><span className="label-text">Ban list</span>
              <select value={banListId} onChange={(e) => chooseList(e.target.value)}>
                <option value="">None (up to 3 of anything)</option>
                {lists.map((b) => <option key={b.id} value={b.id}>{b.name}</option>)}
              </select>
            </label>
            <label><span className="label-text">TCG cutoff <InfoTip>Only cards released in the TCG on or before this date are offered. Choosing a list sets it to the list's date.</InfoTip></span>
              <input type="date" value={cutoff} onChange={(e) => setCutoff(e.target.value)} />
            </label>
          </div>
        </fieldset>

        <fieldset>
          <legend>Deck</legend>
          <label className="inline-number"><span className="label-text">Picks (deck size)</span>
            <input type="number" min={20} max={60} value={deckSize} onChange={(e) => chooseSize(Number(e.target.value))} />
          </label>
          {!sizeOk && <p className="bad small">20 to 60 cards.</p>}
          <label className="check">
            <input type="checkbox" checked={balanced} onChange={(e) => setBalanced(e.target.checked)} />
            <span>Balanced deck proportions <InfoTip>Each offer is 3 cards of one kind (monster, spell or trap), so the deck ends up with these numbers. Unticked: every offer is 3 random Main Deck cards.</InfoTip></span>
          </label>
          {balanced && (
            <div className="proportions">
              {(["monsters", "spells", "traps"] as const).map((k) => (
                <label key={k} className="inline-number"><span className="label-text">{k[0].toUpperCase() + k.slice(1)}</span>
                  <input type="number" min={0} max={deckSize} value={props[k]} onChange={(e) => setProps({ ...props, [k]: Number(e.target.value) })} />
                </label>
              ))}
              <span className={propsOk ? "muted small" : "bad small"}>= {total} of {deckSize}</span>
            </div>
          )}
        </fieldset>

        <fieldset>
          <legend>Picks <InfoTip>The drafting ends when everyone has finished, or when you end it. Then everyone's decks can be seen.</InfoTip></legend>
          <label className="check">
            <input type="radio" name="visibility" checked={!picksPublic} onChange={() => setPicksPublic(false)} />
            <span>Private until the drafting ends <InfoTip>Everyone sees how far along each player is, but not their cards.</InfoTip></span>
          </label>
          <label className="check">
            <input type="radio" name="visibility" checked={picksPublic} onChange={() => setPicksPublic(true)} />
            <span>Public as they're made</span>
          </label>
        </fieldset>

        <fieldset>
          <legend>Opening</legend>
          <label className="check">
            <input type="checkbox" checked={packages} onChange={(e) => setPackages(e.target.checked)} />
            <span>Start with a package <InfoTip>
              The first pick is a choice of three packages of 5 cards, each a small plan to build around (a ritual, Exodia,
              an archetype…). Cards that only work together then only come in packages. Unticked: every pick is a card offer.
            </InfoTip></span>
          </label>
          <label className="check">
            <input type="checkbox" checked={bundles} onChange={(e) => setBundles(e.target.checked)} />
            <span>Bundles mid-draft <InfoTip>
              Now and then an offer holds a bundle in one of its places: cards that only work together (a ritual and its spell,
              three Giant Germs, an LV chain). Taking it adds all of them, one pick each, and a bundle only turns up while there
              are enough picks left for it. Ritual cards and the like then come in bundles instead of on their own.
            </InfoTip></span>
          </label>
          {bundles && (
            <label className="inline-number synergy-weight"><span className="label-text">About 1 in
              <InfoTip>How often an offer holds a bundle, when one fits: 8 means about one offer in eight.</InfoTip></span>
              <input type="number" min={2} max={20} value={bundleOdds} onChange={(e) => setBundleOdds(Number(e.target.value))} />
              <span className="muted small">offers</span>
            </label>
          )}
          {!oddsOk && <p className="bad small">2 to 20.</p>}
        </fieldset>

        <fieldset>
          <legend>Card synergy <span className="pill">Experimental</span> <InfoTip>
            Cards that go together come up more often. Take a card that names another (a Ritual Spell and its monster, Exodia's
            pieces) or itself (Thunder Dragon), and that card is guaranteed a place in a later offer of its kind. Cards tied to what
            you've drafted by archetype, Type or Attribute (Gravekeeper's, Insect support, WATER) are more likely. Offered cards
            show why they fit either way.
          </InfoTip></legend>
          <label className="check">
            <input type="checkbox" checked={synergy} onChange={(e) => setSynergy(e.target.checked)} />
            <span>Bring back partners and favour related cards</span>
          </label>
          {synergy && (
            <label className="inline-number synergy-weight"><span className="label-text">Related-card weight
              <InfoTip>3 makes a related card three times as likely to be offered; 1 turns the extra chance off (partners still come back). At most one card per offer comes from synergy, so offers stay varied.</InfoTip></span>
              <input type="number" min={1} max={10} value={weight} onChange={(e) => setWeight(Number(e.target.value))} />
            </label>
          )}
          {!weightOk && <p className="bad small">1 to 10.</p>}
        </fieldset>

        {error && <p className="bad">{error}</p>}
        <div className="form-actions">
          <button className="primary" disabled={!ready || busy} onClick={() => void create()}>Create and start drafting</button>
        </div>
      </div>
    </section>
  );
}

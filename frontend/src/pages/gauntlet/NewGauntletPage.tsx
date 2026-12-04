import { useEffect, useRef, useState } from "react";
import { useNavigate } from "react-router-dom";
import { apiDelete, apiPost, apiPut, type CreateGauntletRequest, type ExploreSummary, type GauntletPreset, type GauntletSettings,
  type StarterOdds } from "../../api/client";
import { useSession } from "../../auth/session";
import { EmptyState, Loading, useConfirm, useToast } from "../../components/Feedback";
import InfoTip from "../../components/InfoTip";
import { useApi } from "../../hooks/useApi";
import { DEFAULT_LIST_DATE, newGauntletName, PURE_RANDOM_PRESET, STANDARD_PRESET } from "./presets";
import { rulesSentence } from "./settingsSummary";

/** About 55% monsters, 25% spells, the rest traps (the backend's GauntletSettings.Proportions.defaultFor). */
function defaultProportions(size: number) {
  const monsters = Math.round(size * 0.55);
  const spells = Math.round(size * 0.25);
  return { monsters, spells, traps: size - monsters - spells };
}

/** A top-offer weight against the Elite one, as players read it: "1×", "½×", "⅓×", or a decimal. */
function relative(w: number, base: number) {
  if (base <= 0) return `${w}`;
  const r = w / base;
  const named: Record<string, string> = { "1": "1", "0.5": "½", "0.333": "⅓", "0.25": "¼", "0.667": "⅔", "0.75": "¾", "0": "0" };
  const key = String(Math.round(r * 1000) / 1000);
  return `${named[key] ?? (Math.round(r * 100) / 100)}×`;
}


// Power-tier offers (YGO-49): presets for how often each tier group fills an offer. The "top" group (tiers 4-6)
// is `premium` in the settings JSON; it's shown as Top so it isn't confused with tier 5, Premium (YGO-53). "Whole pool" sends no
// mix, so offers come from every card at once, as before tiers existed.
const TIER_GROUPS = [
  { key: "filler", label: "Filler", tiers: "tier 1", tier: 1 },
  { key: "playable", label: "Playable", tiers: "tier 2", tier: 2 },
  { key: "strong", label: "Strong", tiers: "tier 3", tier: 3 },
  { key: "premium", label: "Top", tiers: "tiers 4–6", tier: 5 },
] as const;
type Odds = { filler: number; playable: number; strong: number; premium: number; weight4: number; weight5: number; weight6: number };
// Inside a top offer (YGO-56): tiers 4-6 are one pool and each card's weight sets how likely it is, so a tier's size doesn't
// change how often one of its cards comes. 6 / 3 / 2 reads as 1, ½ and ⅓ (Theo, 2026-12-01).
const TOP_TIERS = [
  { key: "weight4", label: "Elite", tier: 4 },
  { key: "weight5", label: "Premium", tier: 5 },
  { key: "weight6", label: "Broken", tier: 6 },
] as const;
const TOP_WEIGHTS = { weight4: 6, weight5: 3, weight6: 2 };
const TIER_PRESETS: Record<string, { label: string; odds: Odds | null }> = {
  balanced: { label: "Balanced", odds: { filler: 5, playable: 45, strong: 40, premium: 10, ...TOP_WEIGHTS } },
  high: { label: "High power", odds: { filler: 5, playable: 30, strong: 45, premium: 20, ...TOP_WEIGHTS } },
  pool: { label: "Whole pool (no tiers)", odds: null },
  custom: { label: "Custom", odds: null },
};

// Fair starters (YGO-72): the odds of the tier the whole Gauntlet starts at. Standard is the backend's StarterOdds.STANDARD;
// a Gauntlet that sends none gets it too, so only Custom sends odds.
const STARTER_GROUPS = [
  { key: "tier1", label: "Tier 1", tier: 1 },
  { key: "tier2", label: "Tier 2", tier: 2 },
  { key: "tier3", label: "Tier 3", tier: 3 },
  { key: "tier4", label: "Tier 4", tier: 4 },
  { key: "top", label: "Tiers 5–6", tier: 5 },
] as const;
const STANDARD_STARTER_ODDS: StarterOdds = { tier1: 5, tier2: 25, tier3: 40, tier4: 20, top: 10 };

// A Yu-Gi-Oh! deck is 40 to 60 cards (Theo, 2026-12-03); the backend still takes 20 for tests and older Gauntlets.
const MIN_DECK = 40;
const MAX_DECK = 60;


// Starting a Gauntlet (YGO-43): a name, a card pool (a cutoff date; the official lists' dates are
// presets, but there's no ban list since YGO-53) and the settings Theo chose: deck size, balanced
// proportions or entirely random, and whether picks are public as they're made.
export default function NewGauntletPage() {
  const { session } = useSession();
  const navigate = useNavigate();
  const summary = useApi<ExploreSummary>("/explore/summary");
  const lists = summary.data?.banLists ?? [];

  const [name, setName] = useState("");
  const [format, setFormat] = useState<string>("");   // the format dropdown: a list id, or "" for any date
  const [cutoff, setCutoff] = useState("");
  const [deckSize, setDeckSize] = useState(40);
  const [balanced, setBalanced] = useState(true);
  const [props, setProps] = useState(defaultProportions(40));
  const [picksPublic, setPicksPublic] = useState(false);
  const [packages, setPackages] = useState(true);
  const [fairStarters, setFairStarters] = useState(true);   // on by default (YGO-72, Theo)
  const [tierMin, setTierMin] = useState<number | null>(null);
  const [tierMax, setTierMax] = useState<number | null>(null);
  const [customStarters, setCustomStarters] = useState(false);
  const [starterOdds, setStarterOdds] = useState<StarterOdds>(STANDARD_STARTER_ODDS);
  const [bundles, setBundles] = useState(true);
  const [bundleOdds, setBundleOdds] = useState(8);
  const [synergy, setSynergy] = useState(true);   // on by default since YGO-59 (archetype, named-card and Type links)
  const [weight, setWeight] = useState(3);
  const [tierPreset, setTierPreset] = useState("balanced");
  const [customOdds, setCustomOdds] = useState<Odds>(TIER_PRESETS.balanced.odds!);
  const [premiumEvery, setPremiumEvery] = useState(10);
  const [premiumTimes, setPremiumTimes] = useState(3);   // YGO-58: picks 10, 20 and 30 of 40, not 40
  const [unlocksOn, setUnlocksOn] = useState(true);   // YGO-73: Pure random turns them off
  const [bestOf, setBestOf] = useState(3);   // YGO-76: games per match
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  // Presets (YGO-73): the built-in ones, then the player's own. Choosing one fills every setting below; changing any
  // of them afterwards shows "Changed from …" with ways to save, measured against a snapshot taken after choosing.
  const presetsApi = useApi<GauntletPreset[]>(session?.user ? "/gauntlet-presets" : null, session?.user?.identity);
  const presets = presetsApi.data ?? [];
  const [selected, setSelected] = useState<string | null>(null);
  const [baseline, setBaseline] = useState<string | null>(null);
  const [rebase, setRebase] = useState(0);
  const [saving, setSaving] = useState<{ mode: "new" | "rename"; id?: string; name: string } | null>(null);
  const [nameTouched, setNameTouched] = useState(false);
  const [customizeOpen, setCustomizeOpen] = useState(false);
  const toast = useToast();
  const confirm = useConfirm();

  // Start on the MVP's card pool once the lists arrive, unless a date has been chosen already.
  const defaulted = useRef(false);
  useEffect(() => {
    if (defaulted.current || lists.length === 0) return;
    defaulted.current = true;
    const list = lists.find((b) => b.effectiveDate === DEFAULT_LIST_DATE);
    if (list && format === "" && cutoff === "") {
      setFormat(String(list.id));
      setCutoff(list.effectiveDate);
    }
  }, [lists, format, cutoff]);

  // A format only sets the cutoff to its list's date (its ban list isn't used); the date can still be changed.
  const chooseFormat = (id: string) => {
    setFormat(id);
    const list = lists.find((b) => String(b.id) === id);
    if (list) setCutoff(list.effectiveDate);
  };
  const chooseSize = (n: number) => {
    setDeckSize(n);
    if (n >= MIN_DECK && n <= MAX_DECK) setProps(defaultProportions(n));
  };
  const total = props.monsters + props.spells + props.traps;
  const sizeOk = deckSize >= MIN_DECK && deckSize <= MAX_DECK;
  const propsOk = !balanced || total === deckSize;
  const weightOk = !synergy || (weight >= 1 && weight <= 10);
  const oddsOk = !bundles || (bundleOdds >= 2 && bundleOdds <= 20);
  const tiered = tierPreset !== "pool";
  const odds = tierPreset === "custom" ? customOdds : TIER_PRESETS[tierPreset].odds;
  const oddsTotal = odds ? odds.filler + odds.playable + odds.strong + odds.premium : 100;
  const topWeights = odds ? [odds.weight4, odds.weight5, odds.weight6] : [];
  const weightsOk = topWeights.every((w) => Number.isInteger(w) && w >= 0 && w <= 100) && topWeights.some((w) => w > 0);
  const tierOk = !tiered || (oddsTotal === 100 && (!odds || weightsOk) && premiumEvery >= 0 && premiumEvery <= 60 && premiumEvery !== 1
    && (premiumEvery === 0 || (Number.isInteger(premiumTimes) && premiumTimes >= 1 && premiumTimes <= 60)));
  const rangeOk = tierMin === null || tierMax === null || tierMin <= tierMax;
  const starterTotal = Object.values(starterOdds).reduce((a, b) => a + b, 0);
  const starterOddsOk = !fairStarters || !customStarters
    || (starterTotal === 100 && Object.values(starterOdds).every((v) => Number.isInteger(v) && v >= 0 && v <= 100));
  const settingsOk = cutoff !== "" && sizeOk && propsOk && weightOk && oddsOk && tierOk && (!packages || (rangeOk && starterOddsOk));
  const ready = name.trim() !== "" && settingsOk;

  /** The settings as the form stands, as they're sent to create a Gauntlet or save a preset. */
  const settingsBody = (): Partial<GauntletSettings> => ({
    deckSize, balanced, picksPublic, packages,
    ...(packages && { starterFairness: fairStarters, starterTierMin: tierMin, starterTierMax: tierMax,
      starterOdds: fairStarters && customStarters ? starterOdds : null }),
    bundles, ...(bundles && { bundleOdds }), synergy, ...(synergy && { synergyWeight: weight }), synergyAttributes: false,
    ...(balanced && { proportions: props }),
    tierMix: tiered && odds ? { ...odds, premiumEvery, premiumTimes } : null,
    unlocks: unlocksOn,
    bestOf,
  });
  const selectedPreset = presets.find((p) => p.id === selected) ?? null;
  // A built-in preset leaves the card pool alone, so only a saved one counts it as a change.
  const snapshot = () => JSON.stringify({ s: settingsBody(), c: selectedPreset && !selectedPreset.builtIn ? cutoff : null });
  const changed = selectedPreset !== null && baseline !== null && snapshot() !== baseline;

  /** Fills the form from stored settings (a preset's), the reverse of settingsBody. */
  const applySettings = (s: GauntletSettings) => {
    setDeckSize(s.deckSize);
    setBalanced(s.balanced);
    setProps(s.proportions ?? defaultProportions(s.deckSize));
    setPicksPublic(s.picksPublic);
    setPackages(s.packages);
    setFairStarters(s.packages ? !!s.starterFairness : true);   // ticking packages later starts fair, as on a new form
    setTierMin(s.starterTierMin ?? null);
    setTierMax(s.starterTierMax ?? null);
    setCustomStarters(!!s.starterOdds);
    setStarterOdds(s.starterOdds ?? STANDARD_STARTER_ODDS);
    setBundles(s.bundles);
    setBundleOdds(s.bundleOdds ?? 8);
    setSynergy(s.synergy);
    setWeight(s.synergyWeight ?? 3);
    setUnlocksOn(s.unlocks ?? true);
    setBestOf(s.bestOf ?? 3);
    const mix = s.tierMix;
    if (!mix) {
      setTierPreset("pool");
    } else {
      const o: Odds = { filler: mix.filler, playable: mix.playable, strong: mix.strong, premium: mix.premium,
        weight4: mix.weight4 ?? 6, weight5: mix.weight5 ?? 3, weight6: mix.weight6 ?? 2 };
      const named = (["balanced", "high"] as const).find((k) => JSON.stringify(TIER_PRESETS[k].odds) === JSON.stringify(o));
      setTierPreset(named ?? "custom");
      if (!named) setCustomOdds(o);
      setPremiumEvery(mix.premiumEvery);
      setPremiumTimes(mix.premiumTimes ?? 3);
    }
  };

  const choose = (p: GauntletPreset) => {
    applySettings(p.settings);
    if (p.tcgCutoff) {
      setCutoff(p.tcgCutoff);
      const list = lists.find((b) => b.effectiveDate === p.tcgCutoff);
      setFormat(list ? String(list.id) : "");
    }
    setSelected(p.id);
    setSaving(null);
    setRebase((n) => n + 1);
  };

  // The snapshot is taken once the chosen preset's settings have reached the form, and again once a just-saved preset
  // is in the reloaded list (until then it isn't known to be a saved one, whose card pool counts).
  useEffect(() => {
    if (rebase > 0) setBaseline(snapshot());
  }, [rebase, selectedPreset?.id]);   // eslint-disable-line react-hooks/exhaustive-deps
  // Standard, once the presets arrive.
  useEffect(() => {
    if (selected !== null) return;
    const standard = presets.find((p) => p.id === STANDARD_PRESET);
    if (standard) choose(standard);
  }, [presets]);   // eslint-disable-line react-hooks/exhaustive-deps
  // A name to start from: "Theo - 4821". Typing replaces it.
  useEffect(() => {
    if (!nameTouched && session?.user && name === "") setName(newGauntletName(session.user.displayName));
  }, [session?.user]);   // eslint-disable-line react-hooks/exhaustive-deps

  const savePreset = async () => {
    if (!saving) return;
    const presetName = saving.name.trim();
    try {
      let saved: GauntletPreset;
      if (saving.mode === "rename") {
        const target = presets.find((p) => p.id === saving.id)!;
        saved = await apiPut<GauntletPreset>(`/gauntlet-presets/${saving.id}`,
          { name: presetName, tcgCutoff: target.tcgCutoff, settings: target.settings });
      } else {
        saved = await apiPost<GauntletPreset>("/gauntlet-presets", { name: presetName, tcgCutoff: cutoff, settings: settingsBody() });
        setSelected(saved.id);
        setRebase((n) => n + 1);
      }
      toast(saving.mode === "rename" ? `Renamed to ${saved.name}` : `Saved ${saved.name}`, "good");
      setSaving(null);
      presetsApi.reload();
    } catch (e) {
      toast((e as Error).message, "bad");
    }
  };
  const updateSelected = async () => {
    if (!selectedPreset || selectedPreset.builtIn) return;
    try {
      await apiPut<GauntletPreset>(`/gauntlet-presets/${selectedPreset.id}`,
        { name: selectedPreset.name, tcgCutoff: cutoff, settings: settingsBody() });
      toast(`Saved changes to ${selectedPreset.name}`, "good");
      setRebase((n) => n + 1);
      presetsApi.reload();
    } catch (e) {
      toast((e as Error).message, "bad");
    }
  };
  const removePreset = async (p: GauntletPreset) => {
    if (!(await confirm({ title: `Delete ${p.name}?`, message: "Only the preset goes; Gauntlets made with it stay as they are.",
      confirmLabel: "Delete preset", danger: true }))) return;
    try {
      await apiDelete(`/gauntlet-presets/${p.id}`);
      toast(`Deleted ${p.name}`, "good");
      if (selected === p.id) {
        const standard = presets.find((x) => x.id === STANDARD_PRESET);
        if (standard) choose(standard);
      }
      presetsApi.reload();
    } catch (e) {
      toast((e as Error).message, "bad");
    }
  };
  const cutoffLabel = (date: string | null) => {
    if (!date) return "";
    const list = lists.find((b) => b.effectiveDate === date);
    return list ? list.name.replace(/^TCG /, "") : date;
  };

  if (!session) return <Loading />;
  if (!session.user) return <EmptyState title="New Gauntlet"><p>Sign in to start a Gauntlet.</p></EmptyState>;

  const create = async () => {
    setBusy(true);
    setError(null);
    const body: CreateGauntletRequest = { name: name.trim(), tcgCutoff: cutoff, settings: settingsBody() };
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
        <fieldset className="preset-picker">
          <legend>Preset <InfoTip>
            A preset fills in every setting under Customize. Change any of them and you can save the result as your own preset,
            with the card pool; your presets are only shown to you.
          </InfoTip></legend>
          {presetsApi.error && <p className="bad small">Couldn't load the presets ({presetsApi.error})</p>}
          {presetsApi.loading && <p className="muted small">Loading presets…</p>}
          <div className="preset-grid" role="radiogroup" aria-label="Preset">
            {presets.map((p) => (
              <div key={p.id} className={`preset-card${selected === p.id ? " on" : ""}`}>
                <button type="button" className="preset-choose" role="radio" aria-checked={selected === p.id} onClick={() => choose(p)}>
                  <span className="preset-name">{p.name}{!p.builtIn && <span className="pill">Yours</span>}</span>
                  <span className="muted small">{p.summary ?? `${cutoffLabel(p.tcgCutoff)}: ${rulesSentence(p.settings)}`}</span>
                </button>
                {!p.builtIn && (
                  <span className="preset-actions">
                    <button type="button" className="link small" onClick={() => setSaving({ mode: "rename", id: p.id, name: p.name })}>Rename</button>
                    <button type="button" className="link small" onClick={() => void removePreset(p)}>Delete</button>
                  </span>
                )}
              </div>
            ))}
          </div>
          {selected === PURE_RANDOM_PRESET && (
            <label className="check">
              <input type="checkbox" checked={!balanced}
                     onChange={(e) => { setBalanced(!e.target.checked); setRebase((n) => n + 1); }} />
              <span>Mix monsters, spells and traps in one offer</span>
            </label>
          )}
          {saving ? (
            <div className="preset-save">
              <input value={saving.name} maxLength={40} placeholder="Preset name" aria-label="Preset name" autoFocus
                     onChange={(e) => setSaving({ ...saving, name: e.target.value })}
                     onKeyDown={(e) => { if (e.key === "Enter" && saving.name.trim()) void savePreset(); if (e.key === "Escape") setSaving(null); }} />
              <button type="button" className="primary sm" disabled={!saving.name.trim()} onClick={() => void savePreset()}>
                {saving.mode === "rename" ? "Rename" : "Save preset"}</button>
              <button type="button" className="ghost sm" onClick={() => setSaving(null)}>Cancel</button>
              {saving.mode === "new" && <span className="muted small">Saves the settings and the card pool.</span>}
            </div>
          ) : selectedPreset && (
            <div className="preset-status small">
              {changed && <span>Changed from <strong>{selectedPreset.name}</strong>.</span>}
              {changed && !selectedPreset.builtIn && (
                <button type="button" className="sm" disabled={!settingsOk} onClick={() => void updateSelected()}>Save changes to {selectedPreset.name}</button>
              )}
              <button type="button" className={changed ? "sm" : "link small"} disabled={!settingsOk}
                      onClick={() => setSaving({ mode: "new", name: "" })}>Save as my preset</button>
              {changed && <button type="button" className="ghost sm" onClick={() => choose(selectedPreset)}>Undo changes</button>}
            </div>
          )}
        </fieldset>

        <label><span className="label-text">Name</span>
          <input value={name} onChange={(e) => { setName(e.target.value); setNameTouched(true); }} maxLength={80}
                 placeholder="e.g. Friday Goat Gauntlet" />
        </label>

        <fieldset>
          <legend>Card pool <InfoTip>
            Cards released in the TCG by this date can come up; the dates are the official ban lists', but only the date is
            used. There's no ban list: you can draft up to 3 of any card, and a card's power shows in its tier instead.
          </InfoTip></legend>
          <div className="format-controls">
            <label><span className="label-text">Cards released up to</span>
              <select value={format} onChange={(e) => chooseFormat(e.target.value)}>
                {lists.map((b) => <option key={b.id} value={b.id}>{b.name.replace(/^TCG /, "")}</option>)}
                <option value="">Another date…</option>
              </select>
            </label>
            {format === "" && (
              <label><span className="label-text">Date</span>
                <input type="date" value={cutoff} onChange={(e) => setCutoff(e.target.value)} />
              </label>
            )}
          </div>
        </fieldset>

        <details className="customize" open={customizeOpen} onToggle={(e) => setCustomizeOpen(e.currentTarget.open)}>
          <summary>Customize <span className="muted small">deck, opening, card power, bundles and synergy, picks</span></summary>
          <div className="form-stack">
            <fieldset>
              <legend>Deck <InfoTip>
                Picks is the deck's size: 40 to 60, as for any Yu-Gi-Oh! deck. One kind per offer: each offer is three monsters,
                three spells or three traps, so the deck ends with exactly these counts. Any kind: each offer is three random
                Main Deck cards, and the counts are left to chance.
              </InfoTip></legend>
              <label className="inline-number"><span className="label-text">Picks</span>
                <input type="number" min={MIN_DECK} max={MAX_DECK} value={deckSize} onChange={(e) => chooseSize(Number(e.target.value))} />
              </label>
              {!sizeOk && <p className="bad small">{MIN_DECK} to {MAX_DECK} cards.</p>}
              <label className="check">
                <input type="radio" name="kinds" checked={balanced} onChange={() => setBalanced(true)} />
                <span>One kind per offer</span>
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
              <label className="check">
                <input type="radio" name="kinds" checked={!balanced} onChange={() => setBalanced(false)} />
                <span>Any kind in any offer</span>
              </label>
            </fieldset>

            <fieldset>
              <legend>Opening <InfoTip>
                A package is 5 cards with a plan to build around (a ritual, Exodia, an archetype…), and the first pick is a choice
                of three. Same strength for everyone: the Gauntlet picks one package tier for all its players, and each gets at
                least one package at it and the rest within a tier of it; players still get different packages. Package tiers:
                only packages rated in this range come up, and if too few fit the card pool you're told when you create it.
              </InfoTip></legend>
              <label className="check">
                <input type="checkbox" checked={packages} onChange={(e) => setPackages(e.target.checked)} />
                <span>Start with a choice of three packages</span>
              </label>
              {packages && <>
                <label className="check nested">
                  <input type="checkbox" checked={fairStarters} onChange={(e) => setFairStarters(e.target.checked)} />
                  <span>Same starting strength for everyone</span>
                </label>
                {fairStarters && <>
                  <div className="inline-number nested">
                    <span className="label-text">Starting tier</span>
                    <span className="range-row">
                      <select className="wide" value={customStarters ? "custom" : "standard"}
                              onChange={(e) => setCustomStarters(e.target.value === "custom")} aria-label="Starting tier odds">
                        <option value="standard">Standard odds</option>
                        <option value="custom">Custom odds</option>
                      </select>
                      {!customStarters && <span className="muted small">usually tier 3, sometimes 2 or 4, rarely 1 or 5–6</span>}
                    </span>
                  </div>
                  {customStarters && <>
                    <div className="tier-odds starter-odds">
                      {STARTER_GROUPS.map((g) => (
                        <label key={g.key}>
                          <span className="label-text"><span className={`tier-dot tier-${g.tier}`} /> {g.label}</span>
                          <span className="tier-odds-input"><input type="number" min={0} max={100} value={starterOdds[g.key]}
                                 onChange={(e) => setStarterOdds({ ...starterOdds, [g.key]: Number(e.target.value) })} />%</span>
                        </label>
                      ))}
                    </div>
                    <p className={`tier-odds-total ${starterOddsOk ? "muted small" : "bad small"}`}>= {starterTotal}% of 100%</p>
                  </>}
                </>}
                <div className="inline-number nested">
                  <span className="label-text">Package tiers</span>
                  <span className="range-row">
                    <select value={tierMin ?? ""} onChange={(e) => setTierMin(e.target.value === "" ? null : Number(e.target.value))} aria-label="Lowest package tier">
                      <option value="">Any</option>
                      {[1, 2, 3, 4, 5, 6].map((t) => <option key={t} value={t}>{t}</option>)}
                    </select>
                    <span className="muted small">to</span>
                    <select value={tierMax ?? ""} onChange={(e) => setTierMax(e.target.value === "" ? null : Number(e.target.value))} aria-label="Highest package tier">
                      <option value="">Any</option>
                      {[1, 2, 3, 4, 5, 6].map((t) => <option key={t} value={t}>{t}</option>)}
                    </select>
                  </span>
                </div>
                {!rangeOk && <p className="bad small">The lowest tier can't be above the highest.</p>}
              </>}
            </fieldset>

            <fieldset>
              <legend>Card power <InfoTip>
                Every card has a tier, rated against the other cards of its kind. Each offer's cards come from one tier group, so
                they're about as strong as each other and the pick is about what fits your deck; the odds say how often each group
                comes up, and a group that runs out is filled from the one below. A top offer draws from tiers 4–6 together, each
                card weighted by its tier (Custom lets you set the weights). Guaranteed top offers come on top of the odds: every 10
                picks, up to 3 times, means picks 10, 20 and 30. Unlock rules: some picks unlock held-back cards (a ritual bundle
                unlocks Advanced Ritual Art), raise a card's tier, or make sure a card comes up (Rainbow Dragon after seven
                different Crystal Beasts); unticked, none of that, and held-back cards never come up.
              </InfoTip></legend>
              <label className="inline-number"><span className="label-text">Offers</span>
                <select value={tierPreset} onChange={(e) => setTierPreset(e.target.value)}>
                  {Object.entries(TIER_PRESETS).map(([k, p]) => <option key={k} value={k}>{p.label}</option>)}
                </select>
              </label>
              {tierPreset === "pool" && <p className="muted small">Each offer is three random cards from the whole pool, whatever their tier.</p>}
              {tiered && odds && (
                <div className="tier-odds">
                  {TIER_GROUPS.map((g) => (
                    <label key={g.key}>
                      <span className="label-text"><span className={`tier-dot tier-${g.tier}`} /> {g.label}</span>
                      <span className="muted small">{g.tiers}</span>
                      {tierPreset === "custom"
                        ? <span className="tier-odds-input"><input type="number" min={0} max={100} value={customOdds[g.key]}
                                 onChange={(e) => setCustomOdds({ ...customOdds, [g.key]: Number(e.target.value) })} />%</span>
                        : <span className="tier-odds-value">{odds[g.key]}%</span>}
                    </label>
                  ))}
                </div>
              )}
              {tierPreset === "custom" && <p className={`tier-odds-total ${oddsTotal === 100 ? "muted small" : "bad small"}`}>= {oddsTotal}% of 100%</p>}
              {tierPreset === "custom" && odds && (
                <>
                  <p className="label-text premium-split-head">In a top offer, each card's weight</p>
                  <div className="tier-odds">
                    {TOP_TIERS.map((t) => (
                      <label key={t.key}>
                        <span className="label-text"><span className={`tier-dot tier-${t.tier}`} /> {t.label}</span>
                        <span className="muted small">tier {t.tier}</span>
                        <span className="tier-odds-input"><input type="number" min={0} max={100} value={customOdds[t.key]}
                               onChange={(e) => setCustomOdds({ ...customOdds, [t.key]: Number(e.target.value) })} /></span>
                      </label>
                    ))}
                  </div>
                  <p className={`tier-odds-total ${weightsOk ? "muted small" : "bad small"}`}>
                    {weightsOk ? `Relative to each other: ${topWeights.map((w) => relative(w, odds.weight4)).join(" / ")}` : "Whole numbers from 0 to 100, at least one above 0."}</p>
                </>
              )}
              {tiered && (
                <div className="inline-number synergy-weight"><span className="label-text">Guaranteed top offer</span>
                  <span className="top-every-row">
                    <span className="muted small">every</span>
                    <input type="number" min={0} max={60} value={premiumEvery} onChange={(e) => setPremiumEvery(Number(e.target.value))}
                           aria-label="Guaranteed top offer every so many picks" />
                    <span className="muted small">picks, up to</span>
                    <input type="number" min={1} max={60} value={premiumTimes} disabled={premiumEvery === 0}
                           onChange={(e) => setPremiumTimes(Number(e.target.value))} aria-label="Guaranteed top offers a draft" />
                    <span className="muted small">times (0 picks: never)</span>
                  </span>
                </div>
              )}
              {tiered && !tierOk && oddsTotal === 100 && <p className="bad small">Every 0 (never) or 2 to 60 picks, up to 1 to 60 times.</p>}
              <label className="check">
                <input type="checkbox" checked={unlocksOn} onChange={(e) => setUnlocksOn(e.target.checked)} />
                <span>Unlock rules</span>
              </label>
            </fieldset>

            <fieldset>
              <legend>Bundles and synergy <InfoTip>
                Bundles: now and then an offer holds cards that only work together (a ritual and its spell, three Giant Germs, an LV
                chain) in one of its places; taking it adds all of them, one pick each. Synergy: take a card that names another, or
                itself (Thunder Dragon), and that card is sure to come up in a later offer of its kind, and cards tied to your deck
                by archetype or Type are more likely, ×3 meaning three times as likely (1 turns that off; partners still come back).
                Offered cards show why they fit.
              </InfoTip></legend>
              <label className="check">
                <input type="checkbox" checked={bundles} onChange={(e) => setBundles(e.target.checked)} />
                <span>Bundles mid-draft</span>
              </label>
              {bundles && (
                <label className="inline-row nested"><span>About 1 offer in</span>
                  <input type="number" min={2} max={20} value={bundleOdds} onChange={(e) => setBundleOdds(Number(e.target.value))} />
                  <span className="muted small">holds a bundle</span>
                </label>
              )}
              {!oddsOk && <p className="bad small">2 to 20.</p>}
              <label className="check">
                <input type="checkbox" checked={synergy} onChange={(e) => setSynergy(e.target.checked)} />
                <span>Bring back partners and favour related cards</span>
              </label>
              {synergy && (
                <label className="inline-row nested"><span>Related cards</span>
                  <input type="number" min={1} max={10} value={weight} onChange={(e) => setWeight(Number(e.target.value))} />
                  <span className="muted small">times as likely</span>
                </label>
              )}
              {!weightOk && <p className="bad small">1 to 10.</p>}
            </fieldset>

            <fieldset>
              <legend>Picks <InfoTip>
                The drafting ends when everyone has finished, or when you end it; then everyone's decks can be seen. Private:
                players see how far along each other is, but not their cards.
              </InfoTip></legend>
              <label className="check">
                <input type="radio" name="visibility" checked={!picksPublic} onChange={() => setPicksPublic(false)} />
                <span>Private until the drafting ends</span>
              </label>
              <label className="check">
                <input type="radio" name="visibility" checked={picksPublic} onChange={() => setPicksPublic(true)} />
                <span>Public as they're made</span>
              </label>
            </fieldset>

            <fieldset>
              <legend>Matches <InfoTip>
                Once their decks are done, players record the matches they play on the Gauntlet's page: one reports, the other
                confirms. A match is this many games; the first to win most of them wins it.
              </InfoTip></legend>
              <label className="inline-row"><span>Best of</span>
                <select value={bestOf} onChange={(e) => setBestOf(Number(e.target.value))}>
                  {[1, 3, 5].map((n) => <option key={n} value={n}>{n}</option>)}
                </select>
                <span className="muted small">games a match</span>
              </label>
            </fieldset>
          </div>
        </details>
        {!settingsOk && !customizeOpen && cutoff !== "" && <p className="bad small">Some settings under Customize need fixing.</p>}

        {error && <p className="bad">{error}</p>}
        <div className="form-actions">
          <button className="primary" disabled={!ready || busy} onClick={() => void create()}>Create and start drafting</button>
        </div>
      </div>
    </section>
  );
}

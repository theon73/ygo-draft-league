// The Admin page (YGO-228): site admins' tools in one place, behind the Admin link in the top bar. Each tool also stays
// where it was; this page shows the same components (AdminTools) or links to the pages that hold them.
import { useState } from "react";
import { Link } from "react-router-dom";
import { setDeckLibrary, type DuelExportKind, type DuelExportPreview, type ExploreSummary } from "../../api/client";
import { downloadFile } from "../../api/download";
import { useSession } from "../../auth/session";
import ChipGroup from "../../components/ChipGroup";
import { Loading } from "../../components/Feedback";
import InfoTip from "../../components/InfoTip";
import Select from "../../components/Select";
import { useApi } from "../../hooks/useApi";
import { CatalogAdmin, ImageCache } from "./AdminTools";
import ReportedUploads from "./ReportedUploads";

export default function AdminPage() {
  const { session } = useSession();
  if (!session) return <Loading />;
  if (!session.user?.admin) return <section><h1>Admin</h1><p>Only site admins can see this page.</p></section>;
  return (
    <section className="admin-page">
      <div className="section-head page-head"><h1>Admin</h1></div>
      <p className="muted small">Tools for site admins. Each one also stays on its own page.</p>

      <h2>Duel data</h2>
      <DuelExport />

      <h2>Cards</h2>
      <div className="panel">
        <Catalog />
        <p><ImageCache /></p>
        <p>
          <Link to="/gauntlets/ratings">Card ratings</Link>{" "}
          <span className="muted small">rate cards and bundles, edit bundles and unlock rules, review cards</span>
        </p>
      </div>

      <h2>Reported pictures</h2>
      <div className="panel">
        <ReportedUploads />
      </div>

      <h2>Bots</h2>
      <div className="panel">
        <p>
          <Link to="/decks" onClick={() => setDeckLibrary("bots")}>Bot decks</Link>{" "}
          <span className="muted small">the [Bot Decks] library: its top-level folders are the formats</span>
        </p>
      </div>
    </section>
  );
}

function Catalog() {
  const summary = useApi<ExploreSummary>("/explore/summary");
  return summary.data ? <CatalogAdmin s={summary.data} open /> : <p className="muted">Loading the catalog…</p>;
}

// {@code counted}: how the count reads ("3 against bot decks").
const KINDS: { value: DuelExportKind; label: string; counted: string }[] = [
  { value: "BOT", label: "Bot decks", counted: "against bot decks" },
  { value: "GAUNTLET_BOT", label: "Gauntlet bots", counted: "against Gauntlet bots" },
  { value: "PLAYER", label: "Player Duels", counted: "in Player Duels" },
  { value: "GAUNTLET", label: "Gauntlet challenges", counted: "in Gauntlet challenges" },
  { value: "LEAGUE", label: "League matches", counted: "in league matches" },
];

/** YYYY-MM-DD of a local date, as a date input takes it. */
function day(d: Date): string {
  const p = (n: number) => String(n).padStart(2, "0");
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`;
}

/** The start of a local day (a date input's value), plus {@code plusDays}, as an instant. */
function startOf(value: string, plusDays = 0): string {
  const [y, m, d] = value.split("-").map(Number);
  return new Date(y, m - 1, d + plusDays).toISOString();
}

/**
 * Every duel with a person in it from a time range, to replay elsewhere: the learned search bot trains on them. The
 * count comes first; the download is a zip with one file per duel (its spec, every answer, who sat where).
 */
function DuelExport() {
  const [from, setFrom] = useState(() => day(new Date(Date.now() - 30 * 86_400_000)));
  const [to, setTo] = useState(() => day(new Date()));
  const [kinds, setKinds] = useState<string[]>(["BOT", "GAUNTLET_BOT"]);
  const [player, setPlayer] = useState("");
  const valid = !!from && !!to && from <= to;
  // Nothing chosen means every kind, as ChipGroup says.
  const chosen = kinds.length > 0 ? kinds : KINDS.map((k) => k.value);
  const query = valid
    ? `from=${encodeURIComponent(startOf(from))}&to=${encodeURIComponent(startOf(to, 1))}&kinds=${chosen.join(",")}`
      + (player ? `&player=${encodeURIComponent(player)}` : "")
    : null;
  const preview = useApi<DuelExportPreview>(query ? `/admin/duel-export/preview?${query}` : null);
  const p = preview.data;
  const players = p?.players ?? [];
  const tooMany = !!p && p.total > p.limit;
  return (
    <div className="panel duel-export">
      <p className="muted small">
        Every duel with a person in it, to replay elsewhere: one file per duel with its decks, every answer and who sat
        where. Hand tests and test duels are left out.
      </p>
      <div className="form-grid">
        <label>From<input type="date" value={from} max={to} onChange={(e) => setFrom(e.target.value)} /></label>
        <label>To (included)<input type="date" value={to} min={from} onChange={(e) => setTo(e.target.value)} /></label>
        <label>
          <span className="label-text">Player <InfoTip>Only duels this player sat in. The list holds everyone who played a duel of these kinds in the range.</InfoTip></span>
          <Select value={player} onChange={setPlayer} ariaLabel="Player"
                  options={[{ value: "", label: "Everyone" },
                    ...players.map((x) => ({ value: x.id, label: x.name, hint: `${x.duels.toLocaleString()} ${x.duels === 1 ? "duel" : "duels"}` }))]} />
        </label>
      </div>
      <ChipGroup label="Kinds" options={KINDS.map(({ value, label }) => ({ value, label }))} selected={kinds} onChange={setKinds} />
      {!valid ? <p className="bad">Choose a range that ends on or after the day it starts.</p>
        : preview.error ? <p className="bad">Couldn't count the duels ({preview.error}).</p>
        : !p ? <p className="muted">Counting…</p>
        : (
          <p>
            <strong>{p.total.toLocaleString()} {p.total === 1 ? "duel" : "duels"}</strong>
            {p.total > 0 && (
              <span className="muted">
                {": "}{KINDS.filter((k) => p.byKind[k.value]).map((k) => `${p.byKind[k.value]!.toLocaleString()} ${k.counted}`).join(", ")}
              </span>
            )}
            <span className="muted small"> · days in your time zone</span>
          </p>
        )}
      {tooMany && <p className="bad">A download holds at most {p!.limit.toLocaleString()} duels. Choose a shorter range.</p>}
      <p>
        <button className="primary" disabled={!p || p.total === 0 || tooMany}
                onClick={() => downloadFile(`/api/admin/duel-export/duels.zip?${query}`)}>
          Download the duels
        </button>
      </p>
    </div>
  );
}

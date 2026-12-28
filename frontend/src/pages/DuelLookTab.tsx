import { useState } from "react";
import type { LookKind, LookView, MyLooks, UploadView } from "../api/cosmetics";
import { Loading } from "../components/Feedback";
import { DESIGN_LABELS } from "../components/Look";
import LookPicker, { LookPreview } from "../components/LookPicker";
import { useApi } from "../hooks/useApi";

// Your own profile's Duel look tab (YGO-279): your card sleeve and duel mat, each with its preview and a button to change
// it. One of each for every duel and every deck (Theo, 2026-12-27).

function describe(look: LookView | null, uploads: UploadView[]): string {
  if (!look) return "The standard look";
  if (look.kind === "upload") return uploads.find((u) => u.key === look.key)?.name || "One of your pictures";
  if (look.kind === "card") return "A card's art";
  return `${DESIGN_LABELS[look.design ?? ""] ?? "A"} design`;
}

export default function DuelLookTab() {
  const mine = useApi<MyLooks>("/me/cosmetics");
  const [picking, setPicking] = useState<LookKind | null>(null);
  if (mine.error) return <p className="bad">Couldn&apos;t load your duel look ({mine.error})</p>;
  const m = mine.data;
  if (!m) return <Loading />;
  return (
    <div className="duel-look">
      {(["sleeve", "mat"] as const).map((kind) => {
        const look = kind === "sleeve" ? m.sleeve : m.mat;
        return (
          <section key={kind} className={`panel duel-look-item duel-look-${kind}`}>
            <h2>{kind === "sleeve" ? "Card sleeve" : "Duel mat"}</h2>
            <LookPreview kind={kind} look={look} colour={kind === "sleeve" ? m.sleeveColour : m.matColour} size="lg" />
            <div className="duel-look-info">
              <strong>{describe(look, kind === "sleeve" ? m.sleeves : m.mats)}</strong>
              <p className="muted small">
                {kind === "sleeve" ? "The back of your face-down cards." : "Under your half of the field."} Everyone in your duels sees it, watchers too.
              </p>
              <button type="button" onClick={() => setPicking(kind)}>{kind === "sleeve" ? "Change sleeve" : "Change mat"}</button>
            </div>
          </section>
        );
      })}
      {picking && <LookPicker kind={picking} mine={m} onChanged={mine.reload} onClose={() => setPicking(null)} />}
    </div>
  );
}

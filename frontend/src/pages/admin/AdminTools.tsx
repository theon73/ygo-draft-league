// Site admins' tools that show both on their own page and on the Admin page (YGO-228): one component each, so the two
// places can't drift apart.
import { useState } from "react";
import { apiPost, type ExploreSummary, type ImageCacheStatus, type SyncResult } from "../../api/client";
import { useSession } from "../../auth/session";
import { useApi } from "../../hooks/useApi";

/**
 * Admins only (YGO-90): how warm the card image store is. The backend fills it with every card's images on its own (at
 * start and after catalog syncs), so this is just a way to see it's done. Each load lists the store, hence no polling.
 */
export function ImageCache() {
  const status = useApi<ImageCacheStatus>("/admin/card-images/status");
  const s = status.data;
  if (!s || !s.enabled) return null;
  const n = (x: number) => x.toLocaleString();
  const done = s.small.cached === s.small.wanted && s.full.cached === s.full.wanted;
  return (
    <span className="muted image-cache">
      Card images: {done ? "all cached" : (
        <>thumbnails {n(s.small.cached)}/{n(s.small.wanted)}, full {n(s.full.cached)}/{n(s.full.wanted)}{s.queued > 0 && `, ${n(s.queued)} queued`}</>
      )}{" "}
      <button type="button" className="link" onClick={status.reload}>Refresh</button>
    </span>
  );
}

/** Site admins only: the catalog's size and last sync, and a manual sync. {@code open}: shown unfolded (the Admin page). */
export function CatalogAdmin({ s, open }: { s: ExploreSummary; open?: boolean }) {
  const { session } = useSession();
  const [syncMsg, setSyncMsg] = useState<string | null>(null);
  if (!session?.user?.admin) return null;
  const syncNow = async () => {
    setSyncMsg("Syncing… (a few seconds)");
    try {
      const r = await apiPost<SyncResult>("/admin/catalog/sync");
      setSyncMsg(`Sync ${r.status.toLowerCase()}` + (r.cardsAdded != null ? `: ${r.cardsAdded} added, ${r.cardsUpdated} updated` : "") + (r.error ? ` (${r.error})` : ""));
    } catch (e) {
      setSyncMsg(`Sync failed (${(e as Error).message})`);
    }
  };
  const body = (
    <>
      <p>
        {s.cards.toLocaleString()} cards · {s.sets.toLocaleString()} sets · {s.prints.toLocaleString()} prints
        <br />
        <span className="muted small">
          {s.lastSync
            ? `Last sync: ${s.lastSync.status.toLowerCase()} (${s.lastSync.trigger.toLowerCase()}) ${new Date(s.lastSync.startedAt).toLocaleString()}`
              + (s.lastSync.sourceVersion ? `, YGOPRODeck v${s.lastSync.sourceVersion}` : "") + (s.lastSync.error ? `: ${s.lastSync.error}` : "")
            : "No catalog sync yet. Run ./gradlew syncCatalog in backend/."}
        </span>
      </p>
      <p><button onClick={() => void syncNow()}>Sync catalog now</button> <span className="muted">{syncMsg}</span></p>
      {s.banLists.length === 0 && <p className="muted">No ban lists imported. Run ./gradlew importBanLists in backend/.</p>}
    </>
  );
  if (open) return body;
  return (
    <details className="panel admin-tools">
      <summary>Catalog admin <span className="badge">admin</span></summary>
      {body}
    </details>
  );
}

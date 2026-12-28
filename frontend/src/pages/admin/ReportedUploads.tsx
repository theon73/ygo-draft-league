import { useState } from "react";
import { Link } from "react-router-dom";
import { cosmeticsApi, type ReportedUpload } from "../../api/cosmetics";
import { EmptyState, Loading, useConfirm, useToast } from "../../components/Feedback";
import { LookPreview } from "../../components/LookPicker";
import { useApi } from "../../hooks/useApi";

// Reported uploads (YGO-279, docs/cosmetics.md): players' sleeves and mats someone reported, most reported first.
// Remove deletes the picture (its owner is back on the standard look, everyone's reports on it close); Dismiss keeps it
// and closes them. Whoever reported it still doesn't see it: a report hides it for the reporter on their browser.

export default function ReportedUploads() {
  const reports = useApi<ReportedUpload[]>("/admin/cosmetics/reports");
  const confirm = useConfirm();
  const toast = useToast();
  const [busy, setBusy] = useState<string | null>(null);
  if (reports.error) return <p className="bad">Couldn&apos;t load the reports ({reports.error})</p>;
  const list = reports.data;
  if (!list) return <Loading />;
  if (list.length === 0) return <EmptyState title="No reported pictures">Players&apos; uploaded sleeves and mats show here when someone reports one.</EmptyState>;

  const act = async (r: ReportedUpload, remove: boolean) => {
    const what = r.kind === "SLEEVE" ? "sleeve" : "mat";
    if (remove && !(await confirm({ title: `Remove ${r.owner}'s ${what}?`,
      message: `It's deleted for good${r.inUse ? ", and they're back on the standard look" : ""}.`, confirmLabel: "Remove", danger: true }))) return;
    setBusy(r.key);
    try {
      await (remove ? cosmeticsApi.remove(r.key) : cosmeticsApi.dismiss(r.key));
      toast(remove ? `Removed ${r.owner}'s ${what}.` : `Kept ${r.owner}'s ${what}.`, "good");
      reports.reload();
    } catch (e) {
      toast(e instanceof Error ? e.message : "That didn't work", "bad");
    } finally {
      setBusy(null);
    }
  };

  return (
    <ul className="reported-uploads">
      {list.map((r) => {
        const kind = r.kind === "SLEEVE" ? "sleeve" : "mat";
        return (
          <li key={r.key} className={`reported-upload reported-${kind}`}>
            <a href={r.url} target="_blank" rel="noreferrer" title="Open the picture">
              <LookPreview kind={kind} look={{ kind: "upload", key: r.key, url: r.url }} size="sm" />
            </a>
            <div>
              <strong><Link to={`/players/${r.ownerId}`}>{r.owner}</Link>&apos;s {kind}{r.name ? <>, “{r.name}”</> : null}</strong>
              <p className="muted small">
                {r.reports} {r.reports === 1 ? "report" : "reports"}, first {new Date(r.firstReported).toLocaleString()}
                {r.inUse ? " · in use" : " · not in use"}
              </p>
            </div>
            <span className="reported-actions">
              <button type="button" className="sm ghost" disabled={busy !== null} onClick={() => void act(r, false)}>Keep it</button>
              <button type="button" className="sm" disabled={busy !== null} onClick={() => void act(r, true)}>Remove</button>
            </span>
          </li>
        );
      })}
    </ul>
  );
}

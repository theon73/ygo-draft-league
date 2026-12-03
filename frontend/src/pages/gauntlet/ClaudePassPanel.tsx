import { type ReactNode, useEffect, useRef, useState } from "react";
import type { PassFeedback, Verdict } from "../../api/client";

// Reviewing Claude's passes: unlock rules on the card review page (YGO-61) and bundles on the bundle rating page
// (YGO-64). Each item shows what Claude decided and why, and the reviewer answers agree / disagree / question, with an
// optional note. Verdicts are saved to a gitignored file on the server for Claude to read back, not to the database.

/** Riskiest first: the unlock review walks unsure, then judgment, then sure decisions. */
export const CONFIDENCES = ["unsure", "judgment", "sure"] as const;
export const confidenceRank = (c: string) => {
  const i = CONFIDENCES.indexOf(c as (typeof CONFIDENCES)[number]);
  return i < 0 ? CONFIDENCES.length : i;
};
// "draft" and "yours" are the bundle review's: bundles Claude drafted earlier, and Theo's own.
const CONFIDENCE_BADGE: Record<string, string> = { unsure: "bad", judgment: "status-open", sure: "good", draft: "neutral", yours: "neutral" };

export const ACTION_LABEL: Record<string, string> = {
  lock: "Locked", raise: "Raised", none: "No rule", change: "Rule changed", remove: "Rule removed", undraftable: "Made undraftable",
};
export const VERDICT_LABEL: Record<Verdict, string> = { agree: "Agree", disagree: "Disagree", question: "Question" };

export function PassDecisionPanel({ title = "Claude's call", confidence, badges = [], call, reason, extra, feedback, onVerdict, onNote, agreeTitle }: {
  title?: string;
  confidence: string;
  /** Neutral chips after the confidence: the decision's group, a bundle's source. */
  badges?: string[];
  /** The decision in a line: "Locked · 2+ Alien monsters -> tier 2", "Proposed tier 3". */
  call: ReactNode;
  reason: string;
  extra?: ReactNode;
  feedback: PassFeedback | undefined;
  /** Agree also moves on (and, on the card review page, marks the card done); disagree and question stay, with the note box focused. */
  onVerdict: (verdict: Verdict) => void;
  onNote: (note: string) => void;
  agreeTitle?: string;
}) {
  const saved = feedback?.note ?? "";
  const [note, setNote] = useState(saved);
  useEffect(() => setNote(saved), [saved]);
  const box = useRef<HTMLTextAreaElement>(null);
  const verdict = feedback?.verdict ?? null;

  // Disagree / question put the cursor in the note box (from a button or the D / Q keys).
  const choose = (v: Verdict) => {
    onVerdict(v);
    if (v !== "agree") requestAnimationFrame(() => box.current?.focus());
  };
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.metaKey || e.ctrlKey || e.altKey) return;
      const t = e.target instanceof HTMLElement ? e.target : null;
      if (t?.closest("input, textarea, select, [contenteditable]")) return;
      const v = ({ a: "agree", d: "disagree", q: "question" } as Record<string, Verdict>)[e.key.toLowerCase()];
      if (!v) return;
      e.preventDefault();
      choose(v);
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  });

  const saveNote = () => {
    if (note.trim() !== saved.trim()) onNote(note);
  };

  return (
    <div className="panel pass-decision">
      <div className="pass-decision-head">
        <strong>{title}</strong>
        <span className={`badge ${CONFIDENCE_BADGE[confidence] ?? "neutral"}`}>{confidence || "?"}</span>
        {badges.filter(Boolean).map((b) => <span key={b} className="badge neutral">{b}</span>)}
        {verdict && <span className={`badge verdict-${verdict}`}>You: {VERDICT_LABEL[verdict]}</span>}
      </div>
      <p className="pass-decision-call">{call}</p>
      {reason && <p className="pass-decision-reason">{reason}</p>}
      {extra}
      <div className="rate-nav verdict-buttons">
        {(["agree", "disagree", "question"] as Verdict[]).map((v) => (
          <button key={v} className={`sm verdict-${v}${verdict === v ? " on" : ""}`} aria-pressed={verdict === v} onClick={() => choose(v)}
                  title={v === "agree" ? agreeTitle ?? "Agree and move on" : "Stays here so you can write a note, for Claude to act on"}>
            {VERDICT_LABEL[v]} <kbd>{v[0].toUpperCase()}</kbd>
          </button>
        ))}
      </div>
      <textarea ref={box} className="pass-note" rows={2} value={note} placeholder="Note for Claude (optional): what it should be, or what you want to know"
                onChange={(e) => setNote(e.target.value)} onBlur={saveNote}
                onKeyDown={(e) => {
                  if (e.key === "Enter" && (e.ctrlKey || e.metaKey)) { e.preventDefault(); saveNote(); box.current?.blur(); }
                  if (e.key === "Escape") { setNote(saved); box.current?.blur(); }
                }} />
      <div className="muted small">The note saves when you leave the box (<kbd>Ctrl</kbd>+<kbd>Enter</kbd>; <kbd>Esc</kbd> undoes).</div>
    </div>
  );
}

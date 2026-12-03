import { useEffect, useRef, useState } from "react";
import type { PassDecision, PassFeedback, Verdict } from "../../api/client";

// Walking Claude's unlock-rule pass on the card review page (YGO-61). The decisions come from docs/unlock-review.csv
// (YGO-60); each card shows what Claude decided and why, and the reviewer answers agree / disagree / question, with
// an optional note. Verdicts are saved to a gitignored file on the server for Claude to read back, not to the database.

/** Riskiest first: the queue walks unsure, then judgment, then sure decisions. */
export const CONFIDENCES = ["unsure", "judgment", "sure"] as const;
export const confidenceRank = (c: string) => {
  const i = CONFIDENCES.indexOf(c as (typeof CONFIDENCES)[number]);
  return i < 0 ? CONFIDENCES.length : i;
};
const CONFIDENCE_BADGE: Record<string, string> = { unsure: "bad", judgment: "status-open", sure: "good" };

export const ACTION_LABEL: Record<string, string> = {
  lock: "Locked", raise: "Raised", none: "No rule", change: "Rule changed", remove: "Rule removed", undraftable: "Made undraftable",
};
export const VERDICT_LABEL: Record<Verdict, string> = { agree: "Agree", disagree: "Disagree", question: "Question" };

export function PassDecisionPanel({ decision, feedback, onVerdict, onNote }: {
  decision: PassDecision;
  feedback: PassFeedback | undefined;
  /** Agree also marks the card done and moves on; disagree and question stay, with the note box focused. */
  onVerdict: (verdict: Verdict) => void;
  onNote: (note: string) => void;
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
        <strong>Claude's call</strong>
        <span className={`badge ${CONFIDENCE_BADGE[decision.confidence] ?? "neutral"}`}>{decision.confidence || "?"}</span>
        <span className="badge neutral">{decision.group}</span>
        {verdict && <span className={`badge verdict-${verdict}`}>You: {VERDICT_LABEL[verdict]}</span>}
      </div>
      <p className="pass-decision-call">
        <strong>{ACTION_LABEL[decision.action] ?? decision.action}</strong>
        {decision.rule && <> · <code>{decision.rule}</code></>}
      </p>
      <p className="pass-decision-reason">{decision.reason}</p>
      {decision.bundleIdea && <p className="muted small">Bundle idea: {decision.bundleIdea}</p>}
      <div className="rate-nav verdict-buttons">
        {(["agree", "disagree", "question"] as Verdict[]).map((v) => (
          <button key={v} className={`sm verdict-${v}${verdict === v ? " on" : ""}`} aria-pressed={verdict === v} onClick={() => choose(v)}
                  title={v === "agree" ? "Marks the card done and moves on" : "Stays on this card so you can write a note; not marked done, so Claude can fix it"}>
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

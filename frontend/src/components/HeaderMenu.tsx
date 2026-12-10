import { useEffect, useRef, useState, type ReactNode } from "react";
import { Link, useLocation } from "react-router-dom";

// A drop-down in the top bar (YGO-144): the nav's "Play" group and the account (avatar) menu. Links close it as they
// navigate; it also closes on a click elsewhere, Escape, or any route change.

export type HeaderMenuItem =
  | { kind: "link"; to: string; label: string; hint?: string; active?: boolean }
  | { kind: "button"; label: string; hint?: string; onClick: () => void; danger?: boolean; disabled?: boolean }
  | { kind: "heading"; label: ReactNode }
  | { kind: "divider" };

export default function HeaderMenu({ trigger, label, items, className = "", align = "left", active = false }: {
  trigger: ReactNode; // what the button shows
  label: string; // the button's accessible name
  items: HeaderMenuItem[];
  className?: string;
  align?: "left" | "right"; // which edge of the button the list lines up with
  active?: boolean; // the current page is one of its links (underlined like a nav link)
}) {
  const [open, setOpen] = useState(false);
  const root = useRef<HTMLDivElement>(null);
  const { pathname } = useLocation();

  useEffect(() => setOpen(false), [pathname]);
  useEffect(() => {
    if (!open) return;
    const close = (e: PointerEvent) => { if (!root.current?.contains(e.target as Node)) setOpen(false); };
    const esc = (e: KeyboardEvent) => { if (e.key === "Escape") setOpen(false); };
    window.addEventListener("pointerdown", close);
    window.addEventListener("keydown", esc);
    return () => { window.removeEventListener("pointerdown", close); window.removeEventListener("keydown", esc); };
  }, [open]);

  return (
    <div className={`header-menu ${className}`} ref={root}>
      <button type="button" className={`header-menu-button${active ? " active" : ""}`} aria-haspopup="menu" aria-expanded={open}
              aria-label={label} onClick={() => setOpen((o) => !o)}>
        {trigger}
      </button>
      {open && (
        <ul className={`header-menu-list ${align}`} role="menu" aria-label={label}>
          {items.map((it, i) => {
            if (it.kind === "divider") return <li key={i} className="header-menu-divider" role="separator" />;
            if (it.kind === "heading") return <li key={i} className="header-menu-heading" role="presentation">{it.label}</li>;
            const body = <>{it.label}{it.hint && <span className="header-menu-hint">{it.hint}</span>}</>;
            return (
              <li key={i} role="none">
                {it.kind === "link"
                  ? <Link role="menuitem" to={it.to} className={it.active ? "active" : undefined} onClick={() => setOpen(false)}>{body}</Link>
                  : <button type="button" role="menuitem" className={it.danger ? "danger-text" : undefined} disabled={it.disabled}
                            onClick={() => { setOpen(false); it.onClick(); }}>{body}</button>}
              </li>
            );
          })}
        </ul>
      )}
    </div>
  );
}

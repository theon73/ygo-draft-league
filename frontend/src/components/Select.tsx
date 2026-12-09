import { useEffect, useId, useLayoutEffect, useRef, useState, type KeyboardEvent, type ReactNode } from "react";

// A dropdown in the app's own style (YGO-139), in place of the browser's <select>, whose open list can't be styled.
// Options can carry an icon (e.g. a player's avatar) and a hint. It follows the ARIA "select-only combobox" pattern
// (https://www.w3.org/WAI/ARIA/apg/patterns/combobox/examples/combobox-select-only/): the button keeps focus and
// arrow keys move the highlight, so it works from the keyboard and with screen readers like a native one:
//   ↑/↓ open it and move, Home/End jump, Enter/Space choose, Escape/Tab close, typing a letter jumps to a match.
// With `placeholder` and a value of "" it shows the placeholder, which makes it an action menu ("New conversation…").

export interface SelectOption {
  value: string;
  label: string;
  icon?: ReactNode;
  hint?: string;
  disabled?: boolean;
}

export default function Select({ value, options, onChange, placeholder, ariaLabel, className, disabled }: {
  value: string;
  options: SelectOption[];
  onChange: (value: string) => void;
  placeholder?: string;
  ariaLabel?: string;
  className?: string;
  disabled?: boolean;
}) {
  const [open, setOpen] = useState(false);
  const [active, setActive] = useState(0);
  const [up, setUp] = useState(false); // opens upwards when there's no room below
  const root = useRef<HTMLDivElement>(null);
  const button = useRef<HTMLButtonElement>(null);
  const list = useRef<HTMLUListElement>(null);
  const typed = useRef({ text: "", at: 0 });
  const id = useId();
  const chosen = options.find((o) => o.value === value);

  // Closes on a click anywhere else.
  useEffect(() => {
    if (!open) return;
    const close = (e: PointerEvent) => { if (!root.current?.contains(e.target as Node)) setOpen(false); };
    window.addEventListener("pointerdown", close);
    return () => window.removeEventListener("pointerdown", close);
  }, [open]);

  // Keeps the highlighted option in view as it moves.
  useLayoutEffect(() => {
    if (open) list.current?.children[active]?.scrollIntoView({ block: "nearest" });
  }, [open, active]);

  const enabled = (i: number) => !!options[i] && !options[i].disabled;
  const show = () => {
    if (disabled || options.length === 0) return;
    const r = button.current!.getBoundingClientRect();
    setUp(window.innerHeight - r.bottom < 280 && r.top > window.innerHeight - r.bottom);
    const at = options.findIndex((o) => o.value === value);
    setActive(at >= 0 ? at : Math.max(0, options.findIndex((o) => !o.disabled)));
    setOpen(true);
  };
  const choose = (i: number) => {
    if (!enabled(i)) return;
    setOpen(false);
    if (options[i].value !== value || placeholder) onChange(options[i].value);
    button.current?.focus();
  };
  const step = (from: number, by: number) => {
    for (let i = from + by; i >= 0 && i < options.length; i += by) if (enabled(i)) return i;
    return from;
  };

  const onKey = (e: KeyboardEvent) => {
    if (!open) {
      if (["ArrowDown", "ArrowUp", "Enter", " "].includes(e.key)) { e.preventDefault(); show(); }
      return;
    }
    switch (e.key) {
      case "ArrowDown": e.preventDefault(); setActive((a) => step(a, 1)); break;
      case "ArrowUp": e.preventDefault(); setActive((a) => step(a, -1)); break;
      case "Home": e.preventDefault(); setActive(step(-1, 1)); break;
      case "End": e.preventDefault(); setActive(step(options.length, -1)); break;
      case "Enter": case " ": e.preventDefault(); choose(active); break;
      case "Escape": e.preventDefault(); e.stopPropagation(); setOpen(false); break;
      case "Tab": setOpen(false); break;
      default:
        if (e.key.length === 1 && !e.metaKey && !e.ctrlKey) {
          const now = Date.now();
          typed.current = { text: (now - typed.current.at < 700 ? typed.current.text : "") + e.key.toLowerCase(), at: now };
          const match = options.findIndex((o, i) => enabled(i) && o.label.toLowerCase().startsWith(typed.current.text));
          if (match >= 0) setActive(match);
        }
    }
  };

  return (
    <div className={`select${open ? " open" : ""}${className ? ` ${className}` : ""}`} ref={root}>
      <button type="button" ref={button} className="select-button" role="combobox" aria-haspopup="listbox" aria-expanded={open}
              aria-controls={`${id}-list`} aria-label={ariaLabel} aria-activedescendant={open ? `${id}-${active}` : undefined}
              disabled={disabled} onClick={() => (open ? setOpen(false) : show())} onKeyDown={onKey}>
        {chosen?.icon}
        <span className={`select-value${chosen ? "" : " placeholder"}`}>{chosen?.label ?? placeholder ?? ""}</span>
        <span className="select-caret" aria-hidden="true" />
      </button>
      {open && (
        <ul className={`select-list${up ? " up" : ""}`} role="listbox" id={`${id}-list`} ref={list} aria-label={ariaLabel}>
          {options.map((o, i) => (
            <li key={o.value} id={`${id}-${i}`} role="option" aria-selected={o.value === value} aria-disabled={o.disabled || undefined}
                className={`${i === active ? "active" : ""}${o.value === value ? " chosen" : ""}${o.disabled ? " disabled" : ""}`}
                onPointerMove={() => enabled(i) && setActive(i)} onClick={() => choose(i)}>
              {o.icon}
              <span className="select-label">{o.label}{o.hint && <span className="select-hint">{o.hint}</span>}</span>
              {o.value === value && <span className="select-check" aria-hidden="true">✓</span>}
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}

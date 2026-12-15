import { useEffect, useId, useLayoutEffect, useRef, useState, type CSSProperties, type KeyboardEvent, type ReactNode } from "react";

// A dropdown in the app's own style (YGO-139), in place of the browser's <select>, whose open list can't be styled.
// Options can carry an icon (e.g. a player's avatar) and a hint. It follows the ARIA "select-only combobox" pattern
// (https://www.w3.org/WAI/ARIA/apg/patterns/combobox/examples/combobox-select-only/): the button keeps focus and
// arrow keys move the highlight, so it works from the keyboard and with screen readers like a native one:
//   ↑/↓ open it and move, Home/End jump, Enter/Space choose, Escape/Tab close, typing a letter jumps to a match.
// With `placeholder` and a value of "" it shows the placeholder, which makes it an action menu ("New conversation…").
// Options with a `group` sit under that group's heading (like <optgroup>; keep a group's options together), and
// `indent` steps an option in (a folder tree). Size: it's at least 12rem wide; className "compact" fits its content
// (numbers, short words).

export interface SelectOption {
  value: string;
  label: string;
  icon?: ReactNode;
  hint?: string;
  disabled?: boolean;
  group?: string; // shown as a heading above the first option of each run of the same group
  indent?: number; // levels to step the option in
}

export default function Select({ value, options, onChange, placeholder, ariaLabel, className, disabled, autoFocus }: {
  value: string;
  options: SelectOption[];
  onChange: (value: string) => void;
  placeholder?: string;
  ariaLabel?: string;
  className?: string;
  disabled?: boolean;
  autoFocus?: boolean;
}) {
  const [open, setOpen] = useState(false);
  const [active, setActive] = useState(0);
  const [up, setUp] = useState(false); // opens upwards when there's no room below
  const [left, setLeft] = useState(false); // lines up with the button's right edge when there's no room on the right
  // Where the open list goes, in the window (YGO-192). It's position: fixed, so a scrolling box around the Select (a
  // dialog, a panel) can't clip it: inside a dialog that scrolls, the list's bottom used to sit behind the dialog's own
  // scroll, two scroll bars deep.
  const [place, setPlace] = useState<CSSProperties>({});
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

  // Closes when the page or a box around it scrolls (the list would stay put while the button moved), or the window resizes.
  useEffect(() => {
    if (!open) return;
    const close = (e: Event) => { if (!list.current?.contains(e.target as Node)) setOpen(false); };
    const resize = () => setOpen(false);
    window.addEventListener("scroll", close, true);
    window.addEventListener("resize", resize);
    return () => { window.removeEventListener("scroll", close, true); window.removeEventListener("resize", resize); };
  }, [open]);

  // Fixed positions are relative to the window unless an ancestor has a transform (a sliding sheet): then the list lands
  // offset by that ancestor's position, so measure where it went and move it back by the difference, once.
  useLayoutEffect(() => {
    const l = list.current, b = button.current;
    if (!open || !l || !b || place.translate) return;
    const lr = l.getBoundingClientRect(), br = b.getBoundingClientRect();
    const dx = (left ? br.right - lr.right : br.left - lr.left);
    const dy = (up ? br.top - 5 - lr.bottom : br.bottom + 5 - lr.top);
    if (Math.abs(dx) > 1 || Math.abs(dy) > 1) setPlace((p) => ({ ...p, translate: `${dx}px ${dy}px` }));
  }, [open, place, up, left]);

  // Keeps the highlighted option in view as it moves.
  useLayoutEffect(() => {
    // Scrolls only the list (scrollIntoView could scroll the page or dialog too, which closes the list).
    const l = list.current, o = document.getElementById(`${id}-${active}`);
    if (!open || !l || !o) return;
    if (o.offsetTop < l.scrollTop) l.scrollTop = o.offsetTop;
    else if (o.offsetTop + o.offsetHeight > l.scrollTop + l.clientHeight) l.scrollTop = o.offsetTop + o.offsetHeight - l.clientHeight;
  }, [open, active, id]);

  const enabled = (i: number) => !!options[i] && !options[i].disabled;
  const show = () => {
    if (disabled || options.length === 0) return;
    const r = button.current!.getBoundingClientRect();
    const below = window.innerHeight - r.bottom;
    const goUp = below < 280 && r.top > below;
    const goLeft = window.innerWidth - r.left < 360 && r.right > window.innerWidth - r.left;
    setUp(goUp);
    setLeft(goLeft);
    const room = (goUp ? r.top : below) - 12;
    setPlace({
      position: "fixed", minWidth: r.width, maxHeight: `min(16rem, ${Math.max(120, room)}px)`,
      top: goUp ? "auto" : r.bottom + 5, bottom: goUp ? window.innerHeight - r.top + 5 : "auto",
      left: goLeft ? "auto" : r.left, right: goLeft ? window.innerWidth - r.right : "auto",
    });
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
              disabled={disabled} autoFocus={autoFocus} onClick={() => (open ? setOpen(false) : show())} onKeyDown={onKey}>
        {chosen?.icon}
        <span className={`select-value${chosen ? "" : " placeholder"}`}>{chosen?.label ?? placeholder ?? ""}</span>
        <span className="select-caret" aria-hidden="true" />
      </button>
      {open && (
        <ul className={`select-list${up ? " up" : ""}${left ? " left" : ""}`} style={place} role="listbox" id={`${id}-list`} ref={list} aria-label={ariaLabel}>
          {options.map((o, i) => [
            o.group && o.group !== options[i - 1]?.group
              ? <li key={`group-${i}`} role="presentation" className="select-group">{o.group}</li> : null,
            <li key={o.value} id={`${id}-${i}`} role="option" aria-selected={o.value === value} aria-disabled={o.disabled || undefined}
                className={`${i === active ? "active" : ""}${o.value === value ? " chosen" : ""}${o.disabled ? " disabled" : ""}`}
                style={o.indent ? { paddingLeft: `${0.5 + o.indent}rem` } : undefined}
                // preventDefault: inside a <label>, the click would otherwise reach the label, which clicks the button again
                // and reopens the list.
                onPointerMove={() => enabled(i) && setActive(i)} onClick={(e) => { e.preventDefault(); choose(i); }}>
              {o.icon}
              <span className="select-label">{o.label}{o.hint && <span className="select-hint">{o.hint}</span>}</span>
              {o.value === value && <span className="select-check" aria-hidden="true">✓</span>}
            </li>,
          ])}
        </ul>
      )}
    </div>
  );
}

import { type MouseEvent, useEffect, useLayoutEffect, useRef, useState } from "react";

export interface MenuItem {
  label: string;
  onSelect: () => void;
}

export interface MenuAt {
  x: number;
  y: number;
  title: string;
  items: MenuItem[];
}

/**
 * Where a menu opened by a click goes: at the pointer, or for a keyboard "click" (no pointer position) at the element.
 */
export function menuAt(e: MouseEvent, title: string, items: MenuItem[]): MenuAt {
  if (e.clientX === 0 && e.clientY === 0) {
    const r = (e.currentTarget as HTMLElement).getBoundingClientRect();
    return { x: r.left + r.width / 2, y: r.top + r.height / 2, title, items };
  }
  return { x: e.clientX, y: e.clientY, title, items };
}

/**
 * A card's actions, at the pointer (YGO-114, like Dueling Nexus). Closes without acting on a right click, Esc, a click
 * anywhere else, or its own Cancel item (for trackpads and keyboards). It stays inside the window: it opens up or to
 * the left of the pointer when there's no room below or to the right.
 */
export default function ActionMenu({ menu, onClose }: { menu: MenuAt; onClose: () => void }) {
  const ref = useRef<HTMLDivElement>(null);
  const [pos, setPos] = useState<{ left: number; top: number } | null>(null);

  // Measured before paint, so the menu never flashes off-screen first.
  useLayoutEffect(() => {
    const el = ref.current;
    if (!el) return;
    const { width, height } = el.getBoundingClientRect();
    const margin = 8;
    const left = menu.x + width + margin > window.innerWidth ? Math.max(margin, menu.x - width) : menu.x;
    const top = menu.y + height + margin > window.innerHeight ? Math.max(margin, menu.y - height) : menu.y;
    setPos({ left, top });
  }, [menu]);

  useEffect(() => {
    ref.current?.querySelector("button")?.focus({ preventScroll: true });
    const outside = (e: Event) => {
      if (!ref.current?.contains(e.target as Node)) onClose();
    };
    const key = (e: KeyboardEvent) => e.key === "Escape" && onClose();
    const context = (e: Event) => {
      e.preventDefault();
      onClose();
    };
    // Capture: a click on another card closes this menu first, then opens that card's.
    document.addEventListener("pointerdown", outside, true);
    document.addEventListener("keydown", key);
    document.addEventListener("contextmenu", context);
    window.addEventListener("resize", onClose);
    return () => {
      document.removeEventListener("pointerdown", outside, true);
      document.removeEventListener("keydown", key);
      document.removeEventListener("contextmenu", context);
      window.removeEventListener("resize", onClose);
    };
  }, [onClose]);

  return (
    <div ref={ref} className="duel-menu" role="menu" aria-label={menu.title}
      style={pos ? { left: pos.left, top: pos.top } : { left: menu.x, top: menu.y, visibility: "hidden" }}>
      <div className="duel-menu-title">{menu.title}</div>
      {menu.items.map((item, i) => (
        <button key={i} type="button" role="menuitem" onClick={() => { onClose(); item.onSelect(); }}>{item.label}</button>
      ))}
      <button type="button" role="menuitem" className="duel-menu-cancel" onClick={onClose}>Cancel</button>
    </div>
  );
}

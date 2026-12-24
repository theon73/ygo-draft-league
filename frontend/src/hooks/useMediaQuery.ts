import { useSyncExternalStore } from "react";

/**
 * Whether a CSS media query matches now, kept current as the window changes. For the few places where a breakpoint
 * decides what is rendered, not just how it looks; anything a stylesheet can do belongs in the stylesheet.
 */
export function useMediaQuery(query: string): boolean {
  return useSyncExternalStore(
    (changed) => {
      const list = window.matchMedia(query);
      list.addEventListener("change", changed);
      return () => list.removeEventListener("change", changed);
    },
    () => window.matchMedia(query).matches,
    () => false,
  );
}

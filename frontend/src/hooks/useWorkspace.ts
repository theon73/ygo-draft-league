import { useEffect } from "react";

/**
 * Workspace mode (YGO-176, docs/ux-guidelines.md §3): while a working screen is open (the deck editor, a live draft), the
 * page is exactly the window's height, the top bar is slim and the footer is gone; only its panels scroll. On a phone the
 * page scrolls as usual: the stylesheet applies the mode from tablet width up.
 */
export function useWorkspace(on = true) {
  useEffect(() => {
    if (!on) return;
    document.documentElement.classList.add("workspace");
    return () => document.documentElement.classList.remove("workspace");
  }, [on]);
}

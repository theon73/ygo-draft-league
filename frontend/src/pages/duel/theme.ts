import { useCallback, useLayoutEffect, useState } from "react";

/**
 * The duel screen's theme (YGO-238): the Arena look in a dark and a light version, chosen in the duel's Settings and
 * remembered in this browser. "device" follows the device's own light or dark setting.
 *
 * While a duel screen is open the choice sits on the page's root element as `data-duel-theme`, where styles.css swaps
 * the colour tokens and the type. It is on the root, not the duel's own element, so the top bar and anything drawn
 * outside the page (confirm dialogs, card popovers) change with it. The rest of the site keeps its own look.
 */
export type ThemeSetting = "dark" | "light" | "device";
export type DuelTheme = "dark" | "light";

export const THEME_KEY = "duel.theme";

export const THEME_OPTIONS: { value: ThemeSetting; label: string }[] = [
  { value: "dark", label: "Dark" },
  { value: "light", label: "Light" },
  { value: "device", label: "Same as my device" },
];

/** The stored choice; dark until you choose (the site is dark), and for anything this version doesn't know. */
export function readThemeSetting(stored: string | null): ThemeSetting {
  return stored === "light" || stored === "device" ? stored : "dark";
}

/** The theme a choice comes to: "device" is light only when the device asks for light. */
export function resolveTheme(setting: ThemeSetting, deviceLight: boolean): DuelTheme {
  if (setting === "device") return deviceLight ? "light" : "dark";
  return setting;
}

const LIGHT = "(prefers-color-scheme: light)";

function deviceIsLight(): boolean {
  return typeof window !== "undefined" && !!window.matchMedia && window.matchMedia(LIGHT).matches;
}

/** The theme setting and its setter; applies the theme to the page for as long as the calling screen is mounted. */
export function useDuelTheme(): [ThemeSetting, (t: ThemeSetting) => void] {
  const [setting, set] = useState<ThemeSetting>(() => {
    try {
      return readThemeSetting(localStorage.getItem(THEME_KEY));
    } catch {
      return "dark";
    }
  });
  const [deviceLight, setDeviceLight] = useState(deviceIsLight);

  // Before paint (a layout effect), so the screen doesn't flash the site's colours first.
  useLayoutEffect(() => {
    const root = document.documentElement;
    root.dataset.duelTheme = resolveTheme(setting, deviceLight);
    return () => { delete root.dataset.duelTheme; };
  }, [setting, deviceLight]);

  // "Same as my device" follows the device while the screen is open.
  useLayoutEffect(() => {
    if (!window.matchMedia) return;
    const query = window.matchMedia(LIGHT);
    const changed = () => setDeviceLight(query.matches);
    query.addEventListener("change", changed);
    return () => query.removeEventListener("change", changed);
  }, []);

  const choose = useCallback((t: ThemeSetting) => {
    set(t);
    try { localStorage.setItem(THEME_KEY, t); } catch { /* fine: not remembered */ }
  }, []);
  return [setting, choose];
}

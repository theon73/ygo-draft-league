import { useSyncExternalStore } from "react";

/**
 * The site's theme (YGO-238 for the duel screen, the whole site since YGO-246): the Arena look in a dark and a light
 * version, chosen in the account menu or a duel's Settings and remembered in this browser. "device" follows the
 * device's own light or dark setting.
 *
 * The choice sits on the page's root element as `data-theme`, where styles.css gives the colour tokens their values
 * (dark is the default, light an override), so every page, dialog and popover changes with it. index.html sets it
 * before the first paint, so a light page never flashes dark; this module keeps it right from then on.
 */
export type ThemeSetting = "dark" | "light" | "device";
export type Theme = "dark" | "light";

export const THEME_KEY = "theme";

export const THEME_OPTIONS: { value: ThemeSetting; label: string }[] = [
  { value: "dark", label: "Dark" },
  { value: "light", label: "Light" },
  { value: "device", label: "Same as my device" },
];

/** The browser's bar around the page (phones), per theme: the page background. Keep in step with --bg in styles.css. */
const BAR_COLOUR: Record<Theme, string> = { dark: "#130d33", light: "#e6e1f7" };

/** The stored choice; dark until you choose, and for anything this version doesn't know. */
export function readThemeSetting(stored: string | null): ThemeSetting {
  return stored === "light" || stored === "device" ? stored : "dark";
}

/** The theme a choice comes to: "device" is light only when the device asks for light. */
export function resolveTheme(setting: ThemeSetting, deviceLight: boolean): Theme {
  if (setting === "device") return deviceLight ? "light" : "dark";
  return setting;
}

const LIGHT = "(prefers-color-scheme: light)";

function deviceIsLight(): boolean {
  return typeof window !== "undefined" && !!window.matchMedia && window.matchMedia(LIGHT).matches;
}

function stored(): ThemeSetting {
  try {
    return readThemeSetting(localStorage.getItem(THEME_KEY));
  } catch {
    return "dark";
  }
}

let setting: ThemeSetting = "dark";
const listeners = new Set<() => void>();

function apply() {
  const theme = resolveTheme(setting, deviceIsLight());
  document.documentElement.dataset.theme = theme;
  document.querySelector('meta[name="theme-color"]')?.setAttribute("content", BAR_COLOUR[theme]);
}

/**
 * Called once as the app starts: takes the stored choice, and follows the device ("Same as my device") and a choice
 * made in another tab from then on.
 */
export function startTheme() {
  setting = stored();
  apply();
  window.matchMedia?.(LIGHT).addEventListener("change", apply);
  window.addEventListener("storage", (e) => {
    if (e.key !== THEME_KEY) return;
    setting = readThemeSetting(e.newValue);
    apply();
    listeners.forEach((l) => l());
  });
}

function choose(t: ThemeSetting) {
  setting = t;
  try { localStorage.setItem(THEME_KEY, t); } catch { /* fine: not remembered */ }
  apply();
  listeners.forEach((l) => l());
}

function subscribe(listener: () => void) {
  listeners.add(listener);
  return () => { listeners.delete(listener); };
}

/** The theme setting and its setter, shared by every place that offers it. */
export function useTheme(): [ThemeSetting, (t: ThemeSetting) => void] {
  return [useSyncExternalStore(subscribe, () => setting), choose];
}

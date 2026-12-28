/**
 * "tap" on a touch screen, "click" with a mouse (YGO-284): the duel's hints said "click" on phones too. Decided once, as
 * the page loads: a device doesn't switch between the two.
 */
const touch = typeof window !== "undefined" && typeof window.matchMedia === "function"
  && window.matchMedia("(hover: none) and (pointer: coarse)").matches;

export const click = touch ? "tap" : "click";
export const Click = touch ? "Tap" : "Click";

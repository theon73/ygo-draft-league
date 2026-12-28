import { type CSSProperties, useEffect, useState } from "react";

// A colour for a look (YGO-280): the sleeve's border, or the outlines and text of a player's half of the field. One
// click on a swatch, any colour from the browser's own picker (the system colour wheel on a Mac), or a hex code.

/** Colours to pick in one click: the site's own, then the usual ones. */
export const SWATCHES: { hex: string; name: string }[] = [
  { hex: "#ffd84a", name: "Gold" },
  { hex: "#f5f2ff", name: "White" },
  { hex: "#b8bdd6", name: "Silver" },
  { hex: "#4de8ff", name: "Cyan" },
  { hex: "#4d7cff", name: "Blue" },
  { hex: "#8f72f7", name: "Violet" },
  { hex: "#ff7cd4", name: "Pink" },
  { hex: "#ff4d5e", name: "Red" },
  { hex: "#ff9a3c", name: "Orange" },
  { hex: "#4ade80", name: "Green" },
  { hex: "#101018", name: "Black" },
];

const HEX = /^#?([0-9a-f]{6})$/i;

/** `#rrggbb` in lower case, or null if it isn't one (a leading # may be left off). */
export function parseHex(text: string): string | null {
  const m = HEX.exec(text.trim());
  return m ? `#${m[1].toLowerCase()}` : null;
}

/** A hex colour as the "r, g, b" the stylesheet's `rgba(var(--side), …)` takes. */
export function rgbTriple(hex: string): string {
  const n = parseInt(hex.slice(1), 16);
  return `${(n >> 16) & 255}, ${(n >> 8) & 255}, ${n & 255}`;
}

/**
 * What a colour's text sits on to stay readable, in either theme: a dark backing for a light colour, a light one for a
 * dark colour (by its brightness to the eye).
 */
export function backingFor(hex: string): string {
  const n = parseInt(hex.slice(1), 16);
  const lum = (0.2126 * ((n >> 16) & 255) + 0.7152 * ((n >> 8) & 255) + 0.0722 * (n & 255)) / 255;
  return lum > 0.45 ? "rgba(14, 9, 40, 0.82)" : "rgba(255, 255, 255, 0.88)";
}

export default function ColourChoice({ label, hint, value, standard, onChange }: {
  label: string; hint: string;
  /** The chosen colour, or null for the site's own. */
  value: string | null;
  /** What the site's own looks like, for its swatch (a CSS colour). */
  standard: string;
  onChange: (colour: string | null) => void;
}) {
  const [text, setText] = useState(value ?? "");
  // A swatch or the picker changes the colour: the hex box follows.
  useEffect(() => setText(value ?? ""), [value]);
  const swatch = (c: string) => ({ "--swatch": c }) as CSSProperties;
  return (
    <fieldset className="colour-choice">
      <legend>{label}</legend>
      <p className="muted small">{hint}</p>
      <div className="colour-row">
        <span className="colour-swatches" role="radiogroup" aria-label={label}>
          <button type="button" role="radio" aria-checked={value === null} className="colour-swatch standard" style={swatch(standard)}
                  title="Standard" onClick={() => onChange(null)}><span className="sr-only">Standard</span></button>
          {SWATCHES.map((s) => (
            <button key={s.hex} type="button" role="radio" aria-checked={value === s.hex} className="colour-swatch" style={swatch(s.hex)}
                    title={s.name} onClick={() => onChange(s.hex)}><span className="sr-only">{s.name}</span></button>
          ))}
        </span>
        <label className={`colour-wheel ${value && !SWATCHES.some((s) => s.hex === value) ? "on" : ""}`} title="Any colour">
          <input type="color" value={value ?? "#ffd84a"} onChange={(e) => onChange(parseHex(e.target.value))} />
          <span className="sr-only">Any colour</span>
        </label>
        <input type="text" className="colour-hex" value={text} placeholder="#rrggbb" maxLength={7} spellCheck={false}
               aria-label={`${label}, as a hex code`} aria-invalid={text !== "" && parseHex(text) === null}
               onChange={(e) => {
                 setText(e.target.value);
                 const hex = parseHex(e.target.value);
                 if (hex) onChange(hex);
                 else if (e.target.value.trim() === "") onChange(null);
               }} />
      </div>
    </fieldset>
  );
}

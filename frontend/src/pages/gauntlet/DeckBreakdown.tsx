import type { CatalogCard } from "../../api/client";

/**
 * A drafted deck's monsters by Type and by Attribute (YGO-126), copies counted: how the draft is shaping up for Type and
 * Attribute support (Zombie, DARK...). Main Deck monsters only; the Extra Deck came free with bundles. Each is a bar
 * list sorted by count, one hue, its count beside it; hovering a row gives its share.
 */
export default function DeckBreakdown({ monsters }: { monsters: CatalogCard[] }) {
  if (monsters.length === 0) return null;
  return (
    <div className="deck-breakdown">
      <Bars title="Monsters by Type" total={monsters.length} counts={tally(monsters.map((m) => m.race))} />
      <Bars title="Monsters by Attribute" total={monsters.length} counts={tally(monsters.map((m) => m.attribute ?? "None"))} />
    </div>
  );
}

function tally(values: string[]): [string, number][] {
  const counts = new Map<string, number>();
  for (const v of values) counts.set(v, (counts.get(v) ?? 0) + 1);
  return [...counts.entries()].sort((a, b) => b[1] - a[1] || a[0].localeCompare(b[0]));
}

function Bars({ title, total, counts }: { title: string; total: number; counts: [string, number][] }) {
  const max = Math.max(...counts.map(([, n]) => n));
  return (
    <figure className="deck-bars">
      <figcaption>{title}</figcaption>
      <ul>
        {counts.map(([name, n]) => {
          const share = Math.round((n / total) * 100);
          return (
            <li key={name} title={`${name}: ${n} of ${total} monsters (${share}%)`}>
              <span className="deck-bars-label">{name}</span>
              <span className="deck-bars-track" aria-hidden="true">
                <span className="deck-bars-bar" style={{ width: `${(n / max) * 100}%` }} />
              </span>
              <span className="deck-bars-count">{n}</span>
            </li>
          );
        })}
      </ul>
    </figure>
  );
}

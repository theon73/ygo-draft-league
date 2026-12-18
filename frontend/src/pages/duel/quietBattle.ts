/** The Battle Phase's Start Step: no attack of this Battle Phase has been declared yet. */
export const BATTLE_START = 0x8;

/**
 * The attack that a "No" during an attack keeps quiet until it changes (YGO-121): the newest attack in the log (newest
 * first), but only one declared in this turn's Battle Phase. YGO-235: an attack from an earlier turn whose attacker
 * still stood unchanged kept the next Battle Phase's Start Step quiet too, so a Threatening Roar was passed for you
 * there and only offered after the opponent's first attack.
 */
export function currentAttack<T extends { attack?: string[]; turn?: boolean }>(log: readonly T[], phase: number): T | null {
  if (phase === BATTLE_START) return null;
  for (const e of log) {
    if (e.turn) return null;
    if (e.attack) return e;
  }
  return null;
}

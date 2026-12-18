import { describe, expect, it } from "vitest";
import { BATTLE_START, currentAttack } from "./quietBattle";

// YGO-235: "No" during one attack must not keep a later Battle Phase quiet (Threatening Roar at the Start Step).

const BATTLE_STEP = 0x10;
type Entry = { id: number; attack?: string[]; turn?: boolean };
const attack = (id: number): Entry => ({ id, attack: ["1:4:0", "0:4:0"] });
const turn = (id: number): Entry => ({ id, turn: true });
const line = (id: number): Entry => ({ id });

describe("currentAttack", () => {
  it("is the newest attack of this turn", () => {
    const log = [line(5), attack(4), attack(3), turn(2)];
    expect(currentAttack(log, BATTLE_STEP)?.id).toBe(4);
  });

  it("is none at the Start Step, before anything is declared", () => {
    expect(currentAttack([attack(3), turn(2)], BATTLE_START)).toBeNull();
  });

  it("is never an attack from an earlier turn", () => {
    // Their attack last turn, then your turn, then theirs again: its Battle Phase starts with nothing declared.
    const log = [line(7), turn(6), line(5), turn(4), attack(3), turn(2)];
    expect(currentAttack(log, BATTLE_STEP)).toBeNull();
  });

  it("is none in a duel without attacks", () => {
    expect(currentAttack([line(2), turn(1)], BATTLE_STEP)).toBeNull();
  });
});

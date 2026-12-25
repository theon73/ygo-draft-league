# Deck plan: Harpies (`harpies`)

A Winged Beast swarm: Harpie Ladies, Hunter Owl and Flying Kamakiri, with Harpies' Hunting Ground as removal and
Icarus Attack as the best card. Rules below are Theo's (2026-12-15, quoted) unless listed under "Claude's calls".
Code: `backend/duel-service/src/main/java/com/ygoleague/duel/bot/plans/HarpiesPlan.java`.

## Deck

- Bot deck name on the Bot Decks page: `Harpies` (folder March 2008)
- List exported as .ydk to: `backend/duel-service/src/spike/decks/harpies.ydk`
- Win condition: a board of Winged Beasts that grows each turn (Hunter Owl gains from it), with Icarus Attack and
  Hunting Ground clearing what's in the way.
- Key cards: Icarus Attack, Creature Swap with Flying Kamakiri, Harpies' Hunting Ground.

## Theo's notes (verbatim)

> Harpie deck loves to use Creature Swap with Flying Kamakiri, then attacking the Flying Kamakiri to summon another
> monster (typically a hunter owl because it gets boosted off of winged-beast swarm, though sometimes a barrier statue
> or a Harpie Lady 1)

> Harpie deck's best card is Icarus Attack, and this can be used to decimate opponent's board and prevent plays.

> Harpie's Hunting Ground's ability can destroy itself, so unless there are targets on the field already it's worth
> playing after summoning your harpy(ies) instead of before.

## Rules

**Creature Swap and Flying Kamakiri**

- When the bot has a face-up Flying Kamakiri #1, the opponent has a monster, and another face-up Attack Position
  monster of the bot's beats Kamakiri: activate Creature Swap in Main Phase 1, giving Kamakiri.
- If no monster of the bot's would beat Kamakiri yet, it summons its weakest beater from hand first, then swaps.
- In the Battle Phase it attacks the Kamakiri it gave away, with its weakest monster that destroys it.
- Kamakiri's float from the Deck, in order: Hunter Owl, Barrier Statue of the Stormwinds, Harpie Lady 1, Flying
  Kamakiri #1.
- Creature Swap is held otherwise (no swapping just to swap).

**Icarus Attack**

- On the opponent's turn: at the first chance with two cards of theirs to hit and a Winged Beast to Tribute (Set ones
  count). Not in the Damage Step.
- On the bot's own turn: only in Main Phase 1, when a monster of theirs stops the bot's attacks (none of its face-up
  Attack Position monsters destroys it in battle), with the same two targets and Tribute.
- Never otherwise.
- Targets, best first: their monsters the bot can't beat in battle (strongest first), Set Spells/Traps, face-up
  Continuous, Field and Equip Spells/Traps, then their other monsters. Never the Kamakiri the bot gave them.
- Tribute: a monster of theirs it took with Creature Swap first, then its lowest ATK Winged Beast.

**Harpies' Hunting Ground**

- From hand: after the Harpie summon, so its trigger has something to hit, unless the opponent already has a
  Spell/Trap on the field (then before, so the summon's trigger can destroy it).
- Its trigger: the opponent's cards first (Set ones first); if only the bot's own are left, a Set card of its own
  that's least use, a spare Hunting Ground, and Icarus Attack last.
- Face-up with a Spell/Trap of theirs on the field: the Harpie in hand (the strongest without a Tribute) is Normal
  Summoned, never Set, so the trigger takes that card (YGO-256, from Lance's duel).

## Claude's calls

- "Decimate their board" became two targets at least: one card of theirs isn't worth a card and a Tribute.
- The own-turn Icarus rule waits for a blocker, because Theo's "prevent plays" reads as an opponent's-turn card. The
  branch-point test first said this was too strict: the bot didn't count a Set Winged Beast as a Tribute, so with only
  Set monsters it never fired. Fixed; that pattern is gone from the test.

## Stat fixes every deck shares (docs/bot-card-rules.md "Stats from effects")

- Hunter Owl: 500 x (face-up WIND monsters its owner controls, itself included).
- Topaz Tiger (Crystal Beasts): counted at 2000 ATK on the bot's own turn when it attacks.

## Results

Same seeds, 400 duels each (paired), Harpies without the plan vs with it, before the Set-Tribute fix:

| Opponent (with its plan where it has one) | Without | With |
|---|---|---|
| demise-koa | 33.3% | 37.0% |
| fiends | 43.5% | 45.3% |
| masked-beast | 64.8% | 66.3% |
| monarchs | 17.8% | 20.0% |
| skill-drain | 29.0% | 27.8% |
| zombies | 51.2% | 52.0% |
| legendary-ocean | 51.5% | 49.0% |
| crystal-beasts | 55.0% | 52.8% |

Small gains, mostly inside the noise (about ±5 points at 400 duels). The deck's lines need the right cards together,
so a plan rarely changes many duels.

Branch-point test, Harpies mirror, 200 duels (`branchBench ... plan=harpies`): the search's pick was right 77% of the
time. The old "end → activate Icarus Attack" entry (+8) is gone after the fix; the largest remaining gaps are the generic
rules' summon-vs-Set choices (Harpie Queen's discard search, Hunter Owl summons), not the plan's cards.

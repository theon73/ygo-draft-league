# Deck plan: Crystal Beasts (`crystal-beasts`)

The seven Crystal Beasts go to the Spell/Trap Zone as Continuous Spells instead of the Graveyard; Sapphire Pegasus,
Crystal Tree and Crystal Beacon put more there, and Ruby Carbuncle, Crystal Promise and Rainbow Ruins bring them back
out. Rules below are Theo's (2026-12-15, quoted) unless listed under "Claude's calls". Code:
`backend/duel-service/src/main/java/com/ygoleague/duel/bot/plans/CrystalBeastsPlan.java`.

## Deck

- Bot deck name on the Bot Decks page: `Crystal Beasts` (folder March 2008)
- List exported as .ydk to: `backend/duel-service/src/spike/decks/crystal-beasts.ydk`
- Win condition: a field of Crystal Beasts that come back when destroyed, Rainbow Ruins' effects as the count grows,
  Rainbow Dragon at seven names.
- Key cards: Sapphire Pegasus, Ruby Carbuncle, Topaz Tiger, Crystal Promise.

## Theo's notes (verbatim)

> Crystal Beast deck thrives on Pegasus, and it's summon should be prioritized. It can bring to the board other crystal
> beasts in the spell/trap zone.

> Deck should be wary not to fill up all 5 of it's spell/trap zones with monsters, as this prevents playing it's
> spell/trap cards.

> Crystal Raigeki is a versatile trap that can be used to dispatch problematic cards

> Shield Crush can be used liberally

> Crystal Promise should always be used on Ruby Carbuncle if possible, as that allows for the Special Summoning of the
> other Crystal Beasts from the spell/trap zone.

> Topaz Tiger is effectively a 2000 ATK monster during your turn, so treat it as such.

> D.D. Assailant is tech that can be used to dispatch problematic monster cards

> Reflect Bounder is a defensive tool that forces the opponent to take damage in order to destroy it by battle

> Ancient City Rainbow ruins should be used whenever possible, and it's effect for halving battle damage should be
> reserved for the attack that is expected to deal the largest LP damage

> Rainbow Dragon requires 7 different named crystal beasts on the field or GY, so when in doubt prioritize diversity

> Emerald Tortoise is good stall with 2000 DEF, but otherwise not helpful

> Amethyst Cat can get some free damage off, but otherwise not helpful

> Cobalt Eagle is not very helpful

> Tier 1: Pegasus, Carbuncle, Tiger. Tier 2: Mammoth, Cat. Tier 3: Tortoise, Eagle

> Crystal Tree can be used at 2 counters (space-allowing of course), or 1 counter if the new crystal beast pays for a
> necessary cost or sets up a play (such as Carbuncle with Crystal Promise).

> Crystal Release can be used to bolster one of the standard Crystal Beasts into a significant beater, and gets a new
> beast to the spell/trap zone when destroyed

## Rules

**Sapphire Pegasus**

- Its Normal Summon comes first in the bot's Main Phase.
- Its placement only with room: a Spell/Trap Zone still free after it, or no Spell or Trap in hand that needs one.
- What it places: Ruby Carbuncle while Crystal Promise is in hand and no Carbuncle is in the zones; otherwise a
  Crystal Beast whose name the bot has on neither the field nor in the Graveyard yet (Rainbow Dragon), by tier:
  Carbuncle, Tiger, Pegasus, Mammoth, Cat, Tortoise, Eagle. From the Deck first, then the Graveyard, the hand last.

**Crystal Promise**

- On Ruby Carbuncle whenever one is face-up in the zones and a Monster Zone is free; any pick of a beast to bring out
  of the zones (Promise, Rainbow Ruins) takes Carbuncle when it's there. Without one, the card rules may use Promise on
  another beast (call 3).

**Crystal Tree**

- Its effect at 2 or more counters, when the zones hold that many beasts (its own zone frees up); at 1 counter when
  Crystal Promise waits for a Carbuncle. Its placements follow Pegasus's order.

**Crystal Beacon**

- In Main Phase 1 with a Monster Zone free: Pegasus first (its placement follows), then by tier.

**Crystal Abundance**

- In Main Phase 1, with four Crystal Beasts in the zones to pay, when it sends at least two of the opponent's cards
  and more of theirs than of the bot's own other cards.

**Shield Crush**

- In Main Phase 1 on a Defense Position monster of theirs: a face-down one first, then the highest DEF.

**Ancient City - Rainbow Ruins**

- Halving battle damage: yes for a hit that would be lethal, or one at least as big as any attack of theirs still to
  come this turn; no otherwise (Rainbow Ruins halves once per turn).

**Left to the card rules:** Crystal Raigeki, D.D. Assailant, Reflect Bounder, Crystal Release, Rainbow Ruins' other
effects, Topaz Tiger (counted at 2000 on its own turn since YGO-196).

## Claude's calls

1. Crystal Beacon and Abundance only in Main Phase 1: the branch-point test found the bot holding them to the end of
   its turn (+2 and +5) and Beacon in Main Phase 2 no better.
2. "When in doubt prioritize diversity" became: a missing name beats a better tier, except for Carbuncle when Crystal
   Promise waits for it.
3. Crystal Promise isn't held for a Carbuncle still to come ("if possible"): a first version held it, and the
   branch-point test found that cost about 11 decisive branch points per 200 duels (search right 11 to 0).

## Card tags fixed for every deck

Shield Crush destroys a Defense Position monster (`not c:IsAttackPos()`), but the tag reader dropped the `not` and
recorded "attack", so the bot thought it only hit Attack Position monsters. bot-card-rules.md, YGO-198.

## Results

Same seeds, 400 paired duels each, Crystal Beasts without the plan vs with it (the Shield Crush tag fixed in both;
opponents with their plans; measured with the first version, which held Crystal Promise for a Carbuncle, call 3):

| Opponent | Without | With |
|---|---|---|
| demise-koa | 33.5% | 37.3% |
| fiends | 56.5% | 59.0% |
| masked-beast | 76.0% | 79.0% |
| monarchs | 22.3% | 30.5% |
| skill-drain | 23.0% | 24.8% |
| harpies | 46.0% | 47.8% |
| zombies | 43.3% | 44.3% |
| legendary-ocean | 32.5% | 38.5% |

Ahead against all eight, +1.0 to +8.2 points (Monarchs and Legendary Ocean beyond the noise on their own). No refused
answers or script errors in the 6,400 duels.

Branch-point test, Crystal Beasts mirror, 200 duels: before the plan 217 decisive branch points, the search right 80%
(Shield Crush +6, Crystal Abundance +5 and +3, Crystal Release, Tree, Beacon, Promise each +2 to +4); with the plan
119, right 85%. What's left: Crystal Release's timing (+3 and +2, the card rules' equip rule) and a handful of summon
choices.

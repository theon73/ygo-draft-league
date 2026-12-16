# Deck plan: Legendary Ocean (`legendary-ocean`)

WATER beatdown around A Legendary Ocean: it lowers every WATER monster's Level by 1 in hand and on the field, so the
Level 5s come out without a Tribute and Levia-Dragon - Daedalus with one. Rules below are Theo's (2026-12-15, quoted)
unless listed under "Claude's calls". Code:
`backend/duel-service/src/main/java/com/ygoleague/duel/bot/plans/LegendaryOceanPlan.java`.

## Deck

- Bot deck name on the Bot Decks page: `Legendary Ocean` (folder March 2008)
- List exported as .ydk to: `backend/duel-service/src/spike/decks/legendary-ocean.ydk`
- Win condition: Level 5 beaters for free under the Ocean; Daedalus to clear the way.
- Key cards: A Legendary Ocean, Levia-Dragon - Daedalus.

## Theo's notes (verbatim)

> Legendary Ocean deck revolves around getting it's Level 5 monsters out with no tributes using the field spell
> (LEgendary Ocean).

> Unless board state is very advantageous, Daedalus can be used to destroy the board and get free damage off.

> Fenrir is a special summon that can easily be used as a tribute for something like Daedalus when the field spell is
> active (reduces level by 1, which affects tribute requirements).

> Mother Grizzly typically brings out another Mother Grizzly, and serves as "sticky" tribute fodder

> Nobleman of Extermination can be played liberally.

## Rules

**A Legendary Ocean**

- From hand first in the bot's Main Phase, when none is face-up on its field; never a second while one is.
- Warrior of Atlantis doesn't discard itself for an Ocean the bot already holds or has face-up (the general rule from
  YGO-195 already covers it).

**Levia-Dragon - Daedalus**

- Its wipe in Main Phase 1 (not the first turn) when the opponent has a card on the field and the bot isn't well
  ahead: its own other cards (the Ocean and Daedalus left out) don't outnumber the opponent's. Never otherwise.

**Tributes**

- Fenrir first, then Mother Grizzly, then the lowest-ATK monster.

**Mother Grizzly**

- Its float from the Deck: Mother Grizzly, then Fenrir, then Nightmare Penguin.

**Nobleman of Extermination**

- Whenever the opponent has a Set Spell or Trap in the bot's Main Phase, on one of theirs.

## Claude's calls

1. Nightmare Penguin: a Set one is Flip Summoned in Main Phase 1 when the opponent has a card to bounce. The
   branch-point test found the bot leaving it face-down (the search's pick, flipping it, won 5 to 0 in both Main
   Phases).
2. "Very advantageous" became the bot's other cards outnumbering the opponent's. Even trades and worse are wiped.

## Results

Same seeds, 400 paired duels each, Legendary Ocean without the plan vs with it (Mage Power and United We Stand
counted in both; opponents with their plans where they have one):

| Opponent | Without | With |
|---|---|---|
| demise-koa | 21.0% | 23.3% |
| fiends | 67.3% | 67.8% |
| masked-beast | 64.5% | 67.0% |
| monarchs | 37.5% | 36.3% |
| skill-drain | 40.5% | 44.3% |
| harpies | 51.0% | 50.2% |
| crystal-beasts | 68.0% | 69.5% |
| zombies (no plan) | 68.8% | 70.0% |

Small gains, six of eight up, all inside the noise. Branch-point test, Ocean mirror, 200 duels with the plan: the
search's pick right 73% (81% before, so fewer misplays left to find); the Mage Power rows (+9 and +9) are at 0 and -1,
the Nightmare Penguin flips gone. What's left is mostly which monster to summon (Daedalus vs Hydrogeddon, Penguin vs
Crystal Core), a handful each.

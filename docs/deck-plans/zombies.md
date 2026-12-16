# Deck plan: Zombies (`zombies`)

Zombie beatdown that recycles itself: Pyramid Turtle pulls the big Zombies from the Deck, Zombie Master, Book of Life
and Il Blud bring back what dies, and Patrician of Darkness steers the opponent's attacks. Rules below are Theo's
(2026-12-15, quoted) unless listed under "Claude's calls". Code:
`backend/duel-service/src/main/java/com/ygoleague/duel/bot/plans/ZombiesPlan.java`.

## Deck

- Bot deck name on the Bot Decks page: `Zombies` (folder March 2008)
- List exported as .ydk to: `backend/duel-service/src/spike/decks/zombies.ydk`
- Win condition: a steady stream of 2000+ Zombies, each one that dies coming back or fetching the next.
- Key cards: Pyramid Turtle, Zombie Master, Book of Life, Ryu Kokki.

## Theo's notes (verbatim)

> Zombie deck revolves around Pyramid Turtle, as it can bring out the beaters like Ryu Kokki, Vampire Lord, Il Blud, or
> Patrician of Darkness. Patrician of Darkness is noticeably better than it usually is when other monsters are on your
> side of the board, especially things like Spirit Reaper or Pyramid Turtle which you don't mind being attacked or
> destroyed by battle.

> Spirit Reaper should always be set.

> Ryu Kokki is the default pyramid turtle summon.

> Zombie Master can be used to send "dead" tribute monsters from the hand to the GY to be resurrected via Book of Life
> or Il Blud.

> Zombie Master can bring back pyramid turtle to continue bringing out fresh beaters. It can also bring back Spirit
> Reaper, which is good stall, especially with Patrician.

> Goblin Zombie helps fetch things like Zombie Master to the hand

> Card of Safe Return + Book of Life or Zombie Master is draw power for this deck.

> Level 4 and below monsters are quite expendable in this deck as they're recycled easily.

## Rules

**Pyramid Turtle**

- From the Deck, in order: Ryu Kokki, Vampire Lord, Il Blud, Patrician of Darkness, Zombie Master, Regenerating Mummy,
  Pyramid Turtle, Goblin Zombie, Spirit Reaper.

**Zombie Master**

- Its effect is used whenever there's a Level 4 or lower Zombie in either Graveyard and a monster in hand to send.
- What it brings back: Pyramid Turtle; Spirit Reaper while Patrician of Darkness is face-up on the bot's field; then
  the strongest Level 4 or lower Zombie (Spirit Reaper last without Patrician).
- What it sends, in order: Ryu Kokki, Vampire Lord, Patrician of Darkness (Book of Life and Il Blud bring them back);
  then the lowest-ATK monster (Level 4s are expendable); Il Blud last.

**Book of Life**

- What it revives, in order: Ryu Kokki, Vampire Lord, Patrician of Darkness, Zombie Master, Regenerating Mummy,
  Pyramid Turtle, Il Blud. Its banish and its timing are the card rules'.

**Goblin Zombie**

- Its search: Zombie Master, unless one is already in hand; then Spirit Reaper.

**Spirit Reaper**

- Always Set, never Normal Summoned face-up.

**Patrician of Darkness**

- When the bot picks the target of the opponent's attack: a face-up Spirit Reaper, then Pyramid Turtle, then the
  Defense Position monster with the highest DEF, then the lowest-ATK monster; Patrician himself last.

**Card of Safe Return**

- Left to the card rules (no change in the plan).

## Claude's calls

1. Zombie Master is used whenever it has a target and a cost, even when the only monster in hand is a Level 4: Theo's
   "quite expendable" note.
2. The bot doesn't know which monster is attacking when Patrician asks it, so the pick doesn't depend on the attacker.

## Results

Same seeds, 400 paired duels each, Zombies without the plan vs with it (Mage Power and United We Stand counted in
both; opponents with their plans where they have one):

| Opponent | Without | With |
|---|---|---|
| demise-koa | 31.3% | 34.3% |
| fiends | 56.8% | 61.5% |
| masked-beast | 59.5% | 64.3% |
| monarchs | 22.0% | 25.8% |
| skill-drain | 36.3% | 36.8% |
| harpies | 48.8% | 52.0% |
| crystal-beasts | 56.0% | 58.3% |
| legendary-ocean (no plan) | 31.3% | 32.5% |

Ahead against all eight, +0.5 to +4.8 points; each alone is inside the noise (about ±5 at 400 duels), all eight
together are not. Branch-point test, Zombies mirror, 200 duels with the plan: the search's pick right 54% (53% before);
"battle -> activate United We Stand" went from +10 to -2 with the equip fix (bot-card-rules.md, YGO-197).

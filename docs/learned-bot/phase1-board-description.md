# Learned bot, Phase 1: describing the board (YGO-232)

Phase 1 of the learned search bot (design doc "Learned search bot: design", Phased plan). It turns a board into the
numbers the model reads, and writes them out with how each duel ended: the training data Phase 2 trains on. Nothing
here changes how any bot plays.

## What was built

| Part | Where | What it does |
|---|---|---|
| Target-protection tags | `tools/card_tags.py` → `card-tags.jsonl` (`protect`), `CardTags.Protection` | How a monster answers being targeted: `untargetable`, `negates-targeting` (Coelacanth, the Archfiends' die rolls), `destroyed-when-targeted` (Spirit Reaper), `grants-untargetable` (Lord of D.). With the cards it answers (`types`), a die's `chance` and a `cost` |
| Card description | `bot/CardKinds.java` | Every card as 41 numbers from its kind, printed stats, tags and protection, so a card the model never saw is never a blank |
| Unseen pool | `bot/UnseenPool.java` | The opponent's decklist minus every card the bot has seen; exact odds that their hidden cards hold a kind of card |
| Board description | `bot/BoardFeatures.java` | A board from one seat as 597 named numbers |
| Training-data writer | `bot/PositionWriter.java`; `duelSim positions=`, `humanDuels positions=` | Sampled positions with the duel's result |

## The numbers

`BoardFeatures.names()` lists them in order; each data file's `.json` header repeats the list.

- **The duel (20):** LP each side and the difference, the turn, whose turn and who went first, the phase, whether the
  Normal Summon is used, the chain, hand, deck and Extra Deck counts.
- **The zones (10 × 49):** for each side and zone (monsters, Spells and Traps, hand, Graveyard, banished), the
  number of cards, how many of them are hidden, the sum of their card descriptions, their current ATK and DEF,
  face-up and Attack Position counts, and the highest ATK and DEF. The opponent's hand counts only the cards the bot
  was shown; their face-down cards count only when the bot remembers them (it saw them face-up, or a card showed them).
- **What could be hidden (60):** the size of their unseen pool (Spells and Traps, monsters, Extra Deck); their Set
  Spells and Traps, Set monsters and unknown hand cards; and for each of 13 kinds of card (stops an attack, answers a
  summon, wipes the board, removal, Spell/Trap removal, negates, burns, special summons, draws or searches, takes
  control, battle tricks, hand disruption, LP gain) how many are unseen and the chance at least one is among their
  Set Spells and Traps, their Set monsters and their unknown hand.
- **The seat's own deck (18):** what's left in it, unordered: size, share of monsters, mean and highest ATK, and the
  share of each kind.
- **Today's judge (9):** the terms `Values` already computes: both fields' value, the opponent's threat, lethal next
  turn, damage next turn, what their attacks would cost, what the seat's attacks would gain.

Values are scaled to roughly 0 to 1 (LP and ATK by 8000 and 3000, counts by a typical maximum); the trainer
standardizes them anyway. Some numbers are constant in a given run (the seat's own cards are never hidden, and the
writer's positions are always the seat's own Main Phase); the model ignores them.

## Fair information

The description uses what a person at the table knows: its own decklist, unordered; the opponent's decklist, Main
and Extra Deck, as they entered the duel (Theo's decision for the learned bot); every card shown so far; counts. It
keeps its memory of the duel from the boards its seat was shown, as the bot does (`Memory`).

`NoPeekingEngineTest` plays the same visible position with the opponent's Set card, hand and deck order swapped
between three variants (same decklist) and checks the numbers are identical; a control moves one card where the
bot can see it and checks they change. The second no-peeking test, for whole search decisions, belongs to Phase 3.

## Writing training data

```
cd backend
./gradlew :duel-service:duelSim --args="a.ydk b.ydk duels=2000 paired=true planA=<id> planB=<id> positions=<dir>/run1 sample=5"
./gradlew :duel-service:humanDuels --args="in=<unzipped admin export> out=<dir>/logs positions=<dir>/people"
```

Each run writes `<file>.f32` (rows of little-endian float32: `duel, player, turn, label`, then the 597 numbers) and
`<file>.json` (names, width, row count). In Python: `np.fromfile(path, "<f4").reshape(-1, width)`. The label is 1 for
a win, 0 for a loss, 0.5 for a draw, for the row's player; unfinished duels write nothing. Hold out whole duels (the
`duel` column), never single rows.

- **Which positions:** the decisions the learned bot will search: a seat's own Main Phase, no chain, two or more
  options. `duelSim` keeps about one in `sample` (5 by default), chosen by the duel's seed, so a run writes the same
  rows every time. `humanDuels` keeps all of them (`sample=1`), both seats, the person's included.
- **Size and speed:** 200 duels of Demise against Legendary Ocean wrote 1,247 rows in about the time the duels take
  alone (1.9 s against 1.8 s). Generation 0's 200,000 duels would write about 1.25 million rows, 3 GB; Phase 2 can
  raise `sample` or store half-precision floats.
- **People's duels:** the 21 duels of 2026-12-18 give 796 rows. Keep every file written from them out of the
  repository.

## Left for Phase 2

- The generation-0 mix (random pool decks, every bot deck, the Gauntlet decks) as one command.
- The Python trainer: the logistic baseline, then the network, judged against `Values` on held-out duels (gate G1).
- The optional hand-written rule for protected cards (target something else) is still on the board
  (`target-protection`); the model now sees the protection either way.

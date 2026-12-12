# Search bot spike (YGO-165)

**Question:** can the bot pick better Main Phase plays by trying them in the real engine and scoring the results, instead of
hand-written rules about when each card family is worth using? (From a review of an outside "goal-driven bot" design on
2026-12-11. We kept the card tags, family rules, `Values` and `LayeredBot`, and tried search as an experiment.)

**Answer, so far:** the machinery works and is fast enough, but the search is only as good as its score. With `Values`
as the score, it wins about 54% against the generic bot on the saved decks and 49% on random decks. That's not enough to
replace the rules.

## How it works

`bot/SearchBot.java`, bot profile `search` (simulations only: outside `BotDuel` it plays as the generic bot).

- **When:** the bot's own Main Phase 1 or 2, no chain going, two or more options. Every other prompt goes to the generic
  bot (with the deck's game plan).
- **The copy:** the real duel, replayed from its spec and every answer sent so far. The engine gives the same duel for
  the same answers, so the copy is exact (counters, once-per-turn effects, equips, the turn). A spec with cards placed
  could not do this: it always starts at turn 1, without any of those.
- **A try:** one option, then a fresh generic bot plays the rest of the Main Phase. Every option is scored at the same
  point: the start of the Battle Phase (from Main Phase 1) or the end of the turn.
- **No peeking:** the copy holds the opponent's real hand and Set cards, so in the copy the opponent is `PassiveBot`
  (never chains or activates) and a try stops before any attack or the next turn. What can still leak: a coin or die
  result, and the bot's own next cards when a try draws them (Pot of Greed) and then plays them.
- **Score:** `Values`' units. The bot's field minus the opponent's (theirs with their threat), 1000 per card in the bot's
  hand, the LP difference, the expected battle gain in Main Phase 1, and losing if the opponent has lethal next turn.
- **Override:** only when an option scores more than a card (1000) better than the generic bot's own pick.

## Results

200 duels per row, search vs generic with the same deck and the same game plan, same seeds. **First score:** battle gain
this turn only. **Second score** (Theo asked for a pass at the score before deciding anything): the opponent's reply
next turn subtracted (`Values.attacksCost` on their surviving monsters), and each of their Set Spells/Traps taken to
stop one attack. **Third score** (one more round, Theo): the opponent's cards' threat frozen as it stood when the
decision began. Live threat is measured against the bot's board, so an attack lock (Prickle Fairy) grew by every
monster the bot summoned, and the search talked it out of its Tribute Summons.

| Deck | First score | Second score | Third score |
|---|---|---|---|
| Monarchs | 42.5% | 44.5% | 44.0% |
| Fiends | 59.0% | 51.5% | 51.5% |
| Masked Beast | 54.0% | 52.0% | 52.0% |
| Skill Drain | 64.5% | 59.5% | 59.5% |
| Demise | 62.5% | 64.0% | 65.5% |
| gauntlet-player-10 | 53.0% | 53.5% | 54.0% |
| gauntlet-player-19 | 44.5% | 40.0% | 47.5% |
| gauntlet-player-20 | 53.0% | 53.0% | 58.0% |
| **All saved decks** | **54.1%** (866 of 1600) | **52.3%** (836 of 1600) | **54.0%** (864 of 1600) |
| Random 40-card pool decks, each pair twice with bots swapped | 49.0% | 49.0% | 50.0% |

A 95% interval on 200 duels is about ±7 points, so no single deck moved beyond noise. About 150 ms per decision, 7-17% of
picks changed, and no copy was ever out of step with the real duel. The very first version, which scored each action
alone with no margin, lost 7 of 8.

## What the overrides show

From traces (`./gradlew :duel-service:duelSim -PsearchTrace --args="... botA=search"` prints every override):

- **The Graveyard is worth nothing to `Values`.** Foolish Burial and similar cards look like a lost card. The margin
  protects them now, but any play whose value is in the Graveyard (setting up Monster Reborn, Monarch fodder) is
  invisible to the score.
- **Battle gain is counted as certain.** The score doesn't fear Set cards, so it trades Soul Exchange (no Battle Phase)
  for an attack the rules would have skipped. Monarchs lose the most: their plan is built on Soul Exchange and
  Tributes.
- **It argues with decided rules.** Where `Values` disagrees with a rule Theo made (Instant Fusion only as a Tribute),
  the search sides with `Values`.

**After the second score:** the overrides it was aimed at dropped (Gravekeeper's Spy face-up: 21 to 12 in 60 duels;
gauntlet-player-19 going to battle where the rules ended the turn: gone), and new ones took their place. It now skips
Tribute Summons the rules make (Cosmo Queen, Dark Driceratops, Voltanis: 60 of gauntlet-player-19's overrides). The likely
cause: inside a try, a fresh generic bot picks the Tributes without the summon plan the real bot worked out. Meanwhile
the reply term makes giving up two monsters look expensive. Each fix to the score moves the disagreement somewhere else.

**After the third score:** the Tribute Summon overrides went away and gauntlet-player-19 recovered (40% to 47.5%), but
the total is back where the first score was (54.0%), and random decks are exactly even. Monarchs stay the worst (44%):
most of their overrides go against their game plan's rules (Set Gravekeeper's Spy, use Soul Exchange, Instant Fusion
only as a Tribute), which the search overrides whenever the score disagrees.

## Recommendation

Don't put it in front of players. The engine part (exact copies, about 150 ms a decision) is solid and reusable. The
weak part is the score: the summon rules, the attack-trap rules and the deck plans already weigh these trade-offs with
more context than one number can, and a generic score keeps relearning them worse.

Worth keeping:
1. **As a misplay finder.** Its overrides are the places where the rules and the score disagree. In the decks where it
   wins (Demise, Skill Drain), reviewing the traces like the practice-duel notes (YGO-162) could turn up new rules.
2. **For a narrower search later:** one where the rules propose the plays and the search only checks something the
   rules can't, like whether a line is lethal. Never overriding a game plan's own picks would be part of it (Monarchs).

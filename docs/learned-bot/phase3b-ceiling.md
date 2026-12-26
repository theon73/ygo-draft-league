# Learned bot, Phase 3b: how much better could the bot choose? (YGO-262)

> **Where the code is.** This write-up is kept on `main` as the reasoning behind the hard bot (YGO-263). The
> experiment's code (YGO-234's learned search, `RolloutJudge`, `learnBranches`, `tools/learned_bot/play_model.py`) is
> parked unmerged on the branches `ygo-234-learned-search` and `ygo-262-learned-play-model`, not on `main`: the
> commands under "Rerun" work only there. See "Afterwards" at the end for what came of it.

An overnight experiment (26 December 2026) after YGO-234's learned search failed its gates. Three questions:

1. Why do people beat the bot? (36 new people's duels, 24 to 26 December, before any change.)
2. How much would the bot gain if it chose better among the options it already has? (A ceiling: each option judged by
   playing it out to the end.)
3. Does a judge that knows the play itself, not only the board it leads to, choose better than YGO-234's model?

**Results.**

1. Half of the bot's losses to people were misplays (11 of 23), and most of those (7) came from one blind spot:
   acting on an opponent's card without weighing what it does back (Pyramid Turtle, Reflect Bounder, Ordeal of a
   Traveler). YGO-261 fixes the first two kinds; 4 of the 7 deciding moments now go the other way.
2. Choosing better is worth a lot. Judged by 12 playouts each, changing only 4.6% of its decisions, the bot beats
   today's bot **65.1%** of paired random-deck duels (95% CI 62.1 to 68.1%). That judge peeks at the opponent's
   hand; with the hand hidden it still wins **58.5%** (CI 55.6 to 61.4%), and with the Set cards hidden too, as a fair
   bot would play, **56.0%** (CI 52.5 to 59.5%). With the Monarchs plan against Zombies it wins 93.5%, where today's bot wins 70.5% on the same seeds.
3. No board judge can find those decisions. Tonight's play-aware judge orders 63.4% of pairs as the playouts did,
   against 64.0% for YGO-234's model, and like it, its overrides of the rules' pick are right about half the time.
   Half the training data scores the same, so more data won't fix it.

**So the way to a stronger decision-maker is playing options out (search), not judging boards (a model).** Seeing the
opponent's hand is worth about 6.5 of the 15 points and their Set cards about 2.5 more; a judge that sees neither
still wins 56%, a real but modest gain on random decks. Four playouts in place of twelve keep
most of the gain (Monarchs: 89.0% against 93.5%) at 1.6 s a decision. The learned-judge line (YGO-233, 234, 262)
stops here; see "What next".

## 1. Why people beat the bot

Five people played the bot: FLYINGMANTA (14 duels), podz2234, whose Zombie deck has Pyramid Turtle (11), Khuf (8),
Lemon (2) and John Joe (1). Of the 29 that finished, people won 23 and the bot 6. Each loss was sorted the way
Phase 0 sorted Owen's (phase0-why-people-win.md): what mostly decided it. A misplay counts only where a clearly
better option was on the bot's list, using only what the bot could know.

| Primary cause | Losses | Duels |
|---|---|---|
| Bot misplay | 11 | 13, 14, 15, 16, 17, 22, 24, 26, 27, 28, 32 |
| Deck gap (a weaker or bricked list, outdrawn) | 10 | 4, 5, 7, 10, 11, 20, 21, 23, 25, 30 |
| Hidden card it couldn't play around | 2 | 12, 34 |

**The biggest single kind of misplay is acting on an opponent's card without weighing what that card does back.**
It decided 7 of the 11 misplay losses:

| Duel | What the bot did | What came of it | With YGO-261 |
|---|---|---|---|
| 28 | Gravekeeper's Spy traded with a face-up Pyramid Turtle | Ryu Kokki from the deck hit for 2400 next turn | Main Phase 2 |
| 32 | Insect Knight hit Pyramid Turtle for 700 | Ryu Kokki came out, killed Insect Knight and dealt 2400 of the lethal | Main Phase 2 |
| 27 | Mother Grizzly hit Pyramid Turtle for 900 | Ryu Kokki came out; next turn's damage was lethal by 100 | still attacks (below) |
| 26 | Giga Gagagigo attacked a Turtle | Patrician of Darkness came out, chose the second Giga's target (Zoma the Spirit, 2450 back) and took over the board | still attacks (two attackers beat the guess) |
| 13 | Mobius attacked Reflect Bounder: 700 dealt, 2400 taken | more than the margin the bot lost by | attacks a Crystal Beast |
| 14 | Giga Gagagigo attacked Reflect Bounder: 2650 taken, when Amethyst Cat was a free 1450 | lost on the last turn | attacks Amethyst Cat |
| 24 | Attacked into a face-up Ordeal of a Traveler four times, always calling Monster when the one card in hand had been shown to be a Trap | every attacker bounced, nothing left to block | not fixed (idea `ordeal-guess`) |

"With YGO-261" is checked, not guessed: `humanDuels check=true` replays each duel and asks the new bot at every real
decision. In duel 27 the new bot still attacks: it has seen no Ryu Kokki yet, so it guesses a 2000 ATK replacement,
and 900 damage plus the Turtle beats that. A person who knows Zombie decks expects Ryu Kokki; the bot would need the
format's card pool to guess the same.

The other misplays that decided duels are the kind Phase 0 found too: **a card left unused when it was the answer**
(Shrink in 15 and 16, Fires of Doomsday in 22, Cursed Seal in 14) and a missed lethal (17). Phase 0 found the same
blind spot with Owen's Coelacanth (three targeted cards wasted on it).

## 2. YGO-234's open question: 57.5% in playouts, 51.3% in the branch-point test

YGO-234 left one thing unexplained: the learned search's overrides did better in the shuffled playouts (57.5%) than
in the branch-point test with the decks as dealt (51.3%). It is not a measurement fault. The two tests drew their
decisions from different decks:

- the paired playouts came from the training mix (`TrainingDuels`): 40% drafted Gauntlet decks, 20% random decks
  from the pool, 40% the pre-made bot decks;
- the branch-point test ran three Gauntlet decks, the ten bot decks and random decks, so most of its decisions came
  from bot decks and random decks (Monarchs, Zombies and random decks alone gave 2,539 of its 4,767).

By group, from YGO-234's own table: Gauntlet decks 65.4% right (553 to 292), bot decks 49.3% (1,457 to 1,497),
random decks 45.0% (436 to 532). Weighted 40/20/40 like the training mix: 54.9%, most of the way to 57.5%; the rest
is within the playouts' noise. So the learned search helped in drafted decks and hurt in pre-made and random ones,
and each test reported a different mix of the two.

## 3. The ceiling: a judge that knows how each option turns out

To ask how much better choosing could be at all, before building another model: the learned search's decisions,
with each candidate judged not by a model but by playing it out to the end of the duel, 12 times, by today's bots
(`RolloutJudge`, duelSim `rollouts=12 rmargin=0.125`). The candidates are the learned search's (the rules' pick and
the best others by the quick score, up to 6), plus going to battle and ending the turn, which a playout to the end
can judge. A candidate replaces the rules' pick when its share of playouts won is more than 12.5 points higher
(more than one playout in eight). Playout `r` shuffles both decks `r` times, so every candidate of one decision
draws the same cards in its `r`th playout.

It is a ceiling, not a bot for people, on three counts: a decision takes about 5 seconds; its playouts know the
opponent's real hand and Set cards; and they play the opponent with the same rules bot it really is (against a person,
that guess is wrong). Three runs take some of that away: hiding the hand, hiding the Set cards as well (`rhideSets=true`,
`EngineDuel.redealSetCards`: each Set Spell or Trap trades places with a Spell or Trap of the deck, each face-down
monster with a monster), and 4 playouts in place of 12. `rhide=true` (`EngineDuel.redealHand`) takes away the hand: each playout deals the opponent a
different hand from their own deck, each hand card trading places with a random card of it. It still sees Set cards
and knows the deck's contents (allowed for a searching bot).

| Run | Duels (paired) | Today's bot is beaten | Decisions changed | Decision time, median (95th) |
|---|---|---|---|---|
| Random decks from the March 2008 pool, peeking | 500 | **65.1%** (CI 62.1 to 68.1%); pairs: both 77, split 170, neither 3 | 491 of 10,781 (4.6%) | 4.9 s (11.9 s) |
| The same, hand hidden (`rhide=true`) | 400 | **58.5%** (CI 55.6 to 61.4%); pairs: both 37, split 159, neither 4 | 407 of 8,507 (4.8%) | 4.9 s (11.3 s) |
| The same, hand and Set cards hidden (`rhide=true rhideSets=true`) | 300 | **56.0%** (CI 52.5 to 59.5%); pairs: both 24, split 120, neither 6 | 327 of 6,239 (5.2%) | 4.9 s (9.3 s) |
| Monarchs against Zombies, peeking, 4 playouts (`rollouts=4 rmargin=0.25`) | 200 | **89.0%** (CI 84.3 to 93.7%) | 269 of 5,168 (5.2%) | 1.6 s (3.0 s) |
| Monarchs (plan) against Zombies (plan), peeking | 200 | **93.5%** (CI 90.2 to 96.8%) where today's bot wins 70.5% (64.3 to 76.7%) on the same seeds; pairs lost both ways 8 → 0 | 549 of 5,018 (10.9%) | 4.9 s (9.6 s) |

What it changed (random decks, peeking), by the kind of the rules' pick and the judge's:

| Change | Count |
|---|---|
| Set a monster → summon one | 76 |
| Summon one monster → summon another | 70 |
| Summon → Set | 47 |
| Set → activate a card | 29 |
| Summon → go to battle | 23 |
| Set → end the turn | 20 |
| Activate → summon, summon → activate | 20, 20 |
| Others (17 kinds) | 186 |

They are everyday choices, not one kind of mistake, and they come early: 215 of the 491 in turns 1 to 4. Examples:
turn 1, the rules summon Volcanic Rocket (8% of playouts won) where Batteryman AA wins 25%; turn 11, the rules Set
Masked Sorcerer (58%) where summoning it wins 83%.

## 4. The play-aware judge

YGO-234 found the model's shape was the limit: one number per board, and two candidates from one position often lead
to boards it can't tell apart. The play-aware judge reads three things: the board the search scores (as before), what
changed since the decision (that board less the board the decision was made on: the card that left the hand, the Set
card for next turn), and the play itself (its kind, and the card's printed description). It is trained on new paired
playouts (`learnBranches duels=3000 sample=10 rollouts=4`: 10,307 decisions, 44,664 candidates, each played out 4
times) to order each decision's candidates as their playouts did (`tools/learned_bot/play_model.py`), and tested on
550 duels held out whole.

| Judge | Pairs ordered as the playouts (held out) | Overrides of the rules' pick: better / worse |
|---|---|---|
| YGO-234's model (tcg-2008-03) | 64.0% | 101 / 100 |
| Board only, linear | 62.8% | 77 / 84 |
| Board only, network (64 hidden) | 60.6% | 73 / 86 |
| Board + change + play, linear | 63.4% | 62 / 60 |
| Board + change + play, network | 62.7% | 66 / 77 |
| Change + play, no board, linear | 62.6% | 59 / 67 |
| Change + play, no board, network | 63.0% | 83 / 79 |

With half the training duels (`--train-share 0.5`) the same judges score 61.5 to 64.1%: no learning curve. By kind of
duel the best (board + change + play, linear) is 60.6% on random decks (today's model 64.0%), 63.6% on Gauntlet decks
(64.9%) and 65.1% on bot decks (62.3%).

**Why no judge does better: most decisions don't matter, and the ones that do are rare and noisy.** In this data:

- in 68% of decisions every candidate's 4 playouts came out the same: whichever the bot picks, the playouts can't
  tell;
- in only 12% did any candidate do better than the rules' pick, even with hindsight (the best of several noisy
  estimates, so fewer in truth);
- when two halves of the playouts (2 each) aren't tied, they order a pair alike 82% of the time, the same as
  YGO-234 found.

A judge that looks at the board has to find the 1 decision in 10 where the choice matters, from labels this noisy,
and none does. The ceiling finds them because it plays each one out at the moment, 12 times.

## What next

- **Keep the people's-duel review loop.** One night's review of 36 duels found a blind spot that decided 7 losses and
  fixed most of it (YGO-261). Next fixes from it, each one small: the format's card pool for what a floater brings
  (duel 27); call what it has seen (`ordeal-guess`, duel 24); use the answer it holds (Shrink, duels 15 and 16).
- **If a stronger bot is wanted, it's search: a playout bot.** Seeing neither the hand nor the Set cards it still
  beat today's bot (56.0% on random decks), and 4 playouts kept most of the gain at 1.6 s a decision (Monarchs,
  peeking). Knowing the opponent's decklist is allowed for a searching bot (Theo, 17 December), so that run is as fair
  as the bot is allowed to be. The playouts play the opponent as today's bot, which a person isn't, so only people's duels can say how
  much of the gain is real. Plan: one ticket measures the fair version on the bot decks people play and at 4 playouts
  (gate: 55% or more against today's bot at 2 s a decision); then people try it as a "hard" opponent, compared by the people's-duel review.
- **Stop the learned judge.** YGO-234's branch stays unmerged; its tools (paired playouts, branchBench) stay useful
  for measuring a search bot.

## Rerun

```
# the ceiling (exp worktree, about 2.5 h on 7 threads)
./gradlew :duel-service:duelSim --args="pool=pools/tcg-2008-03-01.tsv botA=learned duels=500 paired=true threads=7 rollouts=12 rmargin=0.125 seed=9001 overrides=<file.jsonl>"
# hand hidden: add rhide=true; Set cards hidden too: add rhide=true rhideSets=true
# play-aware judge data (about 70 min on 3 threads) and the judge
./gradlew :duel-service:learnBranches --args="duels=3000 first=0 sample=10 rollouts=4 threads=3 out=<dir>/branches-a"
OMP_NUM_THREADS=1 python3 -I tools/learned_bot/play_model.py <dir>/branches-a --report <file.md>
```

Run `play_model.py` with one numpy thread (`OMP_NUM_THREADS=1` and its kin) while duels run: its threads spin
against the duel threads and a two-minute run takes hours.

## Afterwards (26 December 2026)

Theo read the report and chose the first two "What next" items; the third (stop the learned judge) stands.

- **The small fixes**, in YGO-261: every bot now knows the opponent's decklist (never its order or hand; Theo,
  26 December), so a floater's replacement is guessed from their deck (duel 27's Ryu Kokki); Ordeal of a Traveler's
  type call weighs the hand cards it knows and their decklist (duel 24); a battle trick counts the bot's own
  face-down defender (Shrink, duels 15 and 16). Rule 27 in `docs/bot-card-rules.md`.
- **The playout bot as an opt-in "hard bot"**, in YGO-263 (`HardBot`, profile `hard`): the ceiling's judge made fair
  (decks reshuffled, the opponent's hand and Set cards dealt anew from their deck, keeping the cards the bot knows),
  4 playouts per option, up to 6 options, a quarter's margin, 4 s per decision on a shared pool of up to 4 threads.
  Monarchs vs Zombies, 100 paired duels (seed 4242): 80% against today's bot's 70% on the same seeds; a decision took
  a median 0.65 s, 95th percentile 1.0 s. People opt in to it in the practice lobby and on a Gauntlet's bot panel;
  how it fares against people is for the people's-duel review to say.
- **YGO-234 and YGO-262 are parked**, not to be merged. The engine helpers the hard bot needed (the deck reshuffle and
  the re-deals) were moved to `main` with it.

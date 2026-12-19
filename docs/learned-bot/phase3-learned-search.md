# Learned bot, Phase 3: the learned search (YGO-234)

Phase 3 of the learned search bot (design doc "Learned search bot: design", Phased plan): the `learned` bot profile,
which tries the rules bot's best few candidates in a copy of the duel and lets the Phase 2 model judge where each
ends, and gates G2 to G4.

**Result: G2 and G3 fail; G4 passes.** The learned search is about as strong as the rules bot it starts from (50.7%
paired, gate 55%), and its overrides are right 51% of the time in branchBench (gate 60%). The model learned habits of
the rules bot's games as if they won games. A retrain on paired playouts (below) did not fix it. Phase 3 stops here:
the `learned` profile stays in simulations only, not on the site, and the paired-playout tools stay for the next
model. Next step: a model that judges the choice itself, not only the board it leads to (end of this doc).

## What was built

- **Profile `learned`** (`Bots.learned`, `bot/LearnedSearch.java`): at the bot's own Main Phase prompts with two or
  more options and no chain, the rules answer first, always. Up to K = 6 candidates are tried: the rules' pick, then
  the others by a quick one-step guess (`LearnedSearch.prior`: battle, then Special Summons and Normal Summons by
  ATK, activations, Sets). Each is answered in a copy of the duel (`SearchBot.replay`), played on by a fresh rules
  bot to the next quiet board (below), described from the bot's seat with the real duel's memory
  (`BoardFeatures.describeTry`) and scored by the model (`bot/learned/tcg-2008-03.json`). A candidate replaces the
  rules' pick only when its chance is more than 3 points higher, 10 when it breaks a deck-plan rule. Decided card
  rules are hard: a candidate one of them forbids is never tried (`GenericBot.hardRule`). If the 1 s budget runs out,
  the rules' pick stands.
- **Settings** (`LearnedSearch.Settings`): `k`, `margin`, `planMargin`, `budget`, `model`, on `duelSim`,
  `branchBench` and `humanDuels`. Live: 6, 0.03, 0.10, 1000 ms, `tcg-2008-03`; `Settings.training()` sets the plan
  margin equal to the margin (3 points), for the training duels of generation 1.
- **Plans weighted, not hard** (`bot/PlanWatch.java`): wraps the plan's layer and records, at each Main Phase prompt,
  whether the plan picked, narrowed the options or passed. A candidate the plan ruled out "breaks the plan".
- **The opponent inside a try** (`bot/FaceUpOnly.java`) answers only with face-up cards and with cards that just
  left the field (their leave-the-field triggers); a Set card never acts, since the bot can't know what it is.
- **A try stops before anything the bot couldn't know** (`engine/Reveals.java`): a draw, a coin, a die, a random
  pick, a deck turned over, a card shown to the bot's seat, the opponent's face-down card turned up, a hidden card
  moving somewhere visible. A search of the bot's own deck is not a reveal (it knows its decklist).
- **Replays and reports:** each decision is a `LearnedSearch.Decision` (candidates, their chances, which is the
  rules' pick, which breaks the plan, why a try stopped). `duelSim overrides=<file.jsonl>` writes the overrides;
  `humanDuels checkBot=learned` adds "the learned search changed the rules' pick: summon Sangan 61%, set Sangan 54%
  (rules)" to the replay notes; `-PlearnedTrace` prints every decision.
- **Tests:** `RevealsTest`, `LearnedSearchTest` (plan watch, face-up-only opponent, settings, summaries),
  `LearnedSearchEngineTest` (a try stops before Pot of Greed's draw; whole duels explain every decision) and the
  second no-peeking test, `LearnedNoPeekingEngineTest`: the same visible position with different hidden cards gives
  every candidate the same chance, and a shown card changes them.

## Technical calls

Recorded here as the brief asks; none changes a gameplay rule.

1. **Where a try is scored.** The model's chance for a board means "the chance of winning if the rules bot plays on
   from here": it was trained on the rules bot's own quiet Main Phase positions. So a try is played on by the rules
   bot until the next quiet board (the bot's Main Phase, empty chain) at which the rules choose to battle or end the
   turn, and that board is scored. Scoring mid-chain or in the Battle Phase puts the model on boards it never saw
   (inputs constant in training kept their random starting weights).
2. **Battle and end the turn are judged only as the rules' own pick.** The first version tried "go to battle" and
   "end turn" as candidates and relabelled the phase. The model then valued the board as if the rules would still
   make their next play, so passing looked as good as playing: Monarchs fell to 28%, random decks to 47%. Now, when
   battle or end is the rules' pick, it is scored on the board as it stands; otherwise it is not tried. That took
   Monarchs to 40% and random decks to 51.5%.
3. **A try cut short is not comparable.** When a reveal stops a try before the rules reach a quiet board where they
   battle or end, its chance is not compared with the others; if it is the rules' own pick, the decision is left
   to the rules (an "unscorable" decision).
4. **K is filled by a quick guess,** not by the model: a one-step score would need a copy per option, the cost the
   tries already pay.
5. **The bot's decklist counts the cards placed by a test** (`BoardFeatures.forSeat`), so a test position with
   placed cards describes "cards still to come" the way a real duel does. Real duels place none.

## Gates

All with the live settings (K = 6, margin 3 points, 10 against a plan rule, 1 s budget).

### G4, speed: passes

From `duelSim` on 1,000 paired random-deck duels (20,103 decisions): decision median 78 ms, 95th 201 ms, 99th 306 ms,
max 738 ms, all under 1 s; a turn's decisions median 210 ms, max 3.5 s, all under 5 s. 3.2 tries per decision; the
search changed the rules' pick 10.0% of the time.

### G2, duelSim paired: fails

400 paired duels per bot deck (each with its plan) against the rules bot with the same deck and plan, 1,000 paired
random-deck duels. Needed: 55% overall, no deck under 48%.

| Deck | Learned wins |
|---|---|
| Crystal Beasts | 49.0% |
| Demise | 50.0% |
| Fiends | 52.3% |
| Gauntlet player 10 | 54.0% |
| Gauntlet player 19 | 51.5% |
| Gauntlet player 20 | 55.3% |
| Harpies | 53.3% |
| Legendary Ocean | 53.0% |
| Masked Beast | 51.2% |
| **Monarchs** | **41.5%** (under 48%) |
| Skill Drain | 48.3% |
| Zombies | 48.0% |
| Random decks | 51.1% |
| **Overall** | **50.7%** |

### G3, branchBench: fails

Where the learned search's pick and the rules' pick lead to different results (same seed, played out by the rules
bot), how often the learned pick was the winning one. Needed: 60%.

| Deck | Learned right | Rules right | Learned right % |
|---|---|---|---|
| Gauntlet player 10 | 107 | 38 | 73.8% |
| Gauntlet player 20 | 215 | 97 | 68.9% |
| Harpies | 197 | 112 | 63.8% |
| Legendary Ocean | 129 | 75 | 63.2% |
| Gauntlet player 19 | 231 | 157 | 59.5% |
| Crystal Beasts | 144 | 121 | 54.3% |
| Skill Drain | 109 | 108 | 50.2% |
| Demise | 47 | 48 | 49.5% |
| Masked Beast | 66 | 78 | 45.8% |
| Random decks | 436 | 532 | 45.0% |
| Zombies | 346 | 429 | 44.6% |
| Monarchs | 354 | 442 | 44.5% |
| Fiends | 65 | 84 | 43.6% |
| **All** | **2,446** | **2,321** | **51.3%** |

### People's duels (no gate, a check)

`humanDuels checkBot=learned` on the two exports (kept out of the repository): in Owen's 21 duels the search looked at
392 of the bot's decisions and overrode 90; in Theo's 26 duels (the bot won 14, Theo 11, one unfinished) it looked at
476 and overrode 49.

## Why it fails

The model was trained on the rules bot's own duels (Phase 2): from a board, did that player go on to win? That
teaches what goes with winning, not what causes it. The losing overrides are mostly "use a card now": end the turn →
activate, Set → activate, end → Set a spell. In the rules bot's games, a player who has cards to use is usually
ahead, so the model rates "a card was just used" as winning even when holding it was better. On random decks one
kind of override does help (Set → Normal Summon, +43 net in branchBench), which is why the gate results differ so
much by deck.

## Paired playouts (Theo's follow-up, 2026-12-18)

To teach cause instead of correlation: at a sampled decision, play every candidate out to the end of the duel, four
times each, with the rules bot on both sides, and train on which candidate did better from the same position with the
same cards to come.

- **`learnBranches`** (`bot/BranchData.java`): duels from the training mix (`TrainingDuels`) with the learned bot in
  collect mode (it plays the rules' pick and hands over its candidates at one decision in `sample`). Each candidate
  is rebuilt by replay, the decks reshuffled for playout r (`EngineDuel.reshuffleDecks`, so all candidates of one
  playout draw the same cards), the board described where the search would score it, then played to the end. One
  row per candidate and playout.
- **The reshuffle** runs `Duel.ShuffleDeck` as a script snippet (`Duel.runScript`); `ReshuffleEngineTest` checks the
  order changes, the cards and the hand don't, and the duel plays on.
- **`tools/learned_bot/branch_check.py`** measures the data (do two halves of the playouts agree?) and a model on
  it; **`tools/learned_bot/finetune.py`** retrains today's model on the pairs (which candidate did better, same
  decision and playout) plus the log loss on generation 0, holding out whole duels.

Run: a pilot of 2,600 duels (8,828 decisions) and a full run of 27,000 (93,685 decisions, 6.6 hours); one duel hung
in the native core (board item "engine-hang") and was left out.

**The data is good**: two halves of the playouts pick the same better candidate 82% of the time.
**The retrain is not.** On 10,490 held-out decisions:

| | Today's model | Retrained |
|---|---|---|
| Pairs of candidates ordered as the playouts did | 63.6% | 64.8% |
| Overrides (3 points) that did better, of decisive ones | 57.5% (347–257) | 58.4% (362–258) |
| Mean change per override | +2.0 points | +2.0 points |
| Log loss, generation 0 held out | 0.436 | 0.438 |
| Log loss, Owen's duels | 0.547 | 0.566 |
| Log loss, Theo's duels | 0.445 | 0.490 |

The best epoch was the first; more only got worse. A heavier pair weight, Values' score as an extra input, and a blend
of model and Values gave the same picture. Since the retrain was not clearly better, G3 was not rerun with it.

Two things this shows:

1. **The limit is the model's shape, not the amount of data.** The playouts can tell candidates apart (82%); a
   model that gives one number per board, from the fixed board description, gets 65% and barely moves on 250,000
   pairs. Two candidates from the same position often differ in what that description summarises away: which card is
   still in hand, what is Set for next turn.
2. **More rules-bot data pulls the model away from people's games:** its chances on both people's exports got worse.

One thing is unexplained: today's overrides do better in the shuffled playouts (57.5%) than in branchBench, where the
deck order stays as dealt (51.3%). Worth understanding before the next model is measured.

## What next

The `learned` profile stays a simulation-only tool (Theo, 2026-12-19: not on the site for now). A next phase would
change the model, not feed it more of the same: score the candidate action itself (the card, the kind of play)
beside the board, trained on these paired playouts. That is a change to the design doc and a ticket of its own.

## For Theo to confirm: the hard card rules

The search never tries a candidate one of these forbids (`GenericBot.hardRule`); every other card rule is soft and
can be overridden by the margin. They are Theo's earlier "never" calls whose payoff the search can't see within the
phase, or that gain nothing:

1. Cyber Valley's effect only answers an attack (rule 25).
2. A standing Trap stays Set for the opponent's turn (YGO-123).
3. A second copy of a Continuous card adds nothing (YGO-141).
4. Don't discard to search a card already in hand (YGO-195).

## Known gaps

- **Wipes into Set cards can't be judged.** A line that turns an opponent's Set card face-up (Heavy Storm, an attack
  on a Set monster, a Monarch's effect) stops at the reveal; if it stops before a quiet board, the line is not
  compared. That is the price of not peeking, and many of the "unscorable" decisions.
- **The rules finish every try.** A candidate is only as good as the rules' follow-up (design: "The rules cap the
  search").
- The model judges boards for the rules bot, not for itself (generation 0). Phase 4 (generation 1 on the learned
  bot's own duels) waits on a model that passes G2 and G3.

## Design suggestions still pending

The design doc has two suggestions nobody has accepted yet:

1. Export people's duels from a new admin page before Phase 0 (Phase 0 used a hand-made export instead).
2. The plan margin: 10 points live, 3 in training. The brief adopted it, and the code does it; the doc's text still
   needs the suggestion accepted.

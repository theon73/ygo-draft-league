# Learned bot, Phase 2: the first model (YGO-233)

Phase 2 of the learned search bot (design doc "Learned search bot: design", Phased plan): generation 0's training
data from today's rules bots, the first model trained on it, and gate G1: does it judge boards better than Values?

**G1 passes.** On duels it never saw, the network's chances are better than Values' (one fitted curve on the search
spike's score) on random decks and on bot decks, and honest: of the boards it calls 65 to 75%, 69% were won. The
model ships as `backend/duel-service/src/main/resources/bot/learned/tcg-2008-03.json` (0.5 MB), read by
`LearnedModel`. Nothing plays with it yet: that is Phase 3, the learned search.

## Generation 0

`./gradlew :duel-service:learnData --args="duels=200000 sample=10 out=<dir>/gen0"` (`bot/TrainingDuels.java`): today's
generic bot, with its game plan on a bot deck, in a fixed mix by duel number, in tens: four Gauntlet-style decks
against each other (the card-power run's dealing), two random pool decks against each other, and four with one of
the 12 bot decks in `src/spike/decks` against a Gauntlet deck, a random pool deck, another bot deck and a Gauntlet
deck. Every row records its kind of duel, both players' bot decks and the search spike's Values score of the board.

- 200,000 duels in about 36 minutes on 10 threads; one position in ten kept: 743,894 positions from 188,505 duels,
  1.8 GB.
- One duel never came back from the native core (board: `engine-hang`). The run was stopped by hand and its rows kept
  (about 400 positions in the last buffer were lost). `learnData` now leaves such a duel out after two minutes, names
  it, and finishes.

## Training

`python3 tools/learned_bot/train.py <dir>/gen0 --people <dir>/people --out model.json --report report.md` (numpy only).
Whole duels are held out: 80% to train (594,661 positions), 10% to stop training (74,676), 10% to test (74,557).

- **Values' curve:** p = sigmoid(0.2022 × score / 1000 − 0.4217), fitted on the training duels.
- **Logistic regression:** every number with one weight, by Newton's method; the penalty the validation duels liked
  best (L2 1).
- **The network:** two hidden layers of 128 (ReLU), Adam; best after 2 epochs (about 5 s each), then it starts
  learning the training duels by heart, so the early stop keeps epoch 2.

## Results on held-out duels

Log loss: lower is better; always saying 50% scores 0.693, a perfect judge 0. Brier in brackets (always 50%: 0.25).

### Held-out duels: log loss (lower is better), Brier, rows

| Set | Rows | Values' curve | Logistic | Network |
|---|---|---|---|---|
| all | 74557 | 0.5457 (0.1823) | 0.4607 (0.1495) | 0.4356 (0.1417) |
| random-pool | 16787 | 0.5484 (0.1833) | 0.4826 (0.1566) | 0.4716 (0.1543) |
| gauntlet | 31185 | 0.5603 (0.1877) | 0.5186 (0.1724) | 0.5022 (0.1670) |
| bot-deck | 26585 | 0.5268 (0.1753) | 0.3789 (0.1183) | 0.3347 (0.1042) |
| random decks (random pool + Gauntlet) | 47972 | 0.5561 (0.1862) | 0.5060 (0.1668) | 0.4915 (0.1625) |
| bot decks | 26585 | 0.5268 (0.1753) | 0.3789 (0.1183) | 0.3347 (0.1042) |

### Gate G1

- Better than Values' curve on random decks: yes
- Better than Values' curve on bot decks: yes
- Honest at 70%: of 5679 boards it calls 65-75%, 69.2% were won: yes
- **G1 passes**

### Calibration (held-out duels, network)

| Called | Boards | Mean call | Won |
|---|---|---|---|
| 0%-10% | 11133 | 4.2% | 5.9% |
| 10%-20% | 5781 | 14.7% | 18.3% |
| 20%-30% | 5168 | 25.0% | 29.3% |
| 30%-40% | 5266 | 35.1% | 38.5% |
| 40%-50% | 5385 | 45.1% | 47.1% |
| 50%-60% | 5644 | 55.0% | 57.7% |
| 60%-70% | 5685 | 65.0% | 65.1% |
| 70%-80% | 5885 | 75.2% | 74.4% |
| 80%-90% | 7504 | 85.3% | 84.5% |
| 90%-100% | 17106 | 96.4% | 95.6% |

### People's duels (not trained on)

| Seat | Rows | Values' curve | Logistic | Network |
|---|---|---|---|---|
| all | 796 | 0.5772 | 0.4880 | 0.5465 |

### Logistic regression: the 20 strongest inputs (per standard deviation)

| Input | Weight |
|---|---|
| own-deck.size | -1.866 |
| pool.size | +1.287 |
| pool.monsters | +0.981 |
| theirs.grave.monster | +0.922 |
| pool.spelltraps | +0.915 |
| mine.monsters.effect | +0.868 |
| theirs.grave.count | +0.805 |
| theirs.monsters.monster | +0.789 |
| theirs.monsters.count | +0.787 |
| mine.monsters.monster | -0.744 |
| mine.monsters.count | -0.743 |
| mine.grave.monster | -0.613 |
| mine.grave.count | -0.536 |
| mine.monsters.normal | +0.527 |
| values.mine | +0.502 |
| theirs.monsters.effect | -0.494 |
| deck.theirs | -0.474 |
| extra.mine | -0.468 |
| theirs.monsters.max-atk | -0.461 |
| values.theirs | -0.439 |


## Reading the results

- **Bot decks** gain most (0.335 against 0.527): the 12 decks come back again and again, so part of this is the model
  learning those decks. Useful for the bots that play them, but not general skill.
- **Random pool and Gauntlet decks** are the general test: 0.492 against 0.556. That is the gain G1 asked for.
- **Calibration** is honest from 40% up and a little hopeful at the bottom (it calls 4%, those boards win 6%).
- **People's duels** (Owen's 21, 796 positions, not trained on): the network beats Values' curve (0.547 against
  0.577), but the plain logistic regression does better still (0.488). People play differently from the bots the
  model learned from; 21 duels is a small check, so this is a warning sign to watch, not a result. The design's answer
  is to weight people's duels up in later generations.
- **The logistic weights** above are hard to read one by one: many inputs move together (a card count and its "monster"
  count), so their weights share the effect. The deck and pool sizes standing first say mostly "how far into the duel".

## Left for Phase 3

The learned search: at the bot's Main Phase decisions, try each candidate in a copy of the duel and keep the one the
model gives the best chance (gates G2 to G4: wins 55% or more against today's bot, right 60% or more in the
branch-point test, a decision under 1 s).

# Bot development: how the bots decide and how we improve them

The goal: bots that play well for the league's players, first the Gauntlet bot decks, then any deck, drafted ones
included. This page is the map. The details live in the documents it links to.

## How a bot decides

A bot answers every prompt the engine gives one seat (`bot/Bot.java`). The profiles (`bot/Bots.java`):

| Profile | What it is | Used for |
|---|---|---|
| `generic` | `GenericBot`: the card rules over the board's value | Every bot duel; the default |
| `generic` + a game plan | A deck's plan (`bot/plans/`) asked first, `GenericBot` for the rest (`LayeredBot`) | Bot decks that have a plan, picked on the Bot Decks page |
| `search` | `SearchBot`: tries its Main Phase options in a copy of the duel (YGO-165) | Simulations only, as a misplay finder |
| `hard` | `HardBot`: today's bot (with its plan), except that in its own Main Phase it plays up to 6 options out to the end of the duel 4 times each, in copies made fair (decks reshuffled, the opponent's hand and Set cards dealt anew from their deck), and plays the one that wins clearly more (YGO-263, from YGO-262's ceiling experiment). Going to battle is tried only with a monster that can attack, and going to battle or ending the turn in place of the rules' pick needs 16 fresh playouts a side to agree (YGO-264) | People opt in ("Hard bot" in the practice lobby and on a Gauntlet's bot panel); seconds a turn. Threads: `-Dhardbot.threads` (default up to 4), time per decision `-Dhardbot.budgetMillis` (4000). `duelSim botA=hard` measures it |
| `random`, `passive`, `generic-plain` | Level 0, a do-nothing opponent, the generic bot without card knowledge | Tests, hand tests, measuring what card knowledge is worth |

Inside the generic bot, in order of authority:

1. **The deck's game plan**, if it has one: the deck owner's own rules, written in `docs/deck-plans/<plan>.md` and
   built in `bot/plans/<Name>Plan.java`. They win over the general rules for that deck.
2. **The card rules** (`CardRules`, `CoverageRules`, `CoverageTier3`, `CoverageTier2`, `CoverageTier1`, `CardPowerRules`, `ExtraDeckRules`): about 26 rules over families of cards (board wipes, targeted
   removal, equips, revival, summon effects, floaters and so on), each decided with Theo and recorded in
   `docs/bot-card-rules.md`.
3. **Card tags** (`src/main/resources/bot/card-tags.jsonl`): what each card's effects do (actions, side, zone, scope,
   count, filters, costs), generated from the card scripts by `tools/card_tags.py`, with hand fixes in
   `pools/tag-overrides.jsonl`. The rules read cards through the tags, never by name, so they cover cards nobody
   wrote a rule for.
4. **The personality** (`Personality`, YGO-186): a few settings over the rules' fixed numbers (face-down attacks, LP
   margin, removal patience, bluffs); balanced by default. `docs/bot-personality.md`.
5. **The board's value** (`Values`): one currency. 1000 per card, a monster its stat in its position, Life Points one
   to one, a lethal hit counts as losing, plus each card's threat (what it would take next turn).
6. **The fallback** for anything no rule covers: use a card when the engine offers it (`pools/rule-coverage.md`
   lists the cards that still fall through to it).

Gameplay decisions (what a card is for, when to use it) are Theo's; how they're detected and built is recorded
beside each decision.

## The improvement loop

1. **Find a misplay.** Three sources:
   - *Practice duels:* Theo plays a bot with its hand revealed (site admins see it) and notes what looked wrong.
     Example: YGO-162 in `docs/bot-card-rules.md`.
   - *Coverage report:* the cards still on the "use it when offered" fallback, highest Gauntlet tier first
     (`botRuleCoverage`).
   - *Branch-point test:* the search bot watches duels between generic bots; every Main Phase where it would pick
     differently is played out both ways, and the changes are ranked by duels won (`branchBench`, YGO-166). It points
     at misplays with evidence; it doesn't decide anything.
2. **Look at the boards.** `branchBench show=<pattern>` prints the board of each decisive case; that's where the cause
   shows (YGO-166: a 2300 stuck in Defense Position with 0 DEF blocked every summon below 2300).
3. **Decide.** A rule for every deck goes in `docs/bot-card-rules.md`, a deck's own in its plan document. Theo decides
   gameplay, usually from a recommendation with the numbers.
4. **Build it with a test.** Unit tests build a board and check the answer (`SummonRulesTest`, `CardRulesTest`);
   engine tests play the real engine from a placed board (`BotMisplaysEngineTest`, `plans/*EngineTest`).
5. **Measure.** The same duels with the same seeds, before and after (`duelSim`), and the branch-point test again: a
   fixed misplay stops showing up as a decisive disagreement.
6. **Record** the rule, its numbers and the build notes in the documents above.

## Tools

All from `backend/`. Decks for simulations are `.ydk` files in `duel-service/src/spike/decks/`.

| Tool | Command | What it gives |
|---|---|---|
| Bot duels | `./gradlew :duel-service:duelSim --args="a.ydk b.ydk duels=400 planA=<id> planB=<id>"` | Win rate with a 95% interval; same seeds every run. `paired=true`: each seed twice, first player swapped. `botA=search`: the search bot; `-PsearchTrace` prints its changed picks. `positions=<file> sample=5` (YGO-232) writes training data for the learned bot (`docs/learned-bot/phase1-board-description.md`) |
| Branch-point test | `./gradlew :duel-service:branchBench --args="deck.ydk duels=1000 plan=<id> out=report.md show=<text>"` | Where the search bot's picks win or lose duels, ranked by kind and by card; `show=` prints the boards |
| Personality bench | `./gradlew :duel-service:personalityBench --args="duels=100 pool=pools/tcg-2008-03-01.tsv out=report.md"` | Each personality preset against the balanced bot, deck by deck, with 95% intervals (YGO-186, `docs/bot-personality.md`) |
| Pool check | `./gradlew :duel-service:poolCheck --args="pool=pools/tcg-2017-03-31.tsv duels=5000 ruleset=MR3 out=report.md"` | Random-deck bot duels from one card list: crashes (with seeds), refused answers by prompt, script errors, Special Summons by kind (YGO-187, `docs/newer-cards.md`), the cards the fallback used most (YGO-277: an order for card-rule work where the pool has no tiers) |
| Card power | `./gradlew :duel-service:cardPower --args="duels=200000 games=build/card-power/games.tsv out=report.md csv=cards.csv"` | Every Gauntlet card's win rate when drawn against its tier (YGO-207, `docs/card-power.md`); its "drawn, hardly ever played" list and the misplays among the "overrated" are leads for the card rules. `replay=<seed>` replays one duel |
| Why not played | `./gradlew :duel-service:whyNotPlayed --args="from=pools/card-power-2008.csv per=200 out=report.md"` | For the cards card power found drawn but hardly ever played: whether the engine offered them, and the bot's own reason for passing (YGO-207, `docs/card-power.md` "Drawn but never played"). `cards='Name;Name'` for named cards |
| Learned bot: training duels | `./gradlew :duel-service:learnData --args="duels=200000 sample=10 out=<dir>/gen0"` | A generation's mix of duels (Gauntlet-style, random pool and every bot deck with its plan), positions written for the trainer (YGO-233, `docs/learned-bot/phase2-first-model.md`). Keep `out` outside the repo: generation 0 is about 1.8 GB |
| Learned bot: trainer | `python3 backend/duel-service/tools/learned_bot/train.py <dir>/gen0 --people <dir>/people --out model.json --report report.md` | Fits Values' curve, a logistic regression and the network on held-out duels, reports gate G1 and exports the model (`LearnedModel` reads it). numpy only |
| People's duels | `./gradlew :duel-service:humanDuels --args="in=<unzipped admin duel export> out=<folder>"` | Replays duels people played (the admin page's export, YGO-228) into a readable log each: both boards every turn, what each answer did, the bot's options at its decisions (YGO-230, `docs/learned-bot/phase0-why-people-win.md`). Keep `in`/`out` outside the repo. `passes=all` lists every chain pass. `check=true` (YGO-231) asks today's bot each of the bot's decisions as well and marks the ones it would answer differently: whether a rule fix lands at the real moment. `positions=<file>` (YGO-232) writes their positions as training data, both seats. `why=true` (YGO-275) adds under each bot Main Phase what it passed over and why. Bot against bot, no export: `a=<a.ydk> b=<b.ydk> duels=6 ruleset=MR3` (decks for that in `src/spike/decks/2017/`) |
| Rule coverage | `./gradlew :duel-service:botRuleCoverage` | `pools/rule-coverage.md`: cards left to the fallback |
| Card tags | `cd duel-service && python3 tools/card_tags.py` | Regenerates the tags; doubtful ones in `pools/tags-review.md`, checks it skips in `pools/tag-reader-gaps.md` |
| Tag audit | `./gradlew :duel-service:tagAudit --args="out=pools/tag-audit.md"` | The real engine's targets against the tags', card by card (YGO-199; `cards=<code,code>` for some, `-PtagAuditDebug` prints prompts) |
| Engine tests | `./gradlew :duel-service:engineTest` | Every engine scenario, bots included (needs the native core) |

Details of each: `backend/duel-service/README.md`. Deck plans: start from `docs/deck-plans/TEMPLATE.md`.

## Where it's heading

Agreed with Theo, 2026-12-12:

1. **Now: patch the rules** from what the branch-point test finds, deck by deck (Demise and Skill Drain first,
   YGO-166). A sure gain, and every fix is a readable rule.
2. **Next experiment: a learned board score**, fitted to tens of thousands of simulated duels in place of the
   hand-tuned `Values`, judged by the branch-point test. The search spike (`docs/search-bot-spike.md`) showed the
   score is what limits a searching bot.
3. **Only if that wins: search in narrow spots**, with the rules proposing the plays and never overriding a deck
   plan's own picks. A gradual redesign, each step earned in the branch-point test.

**Checked in YGO-167 (2026-12-12):** most of the search's wins on gauntlet-player-10 were chance (dice, draws), which
raised the question whether step 1 was chasing noise. It isn't: with chance left out, the search is right about two
times in three on the other Gauntlet decks and nearly three in four on random pool decks, where its findings became
five general rules. The order stands. Two lessons for the loop: always read the "leaving out chance" rate, and run the
random decks (`pool=`), since drafted decks are where the general rules matter most and no plan backs them up.

**Where that led (2026-12-26, YGO-262 and YGO-263):** the learned board score (step 2) didn't beat the rules, but
judging the rules' own options by playing each out to the end did, so step 3 came as search after all: the opt-in
hard bot. The learned judge is stopped; the reasoning and numbers are in `docs/learned-bot/phase3b-ceiling.md`. Step 1
goes on, now fed by the review of people's duels against the bot as well as the branch-point test.

Background: `docs/duel-sim-plan.md` (the duel sim and its bot levels), `docs/search-bot-spike.md` (YGO-165 and YGO-166
results).

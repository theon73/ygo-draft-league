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

## Branch-point test (YGO-166)

Win rates mix every decision of a duel together. The branch-point test (`branchBench`, see the duel-service README)
judges each disagreement on its own: both sides play as the generic bot with their game plan while the search watches,
and every Main Phase where the search would have picked differently is played out both ways from the same spot, with
the same draws after it. Rebuilding the duel at each point is exact: rebuilt bots answer as the log did, and playing on
with the generic bot's own pick ends as the real duel did (both checked, both 0).

| Deck (mirror, 1000 duels) | Branch points | Same winner either way | Search's pick won | Generic's pick won | Search right (95% CI) |
|---|---|---|---|---|---|
| Demise | 4,476 | 3,533 | 618 | 325 | 65.5% (62.4-68.5%) |
| Skill Drain | 6,323 | 5,199 | 902 | 222 | 80.2% (77.8-82.5%) |

Most single changes don't decide the duel (79-82% end the same either way); the decisive ones carry the signal. The
full ranked lists are in `docs/branch-bench/`. The clearest:

- **Demise:** Sonic Bird, Manju and Senju Set where a Normal Summon would have searched (search right 65, generic 17);
  Demise's wipe used before Normal Summoning more searchers (25 to 0); Great Maju Garzett summoned where the generic bot
  went to battle or ended the turn (44 to 2). The search's worst: Doom Dozer instead of Demise's wipe (5 to 28),
  Advanced Ritual Art at the end of Main Phase 1 (7 to 30).
- **Skill Drain:** Goblin Elite Attack Force and Zombyra the Dark Set instead of summoned (58 to 4) or Fusilier Dragon
  summoned instead (51 to 2): under Skill Drain their drawbacks are gone. Goblin Attack Force and Indomitable Fighter Lei
  Lei switched to Attack Position (48 to 5). Skill Drain activated rather than going to battle or ending the turn (52 to
  7), Karma Cut used (21 to 0). The search's worst: Giant Trunade (34 to 60 over its patterns).

**Duplicate duels** (`paired=true`), Demise, search vs generic, 400 duels: 63.5%; the pairs' interval is 59.6-67.4%
against 58.7-68.1% unpaired, about 17% narrower. Less than the halving hoped for: whoever goes first already wins only
49.5% of these mirror duels, so going first was never much of the noise.

### After patching the rules (YGO-166)

The branch-point test's findings became rules (`docs/bot-card-rules.md` "From the branch-point test", and the Demise
and Skill Drain plans). The same tests again, `docs/branch-bench/*-before.md` and `*-after.md`:

| Deck (mirror, 1000 duels) | Decisive disagreements before | After | Search right before | After |
|---|---|---|---|---|
| Demise | 943 | 762 | 65.5% | 64.8% |
| Skill Drain | 1,124 | 470 | 80.2% | 57.4% (52.9-61.8%) |

The patched patterns are gone (searchers Set, Garzett held back, beaters Set in front of a stuck 0-DEF monster,
Skill Drain left Set, Karma Cut unused), and none of the new plays shows up as a mistake. Skill Drain's generic bot
now plays close to what the search finds; Demise's next layer is Insect Knight and Neo Bug Set where a summon wins
(25 to 1), and Doom Dozer before Trade-In (13 to 2).

Win rates against the Gauntlet decks (400 duels each, same seeds) moved within noise: Demise 89.5/93.5/85.5% to
91.3/93.3/88.0%, Skill Drain 95.8/95.5/98.5% to 94.0/94.3/97.5%, Monarchs unchanged, Skill Drain vs Demise 49.0% to
48.5%. At 90-98% there's little room to show a gain, the Gauntlet decks got the general rules too, and each fix
matters in a few percent of duels.

## Gauntlet decks and random decks, with chance left out (YGO-167)

The branch-point test on the three Gauntlet decks as mirrors (1000 duels each, no game plans) and on random 40-card
decks from the pool (`pool=pools/tcg-2008-03-01.tsv`, 3000 duels, stand-ins for drafted decks). New in YGO-167: a
branch point where either pick plays a card that rolls a die, tosses a coin, draws or picks at random is reported apart.
The copy rolls exactly as the real duel does, so the search saw the outcome before choosing; those cases say nothing
about the decision. The rates below leave them out.

| Run | Decisive | Involving chance | Without chance: search right / wrong | Search right (95% CI) |
|---|---|---|---|---|
| gauntlet-player-10 | 320 | 213 | 60 / 47 | 56.1% (46.6-65.1%) |
| gauntlet-player-19 | 447 | 201 | 167 / 79 | 67.9% (61.8-73.4%) |
| gauntlet-player-20 | 243 | 0 | 154 / 89 | 63.4% (57.2-69.2%) |
| Random pool decks | 1,014 | 96 | 665 / 253 | 72.4% (69.5-75.2%) |

**Chance explained one deck, not the test.** gauntlet-player-10 lives on draws and dice (Reload, Dark Master - Zorc,
Magical Mallet, Allure of Darkness): two-thirds of its decisive cases involve chance, and without them the search is no
better than the rules. On the other decks chance is a small share or none, and the search is right about two times in
three; on random decks, the ones the rules were least tuned for, nearly three in four. So the test still finds real
misplays, most of all in decks nobody wrote a plan for, and chance has to stay out of its numbers.

**What the boards showed** (`show=`), now rules (`docs/bot-card-rules.md`, "From the branch-point test, Gauntlet and
random decks"):

- Random decks: effect monsters Set where their effect needed them face-up (Snipe Hunter, Abyss Soldier, Tsukuyomi,
  Command Knight beside an attacker); 36 to about 7.
- gauntlet-player-19: beaters Set at 1900 with Horn of the Unicorn in hand against a 2400 (+45 over its Set-instead-of-
  summon patterns).
- gauntlet-player-20: Golem Sentry left face-up when the turn ended from Main Phase 1; Slate Warrior left face-down
  though its flip makes it 2400; Magical Blast fired for 200-400 under Curse of Darkness (19 to 1), the bot's own
  regression from the first burn fix.

**After the rules**, same seeds:

| Run | Search right / wrong before | After |
|---|---|---|
| gauntlet-player-10 | 60 / 47 (56.1%) | 47 / 48 (49.5%, 39.6-59.4%) |
| gauntlet-player-19 | 167 / 79 (67.9%) | 130 / 67 (66.0%) |
| gauntlet-player-20 | 154 / 89 (63.4%) | 148 / 95 (60.9%) |
| Random pool decks | 665 / 253 (72.4%) | 585 / 272 (68.3%, 65.1-71.3%) |

The patterns patched are gone (Magical Blast, Golem Sentry, Slate Warrior, Winged Rhynos) or halved (Insect Knight and
Neo Bug, 9 to 1 each, now 4 to 0: the cases left are Rush Recklessly, a battle trick the summon check leaves out), and
no new pattern shows up against them, with one exception: on random decks the face-up rule summoned Armored Cybern
for an effect that works only equipped to a Cyber Dragon (6 to 0 the other way), so effects the tags mark conditional
no longer count. That fix came after these runs and wasn't measured again (it can only take summons away). On random
decks "set -> summon" fell from +115 to +61. What's left is a long tail, 2 to 5 cases a card: where this ticket stops.

## After the general rules (YGO-171)

The same runs after YGO-170's six general rules and the rule 20 change, plus the three plan decks. Chance left out:

| Run | Before (YGO-167, after its rules) | Now: search right / wrong |
|---|---|---|
| gauntlet-player-10 | 49.5% | 65 / 49, 57.0% |
| gauntlet-player-19 | 66.0% | 121 / 88, 57.9% |
| gauntlet-player-20 | 60.9% | 153 / 87, 63.7% |
| Random pool decks | 68.3% | 583 / 279, 67.6% |
| demise (plan) | 64.8% (YGO-166) | 401 / 228, 63.8% |
| skill-drain (plan) | 57.4% | 241 / 172, 58.4% |
| monarchs (plan) | (first run) | 891 / 1030, 46.4% |

All within noise: the general rules didn't move the rate, and on Monarchs the search does worse than the plan.

**What the boards showed** (`show=`, several patterns at once separated by `|`), search right / wrong:

- Flip monsters left Set: Penguin Soldier before battle 31/10, Invader of the Throne 8/0, Dragon Manipulator 5/0.
  Built (docs/bot-card-rules.md, YGO-171), for Main Phase 1. Penguin Soldier at the end of Main Phase 2 (18/11) isn't.
- Low-DEF monsters ending the turn in Defense Position: Lei Lei 9/0, Goblin Attack Force 5/0. Built.
- Neo Bug and Insect Knight Set rather than summoned (13/2, 10/0): the Demise plan's 1900 floor. Theo changed it: face-up
  when it beats everything of theirs.
- Soul Exchange (Monarchs): with the bot's own fodder 95/90, a wash, so YGO-170's rule 5 isn't hurting. The search
  prefers Instant Fusion or Brain Control, which also make a Tribute but keep the Battle Phase (32/13). Not built.
- Megamorph before battle (26/14, 14/3 at the end of Main Phase 1), Swing of Memories into an empty field (10/0),
  Majestic Mech - Ohka without a Tribute (9/2). Not built.
- Skill Drain deck: Heavy Storm before battle though it takes the bot's own Skill Drain (21/5). Theo: no, Skill Drain
  first stays.

Checked after the rules: 364 tests; duelSim, 0 refused answers and 0 script errors in each of Skill Drain vs
gauntlet-player-20 (99.0%, 200 duels), Monarchs vs gauntlet-player-10 (95.0%), Demise vs gauntlet-player-20 (90.5%),
gauntlet-player-19 vs gauntlet-player-20 (60.0%, 400). No bench rerun (each pattern built has a test that fails without
it).

## YGO-171's leftovers (YGO-178)

Rerun 2026-12-14 with `show=` on the patterns YGO-171 left (1000 duels each, chance left out). Demise mirror: 380 /
217, 63.7%. Monarchs (plan): 751 / 956, 44.0%. Random pool decks: 192 / 82, 70.1%.

- Demise, Megamorph outside the lethal rule: on their Garzett 28 / 1; halving their monster with more LP 50 / 19;
  the lethal case itself (behind, their field empty) 31 / 27. Built (Theo): the first two.
- Demise, Swing of Memories with Garzett in hand and the bot's field empty: 16 / 2 (18 / 2 with Garzett in hand at all).
  Built (Theo). Without Garzett: 24 / 12, mixed.
- Monarchs, Instant Fusion or Brain Control before Soul Exchange: now 13 / 8 and 10 / 5, and the search does worse than
  the plan overall. Not built.
- Ohka without a Tribute: no cases in this run (9 / 2 in YGO-171). Built as a general rule (docs/bot-card-rules.md).

Not rerun after the build (docs/bot-card-rules.md, "YGO-171's leftovers (YGO-178)"): each rule has an engine test.


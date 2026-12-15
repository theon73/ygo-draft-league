# Bot personalities (YGO-186)

A personality makes a generic bot play bolder or more careful without new rules. It is a few settings that the existing
card rules read in place of the fixed numbers they had. Each setting is 0 to 2, and 1 is the bot as it was. A deck's
game plan still wins over the personality, which only tunes the general rules under it.

Agreed with Theo, 2026-12-14: presets only, measured first. **Decided after measuring (Theo, 2026-12-14): no editor
setting.** It would only be offered on the premade bot decks, and no preset helps any of them by more than about 2
points (Results below); the random Gauntlet decks keep the default. The settings, the presets and the bench stay, all
balanced by default, so the next "should bots play bolder?" question can be measured the same way.

## The settings

Code: `backend/duel-service/src/main/java/com/ygoleague/duel/bot/Personality.java`.

| Setting | What it changes (value at 1, the balanced bot) |
|---|---|
| **Aggression** | The ATK it takes to attack a face-down monster it knows nothing about (1500; 750 at 1.5, 0 at 2). Monsters go to Defense Position only against a threat stronger than `2 − aggression` times their ATK (their ATK). Rule 26's penalty per Set Spell/Trap on an attack's value (0.25), and what a Set card adds as a removal target just before attacking (500), both scale with `2 − aggression`. |
| **LP risk** | Rule 13's safety limit: after paying LP the bot keeps `2 − lpRisk` times the opponent's next-turn damage above it (all of it; at 2 any LP left will do). An LP cost in a removal's cost weighs `2 − lpRisk` per point (one to one). |
| **Removal patience** | The gain a removal must beat: `(patience − 1) × 1000` (0, any gain). Patient bots hold removal for a bigger target; below 1 a bot uses it even at a loss of up to that much. Desperation (lethal next turn) and opening lethal still use it at once. |
| **Bluffs** | Whether cards with no good use are Set as the turn ends (YGO-182). On or off. |

**Not built: card hoarding.** The design proposed a fifth setting, the worth of a card in hand against board presence.
There is no one place that holds it: the value of a card (1000) is read in about 200 places across the rules, so a
setting for it would mean reworking the value model. Removal patience covers the part that matters most (holding
cards for later); a real hoarding setting belongs with the learned board score (bot-development.md, "Where it's
heading").

## Presets

| Preset | Aggression | LP risk | Removal patience | Bluffs |
|---|---|---|---|---|
| balanced (default) | 1 | 1 | 1 | yes |
| aggressive | 1.5 | 1.5 | 0.5 | yes |
| cautious | 0.5 | 0.5 | 1.5 | yes |
| control | 1 | 0.75 | 1.75 | yes |
| reckless | 2 | 2 | 0 | no |

A duel names a preset by id: `DuelSpec.Player.personality` (optional; absent, blank or an unknown id plays balanced, so
every saved duel replays as it was played). Only the generic bot has one; the others, and the search bot's own
picks, ignore it (its fallback and tries play the preset).

## Measuring

```
cd backend
./gradlew :duel-service:personalityBench --args="duels=100 pool=pools/tcg-2008-03-01.tsv poolPairs=1000 out=report.md"
./gradlew :duel-service:duelSim --args="a.ydk b.ydk duels=200 paired=true personalityA=aggressive"
```

The bench plays every preset with every deck in `src/spike/decks` against every deck (the mirror included), the
opponent always balanced, in paired duels (each seed twice, first player swapped); `pool=` adds random pool decks, the
stand-ins for drafted decks. Balanced plays the same seeds, so each preset's result is compared pair by pair with
balanced's: the Δ column and its 95% interval are about the personality, not the draws. A deck named like a game plan
plays its plan on both sides.

## Results (2026-12-14)

`personalityBench duels=100 pool=pools/tcg-2008-03-01.tsv poolPairs=1000`: the 8 decks in `src/spike/decks`, every
pairing, 50 pairs each, plus 1000 pairs of random pool decks; about 35,000 duels per run, 3 minutes. Δ is the
difference from balanced on the same seeds, with its 95% interval.

| Preset | Named decks | Δ vs balanced | Pool decks | Δ vs balanced |
|---|---|---|---|---|
| balanced | 50.0% | | 50.6% | |
| aggressive | 50.6% | +0.6 (+0.2 to +1.0) | 52.3% | +1.7 (+0.7 to +2.6) |
| cautious | 46.8% | −3.3 (−3.8 to −2.7) | 33.5% | −17.1 (−18.9 to −15.4) |
| control | 50.0% | +0.0 (−0.3 to +0.3) | 50.5% | −0.1 (−0.5 to +0.4) |
| reckless | 50.2% | +0.2 (−0.3 to +0.6) | 51.9% | +1.4 (+0.4 to +2.4) |

By deck, cautious loses 1 to 7 points everywhere (up to 13 in the gauntlet-player-20 mirror); aggressive gains at
most 2 (gauntlet-player-19); control is within a point of balanced on every deck.

**One setting at a time** (each at its preset values, the others at 1; `presets=custom:...`):

| Setting | Named decks Δ | Pool decks Δ |
|---|---|---|
| aggression 0.5 | −3.2 | −16.9 |
| aggression 1.5 | +0.6 | +1.6 |
| aggression 2 | +0.3 | +1.0 |
| LP risk 0.5 / 1.5 / 2 | 0.0 | ±0.1 |
| removal patience 0 / 1.5 / 2 | 0.0 to −0.4 | ±0.2 |
| no bluffs | 0.0 | +0.1 |

Aggression split into its parts (pool decks, at 0.5 and 1.5): the face-down attack threshold −13.9 / +1.1, the
Defense Position switch −3.7 / +0.4, the fear of Set cards 0.0 / +0.1. The threshold between 750 and 0 ATK (aggression
1.5 to 2) gains about 1 point on pool decks and nothing measurable on the named decks.

**What it means:**

1. **Only aggression changes the result, and nearly all of it is attacking face-down monsters.** A bot that won't
   attack a face-down monster without 2250 ATK lets the opponent set monsters freely; that alone is cautious's loss.
2. **LP risk, removal patience and bluffs change almost nothing.** The situations where they decide something are
   rare: rule 13's lethal-range limit seldom binds, and removal's gain is usually far from 0 either way.
3. **Balanced's face-down threshold is a little high for random decks.** 750 or less gains about a point there and
   nothing on the premade decks; left as it is.
4. **Personalities are about feel, not strength.** No preset is clearly stronger than balanced; cautious is clearly
   weaker. On the premade decks the best preset gains at most 2 points (aggressive, gauntlet-player-19), so none is
   offered in the editor; and the lower face-down threshold of point 3 doesn't help them either, so balanced stays.

**Bugs the bench found (fixed here):** Mustering of the Dark Scorpions, Flute of Summoning Dragon and the other rules
counting free Monster Zones as 5 minus the monsters on the field went below 0 with a monster in an Extra Monster Zone,
and crashed the duel (`CoverageRules.freeZones`). Berserk Gorilla ("must attack if able") made the bot try to end a
Battle Phase it couldn't, and a random answer played instead; now the strongest monster attacks the least bad target.

# Newer cards: readiness for a March 2017 league (YGO-187)

Theo, 2026-12-14: the next league (a couple of months out) is likely a **March 2017** format: everything before Link
monsters, so Synchro, Xyz and Pendulum on top of what the 2008 league has. PvP duels first, bot support later. This is
the audit of what the app needs for it; the gaps become the tickets at the end.

## What was checked

- **The card list:** `backend/duel-service/pools/tcg-2017-03-31.tsv`, every TCG card released by 2017-03-31 (7,887,
  tokens left out; built as the duel-service README's "Pools" says). It matches the 2017-03-31 ban list we already
  have. Being in `pools/` makes the lobby stop calling these cards "untested", and CI's coverage gate checks them.
- **The engine:** `checkEngineCoverage` on the list: every card has data and a script that loads. One fix: Ritual
  Sanctuary's catalog passcode (20250830) differs from the engine's (95658967), now mapped in `engine/passcodes.tsv`.
- **Duels:** the new `poolCheck` task (below): generic bots playing random decks from the list, 5,000 duels under
  Master Rule 5 and 5,000 under Master Rule 3, plus 2,000 each with a Pendulum-heavy list (its 171 Pendulum monsters
  and 150 Synchros and Xyz).
- **The duel screen and the league app:** read through for what Synchro, Xyz and Pendulum need. Not played in the
  browser yet: that is part of the PvP ticket.

```
cd backend
./gradlew :duel-service:poolCheck --args="pool=pools/tcg-2017-03-31.tsv duels=5000 ruleset=MR3 out=report.md"
```

## Results

| Run | Duels | Crashed | Refused answers | Script errors | Unfinished | Special Summons per duel |
|---|---|---|---|---|---|---|
| March 2017, MR5 | 5,000 | 0 | 0 | 0 | 3 | Xyz 0.56, Synchro 0.14, Pendulum 0.01, Fusion 0.01 |
| March 2017, MR3 | 5,000 | 0 | 0 | 0 | 3 | Xyz 0.55, Synchro 0.14, Pendulum 0.01, Fusion 0.01 |
| Pendulum-heavy, MR5 | 2,000 | 0 | 0 | 0 | 0 | Pendulum 4.1, Xyz 0.50 |
| Pendulum-heavy, MR3 | 2,000 | 0 | 0 | 0 | 0 | Pendulum 4.2, Xyz 0.50 |

**The engine and the duel service are ready.** Every card loads, and 14,000 duels played through Synchro, Xyz and
Pendulum Summons with no crash, no answer the core refused and no script error. The bots already Xyz and Synchro
Summon and Pendulum Summon when they have the Scales; they play the new cards' effects through the generic fallback,
since none of them has card tags yet.

## Gaps

### For PvP duels (needed for the league)

1. **Xyz materials aren't on the duel screen.** The board the service sends has no materials: a player can't see how
   many a monster has, or which, and a card attached as material has nowhere to go in the animations. Needs the
   engine's overlay cards in `Board` (per monster) and the screen to show them (a count on the card, the list on
   hover or click), attach and detach animated.
2. **Pendulum Scales aren't shown.** A Pendulum monster in a Pendulum Zone shows as a Spell; its Scale, the number
   that decides what can be Pendulum Summoned, isn't on it.
3. **The opponent's face-up Extra Deck is hidden.** Pendulum monsters go to the Extra Deck face-up, public to both
   players; the screen shows only your own Extra Deck (YGO-123).
4. **The card panel says "Level" for Xyz monsters**, which have a Rank (the engine keeps it in the same field), and
   has no Scale for Pendulums.
5. **Master Rule 3 has its own Pendulum Zones.** Under MR3 (the rules of March 2017) the two Pendulum Zones are
   separate from the Spell & Trap Zones (zones 6 and 7 of the Spell & Trap row); the screen draws only the 5 Spell &
   Trap Zones and the Field Zone, so cards there would be invisible. Under MR5 they're the outer Spell & Trap Zones
   and already show. The 2017 league plays MR3 (decided below).
6. **No rules choice per league.** Every duel plays the default, Master Rule 5. A league can't pick MR3 yet: a season
   rule (stored JSON, absent = MR5) passed into its duels' `DuelSpec.Rules`.
7. **Not yet played by a person:** a Pendulum Summon (several monsters in one prompt), Xyz Summons with materials
   chosen by hand, attaching and detaching, Synchro material picks. The prompts are the generic ones the screen
   already handles, so they should work; a playtest of each in the browser is part of the ticket.

**Done in YGO-188 (gaps 1–4, most of 7).** The board carries each monster's Xyz materials and each card's Pendulum
Scales (`Board.Card.materials`, `lscale`/`rscale`); a face-up monster with materials has them drawn layered under it,
clicking it offers "View Xyz Materials" (a dialog of the cards, top first) and its card panel lists them, a Pendulum card in a Spell & Trap Zone shows `◂Scale▸`. The panel says Rank for Xyz, LINK-n for Link,
adds the Scale and drops DEF for Links. The opponent's face-up Extra Deck cards are sent and shown (face-down ones stay
a count); Xyz materials are public wherever they sit. Your own Extra Deck now shows every card's face, the face-up ones
marked. A Pendulum Zone's summon is labelled "Pendulum Summon". Played in the browser: activating Scales, a Pendulum
Summon of three monsters, an Xyz Summon with hand-picked materials, a Pendulum monster returning face-up to the Extra
Deck. Theo played Xyz Summons and detaching materials by hand (2026-12-15); a Synchro Summon was played in YGO-189's
browser check.

### For bots (later)

8. **No card tags for the 5,172 new cards.** `tools/card_tags.py` reads every pool, so rerunning it covers them; its
   review list and the overrides need a pass. Rerunning also moves `nextTurnBaseline` (computed over all pools), so
   the 2008 bots change slightly: measure before and after.
9. **The card rules and coverage report are written for 2008.** Synchro and Xyz Summons happen today only because the
   engine offers them; there is no rule for which Extra Deck monster to make or when, nor for detaching materials or
   setting Scales. The coverage report (`botRuleCoverage`) would list most of the new cards on the fallback.
10. **Gauntlet ratings exist only for 2008** (`gauntlet/ratings/tcg-2008-03.csv`). Only needed if the 2017 league has
    a Gauntlet.

## Proposed tickets

| Ticket | What | Needs |
|---|---|---|
| YGO-188 | Duel screen for Synchro, Xyz and Pendulum: Xyz materials (gap 1), Scales (2), the opponent's face-up Extra Deck (3), Rank and Scale in the card panel (4), and a browser playtest of each summon (7) | — |
| YGO-189 | Master Rule as a duel setting (6), and MR3's separate Pendulum Zones on the screen (5) | Decided (below); built |
| later | Bot support for the 2017 pool: tags (8), Extra Deck summon rules and the coverage review (9), Gauntlet ratings if wanted (10) | After the PvP tickets |

## Decided: the Master Rule of the format's time

**Theo, 2026-12-14:** a league is set up with the Master Rule of the time its format is from: Master Rule 3 for the
March 2017 league (Master Rule 4 came with Link monsters later that year). It matters with no Links: under MR5
(today's rules) monsters Pendulum Summoned from the Extra Deck can only go to the Extra Monster Zone, one at a time;
under MR3 they go to any Main Monster Zone, as the cards were designed, and the Pendulum Zones are separate from the
Spell & Trap Zones. YGO-189 builds it (gaps 5 and 6); leagues made before it keep MR5.

**Theo, 2026-12-15 (replaces the league setting above):** duels aren't tied to leagues yet (a Player Duel, a Practice
duel or a Gauntlet duel picks its own ban list), so the Master Rule is a **duel setting**: in each duel's folded-away
"More rules", always defaulting to the current rules (Master Rule 5), never guessed from the ban list. A league setting
comes later, when league matches are played on the site.

**Built in YGO-189 (gaps 5 and 6).** `Matches.Settings` and `Practice.Settings` carry `masterRule` (1 to 5; missing,
as in every match stored before, reads as 5), passed into `DuelSpec.Rules` through `DuelSpec.Ruleset.masterRule`.
The Player Duel and Practice pages choose it under "More rules"; a match's rules line names it when it isn't 5. Gauntlet
challenges play Master Rule 5. The duel service sends each state's `ruleset`, and the screen lays the field out by it:
Master Rule 3's two Pendulum Zones are zones of their own (Spell & Trap 6 and 7), the left one beside the Field Zone
and the right one beside the Deck; Master Rules 1 to 3 have no Extra Monster Zones, so they aren't drawn and the
phases sit in the middle as a row (freeing your side's corner for the left Pendulum Zone).

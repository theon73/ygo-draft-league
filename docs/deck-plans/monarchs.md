# Deck plan: Monarchs (`monarchs`)

A Tribute Summon deck: six Level 5-6 monsters that need one Tribute (the Monarchs Zaborg, Mobius, Kuraz, Raiza and
Thestalos; Jinzo; Horus the Black Flame Dragon LV6), cheap monsters to Tribute (Gravekeeper's Spy, Treeborn Frog,
Sangan, the battle floaters Nimble Momonga, Giant Germ and Apprentice Magician), and cards that make a Tribute out of
nothing (Instant Fusion, Soul Exchange). Rules below are Theo's (2026-12-11, from his practice duels) unless listed under
"Claude's calls".

## Deck

- Bot deck name on the Bot Decks page: `Monarchs` (folder March 2008)
- List exported as .ydk to: `backend/duel-service/src/spike/decks/monarchs.ydk` (Extra Deck: 3 Amphibious Bugroth,
  for Instant Fusion)
- Win condition: a Monarch every turn, each one's summon effect taking a card, off Tributes that cost nothing.

## Baseline (before the plan)

From `backend/`: `./gradlew :duel-service:duelSim --args="src/spike/decks/monarchs.ydk src/spike/decks/<opponent>.ydk duels=600"`

| Opponent deck | Duels | Win rate | Notes |
|---|---|---|---|
| gauntlet-player-10 | 600 | 90.7% | generic bot, after YGO-162 |
| gauntlet-player-19 | 600 | 90.8% | generic bot, after YGO-162 |
| gauntlet-player-20 | 600 | 90.7% | generic bot, after YGO-162 |
| demise-koa (with its plan) | 600 | 44.7% | generic bot, after YGO-162 |

What the generic bot did with the deck (engine probes): it played Soul Exchange only with no monster of its own to
Tribute (a Monarch deck nearly always has one, so Theo never saw it), and then Zaborg, with nothing of theirs left,
destroyed himself; Instant Fusion's Bugroth (1850, can't attack) never seemed worth it, so it Set a monster instead;
it didn't count Gravekeeper's Spy as a flip monster, so onto an empty field it summoned Spy face-up.

## Rules (Theo)

- **Gravekeeper's Spy:** always Set it, unless summoning it gives lethal.
- **Gravekeeper's Spy floats:** it always brings another Gravekeeper when it can (its Flip effect: another Spy from the
  Deck).
- **Instant Fusion:** only as a means to Tribute Summon. For 1000 LP, a monster comes out for the turn and is Tributed.
- **Soul Exchange:** the bot should learn to use it.

## Claude's calls (where Theo's rules don't say)

1. **When Soul Exchange:** whenever a Tribute monster is in hand and the Normal Summon is unused, even with fodder of the
   bot's own on the field (their monster goes instead, the bot's stays). It skips the Battle Phase, so in Main Phase 1
   only when the bot has no attack worth making (no face-up Attack Position monster that beats one of theirs or
   attacks directly) or on the first turn; in Main Phase 2 any time.
2. **Spy floats on purpose:** a Set Spy is Flip Summoned before a Tribute Summon while a Spy is left in the Deck, so it
   brings another Spy and one of the two is the Tribute.
3. **Soul Exchange's target and Monarch:** their most valuable monster (the higher stat face-up; a face-down one counts
   as a card). The Monarch is one whose summon effect still has something of theirs to hit afterwards (Zaborg a
   monster, Raiza a card, Mobius a Spell or Trap, Thestalos a card in hand), else one with no forced effect that could
   hit the bot's own (Jinzo, Horus LV6, Kuraz, Mobius, Thestalos); never Zaborg or Raiza with nothing of theirs left.
4. **Instant Fusion** only when the field has no fodder (call 5's cheap monsters, anything under 1500 ATK) and the bot
   keeps more than 2000 LP after it. The monster summoned off Bugroth is chosen as in call 3 (YGO-237): never Zaborg
   or Raiza with nothing of theirs to hit, since the summon follows without the card rules being asked.
5. **Tributes, cheapest first:** the opponent's monster (Soul Exchange); Amphibious Bugroth (destroyed at the End Phase
   anyway); Treeborn Frog (it comes back); a Spy that has floated (face-up in Attack Position, then in Defense); Sangan
   (its search); a Set flip monster; then the rest by ATK (the battle floaters lose their float); Tribute monsters last.
6. **Foolish Burial** sends Treeborn Frog (the deck has no Spells or Traps it Sets, so Frog comes back every Standby
   Phase); with Frog gone from the Deck it waits.

Everything else is the card rules': which Monarch to summon when Soul Exchange isn't involved, the Monarchs' targets,
Brain Control, Monster Reborn, Cold Wave, Horus LV6's level-up, Jinzo.

## Built (YGO-163)

The plan is code: `backend/duel-service/src/main/java/com/ygoleague/duel/bot/plans/MonarchsPlan.java` (plan id
`monarchs`, picked per bot deck on the Bot Decks page). A test per rule in `MonarchsPlanEngineTest`. Win rates, 600
duels per opponent, same seeds; "after" is the bot with the plan:

| Opponent | Before | After |
|---|---|---|
| gauntlet-player-10 | 90.7% | 95.5% |
| gauntlet-player-19 | 90.8% | 96.7% |
| gauntlet-player-20 | 90.7% | 96.0% |
| demise-koa (with its plan) | 44.7% | 54.8% |

General rule since YGO-170 (Theo, 2026-12-12): Soul Exchange for every deck, not only with no fodder of the bot's own
(docs/bot-card-rules.md "General rules from the deck plans").

## Misplays seen

| Duel / replay | Turn | Bot did | Should have |
|---|---|---|---|

## Open questions

- None yet.

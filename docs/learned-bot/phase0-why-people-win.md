# Phase 0: why people beat the bots (YGO-230)

The learned search bot's gate G0 ("Learned search bot: design", claude.ai/artifact/9hqtNDZqvYVea2oa7Gusip): sort a
strong player's duels against the bots into misplays, hidden cards and deck gap. It informs only; if most losses are
the deck gap, we rethink before building.

**Verdict: build.** Of the bot's 18 losses, 9 come down mostly to the decks, 5 to bot misplays and 4 to hidden cards.
The decks account for half, not most. Bot misplays turned up in 11 of the 18, even where something else decided the
game. One finding is about the decks themselves: the player's one Legendary Ocean deck went 14–2 against all ten
pre-made March 2008 decks.

## The data

- One session, 2026-12-18 01:25 to 02:40 UTC: 21 duels, all one person against a bot, exported from the admin page
  (YGO-228). The player won 18, the bot 3; every game ended on LP.
- Duels 1–5: four of the player's own decks against bot copies of Gauntlet decks. The player won 4–1.
- Duels 6–21: one deck (Legendary Ocean water beatdown: Superancient Deepsea King Coelacanth, Terrorking Salmon, Fish
  Depth Charge, 2 Dimensional Prison) against the ten pre-made decks. The player won 14–2.
- **Human duels available for training:** 59 in all (2026-12-18). Only these 21 were played against today's card
  rules; the older ones show bots that have since changed, so they are weaker as a check set.

Read with `./gradlew :duel-service:humanDuels --args="in=<unzipped export> out=<folder>"`. It replays each duel in
the engine and writes a log per duel: both boards at each turn (hidden cards included), what each answer did, and
the bot's options at each of its decisions. Keep `in` and `out` outside the repository, since they hold people's games.

## Each duel

Primary cause of each loss: **M** misplay, **H** hidden card, **D** deck gap (a weaker or bricked list,
or one outdrawn, whoever pilots it). Replays: `/duels/<id>`.

| # | Duel id | Bot deck | Result | Primary | Turning points |
|---|---|---|---|---|---|
| 1 | 23cd9f98-274d-40ce-8638-50f54ebc99a0 | Gauntlet copy (5279) | Bot won, T17 | – | |
| 2 | 74b10437-e492-4ae7-8cfd-689957ca19ef | Mid Control (Gauntlet copy) | Lost T18 | D | T1, T7: Dark-Eyes Illusionist (0 ATK) and Raging Eria (800) left in attack. T10 the player's Andal with Mask of Brutality removes Dark Magician Girl; T14 the bot's own Cyber Jar flip hands the player Kaibaman, Spear Dragon and then Blue-Eyes |
| 3 | d61a195a-7c97-4069-a052-eb9da6462e4a | Bot copy of the player's "Chair" deck | Lost T8 | D | Hand of Spirit of Flames, The Dark Door and Black Pendant with no monsters. Set Hand Destruction never used in six turns. T3 Grave Protector (0 ATK) Normal Summoned in attack, run over for 2300 on T4 |
| 4 | 40559dca-264a-4d7b-a525-3df8c7aee524 | Gauntlet copy (1641) | Lost T8 | M | **T2 passes Torrential Tribute** on Dark Magician (the player is at 4000 after Dark Magic Curtain); T4 Torrential is negated by Royal Decree. After that, one monster set per turn |
| 5 | 43a9c448-fded-4cab-b929-d838747f488c | Gauntlet copy (9725) | Lost T24 | D | A grind with the player at 9900. Generation Shift and Needle Ceiling held for good. T21 Dark Magic Curtain (half its LP) then Dark Magic Attack into Solemn Judgment |
| 6 | e59e75a0-04b0-41b7-be77-0fa3218325ea | Fiends | Lost T15 | D | Its 1800–2400 beaters against Ocean-boosted 2100–2800. No real misplay |
| 7 | 89052394-d07e-4847-9e6b-cc24f1ac69e6 | Monarchs | Lost T10 | M | **T7 Zaborg and T9 Soul Exchange both target Coelacanth**, which negates and destroys each. T5 Gravekeeper's Spy's search brought a second Spy out in attack, hit for 1400. Instant Fusion and Foolish Burial never used |
| 8 | 30511e6e-9e02-492d-b7dd-89ec03bca42e | Skill Drain | Bot won, T8 | – | |
| 9 | 67afdcac-23e9-43cd-b889-487058839b10 | Monarchs | Lost T8 | H | T3 Mobius attacks into Dimensional Prison. Its later draws (Giant Germ, Momonga, Treeborn Frog) can't trouble Salmon |
| 10 | 00b89169-e1a9-4d94-a60b-1cd84f94efae | Skill Drain | Lost T13 | H | T2 Giant Trunade answered by Fish Depth Charge; Nobleman takes Karma Cut; T6 Giant Orc into Dimensional Prison. Hand Destruction and Skill Drain set for many turns, never used. T12 Fusilier left in attack at 500 LP |
| 11 | c2159537-7919-4876-9193-d39a810e9b8c | Masked Beast | Lost T8 | M | **T3 Curse of the Masked Beast tributes the Masked Beast on the field** to Ritual Summon another: two cards for nothing. T5 Fish Depth Charge takes the second. Allure of Darkness held all game |
| 12 | 65b522fb-828d-4103-b40d-ae057061f4e5 | Fiends | Lost T9 | D | Outsized on every turn. Hate Buster traded its own Giant Orc for Mother Grizzly |
| 13 | 73a9e304-bbf0-4bce-a299-90245a06024a | Masked Beast | Lost T13 | H | T2 a strong turn (Brain Control, Ritual, Monster Reborn Salmon), but the Masked Beast attacks into Dimensional Prison. Ekibyo Drakmord then takes Salmon; it draws Dark Illusion and Allure |
| 14 | d2655648-0067-487b-9d68-fa3484cb0538 | Harpies | Lost T14 | D | From T8: Elegant Egotist, Harpie Lady Sisters and Creature Swap, unplayable without a Harpie. T7 Hunter Owl into Dimensional Prison; Nobleman takes Icarus Attack |
| 15 | 1631f0ef-2664-4dc6-b8e3-ac98cf174055 | Demise | Lost T9 | H | The player's T1: Salmon, Fish Depth Charge, Dimensional Prison. T4 Great Maju Garzett into Fish Depth Charge; T8 Demise into Dimensional Prison |
| 16 | 9ebdb595-4563-4158-87d4-76b848fe3eac | Harpies | Lost T17 | M | Bot leads 6600–1100. **T13: Shrink set, passed four times** while Salmon with Mage Power (3600) and Bronto hit directly for 5300 |
| 17 | 8a7f3abf-a860-473c-82d3-8b342189864f | Zombies | Lost T25 | D | T3 Coelacanth brings out four Fish; from then it is outsized. **T5 Book of Moon targets Coelacanth**: negated, 3000 taken. T21 a fine Torrential Tribute on five monsters, too late |
| 18 | 0e93553d-43cb-403d-840e-4f81c2beda25 | Crystal Beasts | Lost T22 | D | Led 8000–2900, then ran out of monsters: Crystal Promise, Abundance and Shield Crush dead in hand. T13 puts Amethyst Cat (2000, may attack directly) and Carbuncle in defense instead of attacking |
| 19 | ea48fb1b-fcc2-4c31-b5f7-5aa2242730bc | Demise | Bot won, T9 | – | |
| 20 | 85929949-61be-4f49-915e-68bb36603e3b | Demise | Lost T14 | M | Bot leads 7000–3600 with Great Maju Garzett (3800). **T7 Garzett attacks into the one set card, Dimensional Prison, with Giant Trunade in hand**. Then the Coelacanth swarm |
| 21 | 04b2879c-33ea-4572-a58b-38aaeaca45d9 | Legendary Ocean | Lost T12 | D | T7 its Daedalus clears the field but it is left with nothing; topdecks after. T11 Giga Gagagigo (2650) goes to defense instead of attacking Bronto (1700) |

## Totals

| Primary cause | Losses | Duels |
|---|---|---|
| Deck gap | 9 | 2, 3, 5, 6, 12, 14, 17, 18, 21 |
| Misplay | 5 | 4, 7, 11, 16, 20 |
| Hidden card | 4 | 9, 10, 13, 15 |

Misplays by kind, wherever they happened (each counts once per duel):

| Kind | Duels | Note |
|---|---|---|
| A card left unused when it was the answer (trap, draw or discard) | 3, 4, 7, 10, 11, 16 | Shrink (16) and Torrential (4) were game-deciding |
| Weak monster in attack position | 2, 3, 7, 10 | Grave Protector, Gravekeeper's Spy, Dark-Eyes Illusionist, Raging Eria, Fusilier |
| Targets a card that punishes targeting | 7, 17 | Coelacanth, three times |
| Passive: defends instead of a winning attack | 18, 21 | |
| Attacks into a Set card it could clear first | 20 | Giant Trunade in hand |
| A play that loses cards for nothing | 11 | Ritual tributing its own copy |

Hidden cards: the bot attacked into a Set Dimensional Prison in 6 duels (9, 10, 13, 14, 15, 20) and lost its best
attacker each time. It could have cleared the card first only in 20. The others are the real cost of not seeing
Set cards; a person would also have to weigh the risk.

The design's hypotheses, against this:

1. *It ignores hidden cards*: true, but mostly unavoidable. One loss in 18 was an avoidable attack into a Set card.
2. *Its sense of a good board is hand-tuned*: the strongest signal. Most of the misplays above are a board judged
   badly: positions, held answers, passivity, a needless ritual.
3. *It is predictable*: 21 duels can't show it either way.
4. *Some of it is the decks*: half the losses. The Harpies, Crystal Beasts and "Chair" lists brick, and against a focused
   Legendary Ocean list only Skill Drain and Demise won a game, once each.

## Quick rule fixes

Cheap to try before Phase 1, each with a `duelSim` check. Game behaviour is Theo's call.

1. **Target protection** (already planned for Phase 1, ticket `target-protection`): don't target Coelacanth-type
   cards. 3 cards lost in 2 duels.
2. **Position by threat**: Normal or Special Summon in defense when the monster's ATK is below the opponent's best
   attacker and its DEF is higher (or its ATK is 0). 4 duels.
3. **Clear before you swing**: holding Spell/Trap removal and the opponent has Set cards, use it before attacking
   with the best monster. Duel 20, game-deciding.
4. **Answer big damage**: when an attack would take a large share of its LP (say a quarter or more) and it holds an
   answer that cuts it (Shrink, Book of Moon, Zero Gravity, Threatening Roar), use it. Duel 16, game-deciding.
5. **Torrential when behind**: activate when the opponent summons and the field-wide loss favours the bot. Duel 4.
6. **No same-card ritual**: never tribute a monster to Ritual Summon a copy of it. Duel 11.
7. **Take the free attack**: don't switch to defense when an attack destroys a weaker monster or hits directly
   with no Set monster to fear. Duels 18, 21.

**Outcome (YGO-231).** The session ran on 2026-12-17 between 17:25 and 18:40 PST, before YGO-224's position rules
reached the live site. `humanDuels check=true` replays every duel with today's bot alongside:

- Fixes 2 and 7 (positions) are already in place: today's bot Sets the walls and low-ATK monsters that the session's
  bot summoned (duels 1, 2, 3, 7, 18) and summons the ones it Set (duels 9, 17).
- Fix 6: YGO-226's Ritual check didn't reach the Masked Beast deck plan, which judges its own Rituals first; the plan
  now leaves a face-up The Masked Beast out of its Tributes too, and today's bot attacks in duel 11.
- Fixes 3, 4 and 5 were missing and are now in place (`docs/bot-card-rules.md`, "Answering big damage and
  clearing before attacking"). With them, today's bot uses Giant Trunade before attacking in duel 20 (and on turn 2 of
  duel 10, into two Set Dimensional Prisons), Shrink on the direct attack in duel 16, and Torrential Tribute in duel 4.
- Fix 1 stays in Phase 1.

Deck lists, separately: the Harpies, Crystal Beasts and "Chair" bot decks need more monsters or fewer
setup-only cards. That is a deck fix, not a bot fix.

# Why the bots don't play these cards

131 cards the card-power run found drawn but hardly ever played (tier 2 and up, drawn in 200 duels or more, played in under a tenth), each put three times into Gauntlet-style decks: 13100 duels between generic bots. Written by `whyNotPlayed` (YGO-207); the reading is in `docs/card-power.md`.

At every Main Phase prompt of the card's player: was it **in hand**, did the engine **offer** it (to activate, summon, Set or Special Summon), did the bot **play** it, and if not, why. **Bot's reasons** are the bot's own words for passing over the card when it was offered (an activation, a summon or a Set), with how often each came up; **instead** is what it did at the prompts it was offered but not taken.

## The engine doesn't offer them (65)

In hand, but offered in under 5% of those duels: the card's condition is rarely met in these decks. Not the bot's doing; what's missing is in the last column, or in the card's text.

| Card | Kind | Tier | In hand (duels) | Offered | Why not offered (prompts) |
|---|---|---|---|---|---|
| Archlord Zerato | Monster | 2 | 107 | 0% | too few monsters to Tribute (2 needed) (77%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (23%) |
| Armed Dragon LV10 | Monster | 2 | 131 | 0% | too few monsters to Tribute (2 needed) (64%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (36%) |
| Armed Dragon LV7 | Monster | 2 | 115 | 0% | too few monsters to Tribute (2 needed) (72%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (28%) |
| Black Luster Soldier | Monster | 3 | 133 | 0% | too few monsters to Tribute (2 needed) (70%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (30%) |
| Blue-Eyes Shining Dragon | Monster | 2 | 122 | 0% | too few monsters to Tribute (2 needed) (74%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (26%) |
| Crab Turtle | Monster | 2 | 122 | 0% | too few monsters to Tribute (2 needed) (73%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (27%) |
| Cu Chulainn the Awakened | Monster | 2 | 128 | 0% | no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (100%) |
| Dark Master - Zorc | Monster | 3 | 124 | 2% | too few monsters to Tribute (2 needed) (75%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (25%) |
| Dark Necrofear | Monster | 2 | 117 | 3% | too few monsters to Tribute (2 needed) (68%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (32%) |
| Demise, King of Armageddon | Monster | 5 | 128 | 4% | too few monsters to Tribute (2 needed) (62%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (38%) |
| Desert Twister | Monster | 2 | 124 | 5% | no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (54%); too few monsters to Tribute (1 needed) (46%) |
| Destiny HERO - Dogma | Monster | 2 | 135 | 0% | too few monsters to Tribute (2 needed) (75%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (25%) |
| Diabolos, King of the Abyss | Monster | 2 | 130 | 3% | too few monsters to Tribute (2 needed) (70%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (30%) |
| Doom Dozer | Monster | 4 | 117 | 2% | too few monsters to Tribute (2 needed) (70%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (30%) |
| Enishi, Shien's Chancellor | Monster | 2 | 127 | 0% | no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (65%); too few monsters to Tribute (1 needed) (35%) |
| Exxod, Master of The Guard | Monster | 2 | 125 | 2% | too few monsters to Tribute (2 needed) (69%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (31%) |
| Fenrir | Monster | 2 | 122 | 4% | no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (100%) |
| Fushioh Richie | Monster | 2 | 129 | 0% | too few monsters to Tribute (2 needed) (76%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (24%) |
| Garma Sword | Monster | 2 | 112 | 0% | too few monsters to Tribute (2 needed) (73%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (27%) |
| Gearfried the Swordmaster | Monster | 2 | 121 | 0% | too few monsters to Tribute (2 needed) (71%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (29%) |
| Hamon, Lord of Striking Thunder | Monster | 2 | 133 | 1% | too few monsters to Tribute (2 needed) (75%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (25%) |
| Harpie Lady Sisters | Monster | 2 | 127 | 0% | no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (61%); too few monsters to Tribute (1 needed) (39%) |
| Horus the Black Flame Dragon LV8 | Monster | 4 | 113 | 0% | too few monsters to Tribute (2 needed) (65%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (35%) |
| Javelin Beetle | Monster | 2 | 115 | 0% | too few monsters to Tribute (2 needed) (76%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (24%) |
| Legendary Flame Lord | Monster | 2 | 122 | 0% | too few monsters to Tribute (2 needed) (72%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (28%) |
| Lycanthrope | Monster | 2 | 118 | 0% | no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (60%); too few monsters to Tribute (1 needed) (40%) |
| Magician of Black Chaos | Monster | 2 | 116 | 0% | too few monsters to Tribute (2 needed) (69%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (31%) |
| Masked Beast Des Gardius | Monster | 2 | 128 | 1% | too few monsters to Tribute (2 needed) (67%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (33%) |
| Raviel, Lord of Phantasms | Monster | 3 | 122 | 2% | too few monsters to Tribute (2 needed) (67%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (33%) |
| Simorgh, Bird of Divinity | Monster | 2 | 128 | 2% | too few monsters to Tribute (2 needed) (67%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (33%) |
| Sky Scourge Enrise | Monster | 2 | 140 | 1% | too few monsters to Tribute (2 needed) (77%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (23%) |
| Sky Scourge Norleras | Monster | 2 | 119 | 0% | too few monsters to Tribute (2 needed) (69%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (31%) |
| Sorcerer of Dark Magic | Monster | 2 | 131 | 1% | too few monsters to Tribute (2 needed) (66%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (34%) |
| The Dark Creator | Monster | 2 | 136 | 1% | too few monsters to Tribute (2 needed) (71%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (29%) |
| Uria, Lord of Searing Flames | Monster | 3 | 122 | 0% | too few monsters to Tribute (2 needed) (68%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (32%) |
| Ancient Gear Drill | Spell | 2 | 120 | 2% | its activation's conditions weren't met (100%) |
| Chaos Greed | Spell | 2 | 128 | 0% | its activation's conditions weren't met (100%) |
| Contract with the Abyss | Spell | 3 | 130 | 4% | its activation's conditions weren't met (100%) |
| Curse of Fiend | Spell | 2 | 123 | 0% | its activation's conditions weren't met (100%) |
| Dark Calling | Spell | 2 | 116 | 0% | its activation's conditions weren't met (100%) |
| Dark Fusion | Spell | 3 | 127 | 0% | its activation's conditions weren't met (100%) |
| Dark Magic Curtain | Spell | 3 | 119 | 1% | its activation's conditions weren't met (100%) |
| Delta Attacker | Spell | 2 | 127 | 0% | its activation's conditions weren't met (100%) |
| Destiny Draw | Spell | 3 | 130 | 4% | its activation's conditions weren't met (100%) |
| Diffusion Wave-Motion | Spell | 2 | 120 | 0% | its activation's conditions weren't met (100%) |
| Dragon's Mirror | Spell | 3 | 118 | 0% | its activation's conditions weren't met (100%) |
| Fulfillment of the Contract | Spell | 3 | 124 | 0% | its activation's conditions weren't met (100%) |
| Fusion Recovery | Spell | 2 | 130 | 0% | its activation's conditions weren't met (100%) |
| Fusion Sage | Spell | 2 | 113 | 1% | its activation's conditions weren't met (100%) |
| Fusion Weapon | Spell | 2 | 135 | 0% | its activation's conditions weren't met (100%) |
| Instant Fusion | Spell | 4 | 126 | 0% | its activation's conditions weren't met (100%) |
| Metamorphosis | Spell | 6 | 126 | 0% | its activation's conditions weren't met (100%) |
| Miracle Dig | Spell | 2 | 115 | 0% | its activation's conditions weren't met (100%) |
| O - Oversoul | Spell | 2 | 137 | 2% | its activation's conditions weren't met (100%) |
| Over Destiny | Spell | 2 | 119 | 0% | its activation's conditions weren't met (100%) |
| Overload Fusion | Spell | 5 | 122 | 0% | its activation's conditions weren't met (100%) |
| Polymerization | Spell | 2 | 134 | 0% | its activation's conditions weren't met (100%) |
| Power Bond | Spell | 3 | 135 | 0% | its activation's conditions weren't met (100%) |
| Re-Fusion | Spell | 2 | 111 | 0% | its activation's conditions weren't met (100%) |
| Recurring Nightmare | Spell | 2 | 120 | 0% | its activation's conditions weren't met (100%) |
| Ritual Weapon | Spell | 2 | 123 | 0% | its activation's conditions weren't met (100%) |
| Salvage | Spell | 2 | 126 | 0% | its activation's conditions weren't met (100%) |
| The Beginning of the End | Spell | 2 | 125 | 0% | its activation's conditions weren't met (100%) |
| The Flute of Summoning Dragon | Spell | 2 | 122 | 0% | its activation's conditions weren't met (100%) |
| Thousand Energy | Spell | 2 | 134 | 1% | its activation's conditions weren't met (100%) |

## Offered, and the bot passes (54)

The engine offered them, and the bot played them in under half of those duels. The leads for the card rules: the reasons say which rule held the card back.

| Card | Kind | Tier | Offered (duels) | Played | Bot's reasons | Instead |
|---|---|---|---|---|---|---|
| Mystic Swordsman LV6 | Monster | 2 | 83 | 0% | only monsters that need no Tribute are Set (100%) | summoned another monster (27%); ended the turn (21%) |
| Satellite Cannon | Monster | 2 | 95 | 1% | its Tribute Summon is worth less than summoning nothing (rule 19) (69%); only monsters that need no Tribute are Set (31%); a better summon was offered (0%) | summoned another monster (27%); ended the turn (24%) |
| Castle Gate | Monster | 2 | 81 | 2% | its Tribute Summon is worth less than summoning nothing (rule 19) (70%); only monsters that need no Tribute are Set (29%); burn: no damage to deal (1%) | summoned another monster (30%); ended the turn (22%) |
| Millennium Shield | Monster | 2 | 90 | 3% | its Tribute Summon is worth less than summoning nothing (rule 19) (69%); only monsters that need no Tribute are Set (30%); wouldn't hold the field against their monsters (1%) | summoned another monster (25%); ended the turn (25%) |
| Darkblaze Dragon | Monster | 2 | 48 | 4% | its Tribute Summon is worth less than summoning nothing (rule 19) (67%); only monsters that need no Tribute are Set (31%); wouldn't hold the field against their monsters (1%) | summoned another monster (27%); ended the turn (23%) |
| Labyrinth Wall | Monster | 2 | 96 | 4% | its Tribute Summon is worth less than summoning nothing (rule 19) (71%); only monsters that need no Tribute are Set (29%); a better summon was offered (0%) | summoned another monster (33%); ended the turn (21%) |
| Allure Queen LV7 | Monster | 2 | 45 | 7% | its Tribute Summon is worth less than summoning nothing (rule 19) (71%); only monsters that need no Tribute are Set (28%); wouldn't hold the field against their monsters (1%) | summoned another monster (33%); went to the Battle Phase (20%) |
| Helios Duo Megistus | Monster | 2 | 70 | 7% | its Tribute Summon is worth less than summoning nothing (rule 19) (69%); only monsters that need no Tribute are Set (30%); wouldn't hold the field against their monsters (0%) | summoned another monster (30%); ended the turn (19%) |
| Raging Earth | Monster | 2 | 53 | 19% | its Tribute Summon is worth less than summoning nothing (rule 19) (65%); only monsters that need no Tribute are Set (30%); a better summon was offered (3%) | summoned another monster (35%); went to the Battle Phase (19%) |
| Destruction Cyclone | Monster | 2 | 63 | 19% | its Tribute Summon is worth less than summoning nothing (rule 19) (67%); only monsters that need no Tribute are Set (30%); wouldn't hold the field against their monsters (2%) | summoned another monster (28%); went to the Battle Phase (25%) |
| Silent Abyss | Monster | 2 | 46 | 20% | its Tribute Summon is worth less than summoning nothing (rule 19) (69%); only monsters that need no Tribute are Set (30%); wouldn't hold the field against their monsters (1%) | summoned another monster (33%); went to the Battle Phase (25%) |
| Firestorm Prominence | Monster | 2 | 53 | 21% | its Tribute Summon is worth less than summoning nothing (rule 19) (68%); only monsters that need no Tribute are Set (29%); wouldn't hold the field against their monsters (2%) | summoned another monster (33%); went to the Battle Phase (21%) |
| Hade-Hane | Monster | 2 | 81 | 26% | a flip monster: Set, not summoned (rule 18) (75%); its flip would take 0, less than its Tributes' 2400 (5%); its flip would take 0, less than its Tributes' 1000 (2%) | summoned another monster (36%); went to the Battle Phase (20%) |
| Guardian Sphinx | Monster | 4 | 81 | 27% | a flip monster: Set, not summoned (rule 18) (70%); its flip would take 0, less than its Tributes' 1000 (5%); its card rule: in Main Phase 2, after attacking (4%) | summoned another monster (32%); went to the Battle Phase (26%) |
| The Wicked Avatar | Monster | 3 | 14 | 36% | its Tribute Summon is worth less than summoning nothing (rule 19) (68%); only monsters that need no Tribute are Set (31%); a better summon was offered (1%) | went to the Battle Phase (29%); ended the turn (25%) |
| The Wicked Eraser | Monster | 3 | 20 | 40% | its Tribute Summon is worth less than summoning nothing (rule 19) (41%); only monsters that need no Tribute are Set (16%); its card rule: a board wipe that doesn't pay: removes 8500, loses 6000, costs 0 (3%) | changed a position (26%); ended the turn (25%) |
| Nobleman-Eater Bug | Monster | 2 | 80 | 43% | a flip monster: Set, not summoned (rule 18) (76%); its flip would take 0, less than its Tributes' 1000 (5%); its flip would take 1000, less than its Tributes' 1000 (2%) | summoned another monster (36%); went to the Battle Phase (26%) |
| The Wicked Dreadroot | Monster | 3 | 26 | 46% | only monsters that need no Tribute are Set (50%); its Tribute Summon is worth less than summoning nothing (rule 19) (45%); a better summon was offered (5%) | went to the Battle Phase (22%); summoned another monster (21%) |
| Card Destruction | Spell | 5 | 125 | 0% | removal: a hand trade: both players draw back what they lose (98%); removal: their hand is empty (2%); no rule weighed it at this prompt (0%) | ended the turn (34%); went to the Battle Phase (20%) |
| Dragged Down into the Grave | Spell | 3 | 113 | 0% | removal: a hand trade: both players draw back what they lose (100%); no rule weighed it at this prompt (0%) | ended the turn (34%); went to the Battle Phase (21%) |
| Soul Release | Spell | 3 | 116 | 0% | removal: nothing of the opponent's to hit (100%); no rule weighed it at this prompt (0%) | ended the turn (36%); went to the Battle Phase (19%) |
| Amulet of Ambition | Spell | 2 | 84 | 0% | equip: an equip the rules don't value yet (75%); no rule weighed it at this prompt (25%) | ended the turn (34%); went to the Battle Phase (23%) |
| Enchanting Fitting Room | Spell | 2 | 114 | 0% | removal: nothing of the opponent's to hit (100%); no rule weighed it at this prompt (0%) | ended the turn (34%); went to the Battle Phase (21%) |
| Gravedigger Ghoul | Spell | 2 | 93 | 0% | removal: nothing of the opponent's to hit (100%); no rule weighed it at this prompt (0%) | ended the turn (37%); went to the Battle Phase (22%) |
| Jam Breeding Machine | Spell | 2 | 119 | 0% | its card rule: never, unless a deck plan uses it (98%); no rule weighed it at this prompt (2%) | ended the turn (35%); went to the Battle Phase (20%) |
| Linear Accelerator Cannon | Spell | 2 | 124 | 0% | burn: no damage to deal (98%); no rule weighed it at this prompt (2%) | ended the turn (33%); went to the Battle Phase (27%) |
| Necklace of Command | Spell | 2 | 116 | 0% | equip: an equip the rules don't value yet (74%); no rule weighed it at this prompt (26%) | ended the turn (35%); went to the Battle Phase (22%) |
| Phalanx Pike | Spell | 2 | 119 | 0% | equip: an equip the rules don't value yet (77%); no rule weighed it at this prompt (23%) | ended the turn (33%); went to the Battle Phase (23%) |
| Rainbow Veil | Spell | 2 | 126 | 0% | equip: an equip the rules don't value yet (76%); no rule weighed it at this prompt (24%) | ended the turn (35%); went to the Battle Phase (21%) |
| Raregold Armor | Spell | 2 | 130 | 0% | equip: an equip the rules don't value yet (76%); no rule weighed it at this prompt (24%) | ended the turn (35%); went to the Battle Phase (22%) |
| Ring of Magnetism | Spell | 2 | 94 | 0% | equip: no placement worth it (80%); no rule weighed it at this prompt (20%) | ended the turn (31%); went to the Battle Phase (30%) |
| Rod of the Mind's Eye | Spell | 2 | 121 | 0% | equip: an equip the rules don't value yet (78%); no rule weighed it at this prompt (22%) | ended the turn (35%); went to the Battle Phase (22%) |
| Scroll of Bewitchment | Spell | 2 | 119 | 0% | equip: an equip the rules don't value yet (76%); no rule weighed it at this prompt (24%) | ended the turn (35%); went to the Battle Phase (22%) |
| Soul of Fire | Spell | 2 | 58 | 0% | burn: no damage to deal (99%); no rule weighed it at this prompt (1%) | ended the turn (27%); went to the Battle Phase (23%) |
| Thunder Crash | Spell | 2 | 110 | 0% | burn: no damage to deal (99%); no rule weighed it at this prompt (1%) | ended the turn (36%); went to the Battle Phase (26%) |
| Rod of Silence - Kay'est | Spell | 2 | 116 | 3% | equip: no Defense Position monster it makes safe (41%); equip: protection waits for Main Phase 2 (33%); no rule weighed it at this prompt (25%) | ended the turn (34%); went to the Battle Phase (23%) |
| Horn of Light | Spell | 2 | 120 | 6% | equip: no Defense Position monster it makes safe (47%); equip: protection waits for Main Phase 2 (28%); no rule weighed it at this prompt (25%) | ended the turn (34%); went to the Battle Phase (22%) |
| Stop Defense | Spell | 2 | 65 | 6% | position: opens no battle (53%); no rule weighed it at this prompt (34%); position: no battle to open (13%) | went to the Battle Phase (33%); ended the turn (24%) |
| Burning Land | Spell | 2 | 121 | 7% | removal: nothing of the opponent's to hit (84%); removal: removes 1000, loses 0, costs 1000 (13%); removal: removes 1000, loses 1000, costs 1000 (2%) | ended the turn (33%); went to the Battle Phase (20%) |
| Mass Driver | Spell | 2 | 123 | 7% | its card rule: only when lethal (71%); its card rule: in the bot's Main Phase, with a monster (27%); no rule weighed it at this prompt (2%) | ended the turn (34%); went to the Battle Phase (21%) |
| Wild Nature's Release | Spell | 2 | 48 | 8% | trick: no battle it wins (45%); trick: only before the bot's attacks (26%); no rule weighed it at this prompt (25%) | ended the turn (31%); went to the Battle Phase (26%) |
| Book of Taiyou | Spell | 3 | 94 | 10% | position: opens no battle (65%); no rule weighed it at this prompt (21%); position: no battle to open (14%) | ended the turn (32%); went to the Battle Phase (23%) |
| Heart of Clear Water | Spell | 3 | 133 | 10% | equip: no monster of the bot's in danger (44%); equip: protection waits for Main Phase 2 (29%); no rule weighed it at this prompt (24%) | ended the turn (35%); went to the Battle Phase (23%) |
| Chosen One | Spell | 2 | 83 | 11% | its card rule: a 1 in 3 for a 2400 (13%); its card rule: a 1 in 3 for a 1700 (11%); its card rule: a 1 in 3 for a 2900 (7%) | summoned another monster (23%); ended the turn (19%) |
| Dimensionhole | Spell | 2 | 113 | 12% | its card rule: in Main Phase 2 (71%); its card rule: no valuable monster in danger next turn (27%); no rule weighed it at this prompt (2%) | ended the turn (32%); went to the Battle Phase (26%) |
| Mist Body | Spell | 4 | 119 | 13% | equip: no monster of the bot's in danger (43%); equip: protection waits for Main Phase 2 (29%); no rule weighed it at this prompt (26%) | ended the turn (35%); went to the Battle Phase (21%) |
| Fairy Meteor Crush | Spell | 2 | 128 | 16% | equip: no Defense Position monster to pierce (47%); equip: piercing is for Main Phase 1 (26%); no rule weighed it at this prompt (25%) | ended the turn (35%); went to the Battle Phase (21%) |
| Germ Infection | Spell | 2 | 133 | 20% | equip: no placement worth it (73%); no rule weighed it at this prompt (26%); a better equip play was offered (1%) | ended the turn (32%); went to the Battle Phase (23%) |
| Riryoku | Spell | 4 | 132 | 24% | trick: no battle it wins (52%); no rule weighed it at this prompt (24%); trick: only before the bot's attacks (23%) | went to the Battle Phase (32%); ended the turn (29%) |
| System Down | Spell | 2 | 53 | 25% | removal: nothing of the opponent's to hit (73%); removal: removes 1500, loses 0, costs 2000 (12%); removal: removes 0, loses 0, costs 2000 (7%) | ended the turn (31%); went to the Battle Phase (22%) |
| Cestus of Dagla | Spell | 2 | 29 | 28% | equip: no placement worth it (83%); no rule weighed it at this prompt (16%); equip: wins a battle against 0 (1%) | ended the turn (36%); went to the Battle Phase (21%) |
| Breath of Light | Spell | 2 | 18 | 33% | removal: nothing of the opponent's to hit (80%); removal: removes 1000, loses 0, costs 1000 (16%); removal: removes 0, loses 0, costs 1000 (5%) | went to the Battle Phase (31%); ended the turn (18%) |
| Dimension Fusion | Spell | 5 | 20 | 35% | its card rule: brings nothing that wins a battle or holds the field (84%); its card rule: brings 1000 against their 1800 (6%); its card rule: brings 1000 against their 0 (3%) | ended the turn (46%); went to the Battle Phase (17%) |
| Nitro Unit | Spell | 2 | 98 | 43% | equip: no monster of theirs the bot destroys in battle (54%); no rule weighed it at this prompt (30%); equip: only before the bot's attacks (10%) | ended the turn (39%); summoned another monster (15%) |

## Played when offered (12)

With three copies the bot plays these in half or more of the duels they're offered: rarely played before because they were rarely offered (see the in-hand and offered columns).

| Card | Kind | Tier | In hand (duels) | Offered | Played when offered |
|---|---|---|---|---|---|
| Dark Armed Dragon | Monster | 5 | 109 | 8% | 100% |
| Advanced Ritual Art | Spell | 5 | 119 | 8% | 90% |
| Book of Life | Spell | 3 | 120 | 8% | 70% |
| Confiscation | Spell | 6 | 129 | 93% | 95% |
| Delinquent Duo | Spell | 6 | 121 | 98% | 90% |
| Earth Chant | Spell | 3 | 137 | 5% | 86% |
| Eternal Rest | Spell | 2 | 125 | 18% | 65% |
| Fairy of the Spring | Spell | 2 | 130 | 6% | 100% |
| Ritual Foregone | Spell | 2 | 119 | 8% | 67% |
| The Forceful Sentry | Spell | 6 | 133 | 99% | 100% |
| Token Thanksgiving | Spell | 2 | 135 | 5% | 71% |
| Toon Table of Contents | Spell | 2 | 124 | 99% | 100% |

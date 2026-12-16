# Why the bots don't play these cards

131 cards the card-power run found drawn but hardly ever played (tier 2 and up, drawn in 200 duels or more, played in under a tenth), each put three times into Gauntlet-style decks: 13100 duels between generic bots. Written by `whyNotPlayed` (YGO-207); the reading is in `docs/card-power.md`.

At every Main Phase prompt of the card's player: was it **in hand**, did the engine **offer** it (to activate, summon, Set or Special Summon), did the bot **play** it, and if not, why. **Bot's reasons** are the bot's own words for passing over an activation it was offered, with how often each came up; **instead** is what it did at the prompts it was offered but not taken.

## The engine doesn't offer them (66)

In hand, but offered in under 5% of those duels: the card's condition is rarely met in these decks. Not the bot's doing; what's missing is in the last column, or in the card's text.

| Card | Kind | Tier | In hand (duels) | Offered | Why not offered (prompts) |
|---|---|---|---|---|---|
| Archlord Zerato | Monster | 2 | 107 | 0% | too few monsters to Tribute (2 needed) (76%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (24%) |
| Armed Dragon LV10 | Monster | 2 | 129 | 0% | too few monsters to Tribute (2 needed) (63%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (37%) |
| Armed Dragon LV7 | Monster | 2 | 114 | 0% | too few monsters to Tribute (2 needed) (72%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (28%) |
| Black Luster Soldier | Monster | 3 | 134 | 0% | too few monsters to Tribute (2 needed) (70%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (30%) |
| Blue-Eyes Shining Dragon | Monster | 2 | 121 | 0% | too few monsters to Tribute (2 needed) (74%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (26%) |
| Crab Turtle | Monster | 2 | 122 | 0% | too few monsters to Tribute (2 needed) (72%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (28%) |
| Cu Chulainn the Awakened | Monster | 2 | 127 | 0% | no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (100%) |
| Dark Master - Zorc | Monster | 3 | 124 | 2% | too few monsters to Tribute (2 needed) (75%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (25%) |
| Dark Necrofear | Monster | 2 | 117 | 3% | too few monsters to Tribute (2 needed) (71%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (29%) |
| Demise, King of Armageddon | Monster | 5 | 131 | 4% | too few monsters to Tribute (2 needed) (63%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (37%) |
| Desert Twister | Monster | 2 | 123 | 5% | no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (56%); too few monsters to Tribute (1 needed) (44%) |
| Destiny HERO - Dogma | Monster | 2 | 134 | 0% | too few monsters to Tribute (2 needed) (74%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (26%) |
| Diabolos, King of the Abyss | Monster | 2 | 129 | 3% | too few monsters to Tribute (2 needed) (70%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (30%) |
| Doom Dozer | Monster | 4 | 118 | 3% | too few monsters to Tribute (2 needed) (68%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (32%) |
| Enishi, Shien's Chancellor | Monster | 2 | 126 | 0% | no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (65%); too few monsters to Tribute (1 needed) (35%) |
| Exxod, Master of The Guard | Monster | 2 | 124 | 2% | too few monsters to Tribute (2 needed) (68%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (32%) |
| Fenrir | Monster | 2 | 122 | 3% | no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (100%) |
| Fushioh Richie | Monster | 2 | 129 | 0% | too few monsters to Tribute (2 needed) (76%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (24%) |
| Garma Sword | Monster | 2 | 112 | 0% | too few monsters to Tribute (2 needed) (73%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (27%) |
| Gearfried the Swordmaster | Monster | 2 | 119 | 0% | too few monsters to Tribute (2 needed) (74%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (26%) |
| Hamon, Lord of Striking Thunder | Monster | 2 | 133 | 1% | too few monsters to Tribute (2 needed) (75%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (25%) |
| Harpie Lady Sisters | Monster | 2 | 128 | 0% | no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (62%); too few monsters to Tribute (1 needed) (38%) |
| Horus the Black Flame Dragon LV8 | Monster | 4 | 114 | 0% | too few monsters to Tribute (2 needed) (65%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (35%) |
| Javelin Beetle | Monster | 2 | 116 | 0% | too few monsters to Tribute (2 needed) (75%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (25%) |
| Legendary Flame Lord | Monster | 2 | 120 | 0% | too few monsters to Tribute (2 needed) (70%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (30%) |
| Lycanthrope | Monster | 2 | 119 | 0% | no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (60%); too few monsters to Tribute (1 needed) (40%) |
| Magician of Black Chaos | Monster | 2 | 115 | 0% | too few monsters to Tribute (2 needed) (69%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (31%) |
| Masked Beast Des Gardius | Monster | 2 | 129 | 2% | too few monsters to Tribute (2 needed) (68%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (32%) |
| Raviel, Lord of Phantasms | Monster | 3 | 122 | 2% | too few monsters to Tribute (2 needed) (67%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (33%) |
| Simorgh, Bird of Divinity | Monster | 2 | 127 | 2% | too few monsters to Tribute (2 needed) (66%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (34%) |
| Sky Scourge Enrise | Monster | 2 | 142 | 1% | too few monsters to Tribute (2 needed) (77%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (23%) |
| Sky Scourge Norleras | Monster | 2 | 121 | 0% | too few monsters to Tribute (2 needed) (69%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (31%) |
| Sorcerer of Dark Magic | Monster | 2 | 131 | 1% | too few monsters to Tribute (2 needed) (66%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (34%) |
| The Dark Creator | Monster | 2 | 136 | 1% | too few monsters to Tribute (2 needed) (73%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (27%) |
| Uria, Lord of Searing Flames | Monster | 3 | 120 | 0% | too few monsters to Tribute (2 needed) (68%); no summon offered (it can't be Normal Summoned, or its own condition wasn't met) (32%) |
| Ancient Gear Drill | Spell | 2 | 119 | 2% | its activation's conditions weren't met (100%) |
| Chaos Greed | Spell | 2 | 128 | 1% | its activation's conditions weren't met (100%) |
| Contract with the Abyss | Spell | 3 | 130 | 5% | its activation's conditions weren't met (100%) |
| Curse of Fiend | Spell | 2 | 123 | 0% | its activation's conditions weren't met (100%) |
| Dark Calling | Spell | 2 | 117 | 0% | its activation's conditions weren't met (100%) |
| Dark Fusion | Spell | 3 | 127 | 0% | its activation's conditions weren't met (100%) |
| Dark Magic Curtain | Spell | 3 | 119 | 1% | its activation's conditions weren't met (100%) |
| Delta Attacker | Spell | 2 | 128 | 0% | its activation's conditions weren't met (100%) |
| Destiny Draw | Spell | 3 | 130 | 3% | its activation's conditions weren't met (100%) |
| Diffusion Wave-Motion | Spell | 2 | 120 | 1% | its activation's conditions weren't met (100%) |
| Dragon's Mirror | Spell | 3 | 117 | 0% | its activation's conditions weren't met (100%) |
| Fairy of the Spring | Spell | 2 | 129 | 5% | its activation's conditions weren't met (100%) |
| Fulfillment of the Contract | Spell | 3 | 124 | 0% | its activation's conditions weren't met (100%) |
| Fusion Recovery | Spell | 2 | 130 | 0% | its activation's conditions weren't met (100%) |
| Fusion Sage | Spell | 2 | 114 | 1% | its activation's conditions weren't met (100%) |
| Fusion Weapon | Spell | 2 | 136 | 0% | its activation's conditions weren't met (100%) |
| Instant Fusion | Spell | 4 | 126 | 0% | its activation's conditions weren't met (100%) |
| Metamorphosis | Spell | 6 | 126 | 0% | its activation's conditions weren't met (100%) |
| Miracle Dig | Spell | 2 | 114 | 0% | its activation's conditions weren't met (100%) |
| O - Oversoul | Spell | 2 | 137 | 2% | its activation's conditions weren't met (100%) |
| Over Destiny | Spell | 2 | 119 | 0% | its activation's conditions weren't met (100%) |
| Overload Fusion | Spell | 5 | 122 | 0% | its activation's conditions weren't met (100%) |
| Polymerization | Spell | 2 | 134 | 0% | its activation's conditions weren't met (100%) |
| Power Bond | Spell | 3 | 135 | 0% | its activation's conditions weren't met (100%) |
| Re-Fusion | Spell | 2 | 111 | 0% | its activation's conditions weren't met (100%) |
| Recurring Nightmare | Spell | 2 | 120 | 0% | its activation's conditions weren't met (100%) |
| Ritual Weapon | Spell | 2 | 123 | 0% | its activation's conditions weren't met (100%) |
| Salvage | Spell | 2 | 125 | 2% | its activation's conditions weren't met (100%) |
| The Beginning of the End | Spell | 2 | 126 | 0% | its activation's conditions weren't met (100%) |
| The Flute of Summoning Dragon | Spell | 2 | 122 | 0% | its activation's conditions weren't met (100%) |
| Thousand Energy | Spell | 2 | 133 | 1% | its activation's conditions weren't met (100%) |

## Offered, and the bot passes (57)

The engine offered them, and the bot played them in under half of those duels. The leads for the card rules: the reasons say which rule held the card back.

| Card | Kind | Tier | Offered (duels) | Played | Bot's reasons | Instead |
|---|---|---|---|---|---|---|
| Hade-Hane | Monster | 2 | 80 | 0% | a flip monster: Set, not summoned (rule 18) (70%); only monsters that need no Tribute are Set (30%) | summoned another monster (26%); ended the turn (24%) |
| Mystic Swordsman LV6 | Monster | 2 | 83 | 0% | only monsters that need no Tribute are Set (100%) | summoned another monster (26%); ended the turn (21%) |
| Nobleman-Eater Bug | Monster | 2 | 80 | 0% | a flip monster: Set, not summoned (rule 18) (70%); only monsters that need no Tribute are Set (30%) | ended the turn (29%); summoned another monster (23%) |
| Satellite Cannon | Monster | 2 | 95 | 1% | its Tribute Summon is worth less than summoning nothing (rule 19) (69%); only monsters that need no Tribute are Set (31%); a better summon was offered (0%) | summoned another monster (28%); ended the turn (24%) |
| Castle Gate | Monster | 2 | 79 | 3% | its Tribute Summon is worth less than summoning nothing (rule 19) (70%); only monsters that need no Tribute are Set (29%); burn: no damage to deal (1%) | summoned another monster (30%); ended the turn (22%) |
| Millennium Shield | Monster | 2 | 92 | 3% | its Tribute Summon is worth less than summoning nothing (rule 19) (69%); only monsters that need no Tribute are Set (31%); wouldn't hold the field against their monsters (0%) | ended the turn (26%); summoned another monster (24%) |
| Darkblaze Dragon | Monster | 2 | 48 | 4% | its Tribute Summon is worth less than summoning nothing (rule 19) (67%); only monsters that need no Tribute are Set (31%); wouldn't hold the field against their monsters (1%) | summoned another monster (26%); ended the turn (23%) |
| Labyrinth Wall | Monster | 2 | 96 | 4% | its Tribute Summon is worth less than summoning nothing (rule 19) (70%); only monsters that need no Tribute are Set (30%); a better summon was offered (0%) | summoned another monster (31%); ended the turn (20%) |
| Allure Queen LV7 | Monster | 2 | 46 | 7% | its Tribute Summon is worth less than summoning nothing (rule 19) (70%); only monsters that need no Tribute are Set (29%); wouldn't hold the field against their monsters (1%) | summoned another monster (33%); went to the Battle Phase (21%) |
| Helios Duo Megistus | Monster | 2 | 72 | 7% | its Tribute Summon is worth less than summoning nothing (rule 19) (69%); only monsters that need no Tribute are Set (30%); wouldn't hold the field against their monsters (0%) | summoned another monster (30%); ended the turn (19%) |
| Guardian Sphinx | Monster | 4 | 81 | 9% | a flip monster: Set, not summoned (rule 18) (69%); only monsters that need no Tribute are Set (30%); its card rule: in Main Phase 2, after attacking (1%) | summoned another monster (30%); went to the Battle Phase (22%) |
| Silent Abyss | Monster | 2 | 47 | 17% | its Tribute Summon is worth less than summoning nothing (rule 19) (69%); only monsters that need no Tribute are Set (30%); wouldn't hold the field against their monsters (1%) | summoned another monster (33%); went to the Battle Phase (25%) |
| Raging Earth | Monster | 2 | 56 | 18% | its Tribute Summon is worth less than summoning nothing (rule 19) (59%); only monsters that need no Tribute are Set (36%); wouldn't hold the field against their monsters (3%) | summoned another monster (30%); went to the Battle Phase (24%) |
| Firestorm Prominence | Monster | 2 | 52 | 19% | its Tribute Summon is worth less than summoning nothing (rule 19) (69%); only monsters that need no Tribute are Set (29%); wouldn't hold the field against their monsters (2%) | summoned another monster (34%); went to the Battle Phase (22%) |
| Destruction Cyclone | Monster | 2 | 61 | 20% | its Tribute Summon is worth less than summoning nothing (rule 19) (67%); only monsters that need no Tribute are Set (31%); wouldn't hold the field against their monsters (2%) | summoned another monster (26%); went to the Battle Phase (26%) |
| The Wicked Avatar | Monster | 3 | 14 | 21% | its Tribute Summon is worth less than summoning nothing (rule 19) (69%); only monsters that need no Tribute are Set (31%) | went to the Battle Phase (26%); ended the turn (22%) |
| The Wicked Eraser | Monster | 3 | 19 | 42% | its Tribute Summon is worth less than summoning nothing (rule 19) (41%); only monsters that need no Tribute are Set (16%); its card rule: a board wipe that doesn't pay: removes 8500, loses 6000, costs 0 (3%) | changed a position (26%); ended the turn (26%) |
| The Wicked Dreadroot | Monster | 3 | 27 | 44% | only monsters that need no Tribute are Set (49%); its Tribute Summon is worth less than summoning nothing (rule 19) (46%); a better summon was offered (5%) | ended the turn (28%); summoned another monster (20%) |
| Confiscation | Spell | 6 | 121 | 0% | removal: nothing of the opponent's to hit (100%); no rule weighed it at this prompt (0%) | ended the turn (34%); went to the Battle Phase (21%) |
| Delinquent Duo | Spell | 6 | 118 | 0% | removal: nothing of the opponent's to hit (100%); no rule weighed it at this prompt (0%) | ended the turn (33%); went to the Battle Phase (21%) |
| The Forceful Sentry | Spell | 6 | 132 | 0% | removal: nothing of the opponent's to hit (100%); no rule weighed it at this prompt (0%) | ended the turn (35%); went to the Battle Phase (20%) |
| Card Destruction | Spell | 5 | 125 | 0% | removal: nothing of the opponent's to hit (100%); no rule weighed it at this prompt (0%) | ended the turn (35%); went to the Battle Phase (19%) |
| Mist Body | Spell | 4 | 119 | 0% | equip: an equip the rules don't value yet (76%); no rule weighed it at this prompt (24%) | ended the turn (36%); went to the Battle Phase (20%) |
| Riryoku | Spell | 4 | 130 | 0% | trick: weighed only during a battle (78%); no rule weighed it at this prompt (22%) | ended the turn (30%); went to the Battle Phase (30%) |
| Dragged Down into the Grave | Spell | 3 | 113 | 0% | removal: nothing of the opponent's to hit (100%); no rule weighed it at this prompt (0%) | ended the turn (34%); went to the Battle Phase (20%) |
| Heart of Clear Water | Spell | 3 | 132 | 0% | equip: an equip the rules don't value yet (77%); no rule weighed it at this prompt (23%) | ended the turn (35%); went to the Battle Phase (21%) |
| Soul Release | Spell | 3 | 121 | 0% | removal: nothing of the opponent's to hit (100%); no rule weighed it at this prompt (0%) | ended the turn (36%); went to the Battle Phase (19%) |
| Amulet of Ambition | Spell | 2 | 83 | 0% | equip: an equip the rules don't value yet (76%); no rule weighed it at this prompt (24%) | ended the turn (35%); went to the Battle Phase (23%) |
| Enchanting Fitting Room | Spell | 2 | 114 | 0% | removal: nothing of the opponent's to hit (100%); no rule weighed it at this prompt (0%) | ended the turn (34%); went to the Battle Phase (21%) |
| Fairy Meteor Crush | Spell | 2 | 128 | 0% | equip: an equip the rules don't value yet (76%); no rule weighed it at this prompt (24%) | ended the turn (35%); went to the Battle Phase (22%) |
| Germ Infection | Spell | 2 | 131 | 0% | equip: an equip the rules don't value yet (76%); no rule weighed it at this prompt (24%) | ended the turn (33%); went to the Battle Phase (23%) |
| Gravedigger Ghoul | Spell | 2 | 93 | 0% | removal: nothing of the opponent's to hit (100%); no rule weighed it at this prompt (0%) | ended the turn (37%); went to the Battle Phase (23%) |
| Horn of Light | Spell | 2 | 121 | 0% | equip: an equip the rules don't value yet (75%); no rule weighed it at this prompt (25%) | ended the turn (35%); went to the Battle Phase (21%) |
| Jam Breeding Machine | Spell | 2 | 118 | 0% | its card rule: never, unless a deck plan uses it (98%); no rule weighed it at this prompt (2%) | ended the turn (35%); went to the Battle Phase (21%) |
| Linear Accelerator Cannon | Spell | 2 | 125 | 0% | burn: no damage to deal (98%); no rule weighed it at this prompt (2%) | ended the turn (33%); went to the Battle Phase (27%) |
| Necklace of Command | Spell | 2 | 115 | 0% | equip: an equip the rules don't value yet (75%); no rule weighed it at this prompt (25%) | ended the turn (34%); went to the Battle Phase (21%) |
| Nitro Unit | Spell | 2 | 98 | 0% | equip: an equip the rules don't value yet (74%); no rule weighed it at this prompt (26%) | ended the turn (33%); went to the Battle Phase (19%) |
| Phalanx Pike | Spell | 2 | 117 | 0% | equip: an equip the rules don't value yet (77%); no rule weighed it at this prompt (23%) | ended the turn (34%); went to the Battle Phase (23%) |
| Rainbow Veil | Spell | 2 | 125 | 0% | equip: an equip the rules don't value yet (76%); no rule weighed it at this prompt (24%) | ended the turn (35%); went to the Battle Phase (21%) |
| Raregold Armor | Spell | 2 | 128 | 0% | equip: an equip the rules don't value yet (76%); no rule weighed it at this prompt (24%) | ended the turn (35%); went to the Battle Phase (21%) |
| Ring of Magnetism | Spell | 2 | 94 | 0% | equip: no placement worth it (80%); no rule weighed it at this prompt (20%) | ended the turn (31%); went to the Battle Phase (30%) |
| Rod of Silence - Kay'est | Spell | 2 | 115 | 0% | equip: an equip the rules don't value yet (75%); no rule weighed it at this prompt (25%) | ended the turn (34%); went to the Battle Phase (22%) |
| Rod of the Mind's Eye | Spell | 2 | 120 | 0% | equip: an equip the rules don't value yet (79%); no rule weighed it at this prompt (21%) | ended the turn (35%); went to the Battle Phase (22%) |
| Scroll of Bewitchment | Spell | 2 | 122 | 0% | equip: an equip the rules don't value yet (74%); no rule weighed it at this prompt (26%) | ended the turn (34%); went to the Battle Phase (22%) |
| Soul of Fire | Spell | 2 | 58 | 0% | burn: no damage to deal (98%); no rule weighed it at this prompt (2%) | ended the turn (27%); went to the Battle Phase (22%) |
| Thunder Crash | Spell | 2 | 111 | 0% | burn: no damage to deal (99%); no rule weighed it at this prompt (1%) | ended the turn (36%); went to the Battle Phase (26%) |
| Wild Nature's Release | Spell | 2 | 48 | 0% | trick: weighed only during a battle (76%); no rule weighed it at this prompt (24%) | ended the turn (31%); went to the Battle Phase (26%) |
| Stop Defense | Spell | 2 | 67 | 6% | position: opens no battle (56%); no rule weighed it at this prompt (32%); position: no battle to open (13%) | went to the Battle Phase (34%); summoned another monster (24%) |
| Mass Driver | Spell | 2 | 123 | 7% | its card rule: only when lethal (70%); its card rule: in the bot's Main Phase, with a monster (28%); no rule weighed it at this prompt (2%) | ended the turn (34%); went to the Battle Phase (21%) |
| Burning Land | Spell | 2 | 119 | 7% | removal: nothing of the opponent's to hit (84%); removal: removes 1000, loses 0, costs 1000 (13%); removal: removes 1000, loses 1000, costs 1000 (2%) | ended the turn (33%); went to the Battle Phase (20%) |
| Book of Taiyou | Spell | 3 | 95 | 8% | position: opens no battle (64%); no rule weighed it at this prompt (22%); position: no battle to open (13%) | ended the turn (30%); went to the Battle Phase (24%) |
| Chosen One | Spell | 2 | 84 | 12% | its card rule: a 1 in 3 for a 1700 (12%); its card rule: a 1 in 3 for a 2400 (11%); its card rule: a 1 in 3 for a 1000 (7%) | summoned another monster (22%); ended the turn (21%) |
| Dimensionhole | Spell | 2 | 113 | 12% | its card rule: in Main Phase 2 (71%); its card rule: no valuable monster in danger next turn (27%); no rule weighed it at this prompt (2%) | ended the turn (32%); went to the Battle Phase (26%) |
| System Down | Spell | 2 | 51 | 22% | removal: nothing of the opponent's to hit (84%); removal: removes 0, loses 0, costs 2000 (7%); removal: removes 1000, loses 0, costs 2000 (2%) | ended the turn (31%); went to the Battle Phase (26%) |
| Cestus of Dagla | Spell | 2 | 31 | 26% | equip: no placement worth it (82%); no rule weighed it at this prompt (17%); equip: wins a battle against 0 (1%) | ended the turn (36%); went to the Battle Phase (21%) |
| Breath of Light | Spell | 2 | 18 | 33% | removal: nothing of the opponent's to hit (80%); removal: removes 1000, loses 0, costs 1000 (16%); removal: removes 0, loses 0, costs 1000 (5%) | went to the Battle Phase (31%); ended the turn (18%) |
| Dimension Fusion | Spell | 5 | 20 | 35% | its card rule: brings nothing that wins a battle or holds the field (79%); its card rule: brings 1000 against their 0 (9%); its card rule: brings 1000 against their 1800 (5%) | ended the turn (44%); went to the Battle Phase (17%) |

## Played when offered (8)

With three copies the bot plays these in half or more of the duels they're offered: rarely played before because they were rarely offered (see the in-hand and offered columns).

| Card | Kind | Tier | In hand (duels) | Offered | Played when offered |
|---|---|---|---|---|---|
| Dark Armed Dragon | Monster | 5 | 110 | 7% | 100% |
| Advanced Ritual Art | Spell | 5 | 121 | 8% | 90% |
| Book of Life | Spell | 3 | 120 | 8% | 80% |
| Earth Chant | Spell | 3 | 136 | 5% | 86% |
| Eternal Rest | Spell | 2 | 126 | 17% | 68% |
| Ritual Foregone | Spell | 2 | 121 | 8% | 70% |
| Token Thanksgiving | Spell | 2 | 134 | 5% | 71% |
| Toon Table of Contents | Spell | 2 | 124 | 98% | 100% |

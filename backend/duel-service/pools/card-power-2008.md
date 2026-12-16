# Card power: tcg-2008-03.csv

200000 duels between generic bots with Gauntlet-style decks (199727 decided; the rest drawn or unfinished). 2594 of 2594 draftable Main Deck cards were drawn in at least 50 duels and measured. Written by `cardPower` (YGO-207); how it works and how to read it: `docs/card-power.md`.

**IWD** (improvement when drawn): the win rate in duels the card reached its player's hand, minus the win rate in duels its deck held it but it never did. **Shrunk**: the IWD pulled toward its tier's average as far as its sample leaves room for chance. **Suggested**: the tier from 1 to 3 of its kind whose average is nearest the shrunk IWD (tiers 4 to 6 came from the ban list, so cards aren't moved into or out of them). **Played**: how often a drawn card was played (summoned, set or activated); a low number can mean the bots don't know how to use it, rather than that it's weak.

## Tier averages

IWD by tier within each kind (cards measured). If the tiers are right, it rises with the tier.

| Kind | 1 | 2 | 3 | 4 | 5 | 6 |
|---|---|---|---|---|---|---|
| Monster | -0.4 ± 0.3 (578) | +1.8 ± 0.1 (705) | +6.6 ± 0.1 (133) | +4.7 ± 0.2 (83) | +3.2 ± 0.4 (25) | +7.5 ± 0.7 (7) |
| Spell | -4.1 ± 0.5 (235) | -3.2 ± 0.2 (200) | -2.1 ± 0.2 (87) | +3.3 ± 0.4 (34) | +1.2 ± 0.5 (24) | +3.6 ± 0.6 (13) |
| Trap | -3.7 ± 0.6 (184) | -3.3 ± 0.2 (160) | -1.6 ± 0.2 (78) | +3.4 ± 0.4 (22) | +4.5 ± 0.5 (20) | +0.1 ± 0.8 (6) |

Spread of true IWDs within a tier (what the shrinking assumes): Monster 3.5, Spell 3.3, Trap 3.4.

## Tiers 1 to 3: maybe underrated (66)

Unlimited cards whose shrunk IWD reaches a higher tier's average, by more than 3 standard errors. Biggest gap first; at most 25 per kind here, all of them in the CSV (`flagged`).

**Monsters (36)**

| Card | Kind | Tier | Suggested | IWD | Tier's IWD | Shrunk | z | Win drawn | Drawn | Played |
|---|---|---|---|---|---|---|---|---|---|---|
| Jirai Gumo | Monster | 2 | 3 | +18.1 ± 2.8 | +1.8 | +15.8 | +11.3 | 68.5% | 1537 | 97% |
| Dark Elf | Monster | 2 | 3 | +14.8 ± 2.9 | +1.8 | +12.9 | +8.7 | 64.6% | 1479 | 96% |
| Gravekeeper's Guard | Monster | 2 | 3 | +13.0 ± 3.0 | +1.8 | +11.3 | +7.4 | 60.7% | 1488 | 84% |
| Shadowknight Archfiend | Monster | 2 | 3 | +12.5 ± 2.9 | +1.8 | +10.9 | +7.2 | 63.2% | 1569 | 96% |
| The Fiend Megacyber | Monster | 2 | 3 | +11.6 ± 3.0 | +1.8 | +10.1 | +6.4 | 60.3% | 1480 | 79% |
| V-Tiger Jet | Monster | 2 | 3 | +10.6 ± 3.0 | +1.8 | +9.2 | +5.8 | 59.1% | 1454 | 95% |
| Toon Goblin Attack Force | Monster | 1 | 3 | +15.5 ± 7.6 | -0.4 | +6.8 | +4.1 | 63.7% | 223 | 95% |
| Cyber Gymnast | Monster | 2 | 3 | +10.2 ± 3.0 | +1.8 | +8.9 | +5.5 | 59.7% | 1517 | 89% |
| Morphing Jar #2 | Monster | 2 | 3 | +10.2 ± 3.0 | +1.8 | +8.8 | +5.5 | 59.3% | 1479 | 76% |
| Revival Jam | Monster | 2 | 3 | +10.1 ± 3.0 | +1.8 | +8.8 | +5.5 | 57.9% | 1508 | 90% |
| Getsu Fuhma | Monster | 2 | 3 | +9.7 ± 3.0 | +1.8 | +8.5 | +5.2 | 58.1% | 1507 | 93% |
| Amazoness Paladin | Monster | 2 | 3 | +9.4 ± 3.0 | +1.8 | +8.2 | +5.0 | 57.2% | 1529 | 93% |
| Wall of Illusion | Monster | 2 | 3 | +9.4 ± 3.0 | +1.8 | +8.2 | +5.0 | 58.9% | 1490 | 88% |
| Evil HERO Infernal Prodigy | Monster | 2 | 3 | +8.8 ± 2.9 | +1.8 | +7.8 | +4.7 | 56.3% | 1562 | 91% |
| Yomi Ship | Monster | 2 | 3 | +8.6 ± 3.0 | +1.8 | +7.6 | +4.5 | 57.6% | 1474 | 87% |
| Gladiator Beast Hoplomus | Monster | 2 | 3 | +8.6 ± 3.0 | +1.8 | +7.5 | +4.5 | 56.5% | 1500 | 88% |
| Giant Soldier of Stone | Monster | 2 | 3 | +8.6 ± 3.0 | +1.8 | +7.5 | +4.5 | 57.3% | 1519 | 93% |
| Golden Flying Fish | Monster | 2 | 3 | +8.5 ± 3.0 | +1.8 | +7.4 | +4.3 | 56.8% | 1453 | 95% |
| Anteatereatingant | Monster | 2 | 3 | +8.5 ± 3.0 | +1.8 | +7.4 | +4.4 | 57.4% | 1475 | 69% |
| Gemini Summoner | Monster | 2 | 3 | +8.5 ± 3.0 | +1.8 | +7.4 | +4.4 | 58.9% | 1440 | 88% |
| Kelbek | Monster | 2 | 3 | +8.5 ± 3.0 | +1.8 | +7.4 | +4.4 | 57.8% | 1494 | 94% |
| Phantom Beast Thunder-Pegasus | Monster | 2 | 3 | +8.4 ± 3.0 | +1.8 | +7.4 | +4.4 | 56.4% | 1499 | 89% |
| Steel Scorpion | Monster | 1 | 3 | +13.5 ± 8.5 | -0.4 | +5.1 | +3.2 | 54.9% | 184 | 83% |
| Pitch-Black Warwolf | Monster | 2 | 3 | +8.2 ± 3.0 | +1.8 | +7.2 | +4.2 | 57.2% | 1483 | 90% |
| Old Vindictive Magician | Monster | 2 | 3 | +8.2 ± 3.0 | +1.8 | +7.2 | +4.2 | 57.6% | 1521 | 78% |

**Spells (14)**

| Card | Kind | Tier | Suggested | IWD | Tier's IWD | Shrunk | z | Win drawn | Drawn | Played |
|---|---|---|---|---|---|---|---|---|---|---|
| Stim-Pack | Spell | 2 | 3 | +8.4 ± 2.4 | -3.2 | +7.0 | +9.6 | 58.5% | 2332 | 68% |
| Clock Tower Prison | Spell | 2 | 3 | +8.2 ± 2.4 | -3.2 | +6.8 | +9.5 | 59.7% | 2394 | 99% |
| Sword of Deep-Seated | Spell | 2 | 3 | +8.1 ± 2.3 | -3.2 | +6.7 | +9.5 | 57.9% | 2454 | 70% |
| Gravity Axe - Grarl | Spell | 2 | 3 | +6.8 ± 2.3 | -3.2 | +5.6 | +8.4 | 58.0% | 2444 | 64% |
| Lucky Iron Axe | Spell | 2 | 3 | +6.5 ± 2.3 | -3.2 | +5.3 | +8.2 | 56.7% | 2464 | 64% |
| D.D. Borderline | Spell | 2 | 3 | +6.3 ± 2.4 | -3.2 | +5.1 | +7.8 | 56.1% | 2357 | 50% |
| Wicked-Breaking Flamberge - Baou | Spell | 2 | 3 | +5.3 ± 2.4 | -3.2 | +4.3 | +7.1 | 56.0% | 2373 | 63% |
| Butterfly Dagger - Elma | Spell | 1 | 3 | +9.6 ± 7.4 | -4.1 | +1.7 | +3.6 | 57.0% | 256 | 60% |
| Autonomous Action Unit | Spell | 2 | 3 | +2.2 ± 2.4 | -3.2 | +1.5 | +4.5 | 53.4% | 2453 | 58% |
| Paralyzing Potion | Spell | 2 | 3 | +1.9 ± 2.4 | -3.2 | +1.3 | +4.3 | 51.9% | 2445 | 59% |
| Invigoration | Spell | 2 | 3 | +1.6 ± 2.4 | -3.2 | +1.0 | +4.0 | 51.5% | 2398 | 25% |
| Different Dimension Gate | Spell | 2 | 3 | +1.1 ± 2.4 | -3.2 | +0.6 | +3.6 | 50.4% | 2453 | 41% |
| Vicious Claw | Spell | 2 | 3 | +0.8 ± 2.4 | -3.2 | +0.3 | +3.3 | 52.2% | 2445 | 54% |
| Question | Spell | 2 | 3 | +0.5 ± 2.4 | -3.2 | +0.1 | +3.1 | 50.5% | 2321 | 75% |

**Traps (16)**

| Card | Kind | Tier | Suggested | IWD | Tier's IWD | Shrunk | z | Win drawn | Drawn | Played |
|---|---|---|---|---|---|---|---|---|---|---|
| Eliminating the League | Trap | 2 | 3 | +8.4 ± 2.4 | -3.3 | +7.1 | +9.7 | 59.5% | 2308 | 91% |
| Metalmorph | Trap | 2 | 3 | +7.3 ± 2.4 | -3.3 | +6.1 | +8.8 | 57.8% | 2344 | 91% |
| Zero Gravity | Trap | 2 | 3 | +6.6 ± 2.4 | -3.3 | +5.5 | +8.2 | 56.6% | 2378 | 91% |
| Forced Back | Trap | 2 | 3 | +6.5 ± 2.4 | -3.3 | +5.4 | +8.1 | 55.6% | 2343 | 92% |
| Mirror Wall | Trap | 2 | 3 | +6.4 ± 2.4 | -3.3 | +5.3 | +8.1 | 57.1% | 2396 | 92% |
| No Entry!! | Trap | 2 | 3 | +6.2 ± 2.4 | -3.3 | +5.1 | +7.9 | 57.6% | 2396 | 93% |
| Needle Wall | Trap | 2 | 3 | +5.9 ± 2.4 | -3.3 | +4.9 | +7.7 | 57.6% | 2422 | 92% |
| Rivalry of Warlords | Trap | 2 | 3 | +3.8 ± 2.4 | -3.3 | +3.0 | +5.9 | 54.8% | 2418 | 92% |
| Security Orb | Trap | 2 | 3 | +3.1 ± 2.4 | -3.3 | +2.3 | +5.2 | 53.4% | 2366 | 92% |
| Shield Spear | Trap | 2 | 3 | +2.3 ± 2.4 | -3.3 | +1.6 | +4.6 | 52.5% | 2382 | 91% |
| Reinforcements | Trap | 2 | 3 | +2.0 ± 2.4 | -3.3 | +1.4 | +4.4 | 51.9% | 2431 | 92% |
| Ominous Fortunetelling | Trap | 2 | 3 | +1.4 ± 2.4 | -3.3 | +0.9 | +3.9 | 51.7% | 2452 | 91% |
| Level Conversion Lab | Trap | 2 | 3 | +1.2 ± 2.4 | -3.3 | +0.7 | +3.7 | 51.4% | 2370 | 91% |
| Curse of Aging | Trap | 2 | 3 | +1.2 ± 2.4 | -3.3 | +0.7 | +3.7 | 53.0% | 2360 | 91% |
| Conscription | Trap | 2 | 3 | +0.9 ± 2.4 | -3.3 | +0.4 | +3.5 | 51.1% | 2423 | 92% |
| Interdimensional Matter Transporter | Trap | 2 | 3 | +0.6 ± 2.4 | -3.3 | +0.2 | +3.2 | 51.3% | 2373 | 92% |


## Tiers 1 to 3: maybe overrated (144)

Unlimited cards whose shrunk IWD falls to a lower tier's average. Check **Played** first: a card the bots rarely play measures the bots, not the card.

### Played often (in a quarter or more of the duels drawn)

**Monsters (23)**

| Card | Kind | Tier | Suggested | IWD | Tier's IWD | Shrunk | z | Win drawn | Drawn | Played |
|---|---|---|---|---|---|---|---|---|---|---|
| Grinder Golem | Monster | 2 | 1 | -33.8 ± 2.5 | +1.8 | -29.8 | -28.2 | 15.8% | 1511 | 95% |
| D.D. Guide | Monster | 2 | 1 | -9.3 ± 3.0 | +1.8 | -7.6 | -7.3 | 38.5% | 1475 | 93% |
| Dark Dust Spirit | Monster | 2 | 1 | -7.2 ± 3.0 | +1.8 | -5.8 | -5.9 | 41.0% | 1454 | 42% |
| Hysteric Fairy | Monster | 3 | 1 | -1.1 ± 1.4 | +6.6 | -0.8 | -10.9 | 47.4% | 7050 | 95% |
| Armor Exe | Monster | 2 | 1 | -6.7 ± 2.9 | +1.8 | -5.4 | -5.6 | 41.7% | 1548 | 97% |
| Neo Aqua Madoor | Monster | 2 | 1 | -6.3 ± 2.9 | +1.8 | -5.1 | -5.5 | 42.4% | 1598 | 28% |
| Kuriboh | Monster | 3 | 1 | -0.4 ± 1.4 | +6.6 | -0.1 | -9.9 | 48.4% | 7087 | 86% |
| Archfiend General | Monster | 2 | 1 | -6.0 ± 3.0 | +1.8 | -4.7 | -5.1 | 41.9% | 1527 | 96% |
| Swarm of Locusts | Monster | 3 | 1 | +0.1 ± 1.4 | +6.6 | +0.4 | -9.1 | 49.3% | 6925 | 80% |
| Boar Soldier | Monster | 2 | 1 | -5.4 ± 3.0 | +1.8 | -4.3 | -4.8 | 41.9% | 1523 | 97% |
| Airknight Parshath | Monster | 3 | 2 | +0.5 ± 1.4 | +6.6 | +0.8 | -8.6 | 49.9% | 7061 | 41% |
| Divine Dragon - Excelion | Monster | 2 | 1 | -4.9 ± 3.0 | +1.8 | -3.9 | -4.4 | 45.1% | 1535 | 28% |
| Dark Red Enchanter | Monster | 3 | 2 | +0.8 ± 1.4 | +6.6 | +1.0 | -8.2 | 50.2% | 7057 | 35% |
| Golden Homunculus | Monster | 2 | 1 | -4.8 ± 3.0 | +1.8 | -3.8 | -4.4 | 45.1% | 1560 | 29% |
| Byser Shock | Monster | 2 | 1 | -4.7 ± 3.0 | +1.8 | -3.7 | -4.3 | 43.5% | 1544 | 26% |
| D.D. Crow | Monster | 2 | 1 | -4.2 ± 3.0 | +1.8 | -3.3 | -4.0 | 45.6% | 1540 | 96% |
| Decoy Dragon | Monster | 2 | 1 | -4.1 ± 3.0 | +1.8 | -3.1 | -3.8 | 44.6% | 1448 | 59% |
| Royal Magical Library | Monster | 2 | 1 | -3.8 ± 2.9 | +1.8 | -3.0 | -3.7 | 46.3% | 1581 | 87% |
| Criosphinx | Monster | 2 | 1 | -3.7 ± 3.0 | +1.8 | -2.8 | -3.6 | 46.7% | 1482 | 27% |
| Needle Burrower | Monster | 2 | 1 | -3.1 ± 3.0 | +1.8 | -2.4 | -3.2 | 46.1% | 1473 | 35% |
| Samsara Lotus | Monster | 2 | 1 | -3.1 ± 3.1 | +1.8 | -2.3 | -3.1 | 46.6% | 1419 | 78% |
| The Unhappy Maiden | Monster | 2 | 1 | -3.0 ± 3.0 | +1.8 | -2.2 | -3.1 | 46.4% | 1509 | 78% |
| B.E.S. Tetran | Monster | 2 | 1 | -2.9 ± 3.0 | +1.8 | -2.1 | -3.1 | 45.9% | 1531 | 38% |

**Spells (18)**

| Card | Kind | Tier | Suggested | IWD | Tier's IWD | Shrunk | z | Win drawn | Drawn | Played |
|---|---|---|---|---|---|---|---|---|---|---|
| Card of Sanctity | Spell | 2 | 1 | -25.5 ± 2.2 | -3.2 | -23.2 | -20.0 | 25.8% | 2365 | 97% |
| Mystik Wok | Spell | 3 | 1 | -17.1 ± 1.6 | -2.1 | -16.2 | -18.2 | 34.6% | 4853 | 91% |
| Mind Control | Spell | 3 | 1 | -8.4 ± 1.6 | -2.1 | -8.0 | -7.5 | 42.4% | 4935 | 83% |
| Graceful Dice | Spell | 3 | 1 | -6.8 ± 1.7 | -2.1 | -6.5 | -5.6 | 44.0% | 4943 | 91% |
| Exchange | Spell | 3 | 1 | -6.5 ± 1.7 | -2.1 | -6.2 | -5.2 | 44.5% | 4887 | 93% |
| Six Samurai United | Spell | 3 | 1 | -6.1 ± 1.7 | -2.1 | -5.8 | -4.7 | 44.2% | 4876 | 95% |
| Ring of Defense | Spell | 2 | 1 | -7.1 ± 2.4 | -3.2 | -6.6 | -3.2 | 44.9% | 2375 | 91% |
| Burial from a Different Dimension | Spell | 3 | 1 | -5.6 ± 1.7 | -2.1 | -5.4 | -4.1 | 46.3% | 4897 | 91% |
| Symbols of Duty | Spell | 3 | 1 | -5.6 ± 1.7 | -2.1 | -5.4 | -4.1 | 45.3% | 4940 | 32% |
| Colosseum - Cage of the Gladiator Beasts | Spell | 2 | 1 | -6.9 ± 2.4 | -3.2 | -6.5 | -3.0 | 44.6% | 2402 | 91% |
| Samsara | Spell | 2 | 1 | -6.9 ± 2.3 | -3.2 | -6.4 | -3.0 | 44.6% | 2491 | 96% |
| A Feather of the Phoenix | Spell | 3 | 1 | -5.2 ± 1.6 | -2.1 | -5.0 | -3.6 | 45.3% | 5004 | 76% |
| Order to Charge | Spell | 3 | 1 | -5.0 ± 1.6 | -2.1 | -4.8 | -3.4 | 46.0% | 5032 | 92% |
| Harpies' Hunting Ground | Spell | 3 | 1 | -4.9 ± 1.6 | -2.1 | -4.8 | -3.4 | 45.2% | 5127 | 92% |
| Pandemonium | Spell | 3 | 1 | -4.8 ± 1.7 | -2.1 | -4.7 | -3.3 | 45.6% | 4970 | 92% |
| Dark World Lightning | Spell | 3 | 1 | -4.8 ± 1.7 | -2.1 | -4.6 | -3.2 | 46.2% | 4916 | 63% |
| Dark World Dealings | Spell | 3 | 1 | -4.7 ± 1.7 | -2.1 | -4.5 | -3.1 | 46.1% | 5000 | 52% |
| Fusion Gate | Spell | 3 | 1 | -4.7 ± 1.7 | -2.1 | -4.5 | -3.0 | 46.3% | 4913 | 92% |

**Traps (25)**

| Card | Kind | Tier | Suggested | IWD | Tier's IWD | Shrunk | z | Win drawn | Drawn | Played |
|---|---|---|---|---|---|---|---|---|---|---|
| Destruction Ring | Trap | 2 | 1 | -16.5 ± 2.3 | -3.3 | -15.1 | -11.2 | 34.5% | 2345 | 92% |
| Altar for Tribute | Trap | 2 | 1 | -15.0 ± 2.3 | -3.3 | -13.7 | -9.9 | 35.4% | 2348 | 93% |
| D.D. Trap Hole | Trap | 2 | 1 | -11.3 ± 2.3 | -3.3 | -10.5 | -6.8 | 40.0% | 2452 | 92% |
| Dark Spirit Art - Greed | Trap | 2 | 1 | -9.5 ± 2.4 | -3.3 | -8.8 | -5.1 | 40.9% | 2312 | 84% |
| Chain Destruction | Trap | 3 | 1 | -6.0 ± 1.8 | -1.6 | -5.7 | -4.9 | 45.6% | 4302 | 93% |
| Dragon's Rage | Trap | 3 | 1 | -5.8 ± 1.7 | -1.6 | -5.6 | -4.8 | 44.8% | 4501 | 91% |
| Burst Breath | Trap | 3 | 1 | -5.8 ± 1.7 | -1.6 | -5.5 | -4.7 | 45.9% | 4433 | 83% |
| Chthonian Polymer | Trap | 3 | 1 | -5.7 ± 1.8 | -1.6 | -5.4 | -4.6 | 45.0% | 4367 | 83% |
| Judgment of Anubis | Trap | 3 | 1 | -5.6 ± 1.8 | -1.6 | -5.4 | -4.5 | 45.0% | 4388 | 91% |
| Tower of Babel | Trap | 2 | 1 | -7.3 ± 2.4 | -3.3 | -6.8 | -3.3 | 44.4% | 2402 | 91% |
| Chain Burst | Trap | 3 | 1 | -5.3 ± 1.7 | -1.6 | -5.0 | -4.2 | 45.2% | 4419 | 92% |
| Icarus Attack | Trap | 3 | 1 | -5.2 ± 1.8 | -1.6 | -4.9 | -4.0 | 45.5% | 4382 | 92% |
| Justi-Break | Trap | 3 | 1 | -5.1 ± 1.8 | -1.6 | -4.9 | -4.0 | 45.1% | 4345 | 92% |
| Non-Fusion Area | Trap | 2 | 1 | -7.0 ± 2.3 | -3.3 | -6.6 | -3.1 | 44.2% | 2493 | 92% |
| Dark Mirror Force | Trap | 3 | 1 | -5.1 ± 1.8 | -1.6 | -4.8 | -3.9 | 45.5% | 4402 | 92% |
| Drastic Drop Off | Trap | 3 | 1 | -5.0 ± 1.8 | -1.6 | -4.8 | -3.8 | 45.7% | 4359 | 91% |
| Blasting Fuse | Trap | 3 | 1 | -5.0 ± 1.8 | -1.6 | -4.8 | -3.8 | 45.5% | 4383 | 92% |
| Call of the Earthbound | Trap | 3 | 1 | -4.9 ± 1.8 | -1.6 | -4.7 | -3.7 | 46.2% | 4355 | 93% |
| Common Charity | Trap | 3 | 1 | -4.9 ± 1.8 | -1.6 | -4.6 | -3.6 | 46.3% | 4214 | 30% |
| Cross Counter | Trap | 3 | 1 | -4.8 ± 1.8 | -1.6 | -4.6 | -3.6 | 46.6% | 4315 | 92% |
| Curse of Darkness | Trap | 3 | 1 | -4.6 ± 1.8 | -1.6 | -4.4 | -3.4 | 45.9% | 4342 | 92% |
| Mask of Restrict | Trap | 3 | 1 | -4.6 ± 1.7 | -1.6 | -4.4 | -3.4 | 45.8% | 4449 | 92% |
| Counter Counter | Trap | 3 | 1 | -4.5 ± 1.8 | -1.6 | -4.3 | -3.3 | 45.9% | 4379 | 92% |
| DNA Transplant | Trap | 3 | 1 | -4.5 ± 1.8 | -1.6 | -4.3 | -3.3 | 45.6% | 4373 | 92% |
| DNA Surgery | Trap | 3 | 1 | -4.3 ± 1.7 | -1.6 | -4.1 | -3.1 | 45.6% | 4463 | 91% |

### Rarely played: the bots can't use them, or a random deck can't support them

**Monsters (75)**

| Card | Kind | Tier | Suggested | IWD | Tier's IWD | Shrunk | z | Win drawn | Drawn | Played |
|---|---|---|---|---|---|---|---|---|---|---|
| The Wicked Eraser | Monster | 3 | 1 | -4.7 ± 1.4 | +6.6 | -4.2 | -15.9 | 44.6% | 7112 | 8% |
| Uria, Lord of Searing Flames | Monster | 3 | 1 | -4.5 ± 1.4 | +6.6 | -4.1 | -15.6 | 44.9% | 6922 | 0% |
| Raviel, Lord of Phantasms | Monster | 3 | 1 | -4.4 ± 1.4 | +6.6 | -3.9 | -15.5 | 45.3% | 7094 | 1% |
| Black Luster Soldier | Monster | 3 | 1 | -4.1 ± 1.4 | +6.6 | -3.7 | -15.3 | 45.4% | 7425 | 1% |
| The Wicked Dreadroot | Monster | 3 | 1 | -3.7 ± 1.4 | +6.6 | -3.3 | -14.6 | 45.6% | 7237 | 9% |
| The Wicked Avatar | Monster | 3 | 1 | -2.9 ± 1.4 | +6.6 | -2.5 | -13.2 | 46.2% | 6890 | 5% |
| Levia-Dragon - Daedalus | Monster | 3 | 1 | -2.8 ± 1.4 | +6.6 | -2.5 | -13.4 | 46.4% | 7109 | 17% |
| Guardian Angel Joan | Monster | 3 | 1 | -2.8 ± 1.4 | +6.6 | -2.5 | -13.3 | 47.0% | 7140 | 19% |
| Dark Master - Zorc | Monster | 3 | 1 | -2.8 ± 1.4 | +6.6 | -2.5 | -13.6 | 46.2% | 7598 | 1% |
| Brain Crusher | Monster | 3 | 1 | -2.6 ± 1.4 | +6.6 | -2.3 | -13.0 | 46.4% | 6990 | 14% |
| Black Tyranno | Monster | 3 | 1 | -2.5 ± 1.4 | +6.6 | -2.1 | -12.8 | 46.7% | 7019 | 16% |
| Voltanis the Adjudicator | Monster | 3 | 1 | -2.0 ± 1.4 | +6.6 | -1.7 | -12.2 | 47.2% | 7139 | 19% |
| Majestic Mech - Goryu | Monster | 3 | 1 | -1.8 ± 1.4 | +6.6 | -1.4 | -11.9 | 47.8% | 7235 | 22% |
| Cloudian - Nimbusman | Monster | 2 | 1 | -7.6 ± 3.0 | +1.8 | -6.1 | -6.2 | 42.3% | 1534 | 14% |
| Barrel Dragon | Monster | 3 | 1 | -1.5 ± 1.4 | +6.6 | -1.2 | -11.4 | 47.8% | 7055 | 17% |
| Emes the Infinity | Monster | 3 | 1 | -1.5 ± 1.4 | +6.6 | -1.2 | -11.4 | 47.4% | 7034 | 15% |
| Gilford the Lightning | Monster | 3 | 1 | -1.4 ± 1.4 | +6.6 | -1.1 | -11.4 | 47.5% | 7262 | 18% |
| Darklord Zerato | Monster | 3 | 1 | -1.3 ± 1.4 | +6.6 | -1.0 | -11.2 | 47.5% | 7069 | 18% |
| Invader of Darkness | Monster | 3 | 1 | -1.3 ± 1.4 | +6.6 | -1.0 | -11.2 | 47.8% | 7126 | 21% |
| Helios Duo Megistus | Monster | 2 | 1 | -7.2 ± 3.0 | +1.8 | -5.8 | -5.9 | 44.0% | 1501 | 3% |
| Metal Shooter | Monster | 3 | 1 | -1.1 ± 1.4 | +6.6 | -0.8 | -10.9 | 47.9% | 7199 | 11% |
| Exxod, Master of The Guard | Monster | 2 | 1 | -6.7 ± 2.9 | +1.8 | -5.4 | -5.7 | 44.4% | 1583 | 1% |
| Sword Hunter | Monster | 3 | 1 | -0.8 ± 1.4 | +6.6 | -0.5 | -10.5 | 47.6% | 7045 | 15% |
| Spiral Serpent | Monster | 3 | 1 | -0.8 ± 1.4 | +6.6 | -0.5 | -10.6 | 48.2% | 7285 | 21% |
| Armed Dragon LV7 | Monster | 2 | 1 | -6.4 ± 3.0 | +1.8 | -5.1 | -5.4 | 43.3% | 1493 | 0% |

**Spells (3)**

| Card | Kind | Tier | Suggested | IWD | Tier's IWD | Shrunk | z | Win drawn | Drawn | Played |
|---|---|---|---|---|---|---|---|---|---|---|
| Stamping Destruction | Spell | 3 | 1 | -5.5 ± 1.7 | -2.1 | -5.3 | -4.0 | 45.4% | 4932 | 11% |
| Dark Fusion | Spell | 3 | 1 | -4.8 ± 1.7 | -2.1 | -4.6 | -3.2 | 46.5% | 4909 | 0% |
| Earthquake | Spell | 3 | 1 | -4.7 ± 1.7 | -2.1 | -4.6 | -3.1 | 46.0% | 4958 | 14% |

**Traps (0)**

None.


## Tiers 4 to 6 that measure below playable (65)

Tiers 4 to 6 came from the ban list, so no tier is suggested for them. These measure below their kind's tier-2 average. Played rarely: the bots can't use them, or a random deck can't support them (tribute fodder, Fusion Monsters, a ritual's pieces). Played often: worth a look.

| Card | Kind | Tier | IWD | Shrunk | Tier 2's IWD | Drawn | Played |
|---|---|---|---|---|---|---|---|
| Guardian Sphinx | Monster | 4 | -2.9 ± 1.9 | -2.4 | +1.8 | 3733 | 1% |
| Destiny HERO - Plasma | Monster | 4 | -2.8 ± 1.9 | -2.2 | +1.8 | 3741 | 32% |
| Swift Gaia the Fierce Knight | Monster | 4 | -2.6 ± 1.9 | -2.1 | +1.8 | 3761 | 18% |
| Right Arm of the Forbidden One | Monster | 5 | -2.4 ± 1.9 | -2.0 | +1.8 | 3716 | 78% |
| Tyler the Great Warrior | Monster | 4 | -2.5 ± 1.9 | -2.0 | +1.8 | 3714 | 20% |
| Horus the Black Flame Dragon LV8 | Monster | 4 | -2.3 ± 1.9 | -1.8 | +1.8 | 3850 | 0% |
| The Creator | Monster | 4 | -2.2 ± 1.9 | -1.7 | +1.8 | 3826 | 14% |
| Cyber-Stein | Monster | 5 | -2.1 ± 1.9 | -1.7 | +1.8 | 3723 | 80% |
| Lava Golem | Monster | 4 | -2.1 ± 1.9 | -1.6 | +1.8 | 3849 | 61% |
| Magical Scientist | Monster | 5 | -1.8 ± 1.9 | -1.5 | +1.8 | 3745 | 79% |
| Belial - Marquis of Darkness | Monster | 4 | -1.9 ± 1.9 | -1.4 | +1.8 | 3672 | 17% |
| Demise, King of Armageddon | Monster | 5 | -1.5 ± 1.9 | -1.2 | +1.8 | 3854 | 1% |
| Dark Magician of Chaos | Monster | 4 | -1.5 ± 1.9 | -1.0 | +1.8 | 3816 | 19% |
| Gogiga Gagagigo | Monster | 4 | -1.4 ± 1.9 | -1.0 | +1.8 | 3792 | 21% |
| Right Leg of the Forbidden One | Monster | 5 | -1.3 ± 1.9 | -0.9 | +1.8 | 3690 | 77% |
| Ancient Gear Gadjiltron Dragon | Monster | 4 | -1.3 ± 1.9 | -0.9 | +1.8 | 3753 | 22% |
| Evil HERO Malicious Edge | Monster | 4 | -1.3 ± 1.9 | -0.9 | +1.8 | 3776 | 15% |
| Tyrant Dragon | Monster | 4 | -1.2 ± 1.9 | -0.8 | +1.8 | 3733 | 20% |
| Cloudian - Eye of the Typhoon | Monster | 4 | -1.1 ± 1.9 | -0.7 | +1.8 | 3892 | 22% |
| Elemental HERO Bladedge | Monster | 4 | -1.1 ± 1.9 | -0.7 | +1.8 | 3827 | 15% |
| Dark Horus | Monster | 4 | -1.1 ± 1.9 | -0.7 | +1.8 | 3795 | 21% |
| Dark Armed Dragon | Monster | 5 | -1.0 ± 1.9 | -0.7 | +1.8 | 3757 | 8% |
| Ultimate Tyranno | Monster | 4 | -1.1 ± 1.9 | -0.7 | +1.8 | 3732 | 22% |
| Magician of Faith | Monster | 6 | -1.2 ± 1.9 | -0.6 | +1.8 | 3696 | 79% |
| Left Arm of the Forbidden One | Monster | 5 | -0.9 ± 1.9 | -0.6 | +1.8 | 3633 | 77% |
| Doom Dozer | Monster | 4 | -0.9 ± 1.9 | -0.5 | +1.8 | 3695 | 1% |
| Left Leg of the Forbidden One | Monster | 5 | -0.7 ± 1.9 | -0.4 | +1.8 | 3761 | 77% |
| Green Baboon, Defender of the Forest | Monster | 5 | -0.7 ± 1.9 | -0.4 | +1.8 | 3703 | 17% |
| Van'Dalgyon the Dark Dragon Lord | Monster | 4 | -0.8 ± 1.9 | -0.4 | +1.8 | 3690 | 17% |
| Blue-Eyes White Dragon | Monster | 4 | -0.8 ± 1.9 | -0.4 | +1.8 | 3911 | 23% |
| Exodia the Forbidden One | Monster | 5 | -0.4 ± 1.9 | -0.1 | +1.8 | 3648 | 85% |
| Light and Darkness Dragon | Monster | 4 | -0.4 ± 1.9 | -0.0 | +1.8 | 3694 | 18% |
| Destiny HERO - Disk Commander | Monster | 4 | -0.3 ± 1.9 | +0.0 | +1.8 | 3696 | 77% |
| Super Conductor Tyranno | Monster | 4 | -0.3 ± 1.9 | +0.0 | +1.8 | 3896 | 24% |
| Ancient Gear Golem | Monster | 4 | -0.0 ± 1.9 | +0.3 | +1.8 | 3691 | 21% |
| Treeborn Frog | Monster | 5 | +0.1 ± 1.9 | +0.3 | +1.8 | 3714 | 78% |
| Mask of Darkness | Monster | 4 | +0.7 ± 1.9 | +1.0 | +1.8 | 3755 | 77% |
| Marauding Captain | Monster | 4 | +0.7 ± 1.9 | +1.0 | +1.8 | 3735 | 87% |
| Chaos Emperor Dragon - Envoy of the End | Monster | 6 | +0.6 ± 1.9 | +1.1 | +1.8 | 3782 | 23% |
| Cyber Valley | Monster | 4 | +1.2 ± 1.9 | +1.4 | +1.8 | 3719 | 60% |
| Dark Driceratops | Monster | 4 | +1.2 ± 1.9 | +1.4 | +1.8 | 3653 | 51% |
| Sinister Serpent | Monster | 5 | +1.4 ± 1.9 | +1.5 | +1.8 | 3732 | 86% |
| Armageddon Knight | Monster | 4 | +1.3 ± 1.9 | +1.5 | +1.8 | 3805 | 91% |
| Millennium Scorpion | Monster | 4 | +1.5 ± 1.9 | +1.7 | +1.8 | 3719 | 43% |
| Magical Stone Excavation | Spell | 4 | -7.0 ± 2.2 | -5.9 | -3.2 | 2763 | 42% |
| Mirage of Nightmare | Spell | 6 | -5.8 ± 2.2 | -4.7 | -3.2 | 2747 | 96% |
| Instant Fusion | Spell | 4 | -5.5 ± 2.2 | -4.5 | -3.2 | 2755 | 0% |
| Mystic Box | Spell | 4 | -5.4 ± 2.2 | -4.5 | -3.2 | 2704 | 19% |
| Riryoku | Spell | 4 | -5.4 ± 2.2 | -4.4 | -3.2 | 2804 | 0% |
| Metamorphosis | Spell | 6 | -4.8 ± 2.2 | -3.9 | -3.2 | 2802 | 0% |
| Foolish Burial | Spell | 4 | -4.8 ± 2.2 | -3.9 | -3.2 | 2705 | 95% |
| Limiter Removal | Spell | 5 | -4.3 ± 2.2 | -3.7 | -3.2 | 2715 | 91% |
| Terraforming | Spell | 4 | -4.5 ± 2.2 | -3.6 | -3.2 | 2716 | 40% |
| The Forceful Sentry | Spell | 6 | -4.4 ± 2.2 | -3.6 | -3.2 | 2768 | 0% |
| Hand Destruction | Spell | 4 | -4.1 ± 2.2 | -3.3 | -3.2 | 2697 | 92% |
| Imperial Order | Trap | 6 | -11.5 ± 2.0 | -10.5 | -3.3 | 3189 | 92% |
| Trap Dustshoot | Trap | 5 | -6.0 ± 2.1 | -5.1 | -3.3 | 3208 | 92% |
| Exchange of the Spirit | Trap | 6 | -5.2 ± 2.0 | -4.7 | -3.3 | 3254 | 91% |
| Ojama Trio | Trap | 5 | -5.6 ± 2.1 | -4.7 | -3.3 | 3159 | 91% |
| Divine Wrath | Trap | 4 | -5.2 ± 2.1 | -4.5 | -3.3 | 3154 | 90% |
| Skill Drain | Trap | 4 | -5.2 ± 2.1 | -4.4 | -3.3 | 3127 | 90% |
| Last Turn | Trap | 6 | -4.7 ± 2.0 | -4.3 | -3.3 | 3239 | 92% |
| Black Horn of Heaven | Trap | 4 | -4.9 ± 2.1 | -4.1 | -3.3 | 3148 | 91% |
| Ceasefire | Trap | 5 | -5.0 ± 2.1 | -4.1 | -3.3 | 3156 | 92% |
| Mind Crush | Trap | 5 | -4.7 ± 2.0 | -3.9 | -3.3 | 3263 | 93% |

## For the bots: drawn, hardly ever played (132)

Tier 2 and up, drawn in 200 duels or more and played in under a tenth of them. Some can't be played from a random deck (no Fusion Monster for Instant Fusion); the rest are leads for the bots' card rules.

| Card | Kind | Tier | Played | Drawn | IWD |
|---|---|---|---|---|---|
| Blue-Eyes Shining Dragon | Monster | 2 | 0.0% | 1481 | -1.7 |
| Harpie Lady Sisters | Monster | 2 | 0.0% | 1493 | -1.9 |
| Enishi, Shien's Chancellor | Monster | 2 | 0.0% | 1513 | -1.1 |
| Archlord Zerato | Monster | 2 | 0.0% | 1533 | -6.1 |
| Fushioh Richie | Monster | 2 | 0.0% | 1540 | -4.6 |
| Jam Breeding Machine | Spell | 2 | 0.0% | 2328 | -4.6 |
| Armed Dragon LV10 | Monster | 2 | 0.0% | 1593 | -3.6 |
| Gearfried the Swordmaster | Monster | 2 | 0.0% | 1578 | -2.4 |
| Soul Release | Spell | 3 | 0.0% | 4962 | -4.1 |
| Scroll of Bewitchment | Spell | 2 | 0.0% | 2346 | -5.2 |
| Power Bond | Spell | 3 | 0.1% | 4999 | -4.4 |
| Polymerization | Spell | 2 | 0.1% | 2491 | -3.5 |
| Ring of Magnetism | Spell | 2 | 0.1% | 2378 | -3.4 |
| The Forceful Sentry | Spell | 6 | 0.1% | 2768 | -4.4 |
| Delinquent Duo | Spell | 6 | 0.1% | 2762 | -4.0 |
| Overload Fusion | Spell | 5 | 0.1% | 2745 | -3.4 |
| Heart of Clear Water | Spell | 3 | 0.1% | 4913 | -3.5 |
| Rod of Silence - Kay'est | Spell | 2 | 0.1% | 2412 | -3.5 |
| Delta Attacker | Spell | 2 | 0.1% | 2406 | -2.2 |
| Phalanx Pike | Spell | 2 | 0.1% | 2387 | -3.6 |
| Curse of Fiend | Spell | 2 | 0.1% | 2341 | -4.1 |
| Fusion Weapon | Spell | 2 | 0.1% | 2311 | -5.9 |
| Sky Scourge Enrise | Monster | 2 | 0.1% | 1513 | -5.6 |
| Dragon's Mirror | Spell | 3 | 0.1% | 4966 | -3.7 |
| Metamorphosis | Spell | 6 | 0.1% | 2802 | -4.8 |
| Mist Body | Spell | 4 | 0.1% | 2723 | -1.9 |
| The Flute of Summoning Dragon | Spell | 2 | 0.2% | 2421 | -2.3 |
| Dragged Down into the Grave | Spell | 3 | 0.2% | 4812 | -3.7 |
| Ritual Weapon | Spell | 2 | 0.2% | 2363 | -4.1 |
| Gravedigger Ghoul | Spell | 2 | 0.2% | 2355 | -3.5 |
| Rod of the Mind's Eye | Spell | 2 | 0.2% | 2343 | -1.7 |
| Horus the Black Flame Dragon LV8 | Monster | 4 | 0.2% | 3850 | -2.3 |
| Confiscation | Spell | 6 | 0.2% | 2709 | -3.7 |
| Fairy Meteor Crush | Spell | 2 | 0.2% | 2343 | -4.1 |
| Instant Fusion | Spell | 4 | 0.2% | 2755 | -5.5 |
| Card Destruction | Spell | 5 | 0.2% | 2692 | -2.8 |
| Dark Calling | Spell | 2 | 0.2% | 2451 | -3.5 |
| Soul of Fire | Spell | 2 | 0.2% | 2447 | -6.2 |
| Necklace of Command | Spell | 2 | 0.2% | 2429 | -3.5 |
| Wild Nature's Release | Spell | 2 | 0.2% | 2425 | -5.1 |
| Germ Infection | Spell | 2 | 0.3% | 2395 | -6.1 |
| Nitro Unit | Spell | 2 | 0.3% | 2386 | -3.2 |
| Linear Accelerator Cannon | Spell | 2 | 0.3% | 2373 | -2.3 |
| Sorcerer of Dark Magic | Monster | 2 | 0.3% | 1566 | -0.6 |
| Sky Scourge Norleras | Monster | 2 | 0.3% | 1552 | -4.2 |
| Re-Fusion | Spell | 2 | 0.3% | 2325 | -3.8 |
| Dark Fusion | Spell | 3 | 0.3% | 4909 | -4.8 |
| Armed Dragon LV7 | Monster | 2 | 0.3% | 1493 | -6.4 |
| Thunder Crash | Spell | 2 | 0.3% | 2483 | -3.5 |
| Over Destiny | Spell | 2 | 0.3% | 2472 | -3.0 |
| Riryoku | Spell | 4 | 0.3% | 2804 | -5.4 |
| Fusion Recovery | Spell | 2 | 0.3% | 2336 | -4.9 |
| Fulfillment of the Contract | Spell | 3 | 0.3% | 4966 | -3.4 |
| Uria, Lord of Searing Flames | Monster | 3 | 0.3% | 6922 | -4.5 |
| The Beginning of the End | Spell | 2 | 0.3% | 2487 | -3.8 |
| Thousand Energy | Spell | 2 | 0.3% | 2410 | -3.9 |
| Rainbow Veil | Spell | 2 | 0.3% | 2394 | -3.2 |
| Diffusion Wave-Motion | Spell | 2 | 0.3% | 2320 | -3.7 |
| Miracle Dig | Spell | 2 | 0.4% | 2383 | -4.5 |
| Legendary Flame Lord | Monster | 2 | 0.4% | 1580 | -5.3 |
| Enchanting Fitting Room | Spell | 2 | 0.4% | 2370 | -4.8 |
| Masked Beast Des Gardius | Monster | 2 | 0.4% | 1544 | -1.9 |
| Hamon, Lord of Striking Thunder | Monster | 2 | 0.4% | 1522 | -2.1 |
| Raregold Armor | Spell | 2 | 0.4% | 2424 | -2.8 |
| Chaos Greed | Spell | 2 | 0.4% | 2416 | -4.9 |
| Hade-Hane | Monster | 2 | 0.5% | 1438 | -3.2 |
| Recurring Nightmare | Spell | 2 | 0.5% | 2348 | -2.6 |
| Raviel, Lord of Phantasms | Monster | 3 | 0.6% | 7094 | -4.4 |
| Horn of Light | Spell | 2 | 0.6% | 2374 | -4.0 |
| Crab Turtle | Monster | 2 | 0.7% | 1507 | -5.6 |
| Cu Chulainn the Awakened | Monster | 2 | 0.7% | 1629 | -3.5 |
| Javelin Beetle | Monster | 2 | 0.8% | 1551 | -4.9 |
| Destiny HERO - Dogma | Monster | 2 | 0.8% | 1561 | -1.2 |
| The Dark Creator | Monster | 2 | 0.8% | 1561 | -4.0 |
| Dark Necrofear | Monster | 2 | 0.9% | 1498 | -5.0 |
| Guardian Sphinx | Monster | 4 | 1.0% | 3733 | -2.9 |
| Garma Sword | Monster | 2 | 1.1% | 1586 | -4.3 |
| Nobleman-Eater Bug | Monster | 2 | 1.1% | 1473 | -4.3 |
| Demise, King of Armageddon | Monster | 5 | 1.1% | 3854 | -1.5 |
| Dark Master - Zorc | Monster | 3 | 1.1% | 7598 | -2.8 |
| Doom Dozer | Monster | 4 | 1.1% | 3695 | -0.9 |
| Dark Magic Curtain | Spell | 3 | 1.2% | 4924 | -4.0 |
| Fusion Sage | Spell | 2 | 1.3% | 2414 | -2.4 |
| Exxod, Master of The Guard | Monster | 2 | 1.3% | 1583 | -6.7 |
| Magician of Black Chaos | Monster | 2 | 1.4% | 1597 | -3.0 |
| Satellite Cannon | Monster | 2 | 1.4% | 1455 | -3.2 |
| Black Luster Soldier | Monster | 3 | 1.5% | 7425 | -4.1 |
| Mystic Swordsman LV6 | Monster | 2 | 1.5% | 1535 | -4.7 |
| Lycanthrope | Monster | 2 | 1.5% | 1579 | -4.5 |
| O - Oversoul | Spell | 2 | 1.6% | 2350 | -4.2 |
| Castle Gate | Monster | 2 | 1.8% | 1527 | -4.5 |
| Ancient Gear Drill | Spell | 2 | 1.8% | 2371 | -5.6 |
| Earth Chant | Spell | 3 | 1.8% | 5228 | -1.9 |
| Salvage | Spell | 2 | 1.9% | 2427 | -4.6 |
| Contract with the Abyss | Spell | 3 | 1.9% | 5103 | -3.3 |
| Simorgh, Bird of Divinity | Monster | 2 | 2.2% | 1424 | -2.6 |
| Millennium Shield | Monster | 2 | 2.5% | 1620 | -6.1 |
| Labyrinth Wall | Monster | 2 | 2.6% | 1590 | -1.4 |
| Toon Table of Contents | Spell | 2 | 3.1% | 2302 | -3.3 |
| Helios Duo Megistus | Monster | 2 | 3.3% | 1501 | -7.2 |
| Desert Twister | Monster | 2 | 3.5% | 1493 | -5.0 |
| Ritual Foregone | Spell | 2 | 3.5% | 2342 | -3.3 |
| Destiny Draw | Spell | 3 | 3.7% | 4937 | -2.1 |
| Token Thanksgiving | Spell | 2 | 4.1% | 2482 | -4.6 |
| Advanced Ritual Art | Spell | 5 | 4.5% | 2827 | -2.1 |
| Stop Defense | Spell | 2 | 4.7% | 2431 | -3.2 |
| Burning Land | Spell | 2 | 4.9% | 2343 | -5.7 |
| Dimension Fusion | Spell | 5 | 4.9% | 2727 | -3.0 |
| Darkblaze Dragon | Monster | 2 | 5.0% | 1472 | -3.0 |
| Book of Taiyou | Spell | 3 | 5.1% | 4953 | -4.3 |
| Mass Driver | Spell | 2 | 5.2% | 2290 | -6.4 |
| The Wicked Avatar | Monster | 3 | 5.2% | 6890 | -2.9 |
| Diabolos, King of the Abyss | Monster | 2 | 5.6% | 1523 | -5.8 |
| Breath of Light | Spell | 2 | 5.6% | 2325 | -4.8 |
| Fenrir | Monster | 2 | 5.9% | 1484 | -6.1 |
| Chosen One | Spell | 2 | 6.5% | 2359 | -5.8 |
| Book of Life | Spell | 3 | 6.6% | 4814 | -1.6 |
| Dimensionhole | Spell | 2 | 7.1% | 2511 | -4.8 |
| Allure Queen LV7 | Monster | 2 | 7.5% | 1573 | -3.8 |
| Dark Armed Dragon | Monster | 5 | 7.5% | 3757 | -1.0 |
| Cestus of Dagla | Spell | 2 | 7.7% | 2408 | -2.4 |
| The Wicked Eraser | Monster | 3 | 7.9% | 7112 | -4.7 |
| System Down | Spell | 2 | 8.0% | 2474 | -2.5 |
| Destruction Cyclone | Monster | 2 | 8.0% | 1542 | -4.7 |
| Amulet of Ambition | Spell | 2 | 8.4% | 2409 | -3.7 |
| The Wicked Dreadroot | Monster | 3 | 8.5% | 7237 | -3.7 |
| Raging Earth | Monster | 2 | 8.7% | 1513 | -2.8 |
| Fairy of the Spring | Spell | 2 | 9.3% | 2366 | -2.2 |
| Eternal Rest | Spell | 2 | 9.8% | 2373 | -3.9 |
| Silent Abyss | Monster | 2 | 9.8% | 1563 | -5.5 |
| Firestorm Prominence | Monster | 2 | 9.9% | 1518 | -5.3 |
| Creature Seizure | Spell | 2 | 10.0% | 2362 | -4.9 |

Every card's numbers are in the CSV beside this report.

# Card power: tcg-2008-03.csv

199999 duels between generic bots with Gauntlet-style decks (199726 decided; the rest drawn or unfinished). 2594 of 2594 draftable Main Deck cards were drawn in at least 50 duels and measured. Written by `cardPower` (YGO-207); how it works and how to read it: `docs/card-power.md`.

**IWD** (improvement when drawn): the win rate in duels the card reached its player's hand, minus the win rate in duels its deck held it but it never did. **Shrunk**: the IWD pulled toward its tier's average as far as its sample leaves room for chance. **Suggested**: the tier from 1 to 3 of its kind whose average is nearest the shrunk IWD (tiers 4 to 6 came from the ban list, so cards aren't moved into or out of them). **Played**: how often a drawn card was played (summoned, set or activated); a low number can mean the bots don't know how to use it, rather than that it's weak.

## Tier averages

IWD by tier within each kind (cards measured). If the tiers are right, it rises with the tier.

| Kind | 1 | 2 | 3 | 4 | 5 | 6 |
|---|---|---|---|---|---|---|
| Monster | -0.4 ± 0.3 (578) | +1.8 ± 0.1 (705) | +6.5 ± 0.1 (133) | +4.7 ± 0.2 (83) | +3.2 ± 0.4 (25) | +7.6 ± 0.7 (7) |
| Spell | -4.0 ± 0.5 (235) | -3.3 ± 0.2 (200) | -2.1 ± 0.2 (87) | +3.4 ± 0.4 (34) | +1.2 ± 0.5 (24) | +4.5 ± 0.6 (13) |
| Trap | -3.7 ± 0.6 (184) | -3.4 ± 0.2 (160) | -1.6 ± 0.2 (78) | +3.5 ± 0.4 (22) | +4.4 ± 0.5 (20) | +0.1 ± 0.8 (6) |

Spread of true IWDs within a tier (what the shrinking assumes): Monster 3.5, Spell 3.2, Trap 3.4.

## Tiers 1 to 3: maybe underrated (66)

Unlimited cards whose shrunk IWD reaches a higher tier's average, by more than 3 standard errors. Biggest gap first; at most 25 per kind here, all of them in the CSV (`flagged`).

**Monsters (34)**

| Card | Kind | Tier | Suggested | IWD | Tier's IWD | Shrunk | z | Win drawn | Drawn | Played |
|---|---|---|---|---|---|---|---|---|---|---|
| Jirai Gumo | Monster | 2 | 3 | +18.4 ± 2.8 | +1.8 | +16.0 | +11.6 | 69.0% | 1546 | 97% |
| Dark Elf | Monster | 2 | 3 | +14.3 ± 2.9 | +1.8 | +12.4 | +8.3 | 64.1% | 1480 | 96% |
| Shadowknight Archfiend | Monster | 2 | 3 | +13.1 ± 2.9 | +1.8 | +11.4 | +7.6 | 63.5% | 1573 | 96% |
| Gravekeeper's Guard | Monster | 2 | 3 | +12.9 ± 3.0 | +1.8 | +11.1 | +7.3 | 60.3% | 1487 | 84% |
| The Fiend Megacyber | Monster | 2 | 3 | +10.9 ± 3.0 | +1.8 | +9.5 | +6.0 | 59.8% | 1487 | 79% |
| V-Tiger Jet | Monster | 2 | 3 | +10.5 ± 3.0 | +1.8 | +9.1 | +5.6 | 58.8% | 1463 | 95% |
| Revival Jam | Monster | 2 | 3 | +10.3 ± 3.0 | +1.8 | +8.9 | +5.6 | 57.9% | 1507 | 89% |
| Getsu Fuhma | Monster | 2 | 3 | +9.8 ± 3.0 | +1.8 | +8.5 | +5.3 | 58.4% | 1514 | 93% |
| Cyber Gymnast | Monster | 2 | 3 | +9.7 ± 3.0 | +1.8 | +8.5 | +5.2 | 59.0% | 1526 | 89% |
| Morphing Jar #2 | Monster | 2 | 3 | +9.7 ± 3.0 | +1.8 | +8.5 | +5.2 | 58.7% | 1486 | 77% |
| Kelbek | Monster | 2 | 3 | +9.2 ± 3.0 | +1.8 | +8.0 | +4.8 | 58.3% | 1511 | 94% |
| Toon Goblin Attack Force | Monster | 1 | 3 | +13.4 ± 7.6 | -0.4 | +5.7 | +3.6 | 62.8% | 223 | 95% |
| Gladiator Beast Hoplomus | Monster | 2 | 3 | +9.2 ± 3.0 | +1.8 | +8.0 | +4.8 | 56.9% | 1509 | 88% |
| Wall of Illusion | Monster | 2 | 3 | +9.0 ± 3.0 | +1.8 | +7.9 | +4.7 | 58.3% | 1495 | 88% |
| Gemini Summoner | Monster | 2 | 3 | +9.0 ± 3.0 | +1.8 | +7.8 | +4.7 | 59.3% | 1454 | 88% |
| Evil HERO Infernal Prodigy | Monster | 2 | 3 | +8.9 ± 2.9 | +1.8 | +7.8 | +4.7 | 56.0% | 1564 | 90% |
| Amazoness Paladin | Monster | 2 | 3 | +8.8 ± 3.0 | +1.8 | +7.7 | +4.6 | 56.9% | 1532 | 93% |
| Golden Flying Fish | Monster | 2 | 3 | +8.8 ± 3.0 | +1.8 | +7.6 | +4.5 | 57.1% | 1459 | 95% |
| Cloudian - Altus | Monster | 2 | 3 | +8.7 ± 3.0 | +1.8 | +7.6 | +4.4 | 57.2% | 1454 | 91% |
| Old Vindictive Magician | Monster | 2 | 3 | +8.6 ± 3.0 | +1.8 | +7.5 | +4.5 | 57.8% | 1517 | 78% |
| Anteatereatingant | Monster | 2 | 3 | +8.6 ± 3.0 | +1.8 | +7.5 | +4.4 | 57.4% | 1487 | 69% |
| Phantom Skyblaster | Monster | 2 | 3 | +8.5 ± 3.0 | +1.8 | +7.5 | +4.4 | 57.1% | 1475 | 87% |
| Giant Soldier of Stone | Monster | 2 | 3 | +8.4 ± 3.0 | +1.8 | +7.3 | +4.3 | 56.9% | 1523 | 93% |
| Abyssal Kingshark | Monster | 2 | 3 | +8.3 ± 3.0 | +1.8 | +7.2 | +4.2 | 56.8% | 1467 | 93% |
| Phantom Beast Thunder-Pegasus | Monster | 2 | 3 | +8.2 ± 3.0 | +1.8 | +7.2 | +4.2 | 56.5% | 1505 | 88% |

**Spells (16)**

| Card | Kind | Tier | Suggested | IWD | Tier's IWD | Shrunk | z | Win drawn | Drawn | Played |
|---|---|---|---|---|---|---|---|---|---|---|
| Sword of Deep-Seated | Spell | 2 | 3 | +8.2 ± 2.3 | -3.3 | +6.8 | +9.6 | 58.0% | 2450 | 71% |
| Stim-Pack | Spell | 2 | 3 | +8.0 ± 2.4 | -3.3 | +6.6 | +9.3 | 58.2% | 2332 | 68% |
| Clock Tower Prison | Spell | 2 | 3 | +7.6 ± 2.4 | -3.3 | +6.3 | +9.1 | 59.3% | 2399 | 99% |
| Gravity Axe - Grarl | Spell | 2 | 3 | +6.5 ± 2.3 | -3.3 | +5.4 | +8.2 | 57.8% | 2441 | 64% |
| Lucky Iron Axe | Spell | 2 | 3 | +6.2 ± 2.3 | -3.3 | +5.1 | +8.0 | 56.4% | 2472 | 63% |
| D.D. Borderline | Spell | 2 | 3 | +6.0 ± 2.4 | -3.3 | +4.8 | +7.6 | 55.7% | 2357 | 49% |
| Wicked-Breaking Flamberge - Baou | Spell | 2 | 3 | +5.1 ± 2.4 | -3.3 | +4.1 | +7.0 | 55.6% | 2378 | 63% |
| Butterfly Dagger - Elma | Spell | 1 | 3 | +10.5 ± 7.4 | -4.0 | +2.1 | +3.8 | 57.9% | 254 | 61% |
| Autonomous Action Unit | Spell | 2 | 3 | +2.1 ± 2.4 | -3.3 | +1.5 | +4.5 | 53.4% | 2458 | 58% |
| Invigoration | Spell | 2 | 3 | +1.7 ± 2.4 | -3.3 | +1.1 | +4.1 | 51.4% | 2401 | 25% |
| Paralyzing Potion | Spell | 2 | 3 | +1.4 ± 2.4 | -3.3 | +0.8 | +3.9 | 51.3% | 2450 | 60% |
| Different Dimension Gate | Spell | 2 | 3 | +1.3 ± 2.4 | -3.3 | +0.7 | +3.8 | 50.7% | 2451 | 41% |
| Vicious Claw | Spell | 2 | 3 | +1.0 ± 2.3 | -3.3 | +0.5 | +3.6 | 52.5% | 2455 | 54% |
| Question | Spell | 2 | 3 | +0.8 ± 2.4 | -3.3 | +0.3 | +3.3 | 50.7% | 2340 | 75% |
| Silent Doom | Spell | 2 | 3 | +0.6 ± 2.4 | -3.3 | +0.1 | +3.2 | 50.8% | 2421 | 40% |
| Steel Shell | Spell | 2 | 3 | +0.4 ± 2.3 | -3.3 | -0.1 | +3.1 | 50.5% | 2513 | 13% |

**Traps (16)**

| Card | Kind | Tier | Suggested | IWD | Tier's IWD | Shrunk | z | Win drawn | Drawn | Played |
|---|---|---|---|---|---|---|---|---|---|---|
| Eliminating the League | Trap | 2 | 3 | +8.2 ± 2.4 | -3.4 | +6.9 | +9.6 | 59.4% | 2311 | 91% |
| Metalmorph | Trap | 2 | 3 | +7.5 ± 2.4 | -3.4 | +6.3 | +9.0 | 58.1% | 2347 | 91% |
| Zero Gravity | Trap | 2 | 3 | +7.2 ± 2.4 | -3.4 | +6.0 | +8.7 | 57.0% | 2393 | 91% |
| Forced Back | Trap | 2 | 3 | +6.7 ± 2.4 | -3.4 | +5.6 | +8.3 | 55.7% | 2348 | 92% |
| Mirror Wall | Trap | 2 | 3 | +6.2 ± 2.4 | -3.4 | +5.2 | +8.0 | 57.0% | 2386 | 91% |
| No Entry!! | Trap | 2 | 3 | +6.1 ± 2.4 | -3.4 | +5.0 | +7.8 | 57.5% | 2388 | 93% |
| Needle Wall | Trap | 2 | 3 | +6.0 ± 2.3 | -3.4 | +4.9 | +7.8 | 57.7% | 2430 | 92% |
| Rivalry of Warlords | Trap | 2 | 3 | +4.3 ± 2.4 | -3.4 | +3.5 | +6.4 | 55.2% | 2413 | 92% |
| Security Orb | Trap | 2 | 3 | +2.8 ± 2.4 | -3.4 | +2.1 | +5.1 | 53.4% | 2376 | 92% |
| Shield Spear | Trap | 2 | 3 | +2.6 ± 2.4 | -3.4 | +1.9 | +4.9 | 52.8% | 2385 | 91% |
| Reinforcements | Trap | 2 | 3 | +2.3 ± 2.4 | -3.4 | +1.6 | +4.7 | 51.9% | 2430 | 92% |
| Ominous Fortunetelling | Trap | 2 | 3 | +1.1 ± 2.4 | -3.4 | +0.6 | +3.7 | 51.5% | 2459 | 91% |
| Curse of Aging | Trap | 2 | 3 | +1.1 ± 2.4 | -3.4 | +0.6 | +3.6 | 52.9% | 2347 | 91% |
| Conscription | Trap | 2 | 3 | +0.9 ± 2.4 | -3.4 | +0.4 | +3.5 | 51.2% | 2417 | 92% |
| Interdimensional Matter Transporter | Trap | 2 | 3 | +0.6 ± 2.4 | -3.4 | +0.1 | +3.2 | 51.3% | 2372 | 92% |
| Level Conversion Lab | Trap | 2 | 3 | +0.5 ± 2.4 | -3.4 | +0.1 | +3.2 | 50.7% | 2368 | 92% |


## Tiers 1 to 3: maybe overrated (140)

Unlimited cards whose shrunk IWD falls to a lower tier's average. Check **Played** first: a card the bots rarely play measures the bots, not the card.

### Played often (in a quarter or more of the duels drawn)

**Monsters (23)**

| Card | Kind | Tier | Suggested | IWD | Tier's IWD | Shrunk | z | Win drawn | Drawn | Played |
|---|---|---|---|---|---|---|---|---|---|---|
| Grinder Golem | Monster | 2 | 1 | -33.5 ± 2.5 | +1.8 | -29.4 | -28.0 | 15.8% | 1521 | 95% |
| D.D. Guide | Monster | 2 | 1 | -9.8 ± 3.0 | +1.8 | -8.0 | -7.7 | 38.5% | 1476 | 93% |
| Dark Dust Spirit | Monster | 2 | 1 | -7.7 ± 3.0 | +1.8 | -6.2 | -6.2 | 40.9% | 1456 | 42% |
| Dark Red Enchanter | Monster | 3 | 1 | -1.7 ± 1.4 | +6.5 | -1.4 | -11.6 | 47.6% | 7077 | 36% |
| Armor Exe | Monster | 2 | 1 | -7.5 ± 2.9 | +1.8 | -6.0 | -6.2 | 41.3% | 1548 | 97% |
| Hysteric Fairy | Monster | 3 | 1 | -1.5 ± 1.4 | +6.5 | -1.2 | -11.3 | 47.2% | 7060 | 95% |
| Boar Soldier | Monster | 2 | 1 | -5.7 ± 3.0 | +1.8 | -4.5 | -5.0 | 41.9% | 1530 | 96% |
| Archfiend General | Monster | 2 | 1 | -5.7 ± 3.0 | +1.8 | -4.5 | -5.0 | 42.1% | 1525 | 96% |
| Kuriboh | Monster | 3 | 1 | +0.1 ± 1.4 | +6.5 | +0.4 | -9.1 | 48.9% | 7109 | 85% |
| Swarm of Locusts | Monster | 3 | 1 | +0.2 ± 1.4 | +6.5 | +0.5 | -8.8 | 49.2% | 6923 | 80% |
| Golden Homunculus | Monster | 2 | 1 | -5.3 ± 3.0 | +1.8 | -4.2 | -4.7 | 44.5% | 1561 | 29% |
| Airknight Parshath | Monster | 3 | 1 | +0.4 ± 1.4 | +6.5 | +0.7 | -8.7 | 49.9% | 7073 | 41% |
| Byser Shock | Monster | 2 | 1 | -5.0 ± 2.9 | +1.8 | -3.9 | -4.5 | 43.5% | 1553 | 26% |
| D.D. Crow | Monster | 2 | 1 | -4.6 ± 3.0 | +1.8 | -3.6 | -4.2 | 45.1% | 1544 | 95% |
| Decoy Dragon | Monster | 2 | 1 | -4.6 ± 3.0 | +1.8 | -3.6 | -4.2 | 44.5% | 1444 | 59% |
| Divine Dragon - Excelion | Monster | 2 | 1 | -4.4 ± 3.0 | +1.8 | -3.4 | -4.1 | 45.5% | 1531 | 29% |
| Neo Aqua Madoor | Monster | 2 | 1 | -4.1 ± 2.9 | +1.8 | -3.2 | -4.0 | 44.6% | 1606 | 32% |
| B.E.S. Tetran | Monster | 2 | 1 | -3.3 ± 3.0 | +1.8 | -2.5 | -3.4 | 45.5% | 1529 | 40% |
| Royal Magical Library | Monster | 2 | 1 | -3.3 ± 3.0 | +1.8 | -2.5 | -3.4 | 46.8% | 1565 | 87% |
| The Agent of Wisdom - Mercury | Monster | 2 | 1 | -3.3 ± 3.0 | +1.8 | -2.5 | -3.4 | 45.9% | 1552 | 86% |
| Samsara Lotus | Monster | 2 | 1 | -3.3 ± 3.0 | +1.8 | -2.4 | -3.3 | 46.7% | 1425 | 78% |
| Criosphinx | Monster | 2 | 1 | -3.2 ± 3.0 | +1.8 | -2.4 | -3.3 | 46.9% | 1484 | 28% |
| Total Defense Shogun | Monster | 2 | 1 | -2.7 ± 3.0 | +1.8 | -2.0 | -3.0 | 47.2% | 1559 | 34% |

**Spells (15)**

| Card | Kind | Tier | Suggested | IWD | Tier's IWD | Shrunk | z | Win drawn | Drawn | Played |
|---|---|---|---|---|---|---|---|---|---|---|
| Card of Sanctity | Spell | 2 | 1 | -25.2 ± 2.2 | -3.3 | -22.8 | -19.7 | 26.0% | 2375 | 97% |
| Mystik Wok | Spell | 3 | 1 | -17.3 ± 1.6 | -2.1 | -16.4 | -18.4 | 34.4% | 4841 | 91% |
| Mind Control | Spell | 3 | 1 | -8.2 ± 1.6 | -2.1 | -7.8 | -7.3 | 42.4% | 4952 | 83% |
| Graceful Dice | Spell | 3 | 1 | -7.2 ± 1.7 | -2.1 | -6.9 | -6.1 | 43.7% | 4956 | 91% |
| Exchange | Spell | 3 | 1 | -6.5 ± 1.7 | -2.1 | -6.3 | -5.2 | 44.4% | 4916 | 93% |
| Burial from a Different Dimension | Spell | 3 | 1 | -5.9 ± 1.7 | -2.1 | -5.7 | -4.5 | 45.9% | 4900 | 91% |
| Six Samurai United | Spell | 3 | 1 | -5.8 ± 1.7 | -2.1 | -5.6 | -4.4 | 44.5% | 4863 | 95% |
| Symbols of Duty | Spell | 3 | 1 | -5.8 ± 1.7 | -2.1 | -5.6 | -4.4 | 45.2% | 4944 | 32% |
| A Feather of the Phoenix | Spell | 3 | 1 | -5.5 ± 1.6 | -2.1 | -5.2 | -4.0 | 45.0% | 5015 | 76% |
| Harpies' Hunting Ground | Spell | 3 | 1 | -5.3 ± 1.6 | -2.1 | -5.1 | -3.8 | 44.9% | 5132 | 92% |
| Soul Absorption | Spell | 3 | 1 | -5.0 ± 1.7 | -2.1 | -4.9 | -3.5 | 45.6% | 4951 | 96% |
| Dark World Lightning | Spell | 3 | 1 | -4.9 ± 1.7 | -2.1 | -4.7 | -3.3 | 46.0% | 4925 | 63% |
| Frontline Base | Spell | 3 | 1 | -4.8 ± 1.7 | -2.1 | -4.6 | -3.2 | 46.1% | 4909 | 96% |
| Fusion Gate | Spell | 3 | 1 | -4.8 ± 1.7 | -2.1 | -4.6 | -3.1 | 46.3% | 4925 | 92% |
| Order to Charge | Spell | 3 | 1 | -4.6 ± 1.6 | -2.1 | -4.5 | -3.0 | 46.3% | 5041 | 92% |

**Traps (28)**

| Card | Kind | Tier | Suggested | IWD | Tier's IWD | Shrunk | z | Win drawn | Drawn | Played |
|---|---|---|---|---|---|---|---|---|---|---|
| Destruction Ring | Trap | 2 | 1 | -17.1 ± 2.3 | -3.4 | -15.7 | -11.7 | 34.0% | 2339 | 92% |
| Altar for Tribute | Trap | 2 | 1 | -15.2 ± 2.3 | -3.4 | -13.9 | -10.0 | 35.4% | 2354 | 92% |
| D.D. Trap Hole | Trap | 2 | 1 | -11.3 ± 2.3 | -3.4 | -10.4 | -6.7 | 40.3% | 2449 | 92% |
| Dark Spirit Art - Greed | Trap | 2 | 1 | -9.6 ± 2.4 | -3.4 | -8.9 | -5.2 | 41.0% | 2316 | 84% |
| Burst Breath | Trap | 3 | 1 | -6.3 ± 1.7 | -1.6 | -6.0 | -5.3 | 45.3% | 4438 | 83% |
| Spiritual Water Art - Aoi | Trap | 2 | 1 | -8.1 ± 2.4 | -3.4 | -7.6 | -4.0 | 42.4% | 2399 | 83% |
| Chain Destruction | Trap | 3 | 1 | -6.1 ± 1.8 | -1.6 | -5.8 | -5.0 | 45.6% | 4313 | 92% |
| Judgment of Anubis | Trap | 3 | 1 | -5.6 ± 1.8 | -1.6 | -5.4 | -4.5 | 45.0% | 4411 | 91% |
| Dark Mirror Force | Trap | 3 | 1 | -5.5 ± 1.8 | -1.6 | -5.2 | -4.3 | 45.4% | 4426 | 92% |
| Common Charity | Trap | 3 | 1 | -5.3 ± 1.8 | -1.6 | -5.1 | -4.1 | 46.2% | 4224 | 30% |
| Justi-Break | Trap | 3 | 1 | -5.2 ± 1.8 | -1.6 | -5.0 | -4.0 | 45.2% | 4371 | 92% |
| Dragon's Rage | Trap | 3 | 1 | -5.2 ± 1.7 | -1.6 | -4.9 | -4.0 | 45.1% | 4496 | 92% |
| Tower of Babel | Trap | 2 | 1 | -7.0 ± 2.4 | -3.4 | -6.6 | -3.0 | 44.5% | 2418 | 92% |
| Blasting Fuse | Trap | 3 | 1 | -5.0 ± 1.8 | -1.6 | -4.8 | -3.8 | 45.5% | 4386 | 92% |
| Chthonian Polymer | Trap | 3 | 1 | -5.0 ± 1.8 | -1.6 | -4.8 | -3.8 | 45.3% | 4374 | 83% |
| Drastic Drop Off | Trap | 3 | 1 | -5.0 ± 1.8 | -1.6 | -4.8 | -3.7 | 45.8% | 4353 | 92% |
| Call of the Earthbound | Trap | 3 | 1 | -5.0 ± 1.8 | -1.6 | -4.7 | -3.7 | 46.1% | 4368 | 92% |
| Mask of Restrict | Trap | 3 | 1 | -4.9 ± 1.7 | -1.6 | -4.7 | -3.7 | 45.6% | 4475 | 92% |
| Chain Burst | Trap | 3 | 1 | -4.9 ± 1.7 | -1.6 | -4.7 | -3.6 | 45.7% | 4428 | 92% |
| Curse of Darkness | Trap | 3 | 1 | -4.9 ± 1.8 | -1.6 | -4.6 | -3.6 | 45.8% | 4348 | 92% |
| Cross Counter | Trap | 3 | 1 | -4.7 ± 1.8 | -1.6 | -4.5 | -3.4 | 46.8% | 4315 | 92% |
| Icarus Attack | Trap | 3 | 1 | -4.6 ± 1.8 | -1.6 | -4.4 | -3.4 | 46.0% | 4378 | 92% |
| Hero's Rule 2 | Trap | 3 | 1 | -4.6 ± 1.8 | -1.6 | -4.4 | -3.3 | 46.0% | 4381 | 93% |
| DNA Transplant | Trap | 3 | 1 | -4.5 ± 1.8 | -1.6 | -4.3 | -3.2 | 45.7% | 4386 | 91% |
| Counter Counter | Trap | 3 | 1 | -4.5 ± 1.8 | -1.6 | -4.3 | -3.2 | 45.9% | 4367 | 92% |

### Rarely played: the bots can't use them, or a random deck can't support them

**Monsters (72)**

| Card | Kind | Tier | Suggested | IWD | Tier's IWD | Shrunk | z | Win drawn | Drawn | Played |
|---|---|---|---|---|---|---|---|---|---|---|
| The Wicked Eraser | Monster | 3 | 1 | -4.5 ± 1.4 | +6.5 | -4.0 | -15.6 | 44.7% | 7112 | 8% |
| Raviel, Lord of Phantasms | Monster | 3 | 1 | -4.3 ± 1.4 | +6.5 | -3.9 | -15.4 | 45.4% | 7117 | 1% |
| Uria, Lord of Searing Flames | Monster | 3 | 1 | -4.2 ± 1.4 | +6.5 | -3.8 | -15.1 | 44.9% | 6935 | 0% |
| Black Luster Soldier | Monster | 3 | 1 | -4.1 ± 1.4 | +6.5 | -3.7 | -15.2 | 45.4% | 7425 | 1% |
| The Wicked Dreadroot | Monster | 3 | 1 | -3.7 ± 1.4 | +6.5 | -3.3 | -14.5 | 45.5% | 7235 | 9% |
| The Wicked Avatar | Monster | 3 | 1 | -2.9 ± 1.4 | +6.5 | -2.5 | -13.3 | 46.2% | 6908 | 5% |
| Levia-Dragon - Daedalus | Monster | 3 | 1 | -2.9 ± 1.4 | +6.5 | -2.5 | -13.3 | 46.4% | 7118 | 17% |
| Dark Master - Zorc | Monster | 3 | 1 | -2.8 ± 1.4 | +6.5 | -2.5 | -13.5 | 46.1% | 7604 | 1% |
| Guardian Angel Joan | Monster | 3 | 1 | -2.7 ± 1.4 | +6.5 | -2.3 | -13.1 | 47.1% | 7154 | 19% |
| Black Tyranno | Monster | 3 | 1 | -2.6 ± 1.4 | +6.5 | -2.3 | -12.9 | 46.7% | 7024 | 16% |
| Brain Crusher | Monster | 3 | 1 | -2.6 ± 1.4 | +6.5 | -2.3 | -12.9 | 46.5% | 6996 | 14% |
| Voltanis the Adjudicator | Monster | 3 | 1 | -2.3 ± 1.4 | +6.5 | -2.0 | -12.6 | 46.8% | 7145 | 19% |
| Majestic Mech - Goryu | Monster | 3 | 1 | -1.9 ± 1.4 | +6.5 | -1.5 | -11.9 | 47.8% | 7260 | 21% |
| Barrel Dragon | Monster | 3 | 1 | -1.8 ± 1.4 | +6.5 | -1.5 | -11.9 | 47.5% | 7100 | 17% |
| Gilford the Lightning | Monster | 3 | 1 | -1.7 ± 1.4 | +6.5 | -1.4 | -11.8 | 47.3% | 7247 | 19% |
| Cloudian - Nimbusman | Monster | 2 | 1 | -7.5 ± 3.0 | +1.8 | -6.1 | -6.2 | 42.2% | 1538 | 16% |
| Emes the Infinity | Monster | 3 | 1 | -1.4 ± 1.4 | +6.5 | -1.1 | -11.2 | 47.4% | 7063 | 15% |
| Spiral Serpent | Monster | 3 | 1 | -1.3 ± 1.4 | +6.5 | -1.0 | -11.2 | 47.9% | 7288 | 21% |
| Helios Duo Megistus | Monster | 2 | 1 | -6.9 ± 3.0 | +1.8 | -5.5 | -5.7 | 44.0% | 1497 | 4% |
| Darklord Zerato | Monster | 3 | 1 | -1.0 ± 1.4 | +6.5 | -0.7 | -10.7 | 47.8% | 7065 | 18% |
| Metal Shooter | Monster | 3 | 1 | -1.0 ± 1.4 | +6.5 | -0.7 | -10.7 | 47.9% | 7210 | 11% |
| Archlord Zerato | Monster | 2 | 1 | -6.7 ± 3.0 | +1.8 | -5.3 | -5.6 | 43.6% | 1537 | 0% |
| Invader of Darkness | Monster | 3 | 1 | -0.9 ± 1.4 | +6.5 | -0.6 | -10.5 | 48.2% | 7140 | 21% |
| Sword Hunter | Monster | 3 | 1 | -0.6 ± 1.4 | +6.5 | -0.4 | -10.1 | 47.8% | 7032 | 15% |
| Fenrir | Monster | 2 | 1 | -6.4 ± 3.0 | +1.8 | -5.1 | -5.4 | 42.9% | 1497 | 6% |

**Spells (2)**

| Card | Kind | Tier | Suggested | IWD | Tier's IWD | Shrunk | z | Win drawn | Drawn | Played |
|---|---|---|---|---|---|---|---|---|---|---|
| Stamping Destruction | Spell | 3 | 1 | -5.2 ± 1.7 | -2.1 | -5.0 | -3.6 | 45.6% | 4932 | 11% |
| Dark Fusion | Spell | 3 | 1 | -4.7 ± 1.7 | -2.1 | -4.5 | -3.1 | 46.7% | 4919 | 0% |

**Traps (0)**

None.


## Tiers 4 to 6 that measure below playable (63)

Tiers 4 to 6 came from the ban list, so no tier is suggested for them. These measure below their kind's tier-2 average. Played rarely: the bots can't use them, or a random deck can't support them (tribute fodder, Fusion Monsters, a ritual's pieces). Played often: worth a look.

| Card | Kind | Tier | IWD | Shrunk | Tier 2's IWD | Drawn | Played |
|---|---|---|---|---|---|---|---|
| Destiny HERO - Plasma | Monster | 4 | -2.8 ± 1.9 | -2.3 | +1.8 | 3743 | 31% |
| Horus the Black Flame Dragon LV8 | Monster | 4 | -2.6 ± 1.9 | -2.1 | +1.8 | 3861 | 0% |
| Tyler the Great Warrior | Monster | 4 | -2.6 ± 1.9 | -2.0 | +1.8 | 3712 | 21% |
| Belial - Marquis of Darkness | Monster | 4 | -2.1 ± 1.9 | -1.6 | +1.8 | 3661 | 18% |
| Magical Scientist | Monster | 5 | -1.9 ± 1.9 | -1.6 | +1.8 | 3761 | 79% |
| Cyber-Stein | Monster | 5 | -1.9 ± 1.9 | -1.6 | +1.8 | 3739 | 80% |
| Right Arm of the Forbidden One | Monster | 5 | -1.9 ± 1.9 | -1.5 | +1.8 | 3728 | 78% |
| Swift Gaia the Fierce Knight | Monster | 4 | -2.0 ± 1.9 | -1.5 | +1.8 | 3760 | 19% |
| The Creator | Monster | 4 | -2.0 ± 1.9 | -1.5 | +1.8 | 3822 | 15% |
| Lava Golem | Monster | 4 | -1.7 ± 1.9 | -1.2 | +1.8 | 3849 | 61% |
| Ancient Gear Gadjiltron Dragon | Monster | 4 | -1.6 ± 1.9 | -1.2 | +1.8 | 3745 | 23% |
| Demise, King of Armageddon | Monster | 5 | -1.5 ± 1.9 | -1.1 | +1.8 | 3858 | 1% |
| Dark Magician of Chaos | Monster | 4 | -1.5 ± 1.9 | -1.0 | +1.8 | 3820 | 19% |
| Dark Horus | Monster | 4 | -1.4 ± 1.9 | -1.0 | +1.8 | 3821 | 21% |
| Gogiga Gagagigo | Monster | 4 | -1.4 ± 1.9 | -1.0 | +1.8 | 3805 | 21% |
| Tyrant Dragon | Monster | 4 | -1.4 ± 1.9 | -1.0 | +1.8 | 3753 | 20% |
| Dark Armed Dragon | Monster | 5 | -1.1 ± 1.9 | -0.8 | +1.8 | 3776 | 8% |
| Doom Dozer | Monster | 4 | -1.2 ± 1.9 | -0.7 | +1.8 | 3693 | 1% |
| Exodia the Forbidden One | Monster | 5 | -1.0 ± 1.9 | -0.7 | +1.8 | 3646 | 85% |
| Left Arm of the Forbidden One | Monster | 5 | -1.0 ± 1.9 | -0.7 | +1.8 | 3642 | 77% |
| Magician of Faith | Monster | 6 | -1.3 ± 1.9 | -0.7 | +1.8 | 3711 | 79% |
| Ultimate Tyranno | Monster | 4 | -1.1 ± 1.9 | -0.7 | +1.8 | 3733 | 22% |
| Right Leg of the Forbidden One | Monster | 5 | -0.9 ± 1.9 | -0.6 | +1.8 | 3698 | 77% |
| Cloudian - Eye of the Typhoon | Monster | 4 | -1.0 ± 1.9 | -0.6 | +1.8 | 3890 | 23% |
| Left Leg of the Forbidden One | Monster | 5 | -0.9 ± 1.9 | -0.6 | +1.8 | 3766 | 77% |
| Elemental HERO Bladedge | Monster | 4 | -0.8 ± 1.9 | -0.4 | +1.8 | 3840 | 16% |
| Destiny HERO - Disk Commander | Monster | 4 | -0.7 ± 1.9 | -0.3 | +1.8 | 3704 | 77% |
| Evil HERO Malicious Edge | Monster | 4 | -0.7 ± 1.9 | -0.3 | +1.8 | 3785 | 16% |
| Blue-Eyes White Dragon | Monster | 4 | -0.6 ± 1.9 | -0.2 | +1.8 | 3915 | 23% |
| Green Baboon, Defender of the Forest | Monster | 5 | -0.3 ± 1.9 | -0.1 | +1.8 | 3721 | 17% |
| Light and Darkness Dragon | Monster | 4 | -0.4 ± 1.9 | +0.0 | +1.8 | 3718 | 18% |
| Van'Dalgyon the Dark Dragon Lord | Monster | 4 | -0.3 ± 1.9 | +0.0 | +1.8 | 3683 | 18% |
| Super Conductor Tyranno | Monster | 4 | -0.1 ± 1.9 | +0.3 | +1.8 | 3898 | 24% |
| Ancient Gear Golem | Monster | 4 | -0.0 ± 1.9 | +0.3 | +1.8 | 3687 | 21% |
| Guardian Sphinx | Monster | 4 | +0.4 ± 1.9 | +0.7 | +1.8 | 3736 | 17% |
| Treeborn Frog | Monster | 5 | +0.6 ± 1.9 | +0.7 | +1.8 | 3717 | 78% |
| Mask of Darkness | Monster | 4 | +0.6 ± 1.9 | +0.9 | +1.8 | 3765 | 77% |
| Chaos Emperor Dragon - Envoy of the End | Monster | 6 | +0.5 ± 1.9 | +1.0 | +1.8 | 3777 | 23% |
| Marauding Captain | Monster | 4 | +0.9 ± 1.9 | +1.2 | +1.8 | 3755 | 87% |
| Dark Driceratops | Monster | 4 | +1.0 ± 1.9 | +1.3 | +1.8 | 3653 | 51% |
| Sinister Serpent | Monster | 5 | +1.3 ± 1.9 | +1.4 | +1.8 | 3730 | 86% |
| Armageddon Knight | Monster | 4 | +1.3 ± 1.9 | +1.6 | +1.8 | 3801 | 91% |
| Cyber Valley | Monster | 4 | +1.5 ± 1.9 | +1.7 | +1.8 | 3730 | 59% |
| Magical Stone Excavation | Spell | 4 | -6.6 ± 2.2 | -5.5 | -3.3 | 2762 | 42% |
| Mirage of Nightmare | Spell | 6 | -5.6 ± 2.2 | -4.5 | -3.3 | 2754 | 96% |
| Mystic Box | Spell | 4 | -5.4 ± 2.2 | -4.4 | -3.3 | 2717 | 19% |
| Instant Fusion | Spell | 4 | -5.3 ± 2.2 | -4.3 | -3.3 | 2763 | 0% |
| Limiter Removal | Spell | 5 | -4.6 ± 2.2 | -3.9 | -3.3 | 2717 | 91% |
| Metamorphosis | Spell | 6 | -4.8 ± 2.2 | -3.8 | -3.3 | 2812 | 0% |
| Foolish Burial | Spell | 4 | -4.4 ± 2.2 | -3.6 | -3.3 | 2717 | 95% |
| Hand Destruction | Spell | 4 | -4.1 ± 2.2 | -3.3 | -3.3 | 2713 | 92% |
| Terraforming | Spell | 4 | -4.1 ± 2.2 | -3.3 | -3.3 | 2718 | 40% |
| Imperial Order | Trap | 6 | -11.7 ± 2.0 | -10.7 | -3.4 | 3195 | 91% |
| Mind Crush | Trap | 5 | -6.6 ± 2.0 | -5.7 | -3.4 | 3264 | 92% |
| Ojama Trio | Trap | 5 | -5.9 ± 2.1 | -5.0 | -3.4 | 3165 | 91% |
| Exchange of the Spirit | Trap | 6 | -5.3 ± 2.0 | -4.8 | -3.4 | 3267 | 91% |
| Skill Drain | Trap | 4 | -5.4 ± 2.1 | -4.6 | -3.4 | 3132 | 90% |
| Last Turn | Trap | 6 | -4.7 ± 2.0 | -4.3 | -3.4 | 3251 | 92% |
| Ceasefire | Trap | 5 | -5.0 ± 2.1 | -4.1 | -3.4 | 3152 | 92% |
| Divine Wrath | Trap | 4 | -4.7 ± 2.1 | -4.0 | -3.4 | 3170 | 90% |
| Black Horn of Heaven | Trap | 4 | -4.7 ± 2.1 | -4.0 | -3.4 | 3143 | 91% |
| Trap Dustshoot | Trap | 5 | -4.8 ± 2.1 | -4.0 | -3.4 | 3229 | 92% |
| Dark Bribe | Trap | 4 | -4.0 ± 2.1 | -3.4 | -3.4 | 3195 | 92% |

## For the bots: drawn, hardly ever played (114)

Tier 2 and up, drawn in 200 duels or more and played in under a tenth of them. Some can't be played from a random deck (no Fusion Monster for Instant Fusion); the rest are leads for the bots' card rules.

| Card | Kind | Tier | Played | Drawn | IWD |
|---|---|---|---|---|---|
| Armed Dragon LV10 | Monster | 2 | 0.0% | 1591 | -3.2 |
| Gearfried the Swordmaster | Monster | 2 | 0.0% | 1569 | -3.2 |
| Blue-Eyes Shining Dragon | Monster | 2 | 0.0% | 1483 | -1.3 |
| Harpie Lady Sisters | Monster | 2 | 0.0% | 1502 | -1.7 |
| Enishi, Shien's Chancellor | Monster | 2 | 0.0% | 1512 | -1.8 |
| Archlord Zerato | Monster | 2 | 0.0% | 1537 | -6.7 |
| Fushioh Richie | Monster | 2 | 0.0% | 1540 | -3.9 |
| Jam Breeding Machine | Spell | 2 | 0.0% | 2323 | -4.5 |
| Soul Release | Spell | 3 | 0.0% | 4978 | -4.0 |
| Scroll of Bewitchment | Spell | 2 | 0.0% | 2341 | -5.7 |
| Power Bond | Spell | 3 | 0.1% | 4985 | -4.6 |
| Polymerization | Spell | 2 | 0.1% | 2491 | -3.5 |
| Ring of Magnetism | Spell | 2 | 0.1% | 2383 | -3.1 |
| Rod of the Mind's Eye | Spell | 2 | 0.1% | 2350 | -1.9 |
| Curse of Fiend | Spell | 2 | 0.1% | 2335 | -4.0 |
| Fusion Weapon | Spell | 2 | 0.1% | 2311 | -5.4 |
| Sky Scourge Enrise | Monster | 2 | 0.1% | 1511 | -5.9 |
| Dragon's Mirror | Spell | 3 | 0.1% | 4971 | -3.8 |
| Metamorphosis | Spell | 6 | 0.1% | 2812 | -4.8 |
| Overload Fusion | Spell | 5 | 0.1% | 2746 | -3.1 |
| Dragged Down into the Grave | Spell | 3 | 0.2% | 4834 | -3.6 |
| Delta Attacker | Spell | 2 | 0.2% | 2401 | -3.0 |
| Phalanx Pike | Spell | 2 | 0.2% | 2396 | -3.8 |
| Ritual Weapon | Spell | 2 | 0.2% | 2363 | -4.1 |
| Gravedigger Ghoul | Spell | 2 | 0.2% | 2362 | -3.9 |
| Sorcerer of Dark Magic | Monster | 2 | 0.2% | 1562 | -1.9 |
| The Flute of Summoning Dragon | Spell | 2 | 0.2% | 2424 | -2.8 |
| Instant Fusion | Spell | 4 | 0.2% | 2763 | -5.3 |
| Card Destruction | Spell | 5 | 0.2% | 2688 | -2.0 |
| Horus the Black Flame Dragon LV8 | Monster | 4 | 0.2% | 3861 | -2.6 |
| Dark Fusion | Spell | 3 | 0.2% | 4919 | -4.7 |
| Soul of Fire | Spell | 2 | 0.2% | 2455 | -6.6 |
| Dark Calling | Spell | 2 | 0.2% | 2453 | -3.8 |
| Necklace of Command | Spell | 2 | 0.2% | 2429 | -3.8 |
| Re-Fusion | Spell | 2 | 0.3% | 2339 | -3.8 |
| Sky Scourge Norleras | Monster | 2 | 0.3% | 1550 | -4.3 |
| Hamon, Lord of Striking Thunder | Monster | 2 | 0.3% | 1528 | -2.5 |
| Armed Dragon LV7 | Monster | 2 | 0.3% | 1504 | -6.2 |
| Uria, Lord of Searing Flames | Monster | 3 | 0.3% | 6935 | -4.2 |
| Fusion Recovery | Spell | 2 | 0.3% | 2342 | -5.1 |
| Legendary Flame Lord | Monster | 2 | 0.3% | 1594 | -5.4 |
| Fulfillment of the Contract | Spell | 3 | 0.3% | 4978 | -3.6 |
| Over Destiny | Spell | 2 | 0.3% | 2480 | -3.4 |
| Thunder Crash | Spell | 2 | 0.3% | 2479 | -3.3 |
| Thousand Energy | Spell | 2 | 0.3% | 2414 | -3.7 |
| Rainbow Veil | Spell | 2 | 0.3% | 2396 | -2.9 |
| Enchanting Fitting Room | Spell | 2 | 0.3% | 2372 | -4.9 |
| Diffusion Wave-Motion | Spell | 2 | 0.3% | 2320 | -2.7 |
| Miracle Dig | Spell | 2 | 0.4% | 2380 | -4.2 |
| Masked Beast Des Gardius | Monster | 2 | 0.4% | 1543 | -1.5 |
| The Beginning of the End | Spell | 2 | 0.4% | 2478 | -3.9 |
| Raregold Armor | Spell | 2 | 0.4% | 2421 | -3.3 |
| Chaos Greed | Spell | 2 | 0.5% | 2430 | -5.1 |
| Raviel, Lord of Phantasms | Monster | 3 | 0.5% | 7117 | -4.3 |
| Recurring Nightmare | Spell | 2 | 0.6% | 2342 | -2.7 |
| Crab Turtle | Monster | 2 | 0.7% | 1501 | -5.2 |
| Cu Chulainn the Awakened | Monster | 2 | 0.7% | 1624 | -4.2 |
| Destiny HERO - Dogma | Monster | 2 | 0.9% | 1561 | -1.8 |
| Javelin Beetle | Monster | 2 | 0.9% | 1560 | -4.7 |
| Garma Sword | Monster | 2 | 1.0% | 1583 | -4.4 |
| The Dark Creator | Monster | 2 | 1.1% | 1571 | -3.8 |
| Demise, King of Armageddon | Monster | 5 | 1.1% | 3858 | -1.5 |
| Dark Necrofear | Monster | 2 | 1.1% | 1499 | -4.1 |
| Dark Magic Curtain | Spell | 3 | 1.1% | 4936 | -3.7 |
| Dark Master - Zorc | Monster | 3 | 1.1% | 7604 | -2.8 |
| Doom Dozer | Monster | 4 | 1.2% | 3693 | -1.2 |
| Fusion Sage | Spell | 2 | 1.3% | 2427 | -2.1 |
| Magician of Black Chaos | Monster | 2 | 1.4% | 1608 | -2.9 |
| Black Luster Soldier | Monster | 3 | 1.4% | 7425 | -4.1 |
| Lycanthrope | Monster | 2 | 1.5% | 1586 | -4.3 |
| Exxod, Master of The Guard | Monster | 2 | 1.6% | 1583 | -6.0 |
| O - Oversoul | Spell | 2 | 1.6% | 2367 | -3.3 |
| Wild Nature's Release | Spell | 2 | 1.7% | 2426 | -5.3 |
| Ancient Gear Drill | Spell | 2 | 1.7% | 2386 | -6.0 |
| Earth Chant | Spell | 3 | 1.7% | 5230 | -2.3 |
| Contract with the Abyss | Spell | 3 | 1.9% | 5097 | -3.6 |
| Salvage | Spell | 2 | 2.0% | 2422 | -4.1 |
| Simorgh, Bird of Divinity | Monster | 2 | 2.1% | 1426 | -3.2 |
| Satellite Cannon | Monster | 2 | 2.3% | 1457 | -3.1 |
| Mystic Swordsman LV6 | Monster | 2 | 2.6% | 1538 | -4.6 |
| Toon Table of Contents | Spell | 2 | 3.1% | 2307 | -3.4 |
| Rod of Silence - Kay'est | Spell | 2 | 3.2% | 2417 | -3.7 |
| Desert Twister | Monster | 2 | 3.3% | 1498 | -4.1 |
| Ritual Foregone | Spell | 2 | 3.5% | 2339 | -3.2 |
| Helios Duo Megistus | Monster | 2 | 3.5% | 1497 | -6.9 |
| Destiny Draw | Spell | 3 | 3.6% | 4933 | -2.3 |
| Token Thanksgiving | Spell | 2 | 4.0% | 2476 | -4.5 |
| Advanced Ritual Art | Spell | 5 | 4.6% | 2826 | -1.7 |
| Dimension Fusion | Spell | 5 | 4.7% | 2724 | -3.3 |
| Stop Defense | Spell | 2 | 5.0% | 2435 | -3.7 |
| Burning Land | Spell | 2 | 5.0% | 2359 | -5.6 |
| The Wicked Avatar | Monster | 3 | 5.1% | 6908 | -2.9 |
| Darkblaze Dragon | Monster | 2 | 5.1% | 1485 | -2.2 |
| Book of Taiyou | Spell | 3 | 5.2% | 4966 | -4.4 |
| Mass Driver | Spell | 2 | 5.4% | 2286 | -5.7 |
| Breath of Light | Spell | 2 | 5.6% | 2342 | -4.6 |
| Diabolos, King of the Abyss | Monster | 2 | 5.7% | 1516 | -5.3 |
| Fenrir | Monster | 2 | 5.9% | 1497 | -6.4 |
| Chosen One | Spell | 2 | 6.0% | 2376 | -5.2 |
| Horn of Light | Spell | 2 | 6.4% | 2382 | -3.9 |
| Book of Life | Spell | 3 | 6.7% | 4837 | -1.8 |
| Dimensionhole | Spell | 2 | 7.1% | 2516 | -4.6 |
| Dark Armed Dragon | Monster | 5 | 7.5% | 3776 | -1.1 |
| Allure Queen LV7 | Monster | 2 | 7.5% | 1577 | -4.0 |
| Cestus of Dagla | Spell | 2 | 7.6% | 2407 | -3.0 |
| The Wicked Eraser | Monster | 3 | 7.8% | 7112 | -4.5 |
| System Down | Spell | 2 | 8.1% | 2484 | -1.8 |
| Destruction Cyclone | Monster | 2 | 8.4% | 1539 | -5.2 |
| The Wicked Dreadroot | Monster | 3 | 8.5% | 7235 | -3.7 |
| Amulet of Ambition | Spell | 2 | 9.0% | 2394 | -3.6 |
| Raging Earth | Monster | 2 | 9.2% | 1519 | -2.6 |
| Creature Seizure | Spell | 2 | 9.6% | 2354 | -4.5 |
| Eternal Rest | Spell | 2 | 9.9% | 2377 | -3.8 |
| Fairy of the Spring | Spell | 2 | 10.0% | 2377 | -1.8 |

Every card's numbers are in the CSV beside this report.

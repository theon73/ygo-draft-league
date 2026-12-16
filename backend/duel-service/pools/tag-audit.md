# Tag audit (YGO-199)

Pool `pools/tcg-2008-03-01.tsv`. 301 cards with a targeting effect the bot starts itself; 146 activated on the audit's boards; 10 where the engine's targets and the tag's differ.

Regenerate from `backend/`: `./gradlew :duel-service:tagAudit --args="out=pools/tag-audit.md"`.

## Differences

### A Rival Appears! (5728014)

- tag: activate [specialsummon], side opp, zone monster, filter [faceup]
  - the tag admits, the engine doesn't offer: theirs: 4035199 face-up Defense monster L5 1200/1700 race 0x20 attr 0x20
- tag: activate [specialsummon], side opp, zone monster, filter [faceup]
  - the tag admits, the engine doesn't offer: theirs: 15510988 face-up Defense monster L2 900/800 race 0x1000 attr 0x8; theirs: 32626733 face-up Attack monster L8 2900/2900 race 0x40000 attr 0x2
- tag: activate [specialsummon], side opp, zone monster, filter [faceup]
  - the tag admits, the engine doesn't offer: theirs: 31477025 face-up Defense monster L5 2100/1300 race 0x80 attr 0x4; theirs: 42129512 face-up Attack monster L7 2700/2000 race 0x4000 attr 0x1
- tag: activate [specialsummon], side opp, zone monster, filter [faceup]
  - the tag admits, the engine doesn't offer: theirs: 32864 face-up Attack monster L3 1200/900 race 0x10 attr 0x20

### Armed Dragon LV5 (46384672)

- tag: ignition [destroy], side opp, zone monster, filter [faceup]
  - the tag admits, the engine doesn't offer: theirs: 3134241 face-up Attack monster L4 1500/800 race 0x800 attr 0x8; theirs: 4035199 face-up Defense monster L5 1200/1700 race 0x20 attr 0x20
- tag: ignition [destroy], side opp, zone monster, filter [faceup]
  - the tag admits, the engine doesn't offer: theirs: 32626733 face-up Attack monster L8 2900/2900 race 0x40000 attr 0x2

### Crystal Beast Cobalt Eagle (21698716)

- tag: ignition [todeck], side own, zone field, filter [faceup, set:SET_CRYSTAL_BEAST]
  - the tag admits, the engine doesn't offer: mine: 32864 face-up Attack monster L3 1200/900 race 0x10 attr 0x20; mine: 549481 face-up Defense monster L4 500/2000 race 0x4000 attr 0x1; mine: 80604091 face-up Trap
- tag: ignition [todeck], side own, zone field, filter [faceup, set:SET_CRYSTAL_BEAST]
  - the tag admits, the engine doesn't offer: mine: 3134241 face-up Attack monster L4 1500/800 race 0x800 attr 0x8; mine: 4035199 face-up Defense monster L5 1200/1700 race 0x20 attr 0x20; mine: 80604091 face-up Trap
- tag: ignition [todeck], side own, zone field, filter [faceup, set:SET_CRYSTAL_BEAST]
  - the tag admits, the engine doesn't offer: mine: 15480588 face-up Attack monster L4 1500/1200 race 0x80000 attr 0x1; mine: 15510988 face-up Defense monster L2 900/800 race 0x1000 attr 0x8; mine: 80604091 face-up Trap
- tag: ignition [todeck], side own, zone field, filter [faceup, set:SET_CRYSTAL_BEAST]
  - the tag admits, the engine doesn't offer: mine: 7459013 face-up Attack monster L4 1800/1500 race 0x8 attr 0x20; mine: 31477025 face-up Defense monster L5 2100/1300 race 0x80 attr 0x4; mine: 80604091 face-up Trap

### Cyber Laser Dragon (4162088)

- tag: ignition [destroy], side both, zone monster, filter [faceup]
  - the tag admits, the engine doesn't offer: mine: 32864 face-up Attack monster L3 1200/900 race 0x10 attr 0x20; mine: 549481 face-up Defense monster L4 500/2000 race 0x4000 attr 0x1; theirs: 3134241 face-up Attack monster L4 1500/800 race 0x800 attr 0x8; theirs: 4035199 face-up Defense monster L5 1200/1700 race 0x20 attr 0x20; theirs: 4920010 face-up Attack monster L2 900/200 race 0x8 attr 0x20
- tag: ignition [destroy], side both, zone monster, filter [faceup]
  - the tag admits, the engine doesn't offer: mine: 3134241 face-up Attack monster L4 1500/800 race 0x800 attr 0x8; mine: 4035199 face-up Defense monster L5 1200/1700 race 0x20 attr 0x20; theirs: 15480588 face-up Attack monster L4 1500/1200 race 0x80000 attr 0x1; theirs: 15510988 face-up Defense monster L2 900/800 race 0x1000 attr 0x8
- tag: ignition [destroy], side both, zone monster, filter [faceup]
  - the tag admits, the engine doesn't offer: mine: 15480588 face-up Attack monster L4 1500/1200 race 0x80000 attr 0x1; mine: 15510988 face-up Defense monster L2 900/800 race 0x1000 attr 0x8; theirs: 7459013 face-up Attack monster L4 1800/1500 race 0x8 attr 0x20; theirs: 31477025 face-up Defense monster L5 2100/1300 race 0x80 attr 0x4
- tag: ignition [destroy], side both, zone monster, filter [faceup]
  - the tag admits, the engine doesn't offer: mine: 7459013 face-up Attack monster L4 1800/1500 race 0x8 attr 0x20; mine: 31477025 face-up Defense monster L5 2100/1300 race 0x80 attr 0x4; theirs: 32864 face-up Attack monster L3 1200/900 race 0x10 attr 0x20; theirs: 549481 face-up Defense monster L4 500/2000 race 0x4000 attr 0x1; theirs: 1784619 face-up Attack monster L4 1500/800 race 0x10000 attr 0x1

### De-Spell (19159413)

- tag: activate [destroy], side both, zone spelltrap, filter []
  - the tag admits, the engine doesn't offer: mine: 80604091 face-up Trap; theirs: 80604091 face-up Trap
- tag: activate [destroy], side both, zone spelltrap, filter []
  - the tag admits, the engine doesn't offer: mine: 80604091 face-up Trap; theirs: 80604091 face-up Trap
- tag: activate [destroy], side both, zone spelltrap, filter []
  - the tag admits, the engine doesn't offer: mine: 80604091 face-up Trap; theirs: 80604091 face-up Trap
- tag: activate [destroy], side both, zone spelltrap, filter []
  - the tag admits, the engine doesn't offer: mine: 80604091 face-up Trap; theirs: 80604091 face-up Trap

### Double Attack (34187685)

- tag: activate [tograve], side own, zone monster, filter [faceup]
  - the tag admits, the engine doesn't offer: mine: 549481 face-up Defense monster L4 500/2000 race 0x4000 attr 0x1; mine: 1784619 face-up Attack monster L4 1500/800 race 0x10000 attr 0x1
- tag: activate [tograve], side own, zone monster, filter [faceup]
  - the tag admits, the engine doesn't offer: mine: 3134241 face-up Attack monster L4 1500/800 race 0x800 attr 0x8; mine: 4035199 face-up Defense monster L5 1200/1700 race 0x20 attr 0x20
- tag: activate [tograve], side own, zone monster, filter [faceup]
  - the tag admits, the engine doesn't offer: mine: 15480588 face-up Attack monster L4 1500/1200 race 0x80000 attr 0x1; mine: 32626733 face-up Attack monster L8 2900/2900 race 0x40000 attr 0x2

### Elemental HERO Tempest (83121692)

- tag: ignition [battle-protect], side own, zone monster, filter []
  - the engine offers, the tag rules out: mine: 44095762 Set Trap; mine: 80604091 face-up Trap
- tag: ignition [battle-protect], side own, zone monster, filter []
  - the engine offers, the tag rules out: mine: 44095762 Set Trap; mine: 80604091 face-up Trap
- tag: ignition [battle-protect], side own, zone monster, filter []
  - the tag admits, the engine doesn't offer: mine: 11761845 Set Defense monster L6 2400/2150 race 0x8 attr 0x20

### Elemental HERO Thunder Giant (61204971)

- tag: ignition [destroy], side both, zone monster, filter [faceup]
  - the tag admits, the engine doesn't offer: theirs: 32626733 face-up Attack monster L8 2900/2900 race 0x40000 attr 0x2
- tag: ignition [destroy], side both, zone monster, filter [faceup]
  - the tag admits, the engine doesn't offer: theirs: 42129512 face-up Attack monster L7 2700/2000 race 0x4000 attr 0x1

### Gift of the Martyr (98792570)

- tag: activate [tograve], side own, zone monster, filter [faceup]
  - the engine offers, the tag rules out: mine: 1184620 Set Defense monster L4 1500/1200 race 0x1 attr 0x1
- tag: activate [tograve], side own, zone monster, filter [faceup]
  - the tag admits, the engine doesn't offer: mine: 549481 face-up Defense monster L4 500/2000 race 0x4000 attr 0x1
- tag: activate [tograve], side own, zone monster, filter [faceup]
  - the engine offers, the tag rules out: mine: 4179849 Set Defense monster L5 1800/1500 race 0x400 attr 0x1
- tag: activate [tograve], side own, zone monster, filter [faceup]
  - the tag admits, the engine doesn't offer: mine: 4920010 face-up Attack monster L2 900/200 race 0x8 attr 0x20
- tag: activate [tograve], side own, zone monster, filter [faceup]
  - the engine offers, the tag rules out: mine: 26976414 Set Defense monster L2 1400/0 race 0x40000 attr 0x2
- tag: activate [tograve], side own, zone monster, filter [faceup]
  - the engine offers, the tag rules out: mine: 11761845 Set Defense monster L6 2400/2150 race 0x8 attr 0x20

### Tornado (61068510)

- tag: activate [destroy], side opp, zone spelltrap, filter []
  - the tag admits, the engine doesn't offer: theirs: 50913601 Field Spell
- tag: activate [destroy], side opp, zone spelltrap, filter []
  - the tag admits, the engine doesn't offer: theirs: 50913601 Field Spell
- tag: activate [destroy], side opp, zone spelltrap, filter []
  - the tag admits, the engine doesn't offer: theirs: 50913601 Field Spell
- tag: activate [destroy], side opp, zone spelltrap, filter []
  - the tag admits, the engine doesn't offer: theirs: 50913601 Field Spell

Hand-corrected in `pools/tag-overrides.jsonl`, so the difference is meant: Acid Trap Hole.

## Not probed

The card never activated on the audit's boards (a condition, a cost or a timing they don't meet):

- "A" Cell Scatter Burst (73262676): never offered to activate on these boards
- Alien Hypno (38468214): never offered to activate on these boards
- Alien Telepath (91070115): never offered to activate on these boards
- Allure Queen LV5 (23756165): never offered to activate on these boards
- Allure Queen LV7 (50140163): never offered to activate on these boards
- Ancient City - Rainbow Ruins (34487429): activated, but no target prompt
- Ancient Gear Explosive (4446672): never offered to activate on these boards
- Ancient Gear Workshop (59811955): never offered to activate on these boards
- Anti-Fusion Device (72150572): never offered to activate on these boards
- Archfiend's Roar (56246017): never offered to activate on these boards
- Armored Cybern (67159705): never offered to activate on these boards
- B.E.S. Tetran (44954628): never offered to activate on these boards
- Backup Soldier (36280194): never offered to activate on these boards
- Battery Charger (61181383): never offered to activate on these boards
- Blast Magician (21051146): never offered to activate on these boards
- Blaze Accelerator (69537999): activated, but no target prompt
- Blazewing Butterfly (16984449): never offered to activate on these boards
- Breaker the Magical Warrior (71413901): never offered to activate on these boards
- Bubble Shuffle (61968753): never offered to activate on these boards
- Checkmate (69313735): never offered to activate on these boards
- Chiron the Mage (16956455): never offered to activate on these boards
- Cloudian - Acid Cloud (17810268): never offered to activate on these boards
- Cloudian - Cirrostratus (43318266): never offered to activate on these boards
- Cocoon Rebirth (43644025): activated, but no target prompt
- Cocoon of Evolution (40240595): never offered to activate on these boards
- Collected Power (7565547): never offered to activate on these boards
- Combination Attack (8964854): never offered to activate on these boards
- Common Soul (14772491): never offered to activate on these boards
- Contact Out (69270537): never offered to activate on these boards
- Covering Fire (74458486): never offered to activate on these boards
- Crimson Sentry (28358902): never offered to activate on these boards
- Crystal Beast Emerald Tortoise (68215963): never offered to activate on these boards
- Crystal Promise (8275702): never offered to activate on these boards
- Crystal Raigeki (96331676): never offered to activate on these boards
- Cunning of the Six Samurai (27178262): never offered to activate on these boards
- Cybernetic Zone (47295267): never offered to activate on these boards
- D - Chain (43405287): never offered to activate on these boards
- D.D.M. - Different Dimension Master (82112775): never offered to activate on these boards
- Dark Catapulter (33875961): never offered to activate on these boards
- Dark Spirit of the Silent (93599951): never offered to activate on these boards
- De-Fusion (95286165): never offered to activate on these boards
- Detonator Circle "A" (20985997): never offered to activate on these boards
- Diamond-Dust Cyclone (19980975): never offered to activate on these boards
- Diffusion Wave-Motion (87880531): never offered to activate on these boards
- Dimension Distortion (95194279): never offered to activate on these boards
- Dimension Explosion (1896112): never offered to activate on these boards
- Double Snare (3682106): never offered to activate on these boards
- Double Spell (24096228): never offered to activate on these boards
- Double-Edged Sword Technique (21007444): never offered to activate on these boards
- Dragon's Gunfire (55991637): never offered to activate on these boards
- Driving Snow (473469): never offered to activate on these boards
- Edge Hammer (84361420): never offered to activate on these boards
- Elemental HERO Dark Neos (28677304): error: the duel can't be played: player 0 starting board: Elemental HERO Dark Neos (28677304) can't be in the hand
- Elemental HERO Glow Neos (85507811): error: the duel can't be played: player 0 starting board: Elemental HERO Glow Neos (85507811) can't be in the hand
- Elemental HERO Grand Neos (48996569): error: the duel can't be played: player 0 starting board: Elemental HERO Grand Neos (48996569) can't be in the hand
- Eliminating the League (73872164): never offered to activate on these boards
- Fairy Guardian (22419772): never offered to activate on these boards
- Fairy of the Spring (20188127): never offered to activate on these boards
- Feather Shot (19394153): never offered to activate on these boards
- Fifth Hope (55428811): never offered to activate on these boards
- Flint Lock (83812099): never offered to activate on these boards
- Flint Missile (16437822): never offered to activate on these boards
- Formation Union (26931058): never offered to activate on these boards
- Freed the Brave Wanderer (16556849): never offered to activate on these boards
- Fulfillment of the Contract (48206762): never offered to activate on these boards
- Fusion Recovery (18511384): never offered to activate on these boards
- Future Samurai (90642597): never offered to activate on these boards
- Gateway to Dark World (93431518): never offered to activate on these boards
- Generation Shift (34460239): never offered to activate on these boards
- Gladiator's Return (24285858): never offered to activate on these boards
- Golden Flying Fish (76203291): never offered to activate on these boards
- Gravi-Crush Dragon (9391354): never offered to activate on these boards
- Guardian Ceal (10755153): never offered to activate on these boards
- Gust (73079365): never offered to activate on these boards
- Harpie's Pet Baby Dragon (6924874): never offered to activate on these boards
- Hero Heart (67951831): never offered to activate on these boards
- Hero Ring (26647858): never offered to activate on these boards
- Hidden Spellbook (21840375): never offered to activate on these boards
- Icarus Attack (53567095): never offered to activate on these boards
- Inferno Fire Blast (52684508): never offered to activate on these boards
- Interdimensional Warp (57384901): never offered to activate on these boards
- Lady Panther (38480590): never offered to activate on these boards
- Level Down!? (90500169): never offered to activate on these boards
- Level Modulation (61850482): never offered to activate on these boards
- Machine Duplication (63995093): never offered to activate on these boards
- Magical Arm Shield (96008713): never offered to activate on these boards
- Magical Dimension (28553439): never offered to activate on these boards
- Magical Marionette (8034697): never offered to activate on these boards
- Magicians Unite (36045450): never offered to activate on these boards
- Magna-Slash Dragon (72903645): never offered to activate on these boards
- Mass Hypnosis (21768554): never offered to activate on these boards
- Michizure (37580756): never offered to activate on these boards
- Miracle Dig (6343408): never offered to activate on these boards
- Miracle Kids (55985014): never offered to activate on these boards
- Miracle Restoring (68334074): never offered to activate on these boards
- Miraculous Descent (80551130): never offered to activate on these boards
- Miraculous Rebirth (37011715): never offered to activate on these boards
- Mystical Wind Typhoon (63516460): never offered to activate on these boards
- NEX (81913510): never offered to activate on these boards
- Next to be Lost (7076131): never offered to activate on these boards
- O - Oversoul (63703130): never offered to activate on these boards
- Ojamuscle (98259197): never offered to activate on these boards
- Orbital Bombardment (96875080): never offered to activate on these boards
- Orca Mega-Fortress of Darkness (63120904): never offered to activate on these boards
- Over Destiny (72204747): never offered to activate on these boards
- Phantom Beast Thunder-Pegasus (34961968): never offered to activate on these boards
- Phantom of Chaos (30312361): never offered to activate on these boards
- Physical Double (63442604): never offered to activate on these boards
- Pot of Avarice (67169062): never offered to activate on these boards
- Power Capsule (54289683): never offered to activate on these boards
- Primal Seed (23701465): never offered to activate on these boards
- Puppet Plant (51119924): never offered to activate on these boards
- Rain Storm (45653036): never offered to activate on these boards
- Ray of Hope (82529174): never offered to activate on these boards
- Re-Fusion (74694807): never offered to activate on these boards
- Ready for Intercepting (31785398): never offered to activate on these boards
- Recurring Nightmare (81191584): never offered to activate on these boards
- Release from Stone (26956670): never offered to activate on these boards
- Relieve Monster (37507488): never offered to activate on these boards
- Reshef the Dark Being (62420419): never offered to activate on these boards
- Return Soul (10537981): never offered to activate on these boards
- Return of the Six Samurai (46874015): never offered to activate on these boards
- Ring of Destruction (83555666): never offered to activate on these boards
- Rite of Spirit (30450531): never offered to activate on these boards
- Ritual Sealing (9145181): never offered to activate on these boards
- Roll Out! (91597389): never offered to activate on these boards
- Ruthless Denial (73148972): never offered to activate on these boards
- Salvage (96947648): never offered to activate on these boards
- Shadow Delver (57827484): never offered to activate on these boards
- Skyscraper 2 - Hero City (47596607): activated, but no target prompt
- Soul Reversal (78864369): never offered to activate on these boards
- Spark Blaster (97362768): never offered to activate on these boards
- Spell Reproduction (29228529): never offered to activate on these boards
- Stamping Destruction (81385346): never offered to activate on these boards
- Storm Shooter (39188539): activated, but no target prompt
- Symbol of Heritage (45305419): never offered to activate on these boards
- Tail Swipe (83682725): never offered to activate on these boards
- Tailor of the Fickle (43641473): never offered to activate on these boards
- Test Tiger (92373006): never offered to activate on these boards
- The Dark Creator (92719314): never offered to activate on these boards
- The Forces of Darkness (29826127): never offered to activate on these boards
- The Forgiving Maiden (84080938): never offered to activate on these boards
- The Grave of Enkindling (84136000): never offered to activate on these boards
- The Graveyard in the Fourth Dimension (88089103): never offered to activate on these boards
- The League of Uniform Nomenclature (55008284): never offered to activate on these boards
- The Puppet Magic of Dark Ruler (40703393): never offered to activate on these boards
- The Six Samurai - Kamon (90397998): never offered to activate on these boards
- The Six Samurai - Yaichi (64398890): never offered to activate on these boards
- Thousand Knives (63391643): never offered to activate on these boards
- Tri-Blaze Accelerator (21420702): never offered to activate on these boards
- Valkyrion the Magna Warrior (75347539): never offered to activate on these boards
- Vampire Genesis (22056710): never offered to activate on these boards
- Venom Burn (4466015): never offered to activate on these boards
- Venom Shot (60728397): never offered to activate on these boards
- Volcanic Recharge (33725271): never offered to activate on these boards

Targeting only from a trigger or a flip (not probed here):

Amazoness Blowpiper, Ancient Gear Engineer, Aqua Spirit, Archfiend of Gilfer, Armed Changer, Armed Ninja, Armor Breaker, Aswan Apparition, Aussa the Earth Charmer, Behemoth the King of All Animals, Bite Shoes, Blade Rabbit, Blast Juggler, Bombardment Beetle, Brain Crusher, Brain Jacker, Branch!, Burning Beast, Centrifugal Field, Chopman the Desperate Outlaw, Copycat, Crass Clown, Crimson Ninja, Cyber Raider, Cyclone Blade, D.D. Guide, Dark Blade the Dragon Knight, Dark Cat with White Tail, Dark Horus, Dark Jeroid, Dark Magician Knight, Dark Magician of Chaos, Dark Necrofear, Dark Nephthys, Dark Scorpion - Chick the Yellow, Dark Scorpion - Cliff the Trap Remover, Dark Scorpion - Gorg the Strong, Dark Scorpion - Meanae the Thorn, Dark-Eyes Illusionist, Decoy Dragon, Des Feral Imp, Desertapir, Destiny HERO - Fear Monger, Dragon Manipulator, Dragon Seeker, Dream Clown, Elemental HERO Darkbright, Elemental HERO Necroid Shaman, Elemental HERO Ocean, Eria the Water Charmer, Expressroid, Felgrand Dragon, Flint, Freezing Beast, Fushioh Richie, Gale Lizard, Garuda the Wind Spirit, Gearfried the Swordmaster, Gladiator Beast Bestiari, Gladiator Beast Darius, Gladiator Beast Murmillo, Gladiator Beast Octavius, Gladiator Beast's Battle Halberd, Goldd, Wu-Lord of Dark World, Golem Sentry, Grandmaster of the Six Samurai, Granmarg the Rock Monarch, Grave Squirmer, Gravekeeper's Assailant, Gravekeeper's Chief, Gravekeeper's Guard, Gren, Tactician of Dark World, Guardian Elma, Guardian Statue, Hade-Hane, Hane-Hane, Hard-sellin' Goblin, Hard-sellin' Zombie, Harpies' Hunting Ground, Harvest Angel of Wisdom, Hiita the Fire Charmer, Imprisoned Queen Archfiend, Infernalqueen Archfiend, Inferno Hammer, Infinity Dark, Invader of the Throne, Invitation to a Dark Sleep, Jowls of Dark Demise, Kahkki, Guerilla of Dark World, Kaiser Glider, Kuraz the Light Monarch, Kycoo the Ghost Destroyer, Light and Darkness Dragon, Lightning Punisher, Lord Poison, Magician of Faith, Man-Eater Bug, Mask of Darkness, Masked Beast Des Gardius, Medusa Worm, Mobius the Frost Monarch, Newdoria, Night Assailant, Nightmare Penguin, Nobleman-Eater Bug, Nubian Guard, Old Vindictive Magician, Otohime, Penguin Soldier, Phantom Cricket, Pharaoh's Treasure, Pixie Knight, Rafflesia Seduction, Raiza the Storm Monarch, Reaper of the Cards, Recycle, Royal Firestorm Guards, Ryu-Kishin Clown, Security Orb, Seismic Shockwave, Shadow Tamer, Spear Cretin, Spirit Caller, Spirit of the Pharaoh, Stealthroid, Swarm of Locusts, Swarm of Scarabs, The Kick Man, Trap Master, Tsukuyomi, Van'Dalgyon the Dark Dragon Lord, Water Dragon, Weapon Change, White Ninja, White-Horned Dragon, Witch Doctor of Chaos, Wynn the Wind Charmer, Zaborg the Thunder Monarch

# Card power from bot duels (YGO-207)

The 2008 Gauntlet's tiers come from judgement. This measures them: thousands of duels between the generic bots with
Gauntlet-style decks, then for every card, how much drawing it was worth, set against the other cards of its tier.
It is evidence for a re-rating pass, not a rating: Theo decides tiers on the rating page, with this beside him.

- Tool: `./gradlew :duel-service:cardPower` (`backend/duel-service/src/main/java/com/ygoleague/duel/power/`)
- Results: `backend/duel-service/pools/card-power-2008.md` (the report) and `card-power-2008.csv` (every card)

## How it works

**Decks** (`GauntletDecks`) are dealt the way a Gauntlet draft deals them, from the committed ratings file
(`gauntlet/ratings/tcg-2008-03.csv`): 40 Main Deck cards, 22 monsters, 10 spells and 8 traps; each card from a tier
group drawn by the Balanced odds (filler 5, playable 45, strong 40, premium 10, out of 100); three cards guaranteed
premium (the offers at picks 10, 20 and 30); up to 3 copies; no ban list; undraftable cards never. Within its group a
card comes at random, where a player would pick what suits their deck, so every card meets every kind of deck.

**Duels:** two such decks, generic bots with the balanced personality, Master Rule 5 (the Gauntlet's), the first
player alternating. Each duel records, for each player, the cards of their deck that reached their hand (drawn, or
added by an effect) and the ones they played (summoned, set or activated). Duels that end in a draw or run past 300
turns count for nothing.

**Measures** (`CardPowerStats`), after 17lands' for Magic drafts:

- *Win rate when drawn*: the player's win rate over the duels the card reached their hand.
- *Win rate not drawn*: over the duels its deck held it and it never did.
- *IWD*, improvement when drawn: the first minus the second. The deck is the same kind of deck either way, so its
  strength mostly cancels; what's left is what drawing the card was worth. The headline number.
- *Tier average*: within each kind (monster, spell, trap, since tiers are rated within a kind), the average IWD of a
  tier's cards, each weighted by how precisely it's measured.
- *Shrunk IWD*: a card's IWD pulled toward its tier's average, the more the smaller its sample (empirical Bayes; how far
  true IWDs spread within a tier is estimated from the data, per kind). This keeps a lucky 60-duel card from jumping
  three tiers.
- *Suggested tier*: the tier of its kind whose average is nearest the shrunk IWD (tiers with at least 5 measured cards).
- *Flagged*: the suggestion differs from the card's tier, and its own IWD is more than two standard errors from its
  tier's average.

A card is measured once it was drawn in 50 duels and held but not drawn in 50.

## Reading it

1. **Tier averages first.** If the tiers are right, IWD rises with the tier in each kind. Where two tiers' averages
   overlap, the scale doesn't separate them (at least as the bots play).
2. **Maybe underrated / overrated**: the flagged cards, strongest evidence first. Each row has its sample size and
   interval.
3. **Played** beside every card: how often a drawn card was played. A card the bots rarely play measures how well
   *they* use it, not the card. The report lists tier 3 and up with low play rates separately.

## What it can't see

- **The bots' skill.** A card the bots misuse looks weak; one that's simple to use looks strong. Combo pieces and
  cards that need judgement (when to chain, what to target) are measured at the bots' level.
- **Synergy.** Decks are random within their tiers, and bundles (the Gauntlet's synergy packages, and with them Extra
  Deck cards) are left out. A card that only shines with its partners looks like filler, and Polymerization has
  nothing to summon. Those cards are for Theo's judgement.
- **Long games.** A card drawn in a duel is more likely drawn in a long one; IWD doesn't remove that, so cards that
  win slow games are a little flattered.
- **Ratings not yet exported.** It reads the committed ratings file. Ratings made on the rating page and not exported
  (a production database's, say) aren't in it.

## First run: what it found (2026-12-16)

200,000 duels (about 50 minutes on 9 threads), every one of the 2,594 draftable Main Deck cards measured; a filler
card was drawn in about 200 duels, a playable one in 1,500, a strong one in 5,000 to 7,000.

- **Monster tiers 1 to 3 order the cards well**: average IWD −0.4, +1.8, +6.6 points. **Spell and trap tiers barely
  do** at the bots' level: −4.1, −3.2, −2.1 for spells, −3.7, −3.3, −1.6 for traps. Spells and traps are where the
  bots' judgement is thinnest, so the bots get little more out of a strong one than a filler one; read the spell and
  trap suggestions with that in mind. (Across kinds the numbers don't compare: in these duels drawing a monster helps
  more than drawing anything else.)
- **Tiers 4 to 6 don't order by power**, as expected: they came from the ban list. Monster tier 3 (+6.6) is above
  tiers 4 and 5.
- **66 cards measure a tier up** with strong evidence (Jirai Gumo, Dark Elf, Gravekeeper's Guard, Shadowknight
  Archfiend: cheap beaters the bots use well; Stim-Pack, the equips; Eliminating the League, Metalmorph).
- **144 measure a tier down**, in two kinds:
  - *Rarely played* (78): mostly boss monsters a random deck can't summon (Uria, Raviel, the Wicked gods, Black
    Luster Soldier). That's the deck model, not the card: a drafted deck built around them would differ. Theo's call.
  - *Played often* (66): many are **bot misplays** rather than weak cards. Grinder Golem (−34 points, played 95%: it
    gives the opponent two tokens), Card of Sanctity (−26), Mystik Wok (−17), Destruction Ring (−17), Altar for
    Tribute (−15): the bots play them at a loss. These are leads for the card rules before they're rating evidence.
- **132 cards of tier 2 and up are drawn but almost never played** (under 10%): Fusion spells and Fusion-dependent
  cards (no Extra Deck in these decks), monsters that need a special summon, but also cards the bots could play and
  don't (The Forceful Sentry 0.1%, Delinquent Duo 0.1%, Riryoku 0.3%, Guardian Sphinx 1%). Leads for bot work.
- **One bot crash** in 200,000 duels: Brainwashing Beam's steal weighed a cost from a missing effect (fixed in
  YGO-207, `CardRulesTest.aStealWithNoTaggedEffectIsWeighedWithoutOne`).

Suggested next: the pick-rate report (`gauntlet-pick-rates` on the board), then a re-rating pass over the flagged
monsters first, where the measurement is sharpest; and the misplay leads above as bot tickets.

## Second run: after the bot fixes (YGO-211, 2026-12-16)

The same 200,000 seeds again with the bots of YGO-208 to YGO-210 (hand disruption, Tribute flip monsters, Main Phase
tricks and equips, Tribute burns and walls). 199,999 counted: seed 177554 hung inside the native core (one call to
`duelProcess` never returned, at 100% of a core, after 20 minutes) and was left out; `duels=0` wrote the report from
the rest.

- **The fixed cards are played now**, and measure better for it:

  | Card | Tier | Played before → after | Shrunk IWD before → after |
  |---|---|---|---|
  | The Forceful Sentry | 6 | 0% → 95% | −3.5 → +1.1 |
  | Delinquent Duo | 6 | 0% → 84% | −3.1 → +0.8 |
  | Confiscation | 6 | 0% → 89% | −2.9 → −0.8 |
  | Riryoku | 4 | 0% → 22% | −4.4 → −0.6 |
  | Germ Infection | 2 | 0% → 23% | −5.7 → −4.5 |
  | Castle Gate | 2 | 2% → 16% | −3.5 → −1.6 (no longer flagged) |
  | Labyrinth Wall | 2 | 3% → 16% | −0.9 → +0.2 |
  | Millennium Shield | 2 | 2% → 17% | −4.9 → −3.7 |
  | Linear Accelerator Cannon | 2 | 0% → 13% | −2.5 → −2.4 |
  | Wild Nature's Release | 2 | 0% → 2% | −4.9 → −5.0 |

  Hand disruption gains the most: the three tier 6 cards went from below their tier's average to about it. Wild
  Nature's Release is still hardly played: it needs a face-up Beast or Beast-Warrior, which a random deck rarely has.
- **Cards drawn but under 5% played: 325 → 303**; tier 2 and up under 10%: 132 → 114.
- **Everything else held still**: tier averages moved by at most 0.1 point, except spell tier 6 (+3.6 → +4.5, where
  all three disruption cards sit), and the flagged lists changed by cards near the 3-standard-error line (210 → 206 flagged; 18
  in, 22 out), as a rerun's noise would.
- **The hang** is an engine fault rather than a bot one (the bots answer between calls): replay it with
  `--args="replay=177554"` to see which card loops. A live duel reaching the same state would freeze the same way.

## Drawn but never played: why

`whyNotPlayed` takes the 131 cards from the list above, puts each in Gauntlet decks three at a time, and watches every
Main Phase prompt of its player: was the card in hand, did the engine offer it, did the bot play it, and if not, the
bot's own reason (the generic bot reports why it passes over a card it was offered; nothing about its choices
changes). Full table: `backend/duel-service/pools/why-not-played-2008.md`. Each card falls into one of three groups.

### The bot passes on cards it could play (rule gaps, 57 cards)

Ordered by how much a fix would matter:

1. **Tribute flip monsters are never played.** Rule 18 says to Set a flip monster rather than summon it, but the Set
   rule only Sets monsters that need no Tribute, so these never reach the field: **Hade-Hane, Nobleman-Eater Bug,
   Guardian Sphinx**. A plain bug between two rules. *Fixed in YGO-208.*
2. **Hand disruption counts as removal and finds "nothing to hit".** The removal rule only looks at the opponent's
   field, so discarding from their hand is worth nothing: **The Forceful Sentry, Delinquent Duo, Confiscation, Dragged
   Down into the Grave, Card Destruction**. They need their own value: a card out of the opponent's hand (Delinquent
   Duo is two of them for one card and 1000 LP), plus what was seen (Forceful Sentry and Confiscation show the hand).
   *Fixed in YGO-208* (`docs/bot-card-rules.md`).
3. **Main Phase stat tricks are only weighed during a battle.** Rule 7 judges "until end of turn" ATK changes when an
   attack is declared, but a Normal Spell can't be played then: **Riryoku, Wild Nature's Release**. They need a
   Main Phase 1 rule like the equips': play it when it lets an attack win a battle it would lose, or makes the attack
   lethal. *Fixed in YGO-209.*
4. **Equips that don't add ATK aren't valued.** The equip rules weigh ATK boosts; protection, piercing, effect-negating
   or drawback equips get "an equip the rules don't value yet": **Mist Body, Heart of Clear Water, Rainbow Veil, Germ
   Infection, Fairy Meteor Crush, Horn of Light, Amulet of Ambition, Necklace of Command, Nitro Unit, Phalanx Pike,
   Raregold Armor, Rod of Silence - Kay'est, Rod of the Mind's Eye, Scroll of Bewitchment**; and Ring of Magnetism,
   Cestus of Dagla find "no placement worth it". *YGO-209 values* battle protection (Mist Body, Heart of Clear Water),
   DEF (Horn of Light, Rod of Silence), piercing (Fairy Meteor Crush), Nitro Unit and Germ Infection; the rest are
   niche (Rainbow Veil, Amulet of Ambition, Necklace of Command, Phalanx Pike, Raregold Armor, Rod of the Mind's Eye,
   Scroll of Bewitchment) or rightly unplayed (Ring of Magnetism weakens the bot's own monster; Cestus needs a Fairy).
5. **Burns whose damage depends on a Tribute or a card are read as "no damage to deal"**, because the tags have no
   fixed amount: **Castle Gate, Linear Accelerator Cannon, Soul of Fire, Thunder Crash**. The damage can be worked out
   from the monster Tributed or banished. *YGO-210* does Castle Gate and Linear Accelerator Cannon; Soul of Fire (the
   bot would need to know which Pyro monsters are left in its Deck) and Thunder Crash (destroys the bot's own monsters
   for 300 each) stay unplayed. *YGO-217* counts Soul of Fire's damage from the Pyros in the bot's decklist.
6. **Tribute monsters are weighed by their ATK alone.** A Tribute Summon happens only when its battles beat summoning
   nothing, and a monster that needs a Tribute is never Set, so high-DEF or effect-led Tribute monsters stay in hand:
   **Labyrinth Wall, Millennium Shield, Satellite Cannon, Darkblaze Dragon, Allure Queen LV7, Helios Duo Megistus**,
   and at 17 to 21% **Silent Abyss, Raging Earth, Firestorm Prominence, Destruction Cyclone**. The Wicked gods (three
   Tributes) are the same plus the deck model. *YGO-210* Sets the walls (Labyrinth Wall, Millennium Shield, Castle
   Gate) when the bot is outclassed; the effect-led ones (Satellite Cannon, Darkblaze Dragon, Allure Queen LV7, Helios
   Duo Megistus) are left for now. *YGO-217* read their scripts: Allure Queen LV7 (its steal needs Allure Queen LV5's
   summon) and Darkblaze Dragon (doubles only when revived) are rightly held from the hand, and revival now weighs
   Darkblaze at its doubled ATK; Satellite Cannon is Set as a wall, battle being unable to destroy it.
7. **Misfiled**: Enchanting Fitting Room is tagged as removal (it summons the player's own Normal Monsters); Soul
   Release and Gravedigger Ghoul count as removal but only banish from the Graveyard (rarely worth a card anyway).
   Mystic Swordsman LV6 is offered a Tribute Summon and never takes it, with no reason given: to look at.
8. **Held back on purpose** (no change suggested): Jam Breeding Machine (never, unless a deck plan uses it), Mass
   Driver (only when lethal), Dimensionhole, Chosen One, Stop Defense, Book of Taiyou, Burning Land, System Down,
   Breath of Light, Dimension Fusion (each waits for the moment its rule names; they're played 6 to 35% of the time).

### The engine doesn't offer them (66 cards: the deck model)

In hand, but their condition is almost never met in a random Gauntlet deck. Nothing for the bot to fix; a drafted
deck built around them would play them, so their low IWD isn't evidence they're weak.

- **Two-Tribute monsters** (30): the bot rarely has two monsters out while its Normal Summon is still unused. Archlord
  Zerato, Armed Dragon LV7 and LV10, Black Luster Soldier, Blue-Eyes Shining Dragon, Crab Turtle, Dark Master - Zorc,
  Dark Necrofear, Demise, Destiny HERO - Dogma, Diabolos, Doom Dozer, Exxod, Fushioh Richie, Garma Sword, Gearfried
  the Swordmaster, Hamon, Horus LV8, Javelin Beetle, Legendary Flame Lord, Magician of Black Chaos, Masked Beast Des
  Gardius, Raviel, Simorgh, Sky Scourge Enrise and Norleras, Sorcerer of Dark Magic, The Dark Creator, Uria.
- **Special Summon conditions**: Ritual monsters without their Ritual Spell (Cu Chulainn the Awakened, Lycanthrope),
  Graveyard costs (Desert Twister, Fenrir, Enishi), Harpie Lady Sisters (Elegant Egotist only).
- **No Extra Deck** (Gauntlet decks have none): Polymerization, Power Bond, Dark Fusion, Dark Calling, Dragon's
  Mirror, Overload Fusion, Instant Fusion, Metamorphosis, Re-Fusion, Fusion Recovery, Fusion Sage (it searches a
  Polymerization), Fusion Weapon.
- **Named or archetype pieces**: Ancient Gear Drill, Destiny Draw, Over Destiny, O - Oversoul, Dark Magic Curtain, The
  Flute of Summoning Dragon, Delta Attacker, Thousand Energy, Diffusion Wave-Motion.
- **Ritual support**: Contract with the Abyss, Fulfillment of the Contract, Ritual Weapon.
- **Graveyard or banished counts**: Chaos Greed, Miracle Dig, The Beginning of the End, Recurring Nightmare, Salvage,
  Fairy of the Spring.
- **Not a Main Phase card**: Curse of Fiend is activated in the Standby Phase, which this tool doesn't watch.

### Played when they show up (8 cards)

With three copies they're played whenever the engine offers them: Dark Armed Dragon, Advanced Ritual Art, Book of
Life, Earth Chant, Eternal Rest, Ritual Foregone, Token Thanksgiving, Toon Table of Contents. Rare conditions, not
misplays.

Rerun after a bot fix (from `backend/`, about a minute on 9 threads):

```
./gradlew :duel-service:whyNotPlayed --args="from=pools/card-power-2008.csv per=200 threads=9 \
    out=pools/why-not-played-2008.md"
```

`cards='Name;Name'` checks named cards instead of the list (quote it: Gradle splits arguments on spaces).

## Running it

From `backend/` (needs the native core, as the other simulation tools; about 70 duels a second on 9 threads):

```
./gradlew :duel-service:cardPower --args="duels=30000 threads=9 games=build/card-power/games.tsv \
    out=pools/card-power-2008.md csv=pools/card-power-2008.csv"
```

Each duel is appended to `games` as it ends; started again with the same file, a run skips the duels already in it
(same seeds), so it can be stopped and resumed, or extended with a larger `duels=`. `duels=0` only rewrites the
report from the file. `ratings=` points at another ratings file; `seed=` changes the first seed.

# Deck plan: Machines (`machines`)

A Machine fusion deck with two engines:
- **Cyber Dragon:** Power Bond, Overload Fusion and Future Fusion make Cyber Twin Dragon, Cyber End Dragon and
  Chimeratech Overdragon. Proto-Cyber Dragon and The Light - Hex-Sealed Fusion stand in for a Cyber Dragon.
- **Union cannons:** X-Head Cannon, Y-Dragon Head and Z-Metal Tank become XY, XZ and XYZ-Dragon Cannon; V-Tiger Jet and
  W-Wing Catapult become VW-Tiger Catapult, and all five become VWXYZ. Frontline Base brings out a union piece.

Around them: Cyber Valley, Card Trooper, Blowback Dragon, Cyber Phoenix, Limiter Removal, Enemy Controller, Offerings
to the Doomed, Dark Core, De-Spell and Royal Decree.

The rules below are Claude's proposals. Theo took them as they stand (2026-12-28: "I like your suggested rules. I'm
lazy so we can go with those").

## Deck

- Bot deck name on the Bot Decks page: `Machines` (folder March 2008)
- List exported as .ydk to: `backend/duel-service/src/spike/decks/machines.ydk` (Theo's list of 28 Dec 2026, with 2
  V-Tiger Jet, 1 Cyber Phoenix, 1 De-Spell; Extra: Cyber End, 3 Overdragon, VWXYZ, 2 XYZ, 2 Cyber Twin, 2 XZ, 2 XY,
  2 VW)
- Win condition: a big fusion monster that attacks the turn it comes out (Power Bond's doubled Cyber Twin or
  Overdragon), or a cannon that clears their field with its discard effect.

## Baseline (before the plan)

From `backend/`: `./gradlew :duel-service:duelSim --args="src/spike/decks/machines.ydk src/spike/decks/<opponent>.ydk duels=200"`
(add `planB=<id>` for an opponent with a plan)

| Opponent deck | Duels | Win rate | Notes |
|---|---|---|---|
| gauntlet-player-10 | 200 | 74.5% | generic bot |
| gauntlet-player-19 | 200 | 64.0% | generic bot |
| gauntlet-player-20 | 200 | 70.5% | generic bot |
| monarchs (with its plan) | 200 | 5.0% | generic bot |
| demise-koa (with its plan) | 200 | 18.5% | generic bot |

What the generic bot did with the deck (16 logged duels against gauntlet-player-19):
- **Power Bond and no attack.** Power Bond made a 4-material Overdragon. Overdragon sent the bot's own Set Limiter
  Removal to the Graveyard, the bot ended the turn without attacking, and took 3200.
- **Overdragon on top of Overdragon.** Power Bond made an Overdragon, then Overload Fusion made a second one, which
  sent the first to the Graveyard.
- **Future Fusion and Limiter Removal whenever offered.** The generic rule values Overdragon by its printed ATK, which
  is "?" (-2 in the card data).

## Rules (Claude's, taken by Theo 2026-12-28)

1. **Power Bond:** only when the monster it makes can attack this turn, and only if the End Phase damage won't leave
   the bot in reach of the opponent's board. Lethal is always fine.
2. **Chimeratech Overdragon:** only when it's worth more than everything else of the bot's it sends to the Graveyard.
   Never on top of a Fusion Monster of the bot's.
3. **Future Fusion:** shows Cyber Twin Dragon while both Cyber Dragons are still in the Deck. Otherwise it shows
   Overdragon, but only as a mill with Overload Fusion in hand.
4. **Limiter Removal:** only for lethal. Otherwise only with Cyber Valley on the field, ready to banish the doubled
   monster for 2 cards before the End Phase destroys it.
5. **The cannons:** Frontline Base brings Y-Dragon Head or Z-Metal Tank, whichever completes XYZ-Dragon Cannon. XY or
   XZ only when the missing piece can't arrive this turn. The cannons' discard-to-destroy targets are left to the
   general removal rules.

## Claude's calls (where the rules don't say)

1. **Power Bond's monster:** the biggest one it can make: Cyber End Dragon (3 "Cyber Dragon"s in hand or face-up on
   the field), then Cyber Twin Dragon (2), then Overdragon, but only if call 3 allows it.
   - Only in Main Phase 1 with a Battle Phase to come.
   - **"In reach":** a battle estimate runs the bot's attacks, Power Bond's monster included. Each of their monsters,
     the hardest first, is attacked by the weakest attack that beats it. Power Bond then waits if the bot's Life
     Points after the End Phase damage would be at or below the ATK of their face-up monsters still standing.
   - If the turn would end with Power Bond's monster still able to attack, the plan goes to the Battle Phase instead.
   - Neither Power Bond nor Limiter Removal while a face-up card of theirs stops attacks (anything tagged
     `cannot-attack`: Nightmare's Steelcage, Swords of Revealing Light, Messenger of Peace). After the first build, a
     Power Bond Overdragon sat out a Steelcage turn and took 3200.
2. **The fused monster's Position and materials.**
   - The monster Power Bond, Overload Fusion or Future Fusion makes is always summoned in Attack Position. Overdragon's
     ATK is "?" until it's on the field, so the card rules put it in Defense Position, and then Tributed it for a
     Normal Summon.
   - Overdragon takes every Machine offered: each one is 800 ATK and another attack on a monster.
3. **What Overdragon is worth:** 800 × its materials (Machines in hand and on the field for Power Bond; on the field
   and in the Graveyard for Overload Fusion; Hex counts as the "Cyber Dragon"). Against that, it sends away:
   - 1000 for each other Spell or Trap of the bot's on the field (a Set Power Bond or Overload Fusion that is making
     it doesn't count);
   - for each monster that isn't a material, its stat (at least 1000).
   No Overdragon at all while the bot has a face-up Fusion Monster.
4. **Future Fusion as a mill:** after it shows Overdragon, Overload Fusion makes that Overdragon the same turn,
   whatever call 3 says, from the Cyber Dragon and Machines just milled. The Overdragon sends Future Fusion to the
   Graveyard (Future Fusion leaving would destroy it anyway), so nothing comes at the 2nd Standby Phase.
5. **Limiter Removal with Cyber Valley:** only in Main Phase 1, with a face-up Machine in Attack Position other than
   Valley.
   - The doubled monster is the strongest such Machine. It attacks, then in Main Phase 2 Valley's second effect
     banishes Valley and that monster to draw 2.
   - The card rules may not use Valley's draw before then.
   - In battle it's only chained for lethal, and never on the opponent's turn.
6. **Cannon order:** VWXYZ, then XYZ, then VW-Tiger, then XY or XZ (call 5's wait aside).
   - X-Head Cannon (or V-Tiger Jet) is the Normal Summon when one of its union pieces is in hand or on the field.
   - When Frontline Base can't bring the last piece of XYZ, the Normal Summon does.
   - A union equipped to X-Head Cannon counts: the contact fusions take materials from the Spell and Trap Zone too.

Everything else is the card rules': removal (the cannons' effects, Enemy Controller, Offerings to the Doomed, Blowback
Dragon), Card Trooper, Cyber Phoenix, Royal Decree, De-Spell, Dark Core, Proto-Cyber Dragon, the union equips, and
Frontline Base when it isn't completing a cannon.

## Card facts (from the scripts and engine probes)

- The contact fusions (VW, XY, XZ, XYZ, VWXYZ) are summoned only by banishing the materials the bot controls, on the
  field or equipped. Hex-Sealed Fusion can't stand in for them.
- Cyber End Dragon and Cyber Twin Dragon take no substitutes. Hex-Sealed Fusion stands in only for Overdragon's
  "Cyber Dragon" (and from the Graveyard, so it works with Overload Fusion).
- Proto-Cyber Dragon is a "Cyber Dragon" only on the field.
- Future Fusion (as errata'd) shows its monster and sends the materials at the bot's next Standby Phase, and
  summons it at the one after. It can't make Cyber End: the Main Deck has only 2 Cyber Dragons.
- In this core an effect's description is the card's code shifted left 20 bits, plus the effect's index (Cyber
  Valley's draw is `3657444 << 20 | 1`).

## Built (YGO-301)

The plan is code: `backend/duel-service/src/main/java/com/ygoleague/duel/bot/plans/MachinesPlan.java` (plan id
`machines`, picked per bot deck on the Bot Decks page). `MachinesPlanEngineTest` has a position per rule. The Future
Fusion tests only check that it's activated: what it shows happens on the next turn, which the one-turn positions
don't reach. 20 logged duels against gauntlet-player-19 show it mills both Cyber Dragons, and Cyber Twin arrives.

Win rates, 200 duels per opponent, same seeds; "after" is the bot with the plan:

| Opponent | Before | After |
|---|---|---|
| gauntlet-player-10 | 74.5% | 84.5% |
| gauntlet-player-19 | 64.0% | 69.5% |
| gauntlet-player-20 | 70.5% | 77.5% |
| monarchs (with its plan) | 5.0% | 10.5% |
| demise-koa (with its plan) | 18.5% | 24.5% |

## General-rule candidates

Misjudgements that aren't this deck's alone. They're on the board as the idea `bots-fusion-general`.
- **Overdragon's value.** The generic Power Bond and Overload Fusion rules value Chimeratech Overdragon by its printed
  ATK, which is "?". Call 3's estimate (800 a material, against what it sends to the Graveyard) and "never on top of
  your own Fusion Monster" would fit any deck that plays it.
- **A "?" ATK monster summoned by an effect** goes into Defense Position, because the position is chosen before its
  ATK is set. Then the Tribute choice sees a weak monster. The general position rule could ask what the ATK will be.
- **Power Bond's turn ends without an attack:** nothing general makes the doubled monster attack before the End Phase
  damage.

## Misplays seen

| Duel / replay | Turn | Bot did | Should have |
|---|---|---|---|

## Open questions

- None yet.

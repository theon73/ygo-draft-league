# Deck plan: Skill Drain (`skill-drain`)

A beatdown deck: Level 4 monsters with 2100-2400 ATK whose drawbacks (switching to Defense Position after attacking,
giving the opponent a draw, no direct attacks) are effects, so Skill Drain turns them into vanilla beaters. Rules below
are Theo's (2026-12-10) unless listed under "Claude's calls".

## Deck

- Bot deck name on the Bot Decks page: `Skill Drain` (folder March 2008)
- List exported as .ydk to: `backend/duel-service/src/spike/decks/skill-drain.ydk`
- Win condition: Skill Drain face-up, then attack every turn with 2200+ beaters that no longer pay for it.
- Key cards: Skill Drain (3), Fusilier Dragon while Skill Drain is or will be face-up.

What Skill Drain does to the deck's monsters (all checked in the engine's scripts):

| Monster | Drawback | Under Skill Drain |
|---|---|---|
| Goblin Attack Force, Goblin Elite Attack Force, Giant Orc, Indomitable Fighter Lei Lei | switch to Defense after attacking, locked until the end of the next turn | stay in Attack Position |
| Chainsaw Insect | opponent draws after each battle | no draw |
| Zombyra the Dark | can't attack directly; -200 ATK per kill | attacks directly, no loss |
| Fusilier Dragon, the Dual-Mode Beast | 1400/1000 without Tributes | 2800/2000, and it stays 2800 after Skill Drain leaves (the halving is gone for good once negated) |
| A Cat of Ill Omen | (its Flip is the upside) | Flip negated |

## Baseline (before the plan)

From `backend/`: `./gradlew :duel-service:duelSim --args="src/spike/decks/skill-drain.ydk src/spike/decks/<opponent>.ydk duels=600"`

| Opponent deck | Duels | Win rate | Notes |
|---|---|---|---|
| gauntlet-player-10 | 600 | 90.2% | generic bot, before YGO-158 |
| gauntlet-player-19 | 600 | 88.8% | generic bot, before YGO-158 |
| gauntlet-player-20 | 600 | 96.0% | generic bot, before YGO-158 |
| demise-koa (with its plan) | 600 | 38.3% | generic bot, before YGO-158 |

## Rules

**Skill Drain**

- Skill Drain on the bot's own monsters is the point. The card rules now know this for every deck (YGO-156): the
  bot's drawback monsters count for Skill Drain, not against it (bot-card-rules.md, the coverage review's locks).
  Generic bot with that change, 400 duels per Gauntlet deck and 600 vs Demise (with its plan), same seeds:

  | Opponent | Old Skill Drain rule | Drawback monsters counted |
  |---|---|---|
  | gauntlet-player-10 | 89.3% | 91.5% |
  | gauntlet-player-19 | 87.5% | 88.8% |
  | gauntlet-player-20 | 95.0% | 95.8% |
  | demise-koa (with its plan) | 27.5% | 38.3% |

**Fixing the hand**

- A Cat of Ill Omen: always put Skill Drain on top of the Deck.
- Gold Sarcophagus: Skill Drain, unless the bot already has one (in hand or on the field).

**Main Phase sequencing**

- Heavy Storm and Giant Trunade: never while the bot's Skill Drain is face-up.
- Skill Drain first, Heavy Storm as the backup (2026-12-12): with none of its Skill Drains on the field, the bot Sets
  one (after its attacks), though it holds Heavy Storm. The card rules' rule 20 (holding a Spell/Trap wipe, Set only
  what the opponent's next turn needs) kept two Skill Drains in hand behind Storm for a whole duel. Storm waits until
  Skill Drain is gone (above).
- Fusilier Dragon: Normal Summon it without Tributes when Skill Drain is face-up; it's a full 2800.
- Play aggressively: attack even when the monster will switch to Defense Position afterwards.

**Zero Gravity** (changes every face-up monster's position, on either player's turn)

- To stop attacks: on the opponent's turn, their attackers go to Defense Position.
- As a trick: switch the bot's beaters stuck in Defense Position (after attacking) back to Attack Position, on either
  player's turn.

## Claude's calls (where Theo's rules don't say)

1. **When to activate Skill Drain** (it's Set first, as a Trap): in answer to an opponent's monster effect (or the
   summon of an effect monster) on their turn; otherwise at the start of the bot's Main Phase 1, before its first
   attack, whenever it has a face-up monster with a drawback. Only out of lethal range after the 1000 LP. A second
   copy is held while one is face-up (the card rules already do this).
2. **Storm and Trunade with Skill Drain Set but not yet face-up:** also never; they'd destroy or return it.
3. **Fusilier without Skill Drain:** Normal Summon it without Tributes only if a Set Skill Drain can be activated
   this turn (the 2800 stays afterwards); otherwise every 2100+ beater comes first, and Fusilier at 1400 only when
   there's nothing else to summon. A two-Tribute summon at 2800: card rules.
4. **"Aggressive"**: a beater attacks whenever it destroys a monster or attacks directly, whatever the position
   switch. Chainsaw Insect's draw for the opponent doesn't hold it back either.
5. **Zero Gravity's net**: it flips every face-up monster, the bot's too. As a stopper: only when it stops more damage
   than it costs (the bot's own attackers go to Defense). As a trick on the bot's turn: when it puts at least one
   beater back in Attack Position and the attacks that follow deal more than they would without it (the opponent's
   monsters flip too: their Attack Position ones to Defense, their Defense ones to Attack). On the opponent's End Phase
   when that sets up the bot's next turn the same way.
6. **End Phase positions**: the beaters have 0 DEF (Lei Lei, Chainsaw, Goblin Attack Force, Giant Orc), so Defense
   Position protects nothing; they stay in Attack Position unless the card rules' End Phase threshold says otherwise
   and they have DEF to show for it (Goblin Elite Attack Force 1500, Fusilier 2000).
7. **A Cat of Ill Omen** while Skill Drain is face-up: its Flip is negated, so it's just a 500 body; Set it only with
   no Skill Drain face-up.
8. **Gold Sarcophagus with a Skill Drain already**: the card rules pick, with Heavy Storm and Giant Trunade left out
   while the bot's Skill Drain is on the field.
9. **Double Summon**: when it summons two beaters (or Fusilier plus one under Skill Drain) that attack this turn.

## The bot doesn't know these cards yet

From `pools/rule-coverage.md` and `card-tags.jsonl`: Double Summon has no tags; Fusilier Dragon has no tags (the
no-Tribute summon is the engine's, so the bot doesn't know it's 1400 or 2800); Zombyra's "can't attack directly" isn't
tagged (the engine still only offers legal attacks); Zero Gravity is "affects both sides".

## Built (YGO-158)

The plan is code: `backend/duel-service/src/main/java/com/ygoleague/duel/bot/plans/` (plan id `skill-drain`, picked per bot
deck on the Bot Decks page). Win rates, 600 duels per opponent, same seeds; "after" is the bot with the plan:

| Opponent | Before | After |
|---|---|---|
| gauntlet-player-10 | 90.2% | 92.5% |
| gauntlet-player-19 | 88.8% | 90.8% |
| gauntlet-player-20 | 96.0% | 96.8% |
| demise-koa (with its plan) | 38.3% | 44.8% |

How the calls were built:

- **Call 1 (when to activate Skill Drain)** needed no plan code: the card rules' lock rule (YGO-156) already activates
  it whenever the negation nets the bot something, at the start of Main Phase 1 or in answer on the opponent's turn,
  and holds a second copy.
- **Call 5 (Zero Gravity)** sums what a side's attacks win: direct damage, plus 1000 per monster destroyed and the
  damage through Attack Position monsters, the strongest attacker first into the best target it beats. "Stuck" beaters
  are the bot's monsters that attacked on its last turn and are now face-up in Defense Position (the bot's other
  monsters can be turned back by hand, so they count as attackers either way). As a stopper it must save at least 500.
- **Call 6:** the card rules may not turn a face-up Attack Position monster with under 1000 DEF to Defense Position,
  and a beater with under 1000 DEF summoned face-up comes out in Attack Position. (The card rules may still Set one
  against a bigger monster.)
- **Gold Sarcophagus** with a Skill Drain already in hand or on the field also skips another Skill Drain.
- **Double Summon:** only after the turn's Normal Summon, in Main Phase 1.

## Misplays seen

| Duel / replay | Turn | Bot did | Should have |
|---|---|---|---|
| Theo, 2026-12-11 | | Set nothing while holding Giant Trunade | Set its Traps: Trunade returns them (fixed for every deck, YGO-162) |
| Theo, 2026-12-11 | | No Bottomless Trap Hole on Vanity's Fiend or Mobius (Mobius then destroyed it) | Bottomless them (fixed for every deck, YGO-162) |
| Theo, 2026-12-11 | | Giant Orc attacked Renge rather than an Attack Position Snipe Hunter | Snipe Hunter (fixed for every deck, YGO-162) |
| Theo, 2026-12-11 | | No Zero Gravity against three direct attacks for 6100 | Zero Gravity (call 5's check waited for a Battle Phase step the core never announces; fixed, YGO-162) |
| Theo, 2026-12-12 | | Two Skill Drains and Heavy Storm in hand against no Spells or Traps: never Set anything | Set Skill Drain, keep Storm as the backup (YGO-170) |

## Open questions

- None yet; fill in after the baseline.

## Changes from the branch-point test (YGO-166, 2026-12-12)

Theo approved patching what the test found (search right / generic right, 1000 mirror duels):

- **Any face-up Skill Drain counts**, the opponent's too: it negates the bot's monsters just the same, so Fusilier is
  summoned without Tributes under theirs (search right 51, generic 2, with Goblin Elite and Zombyra).
- **Skill Drain for the bot's own half-ATK Fusilier:** activated from the Set when a face-up Fusilier is at 1400, and
  the 1000 LP leave the bot above the opponent's attackers' total. The card rules couldn't see the gain, Fusilier has
  no tags (search right 52, generic 7, over its patterns).
- **Karma Cut in Main Phase 1** on a face-up monster none of the bot's monsters can get past (its ATK in Attack
  Position, DEF in Defense, at least the bot's best ATK), with a card to discard. The removal rule weighs a card for
  two and can't see the attacks it opens (search right 21, generic 0).
- The general rules' new battle check (`docs/bot-card-rules.md`, YGO-166) covers the beaters Set or left face-down in
  front of a stuck 0-DEF monster.

# Deck plan: Fiends (`fiends`)

A DARK Fiend beatdown deck: 1800-2200 Level 4s, Level 6s off one Tribute (Vanity's Fiend, Skull Archfiend of
Lightning, Great Maju Garzett), Fires of Doomsday for Tributes and blockers, Snipe Hunter as repeatable removal, and
Fiend-support Traps (Hate Buster, Dark Illusion). Rules below are Theo's (2026-12-10) unless listed under "Claude's
calls".

## Deck

- Bot deck name on the Bot Decks page: `Fiends` (folder March 2008)
- List exported as .ydk to: `backend/duel-service/src/spike/decks/fiends.ydk`
- Win condition: out-trade the opponent with bigger monsters every turn, Snipe Hunter clearing the way.
- Key cards: Snipe Hunter (only 1); Great Maju Garzett with a 1400+ ATK Tribute available.

Checked in the engine's scripts:

- Fires of Doomsday can only be activated in a turn the bot hasn't summoned in, and it then stops every summon except
  a Set for the rest of that turn. Its tokens (0 ATK) can be Tributed only for a DARK monster; every monster here is
  DARK.
- Vanity's Fiend stops every Special Summon on both sides while it's face-up, the bot's included: Fires of Doomsday,
  Mystic Tomato, Infernal Prodigy, Dark Necrofear, Monster Reborn and Rope of Life.
- Snipe Hunter's effect has no once-per-turn limit: one discard and a 4-in-6 roll each time.

## Baseline (before the plan)

From `backend/`: `./gradlew :duel-service:duelSim --args="src/spike/decks/fiends.ydk src/spike/decks/<opponent>.ydk duels=600"`

| Opponent deck | Duels | Win rate | Notes |
|---|---|---|---|
| gauntlet-player-10 | 600 | 89.2% | generic bot, before YGO-158 |
| gauntlet-player-19 | 600 | 84.0% | generic bot, before YGO-158 |
| gauntlet-player-20 | 600 | 93.2% | generic bot, before YGO-158 |
| demise-koa (with its plan) | 600 | 28.8% | generic bot, before YGO-158 |

## Rules

**Fires of Doomsday**

- Never on the bot's own turn (it would stop the turn's Normal Summon).
- On the opponent's turn: to block an attack, or at their End Phase so the tokens are ready as Tributes for the bot's
  turn.

**Great Maju Garzett**

- Tribute any monster with 1400 or more ATK for him (he gets double its original ATK: 2800 or more).
- Not Snipe Hunter, in most cases.

**Snipe Hunter**

- Use it on backrow threats and powerful monsters.

**Mystic Tomato**

- Bring out Snipe Hunter, unless more of the opponent's monsters are still to attack; then Newdoria.

## General card rules (YGO-157)

Theo (2026-12-10): Garzett and Fires of Doomsday are card rules for every deck, and this deck relies on them
(bot-card-rules.md rule 19 and the coverage review's responses): Garzett's line is weighed per 1400+ Tribute, and Fires
of Doomsday is played only on the opponent's turn, by calls 1 and 2 below. The generic bot with the Fiends list, before
and after (400 duels per Gauntlet deck, 600 vs Demise with its plan, same seeds):

| Opponent | Before | After |
|---|---|---|
| gauntlet-player-10 | 90.5% | 91.8% |
| gauntlet-player-19 | 79.8% | 82.3% |
| gauntlet-player-20 | 90.3% | 92.5% |
| demise-koa (with its plan) | 28.8% | 28.9% |

## Claude's calls (where Theo's rules don't say)

1. **Fires of Doomsday, when exactly:**
   - Blocking: on an attack that would deal 1500 or more damage, or destroy a monster with 1800+ ATK, when the bot
     has no Trap that answers it (Hate Buster). The tokens appear and the attack is replayed into them.
   - End Phase: when the bot holds a Level 6 (Vanity's Fiend, Skull Archfiend) and has no other Tribute on the field,
     or when its field has no monsters (two blockers for the next turn).
   - Never while Vanity's Fiend is face-up on either side (the tokens can't come out).
2. **Garzett's Tribute:** the highest original ATK of 1400 or more, from Giant Orc (4400), Archfiend Soldier (3800),
   Opticlops and Zure (3600) down to Mystic Tomato (2800). Never a Doomsday Token, Infernal Prodigy, Renge or Sangan
   (Garzett at 0-600; Sangan is for Crush Card Virus and its search). Snipe Hunter (3000) only when it's the only
   1400+ monster and Garzett makes lethal or beats their best monster. Garzett before a plain Level 4 Normal Summon
   when the Tribute is on the field.
3. **The other Level 6s' Tributes** (Vanity's Fiend, Skull Archfiend): a Doomsday Token first, then Infernal Prodigy,
   then the weakest monster. They and Garzett share the fodder; Garzett takes the 1400+ monster, the others the
   tokens.
4. **Vanity's Fiend:** summon it when the opponent's deck special-summons (they have a monster that was Special
   Summoned, or used a Special Summon card this duel), or when it's simply the biggest summon available and the bot
   holds no Special Summon card it wants to play soon. Don't summon it while Mystic Tomato or Dark Necrofear is
   the bot's plan for the next turn.
5. **Snipe Hunter, what's worth a discard:** a face-up Continuous or Field card that hurts the bot, any Set card
   before the bot attacks, or a monster the bot can't beat in battle. Not a monster the bot beats anyway. Repeat while
   a worthwhile target is left and the hand has a spare card.
6. **Snipe Hunter's discards**, in order: a Fiend monster the bot can't use soon (fuels Dark Necrofear's 3 Fiends);
   a dead card (Fires of Doomsday with Vanity's Fiend face-up; Rope of Life); duplicates; never Garzett with a 1400+
   Tribute on the field, Snipe-worthy removal or Dark Necrofear itself.
7. **Crush Card Virus Tribute:** a Doomsday Token, then Sangan (its search triggers), then Infernal Prodigy, then
   Renge. Activate it when it destroys at least one of their monsters with 1500+ ATK, or at their End Phase otherwise
   to see their hand and thin their Deck.
8. **Sangan's search:** Snipe Hunter if it's still in the Deck, otherwise Mystic Tomato, otherwise Newdoria.
9. **Infernal Prodigy:** Special Summon it only as a Tribute for a Level 6 that turn (its draw needs a HERO, which the
   deck has none of).

## The bot doesn't know these cards yet

Vanity's Fiend has no tags (summoned by its ATK; its lock isn't weighed, call 4). Snipe Hunter is in the targeted
removal rule (rule 3) already. Garzett and Fires of Doomsday: the general rules above.

## Built (YGO-158)

The plan is code: `backend/duel-service/src/main/java/com/ygoleague/duel/bot/plans/` (plan id `fiends`, picked per bot
deck on the Bot Decks page). Win rates, 600 duels per opponent, same seeds; "after" is the bot with the plan:

| Opponent | Before | After |
|---|---|---|
| gauntlet-player-10 | 89.2% | 88.7% |
| gauntlet-player-19 | 84.0% | 83.3% |
| gauntlet-player-20 | 93.2% | 91.5% |
| demise-koa (with its plan) | 28.8% | 29.7% |

Flat: every change is inside the 95% interval (about ±3 points at 600 duels). The general Garzett and Fires rules
(YGO-157) already carried most of this deck's plan; the rest (Snipe Hunter's targets and discards, the Level 6s'
Tributes, Vanity's Fiend held back) doesn't move the win rate against these opponents.

How the calls were built:

- **Call 1:** only the Hate Buster part is plan code; the rest of Fires of Doomsday is the card rule.
- **Call 2:** the plan summons Garzett itself, before the card rules' summon, whenever a 1400+ Tribute other than
  Snipe Hunter is on the field (and then picks it); the card rules never summon him.
- **Call 4:** "the biggest summon available" is the card rules' choice; the plan only forbids Vanity's Fiend when it
  mustn't come out, and summons it itself when the opponent has Special Summoned this duel.
- **Call 5:** targets in this order: a monster the bot can't beat (the strongest; a tie isn't a win), a face-up
  Continuous or Field card, a Set card (Main Phase 1 only). At most 4 Snipes a turn.
- **Call 6:** "Snipe-worthy removal" is Torrential Tribute and Crush Card Virus. Repeats use only the listed spares
  (an unusable Fiend, a dead card, a duplicate); the turn's first Snipe may also discard the cheapest other card.
- **Call 9:** Infernal Prodigy comes out only with a Level 6 in hand and the Normal Summon unused; the plan then
  summons the Level 6 right away.

## Misplays seen

| Duel / replay | Turn | Bot did | Should have |
|---|---|---|---|
| Theo, 2026-12-11 | | Didn't use Rope of Life to bring Zure back as a blocker against a lethal Great Maju Garzett | Rope it (new card rule for every deck, YGO-162: bot-card-rules.md) |
| Theo, 2026-12-11 | | Ultimate Offering Tributed a Set Giant Orc to Set Great Maju Garzett face-down (4400 ATK, 0 DEF) | Summon him face-up (fixed, YGO-162) |
| Theo, 2026-12-11 | | Mystic Tomato brought out Renge (100 ATK) with attacks still to come | An attacker (Sangan, Infernal Prodigy...): recruiters now pick by ATK, YGO-162 |

## Open questions

- None yet; fill in after the baseline.

# Deck plan: Masked Beast (`masked-beast`)

The second bot game plan, after `demise.md`. Like Demise it's a ritual deck, but it has two bosses and no board wipe:
Masked Beast Des Gardius (Tribute 2, including Grand Tiki Elder or Melchid the Four-Face Beast; when it goes from the
field to the Graveyard it equips The Mask of Remnants from the Deck to an opponent's monster and takes control of it)
and The Masked Beast (Ritual, 3200, no effect). The plan wins by trades the opponent loses: Gardius taking a monster
on its way out, Hate Buster, Newdoria.

Rules below are Theo's (2026-12-10) unless listed under "Claude's calls".

## Deck

- Bot deck name on the Bot Decks page: `Masked Beast` (folder March 2008)
- List exported as .ydk to: `backend/duel-service/src/spike/decks/masked-beast.ydk`
- Win condition: land Gardius (or The Masked Beast), make every removal on Gardius cost the opponent a monster, and
  attack over what's left.
- Key cards (never discard, never use as a cost): the first Gardius; The Masked Beast while a Ritual Spell or Manju is
  in hand; Advanced Ritual Art; Brain Control; Monster Reborn.
- Spare cards: a second Gardius; a second The Masked Beast; Mystic Tomato and Newdoria before Tiki/Melchid.

The engine's Gardius script (checked) only equips a face-up monster the opponent controls, so it can never give one
of the bot's own monsters away. The steal does nothing when they have no face-up monster, the bot's Spell & Trap Zone
is full, or The Mask of Remnants isn't in the Deck (only 1 copy).

## Baseline (before the plan)

From `backend/`: `./gradlew :duel-service:duelSim --args="src/spike/decks/masked-beast.ydk src/spike/decks/<opponent>.ydk duels=600"`

| Opponent deck | Duels | Win rate | Notes |
|---|---|---|---|
| gauntlet-player-10 | 600 | 56.7% | generic bot, before YGO-158 |
| gauntlet-player-19 | 600 | 55.0% | generic bot, before YGO-158 |
| gauntlet-player-20 | 600 | 54.2% | generic bot, before YGO-158 |
| demise-koa (with its plan) | 600 | 19.2% | generic bot, before YGO-158 |

## Rules

**Fixing the hand**

- A bad hand: neither boss can be made. Gardius needs Tiki or Melchid (or Sangan, Mystic Tomato or Dark Factory to
  get one); The Masked Beast needs a Ritual Spell or Manju.
- Trade-In: always pitch a second Gardius (keep one). Pitch a second The Masked Beast too. Never pitch the only boss
  the hand can make. (A discarded boss can't come back with Monster Reborn: neither was properly summoned.)
- Allure of Darkness: never play it without a DARK monster in hand (no DARK means the whole hand goes). Banish a spare
  Level 8 first, then Mystic Tomato, then Newdoria; Tiki and Melchid last. With Trade-In also in hand, keep one Level 8
  for it.
- Sangan: Manju over Tiki or Melchid; Tiki or Melchid when Manju isn't needed. Mystic Tomato rarely.
- Mystic Tomato: bring out Tiki or Melchid if Gardius is in hand; otherwise Newdoria.
- Manju: Advanced Ritual Art by default. The Masked Beast only when a Ritual Spell is already in hand. Curse of the
  Masked Beast only when neither applies.
- Gold Sarcophagus: never The Mask of Remnants. On a bad hand, the missing piece; otherwise Brain Control or Monster
  Reborn.
- The Mask of Remnants in hand: always activate it to shuffle it back, so Gardius can steal again.

**Main Phase sequencing**

- Gardius before the ritual when both can be made: it costs no spell and is the bigger threat.
- Gardius's Tributes: one Tiki or Melchid, plus, in order: a monster taken with Brain Control; Sangan (its search
  triggers); a Manju that has searched; the other Normal monster. Keep Newdoria and Mystic Tomato for battle. Using
  up Tiki and Melchid is fine: the deck has 6, and Advanced Ritual Art sending them is fine too.
- Brain Control: take a monster to Tribute that turn (for Gardius or Curse), so they never get it back; or to attack
  with their big monster when it opens a really solid LP swing (lethal, or close to it).
- Dark Factory of Mass Production: whenever it can be played (2 Normal monsters in the Graveyard).

**Ritual Spells**

- Always Advanced Ritual Art over Curse of the Masked Beast when both can be played.
- Curse of the Masked Beast's Tributes: a Gardius on the field only if the opponent has a monster the bot can't get
  past, or a boss with a powerful effect (and it's face-up, so Gardius takes it); otherwise a spare Level 8 from hand,
  then spent monsters on the field, then two Level 4s from hand.

**Removal and control**

- Mask of the Accursed: only on the opponent's monsters, never one the bot means to destroy this turn. Biggest first.
  The card rules already do this (bot-card-rules.md rule 6, `CardRules.equip`, same as Ekibyo Drakmord): a
  can't-attack equip only goes on a face-up opponent's monster the bot can't beat in battle, valued by its ATK, and
  never on the bot's own. Not yet counted: removal the bot plays this turn, and the 500 a turn.
- Mask of the Accursed goes on after removal and Brain Control (Theo, 2026-12-10). Built as: can't-attack equips wait
  for Main Phase 2 (every deck; rule 6 already says so, the code doesn't check), so removal, steals and battles come
  first and it lands on what's still standing.
- Monster Reborn: the best monster in either Graveyard. A Gardius counts only if it was properly summoned, and it
  steals again only if The Mask of Remnants is back in the Deck.

**Combat**

- Newdoria and Mystic Tomato may attack into bigger monsters (Newdoria destroys one; Tomato brings out a monster).
- Gardius may attack into something that beats it when the opponent has another face-up monster worth taking.

**Set and chain**

- Hate Buster (most of the deck is Fiend): fire it when the attacker is their best monster, or when it would destroy
  Gardius (Gardius dies too and takes another monster).
- Dark Illusion: Set it with a boss on the field or about to be; chain it to anything that targets the boss.
- Trap Hole: the card rules.

**Going first**

- Summoning a boss on turn 1 is fine (unlike Demise).

## Claude's calls (where Theo's rules don't say)

1. **Second The Masked Beast is a spare for Trade-In** (as the second Demise was). Theo named the second Gardius.
2. **"Manju isn't needed"** (Sangan): the hand already holds The Masked Beast and a Ritual Spell, or a Manju.
3. **"Can't get past"** (Gardius as Curse's Tribute): no monster of the bot's beats it in battle and no removal in hand.
   "A powerful boss effect": to be listed per opponent card if it comes up; start with any monster of 2500+ ATK.
4. **Brain Control's "solid LP swing"**: the attack with their monster makes lethal this turn, or takes them to 2000 or
   less.
5. **Gardius attacking into a bigger monster**: only when the monster it would take has 1900+ ATK.
6. **"A monster the bot means to destroy this turn"** (Mask of the Accursed): one a bot attacker beats in battle this
   turn (the card rule already skips those), or one targeted by removal the bot will play this turn (not yet).

## The bot doesn't know these cards yet

From `pools/rule-coverage.md` and `card-tags.jsonl`: Curse of the Masked Beast has no tags at all; The Mask of
Remnants's tags are doubtful (so it won't shuffle itself back). The plan has to cover them, as Demise's plan did for
Garzett. (Mask of the Accursed is fine: its `equip: any` tag only means the card rule weighs both sides, and a
can't-attack equip is never worth anything on the bot's own monster.)

## Built (YGO-158)

The plan is code: `backend/duel-service/src/main/java/com/ygoleague/duel/bot/plans/` (plan id `masked-beast`, picked per bot
deck on the Bot Decks page). Win rates, 600 duels per opponent, same seeds; "after" is the bot with the plan:

| Opponent | Before | After |
|---|---|---|
| gauntlet-player-10 | 56.7% | 65.0% |
| gauntlet-player-19 | 55.0% | 64.3% |
| gauntlet-player-20 | 54.2% | 63.8% |
| demise-koa (with its plan) | 19.2% | 23.8% |

The plan covers Curse of the Masked Beast and The Mask of Remnants itself (it activates Remnants from the hand and picks
Curse's Tributes), so neither waits for card tags. Mask of the Accursed's Main Phase 2 rule is a card rule for every
deck (bot-card-rules.md rule 6); on its own it changed nothing measurable here.

More calls made while building (Claude's):

7. **The Normal Summon that makes Gardius:** with a mask alone on the field, the second monster in Theo's Tribute order
   (Sangan, Manju, the other mask, the cheapest other monster, Newdoria and Mystic Tomato last); with monsters but no
   mask, Melchid or Tiki.
8. **Brain Control for Gardius** only when no Normal Summon is left to bring the second monster; their strongest
   face-up monster. For Curse, when the levels are short and Advanced Ritual Art can't be played.
9. **The trades** (Newdoria, Mystic Tomato, Gardius into bigger monsters) come after the card rules' attacks, never for
   lethal damage to the bot, and the monster stays in Attack Position in Main Phase 1 so it can attack. Newdoria attacks
   their strongest, Mystic Tomato the one that costs the least LP. A trade is only into an Attack Position monster.
10. **Mystic Tomato** takes Tiki or Melchid only while Gardius is in hand and no mask is on the field; otherwise Newdoria.
11. **Gold Sarcophagus on a bad hand:** with Gardius, a mask; with The Masked Beast, a Ritual Spell or Manju; with a
    Ritual Spell, The Masked Beast; else Manju.
12. **Allure of Darkness's order** beyond Theo's: Sangan after Newdoria, before the masks; never a key card (Theo,
    2026-12-11: Allure then waits).

## Misplays seen

| Duel / replay | Turn | Bot did | Should have |
|---|---|---|---|
| Theo, 2026-12-11 | | No Trap Hole on a Tribute Summoned Vanity's Fiend | Trap Hole it (fixed for every deck, YGO-162: bot-card-rules.md) |
| Theo, 2026-12-11 | | Monster Reborn on a Grand Tiki Elder to trade with a 1500, Gardius in hand | Keep Reborn as Gardius's second summon |
| Theo, 2026-12-11 | | With The Masked Beast and Manju in hand, Allure of Darkness banished The Masked Beast | Summon Manju for Advanced Ritual Art, then the ritual |
| Theo, 2026-12-11 | | Set Manju (ARA in hand) against three 1500s | Summon it: its search is The Masked Beast, ritual this turn |

## Rules from the misplays (Theo, 2026-12-11; YGO-162)

- **Monster Reborn is Gardius's other summon.** With Gardius in hand, the Normal Summon and Monster Reborn make his two
  Tributes in one turn: Normal Summon any monster (Manju) and Reborn a Tiki or Melchid, or Normal Summon the mask and
  Reborn anything. Otherwise Reborn waits for Gardius, unless there's a really good target.
- **Allure of Darkness never banishes a key card.** With The Masked Beast and Manju, Manju's search makes the ritual.
- **Manju is summoned, not Set, when its search completes the ritual this turn** (Advanced Ritual Art in hand: it
  searches The Masked Beast; The Masked Beast in hand: it searches Advanced Ritual Art).

Built as (Claude's calls, YGO-162):

13. **"A really good target" for Monster Reborn** while Gardius waits: a monster with 2500 ATK or more in either
    Graveyard (call 3's boss line). Reborn is held only while Gardius has a way out (the hand can make him, or a
    Graveyard holds a mask).
14. **The order:** a mask on the field alone, the Normal Summon brings the second when it can, else Reborn brings the
    strongest monster in either Graveyard; monsters but no mask, a mask from the hand by Normal Summon, else Reborn's
    mask from either Graveyard; an empty field with Reborn in hand, the Normal Summon goes first: a mask when a
    Graveyard holds any monster, else Sangan or Manju when a Graveyard holds a mask.
15. **Allure with only key cards to banish** waits (it was call 12's last resort).

## Open questions

- None yet; fill in after the baseline.

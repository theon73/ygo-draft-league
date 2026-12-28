# Bot card rules

A running record of the general card rules for the duel bot: how it should use families of cards, not single cards.
Theo and Claude go through them one at a time (2026-12-07 on); each gets a decision here before any code. The rules
are Theo's (gameplay); how they're detected and built is recorded alongside.

Context: the generic bot (`backend/duel-service/.../bot/GenericBot.java`, YGO-109) judges cards only by what's on the
board, and in its Main Phase activates every card it may: so it plays Dark Hole while it's ahead, equips anything
anywhere, and burns at random moments. The March 2008 pool has about 2,300 card scripts, so the plan is a few dozen
rules over card families, with the families tagged per card in a generated file that Theo reviews where it's unsure.

Counts are cards in the March 2008 pool whose scripts declare that effect category.

## Status

| # | Rule | Status |
|---|---|---|
| 1 | Board wipes that hit both sides (Dark Hole, Torrential Tribute, Heavy Storm) | Decided |
| 2 | One-sided wipes (Raigeki, Harpie's Feather Duster) | Decided |
| 3 | Targeted removal (Fissure, Smashing Ground, Snipe Hunter) | Decided |
| 4 | Spell/Trap removal (Mystical Space Typhoon, Dust Tornado) | Decided |
| 5 | Equips that raise stats | Decided |
| 6 | Equips that lower stats (merged with 5: one equip rule) | Decided |
| 7 | Battle tricks (Rush Recklessly, Reinforcements, Mask of Weakness) | Decided |
| 8 | Draw and search first | Decided |
| 9 | Revival (Monster Reborn, Premature Burial, Call of the Haunted) | Decided |
| 10 | Stealing (Change of Heart, Brain Control, Snatch Steal) | Decided |
| 11 | Burn | Decided |
| 12 | LP gain | Decided |
| 13 | LP costs | Decided |
| 14 | Attack traps (Mirror Force, Sakuretsu Armor, Negate Attack) | Decided |
| 15 | Summon responses (Trap Hole, Bottomless Trap Hole, Horn of Heaven) | Decided |
| 16 | Expensive negation (Solemn Judgment, Seven Tools of the Bandit) | Decided |
| 17 | Battle-position tricks (Book of Moon) | Decided |
| 18 | Flip-effect monsters (Man-Eater Bug, Magician of Faith) | Decided |
| 19 | What to Tribute | Decided |
| 20 | Turn order | Decided |
| 21 | Declarations (Reasoning's Level) | Decided, built (YGO-121) |
| 22 | Dodges (Winged Rhynos, Strike Ninja) | Decided, built (YGO-121) |
| 23 | Summon effects (Gilford the Lightning, Monarchs, Breaker) | Decided, built (YGO-122) |
| 24 | Floaters (Sangan, Mystic Tomato, Giant Rat, Spirit Reaper) | Decided, built (YGO-122) |
| 25 | Card Trooper and Cyber Valley | Decided, built (YGO-122) |
| 26 | Effects instead of attacking (Black Luster Soldier - Envoy, Chaos Sorcerer) | Decided, built (YGO-122) |
| 27 | What the opponent's card does back (Pyramid Turtle, Reflect Bounder, Coelacanth) | Built (YGO-261), Theo to confirm |

**Scenario tests (Theo, 2026-12-07):** every rule gets tests that set up a board (the engine starts duels from a spec
with cards placed) and check the bot plays it the way Theo would, his examples first (the Demise and Torrential
Tribute case for rule 1). Numbers like the 1000-per-card unit can be tuned later if play looks wrong; the tests say
what "right" looks like.

Open questions across rules: how cards are tagged (proposed: a generated passcode → families file, from each script's
declared categories and targets, doubtful ones reviewed by Theo); build in two tickets (tags plus rules 1–8 and 20,
then the rest).

## Value (shared by every rule)

Theo asked how value is decided (2026-12-07). **Today** (`GenericBot.value`): a face-up monster is worth its higher
stat (ATK or DEF); everything else (Spells, Traps, face-down cards, cards in hand) a flat 1000, effectively "one card".

**Proposed** (awaiting Theo):
1. Base value as today, plus what ongoing cards add: an equip its stat change, a Continuous card its threat.
2. Threat: what a card would take from the bot next turn if left alone, from its tagged capabilities, valued against
   the actual board (a wipe effect: the cards it would hit; destroy-one: the best card it would pick; burn: its damage).
3. Spending a card from hand costs its base value (1000 for a Spell/Trap), which is how "count the wipe card as a
   cost" works.
4. LP count one to one with value; a lethal hit counts as losing.

**Decided (Theo, 2026-12-07):** monster value by position (ATK in Attack Position, DEF in Defense Position), and a
monster card is worth at least one card (1000; tokens only their stats: rule 13); 1000 is "one card" for Spells,
Traps, hidden cards and cards in hand; LP count one to one with value, and a lethal hit counts as losing. When the
opponent chooses, the bot assumes their choice is the worst for it (rule 10). Anything that Special Summons is valued
with the Tribute Summon it enables (rule 9). Random costs count at their expected value, safety limits at the worst
case (rule 13).

## 1. Board wipes that hit both sides

Mass effects on both players' cards at once. About 80 pool cards match "a group over both players' cards, no target"
in their scripts (a rough first scan, noisy), in three kinds:

- **Monster wipes:** Dark Hole, Torrential Tribute, Chaos End.
- **Spell/Trap wipes:** Heavy Storm, Malevolent Catastrophe, Giant Trunade (returns to hand).
- **Everything:** Chaos Emperor Dragon - Envoy of the End, Sky Scourge Norleras, Final Destiny.
- **Filtered:** they hit only some cards on both sides: Acid Rain (Machines), Burst Breath (monsters with ATK at most
  the tributed one's), Special Hurricane (Special Summoned monsters), Eternal Rest (equipped monsters), Needle
  Ceiling (with 4+ face-up), Warrior Elimination, Venom Swamp, Wild Fire, Weed Out, Token Thanksgiving...

Discussion (2026-12-07):

- **Q1, how "the opponent loses more" is measured:** Theo: card values and counts matter, but a good duelist weighs
  what the opponent's cards *can do*. His example: the opponent just summoned Demise, King of Armageddon (it can wipe
  the board); unless there's another way to deal with it, the bot should Torrential Tribute it even with more or
  stronger monsters of its own, or it loses everything and Demise stays. Ideally without listing powerful cards.
  Proposed (awaiting Theo): **value by threat.** The tags record each card's capabilities from its script (Demise: can
  destroy every other card on the field, once per turn, ignition). A card's threat is what it would take from the bot
  next turn if left alone, valued in context (Demise's threat is the bot's board it would wipe). A wipe compares two
  futures: fire (both lose what it hits) or hold (the bot keeps its cards now but loses what the opponent's threats take
  next turn). A cheaper answer that removes the threat in time comes first (Bottomless Trap Hole before Torrential
  Tribute). Face-down cards count at a flat value with no threat. Limits: one turn ahead, field threats only, no hand
  prediction or combos. **Theo: yes to the threat model** (and it's the value model for the later rules too).
  Margin: Theo prefers any positive result over a fixed margin. Proposed in its place: count the wipe card itself as
  a card the bot spends (the flat 1000 of a non-monster card), so a near-even trade (+100) keeps Dark Hole for a real
  threat while any true gain fires. **Theo: agreed** (the value model's "a card spent costs one card" settles it).
- **Cheaper answer first:** **agreed.** When two cards could deal with the same threat in time, the bot uses the one
  that costs it less (Bottomless Trap Hole before Torrential Tribute against a just-summoned Demise), including when one
  is a monster's effect and the other a trap.
- **Q2, desperation:** agreed: fire when the bot would otherwise lose (lethal next turn it can't stop in battle).
- **Q3, wipe before summoning:** agreed: hold its own summon until after its wipe (see rule 20).
- **Q4, wipe Traps** (Torrential Tribute on a summon, Malevolent Catastrophe on an attack): the same test at the moment
  they can go off, counting the card being summoned; follows Q1.
- **Q5, filtered wipes:** agreed: the tags record each filter (Machines, Special Summoned, equipped...) so the test
  counts only the cards a wipe really hits.

**Decision (2026-12-07):** a wipe that hits both sides is used when, by the value model (threats included), the
opponent loses more than the bot does plus the wipe card itself; or when the bot would otherwise lose (lethal next turn
it can't stop in battle). The bot holds its own summon until after its wipe. Wipe Traps take the same test when they
can go off, counting the card being summoned. Filters come from the tags. A cheaper answer to the same threat comes
first. Tests: Demise just summoned, the bot with more and stronger monsters and Torrential Tribute set: it activates;
the same without a threat on the opponent's side and a near-even board: it holds.

## 2. One-sided wipes

Mass effects on the opponent's cards only, so the bot loses nothing on the board. From a scan of the pool (cards that
act on a group of the opponent's cards with no target), the ones in this family:

- **Monsters:** Raigeki; Lightning Vortex (discard 1: the opponent's face-up monsters); Dark Magic Attack, Burst Stream
  of Destruction, Ojama Delta Hurricane!! (each needs specific monsters); Gilford the Lightning, Darklord Zerato
  (monsters that do it when summoned or by effect).
- **Spells/Traps:** Harpie's Feather Duster; Des Croaking (needs three copies of a card).
- **Everything on their field:** Mega Ton Magical Cannon (10 Spell Counters), Elemental Burst (tribute 4 monsters),
  Huge Revolution (needs specific monsters).
- **Flip-up and lock:** Swords of Revealing Light (also stops attacks for three turns), Dark-Piercing Light. These
  aren't removal; proposed to leave them to rule 17 (battle-position tricks).
- Not here: Fissure and Smashing Ground destroy one monster the card picks (rule 3); Mirror Force and its kind answer
  an attack (rule 14).

Discussion (2026-12-07):

- **Q1, when to fire:** value model, agreed: fire when the opponent's losses beat the cost (the card, plus extra costs:
  Lightning Vortex's discard, Elemental Burst's four Tributes, Burst Stream stopping the bot's other attacks).
- **Q2, battle first:** agreed, and Theo adds: if summoning a monster from hand lets the bot win the battles instead,
  try that first. Theo's caution: some monsters punish being attacked (Newdoria, D.D. Warrior Lady), so "attack instead
  of wipe" must weigh their effects; a face-down one (Old Vindictive Magician) gives no information. Proposed: the tags
  record battle reactions (destroyed by battle: destroy a monster; after battle: banish both; floaters like Sangan and
  Mystic Tomato; reflected damage), and the attack line's value subtracts what they'd cost the bot. Open: face-down
  monsters: **no penalty** (Theo): the bot sees what a player sees, and sometimes walks into a flip effect like one.
- **Q3, holding for a bigger payoff:** no: fire once it's positive (hard to tune otherwise).
- **Q4, timing:** agreed: Spells in Main Phase 1 before attacks; Trap versions at the start of the opponent's Battle
  Phase.
- **Q5, monster versions** (Gilford the Lightning): **left to the summon rules** (Theo).

**Decision (2026-12-07):** a one-sided wipe is used in Main Phase 1, before attacks, when what the opponent loses
(value model, threats included) beats its cost: the card plus any extra cost (a discard, Tributes, the bot's other
monsters not attacking). Battle comes first: if the bot's monsters, or one it can summon from hand, win the battles
instead (after the defenders' battle reactions, from the tags), it does that; but a wipe that opens lethal direct
damage fires. Face-down monsters count at the flat value with no penalty. No holding for a bigger payoff. Trap
versions fire at the start of the opponent's Battle Phase. Monsters that wipe when summoned are the summon rules'.
Tests: Raigeki against one 500-ATK monster holds, against an 1800 one fires; against a Newdoria the bot's monster
could beat, it wipes instead of attacking; with a summonable monster that wins every battle, it summons and attacks.

## 3. Targeted removal

One of the opponent's monsters removed. In the pool: about 30 Spells and Traps that target (Acid Trap Hole,
Compulsory Evacuation Device, Back to Square One, Dragon's Gunfire, Edge Hammer, Flint Missile...); cards that pick one
themselves (Fissure: lowest ATK; Smashing Ground: highest DEF); about 105 monsters whose effect removes a card
(Breaker the Magical Warrior, Armed Dragon LV5, Blast Juggler...). Spell/Trap removal is rule 4.

**Decision (2026-12-07, Theo):**

- **Target:** the opponent's best by the value model. Destroy and banish count alike; a bounce to hand is worth the
  monster's board value less the card they keep (a Fusion bounced to the Extra Deck: all of it).
- **When:** the rule 2 test (gain beats the card plus extra costs), battle first. Cards that pick their own target are
  judged on the card they'd really hit: Fissure takes the opponent's lowest-ATK monster, and the turn player can't
  choose (the tags say how each card picks).
- **Trap timing:** when the opponent attacks (remove the attacker if the attack would cost the bot), or before a
  powerful effect can be used: Theo's example, send Demise back to the hand before it wipes the board. Rules note
  (Claude): removing a card in response to its effect doesn't stop the effect, so the window is the last moment
  before the effect can be used; for an ignition effect like Demise's, that's the response to its summon (rule 15,
  with this rule's value test). The tags say which effects are ignition and which are triggers.
- **Acid Trap Hole** (Theo): activate on an opponent's face-down Defense monster whenever possible, unless the bot
  knows its DEF exceeds the threshold (it saw the card face-up before it was turned face-down). This needs the bot to
  **remember cards it has seen**, as a player would: the engine shows a card's identity when it turns face-down from
  face-up (Sight), and the bot keeps it.
- **Monster effects that remove** (Breaker, Armed Dragon LV5): the same test, the effect's cost counted (a discard,
  a counter, the 300 ATK Breaker loses).

Tests: Fissure judged on the opponent's lowest-ATK monster, not their best; Compulsory Evacuation Device on a
just-summoned Demise; Acid Trap Hole on an unknown face-down monster, but not on one the bot saw with 2500 DEF.

**Refined (YGO-121, Theo's Blowback Dragon case):** "battle first" is for removal that costs something (a card, LP, a
discard). A monster's own removal effect with no cost (Blowback Dragon) is used in Main Phase 1, before attacking: it
may dispatch a threat, and a monster it destroys frees an attacker for another target or direct damage. Test:
`blowbackDragonUsesItsEffectBeforeAttacking`.

## 4. Spell/Trap removal

Theo (2026-12-07): removal like Mystical Space Typhoon has a more nuanced priority. If there's no face-up card that
is a pain, it can target an unknown face-down card; otherwise it should hit first the cards that stall the game,
restrict the bot, or threaten damage: Burden of the Mighty, Wall of Revealing Light, Skill Drain, Swords of Revealing
Light, Ekibyo Drakmord, Wave-Motion Cannon.

In value-model terms (proposed): a face-up card's threat is what it costs the bot each turn (stall: the attack damage
it stops; restrict: the ATK or effects it takes away; damage: the burn it builds toward), so these outscore a
face-down card's flat 1000, giving Theo's order without a card list. Open:

**Decision (2026-12-07, Theo):**

- **Targets:** face-up cards by threat first (what they cost the bot each turn: stall, restriction, damage), which
  puts Theo's examples (Swords of Revealing Light, Skill Drain, Burden of the Mighty, Ekibyo Drakmord, Wave-Motion
  Cannon...) ahead of anything face-down.
- **Face-down targets:** a face-down Spell/Trap is worth 500 more when the bot is about to attack (it may be Mirror
  Force), so MST on it before attacking comes out positive; with no attack planned, the bot holds MST.
- **Chaining:** in response to cards whose effect needs them to stay on the field (Equip Spells, Call of the
  Haunted; tagged), when that beats the card's cost. Never in response to a Normal Trap (it resolves anyway); a Set
  card that may be a Normal Trap can be hit preemptively when the bot judges it worth it.
- **Trap versions** (Dust Tornado): the same targets on the opponent's turn, in response to a Continuous card's
  activation or at their End Phase on a Set card.

Tests: MST hits a face-up Swords of Revealing Light over a Set card; MST on a Set card before attacking, held when not
attacking; MST chained to an opponent's Axe of Despair, not to a Mirror Force.

## 5. Equips that raise stats

About 105 equip Spells in the pool: 52 plain boosts (Axe of Despair, Black Pendant, Book of Secret Arts, Beast
Fangs...), 10 trade-offs (+ATK, -DEF: Sword of Dark Destruction, Burning Spear...), special abilities (piercing: Fairy
Meteor Crush; can't be destroyed in battle: Mist Body, Heart of Clear Water; attacks directly: Opti-Camouflage Armor;
Megamorph: double when behind on LP, else half). Weakeners and lockers are rule 6.

Discussion (2026-12-07):

- **Q1, when:** play it when it wins a battle this turn, or protects a monster; hold otherwise (a plain +1000 equip
  only breaks even: card 1000, stat 1000; the two-for-one risk counts when the opponent has Set cards). Theo: what about
  a lone monster that must face whatever the opponent summons next turn? Most Level 4 and lower monsters are under 2000
  ATK, so maybe it's worth playing once it gets the monster over that. The pool agrees: of its 1,099 Level 1-4 main-deck
  monsters the median ATK is 1100, 90% have 1750 or less, 95% 1850 or less, 3% reach 2000. Proposed: a **next-turn
  baseline** from the season's pool (not hardcoded): the ATK that beats 95% of its Level 1-4 monsters (1900 here; 2000
  would be 97%). Protecting means lifting a monster that wasn't safe above that baseline and the opponent's best
  face-up monster; what's saved is its value plus the battle damage avoided. **Theo: 95%.**
- **Q2, which monster:** Theo: the strongest compatible one, typically; **yes** to the exception: when the strongest
  gains nothing new but a weaker one would newly destroy something this turn, the weaker one.
- **Q3, trade-offs** (+ATK, -DEF): the net in the monster's position, **and whose monster it is** (Theo): on an
  opponent's monster a trade-off can be a weapon (-DEF on a Defense Position monster).
- **Q4, abilities from the tags:** agreed (pierce: the extra damage; battle protection; direct attack: ATK as damage;
  Megamorph on its own monster only when behind on LP, else on the opponent's best, rule 6).
- **Q5, timing:** agreed: winning a battle, Main Phase 1 before attacking; protecting, Main Phase 2.

**Decision (2026-12-07):** an equip that raises stats is played when it wins a battle this turn (Main Phase 1, before
attacking) or protects a monster (Main Phase 2): lifts a monster that wasn't safe above the opponent's best face-up
monster and the **next-turn baseline**, the ATK that beats 95% of the season pool's Level 1-4 monsters (1900 for the
March 2008 pool). Otherwise it stays in hand; the two-for-one risk counts when the opponent has Set cards. It goes on
the strongest compatible monster, unless only a weaker one would newly destroy something this turn. Trade-offs count by
their net in the monster's position and by whose monster it is. Abilities (pierce, battle protection, direct attack,
Megamorph) are valued from the tags. Tests: a lone 1600-ATK monster gets Axe of Despair in Main Phase 2 (2600, above
the baseline); a 2400-ATK monster facing nothing bigger keeps it in hand; a weaker monster gets it when that's the one
that newly wins a battle.

**Refined (YGO-121, Theo's Malevolent Nuzzler case):** the bot equipped a 1600 in Main Phase 2 to protect it, after
it had attacked his open LP without the +700. An equip that would protect a monster that attacks this turn (directly,
or through an Attack Position monster it beats anyway) now goes on in Main Phase 1, its boost counted as extra damage:
the card is spent either way. A boost that makes the turn's direct attacks lethal is always played. A boost that only
adds damage (the monster is safe already) still waits: 700 damage is less than the card. Test:
`aProtectingEquipGoesOnBeforeADirectAttack`.

## 6. Equips that lower stats

Equips that hurt the monster they're on, so they go on the opponent's: Paralyzing Potion (a non-DARK monster can't
attack), Ekibyo Drakmord (can't attack, destroyed after two turns), Flint (-300 ATK, can't attack or change position),
Ring of Magnetism (-500/-500, the opponent must attack it), Shooting Star Bow - Ceal (-1000 ATK, but attacks
directly), Mask of the Accursed (can't attack, 500 damage to its controller each turn), Megamorph when the bot has
more LP (halves ATK), and trade-off equips whose net is negative on the target (rule 5).

**Decision (2026-12-07, Theo):**

- **Placement:** the bot values each equip on every legal target, its own monsters and the opponent's, and takes the
  best, so rules 5 and 6 are one equip rule and double-edged cards need no special case (Shooting Star Bow - Ceal on
  its own monster: it attacks directly; on the opponent's 2400: it drops to 1400).
- **When:** weakening, when it lets a bot monster win a battle this turn or keeps the opponent's monster from running
  one over next turn; can't-attack (Paralyzing Potion, Ekibyo Drakmord, Flint), worth the damage and destruction the
  attacker would cause next turn, best on the opponent's strongest attacker the bot can't beat in battle (Ekibyo's
  later destruction counts as near-full removal); burn (Mask of the Accursed), the attack stopped plus 500 a turn.
- **Ring of Magnetism's** forced attacks: skipped for now; only its -500/-500 counts.
- **Timing:** Main Phase 1 to win a battle this turn; Main Phase 2 to stop the opponent's next attack.
  **Refined (2026-12-10, Theo, Masked Beast plan):** can't-attack equips (Mask of the Accursed, Ekibyo Drakmord...)
  only in Main Phase 2, after the turn's removal, Brain Control and battles, so they land on what's still standing.
  Built (YGO-158) while the bot has a face-up Attack Position monster: with nothing to battle with, the bot ends its
  turn from Main Phase 1, so the equip goes on there. Generic bot on the Masked Beast list, 600 duels each, before and
  after: 56.7/55.0/54.2% vs Gauntlet players 10/19/20, 57.2/55.3/54.3% after; vs Demise 19.2% both (no measurable
  change: the deck runs one Mask of the Accursed).

Tests: Paralyzing Potion on the opponent's 2400 attacker when the bot can't beat it; Flint on the monster that then
loses to the bot's attacker; Shooting Star Bow - Ceal valued on both sides.

## 7. Battle tricks

ATK/DEF changes until the end of the turn, about 45 in the pool: Spells (Rush Recklessly, Riryoku, Limiter Removal,
Power Bond, Graceful Dice, Unity...) and Traps (Reinforcements, Mask of Weakness, Castle Walls, Rising Energy, Energy
Drain, Snake Fang...).

**Decision (2026-12-07, Theo):**

- Used only when it **flips a battle's result**: a bot monster saved, an opponent's destroyed, battle damage avoided
  or dealt, minus the card; never when the result stays the same.
- **On the bot's attacks:** when it lets an attacker beat a monster it couldn't, or the extra damage is lethal;
  otherwise held.
- **On the opponent's attacks:** activated at the attack declaration, when it changes that battle's outcome. The
  bot's own face-down defender counts at its DEF (YGO-261, Theo's duel 15: Shrink stayed Set while a Set Harpie Lady 1
  was destroyed by an attacker that, halved, would have bounced off).
- **Prices count:** Limiter Removal's end-of-turn destruction (only for lethal or when what it wins outweighs the lost
  Machines), Power Bond's damage, Rising Energy's discard.
- **Fewest tricks:** with two in hand, the fewest that flip the battle.
- **Not in the Main Phase** (YGO-264, Theo): a Quick-Play Spell or Trap trick waits for a battle; the hard bot doesn't
  try one in its Main Phase either (Khuf's duel of 2026-12-26: it Shrank a face-up Defense Position Marshmallon in Main
  Phase 2, which did nothing). Normal Spells keep their own Main Phase 1 rule (Riryoku).

Tests: Rush Recklessly turns a 1600 attacker into a winner against a 2000 monster; held when the attacker already wins;
Reinforcements at the declaration of an attack that would destroy the bot's monster; one trick, not two, when one is
enough.

## 8. Draw and search first

In the pool (Pot of Greed and Graceful Charity are Forbidden in March 2008): about 120 draw cards (Allure of Darkness,
Card of Sanctity, Card Destruction, Jar of Greed, Accumulated Fortune; monsters like Card Trooper and Cyber Valley) and
about 60 searchers (Reinforcement of the Army, Terraforming, E - Emergency Call, Emissary of the Afterlife, Painful
Choice...).

**Decision (2026-12-07, Theo):**

- **Order:** draw and search at the start of Main Phase 1, before anything else, unless a card needs something first.
- **What to search:** the card that would do the most this turn by these rules (each candidate tried), falling back to
  the highest value.
- **Costs:** discards and banishes take the least useful cards; cards that help the opponent too count their share
  (Card of Sanctity: the bot's draws minus the opponent's; Card Destruction: only when it improves the bot's hand more,
  by hand size; Painful Choice: worth the worst of the five, the opponent picks).
- **Deck-out:** never draw or search into a deck that leaves no draw next turn (a hard rule).
- **Draws that skip the Draw Phase** (Theo, YGO-123: Reckless Greed went off at the end of his turn, so the bot skipped
  the draw it was about to make): never at the end of the opponent's turn, only in the bot's own Main Phase 1, after
  its draw. Tagged `skip-draw` from the script (`EFFECT_SKIP_DP` on its own player); Offerings to the Doomed counts the
  skipped draw as one card in its cost.

**Standing Traps** (Theo, YGO-123: Fairy Box went on at the end of his turn and paid 500 LP at the bot's Standby Phase
before it could do anything; with his Mirage Dragon out it couldn't have been activated in the Battle Phase anyway).
A Trap whose activation does nothing by itself, working on the opponent's attacks (Fairy Box, Mirror Wall, Ordeal of a
Traveler, Begone, Knave!, Des Counterblow) or carrying an upkeep (Imperial Order), is never activated at the end of
the opponent's turn nor in the bot's own Main Phase. One that works on attacks goes on at the start of the opponent's
Battle Phase while they have a monster in Attack Position, or in their Main Phase 1 when their field stops Traps in the
Battle Phase (Mirage Dragon, Pitch-Black Warwolf: tagged `no-traps-in-battle`); the others go on during the
opponent's turn before its End Phase.
- **Monsters that draw** follow the same test; summoning them is the summon rules'. Theo, for later: Card Trooper
  should almost always mill 3; Cyber Valley is usually summoned face-up and used to end a Battle Phase, protecting LP
  while keeping card advantage.

Tests: searching the monster that wins a battle over the biggest one; no draw that would deck the bot out; Card of
Sanctity held when the bot's hand is the bigger one.

## 9. Revival

Monster Reborn (either Graveyard), Premature Burial (800 LP), Call of the Haunted (Trap), and the like.

**Decision (2026-12-07, Theo):**

- **Which monster:** the one worth most this turn and next by the value model (threats, battle reactions, winning a
  battle now), from either Graveyard where the card allows: the opponent's monsters are targets when they're better.
- **When:** Spells in Main Phase 1 when the monster wins a battle or gives a Tribute, else Main Phase 2 to protect LP;
  Call of the Haunted on the opponent's attack when the monster can block or beat the attacker, or at the end of their
  turn.
- **Costs:** Premature Burial's 800 LP is minimal and usually no issue; the risk of losing the monster with its card is
  one the bot lives with, like equips.
- **Weak targets:** no special rule; the value test holds a 1200-ATK target, **unless** it gives a Tribute for a Tribute
  Summon from hand. **General principle (Theo):** anything that Special Summons a monster is valued with the Tribute
  Summon it enables, when that line is worth more.

Tests: Monster Reborn on the opponent's better monster; held on a lone 1200-ATK target; used on it when a 2400 in hand
can then be Tribute Summoned.

## 10. Stealing

Change of Heart and Brain Control (800 LP; both until the end of the turn), Snatch Steal (an equip, permanent; the
opponent gains 1000 LP each Standby Phase), Creature Swap (each gives one monster), and monster effects like Alien
Hypno and Aussa the Earth Charmer.

**Decision (2026-12-07, Theo):**

- **Which monster:** the opponent's best by the value model, counted twice (their loss plus the bot's gain while it
  holds it).
- **Until-end-of-turn steals** (Change of Heart, Brain Control): worth what the bot does with it this turn: attack,
  Tribute it for a Tribute Summon (so it never goes back), or use it as a cost; else held.
- **Snatch Steal:** removal plus a monster, minus the opponent's 1000 LP each Standby Phase; the two-for-one risk is
  lived with.
- **Creature Swap** (Theo): the opponent picks which monster they give, so it's their best only when they have one.
  The bot assumes their least valuable; worth it mainly when they have one monster, or the bot gives away a token or a
  spent monster. **General principle:** when the opponent chooses, assume the choice that's worst for the bot (also
  Painful Choice, rule 8).
- **Timing:** Main Phase 1, before attacks.
- **Soul Exchange** (Theo, YGO-126: the bot played it with nothing to Tribute Summon, so it did nothing): only for a
  Tribute Summon from the hand it makes possible, before the Normal Summon; worth that summon plus the monster the
  opponent loses, less the card and the turn's attacks (it skips the Battle Phase). The target is then Tributed first.
  Tagged `tribute-theirs` (its `EFFECT_EXTRA_RELEASE` on an opponent's monster) and `no-battle`; it had no tags before,
  so the generic play used it whenever it could.

Tests: Change of Heart on the opponent's 2400, then a Tribute Summon with it; Creature Swap against a lone monster but
not against a full field.

## 11. Burn

About 190 damage cards in the pool: one-shot (Ookazi, Tremendous Fire, Hinotama, Just Desserts, Ring of Destruction),
ongoing (Wave-Motion Cannon, Lava Golem, Stealth Bird), monster effects (Cannon Soldier...).

Discussion (2026-12-07):

- **Q1, flat burn** (Ookazi, Meteor of Destruction): **Theo: just play them.** The tricky ones depend on the board or
  the opponent's LP: Just Desserts, Ring of Destruction, Wave-Motion Cannon. Open: Just Desserts (500 per opponent
  monster): **Theo: (a)**, when it deals 1000+ (two or more monsters) or is lethal.
- **Q2:** attacks first, burn after, unless burn alone is lethal: agreed.
- **Q3, Wave-Motion Cannon:** Theo: it can't be chained to removal (it's sent to the Graveyard as its activation, Spell
  Speed 1), so it has to be preemptive. **Always fire when lethal.** Otherwise Theo's idea: a chance to fire that
  grows with the charge (his 10% at 1000, 30% at 2000, 50% at 3000...). Proposed scale, checked once per bot turn in
  Main Phase 2 after attacks: 1000 10%, 2000 30%, 3000 50%, 4000 70%, 5000 90%, 6000+ 100%; ignoring removal it fires
  on average at about 3000 (3000 about 32% of the time, 2000 27%, 4000 22%, 1000 10%). Overrides: lethal (counting this
  turn's attacks) always; desperation (rule 1) always; optionally +20% when the opponent has Set cards and has used
  Spell/Trap removal this duel. Seeded, so duels replay exactly. **Theo: agreed**, steps and bump included.
- **Q4, Ring of Destruction:** Theo: a removal Trap (rules 3 and 14) more than burn; burn rules apply only as "never
  lethal to the bot itself".
- **Q5, Cannon Soldier-style:** damage minus the Tributed monster, mostly a finisher: agreed.

**Decision (2026-12-07):** flat burn is just played; Just Desserts when it deals 1000+ or is lethal; within a lethal
turn, attacks first, burn after (unless burn alone is lethal); Wave-Motion Cannon by the scale above, always when lethal
or desperate; Ring of Destruction follows the removal rules, never lethal to the bot; Cannon Soldier-style effects as
finishers. Tests: Ookazi played on sight; Just Desserts held against one monster, played against two; Wave-Motion
Cannon fired at 2000 when that's lethal.

## 12. LP gain

**Decision (2026-12-07, Theo):** flat gain (Dian Keto, Blue Medicine) is played in Main Phase 2 when the bot has
nothing better to do: no point holding it. Upstart Goblin is played with the draw cards at the start of the turn,
unless the opponent is within lethal reach this turn and its 1000 could save them. Ongoing gain (Solemn Wishes): early,
when there's a free zone and nothing better. Gift of the Mystical Elf: when it heals 1000+ (four or more monsters), or
as nothing-better-to-do. Tests: Dian Keto in Main Phase 2, not before a better play; Upstart Goblin held when the
bot's attacks are exactly lethal.

## 13. LP costs

One-time (Premature Burial, Brain Control 800; Skill Drain 1000; Solemn Judgment half the LP), upkeep (Messenger of
Peace 100, Imperial Order 700 each Standby Phase), attack costs (Dark Elf 1000), random costs (Jirai Gumo: a coin on
attacking, tails halves the attacker's controller's LP).

Discussion (2026-12-07):

- **Q1, one-time costs:** one to one in the value, and never pay into lethal range of the opponent's field next turn
  unless it wins or prevents the loss. Theo: judge that on the **board after the play**: Premature Burial for a Blue-Eyes
  that stops the opponent's field is good even at low LP. Agreed.
- **Q2, Solemn Judgment's half:** the price comes from here; its worth is rule 16's (Theo: great for tempo and board
  advantage even at a heavy LP cost; to flesh out there).
- **Q3, upkeep:** keep paying while the card's value beats the cost and paying doesn't risk lethal. Theo: unless it
  stops the bot pressing its own advantage (Messenger of Peace also blocks the bot's 1500+ attackers). So a continuous
  card that affects both players is valued for both: the attacks it stops against the bot minus those it stops the bot
  making; negative, and the bot stops paying.
- **Q4, attack costs:** attack when the attack is worth more than its cost. Theo: sometimes it's better to destroy a
  monster just so the opponent can't Tribute it next turn. Proposed: a monster is worth **at least one card** (1000)
  whatever its stats (a card, a blocker, Tribute fodder). Jirai Gumo: random costs count at their **expected** value in
  the decision (50% of half the LP), but the safety limit uses the **worst case** (no attack if tails would leave the bot
  in lethal range). **Theo: expected value, yes.** On the floor, Theo's worry: Scapegoat into Dark Elf, the bot would
  pay 4000 LP attacking sheep for no damage, and they can't be Tributed anyway; and would it change the earlier removal
  decisions? Refined proposal: the floor is about losing a card, so it applies to **monster cards** (at least 1000),
  not **tokens** (their stats only: Scapegoat's sheep are worth 0). Dark Elf never attacks a sheep (0 - 1000), Raigeki
  holds against four of them. Earlier tests unchanged: Raigeki against one 500-ATK monster card is 1000 - 1000 = 0,
  still held; against 1800, still fired; a weak monster card is break-even against removal, never a free target. What
  changes: losing a weak monster card of its own counts as losing a card. Tribute-fodder denial alone stays break-even
  (no bonus for now). **Theo: yes to the floor.**

**Decision (2026-12-07):** LP costs count one to one; the bot never pays into lethal range of the opponent's field,
judged on the board after the play, unless it wins or prevents the loss. Solemn Judgment's price is half the LP (its
worth is rule 16's). Upkeep is paid while the card's value, for both sides, beats the cost (Messenger of Peace stops
being paid when it blocks the bot's bigger attackers). Attack costs are paid when the attack is worth more. Random costs
count at their expected value; the safety limit uses the worst case (Jirai Gumo doesn't attack if tails would leave the
bot in lethal range). A monster card is worth at least 1000; tokens only their stats. Tests: Premature Burial for a
Blue-Eyes at low LP when it walls the opponent; Dark Elf never attacks a Scapegoat sheep; Messenger of Peace let go when
the bot's monsters are the bigger ones.

## 14. Attack traps

Destroy or remove the attacker (Sakuretsu Armor, Dimensional Prison, Widespread Ruin, Draining Shield); destroy all
Attack Position monsters (Mirror Force, Dark Mirror Force); stop the attack (Negate Attack, Waboku, Threatening Roar,
Scrap-Iron Scarecrow); reflect (Magic Cylinder); Ring of Destruction as removal (rule 11).

Proposed (awaiting Theo): Q1 answer an attack that would cost the bot something when the trap's value beats its cost;
single-target traps wait out a harmless attack while a stronger Attack Position monster hasn't attacked (bait). Q2
Mirror Force-style: the first attack where the total pays. Q3 Negate Attack: the first attack when the attacks to come
together would cost the bot; Waboku: when the remaining attacks are lethal or cost a monster; Threatening Roar: the
same test at the start of their Battle Phase. Q4 Magic Cylinder: the biggest attacker, or at once if its damage is
lethal. Q5 with two attack traps, the one that gains most now; keep the other.

**Decision (2026-12-07, Theo): as proposed**, all five. Tests: Sakuretsu Armor waits out a 1000-ATK attack while a
2400 hasn't attacked; Mirror Force on the first attack; Negate Attack when the remaining attacks are lethal; Magic
Cylinder fired at once when its damage is lethal.

## 15. Summon responses

Trap Hole (Normal/Flip Summon, 1000+ ATK), Bottomless Trap Hole (any summon, 1500+, banished), Horn of Heaven (Tribute
one of your monsters), Black Horn of Heaven (Special Summons), Forced Back, Royal Oppression (continuous, 800 a use, both
players). Solemn Judgment is rule 16; Torrential Tribute rule 1; Compulsory Evacuation Device on a Demise rule 3.

**Decision (2026-12-07, Theo):**

- **Threat test** (stricter than "any positive", because summons come every turn): answer a summon only when the
  monster threatens the bot: it beats something of the bot's in battle, its ATK reaches the next-turn baseline (1900 in
  this pool), or it has a tagged threat (Demise).
- **Tribute Summons:** the Tributes are spent either way; only the monster counts.
- **Cheaper answer first:** Trap Hole before Bottomless Trap Hole when both work; Horn of Heaven (a Tribute of the
  bot's own) last.
- **Royal Oppression:** 800 LP a use (rule 13), valued for both sides; the same test per use.

Tests: Trap Hole kept on a 1100-ATK summon, used on a 1900; Bottomless kept for a Special Summon Trap Hole can't touch.

## 16. Expensive negation

Solemn Judgment (half the LP: a summon or a Spell/Trap), Seven Tools of the Bandit (1000 LP, a Trap), Magic Jammer
(discard, a Spell), Divine Wrath (discard, a monster effect), Dark Bribe (the opponent draws), Royal Decree and
Imperial Order (continuous; Imperial Order's 700 upkeep).

Proposed (awaiting Theo): Q1 negate when what the negated card would do to the bot (value model; summons by rule 15's
threat test) beats the cost. Q2 Solemn Judgment: one to one makes it a late-game card (half of 8000 is 4000); options
(a) one to one, (b) LP at half weight while clear of lethal, (c) a fixed rule: whenever the target passes the threat
test (or Q1's test before the LP) and paying leaves the bot out of lethal range, judged after the negation
(recommended: Theo calls it a tempo card). Q3 the cheapest negation that works (Seven Tools / Magic Jammer before
Solemn; Dark Bribe costs 1000). Q4 continuous negation valued for both sides.

**Decision (2026-12-07, Theo):** negate when what the negated card would do to the bot beats the cost (summons by
rule 15's threat test). **Solemn Judgment** is a tempo card: used whenever its target passes the threat test (or, for a
Spell/Trap, the value test before the LP cost) and paying half the LP leaves the bot out of lethal range of the
opponent's field, judged after the negation. The cheapest negation that works goes first (Seven Tools of the Bandit or
Magic Jammer before Solemn; Dark Bribe costs the card the opponent draws). Continuous negation (Royal Decree, Imperial
Order) is valued for both sides. Tests: Solemn on a Demise summon at 8000 LP; not on a 1200-ATK summon; not when paying
leaves the bot in lethal range; Seven Tools over Solemn against a Trap.

## 17. Battle-position tricks

Book of Moon (a monster to face-down Defense Position), Swords of Revealing Light (the opponent's monsters face-up, no
attacks for three of their turns), Dark-Piercing Light (their face-down monsters face-up), Stop Defense (Defense to
Attack Position), Enemy Controller (a position change, or Tribute one to take control of theirs).

Proposed (awaiting Theo): Q1 Book of Moon's uses valued against each other: stop an attack (the attacker can't attack
face-down), open a battle on the bot's turn (their big monster face-down, beaten by its DEF), stop a threat's effect
(a just-summoned Demise flipped face-down can't wipe: a cheap answer, rule 1), protect the bot's own monster from a
face-up-only effect. Q2 Swords of Revealing Light by the attacks it prevents over three turns: played when behind on
board. Q3 Stop Defense / Dark-Piercing Light when they change a battle result or the damage this turn. Q4 Enemy
Controller: the better mode (steal per rule 10, the Tribute as a cost). Q5 the bot remembers a monster it turned
face-down (as in rule 3).

**Decision (2026-12-07, Theo): as proposed**, all five. Tests: Book of Moon on a just-summoned Demise; Book of Moon on
an attacker that would destroy the bot's monster; Swords of Revealing Light played when the opponent's field beats the
bot's, held when the bot is ahead.

## 18. Flip-effect monsters

Man-Eater Bug, Hane-Hane, Penguin Soldier, Old Vindictive Magician (removal); Magician of Faith (a Spell back); Cyber
Jar, Morphing Jar (symmetric). Card Trooper and Cyber Valley wait for the summon rules.

Proposed (awaiting Theo): Q1 Set them, not summoned face-up, unless the bot needs an attacker now and has nothing
better. Q2 Flip Summon in Main Phase 1 when the effect is worth something now, else leave it to be flipped by an
attack. Q3 targets by the earlier rules (removal rule 3, Magician of Faith rule 8). Q4 symmetric flips valued for both
sides (rule 1), Flip Summoned only when favourable. Q5 spent flip monsters are good Tributes (rule 19).

**Decision (2026-12-07, Theo): as proposed**, all five. Tests: Man-Eater Bug Set, not summoned face-up; Flip Summoned
when the opponent has a monster worth destroying; Magician of Faith takes back the Spell that would do most.

## 19. What to Tribute

Tributes for Tribute Summons and for costs (Cannon Soldier, Horn of Heaven, Elemental Burst...).

**Decision (2026-12-07, Theo, with his corrections):**

- **Which monsters:** the least valuable first by the value model (tokens and spent flip monsters first; monsters with
  ongoing effects or threats kept).
- **When:** compare the two lines over the whole turn, summon and battle versus no summon, judged on the board after
  the turn's battles. Theo's case: two 1700s that can't get over the opponent's monster, Tributed for a 2000 that can,
  is worth it even though 2000 is less than 3400.
- **Main Phase 1 by default** (Theo: why not just attack with the bigger monster?). "Attack with the fodder first, then
  summon in Main Phase 2" only when that line is clearly better on damage and battles (two 1500s attacking directly
  for 3000 before becoming a 2500 that would hit alone); rare.
- **The opponent's monsters** (stolen, Soul Exchange, Enemy Controller) are free fodder.
- **Safety:** no Tribute Summon into lethal range, judged after the summon.

Tests: two 1700s Tributed for a 2000 that beats the opponent's 1800; a 2400 summoned in Main Phase 1 and attacking;
Scapegoat sheep never offered (they can't be Tributed) and tokens Tributed first where they can be.

**Great Maju Garzett (YGO-157, Theo 2026-12-10, from the Fiends deck plan):** his ATK is double his Tribute's
*original* ATK, so "least valuable first" is wrong for him (a 0-ATK token makes him 0). The bot weighs a summon line
per possible Tribute: any of its monsters with 1400 or more original ATK (Garzett 2800+), and picks that monster at the
Tribute prompt. Not a monster with a repeatable removal effect (Snipe Hunter) "in most cases": only when nothing else
has 1400 and Garzett then beats the opponent's strongest face-up monster. Before this, the card rules valued him at his
printed 0 ATK and never summoned him. A plan can still keep him for its own line (Demise: lethal only). Tests:
`SummonRulesTest.garzett*`.

**Maju Garzett** (Theo, same day): the same rule for two Tributes, his ATK their original ATK combined: every pair
weighed, at least 2800 combined (the same bar), Snipe Hunter the same last resort. Test:
`majuGarzettTributesTheTwoHighestOriginalAtks`. Other monsters whose stats come from their effects (62 in the pool
print 0 or ? ATK or DEF) are on the board to go through (`stats-from-effects`).

## 20. Turn order

**Decision (2026-12-07, Theo):**

1. **Main Phase 1:** draw and search (rules 8, 12); removal and steals (rules 1-4, 10), the bot's own summon held until
   after its wipe; revival and Special Summons (rule 9); Normal/Tribute Summon or Set, Flip Summons (rules 18, 19);
   equips and tricks that win battles this turn (rules 5-6, 17).
2. **Battle Phase:** attacks, battle tricks when they flip a result (rule 7). **Attack order:** with the opponent's
   Spells/Traps Set, lead with the least valuable attacker (bait); with none, clear the blockers first, then attack
   directly. The Battle Phase is skipped when no attack is worth making.
3. **Main Phase 2:** burn after attacks and the Wave-Motion Cannon check (rule 11); protective equips (rule 5); LP gain
   (rule 12); Set Traps and Quick-Plays (Normal Spells stay in hand); Set monsters for defence.
4. **The opponent's turn:** responses by rules 14-16; removal Traps on attacks or at their End Phase (rule 3); Dust
   Tornado and Call of the Haunted at their End Phase (rules 4, 9).

**Setting while holding a wipe** (Theo: it should factor in whether to Set cards when it has Heavy Storm): its own Set
cards count against a both-sides wipe it holds. If the wipe is worth playing this turn, it goes first, then the Set;
if not, the bot Sets only the cards it expects to use on the opponent's next turn and keeps the rest in hand. The same
for a monster wipe it may fire soon: it doesn't flood the field with monsters. Giant Trunade doesn't count (YGO-162):
it returns the bot's Set cards to its hand, so Setting under it costs nothing.
Only while the opponent has a Spell or Trap on the field (Theo, YGO-170): with none, Heavy Storm can't be played, and
holding every Set behind it kept two Skill Drains in hand for a whole duel. If they Set cards later, the removal rule
weighs the bot's own Set cards before it plays the Storm.

Tests: Dark Hole before the bot's summon; the weakest attacker first into Set cards; Heavy Storm played before Setting
when it's positive; with Heavy Storm held, only an attack trap Set against an attacker-heavy field.

## 21. Declarations

Reasoning makes the bot declare a Level: the opponent excavates until a monster they can summon, sends it all to the
Graveyard if the bot called its Level, and Special Summons it otherwise. Until YGO-121 the bot called a random Level
(1-12), which made Reasoning far better than it should be.

**Decision (2026-12-07, Theo):** the bot calls the Level most common among the opponent's Main Deck monsters it has
seen this duel (field, Graveyard, banished); with none seen, Level 4, the pool's most common. It never looks at their
deck. Other number declarations stay random. Card-name declarations (Prohibition, Mind Crush) already name the card
the opponent has shown most. Test: Level 4 with nothing seen; Level 3 after two Level 3s and one Level 4.

## 22. Dodges

Monsters whose quick effect takes themselves off the field: Winged Rhynos (back to the hand when a Trap is activated),
Strike Ninja (banished until the End Phase). The generic bot used every monster effect it was offered, so Rhynos
abandoned its attack whenever Theo activated any Trap.

**Decision (2026-12-07, Theo):** dodge only when threatened: the opponent's chain link would remove or take that
monster (it's among the cards the effect can hit), or it's an attack trap answering this monster's attack. Since
YGO-122 a targeting link counts only for the cards it actually targets (the core's target message), so Rhynos stays
when Michizure targets the bot's other monster. Test:
`wingedRhynosReturnsOnlyWhenTheTrapThreatensIt` (stays for Just Desserts, returns for Mirror Force).

## 23. Summon effects

Until YGO-122 the bot chose its Normal or Tribute Summon by ATK alone: Gilford the Lightning counted as a plain Level 8
for two Tributes (its 3-Tribute summon, which destroys all the opponent's monsters, was never weighed), and the
Monarchs' and Breaker's summon effects added nothing.

**Decision (2026-12-07, Theo):** a monster's summon line counts its on-summon effect, valued by the rule of its family
(Gilford and Caius/Zaborg: removal, rules 2-3; Mobius and Breaker: Spell/Trap removal, rule 4; Thestalos: discard and
burn). Where a monster can be summoned more than one way (Gilford with 2 or 3 Tributes), each way is its own line, and
the best line over all summonable monsters wins (rule 19's comparison).

## 24. Floaters

Monsters that bring something when destroyed: Sangan and Witch of the Black Forest (a search), Mystic Tomato, Giant
Rat and similar (a summon from the deck), Spirit Reaper, Card Trooper (a draw).

**Decision (2026-12-07, Theo):** they are usually Set, not put in Attack Position, but get priority for their effect:
when choosing a monster to Set, a floater's DEF counts plus what it brings (a searched or summoned monster's value, a
draw as one card), the way flip monsters get theirs (rule 18). A Sangan beats a bare 1400-DEF monster, not a 2000-DEF
wall. Attacking into bigger monsters with them on purpose: not wanted.

## 27. What the opponent's card does back

Theo's playtest notes (2026-12-26): the bot acts on an opponent's card without weighing what that card does in
response. Zach's Pyramid Turtle, attacked for a small gain, Special Summoned Ryu Kokki (2400) from the deck, which hit
back the next turn; Owen's Superancient Deepsea King Coelacanth negated and destroyed each card that targeted it.

**Built (YGO-261), Theo to confirm:**

- **Floaters of theirs.** When the bot would destroy an opponent's monster in battle, what that monster brings counts
  against the gain: a monster that Special Summons a replacement from the deck or hand when destroyed. The bot can't
  know which card comes, so it guesses from the text: the strongest card that fits among the opponent's cards it has
  seen, but at least a strong one (2000 ATK, less for a low Level limit), and never above the text's ATK limit (Mystic
  Tomato: 1500). It attacks only when the target, plus any battle damage, is worth more than that. The replacement
  doesn't count when another of the bot's Attack Position monsters beats it (Tomato in Defense: one attacker destroys
  it, the other takes what comes), nor when their deck is empty. Searches and draws (Sangan) are not counted: no board
  presence comes of them at once.
- **Their decklist (Theo, 2026-12-26).** The bot knows the opponent's decklist as they entered the duel (never its
  order, never which cards are in hand), so the guess above is exact when it can be: the strongest monster their deck
  still holds that fits the text (their decklist less every card of theirs it can see). Duel 27: Pyramid Turtle with
  Ryu Kokki in the deck is a 2400 replacement, so Mother Grizzly's 900-damage attack is no longer made. Nothing that
  fits left in the deck: the floater brings nothing. The 2000 guess stays for a bot not told the decklist.
- **Ordeal of a Traveler.** Calling the type of a random card from the opponent's hand, the bot weighs the hand cards
  it knows (a card the Ordeal already showed it counts), and the rest by the share of each type in what their decklist
  still holds. Theo's duel 24: it called Monster four times into a Trap it had been shown.
- **Monsters that burn back.** A monster whose effect deals the attacker's ATK back when it battles or leaves the
  field (Reflect Bounder in face-up Attack Position, Zoma the Spirit), or a fixed amount (Giant Germ), counts that
  damage against the attack. FLYINGMANTA's duels: Mobius and Giga Gagagigo attacked Reflect Bounder for 2400 and 2650
  back, with a free attack on a Crystal Beast beside it, in two duels the bot lost by less.
- **Deck plans that choose their own attacks** (Demise) don't attack a monster when the card rules would attack
  nothing.
- **Battle-proof monsters.** A Spirit Reaper in Defense Position gains nothing when attacked, so it is no longer a
  fallback target.
- **Cards that refuse targeting.** A face-up monster that negates and destroys what targets it (Coelacanth, the
  Archfiends with a die of half or better) and can pay for it now (another monster to Tribute, a card to discard) is
  left out of what a targeted effect would hit, so the bot doesn't use a targeted card on it alone, and picks another
  target when it has one. A card destroyed when targeted (Spirit Reaper) is still a fine target.

Judgement calls made without Theo (YGO-261 report): the 2000 guess (now only without the decklist), the
second-attacker exception, and not counting searches.

## 25. Card Trooper and Cyber Valley

**Card Trooper (Theo, 2026-12-07):** mill 3 in Main Phase 1 every turn it's face-up, attacking or not (the Graveyard
feeds revival). Fewer only when the deck runs low: below about 10 cards, just enough to win a battle, else none (rule
8's deck-out rule still holds). Summoned face-up when a 1900 attacker is the best line, Set otherwise; switched to
Defense Position on later turns when 1900 can't win a battle. (Until YGO-122 it milled a random 1-3: the mill count
went through the random number declaration.)

**Cyber Valley (Theo, 2026-12-07): a wall only.** Summoned face-up in Attack Position when the opponent's attackers
outclass the bot's board; when attacked, it always banishes itself to draw 1 and end the Battle Phase. Its other two
effects (banish it and a face-up monster to draw 2; banish it and a card from hand to put a Graveyard card on top of the
deck) are never used.

## 26. Effects instead of attacking

Monsters whose effect stops them attacking that turn: Black Luster Soldier - Envoy of the Beginning's banish, Chaos
Sorcerer, and similar.

**Decision (2026-12-07, Theo):** use the effect in Main Phase 1 when its value (by the removal rules) beats what that
monster's attack would gain this turn, counting attacks the removal opens up for the bot's other monsters. The attack
carries the risk of the opponent's face-down Spells/Traps: a **flat penalty**, each Set card taking 25% off the
attack's value (tunable), so with Set cards out the safe effect can win over the attack.

## Next

All rules decided (2026-12-07). **YGO-119** built the card-tags file, the value model, and rules 1-8 and 20;
**YGO-120** rules 9-19 and the bot's memory; **YGO-121** rules 21-22; **YGO-122** rules 23-26 (build notes below).
Later: the pieces listed under "Not yet" in YGO-120's and YGO-122's notes.

Deck-specific play sits above these rules as game plans (YGO-152, `docs/deck-plans/`); where a plan's rules and these
disagree, the plan wins for its deck. The Demise plan suggested a few general rules to consider here; they're listed
at the end of `docs/deck-plans/demise.md` and on the board (`general-rule-candidates`).

## Build notes (YGO-119)

- **Card tags:** `backend/duel-service/tools/card_tags.py` reads every pool card's script and writes
  `src/main/resources/bot/card-tags.jsonl`: per card, its effects (actions, side, zone, scope: all / target N / pick by
  a rule like Fissure's lowest ATK / the event's cards; filters; timing; costs; amounts; once per turn). Effects it
  can't fully follow are flagged, and `pools/tags-review.md` lists them, split into the rules built now (1-8, 20) and
  later ones. Corrections go in `pools/tag-overrides.jsonl` and survive regeneration. First run (2026-12-07): 2,715
  cards, 2,800 effects; 160 flagged for now, 148 for later.
- **Where the rules live:** in `GenericBot`, not a layer: they're general (card families through the tags), and
  they must be able to veto its old "activate everything". The tags, the value model and the bot's memory are their
  own classes beside it.
- **Tests:** each rule's scenarios as unit tests (`CardRulesTest`: a board and a prompt built in the test, a fake card
  list, the real tags): 20 scenarios, Theo's examples among them (Torrential Tribute on Demise, Raigeki over attacking
  a Newdoria, Fissure judged on the lowest-ATK monster, Scapegoat sheep worth nothing, Heavy Storm held while Setting).
- **Result** (2026-12-07): the new bot (`generic`) against the old one (`generic-plain`, no tags), 2,000 duels per
  matchup on three Gauntlet decks, both seatings: it wins more in all seven matchups, by 1.3 to 5.1 points (about +3 on
  average), against old-vs-old baselines on the same decks. Modest, as expected from rules 1-8 alone.
- **Left for YGO-120:** the bot's memory, Theo's review of the doubtful tags, rules 9-19 (all but the tag review done
  there, below).

## Build notes (YGO-120)

- **Tags:** the script reader now follows revivals that summon in steps (Call of the Haunted), Negate Attack and Magic
  Cylinder (`negate-attack`), attack costs (Dark Elf: `attack-cost`, `lp:1000`), upkeep paid in the Standby Phase
  (Messenger of Peace, Imperial Order: `upkeep`), Snatch Steal's control while equipped, and amounts that depend on the
  duel when it can tell what they're made of (`each` 500 `per` opp-monster for Just Desserts, `turn` for Wave-Motion
  Cannon, `attacker-atk` for Magic Cylinder). First hand correction in `pools/tag-overrides.jsonl`: Acid Trap Hole
  destroys only monsters with 2000 or less DEF. `pools/tags-review.md` is now one list (310 cards), since every rule is
  built; Theo's review of it is still to come.
- **Memory** (`bot/Memory.java`): the cards the bot has seen face-up, by zone, until they leave (a monster turned
  face-down is still known: its DEF is its value and what an attack must beat, and Acid Trap Hole skips one known to
  have over 2000 DEF); how long its own Spells have been out (Wave-Motion Cannon's charge); which of the opponent's
  monsters have attacked this turn; whether they've used Spell/Trap removal; the monsters it took from the opponent
  (free Tributes).
- **Rules 9-19** in `CardRules`, as new families (revival, steal, burn, LP gain, attack traps, negation, position
  tricks), each judged as decided above; `GenericBot` asks them in rule 20's order and on the opponent's turn. Shared
  pieces: what the bot's attacks would gain this turn and what the opponent's would cost it (`Values.battleGain`,
  `attacksCost`), rule 13's "never pay into lethal range" (`lpSafe`), the Tribute Summon a Special Summon enables
  (`tributeLine`). A card with several activations is read for the one that fits (Solemn Judgment on a chain link, not
  its summon effect). The cheaper answer goes first through a rank beside the gain (Seven Tools before Solemn, Trap
  Hole before Bottomless Trap Hole, Horn of Heaven last).
- **Families kept narrow:** rule 18's flip monsters are those whose flip the rules value (removal, a draw or search):
  Slate Warrior, whose flip only raises its stats, is still summoned to attack. Position cards other than targeted
  ones and Swords-style locks (Magical Hats, Windstorm of Etaqua, Swords of Concealing Light) stay with the generic
  play. Both came out of the first simulation, where they cost the bot 3-9 points with decks 10 and 20.
- **Tests:** `LaterCardRulesTest`, 32 scenarios: the ones agreed for each rule above, plus Call of the Haunted on an
  attack, Ookazi held until after the attacks unless lethal, Slate Warrior summoned, and two for the memory (no attack
  into a face-down monster it saw had 2500 DEF; Acid Trap Hole on the face-down monster it knows it destroys).
- **Result** (2026-12-07): against `generic-plain`, 2,000 duels on each of the nine pairings of the three Gauntlet
  decks (the new bot as deck A): 55.9% on average, against 52.4% for the YGO-119 bot on the same seeds. Up in eight
  pairings (about 10 points with deck 19, which has Snatch Steal, Rush Recklessly and Chain Destruction); deck 20 vs
  deck 10 49.2% to 47.5%, within the noise. No refused answers or script errors.
- **Not yet:** the rare "attack with the Tribute fodder, then Tribute Summon in Main Phase 2" line (rule 19); Enemy
  Controller's Tribute mode and Dark-Piercing Light (rule 17); Dark Bribe, and Royal Decree valued for both sides (rule
  16: they're still played as the generic bot did); Jirai Gumo's coin as a random cost (rule 13); continuous LP gain
  (Solemn Wishes) is played by the generic rules.

## Build notes (YGO-122)

- **Tags:** `card_tags.py` now reads a monster's own Tribute Summons (`tributeSummons`: Gilford the Lightning's and
  Moisture Creature's 3, with `effect` since their summon effect needs that way; the Wicked Gods' 3 as `only`; Darklord
  Zerato's 1, which the bot leaves to the core since its conditions aren't followed), effects that stop the monster
  attacking (`noAttackAfter`: the script checks `GetAttackAnnouncedCount()==0` and registers `EFFECT_CANNOT_ATTACK`;
  Envoy, Chaos Sorcerer, Six Samurai - Kamon, Volcanic Slicer and others), mandatory triggers (`forced`), and keeps
  `statVaries` (Card Trooper's `ct*500`).
- **Gilford's way:** after a Normal Summon the core asks which way when a monster has more than one (the Level's first,
  the script's own under the card's description); the bot answers with the way its summon line chose.
- **Summon lines** (`CardRules.summonLine`, `summonEffect`, `summonWays`): every way of every summonable monster is
  compared; the effect's removed cards are worth what removing them is, and the battles are judged on the field left.
  The bot first takes the best summon that holds the field (beats their strongest, or its effect takes their
  monsters); found in simulation: Senju's search made it the best line, its 1400 ATK then failed the "beats their
  strongest" check and the bot Set a monster instead of summoning the beater it used to (deck 19, -2.5 points). A
  mandatory removal with nothing of the opponent's to hit costs the bot its least valuable card it would have to take
  (Zaborg destroys itself on an empty field); a removal that also draws counts a card less per card it takes (Kuraz:
  each card's controller draws 1). The monster it takes doesn't attack either (YGO-237, from Lance's playtest: a bot
  Tribute Summoned Zaborg into an empty field and he destroyed himself): the summon was scored with Zaborg's 2400 as
  direct damage though his own effect destroys him first, which beat keeping the Tribute whenever no better summon
  was in hand, and read as lethal once their LP were within 2400. `SummonEffect.ownHit` / `hitsItself` name the
  monster lost, and `summonLine` leaves it out of the attackers and the field left. Theo, 2026-12-23: a forced
  effect that would take a monster of the bot's own (itself or another) rules the summon out, unless the attacks
  left win the duel (Zaborg destroys the bot's 1500 and attacks for their last 2000 LP); held, he keeps his effect
  for a monster of theirs. A forced effect that takes a Spell or Trap of the bot's (Raiza) is still weighed.
- **Floaters:** `floaterValue` adds what a monster brings when destroyed to its DEF when choosing what to Set. Spirit
  Reaper isn't one (it isn't destroyed by battle, it brings nothing), so it's Set by its DEF as before.
- **Card Trooper:** `millBoost` and `millCount`; its number prompt (options 3, 2, 1) used to go to the Level declaration
  of rule 21, so the count depended on the opponent's Levels. The summon choice counts it as 1900 when it will mill 3.
- **Cyber Valley:** summoned face-up when `outclassed`; never Set (its effect needs it face-up); its two banish effects
  vetoed. It may still switch to face-up Defense Position on a later turn like any monster weaker than the opponent's
  best: its effect works in either position, and Defense keeps the LP if the effect is ever negated.
- **Effects instead of attacking:** in Main Phase 1, `insteadOfAttacking` compares the removal plus the other monsters'
  attacks on the field left with the attacks as they are, both scaled by 1 - 0.25 per Set Spell/Trap of the opponent's.
  In Main Phase 2 (the monster didn't attack) the effect is free removal as before.
- **Dodges:** `Message.BecomeTarget` (core message 83, places only) is parsed; `CardRules.lastLinkTargets` reads the
  targets that follow the last link's activation in the messages the bot saw.
- **Tests:** `SummonRulesTest` (11 scenarios: Gilford's 3 Tributes into a full field and 2 into an empty one, Zaborg
  over a stronger vanilla and held when it would destroy itself, Sangan Set over a 1400-DEF monster but not a 2000-DEF
  one, Card Trooper summoned as a 1900 and milling 3 or only what wins a battle, Cyber Valley as a wall only when
  outclassed and its other effects unused, Envoy's banish with Set cards out but an attack into an open field, Rhynos
  reading the targets); `SummonRulesEngineTest` in the real engine (Gilford's 3-Tribute summon wiping their field; a
  target message following its activation).
- **Result** (2026-12-07): against `generic-plain`, 2,000 duels per pairing, the new bot vs main's (YGO-121) on the
  same seeds: the three Gauntlet decks' nine pairings unchanged within the noise (-1.4 to +1.8 points; they hold only
  Envoy and Winged Rhynos of these cards), and a test deck (deck 20 with Card Trooper x2, Cyber Valley, Gilford,
  Zaborg, Sangan, Mystic Tomato x2) up in all three pairings, by 3.5, 3.8 and 5.5 points. No refused answers or
  script errors.
- **Not yet:** monsters with summon effects other than removal, a discard or a draw (Breaker's counter is valued only
  when it uses it); attacking with floaters on purpose (Theo: not wanted); continuous effects that stop a monster
  attacking for good.


## Build notes (YGO-141)

Theo's notes from practice Gauntlet duels (2026-12-09):

- **Second copies of a Continuous card.** The bot chained two Skill Drains, paying 2000 LP for one effect. Now a
  Continuous Spell or Trap stays Set while the same card is face-up on the bot's field or is one of its links on the
  chain, until that copy leaves the field (`CardRules.redundantCopy`). It doesn't apply when the face-up copy has
  targets (a second Spellbinding Circle goes on another monster), or to effects that stack (burn, LP gain, draws, stat
  changes: Solemn Wishes, The A. Forces).
- **After the Struggle.** It was played at random, even on the first turn. Theo: its purpose is to destroy a stronger
  opposing monster by attacking it with a weaker one. Every monster that battles is destroyed at the end of the Battle
  Phase. The rule (`CardRules.afterTheStruggle`) runs only in the bot's Main Phase 1, after turn 1, and compares two
  futures, each through the opponent's next attacks:
  - **With the card:** one Attack Position monster attacks an opposing monster it can't destroy in battle, and both
    are destroyed. It gains the target's worth and loses the attacker, the card and the battle damage.
  - **Without it:** the bot's usual attacks.

  A weak monster that the opponent's would run over next turn anyway costs little, so a 1200 into a 2400 is worth it.
  It's played after the summons and before any position change. The planned monster then attacks alone, into the
  planned target, and the bot's other monsters stay home. If the target has left the field, nothing attacks unless
  attacking directly is lethal.
- **Injection Fairy Lily** (Theo: she went to Defense Position instead of destroying his Green Baboon, and paid in
  Defense Position, where it does nothing). Her damage-calculation boost (2000 LP for +3000 ATK) counts in the bot's
  plans for attacks, summons and positions, as long as the bot can pay. The rule (`CardRules.battleBoost`) applies to
  any monster tagged with its own damage-calculation boost paid in LP; in this pool that's only Lily.
  - **When it pays (Theo):** only in Attack Position, attacking or attacked, when the boost destroys a monster it
    otherwise wouldn't and that monster is worth at least the LP paid. It also pays when the boost makes a direct
    attack lethal.
  - **Dire (Theo):** she counts as 400 and may go to Defense Position only when paying would leave the bot in lethal
    range of the opponent's field next turn (rule 13's limit, as for Solemn Judgment).
- **Equip Traps** (Theo: the bot put Metalmorph on his monster). Traps that equip themselves as a plain stat boost
  (Metalmorph, Brutal Potion, Blast with Chain, D - Chain) were judged by no rule. Now the equip rules (5 and 6) judge
  them as Equip Spells: in the bot's own turn, on its own monster, when the boost wins a battle or protects the
  monster.
- **Tests:** `PracticeDuelNotesTest` covers these cases:
  - the Skill Drain held while one is face-up or on the chain;
  - Spellbinding Circle not held;
  - After the Struggle played with a 1200 against a 2400, not on turn 1, not when battle wins anyway, and not against
    an empty field;
  - only the weaker of two monsters attacks;
  - Lily attacks a Green Baboon and pays, doesn't pay for a 1200, pays when attacked in Attack Position but never in
    Defense Position, and goes to Defense Position only when paying is unsafe;
  - Metalmorph goes on the bot's own monster, and stays Set when only the opponent's monster could take it.

## Coverage review: tiers 4-6 (YGO-143)

`./gradlew :duel-service:botRuleCoverage` writes `backend/duel-service/pools/rule-coverage.md`. It lists every pool
card whose effects the bot leaves to its generic fallback, which uses an effect whenever the engine offers it. For
the March 2008 pool, 623 of the 1,335 cards with an activated effect fall to the fallback somewhere, 43 of them at
tiers 4-6. Theo's decisions on those 43 (2026-12-09), all as recommended:

1. **Fine whenever offered:** Mirage of Nightmare, Card of Safe Return, Future Fusion, Wave-Motion Cannon (placing it;
   firing it is the burn rule), Time Seal and Exchange of the Spirit (both retagged first).
2. **Locks, played only when they cost the opponent more than the bot:** Skill Drain, Royal Decree, Gravity Bind,
   Level Limit - Area B, Messenger of Peace, Wall of Revealing Light, Nightmare's Steelcage, Cold Wave. This is the
   same test Messenger of Peace's upkeep uses (rule 13):
   - Skill Drain: the opponent's face-up effect monsters against the bot's. **Refined (YGO-156, Theo 2026-12-10):**
     a monster whose effects only cost its controller (a "drawback monster": Goblin Attack Force's switch to Defense,
     Chainsaw Insect's draw for the opponent, a halved Fusilier Dragon...) counts for its side instead: negating the
     bot's own drawback monsters is a gain. The list is `CoverageRules.DRAWBACK_MONSTERS`, picked by hand from the pool
     (mixed cards like Spear Dragon stay ordinary).
   - Gravity Bind and Level Limit: the attacks they stop on each side.
   - Royal Decree: the opponent's Set cards against Traps the bot relies on.
3. **Responses at the right moment:**
   - Spellbinding Circle and Shadow Spell: on an attack declaration, at the attacker.
   - Zoma the Spirit and Metal Reflect Slime: as blockers on an attack.
   - Scapegoat: on an attack it stops, or at the opponent's End Phase.
   - Ojama Trio: at the opponent's End Phase.
   - Fires of Doomsday (YGO-157, Theo 2026-12-10): never on the bot's own turn (it would stop the turn's Normal
     Summon). On the opponent's turn: to block an attack that costs the bot 1500 or more (an attack Trap the rules pick
     goes first), or at their End Phase when the Tokens are wanted (an empty field, or a DARK Level 5+ in hand, not
     Garzett, that the field can't Tribute for yet). Never while Vanity's Fiend is face-up.
   - Shrink and Adhesion Trap Hole: retagged, so the battle-trick and on-summon rules cover them.
4. **Special-summon spells, judged by the summon rule (rule 19):** the best monster the card brings, used only when it
   wins a battle or holds the field. LP are paid only while the bot stays out of lethal range (rule 13's limit, as for
   Lily). Cards: Cyber-Stein, Magical Scientist, Instant Fusion, Metamorphosis, Dimension Fusion, Monster Gate, Last
   Will, Advanced Ritual Art, Overload Fusion, Mausoleum of the Emperor, Ultimate Offering.
5. **Deck and hand cards, played whenever offered, but choosing like a search:** Painful Choice, Foolish Burial, Gold
   Sarcophagus, Different Dimension Capsule, Dark Grepher. Hand Destruction only when the bot's hand is the worse.
6. **Monsters that turn themselves face-down** (Golem Sentry, Guardian Sphinx, Stealth Bird): in Main Phase 2, after
   attacking, so the flip is ready next turn.

Untagged cards (161 in the pool, 6 of them at tiers 4-6) get tagged before any rule can judge them.

## Build notes (YGO-145)

The coverage review's six groups are built in `CoverageRules`: a table of passcodes (Theo decided them card by card),
asked by `GenericBot` for every activation of a covered card that no family rule judges. Group 1 keeps the generic
play on purpose; the coverage report names each card's rule, and tiers 4-6 have no fallback cards left. Technical calls
made while building, to revisit if play looks wrong:

- **Burden of the Mighty** was the 43rd card, missing from the six groups: put in group 1 (one-sided, no cost).
- **Tags** (`pools/tag-overrides.jsonl`): the 10 untagged cards tagged; the locks carry the monsters they stop as a
  filter (Gravity Bind and Level Limit: Level 4 or higher; Messenger of Peace: 1500 ATK or more), Skill Drain its 1000
  LP. Shrink halves (`statVaries: half`), so the battle-trick rule takes it. Messenger's upkeep (rule 13) now counts only
  the monsters it stops, the same test as the locks.
- **Locks:** attack locks by the attacks they stop each side (rule 13's test, the card itself not weighed). Skill Drain
  and Royal Decree by counts: face-up Effect Monsters; their Set cards and face-up Traps against the bot's Traps. Cold
  Wave: their Set cards against the bot's Set cards plus its Spells and Traps in hand. Wall of Revealing Light pays the
  least that stops the most of their attackers, out of lethal range of those still free.
- **Blockers and Scapegoat** only on a direct attack: an attack on a monster would just be redirected. Spellbinding
  Circle and Shadow Spell on any attack that costs the bot, waiting for a bigger attacker like the other single-target
  attack traps (rule 14).
- **Adhesion Trap Hole:** on a summon that passes rule 15's threat test and no longer does at half ATK.
- **Summon spells:** LP are a gate (out of lethal range), never weighed against the monster. "Holds the field" counts
  in either Main Phase, since the bot ends its turn from Main Phase 1 when it has nothing to attack with. Magical
  Scientist's monster goes back at the End Phase, so only its battles count; Instant Fusion's can't attack, so only
  holding counts. Monster Gate and Last Will bring an unseen deck monster, taken as 1500 ATK. Chimeratech Overdragon
  (Overload Fusion) is 800 per Machine, less the bot's other cards it sends to the Graveyard. Mausoleum of the Emperor
  is the turn's Normal Summon; Ultimate Offering is used only after it.
- **Hand Destruction:** the opponent's hand is hidden, so it's taken as average: used when the bot's two least valuable
  cards (a monster its better stat, anything else 1000) are worth less than two cards.
- **Deck and hand cards** never empty the deck for next turn's draw (rule 8's hard rule; Painful Choice takes 5).
- **Group 6 is read from the tags:** any monster that turns itself face-down and has a flip effect, so Des Lacooda,
  Medusa Worm, Guardian Statue, the Swarms, Fushioh Richie and Royal Keeper get the same Main Phase 2 timing. Those with
  a Flip Summon trigger are flip monsters (rule 18): Set rather than summoned, flipped when the effect is worth it.
  Monsters that turn face-down without a flip effect (Mid Shield Gardna) stay on the fallback.

Smoke test: 60 bot-vs-bot duels between two decks built from these cards finished with no refused answers; the deck
of locks and summon spells won 42% against 22% with the previous bot.

## Build notes (YGO-147)

- **Equip Traps as battle tricks:** Metalmorph, Brutal Potion, Blast with Chain and D - Chain were only played in the
  bot's own Main Phase (YGO-141's equip rules). Now, during a battle on either player's turn, they're judged as rule 7
  judges a trick (`CardRules.equipTrick`): used when the boost on the bot's monster in the battle flips the result,
  worth what the flip saves or wins less the card. Metalmorph's +300 DEF counts for a defending monster. Not weighed:
  the equip staying on afterwards, and Metalmorph's extra ATK when its monster attacks (half the target's ATK).
- Still in the Main Phase as before: an equip Trap that wins a battle this turn goes on in Main Phase 1.

## Build notes (YGO-162)

Theo's practice duels of 2026-12-11. Each case is a test in the real engine (`BotMisplaysEngineTest`).

- **Answers to summons and attacks lost their event.** The bot judges a response by what just happened (the board's
  `recent`: messages since its last answer). After a Normal or Tribute Summon the core first opens the window for
  negating the summon, and only then Trap Hole's; an attack passes several damage-step windows before Rope of Life's.
  Passing on an empty window cleared the summon or attack, so Trap Hole and Bottomless Trap Hole were offered with
  "nothing summoned" and held (Vanity's Fiend, Mobius; Special Summons have no such window, which is why The Masked
  Beast was answered). Now every bot is wrapped in `CarriedEvents`: the turn's summons and attacks from its empty
  windows are shown again with its next real choice. The bot below still sees every message once.
- **The Battle Phase's steps aren't announced:** the core sends only the Battle Phase's start, so the board says
  BATTLE_START through every attack. The Skill Drain plan's Zero Gravity waited for BATTLE_STEP and never fired.
- **Attack targets** are ranked by worth (stat in its position, plus the threat of its effect) and the battle damage
  the attack deals, no longer by the bigger of ATK and DEF: Giant Orc took Renge's 2100 DEF over an Attack Position
  Snipe Hunter. Which attacker goes first still goes by the target's worth alone (rule 20's weakest-first into Set
  cards).
- **Recruiters** (a monster that, destroyed in battle, Special Summons one with limited ATK from the Deck: Mystic
  Tomato, Shining Angel, Giant Rat) pick by ATK, plus half of what the monster brings when it's destroyed in turn. It
  comes out in Attack Position, often with attacks still to come; Mystic Tomato had brought Renge (100 ATK).
- **Giant Trunade** is no longer a reason to hold Set cards (rule 20): it returns them to the hand.
- **Ultimate Offering and the Garzetts:** Great Maju Garzett's ATK (double his Tribute's printed ATK) now counts the
  bot's own Set monsters as Tributes, Ultimate Offering values him by his Tribute lines and Tributes what the line
  planned, a summon position for him goes by that ATK, and the effect's pick survives the chain prompt before it
  resolves (it had fallen back to "the hand's least valuable card", Garzett at 0, which was then Set at 0 DEF). The
  bot also notices a Normal Summon a game plan made without asking it.
- **Rope of Life** (`CardRules.ropeOfLife`): the bot's monster destroyed in battle comes back with 800 more ATK for the
  whole hand. Used when the opponent's attacks still to come are lethal and one more blocker stops that; otherwise
  only when the monster (its ATK + 800, at least a card) is worth more than the hand (a card each).
- **A rule's single pick** now answers only a prompt that asks for one card: Dark Factory's two-card pick got one and
  was refused.

Win rates with each deck's plan, 600 duels per opponent, same seeds (both sides' bots get the fixes):

| Plan deck | Opponent | Before | After |
|---|---|---|---|
| Masked Beast | gauntlet-player-10 | 65.0% | 80.5% |
| Masked Beast | gauntlet-player-19 | 64.3% | 81.2% |
| Masked Beast | gauntlet-player-20 | 63.8% | 81.8% |
| Skill Drain | gauntlet-player-10 | 92.5% | 95.2% |
| Skill Drain | gauntlet-player-19 | 90.8% | 96.0% |
| Skill Drain | gauntlet-player-20 | 96.8% | 98.7% |
| Fiends | gauntlet-player-10 | 88.7% | 89.0% |
| Fiends | gauntlet-player-19 | 83.3% | 85.7% |
| Fiends | gauntlet-player-20 | 91.5% | 92.8% |

## Stats from effects (YGO-164)

Theo, 2026-12-10 (after the Garzetts, YGO-157): the bot judged a monster off the field by its printed ATK/DEF, so one
whose stats come from its effect looked worthless (0, or ? which the card data stores as -2). It never summoned Chaos
Necromancer, and a revival or search never picked Doomsday Horror. On the field the engine reports the real stats, so
only cards not there yet were wrong.

Of the 115 effect monsters in the March 2008 pool that print 0 or ?, most are simply weak or walls (Cyber Valley,
Mad Reloader, Yubel). The 31 below take their stats from an effect. `EffectStats` works out what each would have if it
reached its owner's field now, from the board as it is. The summon choice, its battle position, the value of a card in
hand, Deck, Graveyard or Extra Deck (searches, revivals, costs, Fusion choices), the Tribute Summon a Special Summon
enables, Rope of Life and Hand Destruction all use it. Every other card keeps the stats the engine reports.

| Monster | Worked out as |
|---|---|
| Chaos Necromancer | monsters in its owner's Graveyard x 300 |
| Doomsday Horror | banished DARK monsters, both sides, x 300 (ATK and DEF) |
| Gren Maju Da Eiza | its owner's banished cards x 400 |
| Helios - The Primordial Sun / Helios Duo Megistus | banished monsters, both sides, x 100 / x 200 |
| King of the Skull Servants | Skull Servants and Kings in its owner's Graveyard x 1000 |
| Lost Guardian (DEF) | its owner's banished Rock monsters x 700 |
| Tyranno Infinity | its owner's banished Dinosaurs x 1000 |
| The Calculator | Levels of its owner's face-up monsters, its own included, x 300 |
| The Wicked Avatar | highest face-up ATK on the field + 100 |
| The Wicked Eraser | the other player's cards on the field x 1000 |
| Goblin King | face-up Fiends on the field x 1000 |
| Parasitic Ticky | Tokens on the field x 500 |
| Uria, Lord of Searing Flames | Continuous Traps in its owner's Graveyard x 1000 |
| Vennominaga / Vennominon | Reptiles in its owner's Graveyard x 500 |
| Batteryman AA / Batteryman C | 1000 / 500 x (copies face-up + itself), assuming Attack Position |
| Destiny HERO - Dreadmaster | original ATK of its owner's face-up Destiny HEROes |
| Megarock Dragon | Rock monsters in its owner's Graveyard x 700 (it banishes them all) |
| Great Maju Garzett / Maju Garzett | unchanged: each set of Tributes is its own line (YGO-157) |
| Hunter Owl | face-up WIND monsters its owner controls, itself included, x 500 (YGO-196) |

**Estimates where a choice is still to come** (confirmed by Theo, 2026-12-11):

| Monster | Estimate |
|---|---|
| Copycat | the original stats of the opponent's strongest face-up monster |
| Relinquished / Thousand-Eyes Restrict | the opponent's strongest face-up monster's stats (what it would absorb) |
| Phantom of Chaos | the highest original ATK of an Effect Monster in its owner's Graveyard |
| The Agent of Force - Mars | its owner's LP lead while The Sanctuary in the Sky is face-up, else 0 |
| Gradius' Option | Gradius's stats, if its owner controls one |
| Chimeratech Overdragon | 800 x the Machines in hand and face-up on the field (at least 2) |
| Evil HERO Dark Gaia | the best Fiend plus the best Rock in hand or on the field |
| UFOroid Fighter | UFOroid's 1200 plus the best Warrior in hand or on the field |

Topaz Tiger (YGO-196, Theo 2026-12-15: "effectively a 2000 ATK monster during your turn"): its +400 when it attacks
counts in the bot's battle math on its own turn (Main Phase 1 and the Battle Phase), not when it's attacked.

Cloning's Clone Token (YGO-218, Theo 2026-12-17): its card data prints 0 ATK, and Cloning gives it the copied stats as
it resolves, so the bot chose its position as if it were 0 ATK and put a 2400 copy in Defense. Choosing the position, it
now counts the original ATK of the monster the opponent last Normal or Flip Summoned, so a copy that matches their
strongest attacker goes in Attack Position and trades.

Left alone: monsters with real printed ATK that gain more (Rainbow Dragon, Gaia Soul), and Cocoon of Evolution (its
stats only matter equipped to Petit Moth). None of the 8 saved bot decks (`src/spike/decks`) play these cards, so
there's no win-rate comparison; it shows in drafted decks and in library decks that use them.

## From the branch-point test (YGO-166)

Two general rules, approved by Theo 2026-12-12 from the branch-point test's evidence (`docs/branch-bench/`, the
Demise and Skill Drain mirrors, 1000 duels each):

- **A monster that destroys its betters this turn holds the field.** The summon check ("does it beat their strongest
  face-up ATK?"), switching to Attack Position and the position for a summon now also pass when every opposing monster
  that out-ATKs it is face-up in Defense Position with less DEF than its ATK, in Main Phase 1 after the first turn:
  it destroys them in battle. Goblin Attack Force stuck at 2300/0 after attacking made the bot Set a 2200 beater, or
  leave one face-down, though it would have destroyed it (search right 58 times, the old rule 4, for Goblin Elite
  Attack Force and Zombyra alone). `GenericBot.destroysInBattle`.
- **Searchers are Normal Summoned, not Set.** A monster whose Normal Summon searches the Deck (Sonic Bird, Manju,
  Senju) is summoned when nothing holds the field, before a Set, unless the summon leaves the bot in lethal range. Set,
  it searches nothing (search right 65, the old way 17, in Demise). `CardRules.searchesOnSummon`, `GenericBot.searcher`.

## From the branch-point test, Gauntlet and random decks (YGO-167)

The branch-point test (YGO-166) on the three Gauntlet decks as mirrors and on random pool decks. Two fixes that make
decided rules work as decided, so no new gameplay:

- **Burn whose amount depends on the board** (rule 11). The card tags read these amounts as "?" (Solar Ray: 600 per
  face-up LIGHT monster; Misfortune: half a monster's original ATK), so the burn rule saw no damage and never fired them,
  even for lethal: the test found Solar Ray and Misfortune held with the opponent at 500 and 1100 LP. `BoardBurn` counts
  the amount off the board for the cards the bot activates: Solar Ray, Misfortune, Cemetary Bomb, Magical Blast, Secret
  Barrel, Restructer Revolution, D.D. Dynamite, Magical Explosion, Inferno Fire Blast, Ceasefire. They fire **only when
  lethal**; Misfortune and Inferno Fire Blast pick the monster the damage was counted from. Triggers, random amounts
  (Fire Darts) and amounts that hang on a Tribute or a cost still read as no damage.
  Why only lethal: fired like flat burn, Magical Blast cost gauntlet-player-20 its duels (search right 19, the generic
  bot 1). With Curse of Darkness on the field every Spell costs its player 1000, so 200-400 damage cost 1000, and the
  bot fetched Blast back instead of drawing to fire it again.
- **A wipe "opens lethal" only with the attackers it leaves** (rule 1). Demise's wipe counted the bot's own monsters it
  was about to destroy toward lethal (a Light Effigy), and fired against one Set monster. `CardRules.opensLethal` now
  leaves out the bot's monsters the same effect destroys.

**Chance.** `branchBench` now reports apart any branch point where either pick plays a card whose script rolls a die,
tosses a coin, draws or picks at random (`Duel.TossDice`, `TossCoin`, `Draw`, `RandomSelect`). The copy rolls exactly
as the real duel does, so the search saw the outcome before choosing: those cases are not evidence, and the headline
"leaving out chance" rate excludes them. Tests: `GeneralRulesTest`.

**General rules, approved by Theo 2026-12-12** from the boards (`branchBench show=`) of the winning patterns. "Search
right" is how often the search's pick won where the generic bot's lost, leaving out chance:

1. **A monster whose effect works only face-up is summoned, not Set, when the effect earns something this turn**
   (random decks: 36 to about 7). Theo's nuance: a weak monster goes face-up only for an effect that pays now.
   - An effect that acts now, its summon trigger or an ignition it can use this turn (Snipe Hunter, Abyss Soldier,
     Tsukuyomi, Otohime), is valued by its family's own rule (removal, position, steal, draw or search) and summons the
     monster whatever its ATK.
   - Continuous support (Command Knight, Freya, Bladefly) only when its boost lets another of the bot's face-up Attack
     Position monsters beat one of theirs in Main Phase 1. Otherwise the summon rules decide by its stats, as before.
     The tags don't carry the boost's filter (Bladefly: WIND only), so a boost to the wrong Attribute can be counted.
   - Battle and end-of-turn triggers (Freezing Beast, Fossil Tusker, Majestic Mech - Ohka), piercing and effects the
     rules don't value change nothing: the generic bot was right on most of these.
   - Effects the tags mark conditional don't count (Armored Cybern works only equipped to a Cyber Dragon: summoned for
     it on random decks, 6 to 0 against).
   - Never when the summon leaves the bot in lethal range. `CardRules.faceUpEffect`, `GenericBot.faceUpEffect`, after
     the searchers (YGO-166) and before any Set.
2. **Monsters that turn themselves face-down end the turn face-down** (Golem Sentry; Theo: Set them, flip them in later
   turns for the effect, back face-down, they're defenders). Group 6 of the coverage review (YGO-145) already did this
   in Main Phase 2, but a bot with no attackers ends its turn from Main Phase 1 and never reached it: Golem Sentry stayed
   face-up (search right 10, the generic bot 2). Now also in Main Phase 1 when it's in Defense Position.
   `CoverageRules.faceDown`.
3. **An equip the bot can play this turn counts in the summon check** (gauntlet-player-19: Insect Knight, Neo Bug,
   Great Angus, Winged Rhynos Set at 1900 with Horn of the Unicorn in hand against a 2400; +45 over its Set-instead-of-
   summon patterns). The best ATK of an Equip Spell in hand (with a free Spell/Trap Zone) or a Set equip Trap
   (Metalmorph) is added before comparing with their strongest; rule 7 then plays the equip once it wins the battle.
   Battle tricks (Rush Recklessly) don't count: the bot doesn't attack into a bigger monster counting on one.
   `GenericBot.equipBoost`, `CardRules.equipAtk`.
4. **Curse of Darkness costs the bot 1000 for each Spell Card it activates** (rule 13's LP costs, one to one). With
   either side's face-up: never at 1000 LP or less; a rule's verdict must be worth more than 1000 (a draw or search a
   card per card: Pot of Greed yes, Upstart Goblin no); the coverage rules and the fallback, which put no number on a
   card, don't activate Spells. Face-up Spells' effects aren't activations of the card and cost nothing.
   `CardRules.curseCost`, `CardRules.underCurse`.
5. **A flip that boosts the monster itself counts when Flip Summoning to attack** (Slate Warrior: face-down 1900 against
   their 1900 stayed down, though face-up it's 2400; search right 7 to 0). `CardRules.flipBoost`.

Left as ideas: use a dead Set card to free a full Spell/Trap Zone (Rush Recklessly 10 to 0, but from about three
duels); board-dependent burn played like flat burn again, and burn that adds up to lethal across cards (only one card
that is lethal alone fires now: two Solar Rays that together are lethal don't). Theo's call.

## Chip burn and a full Spell/Trap Zone (YGO-169)

Decided by Theo, 2026-12-12, after YGO-167 held board-dependent burn for lethal: "burn is a thousand cuts; saving
things until lethal means a deck centered around it may never get there."

- **Board-dependent burn is played like flat burn** (rule 11): after the attacks (Main Phase 2, or a Trap at the end of
  the opponent's turn), whatever it deals. Curse of Darkness's 1000 (YGO-167) is what keeps Magical Blast for 200-400
  in hand under the Curse, which was the reason for holding them. `CardRules.burn`.
- **Burn adds up:** when the burn the bot can activate now together reaches the opponent's LP, all of it is fired, the
  biggest first, in any phase, though no card alone is lethal (two Solar Rays for 600 each against 1000 LP). Just
  Desserts' "1000 or more" and "attacks first" don't hold it back then. Under Curse of Darkness only while the bot can
  pay 1000 for each Spell; effects that Tribute (Cannon Soldier) aren't counted. `GenericBot.burnTogether`.
- **Magical Blast back instead of the draw** only when it would deal at least a card's worth (1000, five
  Spellcasters) or be lethal; otherwise the bot draws (Theo: "not a great card most of the time"). Before, the bot
  said yes to every such offer. `CardRules.takeBackInsteadOfDrawing`.
- **A full Spell/Trap Zone is freed** for a card in hand the bot would play (a rule's verdict, the coverage rules, or
  the fallback: End of the World) or Set (a Trap, a Quick-Play): it activates a dead Set battle trick (a boost until
  the end of the turn, Rush Recklessly) on its own monster, or the opponent's when it has none, after the decision to
  battle. Never a card that removes anything. YGO-167's branch-point test: search right 10 to 0, from about three
  duels. `GenericBot.freeZone`.

Tests: `GeneralRulesTest`.

## General rules from the deck plans (YGO-170)

Decided by Theo, 2026-12-12: six rules the Demise and Monarchs plans (docs/deck-plans/) play for their own deck become
card rules for every deck. Built in this order: 4, 3, 1, 5, 6, 2.

1. **Discard spares before key cards.** Built, below.
2. **Search for the missing piece.** Built, below.
3. **Set only what you'll use.** Built, below.
4. **Chain a Set card that's about to be destroyed.** Built, below.
5. **Soul Exchange with fodder of the bot's own.** Built, below.
6. **A summon effect needs a target of theirs.** Built, below.

**4. Last chance.** When the opponent's chain link is about to destroy or take one of the bot's Set Spells or Traps
(Mystical Space Typhoon, Dust Tornado, Harpies' Hunting Ground, Heavy Storm: `CardRules.threatened`, which already
reads the link's targets for Winged Rhynos), the bot uses that card now if it does anything at all, since it's lost
anyway. Its own card no longer counts as a cost, and the timing rules are waived: Solar Ray fires in their Main Phase
1 rather than waiting for the bot's attacks; Dust Tornado takes their card; Waboku, Threatening Roar or Rush Recklessly
(on the bot's biggest face-up monster) go off before their attacks when they have a face-up attacker. A card that
stays on the field (Continuous, Equip, Field: Curse of Darkness, Call of the Haunted) isn't flipped, since it would go
too. Cards outside the rules' families were already used in answer to anything of the opponent's. Heavy Storm counts:
chaining to it is the standard play (the list said otherwise; changed while building). `CardRules.lastChance`,
`GenericBot.lastChance`. Tests: `GeneralRulesTest`.

**3. Set only what you'll use.** A Trap or Quick-Play whose cost the bot couldn't pay on the opponent's turn waits in
hand: a discard needs that many other cards in hand (Karma Cut, Magic Jammer), an LP cost more LP than it takes (Seven
Tools at 1000 LP), a Tribute that many monsters on the bot's field (Horn of Heaven). Solemn Judgment's half is always
payable. Common Charity needs a Normal monster in hand to banish (its effect rather than a tagged cost: without one the
whole hand goes). One payable timing is enough; costs the tags don't read count as payable. With more than six cards
in hand the card is Set anyway, rather than discarded at the End Phase. `CardRules.payableWhenSet`. Tests:
`GeneralRulesTest`.

**1. Discard spares first.** Every pick of the bot's own hand cards (discards, costs, the End Phase hand limit) goes
spares first, then dead cards, then by value as before; only the order changes, so an optional pick takes no more
cards than before.

- **Spares:** a second copy of a Continuous or Field Spell/Trap that doesn't stack (a second Skill Drain), in hand or
  with one face-up; a Tribute monster the bot's fodder can't cover once the better ones are covered. Fodder is the
  bot's monsters, plus one for a Level 4 or lower in hand (next turn's summon). The best Tribute monster is never a
  spare: it may be the deck's key card (Demise).
- **Dead:** an Equip Spell with no monster of the bot's to equip (on the field or in hand). The value model already
  prices these near nothing, so today this changes no pick; it's kept as a guard.

`CardRules.discardTier`, `GenericBot.byPreference`. Tests: `GeneralRulesTest`.

**Rule 20 changed with it** (Theo, 2026-12-12, after two Skill Drains sat in hand behind Heavy Storm for a whole
duel): the bot holds its Sets behind a Spell/Trap wipe only while the opponent has a Spell or Trap on the field (rule
20 above). The Skill Drain plan also Sets one Skill Drain ahead of the card rules and keeps a second in hand
(docs/deck-plans/skill-drain.md).

**5. Soul Exchange with fodder of the bot's own.** Rule 10's Soul Exchange was played only for a Tribute Summon it
made possible. Now also when the summon was possible anyway: their monster is Tributed in place of the bot's own,
so the bot gains their monster's worth plus the fodder it keeps (the most valuable of the monsters it would have
Tributed), less the card and, in Main Phase 1, the attacks it skips. In Main Phase 2 too, as the Monarchs plan
plays it (the Battle Phase is over). Claude's call (Theo left the rest to me): the list compared their monster with
"the bot's cheapest fodder plus Soul Exchange"; built as a gain instead, since the fodder kept is on the bot's side of
the ledger. `CardRules.soulExchange`, `fodderSaved`. Tests: `SummonRulesTest`, `SummonRulesEngineTest` (Soul
Exchange, then Summoned Skull off their Gemini Elf with the bot's Mystical Elf left on the field).

**6. A summon effect needs a target of theirs.** Rule 23 already did most of this: a forced removal with nothing of
theirs counts against the summon (Zaborg destroys one of the bot's, or himself), an optional one counts nothing.
What was missing: the summon's Tributes stayed in the effect's targets, so after Soul Exchange the bot counted
Zaborg destroying the very monster it was Tributing. They're left out now, and Soul Exchange waits unless some
Tribute monster in hand still has something of theirs to hit or no forced effect (Zaborg with their lone monster
Tributed: no Soul Exchange). `CardRules.summonEffect`. Tests: `SummonRulesTest`.

**2. Search for the missing piece.** While the bot's own search resolves (a search from the Deck: Sangan,
Reinforcement of the Army, Sonic Bird; or Gold Sarcophagus, added two turns later), a card that completes a pair in
hand goes before the most valuable one. Pairs by card type and tags only (Theo):

- a Ritual Spell for a Ritual monster in hand, a Ritual monster for a Ritual Spell in hand (any of each: the tags
  don't tie a Ritual Spell to its monster);
- a Level 4 or lower monster when a Tribute monster in hand has no fodder (no monster of the bot's on the field,
  none Level 4 or lower in hand);
- a monster when an Equip Spell in hand has none of the bot's to go on.

Picks that send a Deck card elsewhere (Foolish Burial to the Graveyard) are unchanged. `CardRules.missingPiece`,
`searching`; `GenericBot.preference`. Tests: `GeneralRulesTest`.

## From the branch-point test after YGO-170 (YGO-171)

Theo, 2026-12-13, from the rerun's decisive boards (docs/search-bot-spike.md, "After the general rules"): build the
first three, leave the rest (Heavy Storm before battle in the Skill Drain deck stays as the plan has it).

**Flip Summons that open battles or steal** (rule 18). A Set flip monster is Flip Summoned in Main Phase 1 when its flip
is worth it. Two kinds counted for nothing before:

- **A removal also counts the battles it opens**: the bot's attacks with the removed monsters gone and the flipped
  monster attacking too, against its attacks as they are (the best set of up to the effect's count, every subset
  tried). Penguin Soldier bouncing two Set blockers in front of two big attackers (search right 31 to 10 at the
  last moment before battle), where a bounce on its own counts for almost nothing since they keep the card. `CardRules.withOpening`.
- **A steal is a steal**: Dragon Manipulator takes their face-up Dragon for the turn (rule 10's steal); Invader of the
  Throne swaps itself for their best monster for good, worth twice the difference, and never for a worse one
  (search right 13 to 0). `CardRules.swap`.

**Summon rather than Set when nothing beats it.** Built already: the card rules Normal Summon face-up when nothing of
theirs face-up beats the monster. The rerun's cases (Neo Bug and Insect Knight Set into an empty field) were the Demise
plan's 1900 floor; Theo changed his rule (docs/deck-plans/demise.md, item 6): face-up when it beats everything of theirs.

**A low-DEF monster ends the turn in Attack Position.** In Main Phase 2 (or Main Phase 1 with no Battle Phase left), a
monster in Defense Position with DEF at most half its ATK goes to Attack Position when nothing of theirs face-up beats
it: in Defense Position it dies to anything without costing them a point. Lei Lei and Goblin Attack Force after
attacking, a Set Goblin Attack Force (search right 17 to 0). A monster whose DEF is worth having stays. The Demise
plan's End Phase positions are Theo's rule, so the card rules don't change positions at the end of its turns.

Tests: `GeneralRulesTest`, `DemisePlanTest`, `SummonRulesEngineTest` (Penguin Soldier in the engine: bounces their two
Set monsters, not the bot's).

## YGO-171's leftovers (YGO-178)

Theo, 2026-12-14, from a fresh branch-point run of each (docs/search-bot-spike.md, "YGO-171's leftovers"). Two are
Demise plan rules (Megamorph, Swing of Memories: docs/deck-plans/demise.md); Monarchs' Soul Exchange against Instant
Fusion or Brain Control no longer showed a pattern (10 to 5, 13 to 8) and stays as it is. For every deck:

**Megamorph is valued** (rules 5 and 6, decided 2026-12-07 but never built: its tag had no ATK, so the equip rule
answered "an equip the rules don't value yet"). It sets the monster's ATK to double its *original* ATK while its
controller has fewer LP, half while more, and changes nothing at equal LP; tagged `statVaries: "lp-double-half"`
(pools/tag-overrides.jsonl). The equip rule now works out each equip's change per monster: a plain equip's fixed
boost, Megamorph's from the monster's printed ATK. So behind on LP it's a boost on the bot's own monster, ahead it's a
weakener on theirs, and on a Great Maju Garzett (original ATK 0) it's 0 either way. Build note: a weakener that keeps
their monster from running the bot over is now also placed in Main Phase 1 when the bot has no face-up Attack Position
monster (it ends its turn from Main Phase 1, as YGO-171's rule 2 found for positions); before, only in Main Phase 2.

**Summoning without a Tribute** (rule 23). A Level 5+ monster whose script lets it be Normal Summoned without a
Tribute: Majestic Mech - Ohka (2400, sent to the Graveyard at the End Phase), Mist Archfiend (2400, destroyed at the
End Phase, 1000 damage to its owner), Fusilier Dragon, the Dual-Mode Beast (1400/1000 that way), Swift Gaia the Fierce
Knight (when it's the only card in the hand). Before, the bot only weighed the Level's Tributes and the script's ways
with more, so with no fodder Ohka sat in hand (YGO-171's random decks: Ohka's no-Tribute summon search right 9 to 2).
Now that way is weighed like the others, at the ATK it gets; a monster that leaves at the End Phase only for this
turn's battles (the damage, the monsters it destroys) against the card and the damage it deals the bot, in Main Phase
1 only, and only when that beats summoning nothing. `tools/card_tags.py` reads the way from the script (`tributes: 0`
with `leaves`, `selfDamage`, `atk`, `alone`); `CardRules.summonWays`, `CardRules.oneTurnSummonLine`.

Tests: `SummonRulesEngineTest` (Ohka attacks directly without a Tribute; stays in hand against a Blue-Eyes),
`DemisePlanEngineTest` (Megamorph on their Garzett, halving their monster when ahead, held when behind; Swing for
Garzett, and not without him).

## Coverage review: tier 3 (YGO-181)

The coverage report's tier 3: 88 cards the bot plays with the fallback (use it whenever the engine offers it), 21 of
them with no tags at all. Grouped below with a recommendation each; **Theo decided all as recommended** (2026-12-14). Groups
1-8 reuse the tier 4-6 kinds (YGO-145) or a family rule wherever one fits; the new tests are marked *new*.

1. **Fine whenever offered** (one-sided, no real cost, or only offered at the right moment): Card Trader, Heart of the
   Underdog, Precious Cards from Beyond, Second Coin Toss, Soul Absorption, Coffin Seller, Dark Room of Nightmare,
   Dragon's Rage, Gravekeeper's Servant, Chain Destruction, Fiend's Hand Mirror, Barrel Behind the Door (only offered
   against damage), Cloning (a free copy of their summon), Pot of Avarice, Exchange (choosing like a search: take
   their best card, give the bot's least useful).
2. **Field Spells and archetype supports, placed whenever, but never over the bot's own Field Spell:** A Legendary
   Ocean, Necrovalley, Ancient City - Rainbow Ruins, Harpies' Hunting Ground, Pandemonium, Ancient Gear Castle,
   Frontline Base (placing it; its summon is group 6), Six Samurai United (placing it; sent for the draws at 2
   counters, or at 1 when it's about to be destroyed).
3. **Locks, played only when they cost the opponent more than the bot** (YGO-145's lock test; the bot counts its own
   deck list, and the opponent's cards it has seen):
   - Stumbling, Vengeful Bog Spirit, The Dark Door: the attacks they stop on each side.
   - Macro Cosmos, Dimensional Fissure: each side's cards that use the Graveyard (revival, Graveyard effects).
     Macro Cosmos also brings Helios when the deck has it.
   - Mask of Restrict: each side's Tribute Summons. Royal Command: each side's flip monsters.
   - Chain Burst, Curse of Darkness: each side's Traps / Spells. Chain Energy: only when the bot leads on LP and its
     hand is the smaller (*new*: it taxes the bigger hand).
   - Dark Snake Syndrome: only while the bot leads on LP (equal damage ends the duel in the leader's favour) (*new*).
   - Field Barrier: only when the bot has a Field Spell up.
4. **Position and attack stoppers on the opponent's monsters** (rule 17's value test: what the change wins this turn
   or stops next turn, less the card): Swords of Concealing Light, Windstorm of Etaqua, Blizzard Dragon and Nightmare
   Wheel (at their best attacker), Thunder of Ruler (at their Standby Phase, when their attacks would cost the bot
   1500 or more, like Fires of Doomsday). Earthquake, Curse of Anubis and Final Attack Orders hit both sides: the
   same test on the net change.
5. **Battle responses:**
   - Call of the Earthbound: on an attack, redirected to the bot monster that wins the battle (or loses least).
   - Dimension Wall: on an attack that costs the bot 1000 or more damage (reflected, so it's worth double).
   - Magical Hats: on an attack that would destroy a bot monster.
   - A Hero Emerges: on an attack, when most of the hand is monsters that would stop it.
   - Rainbow Life: when the coming damage is lethal, or 2000 or more (it costs a discard).
   - Meteorain: as a battle trick (rule 7), when the piercing damage this turn is worth more than the card.
   - Rope of Life: only when the bot's hand is worth less than the revived monster plus 800.
   - Damage Condenser: on battle damage, when the deck has a monster it can bring (the discard counted).
6. **Summon spells and Trap monsters, by the summon rule** (rule 19 / YGO-145 group 4: the best monster it brings, used
   when it wins a battle or holds the field; LP only out of lethal range; Tokens and small bodies valued with the
   Tribute Summon they enable, rule 9): A Rival Appears!, Ancient Rules, Fiend's Sanctuary, Stray Lambs, Return from
   the Different Dimension, Dark Magic Curtain, Two-Man Cell Battle, King Dragun, Frontline Base's summon, Reasoning
   (its declaration is rule 21), Cry Havoc!, Double Summon and Cost Down (only when they enable a summon this turn),
   the Fusion and Ritual spells (Dark Fusion, Dragon's Mirror, Fusion Gate, Power Bond with its End Phase damage as an
   LP cost, Contract with the Abyss, Earth Chant). The Trap monsters (Embodiment of Apophis, Stronghold the Moving
   Fortress, Cyber Shadow Gardna) on the opponent's turn: as blockers on an attack, or at their End Phase as a Tribute
   for the bot's turn.
7. **Effects with a sacrifice, judged by the family rule they belong to:**
   - The Wicked Eraser destroying itself: a board wipe (rule 1, like Dark Hole with Spells and Traps).
   - Order to Charge: targeted removal (rule 3), the Tributed Normal Monster its cost.
   - Raviel's Tribute: a battle trick (rule 7), the Tributed monster its cost.
   - Elemental HERO Tempest: only to protect the bot's best monster from an attack it would lose, paying with its
     least valuable card.
   - Allure of Darkness, Common Charity: draw (rule 8), only with a DARK / Normal monster in hand to banish.
   - A Feather of the Phoenix: when the Graveyard card it returns is worth more than the discard.
   - Magical Mallet: shuffling back the cards the bot can't use soon (a Level 7+ without Tributes, a lock that fails
     its test, a trick with no target); not used when there are none.
   - Gear Golem's direct attack (800 LP for an 800 hit): only when it's lethal.
   - Blind Destruction: placed when the die's expected losses are the opponent's more than the bot's. Bottomless
     Shifting Sand: when the highest ATK on the field is theirs.
   - Dora of Fate: only when the bot holds a monster one Level below their monster's.
   - Double Spell: judged as the Spell it copies from their Graveyard, by that card's rule, the discarded Spell its
     cost.
8. **Never, unless a deck plan uses them:** DNA Surgery, DNA Transplant (they only matter for a Type or Attribute
   deck), Cloak and Dagger (naming a card the bot hasn't seen is a guess).

Untagged cards (21 here) get tagged first, as in YGO-145.

## Build notes (YGO-181)

The eight groups are built in `CoverageTier3` (groups 2-5, 7 and the Trap monsters), with the summon spells beside
YGO-145's in `CoverageRules` and every card in its table, so the coverage report has no tier 3 card left on the
fallback (484 cards left, all tiers 1-2). Technical calls made while building, to revisit if play looks wrong:

- **What the bot can see:** the bot doesn't know its own deck list, so the locks count the cards each side has shown:
  the bot's hand, field, Graveyard and banished cards against the opponent's field, Graveyard and banished cards (their
  Set cards count as Traps for Chain Burst). The bot sees more of its own, so the comparison leans toward not locking.
  Graveyard users (Macro Cosmos, Dimensional Fissure) are cards whose tags reach into a Graveyard or trigger on going
  there or being destroyed; Tribute users (Mask of Restrict) are Level 5+ monsters and effects that Tribute.
- **Stumbling and Vengeful Bog Spirit** stop the monsters summoned from then on, so they're played after the bot's own
  summon (Main Phase 2, or after its Normal Summon) when its field has more monsters than theirs. **The Dark Door** after
  the bot's attacks, when all their attacks less their best one cost the bot more than the same for its own.
- **Position stoppers:** one test (`CoverageTier3.swing`): the bot's battles this turn in Main Phase 1, plus their attacks
  before and after, counted for their next turn only when the change lasts (Swords of Concealing Light, Final Attack
  Orders). A monster forced into Defense is beaten by its DEF but worth what it was before (it goes back on their turn).
  Earthquake assumes the bot turns its own monsters back to Attack Position (the idle loop does, where it may).
  Windstorm of Etaqua and Curse of Anubis also on their attack; Nightmare Wheel on their attack at the attacker.
- **Battle responses:** Call of the Earthbound counts a battle the redirected attack loses as a gain (their attacker
  destroyed). Magical Hats on any attack that would destroy a bot monster, weighed at two chances in three. Damage
  Condenser takes the monster as the damage's worth, at most an unseen deck monster's (1500), against the hand's least
  valuable card. Rainbow Life answers battle damage only, not burn. Rope of Life keeps its YGO-162 rule (the report now
  names it).
- **Summon spells:** Fusion spells count two cards of materials (Dragon's Mirror one: usually from the Graveyard), Ritual
  spells a card per 4 Levels; the engine offers only Fusion Monsters it can make, and the bot's pick is the best of its
  Extra Deck of the right kind. Power Bond's End Phase damage is an LP cost, out of lethal range. Dark Magic Curtain
  costs a card more when the hand has a Normal Summon to make. Stray Lambs only when the hand has no summon to make, as
  blockers for an empty field or Tributes for next turn; Fiend's Sanctuary when its Token makes a Tribute Summon
  possible now (rule 9), or as a blocker. Return from the Different Dimension in Main Phase 1, by this turn's battles.
  Double Summon after the turn's Normal Summon, Cost Down before it, each when a summon from hand then wins a battle or
  holds the field; the summon choice now reads a monster's Level in hand (lowered by Cost Down) instead of the printed one.
- **Trap monsters** keep to the opponent's turn: a blocker on a direct attack, or a Tribute at their End Phase when a
  Level 5+ in hand needs one. Cyber Shadow Gardna in their Main Phase when they have a monster that can attack.
- **Costs picked before targets:** Elemental HERO Tempest's cost (send a card) is asked before its target, so the bot
  keeps a separate cost pick (`CoverageTier3.costPick`, also Raviel's Tribute); it's dropped at the next Main Phase
  decision if unused. Magical Mallet shuffles back one card the bot can't use soon (a monster short of Tributes, or a
  group 8 card), not several.
- **Tags:** the 21 untagged cards are tagged in `pools/tag-overrides.jsonl` with actions that keep them out of the family
  rules (an attack-time Trap's "activate", not "activate:attack", which would make it an attack Trap).

Tests: `CoverageTier3Test` (one or more per group). Smoke test: two 40-card decks of these cards (summon spells and
sacrifices with Normal Monsters; locks, stoppers and Trap monsters) played 60 duels against each other with no refused
answers or script errors. Against gauntlet-player-10 (200 paired duels each, same seeds), before and after: the first
deck 61.5% to 71.5%, the second 42.5% to 49.5%.

## Coverage review: tier 2 (YGO-182)

The coverage report's tier 2 after YGO-181: 216 cards on the fallback (use it whenever the engine offers it), 127 of
them Continuous or Field cards the bot just places. Grouped below like tier 3, reusing its kinds wherever one fits;
**Theo decided all as recommended** (2026-12-14), after asking that no card be left dead: group 8, first "never", now gives
each of its cards the one moment it helps, and a bluff Set where its effect gives the bot nothing.

1. **Fine whenever offered** (one-sided, free, or only offered at the right moment), 49: Appropriate, Backfire, Bad
   Reaction to Simochi, Banner of Courage, Blessings of the Nile, Gem Flash Energy, Graverobber's Retribution, Poison
   Fangs, Magical Thorn, Ominous Fortunetelling, Solemn Wishes, Spell Absorption, Spring of Rebirth, Veil of Darkness,
   Infinite Cards, Dice Re-Roll, Clock Tower Prison, Continuous Destruction Punch, Kishido Spirit, Spirit Barrier, Ring
   of Defense, Energy-Absorbing Monolith, Trap of Board Eraser, Robbin' Zombie, Synthetic Seraphim, Dimensional
   Inversion, Sinister Seeds, Insect Barrier, Needle Wall (it hits only their zones), Samsara, Cocoon of Evolution, Flint
   Lock, Dark Nephthys, Phantom Beast Thunder-Pegasus, Unleash Your Power!, Ancient Gear Drill, Centrifugal Field, Aqua
   Chorus, The A. Forces, Yellow Luster Shield, Dust Barrier, Impenetrable Formation, Lightforce Sword, Muko (on their
   draw effects), Lekunga, Hidden Soldiers, Fairy's Hand Mirror, Cloudian Squall, Tornado Wall.
2. **Field Spells, never over the bot's own** (tier 3's support kind), 20. The ones that change stats by Type or
   Attribute for both sides (Umi, Yami, Forest, Mountain, Sogen, Wasteland, Gaia Power, Molten Destruction, Mystic
   Plasma Zone, Rising Air Current, Umiiruka, Luminous Spark, Acidic Downpour, Jurassic World, Chorus of Sanctuary)
   only when the change helps the bot's monsters (field and hand) more than theirs (*new*). The others whenever: Dark
   City, Colosseum - Cage of the Gladiator Beasts, Canyon, Kaiser Colosseum, The Sanctuary in the Sky.
3. **Locks, only when they cost the opponent more** (tier 3's counted locks), 23:
   - By counts of shown cards: Anti-Spell Fragrance and Tower of Babel (Spells), Non-Fusion Area (Fusion Monsters),
     Non-Spellcasting Area (non-Effect Monsters), Light- and Shadow-Imprisoning Mirror (LIGHT / DARK Effect Monsters),
     Infinite Dismissal (Level 3 or lower), Goblin Fan (Level 2 or lower flips), The Emperor's Holiday and Armored
     Glass (equips), Rivalry of Warlords (the monsters each side would send away).
   - By the attacks they stop (YGO-145's test): Toll (with its LP), D.D. Borderline (while the bot's Graveyard has no
     Spell), Elemental Absorber (their attackers of the banished monster's Attribute).
   - Fatal Abacus, Skull Invitation: only while ahead on LP (like Dark Snake Syndrome). Yu-Jo Friendship: only while
     behind. Frozen Soul: like Thunder of Ruler (their attacks would cost the bot 1500 or more).
   - Declarations: Prohibition names the card the opponent has shown most often, Array of Revealing Light their most
     shown Type; not used before they've shown one (*new*).
   - Xing Zhen Hu on two of their Set cards. Pole Position only when the highest ATK on the field is the bot's.
     Gorgon's Eye on their turn when it negates more of their Defense Position effects than the bot's.
4. **Position and attack stoppers** (tier 3's swing test), 14: No Entry!!, Zero Gravity, Curse of Fiend, Shield &
   Sword, Level Limit - Area A, Labyrinth of Nightmare (net change); Desert Sunlight on an attack that costs the bot
   more than its monsters in Defense would; Staunch Defender and Taunt when a bot monster beats their attackers;
   Astral Barrier when the monster saved is worth more than the damage, out of lethal range; A Feint Plan when it saves
   a face-down monster; Flashbang after a direct attack while more attacks are to come; Forced Ceasefire in Main Phase
   1 when they have Set cards and the bot has attacks to make (the discard counted); Shift as Call of the Earthbound.
5. **Battle tricks and attack boosts** (rule 7: only when it flips a battle or wins one, the cost counted), 19:
   Covering Fire, Gift of the Martyr, Double Attack, Spirit Ryu, Gaia Soul, Dark Crusader, Bazoo the Soul-Eater,
   Chaosrider Gustaph, Cú Chulainn the Awakened, Weapon Change, Cybernetic Zone, Thousand Energy, Phantom of Chaos
   (a bigger ATK from the Graveyard); the direct attacks (Delta Attacker, Secret Pass to the Treasures, Shadow Delver,
   Diffusion Wave-Motion) when they deal more than normal attacks would, or are lethal; Relieve Monster and
   Interdimensional Matter Transporter as dodges (rule 22: when the attacked or targeted monster would be lost).
6. **Summon cards, by the summon rule** (rule 19 / YGO-145 group 4), 31: Avalanching Aussa, Blazing Hiita, Raging
   Eria, Storming Wynn (a same-Attribute Tribute as the cost), Blockman, Call of the Mummy, Celestial Transformation
   (this turn's battles only), Chosen One (at its odds), D.D.M., Dimension Explosion (like Dimension Fusion), Escape
   from the Dark Dimension, Lonefire Blossom, Magical Dimension (plus its removal), Miracle Jurassic Egg, Physical
   Double (as a blocker on their attack), Rescue Cat, Soul Rope, Superancient Deepsea King Coelacanth, The Agent of
   Creation - Venus, The Creator Incarnate, the three Hex-Sealed Fusions, The Flute of Summoning Dragon, Tribute Doll,
   Triggered Summon (when the bot has a Level 4 to bring), Polymerization, Super Polymerization, Dark Calling; Ritual
   Foregone and Jam Breeding Machine only when they make a Tribute Summon possible (rule 9).
7. **Effects with a sacrifice, by their family rule** (tier 3's group 7), 26: removal with a cost of the bot's own
   (Different Dimension Gate, Offering to the Snake Deity, D.D. Trap Hole, Order to Smash, Skull Lair, Share the Pain);
   Mass Driver as burn (only when lethal); Mask of Dispel, Shattered Axe and Elemental HERO Dark Neos aimed at the
   opponent's best card; Rare Metalmorph and Magic Reflector on the bot's own; Beckoning Light and Soul Reversal when
   what comes back is worth more than what goes; Lighten the Load and Reload shuffling only cards the bot can't use
   soon (like Magical Mallet); Lady Panther and Crimson Sentry when the monster returned is worth more than them;
   Generation Shift on a monster about to be lost anyway; Dark Deal on a Normal Spell of theirs that would cost the bot,
   out of lethal range; the monsters that turn themselves face-down (Crystal Beast Emerald Tortoise after attacking;
   Mid Shield Gardna, Moai Interceptor Cannons, Great Spirit, Cobraman Sakuzy, Wandering Mummy in Main Phase 2, like
   Golem Sentry).
8. **Cards with a narrow use** (Theo, 2026-12-14: none of them dead), 34. Each gets the one moment it helps:
   - Forced Requisition: whenever offered (only offered when the bot discards; one-sided).
   - The Dragon's Bead: when the Dragon it saves is worth more than the discard.
   - Mind Haxorz, Seal of the Ancients: Main Phase 1 before the attacks, when they have face-down monsters or Set
     cards, LP out of lethal range. The bot's memory learns the revealed cards (*new*: it reads the engine's
     confirmations), so it attacks a face-down monster knowing its DEF, as after a flip today.
   - Fruits of Kozaky's Studies, Spellbook Organization: order the bot's next draws (*new*: the bot answers the sort
     prompt): what it lacks first (a monster when it has none, removal when they have a threat), else the most valuable.
     At their End Phase or in the bot's Main Phase 2.
   - Final Countdown: when 2000 LP is out of lethal range and the bot holds the field (an attack lock of its own up, or
     their attacks cost it nothing).
   - Reversal Quiz: desperation only: the bot loses next turn otherwise and the opponent has more LP; it calls Monster.
   - Level Conversion Lab: on a Level 7+ in hand the field can't Tribute for, the Normal Summon unused.
   - Royal Writ of Taxation: when their LP are 1000 or less (lethal if it lands) and the bot's aren't.
   - Serial Spell: chained to the bot's own Normal Spell a rule chose, when the rest of the hand is empty or dead.
   - Spell Reclamation, Trap Reclamation: chained to the bot's own removal or draw card, for a discard worth less.
   - Simultaneous Loss: when it leaves the opponent no card to draw next turn and the bot some.
   - Monster Recovery: like Magical Mallet, when most of the hand is dead and the monster is worth a card or less.
   - Hidden Spellbook: when the bot's deck is down to 5 cards, or two Graveyard Spells are worth more than a card each.
   - Miracle Dig: when the bot holds a revival card and a banished monster beats its Graveyard's best.
   - Alchemy Cycle: on their attack that destroys a bot monster anyway: a draw for it (not when the ATK it loses makes
     the damage lethal).
   - All-Out Attacks: when the bot's strongest monster beats all of theirs (their Special Summons must attack it).
   - Light of Intervention: a lock (flips and face-down monsters each side, like Royal Command).
   - Ground Collapse: when they have 2 or more monsters, on their empty zones (it caps their field).
   - Chain Material: in Main Phase 2 with a Fusion spell whose Fusion Monster holds the field, when the materials are
     missing from hand and field (it can't attack that turn anyway).
   - Assault on GHQ: on a bot monster about to be lost anyway (their removal targets it, their attack destroys it).
   - Dimensionhole: a dodge (rule 22).
   - Guard Penalty: on a bot monster the bot is about to turn to Defense Position: a draw for it.
   - Ectoplasmer: when the burn at the bot's next End Phase is lethal.
   - The Secret of the Bandit: Main Phase 1, on the bot's monster that will deal battle damage this turn.
   - **Set as a bluff, never activated:** Ancient Telescope, Inspection, Senri Eye, Convulsion of Nature, Shifting
     Shadows, Mind Wipe, Absolute End. Their effects give the bot nothing it can use (it doesn't plan around the
     opponent's hand or deck, and Absolute End only turns their attacks direct), so they're Set in Main Phase 2 when a
     Spell/Trap Zone is free and nothing better is Set: a face-down card the opponent may spend removal on (*new* for
     the Spells; Traps are Set today).

Untagged cards (55 here) get tagged as in YGO-181.

## Build notes (YGO-182)

All 216 cards are in one table in `CoverageTier2`, which `CoverageRules` hands every tier 2 card to (but the "whenever"
ones, which keep the generic play). The coverage report has no tier 2 card left on the fallback: 268 cards left, all
tier 1. Technical calls made while building, to revisit if play looks wrong:

- **Field Spells:** a stat Field Spell's net is each monster's change in its position (ATK in Attack Position or in
  hand, DEF in Defense Position): the bot's face-up monsters and hand against the opponent's face-up monsters.
- **Locks:** Toll by the attackers each side has (500 each); Rivalry of Warlords by the monsters each side would send
  away. Xing Zhen Hu before the bot's attacks (its Main Phase 1, when it has attackers) or at their End Phase, with two
  of their Set cards; the bot aims at one, the prompt's default picks the other. Gorgon's Eye counts the bot's
  face-down Defense monsters against it (it can't know they're not Effect Monsters). Prohibition and Array of
  Revealing Light use the declarations the bot already makes (the card or Type the opponent has shown most).
- **Position stoppers:** Curse of Fiend is a Standby Phase card, so `CoverageTier3.swing` can now count the turn's
  battles from before Main Phase 1. Level Limit - Area A's real text is "Level 3 or lower to Attack Position" (the
  review said so loosely); the net test is the same. Desert Sunlight counts the bot's face-down flip monsters it flips.
  Shift uses Call of the Earthbound's redirect (now `CoverageTier3.redirect`), only on attacks. Forced Ceasefire is
  worth the smaller of their Set cards and the bot's battles, less its discard. Astral Barrier, as decided, takes the
  damage only when the monster is worth more: in the value model a monster is worth its stat, so this is rare.
- **Boosts:** each judged by the battles it wins this turn with the new ATK, less its cost: a discard its card, a
  Graveyard banish a quarter card. Phantom of Chaos counts only the monster it destroys (it deals no battle damage).
  Cybernetic Zone is a dodge in Main Phase 2 for a Machine Fusion in danger. Weapon Change is placed whenever; its
  Standby swap when the DEF as ATK wins more than its 700 LP.
- **Summons:** the summon rule is YGO-145's (`CoverageRules.summonWorth`). Costs asked before the pick (Avalanching
  Aussa's Tribute, Tribute Doll's, Different Dimension Gate's own monster, Share the Pain, Mass Driver, Gift of the
  Martyr, Dark Crusader, Gaia Soul, D.D.M.'s Spell, Coelacanth's discard) go through tier 3's cost pick. Rescue Cat,
  Coelacanth and Venus count the Tribute Summon they make possible (rule 9), or blockers for a near-empty field. Chosen
  One at its odds: a third of the monster's worth, less two thirds of the monster and the two other cards (a dead card
  counts nothing). **Jam Breeding Machine is scrapped** (Theo, 2026-12-14: never, unless a deck plan uses it): its own
  lock stops the Normal Summon its Tokens would be Tributed for, so the review's "when it enables a Tribute Summon"
  never happens.
- **Narrow use:** Mind Haxorz and Seal of the Ancients make the core show the bot the cards; the duel now reads that
  message (`Message.Confirm`; only the player shown sees the codes) and `Memory` keeps the opponent's face-down cards it
  showed, so a Set monster is then judged by its DEF. Fruits of Kozaky's Studies and Spellbook Organization: the bot
  answers the order prompt (`CoverageTier2.drawOrder`): a monster first when it has none on the field, removal when they
  have a threat, else the most valuable.
- **Bluffs** (Ancient Telescope, Inspection, Senri Eye, Convulsion of Nature, Shifting Shadows, Mind Wipe) are Set as the
  turn ends, after the Traps; Absolute End is a Trap and Set like any. Never activated.
- **Tags:** none changed. The table works by passcode, so the 55 untagged cards are covered as they are.

Tests: `CoverageTier2Test` (one or more per group, the bluff Set, the draw order, what a confirm teaches the bot's
memory), plus the confirm message in `MessageParserTest` and `SightTest`. Smoke test: two 40-card decks of these cards
played 60 duels against each other with no refused answers or script errors. Against gauntlet-player-10 (200 paired
duels each, same seeds), before and after: the first deck (summons, boosts, Field Spells) 9.0% to 8.5%, within noise;
the second (locks, stoppers, narrow cards) 33.5% to 38.0%.

## What the bot knows of the opponent's hand (YGO-184)

The bot remembers the cards it knows are in the opponent's hand (`Memory.opponentHand`), from what it was shown only:

- a search: the core shows the added card to the other player (`Confirm`), as at the table;
- a card taken back to the hand from the Graveyard, the field or banished (its name was public);
- a card an effect shows (Mind Haxorz, The Forceful Sentry, a draw from a deck Convulsion of Nature turned over), and a
  hand kept public (Mind on Air, Respect Play).

A card stops counting when it leaves the hand face-up. A card Set from the hand could be any known card that fits the
zone (a Spell or Trap for the Spell & Trap Zone, a Monster for a Monster Zone), so each of those counts once fewer;
when the whole hand was known and only one card fit, the Set card is remembered as that card (`recall`). More known
cards than the hand holds (the bot joined mid-duel) starts the count over.

What it does with it:

- **Mind Crush, D.D. Designator** (a miss costs a random card of the bot's hand): played only when the bot knows a card
  in the opponent's hand (Theo, 2026-12-14), and that card is named.
- **Great Phantom Thief, Prohibition**: name a known hand card first (Prohibition is also played on one), else as before
  (their most-shown card).
- **Archfiend's Oath**: names the bot's own top card while the deck is turned over (`Side.deckTop`).

## Coverage review: tier 1 (YGO-185)

The coverage report's last tier: 268 tier-1 cards on the fallback (use it whenever the engine offers it), 75 of them
with no tags. Most are archetype pieces (Crystal Beasts, Neo-Spacians, Aliens, Cloudians, Gladiator Beasts, Six Samurai,
Ritual spells) that only work in their own deck. Grouped like tiers 2 and 3, reusing their kinds wherever one fits; the
new tests are marked *new*. **Theo decided all as recommended** (2026-12-14). As in tier 2, no card is left dead: each
gets its one good moment, or a bluff Set where its effect gives the bot nothing.

1. **Fine whenever offered** (one-sided, free, or only offered at the right moment), 39:
   - Summons that are only offered when they apply: Hero Signal, Destiny Signal, Byroad Sacrifice, Snake Whistle,
     Double Tag Team, Reverse of Neos, Rise of the Snake Deity, Hunting Instinct, Desrook Archfiend, Destiny HERO -
     Malicious, Branch!, Crystal Pair, Seismic Shockwave, Hero Counterattack.
   - Battle and chain responses: Kazejin, Suijin, Sanga of the Thunder (only offered when attacked), White Hole (only on
     Dark Hole), Fake Trap.
   - One-sided: Minor Goblin Official, Introduction to Gallantry, Heavy Slump, Penalty Game! (skipping their draw),
     Success Probability 0% (while their Extra Deck has Fusions), "A" Cell Breeding Device, Corruption Cell "A", "A" Cell
     Incubator, Ojamagic (its search fires when it goes to the Graveyard), Eternal Dread (only on the bot's own Clock
     Tower Prison).
   - Knowledge for YGO-184's memory of their hand: Pikeru's Second Sight, The Inexperienced Spy.
   - Draws and plus cards (rule 8): Gladiator Beast's Respite, Gladiator's Return, Fifth Hope, Convert Contact, Good
     Goblin Housekeeping, Rare Value, Crystal Blessing, Pharaoh's Treasure (on the best card the bot has in the
     Graveyard).
2. **Archetype supports, placed whenever, never over the bot's own Field Spell** (tier 3's support kind), 27: Neo Space,
   Skyscraper, Skyscraper 2 - Hero City, Shien's Castle of Mist, Otherworld - The "A" Zone (Field Spells); Swift Samurai
   Storm!, Swiftstrike Armor, Spiral Spear Strike, Mokey Mokey Smackdown, Dark World Grimoire, Human-Wave Tactics, Cyber
   Summon Blaster, Natural Disaster, Pyramid of Light, Crystal Tree (sent for its Crystal Beasts at 2 counters or more),
   Pitch-Black Power Stone (moving its counters to the bot's own cards), Recycle, "7", Destiny Board, The First
   Sarcophagus, Marshmallon Glasses (with Marshmallon up), Battle-Scarred (on the bot's Archfiend), Soul Devouring Bamboo
   Sword (on its Bamboo Sword monster); with a check (*new*): Life Absorbing Machine and Spell Economics only when the
   bot's deck list pays LP, Toon World (1000 LP) only with a Toon to summon and LP out of lethal range, Spiritual Energy
   Settle Machine only with a Spirit monster up and a hand card worth less than it each End Phase.
3. **Locks, only when they cost the opponent more** (tier 3's counted locks), 22:
   - By counts of each side's cards (the bot's deck list, the opponent's shown cards): Bubble Crash and Spatial
     Collapse (the cards each side loses), Narrow Pass (summons), Timidity (Set Spells and Traps; also chained to their
     removal aimed at a Set card), Talisman of Spell Sealing and Talisman of Trap Sealing (Spells / Traps), Greed (effect
     draws), Morale Boost (equips), Degenerate Circuit (bounces, its 500 a turn counted), Venom Swamp (non-Venom monsters),
     Soul Demolition and Transmigration Break (Graveyard use; Transmigration Break chained to their Graveyard-to-Deck
     card), Dragon Capture Jar (face-up Dragons).
   - The Regulation of Tribe: declares the Type of their best attacker, kept while the Standby Tribute is worth less
     than the attacks it stops.
   - Non Aggression Area: at the bot's Standby Phase, when stopping their summons for a turn wins the bot the game or a
     clear field (their field empty, the bot's attackers up), discarding its least useful card.
   - Using what the bot knows of their hand (YGO-184): Abyssal Designator names the Type and Attribute of a known monster
     in their hand (LP out of lethal range); The Eye of Truth and Respect Play only while the bot holds a card that uses a
     known hand (Mind Crush, D.D. Designator, Great Phantom Thief, Prohibition, Abyssal Designator) (*new*).
   - Negation on activation: Metal Detector, Mystic Probe, World Suppression only on the opponent's card, when their
     Continuous / Field cards outweigh the bot's; Judgment of the Pharaoh (half its LP) as expensive negation (rule 16).
4. **Position and attack stoppers, battle responses** (tier 3's swing test), 14: Shadow of Eyes (on their Set monster
   the bot's attackers can then destroy); Mesmeric Control (when their Defense
   Position monsters would turn and attack); Defensive Tactics on an attack that costs the bot a monster or 1000 or more;
   D - Shield, Ninjitsu Art of Decoy, Charm of Shabti and Hero Ring on an attack that would destroy the bot's monster;
   Jam Defender when Revival Jam takes the hit for a worse loss; Toon Defense when the direct damage is less than the
   battle would cost; Cybernetic Hidden Technology when the attacker is worth more than the Cyber Dragon sent; Dramatic
   Rescue as a dodge (rule 22); Pikeru's Circle of Enchantment on effect damage that is lethal or 2000 or more (like
   Rainbow Life); Reverse Trap as a battle trick, chained to their ATK change when that flips a battle (rule 7); Prepare
   to Strike Back only when every coin outcome costs the bot nothing (its attack-position monsters outclass theirs),
   else a bluff Set.
5. **Battle tricks and attack boosts** (rule 7: only when it flips a battle or wins one, the cost counted), 22:
   Amazoness Spellcaster, Breakthrough!, Checkmate, Combination Attack, Feather Shot, Dreadscythe Harvester and The
   Little Swordsman of Aile (their Tribute the cost), Winged Minion (on the bot's own Fiend), Kaminote Blow, Triangle
   Power (when the battles won are worth more than the Level 1s destroyed at the End Phase), Power Capsule (Victory
   Viper's effects), Goddess of Whim (only when the doubled ATK wins a battle and the halved one loses none it would
   fight), Kiryu and Dark Scorpion Combination (the direct attacks: when they deal more than normal attacks would, or
   are lethal), Super Robolady / Super Roboyarou (switching to the one that wins this turn's battles), Rainbow Dragon
   (its ATK effect as a trick; its shuffle as a board wipe when the opponent's field is worth more, like rule 1), Rainbow
   Dark Dragon (when the gain wins a battle, the revival targets lost counted); the Union monsters (Second Goblin,
   Protective Soul Ailin) equipped to their partner when it holds the field; 8-Claws Scorpion and Giant Axe Mummy turn
   face-down in Main Phase 2, like Golem Sentry.
6. **Summon cards, by the summon rule** (rule 19 / YGO-145 group 4: the best monster it brings, used when it wins a
   battle or holds the field), 80:
   - Archetype summons: A Deal with Dark Ruler, Ancient Lamp, Attack Reflector Unit, Beast Soul Swap, Big Wave Small
     Wave, Black Dragon's Chick, Bubble Shuffle, Chrysalis Chicky, Chrysalis Dolphin, Chrysalis Larva, Chrysalis Mole,
     Chrysalis Pantail, Chrysalis Pinny, Cocoon Rebirth, Common Soul, Contact, Contact Out, Contract with Exodia, Crystal
     Beacon, Crystal Promise, D - Spirit, Dimension Distortion, Elegant Egotist, Hand of Nephthys, Hero Flash!!, Insect
     Imitation, Kaibaman, Level Up!, Machine Duplication, Magnet Circle LV2, Multiplication of Ants, Mustering of the Dark
     Scorpions, NEX, Paladin of White Dragon, Phantasmal Martyrs, Release Restraint, Revoke Fusion (its End Phase loss
     counted: for a Tribute or an attack this turn), Sage's Stone, Summon Cloud, Test Tiger, The League of Uniform
     Nomenclature, Inferno Reckless Summon (when the bot's copies outnumber what the opponent's best monster brings
     them), Transcendent Wings, Ultra Evolution Pill, Ninjitsu Art of Transformation, Crop Circles (only when the
     deck holds the Alien it fetches), Fake Hero (only for a Tribute this turn), Formation Union, Roll Out!.
   - Revival: Miraculous Descent, Release from Stone (revival rule 9).
   - Enablers, only when they make a summon possible this turn (like Double Summon): Big Evolution Pill, Ancient Gear
     Factory, Chain Summoning, Super Double Summon.
   - Fusions: Cyberdark Impact!, Miracle Fusion, Vehicroid Connection Zone.
   - Ritual spells (the summon rule with the Tributes counted, as Earth Chant): Black Illusion Ritual, Black Luster
     Ritual, Black Magic Ritual, Commencement Dance, Contract with the Dark Master, Curse of the Masked Beast, Doriado's
     Blessing, Emblem of the Awakening, End of the World, Final Ritual of the Ancients, Fortress Whale's Oath, Garma
     Sword Oath, Hamburger Recipe, Incandescent Ordeal, Javelin Beetle Pact, Novox's Prayer, Revival of Dokurorider,
     Shinato's Ark, Synthesis Spell, Turtle Oath, White Dragon Ritual, Zera Ritual.
7. **Effects with a sacrifice, by their family rule** (tier 3's group 7), 23: removal with a cost of the bot's own
   (Blaze Accelerator, Tri-Blaze Accelerator: the Pyro discard and the lost attacks counted; Rain Storm: the ATK lost;
   Two-Pronged Attack: two of the bot's monsters worth less than theirs; Tail Swipe as bounce; "A" Cell Scatter Burst:
   the Alien destroyed; Fog Control); Wild Fire as a board wipe on the net change (rule 1); Brainwashing Beam as a steal
   (rule 10); Ruthless Denial when the monster sent is worth less than a card (a Token, or one about to be lost); Type
   Zero Magic Crusher as burn (only lethal, or discarding a dead Spell); Primal Seed and Return of the Doomed as
   recovery (the discard counted); the Graveyard fillers only when the bot's deck uses the Graveyard (revival, Dark
   World): Fine and The Cheerful Coffin (discarding the cards worth least, or that gain from it), Next to be Lost, Snake
   Rain (only with a Snake Deity in the deck); shuffling back like Magical Mallet, when the bot's deck is low or the
   cards return to a searcher: Ray of Hope, The Graveyard in the Fourth Dimension, Volcanic Recharge, Fairy Guardian;
   Crystal Beast Cobalt Eagle on a Crystal Beast about to be lost; Counter Gem when it brings 3 or more Crystal Beasts
   and the bot can use them this turn.
8. **Cards with a narrow use**, 16. Each gets the one moment it helps:
   - Archfiend's Oath: only while the bot's deck top is face-up (Convulsion of Nature), naming it (YGO-184).
   - Card Shuffle: shuffling a face-up deck top that helps the other side away (theirs, or the bot's own dead card).
   - Counter Cleaner, Exhausting Spell: when the counters removed are more of the opponent's (A-Counters on the bot's
     monsters, their Spell Counters).
   - Pyro Clock of Destiny: on the bot's own countdown (Destiny Board, The First Sarcophagus, Final Countdown) or to end
     the opponent's turn-limited lock early.
   - Solomon's Lawbook: on a turn the bot's Standby Phase costs it (Desrook, Degenerate Circuit, The Regulation of Tribe).
   - Life Equalizer: only offered at 8000 apart; when the bot is the one behind.
   - Self-Destruct Button: desperation only, like Reversal Quiz (the bot loses next turn otherwise); a draw beats a loss.
   - Super Rejuvenation, Lucky Cloud: when their condition already holds this turn (Dragons discarded or Tributed; two
     same-name Cloudians summoned).
   - Remove Brainwashing: when the opponent controls more of the bot's monsters than the bot of theirs (worth counted).
   - Gift Card, Dark Cure: only with the bot's Bad Reaction to Simochi up (3000 burn / burn on their summons).
   - Boss Rush: with a B.E.S. deck, after the bot's Normal Summon is spent for good.
   - Bubble Illusion: when the bot holds a Trap in hand that a rule would play this turn.
   - D. Tribe: when it makes a Dragon card of the bot's work this turn (Dragon's Mirror, Stamping Destruction...).
9. **Set, never activated**, 19:
   - Their effect fires when they're destroyed while Set (activating them wastes it): Statue of the Wicked, Dark Coffin,
     Kozaky's Self-Destruct Button, Hero Medal, Spell Calling, Wonder Garage (*new*: these are only Set).
   - Bluffs (their effect gives the bot nothing or hurts it): Arsenal Robber, Enervating Mist, Hieroglyph Lithograph,
     Jade Insect Whistle, Pot of Generosity, Destruction of Destiny (damage to the bot), Destructive Draw (3000 if it
     leaves), Judgment of the Desert, Spirit Elimination, The Mask of Remnants (it shuffles itself into the Deck), Spell
     Chronicle (the whole hand as its cost), An Unfortunate Report (it gives the opponent a second Battle Phase),
     Senet Switch (moving its own monsters between zones does nothing for the bot). Set in Main Phase 2 when a zone is free and nothing
     better is Set, as in tier 2.
10. **Never offered, no rule needed**, 6: Spirit Message "I", Spirit Message "N", Spirit Message "A", Spirit Message
    "L", The Second Sarcophagus, The Third Sarcophagus (only Destiny Board / The First Sarcophagus place them; the
    engine never offers them).

Untagged cards (75 here) get tagged as in YGO-181.

## Build notes (YGO-185)

All 268 cards are in one table in `CoverageTier1`, which `CoverageRules` hands every tier 1 card to (but the "whenever"
ones, which keep the generic play). The coverage report now has **no card left on the fallback**: every one of the
1335 cards with an effect the bot activates is judged by a rule. Technical calls made while building, to revisit if
play looks wrong:

- **Kinds:** the groups reuse the existing ones (`SUPPORT`, `LOCK`, `POSITION_STOP`, `BOOST`, `SUMMON_SPELL`,
  `SACRIFICE`, `NARROW`, `BLUFF`). Group 10 is a new kind, `NOT_OFFERED`, so the report doesn't call those six cards
  "never, unless a deck plan uses it". Eternal Dread is listed in group 1 but built as `NARROW`, for its check on the
  bot's own Clock Tower Prison.
- **Set only:** the Traps that fire when destroyed while Set (Statue of the Wicked...) are `BLUFF`: Set like any Trap,
  never activated. Spell Calling is Set by the bluff Set as the turn ends.
- **Archetypes:** most of these cards are only offered when their archetype is there (Crystal Beacon with two Crystal
  Beasts in the Spell & Trap Zone, the Chrysalis monsters with Neo Space), so the verdicts weigh what they bring, not
  whether they can be played. A monster named on the card (Kaibaman's Blue-Eyes, Sage's Stone's Dark Magician) counts
  its printed ATK, and only while it's in hand or still in the deck; one fetched from the deck is the best that fits of
  what the deck holds (below); the Neo-Spacians their own small ATK, so the Chrysalis cards are rarely worth it. Without
  the archetype codes in the card data, an archetype is read from the name ("Crystal Beast", "Harpie Lady", "Elemental
  HERO", "Alien", "Ninja").
- **Rituals:** the Ritual Monster in hand by the summon rule, a card per 4 Levels of Tributes plus the spell.
- **Abyssal Designator** declares the Type and Attribute of the best monster the bot knows is in their hand
  (YGO-184's memory): the verdict plans them, `GenericBot` answers the two declaration prompts with them.
- **Hand knowledge:** The Eye of Truth and Respect Play count as using it when the bot holds Mind Crush, D.D.
  Designator, Great Phantom Thief, Prohibition or Abyssal Designator.
- **Simplified, for now:** Counter Gem counts the monsters in its Graveyard (the bot can't tell a Crystal Beast);
  Remove Brainwashing answers their steal on the chain; Metal Detector, Mystic Probe and World Suppression negate any
  card of theirs they're offered against; Judgment of the Pharaoh only when the bot's attacks are lethal this turn.
- **Tags:** none changed. The table works by passcode, so the 75 untagged cards are covered as they are.
- **The bot knows its own deck** (Theo, 2026-12-14: a player knows their decklist, never its order). Each bot is handed
  its Main Deck as the duel starts (`Bot.knowDeck`, from the spec, in Bot Duels, simulations and the search bot's
  tries), and `Memory.deckLeft` is what the deck still holds: the decklist less every card of its own it can see in
  hand, on the field, in the Graveyard and banished (a card banished face-down, or one the opponent took, it can't
  place). Used by every card that brings a monster from the deck: Crystal Beacon, Elegant Egotist, Hero Flash!!,
  Insect Imitation, Ninjitsu Art of Transformation (the Tribute and the monster chosen together), Crop Circles (now
  played, on a monster of the Level of an Alien the deck holds), A Deal with Dark Ruler, Sage's Stone, Paladin of White
  Dragon and Hand of Nephthys (only while what they name is left), Snake Rain (a Snake Deity in the decklist), Next to
  be Lost (a copy left); and from earlier tiers Lonefire Blossom (the best Plant left), Miracle Jurassic Egg, Last Will
  (the best of 1500 or less), Monster Gate and Reasoning (the average of the deck's monsters, as they turn over the
  deck). A bot not told its deck (unit tests) keeps the old guess, a Level 4 of 1500 ATK.

Tests: `CoverageTier1Test` (one or more per group, the Set-only Trap, the bluff Set, Abyssal Designator's declaration,
what the deck holds and a deck summon that depends on it).
Smoke test: two 40-card decks of these cards played 60 duels against each other with no refused answers or script
errors (the first run found Abyssal Designator's declarations answered with 0, now fixed). Against gauntlet-player-10
(200 paired duels each, same seeds), before and after: the first deck (Kaibaman, battle tricks, locks, bluffs) 4.0% to
8.0%; the second (summons, stoppers, hand knowledge) 29.0% to 37.0%.

## From Theo's March 2008 league decks (YGO-195)

Theo added four league decks (Harpies, Zombies, Legendary Ocean, Crystal Beasts; `duel-service/src/spike/decks/`).
Every card was already judged by a rule, and 10,400 bot duels (each against the five plan decks and each other, 400
paired) gave no refused answers or script errors. The branch-point test (200 duels each) found the search right 78% of
the decisive branch points on Harpies, 67% on Legendary Ocean, 78% on Crystal Beasts, 53% on Zombies. Two patterns
appeared in more than one deck; Theo agreed 2026-12-15 to make them general rules.

**Don't discard a card to search for one the bot already has.** A search whose cost discards the card itself, for a
card named by passcode, isn't used when that card is already in the bot's hand or on its field (the opponent's copy
doesn't count). Harpie Queen fetched a second Harpies' Hunting Ground and Warrior of Atlantis a second A Legendary Ocean
while the summon won (search right 58 to 17 and 20 to 7). `CardRules.searchesWhatsHeld`, checked in rule 8 and, for a
monster's effect from the hand (which no rule family claims), before the fallback uses it.

**A monster about to be summoned counts the field's boosts.** Off the field a monster was judged by printed ATK, so
Cyber Harpie Lady (1800, 2000 under Hunting Ground) looked outclassed by a 1900 and was Set where summoning her won;
Hydrogeddon the same under A Legendary Ocean. Now the summon rules add the boosts of face-up cards on either side that
reach the bot's monsters (`GenericBot.fieldBoost`): only those the tags fully describe (side, and a race, an attribute
or every monster) and that don't depend on a condition, so Necrovalley's Gravekeeper's-only boost isn't counted for
others. The tag reader now records a continuous boost's side and target (`Mountain`: `race:DRAGON|WINGEDBEAST|THUNDER`,
both sides) and a fixed search's card (`Duel.GetFirstMatchingCard`, `IsOriginalCode`). Filters naming several races or
attributes (`race:WARRIOR|SPELLCASTER`) were never read before and let every monster through; they're read now (7 cards).

Measured (same seeds, 400 paired duels, before and after): Harpies +3 to +6 points against every deck (Fiends 39.0% to
45.0%, Zombies 38.0% to 44.3%), Legendary Ocean +2 to +4 against most (Fiends 51.7% to 56.0%, Zombies 53.3% to
57.5%); Zombies and Crystal Beasts, with no boosting Field Spell, unchanged. Branch-point rerun: Warrior of Atlantis's
search gone (net +13 to 0), Set Hydrogeddon +9 to +2, Set Cyber Harpie Lady +7 to +2. Harpie Queen's search still nets
+22 (from +41), now where Hunting Ground isn't held: whether to search or summon then is a Harpies plan question, with
Hunter Owl's Set (its ATK grows with the other face-up WIND monsters) and summoning before activating Hunting Ground.

The numbers are from the decks as first sent; Theo then edited two (Zombies: a Vampire Lord for a Ryu Kokki, Call of
the Mummy and Spellbinding Circle for 2 Card of Safe Return; Legendary Ocean without Ocean Dragon Lord - Neo-Daedalus).
The edited lists play cleanly too (1,200 duels, no refused answers or script errors).

Tests: `BotDecks2008Test`.

## Equips that count the field (YGO-197)

The branch-point test on the Zombies and Legendary Ocean decks found the bot never equipping United We Stand or Mage
Power (search right 15 to 5 and 10 to 1 on "battle -> equip"): their tags say only that the boost varies, so the equip
rules passed them as "an equip the rules don't value yet". Now `CardRules.countedEquip` works it out from the board and
the equip rules (5 and 6) judge it like a fixed boost:

| Equip | Boost |
|---|---|
| Mage Power | 500 x the Spells and Traps the bot controls, the Field Spell and Mage Power itself included |
| United We Stand | 800 x the face-up monsters the bot controls |

Not done: the summon rules' "an equip still to come this turn" (`GenericBot.equipBoost`) still counts these two as 0.

## Negated filters in the tags (YGO-198)

The tag reader matched a check in a script's filter whether or not it was negated, so `not c:IsAttackPos()` (Shield
Crush: a Defense Position monster) was tagged `attack`, and `not c:IsCode(id)` ("another card than this one", 10
Gladiator Beasts, Night Assailant) `code:id`. Now a negated position or face check is read as its opposite and any
other negated check is dropped (`card_tags.py` `without_negations`), except in a guard clause (`if not c:IsX() then
return false end`, Level Up!), where the check is a requirement. 18 cards' tags changed, all checked by hand: Shield
Crush now `defense`; the Gladiator Beasts, Night Assailant, Burst Return and Blazewing Butterfly lose a wrong `code:`
filter; Recycle, Cloudian - Eye of the Typhoon and Destiny HERO - Dreadmaster a wrong `monster` or `set:` filter.

## The tag audit (YGO-199)

Shield Crush's wrong tag (YGO-198) was found only because a deck played it. The audit finds such misreads across the
whole pool, in three passes:

1. **The engine as judge** (`./gradlew :duel-service:tagAudit`, report in `pools/tag-audit.md`; `TagAudit`). Every
   tagged card with a targeting effect the bot starts itself is activated in the real core on boards that hold
   monsters of every Type and Attribute in the pool's Normal Monsters, in every position, plus Set and face-up Spells
   and Traps, a Field Spell and cards in both Graveyards and banished. The cards the engine offers as targets are
   compared with what the tag admits on the same board. On the 2008 pool: 301 cards, 146 reach their target prompt,
   15 differ, each for a known reason (below). `TagAuditEngineTest` reruns it (5 seconds) and fails on any new
   difference, and on a wrong tag for the cards that were misread before (Shield Crush, Book of Moon, Block Attack...).
2. **What the reader skips** (`pools/tag-reader-gaps.md`, written by `card_tags.py`): every check in a target filter
   that the reader neither turns into a tag nor knows to be harmless, and the constructs it reads only partly
   (`not`, `~=`, guard clauses). Mostly numbers from the duel, which a tag can't hold.
3. **The card text** (`card_tags.py`, in `pools/tags-review.md` as `text:` reasons): a tag filter the card text never
   mentions (a race, an Attribute, face-down, a position), or a word in the text's "target N ..." clause (face-up,
   face-down, Attack or Defense Position) no target tag has. Shield Crush's old tag fails it.

What the audit changed in the reader (`card_tags.py`) and the matcher (`Values.passes`):

- **`or` between checks** was read as `and`: De-Spell's `c:IsFacedown() or c:IsSpell()` became "face-down and a
  Spell". Now only what every alternative requires is kept, both for a filter that is `a or b` and for a bracketed
  `(a or b)` inside one; guard clauses are read as before.
- **Checks it didn't know**: `IsPosition(POS_...)` (Block Attack, B.E.S. Crystal Core: face-up Attack Position),
  `IsCanTurnSet` (Book of Moon: face-up), `IsCanBeSpecialSummoned` (220 revival cards: a monster), `IsType(TYPE_NORMAL)`,
  `HasNonZeroAttack`, `IsContinuousSpellTrap` / `IsContinuousSpell` / `IsContinuousTrap` (Mei-Kou, Nubian Guard),
  `IsType(TYPE_FUSION)` (De-Fusion, Anti-Fusion Device), and `aux.AND(...)` (Spiritualism). New matcher words:
  `normal`, `continuous`, `fusion`.
- **Numbers from the duel**: `IsAttackAbove(atk)` (Cyber Laser Dragon) was tagged `atk>=atk`; a value filter now needs
  a plain number.
- **Graveyard revivals** (`aux.SpElimFilter`) were tagged zone `grave+monster`; now `grave`.
- **Targets in two places** were tagged by the first only (below).
- The `monster` filter now admits an unknown card outside the Spell & Trap Zone (a face-down card in the Graveyard
  is still a monster to a revival).

The 10 differences left (`TagAuditEngineTest.KNOWN`): a comparison with this duel's numbers (A Rival Appears!, Armed
Dragon LV5, Cyber Laser Dragon, Double Attack, Thunder Giant), the cost chosen from more cards than the target (Tempest,
Gift of the Martyr), and what the matcher can't say (archetypes: Cobalt Eagle; Tornado's Field Zone; De-Spell's "a
Spell, or face-down"). 155 cards never reach their target prompt on the audit's boards (they need a Fusion, counters,
a monster sent this turn...); passes 2 and 3 cover them. `theOtherTaggedPoolsToo` audits every other pool once it's
tagged (the 2017 pool since YGO-200).

### Targets in two places

Mystic Box targets one of the opponent's monsters (destroyed) and one of yours (given to them). The tags held only
the first, so the bot read it as Fissure; Two-Pronged Attack, Different Dimension Gate and Offering to the Snake Deity
held only the own-side half, and read as pure self-harm. Theo, 2026-12-16: fix them, and keep supporting such effects
as the pools grow.

- **The tags**: an effect's further targets are its `also` list, each with its own actions, side, zone, count and
  filter (`CardTags.Target`). `card_tags.py` writes it from the script: one group per `Duel.SelectTarget`, its action
  from the selection hint the player sees (`HINTMSG_DESTROY`, `_CONTROL`, `_REMOVE`, `_SPSUMMON`...). The effect's own
  side and zone are its main target's: the first, unless that one only costs the player their own cards and another
  reaches the opponent's (Two-Pronged Attack: one of theirs, and two of yours as the price). Selections in different
  `if`/`else` branches are modes, not targets (Orca, Formation Union): the first is kept and the card listed for review;
  a group with no hint gets the effect's actions and is listed too.
- **The rules**: `CardRules.further` weighs the further targets for removal and revival: the bot's own cards they
  cost (the cheapest that qualify, as the bot picks them), a monster it gives away counted twice (it loses it, they
  gain it), more of the opponent's cards taken, a Graveyard banish worth a quarter card (Book of Life). The steal rule
  reads an own-side control target as a swap (Interdimensional Warp), like Creature Swap. So Mystic Box trades an 800
  for a 3500 but not a 2400 for an 1800, and Two-Pronged Attack's three cards go for a boss only.
- **The guards**: the tag audit judges each further target's prompt against the engine;
  `FurtherTargetsTest.everyCardWithFurtherTargetsIsWeighedByARuleThatCountsThem` fails when a newly tagged card's
  further targets land in a family whose rule ignores them, until a rule counts them or a reason is written down
  (Bubble Shuffle, Tailor of the Fickle: the fallback plays them).

## The 2017 pool's tags (YGO-200)

`card_tags.py` now tags both pools: 7,887 cards. The 2008 cards' tags and the next-turn baseline (1900) didn't move
with it, and the 2008 bots' win rates are the same (1,000 paired duels each: Crystal Beasts v Monarchs 31.6% before,
32.2% after; Harpies v Zombies and Ocean v Fiends identical). The tag audit (YGO-199) checked the 2017 tags against the
engine (`pools/tag-audit-2017.md`: 1,410 targeting cards, 414 reached, 25 differences left, each explained in
`TagAuditEngineTest.KNOWN`); what it found was fixed in the reader for both pools:

- **Archetypes.** `set:` filters were never checked (the matcher let every card through: Cobalt Eagle in 2008, 20
  cards in 2017). Each pool card's row now lists its archetypes (`sets`, from its set codes in the card database and
  the scripts' archetype list, sub-archetypes by the engine's rule), and `set:SET_X|SET_Y` filters are matched
  against them. `code:` filters are matched too, with `CARD_X` names and `id` (the card itself) resolved.
- **Equip Spells' monsters.** `aux.AddEquipProcedure`'s filter (Wattcube: a Thunder monster; Sword of the Soul-Eater:
  a Level 3 or lower Normal Monster) is the card's `equipFilter`; the equip rule only places an Equip Spell on a
  monster it fits. 112 Equip Spells have one; 18 the reader can't follow are on the review list.
- **Checks it didn't read**: `Card.IsPosition` and the like passed with SelectTarget's extra argument (D2 Shield's
  face-up Defense Position); comparisons written out with a plain number (Level Eater's `c:GetLevel()>=5`, only in a
  filter without `if`); `IsAttributeExcept` / `IsRaceExcept` (Evilswarm Golem, not DARK); Tuner, Synchro, Xyz,
  Pendulum, Ritual, Effect; `IsNegatable` (no vanilla Normal Monsters); `HasNonZeroDefense` (DEF 1 or more).
- **Variables** in race, Attribute and archetype filters (Genex Ally Duradark's `IsAttribute(att)`) are dropped like
  numbers from the duel.
- **The Field Zone.** `LOCATION_STZONE` and `c:GetSequence()<5` (Tornado) mean the Spell & Trap Zones without the
  Field Zone: the `stzone` filter.
- **Guard clauses** are read case by case: `if not A or not B then return false` (or `if not (A and B)`) requires A
  and B; `if X then return false` requires X's opposite where it has one (Metalfoes Silverd's `if c:IsFacedown()`:
  face-up, before tagged face-down), else nothing; other `if` blocks say nothing; then what the last return requires,
  or what every return requires when they all sit in branches (Blind Destruction).
- **Targets in two places**: the main group is also the one reaching any card when the first only costs the player
  their own (Diamond Dire Wolf), or the revival such a cost pays for (Baxia, Circle of the Fire Kings).

Still open for the 2017 card rules (bots-2017-card-rules): 1,463 cards the bot leaves to the fallback (148 untagged:
`pools/rule-coverage.md`), 19 cards with targets in two places no rule weighs yet (`FurtherTargetsTest.NOT_COUNTED`),
and 1,357 cards on the review list.

## Hand disruption and Tribute flip monsters (YGO-208)

From the card-power run's "drawn but never played" list (`docs/card-power.md`), the two gaps Theo picked first
(2026-12-16):

- **Hand disruption** (rule 3's removal, the opponent's hand). The removal rule counted only the field, so The
  Forceful Sentry, Delinquent Duo and Confiscation always found "nothing to hit". Now each card taken from their hand
  is worth a card, and a card the bot picks after seeing the hand (Sentry, Confiscation) half a card more
  (`CardRules.HAND_PICK`: it takes their best), plus a card for the disruption itself (`CardRules.DISRUPTION`: the
  plan it breaks, the hand it shows; Theo: Delinquent Duo and Confiscation "should be played most of the time because
  of their intangible disruption value"); against the usual cost (the card itself, LP at rule 13's price). Not with
  an empty hand, nor when the LP cost would leave the bot in lethal range (rule 13's safety limit). Card Destruction and Dragged Down into the Grave give both players cards back, so they gain
  nothing by themselves and stay unplayed. The tags took "look at the hand" for the whole hand: Sentry and
  Confiscation now take 1 card the player chooses, Delinquent Duo 2 (`pools/tag-overrides.jsonl`).
- **Flip monsters that need a Tribute** (rule 18 with rule 19). Rule 18 Sets flip monsters rather than summon them,
  but only monsters needing no Tribute were ever Set, so Hade-Hane, Nobleman-Eater Bug and Guardian Sphinx never
  reached the field. Now one is Set when what its flip would take from the opponent's field as it stands (rule 1's
  worth of the monsters it bounces or destroys) beats its Tributes, the cheapest by rule 19.

Measured with `whyNotPlayed` (200 duels a card), played in the duels they're offered: The Forceful Sentry 100%,
Confiscation 94%, Delinquent Duo 85% (all 0% before); Hade-Hane 18%, Guardian Sphinx 25%, Nobleman-Eater Bug 36% (all
about 0% before; the rest are prompts where the opponent has no monster to hit).

## Main Phase tricks and equips that don't add ATK (YGO-209)

The next two gaps from `docs/card-power.md` "Drawn but never played" (Theo, 2026-12-16: "start the Riryoku trick and
non-ATK equip fixes"):

- **Main Phase tricks** (rule 7's family, Normal Spells only). Rule 7 judges a trick when an attack is declared, where
  a Normal Spell can't be activated, so Riryoku and Wild Nature's Release were never weighed. In the bot's Main Phase
  1 they're now used when they let one of its attackers destroy a monster it couldn't (worth that monster less the
  card), or make the attacks lethal; Quick-Plays and Traps still wait for the battle. **Riryoku** halves an opponent's
  monster and gives the half to the bot's attacker (the halved monster in Attack Position fights at half, so it's
  often the one beaten); with their field empty it moves half of a monster that won't attack onto one that will, when
  that's lethal. Its two targets are chosen together, then the one to halve. **Wild Nature's Release** (a Beast or
  Beast-Warrior gains its DEF, and is destroyed at the End Phase) also costs that monster's value. A fixed "+ATK until
  end of turn" Normal Spell is judged the same way.
- **Equips that don't add ATK**, by what they do:
  - *Battle protection* (Mist Body, Heart of Clear Water): on the bot's most valuable face-up monster the opponent's
    strongest attacker would destroy; Main Phase 2, or Main Phase 1 when nothing of the bot's will attack (as rule 5's
    protection). Worth that monster less the card.
  - *DEF* (Horn of Light, Rod of Silence - Kay'est): on a face-up Defense Position monster it lifts above their
    strongest attacker, the same timing and worth.
  - *Piercing* (Fairy Meteor Crush): in Main Phase 1, on an attacker that beats a face-up Defense Position monster,
    worth the damage it adds plus half a card for later turns, less the card (so from about 500 damage); all when it's
    lethal.
  - *Nitro Unit*: in Main Phase 1, on the opponent's monster the bot destroys in battle this turn; worth its ATK
    (dealt to them) less the card.
  - *Germ Infection*: tagged as -300 ATK on a non-Machine (`pools/tag-overrides.jsonl`), so rule 6 places it like
    any weakener.
  - Not valued: Rainbow Veil, Amulet of Ambition, Necklace of Command, Phalanx Pike, Raregold Armor, Rod of the Mind's
    Eye, Scroll of Bewitchment (niche), Ring of Magnetism (weakens the bot's own monster).

Measured with `whyNotPlayed` (200 duels a card), played in the duels they're offered, all 0% before: Nitro Unit 41%,
Riryoku 35%, Germ Infection 23%, Fairy Meteor Crush 16%, Mist Body and Heart of Clear Water 11%, Horn of Light 5%,
Rod of Silence 2%, Wild Nature's Release 2%. The rest are boards where the card has nothing to do (the bot's monsters
Set face-down leave the DEF equips nothing to go on).

## Tribute burns and Tribute walls (YGO-210)

The last two gaps from `docs/card-power.md` "Drawn but never played" (Theo, 2026-12-16: "start the Tribute burn and
Tribute wall fixes"):

- **Tribute burns** (rule 11's Tribute burn: used when the damage beats the Tribute). Castle Gate (a Level 5 or lower
  monster's original ATK) and Linear Accelerator Cannon (half of any monster's) read as "no damage to deal", the tags
  having no amount. Now each of the bot's monsters is weighed as the Tribute: lethal with the cheapest Tribute that's
  enough, at any time; otherwise after the attacks (Main Phase 2), the trade with the best damage less the Tribute's
  value by rule 19 (and less the card for the Cannon). The bot then Tributes that monster. In practice Castle Gate fires
  on monsters worth less than their ATK (in Defense Position, spent flip monsters, tokens) and for lethal; the Cannon
  mostly for lethal. Soul of Fire and Thunder Crash are left out (see `docs/card-power.md`).
- **Tribute walls** (rule 25's wall, for monsters that need a Tribute). A monster that needs a Tribute was never Set,
  and its Tribute Summon is weighed by ATK, so Labyrinth Wall and Millennium Shield (0 ATK, 3000 DEF) never reached
  the field. Now one is Set with the cheapest Tribute when the opponent's attackers outclass the bot's board (rule 25's
  test), its DEF holds against their strongest attacker (or battle can't destroy it: Castle Gate), and it's worth more
  than the Tribute.

Measured with `whyNotPlayed` (200 duels a card), played in the duels they're offered: Castle Gate 29%, Labyrinth Wall
24%, Linear Accelerator Cannon 22%, Millennium Shield 20% (0 to 3% before).

## Cards played at a loss, and effect-led cards (YGO-217)

From the card-power rerun (YGO-211, `pools/card-power-2008.md`): cards the bots played whenever offered and lost by,
and the effect-led monsters `docs/card-power.md` left for later. Each was read from the engine's own script, which is
the card's current text (Theo, 2026-12-17: era-accurate texts aren't wanted). Theo's rules (2026-12-17):

- **Mystik Wok, Altar for Tribute** (LP for one of the bot's monsters; -17 and -15 points when drawn). Only when the LP
  keep the bot out of lethal range of the opponent's monsters (the cheapest monster that does it, after the bot's
  attacks if it has any), or when the monster is lost anyway: the opponent's chain link destroys or takes it, or their
  attack under way destroys it. Mystik Wok gains the higher of its monster's ATK and DEF; Altar for Tribute its original
  ATK. `CardPowerRules`, through the coverage rules (these were on the fallback).
- **Destruction Ring** (destroy one of the bot's face-up monsters; 1000 damage to each player; -17). Only when the 1000
  wins and the bot survives it, or for a monster lost anyway with the bot out of lethal range after the 1000. Judged
  there too, not by the burn rule, which saw only 1000 damage to deal.
- **Card of Sanctity** (banish every other card in the bot's hand and field, draw until it holds 2; -25). Only when it
  banishes a single card, never a monster on the field.
- **Grinder Golem** (goes to the opponent's field at 3000 ATK; the bot gets two 0 ATK Tokens and no Normal Summon that
  turn; -34). Only when the bot can take it straight back and keep it with a Spell in hand: Snatch Steal always;
  Creature Swap only when the Golem is their only monster (they choose what to give); a control-for-the-turn card
  (Change of Heart, Brain Control) only when the Golem's direct attack is lethal, since at the End Phase it goes back to
  face the Tokens. (Theo agreed "a steal in hand"; that a turn's control hands it back, and the swap's choice is
  theirs, came out of the engine test.)

The effect-led cards "drawn, hardly ever played", once their scripts were read:

- **Allure Queen LV7**: its equip-steal works only when Allure Queen LV5's effect Special Summons it; from the hand it
  is a 1500 for two Tributes. Rightly held; its tier is the re-rating's question, not the bot's.
- **Darkblaze Dragon** (1200/1000, two Tributes): Special Summoned from the Graveyard it doubles to 2400/2000. Kept in
  hand, rightly; the revival rule now weighs it at its doubled ATK (`CardRules.revivedAttack`).
- **Satellite Cannon** (Level 5, 0/0; battle can't destroy it with a Level 7 or lower monster): rule 25's Tribute wall
  now counts a monster battle can't destroy as holding back their strongest attacker, against what its protection
  covers (`pools/tag-overrides.jsonl`: `level<=7`). It is Set as a wall when their attackers outclass the bot. Its End
  Phase ATK gain needs it face-up, so a Set Cannon stays a wall.
- **Soul of Fire** (banish a Pyro from the Deck for half its ATK; the opponent draws 1; no attacks that turn): the
  damage now comes from the strongest Pyro the bot's decklist still holds (never the order). Lethal at any time;
  otherwise after the attacks, when the damage beats the card they draw (a Pyro over 2000 ATK). In decks without Pyros
  the engine never offers it.

Measured with `whyNotPlayed` (200 duels a card), played in the bot's Main Phase when offered: Grinder Golem 2% (95%
before: only with a steal in hand), Card of Sanctity 0% (97%: it would banish 4 to 6 cards), Mystik Wok, Altar for
Tribute and Destruction Ring 0% (91 to 92%: they wait for lethal range, a win or a monster lost anyway, which this tool
doesn't watch on the opponent's turn); Soul of Fire 19% (0.2%), Satellite Cannon 15% (2.3%). Darkblaze Dragon (2%)
and Allure Queen LV7 (7%) stay in hand, as decided. The engine tests (`CardPowerMisplaysEngineTest`) play the Golem
with Snatch Steal, and Mystik Wok's Tribute for its DEF.

## Extra Deck and Pendulum (YGO-220)

Theo, 2026-12-17: Synchro and Xyz Summons "pretty eager"; the Pendulum rules as proposed. `ExtraDeckRules`, tested
from set boards under Master Rule 3 in `ExtraDeckEngineTest`. Before this the bot took any Special Summon the engine
offered, at once: the first Synchro or Xyz in the list (Abyss Dweller over Utopia and Gem-Knight Pearl), every Scale
it could set, and a Pendulum Summon of the one cheapest monster.

- **Synchro and Xyz:** made when the monster is stronger (ATK) than each of the materials it would take, the least
  valuable that fit (for an Xyz, as many of its Rank's Level as its script's `Xyz.AddProcedure` asks, 2 when it doesn't
  say; for a Synchro, the cheapest Tuner and non-Tuners whose Levels add up). Of those offered, one that beats the
  opponent's strongest monster first, then the highest ATK. Card-specific material conditions aren't read; the engine
  only offers a summon there are materials for.
  - **For its effect (YGO-221):** a Synchro or Xyz that isn't stronger than its materials is still made when its
    removal effect (Ignition or Quick) would be used now and what it removes, plus the monster left, outweighs the
    materials that go into it (valued by their better stat). Castel is made from two 2000s to send Blue-Eyes back to
    the Deck, over Gem-Knight Pearl (2600), which loses to it. Battle first (rules 2-3): a monster one of the offered
    Synchros or Xyz beats in battle this turn needs no effect. The effect's gain is added to the choice's ATK, and
    the monster to beat is the next strongest when the effect removes the strongest.
- **An Xyz's material (YGO-221)** is a cost: 300 each (`Values.MATERIAL`, a fraction of a card: materials buy that
  monster's effects and nothing else), 500 more for the last one of a monster that loses something without it
  (`needsMaterial` in the tags: Utopia is destroyed when attacked, Tiras loses its protection). Every rule that prices
  a cost counts it (`CardRules.cost`). An effect no rule weighs keeps its materials (Abyss Dweller's, used just after
  its summon); Utopia's negation is judged like Negate Attack (rule 14).
- **Which effect is offered (YGO-221):** the engine names the card's text each activation uses (`aux.Stringid(id,N)`,
  the tags' `desc`), so a monster with two effects of one timing is judged by the one offered. Before, every option
  was judged as the card's first: Castel's "back to the Deck" was read as its "face-down", and never used. In the March
  2008 pool this changes 13 cards (Rainbow Dragon, Cyber Valley, Allure Queen, Mid Shield Gardna...), now each judged
  by the effect it's activating.
- **A both-sides wipe on a summon** (Black Rose Dragon's "you can destroy all cards on the field") is judged as the wipe
  it is (rules 1-4): only when the opponent loses more. Black Rose no longer wipes a board where only it would go.
- **Scales:** a Pendulum monster goes to a Scale only when the range lets the bot Pendulum Summon: with the other Scale
  set, one monster in range is enough; setting both, the pair has to bring one (YGO-275; two before: the Scales stay
  for the turns after), the pair that brings most, the weaker monsters on ties. A Pendulum monster the bot could summon that's stronger than all the range brings is summoned
  instead. Planning a pair uses printed Scales (Stargazer Magician reads 4 alone in a Pendulum Zone, its own effect).
- **Pendulum Summon:** when the Scales set bring something; every monster in range except a hand trap (Ghost Ogre &
  Snow Rabbit, Effect Veiler; read from the scripts since YGO-273, Maxx "C" and Droll & Lock Bird included), strongest
  first.
- **What the tags read for this (YGO-221):** `detach:N` costs (`Cost.DetachFromSelf`, `RemoveOverlayCard` in a cost
  function, the parts of `Cost.AND`; the 235 `?Cost.DetachFromSelf` are gone), `desc` on cards with more than one
  effect, `needsMaterial` on an Xyz whose condition checks `GetOverlayCount()` (35 cards), and functions written in
  place (`SetOperation(function() Duel.NegateAttack() end)`: Utopia's negation had no tag). The last for Xyz Monsters
  only: on other cards it adds effects to 2008 cards (Call of the Haunted's "destroy it when the monster leaves"),
  left to the 2017 tag reader. 57 Xyz still have a material effect the tags drop (no action the reader knows: Abyss
  Dweller's, Number 101's); they keep their materials.

## Summoning toward a Synchro or Xyz (YGO-272)

Theo, 2026-12-27: before this the bot made a Synchro or Xyz only when the engine happened to offer one; it never
summoned a monster to make one. Now it looks one summon ahead. `ExtraDeckRules.setup`, `GenericBot.reserveMaterials`,
tested from set boards in `ExtraDeckEngineTest` and in `MaterialValueTest`.

- **The summon:** when Normal Summoning a monster from hand (without a Tribute) completes a Synchro or Xyz in the bot's
  own Extra Deck with its face-up monsters, and that monster passes the test above (stronger than each material, or
  its removal effect worth them), the bot summons that monster, over its strongest summon; the Synchro or Xyz is made
  at the next prompt by the rule above. Theo: "Truthfully it depends on the deck, and deck lists will probably have
  tailored instructions. In this case, let's go with yes": a deck's game plan, asked first, can say otherwise.
  - **Which:** the best Synchro or Xyz by the rule above's order, then the weakest monster that completes it (Theo),
    so the stronger ones stay in hand.
  - **Except** when a plain summon wins the duel this turn and the Synchro or Xyz wouldn't.
  - **What's read:** each Extra Deck monster's procedure in its script: an Xyz's Rank and material count, a Synchro's
    Level, its Tuner and its non-Tuners (how many). Filters by Type, Attribute or Race are read
    (`aux.FilterBoolFunctionEx(Card.IsRace,RACE_DRAGON)`); one by archetype, a card's own function or an alternative
    procedure isn't, and that monster isn't planned for (the engine might not offer it). Tokens are never an Xyz's
    material.
  - **Not yet:** two turns ahead (a lone Level 4 now for a second one next turn), and summons that bring a second
    monster (a Tuner that Special Summons from the Graveyard).
- **Materials kept (Theo: this turn only):** the monsters a Synchro or Xyz the bot can make this turn would use (now,
  or after the summon above) are worth that monster's ATK more as a Tribute, so a Tribute Summon or a cost paid first
  takes them last, and a cost that takes one is priced with the summon it loses.
- **A Pendulum monster is a cheap material (Theo):** half its value as a Tribute or material, since it goes to the
  Extra Deck face-up to be Pendulum Summoned again.
- **Measured:** 2,000 random-deck duels from the March 2017 pool, Master Rule 3, same seeds: Synchro Summons 192 to
  449, Xyz Summons 758 to 1,011; no crashes or refused answers either way.

## Hand traps (YGO-273)

Theo, 2026-12-27: before this a hand trap was used at the first chance the engine gave, on whatever came first, and a
hand trap could be summoned, Set, Tributed or discarded like any monster. `HandTraps`, `GenericBot.handTrapNow`, tested
in `HandTrapsTest` and from set boards in `HandTrapEngineTest`.

- **What's a hand trap:** read from the card's script: an optional quick effect or trigger whose range includes the
  hand and whose cost sends, discards or banishes the card itself (`Cost.SelfToGrave`, `Cost.SelfDiscard`, or a cost
  function of its own that does it, like Droll & Lock Bird's). The tags missed Maxx "C" and Droll, whose quick
  effects they don't describe. A monster with a trigger on its own summon is played on the field, so it isn't one
  (Aleister the Invoker searches when summoned). Revealing a card (Golden Ladybug) or Special Summoning itself (Battle
  Fader) isn't the cost asked for. In the March 2017 pool, 80 monsters, Kuriboh and Honest among them.
- **Kept in hand (Theo: "only to avoid lethal"):** never Normal Summoned or Set unless the opponent's monsters would
  deal lethal damage past the bot's field next turn; then it may be Set as a blocker like any monster. Not planned as a
  Synchro or Xyz material either (YGO-272's setup). Discarded last for a cost, and Tributed last for a Ritual from the
  hand.
- **Used on a play worth stopping:** never in the bot's own Main Phase of its own accord, and on the opponent's turn:
  - **Maxx "C" (Theo):** on the opponent's turn only, at the first chance after their first Special Summon of the
    turn, or chained to an effect of theirs that Special Summons.
  - **Effect Veiler (Theo: "on a play worth it"):** chained to their face-up monster's effect that removes the bot's
    cards, draws or searches, or Special Summons; that monster is the target. Not on a stat boost or an effect from
    the Graveyard.
  - **Droll & Lock Bird (Theo):** in their Main Phase, where it stops their further searches that turn; not in their
    End Phase, where it would do nothing.
  - **The rest** the rules don't weigh already (Ghost Ogre, D.D. Crow and the negating ones go by the removal and
    negation rules): only in answer to the opponent, to their chain link, summon or attack.
- **Measured:** 2,000 random-deck duels from the March 2017 pool, Master Rule 3, same seeds as YGO-272: no crashes or
  refused answers; Synchro Summons 449 to 439 and Xyz Summons 1,011 to 994, as hand traps no longer go to the field as
  materials.

## Pendulum effects (YGO-274)

2026-12-27. Theo left Pendulum play to the bot ("I don't know much about pendulums"), so these are general calls of
mine, made from how Pendulum decks are played. Before this, 36 Pendulum cards of the March 2017 pool were left to the
fallback, which used a Scale's own effect at once, before the Pendulum Summon. `ExtraDeckRules.leavesScales`,
`scaleEffectWaits`, `ownTarget` and `CardRules.toExtraDeck`, tested in `PendulumEffectsTest` and from set boards under
Master Rule 3 in `PendulumEffectsEngineTest`.

- **A Scale effect that takes Scales away waits for the Pendulum Summon.** One that destroys the bot's own cards (the
  Igknights destroy both Scales to add a FIRE Warrior; Lizardraw and Wisdom-Eye Magician destroy themselves; Luster
  Pendulum the other Scale; the Metalfoes a face-up card) or Special Summons the Scale itself (Performapal Whim Witch)
  waits while the Scales set bring something, or would once the other Scale in hand is set. Then it's used, as the
  fallback did. When the Scales bring nothing it doesn't wait: freeing the zone lets a better Scale in. The Igknights'
  effect used to come first and leave nothing to Pendulum Summon.
- **The Metalfoes destroy a Pendulum card.** Their effect destroys another face-up card the bot controls. It takes the
  other Scale first, then the weakest face-up Pendulum monster, both back to the Extra Deck. With neither there, it
  isn't used: it would destroy a monster or a Spell for good.
- **A destroyed Pendulum monster is lost at half its value**, the bot's own or the opponent's: destroyed or sent to the
  Graveyard from the field (a monster or a Scale), it goes to the Extra Deck face-up, to be Pendulum Summoned again (as
  a Tribute, YGO-272). Banished, or back to the hand or the Deck, it's gone like any card. This counts in what a removal
  takes from the opponent and what a wipe costs the bot.
- **The coverage report** (`pools/rule-coverage.md`) routes these Scale effects and the hand traps (YGO-273) to their
  rules: the 2017 pool's cards left to the fallback went from 1,462 to 1,430.
- **Not yet:** the Pendulum effects that stay in the fallback, used whenever offered (D/D stat boosts, Seal Eel's and
  Xiangke Magician's negations, Turn Toad, the searches from the Extra Deck); setting a Scale for next turn only;
  destroying a weak Scale on purpose to make room for a better one in hand. Board item `bots-2017-pendulum-rest`.
- **Measured:** 2,000 random-deck duels from the March 2017 pool, Master Rule 3, same seeds: no crashes or refused
  answers; random decks rarely Pendulum Summon (18 in both runs), so the engine tests are the check.

## Misplay sweep, March 2017 (YGO-275)

2026-12-27. What the bots still get wrong with Synchro, Xyz and Pendulum decks, found without a person playing. There
were no 2017 decks, so I built four 40-card decks from the March 2017 pool, now in `duel-service/src/spike/decks/2017/`
(Blackwings, HEROes, Igknights, Metalfoes; a subfolder, so the 2008 tools that take the whole folder don't pick them
up). `humanDuels` gained a bot-against-bot mode (`a=` `b=`) and `why=true`, which writes under each Main Phase what the
bot passed over and why. I read 36 duels, six per pairing, and the `why` reasons over all of them.

**Fine as it is:** Synchro Summons happen when they should (Armor Master, Brionac, Armed Wing, Scrap Dragon, Black-Winged
Dragon); Maxx "C" comes out on the opponent's Special Summons and Effect Veiler on a removal or a revival (YGO-273);
Metalfoes Fusion uses a hand trap as material only when nothing else fits; the Igknights Pendulum Summon before
destroying their Scales (YGO-274); attacks into a face-down monster with high DEF; long stalls between two weak boards
that end in a deck-out; Blackwing - Kalut the Moon Shadow kept in hand as a hand trap (YGO-273), even with nothing
else to summon, and discarded in battle for its ATK (five times in these duels).

**Fixed:**

- **A revival brings back an Extra Deck monster that was summoned properly.** Every Fusion, Synchro and Xyz monster
  was left out of revival targets, since one sent from the Extra Deck to the Graveyard can't be Special Summoned.
  So Monster Reborn and Call of the Haunted took Maxx "C" over Metalfoes Orichalc. `Memory` now records each monster
  that moved from the Extra Deck to the field (`summonedFromExtraDeck`), and those count as targets.
  Metalfoes against HEROes, 2,000 paired duels, same seeds: 60.1% → 62.8%. Blackwings against HEROes: 60.0% → 59.6%
  (their revivals rarely meet such a monster: within noise).
- **Blackwing - Sirocco the Dawn gathers the attack.** Its effect (until the End Phase it gains the ATK of the other
  face-up Blackwings, and only it can attack) was read as a battle trick and never used in the Main Phase. Now
  (`CardRules.sirocco`) it's used in Main Phase 1 when one attack with all their ATK wins more than each attacking alone
  (`battleGain`): say against a monster none of them beats. Blackwings against HEROes: 59.5% → 59.6% (a rare
  spot); tested in `SweepFixesTest`.
- **Setting two Scales needs to bring one monster.** It needed two, so a deck holding both Scales and a single monster
  in range set neither. Setting them still brings that monster now, and the Scales stay for the turns after. 2,000
  paired duels, Master Rule 3, same seeds, the old rule → the new: Igknights against HEROes 58.9% → 60.0%, against
  Blackwings 44.6% → 45.7%; Metalfoes against Blackwings 60.3% → 62.0%, against HEROes 62.9% → 62.8%.

**Left for later** (board item `bots-twin-twisters-trade`): Twin Twisters is passed over when it would trade two cards
for two (gain 0), where a person would often take the trade on two set cards before attacking.

## Tag reader for 2017 scripts (YGO-276)

2026-12-27, done while Theo was away; nothing here is a gameplay rule. The tags describe what a card does
(`tools/card_tags.py`, `src/main/resources/bot/card-tags.jsonl`); the rules decide when. Card rules for the cards still
on the fallback are the next ticket (YGO-277). Tested in `TagReader2017Test`.

**What the reader reads now:**

- **Fusion and Ritual Spells.** The scripts build them with helpers (`Fusion.CreateSummonEff`, Polymerization's
  `Fusion.RegisterSummonEff`, `Fusion.SummonEffOP` in an ordinary effect, `Ritual.AddProc...`, `Ritual.CreateProc`), so
  Polymerization and every Ritual Spell had no tags. Now: `fusionsummon` (from the Extra Deck) and `ritualsummon` (from
  the hand). A Synchro or Xyz Summon an effect makes is `synchrosummon` / `xyzsummon` (Urgent Tuning, Wonder Xyz).
- **Attaching material** (`Duel.Overlay`): `attach`, with the side it takes from. Number 101: Silent Honor ARK attaches
  the opponent's Special Summoned monster, a removal no rule counts yet (YGO-277).
- **Locks on players**, from what an effect registers: `no-activate`, `no-summon`, with the side they reach
  (Anti-Magic Arrows: both; Sonic Jammer's flip: the opponent). A lock on the player's own side alone ("you can't
  Special Summon this turn") is a drawback, so it isn't the effect; as a cost it's `lock-self` (Scapegoat). Also
  `extra-attack`, `level`, `immune`, `protect`, `no-battle-damage`. Only for an effect the player uses: what a resolving
  effect registers on a card for a while (Level Tuning's -1 Level) isn't read as another effect of the card.
- **Functions written in place, for every card**, over several lines (YGO-221 read them for Xyz Monsters only), and
  `place` (`Duel.MoveToField`: Crystal Pair puts a Crystal Beast in the Spell & Trap Zone) and `set` (`Duel.SSet`).
- **Costs.** 353 effects had a cost the reader didn't understand; 19 now. A cost function that only sets a label means
  the target function pays (Metamorphosis' Tribute, Gift of the Martyr's monster): that one is read. `Cost.Discard`,
  `Cost.Replaceable`, the Dragon Rulers' discards, a reveal, cards back to the Deck or hand (Card Trader), a restriction
  taken on (`lock-self`), Continuous Traps' `aux.RemainFieldCost` (nothing paid).

**My calls:**

- **Enemy Controller keeps its cost unread.** It Tributes for its second mode only; tagged as a Tribute, the bot would
  think its position mode needs a monster to pay. Any cost paid in a target function that picks a mode stays unread.
- **The Immortal of Thunder keeps no tagged effect** (`pools/tag-overrides.jsonl`): its flip's 3000 LP comes with a 5000
  loss when it leaves the field, which no tag holds, so the 3000 alone would make flipping it look good.

**The 2008 cards it changes**, each read by hand (128 of the 2,715). 64 only in their costs, now read. 64 in their
effects: the 22 Ritual Spells and 5 Fusion Spells (still judged by the same coverage rules as before: their routes
don't change); Call of the Haunted, Escape from the Dark Dimension, Soul Resurrection, Mask of Dispel ("destroy it when
the monster leaves": a lasting effect, never matched to an activation); Firewall's attack negation (judged by the attack
Trap rules now, not the fallback); Dust Tornado's "then Set a card"; the floodgate monsters' locks (Sage of Silence,
Sonic Jammer, Guard Dog: flip or forced, nothing for the bot to choose); the Crystal Beasts' placing (Crystal Pair,
Crystal Tree, Crystal Release, Crystal Blessing, Counter Gem, Sapphire Pegasus: `place`, which no rule reads, so they
play as before), Destiny Board's and The First Sarcophagus' forced placing. Three 2008 monsters'
effects are visible to the coverage report for the first time (Gray Wing, Evil HERO Infernal Gainer, Sasuke Samurai #2):
the bot already used them whenever offered, untagged; they're YGO-277's.

**Numbers**, the March 2017 pool: fallback cards with no tags 148 → 81, with doubtful tags 166 → 83; the review list
(`pools/tags-review.md`) 1,147 → 887 cards. The coverage report lists 1,564 cards on the fallback against 1,430: no card
left a rule, the 134 more are effects the bot already used untagged and the report now sees (55 Level changes, the
Synchro, Xyz and Fusion Summons by effect, attaching).

**Not yet:** a Continuous Spell or Trap's lasting effect (436 2017 fallback cards "place themselves": activating them
only puts them on the field, so what they do isn't an activation's tag); variable damage, recover and draw amounts
(about 380, mostly fine: the amount depends on the duel); 227 filters with a check the reader can't follow (mostly
numbers from the duel).

## Card rules for the 2017 fallback (YGO-277)

2026-12-27, done while Theo was away: general play, my calls, none a deck's plan. The March 2017 pool has no Gauntlet
tiers to order the work by, so I used two things. First, which cards random duels hand to the fallback most: the pool
check now lists them (`poolCheck`, "Used by the fallback, most first"; `GenericBot.FALLBACK_USES`). Random decks spread
play thin (the top card 0.03 times a duel), so second, the staples and Extra Deck regulars of the format still on the
fallback. Rather than card by card, each rule is a kind of effect read from the tags (`TagRules`, after YGO-276's
reader), so it covers every card of that kind. A card takes one only when every effect it activates is of that kind.
Hand traps keep their own rule (YGO-273). Tested in `TagRulesTest`.

- **An Xyz taking the opponent's monster as material is removal** (Number 101: Silent Honor ARK, Number C101, Cyber
  Dragon Infinity, Number 98): judged by the removal rule, the material it detaches counted as its cost. Before, the
  bot never used them: an Xyz effect no rule weighed (YGO-220).
- **Protection waits for a card about to go.** An effect that only makes a card indestructible or unaffected
  (Stardust Spark Dragon, Bujingi Hare, Evilswarm Thanatos: 55 cards of the 2017 pool) is used in answer to the opponent, when their
  chain link would destroy, banish or take one of the bot's cards, or their attack would destroy its monster. The
  most valuable such card is the target. The fallback used it at the first chance, on nothing.
- **Negating a monster waits for an effect worth stopping** (Breakthrough Skill, Black Ray Lancer, Divine Dragon Knight
  Felgrand, D/D/D Cursed King Siegfried: 30 cards): in answer to the opponent's face-up monster's effect when it
  removes the bot's cards, draws, searches or Special Summons. That's the test of Theo's call for Effect Veiler
  (YGO-273, "on a play worth it"), for the Traps and monsters that do the same.
- **An extra attack only when it wins more than it costs** (Gray Wing, Hi-Five the Sky, Gagaga Samurai, Evil HERO
  Infernal Gainer: 27 cards, two of them in the 2008 pool): in the bot's Main Phase 1, for the attacker whose second attack gains
  most in battle, when that's more than the card, discard, LP or material it costs.
- **A lock on every Spell and Trap goes before the bot's attacks, against set cards** (Theo's call, 2026-12-27: Sasuke
  Samurai #2, the last 2008 card on the fallback, and Anti-Magic Arrows, Bujin Regalia - The Mirror). In the bot's own
  turn, Main Phase 1 or the start of its Battle Phase, when the opponent has a face-down Spell or Trap and the bot
  attacks (a monster in Attack Position after its first turn) or summons (a monster in hand, Main Phase 1). Never while
  it still holds a Spell in Main Phase 1, since the lock stops its own: those go first. The tag reader reads what a
  lock stops from its script's value function (`no-spell-trap`: `re:IsSpellTrapEffect()`, or every card's activation);
  a lock on only Traps (Barkion's Bark), only Spells (Spellbreaker of the Ice Barrier), a named card or monsters'
  effects isn't this kind.
- **The fallback no longer pays LP into lethal range** (rule 13's limit, for every card left to it): the Kozmo
  monsters pay 500 to 1000 a summon.

**Tried and left out:** Polymerization's rule (a Fusion only when it wins a battle or holds the field, worth two cards)
for the 2017 Fusion Spells. Metalfoes against HEROes, the same seeds: 60.3% with it, 60.2% without. It changes
nothing measurable, and in 2017 a Fusion is often made for its effect, which that rule doesn't see; they stay with the
fallback, which makes the Fusion when the engine offers it.

**Measured**, 2,000 paired duels a pairing, Master Rule 3, same seeds, YGO-276 → YGO-277: Metalfoes against HEROes
62.8% → 61.2%, against Blackwings 62.0% → 62.0%; Blackwings against HEROes 59.6% → 59.2%; Igknights against
Blackwings 45.7% → 45.9%. The Metalfoes drop is HEROes' Number 101, which they now use (with that rule off: 62.1%). A
first try let the negation rule take Effect Veiler from the hand-trap rule: Blackwings against HEROes 57.8%, so hand
traps were left out. The 2017 cards left to the fallback: 1,564 → 1,495, then 1,492 with the lock rule, which also takes the last
2008 card (none left). 2008, the YGO-276 pairings: unchanged (65.1%, 68.8%, 78.5%). The 2017 pool
check, 1,000 duels: no crash, refused answer or unfinished duel.

**Theo's answers (2026-12-27)**, to the questions in `docs/notes-for-theo-2026-12-27.md`: Fusion Spells stay with the
fallback until 2017 bot decks show one going wrong; Sasuke Samurai #2 gets the lock rule above; protection stays
answer-only; the cards that only Special Summon stay "used when offered".

**Not yet** (board items): the other locks on players (Abyss Dweller and the Graveyard, Forced Ceasefire, locks on a
named card or on monsters' effects); the 384 cards that only Special Summon (used at once, which is mostly right in
2017: more monsters, more Synchros and Xyz); the 77 Level changes; Continuous Spells and Traps.

## Summon or Set, positions and Rituals (YGO-224, YGO-226)

From Theo's bot duels and player testing, 2026-12-17. Before this a monster with 0 ATK "held the field" on an empty
board (anything beats 0), so walls went into Attack on turn 1.

- **Normal Summon or Set:** a Level 4 or lower monster is Set rather than summoned to hold the field when its ATK is
  below its DEF (Obsidian Dragon, Grave Protector) unless it wins a battle now, when it has under 1000 ATK (Ruby
  Carbuncle), or when it burns the opponent on being destroyed in battle (Giant Germ). An attack that takes the
  opponent's last LP is summoned anyway (Gravekeeper's Spy). Searches and face-up effects keep their own rules, before
  this; with nothing else to do the monster can still be summoned later in the turn's order.
- **Never Set:** Neo-Spacian Grand Mole (its bounce needs it to attack). Reflect Bounder (YGO-264, Theo): its burn works
  only while it's attacked in face-up Attack Position, so it's never Set, the bot never moves it to Defense Position, and
  an effect that lets the bot choose puts it in Attack (Khuf's duel of 2026-12-26: Set against an Insect Knight, it died
  as a 1000 DEF instead of burning 1900 back).
- **Positions an effect lets the bot choose** (Cyber Jar, YGO-224): a Flip monster face-down; 0 ATK never in Attack; a
  face-down monster opposite counts as 1000; out of the bot's own Main Phase 1, Attack only with ATK at least DEF.
- **Ritual Spells:** used only when monsters worth less than the Ritual Monster (in hand and on the field, Ritual
  Monsters left out) cover its Level: the bot had Tributed a face-up The Masked Beast to summon another.

## Answering big damage and clearing before attacking (YGO-231)

From people's duels against the bots on 2026-12-18 (YGO-230's Phase 0 report, `docs/learned-bot/phase0-why-people-win.md`).
`humanDuels check=true` showed today's bot still making these three misplays at the moments they happened.

- **A −ATK trick on a direct attack (rule 7):** a battle trick that lowers ATK (Shrink halves the printed ATK) can be
  used on the opponent's monster attacking the bot directly. Before, the rule needed a battle between two monsters.
  - It is worth the damage it prevents minus a card (1000).
  - Turning a lethal attack into a survivable one is always worth it.
  - Short of lethal, it waits while a bigger attacker of theirs hasn't attacked yet.
  - Duel 16: Shrink stayed Set while Terrorking Salmon, raised by Mage Power, hit directly.
- **Bouncing a Spell or Trap costs the opponent half a card (rules 3, 4):** a Set Trap returned to the hand can't be
  activated until their next turn, and a field or equip Spell has to be played again. Before, a bounce counted the
  whole card as kept, so Giant Trunade was worth nothing. Monsters bounced to the hand still count as kept.
  - Duel 20: Great Maju Garzett attacked into a Set Dimensional Prison with Giant Trunade in hand.
- **A monster about to be lost costs nothing to wipe (rule 1):** on the opponent's turn, before their Battle Phase,
  a bot monster that one of their face-up Attack Position monsters would destroy in battle doesn't count as a loss to
  the bot's own wipe. This doesn't apply on the first turn of the duel, which has no Battle Phase.
  - Duel 4: Torrential Tribute stayed Set when Dark Magician arrived beside the bot's lone Skilled Dark Magician.

Position choices from the same report were already handled by YGO-224, so this ticket doesn't change them.

- **No Ritual off its own copy, in the Masked Beast plan too:** the deck plan judges Curse of the Masked Beast before
  YGO-226's general Ritual check, and counted a face-up The Masked Beast as a Tribute. It no longer does (duel 11).

Tests: `AnswerAndClearEngineTest`.

## Target protection in the tags (YGO-232)

`card_tags.py` now reads how a monster answers being targeted into `protect` (`CardTags.Protection`):
`untargetable`; `negates-targeting` (Superancient Deepsea King Coelacanth's Tribute cost, the Archfiends' die rolls
with their chance, Freed the Matchless General against Spells only); `destroyed-when-targeted` (Spirit Reaper);
`grants-untargetable` (Lord of D., Belial). The learned bot's model reads them (Phase 1); no card rule uses them yet
(board: `target-protection`).

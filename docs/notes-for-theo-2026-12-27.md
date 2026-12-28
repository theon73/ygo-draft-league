# Notes for Theo: YGO-276 and YGO-277, done while you were away (2026-12-27)

You asked for the tag reader (then a commit) and the card rules for the 2017 fallback cards, improvised since the
2017 pool has no Gauntlet ratings yet. This page is the list to go through when you're back: what I decided on my own,
what I'd like your view on, and how to check the work. The details of each change are in `docs/bot-card-rules.md`
(sections "Tag reader for 2017 scripts (YGO-276)" and "Card rules for the 2017 fallback (YGO-277)").

**Git:** each ticket is one local commit on its own branch, stacked on YGO-275: `ygo-276-tag-reader`, then
`ygo-277-2017-card-rules`. Nothing is pushed: you said "commit", so I'm waiting for "push".

## YGO-276: the tag reader

What it does now, in one line each (numbers for the March 2017 pool):

- Fusion and Ritual Spells are tagged (`fusionsummon`, `ritualsummon`): Polymerization and every Ritual Spell had no
  tags before.
- Xyz attaching (`attach`), Synchro and Xyz Summons by effect, Setting a card, placing one (`place`).
- Locks on players with the side they reach (`no-activate`, `no-summon`), extra attacks, Level changes, immunity.
- Functions written in place are read for every card (only Xyz before).
- Costs: 353 effects with a cost it didn't understand, 19 now.
- Fallback cards with no tags 148 → 81; with doubtful tags 166 → 83.

**Decided on my own** (technical calls; say if you see it differently):

1. **Enemy Controller's cost stays unread.** It Tributes for its second mode only; read as a Tribute, the bot would
   think its position mode needs a monster.
2. **The Immortal of Thunder keeps no tagged effect** (a hand correction in `pools/tag-overrides.jsonl`): the reader
   now sees its flip's 3000 LP but not the 5000 it costs when it leaves the field.
3. **"You can't Special Summon this turn" is a cost (`lock-self`), not the effect.**

**For you to check, if you like:** 128 of the 2008 pool's cards have different tags. I read each by hand (the list and
my reading are in the doc section). The ones you play:

- **Crystal Beasts:** the placing cards gain `place`; no rule reads it, so they play as before.
- **Demise:** End of the World is tagged as a Ritual Spell; it's still judged by its own rule.
- **Harpies:** Icarus Attack's Tribute is counted now.

Same seeds, old tags against new, 2,000 duels each: Crystal Beasts v Zombies and Demise v Masked Beast identical,
Monarchs v Harpies 78.9% → 78.5% (noise).

**Three 2008 monsters** show up in the coverage report for the first time: Gray Wing, Evil HERO Infernal Gainer, Sasuke
Samurai #2. Their effects were untagged, so the bot already used them whenever offered without the report seeing them.
YGO-277 has what I did about them.

## YGO-277: card rules for the 2017 fallback

With no Gauntlet tiers to go by, I wrote rules for kinds of effect rather than single cards, read from the new tags. A
card takes one only when every effect it activates is of that kind:

1. **An Xyz that takes your monster as material is removal** (Number 101, Cyber Dragon Infinity, Number 98). The bot
   never used them before. Judged like Dark Hole: worth it when the monster it takes is worth more than what it spends.
2. **Protection waits until a card is about to go** (Stardust Spark Dragon, Bujingi Hare: 55 cards). It's used in
   answer to the opponent, when their effect or attack would take one of the bot's cards. Before, the bot used it at the
   first chance, on nothing.
3. **Negating a monster waits for an effect worth stopping** (Breakthrough Skill, Black Ray Lancer, Felgrand: 30
   cards). Same test as your Effect Veiler call in YGO-273 ("on a play worth it"): an effect that removes, draws,
   searches or Special Summons.
4. **An extra attack only when it wins more than it costs** (Gray Wing, Hi-Five the Sky, and 2008's Infernal Gainer:
   27 cards).
5. **The fallback no longer pays LP into lethal range** (the Kozmo monsters pay 500 to 1000 a summon).
6. **The pool check now lists the cards the fallback used most**, as a to-do order where there are no tiers.

**Measured**, same seeds, 2,000 duels a pairing, YGO-276 → YGO-277:

| Pairing | Before | After |
|---|---|---|
| Metalfoes v HEROes | 62.8% | 61.2% |
| Metalfoes v Blackwings | 62.0% | 62.0% |
| Blackwings v HEROes | 59.6% | 59.2% |
| Igknights v Blackwings | 45.7% | 45.9% |

HEROes gain a little against Metalfoes because they now use Number 101: with rule 1 off it's back to 62.1%.

2008, the same three pairings as YGO-276: identical (Crystal Beasts v Zombies 65.1%, Demise v Masked Beast 68.8%,
Monarchs v Harpies 78.5%). Gray Wing and Infernal Gainer aren't in those decks.

**Caught on the way:** my first version let rules 2 and 3 take over the hand traps (Effect Veiler, Swordshield),
which skipped your YGO-273 calls for them, and Blackwings v HEROes dropped to 57.8%. Hand traps keep their own rule
now, with a test for it (`aHandTrapKeepsItsOwnRule`).

**Tried and dropped:** Polymerization's rule for every 2017 Fusion Spell. It changed nothing measurable (60.3% with
it, 60.2% without), so I left it out (question 1 below).

**Tests:** 478 unit and 219 engine tests pass; 5 new in `TagRulesTest`. The 2017 pool check, 1,000 random-deck duels: 0 crashed, 0 unfinished,
0 refused answers.

**How to audit:** each rule is one method in `TagRules.java` (`protect`, `negateMonster`, `extraAttack`), and the
tests name what each should and shouldn't do. `pools/rule-coverage.md` lists every card by the rule that plays it.

## Things I'd like your view on

**Answered 2026-12-27:** "That all sounds good to me": every recommendation below taken. Question 2's rule is
built (a second YGO-277 commit): no 2008 card is left to the fallback now, 2017 is down to 1,492. Both
branches pushed. Recorded in `docs/bot-card-rules.md`.

Gameplay calls are yours. My recommendation comes first in each.

1. **Fusion Spells in 2017.** Leave them to the fallback (the bot Fusion Summons whenever the engine offers it) until
   2017 bot decks show a Fusion going wrong? *Recommended: yes, leave them.* Polymerization's 2008 rule made no
   difference, and 2017 Fusions are often made for their effect, which that rule can't see.
2. **Sasuke Samurai #2: the only 2008 card still on the fallback** (a Gauntlet tier 1 card). It's a lock: pay 800 and
   neither player can activate Spells or Traps until the End Phase. The bot uses it whenever offered. *Recommended:*
   use it in the bot's own Main Phase 1, when the opponent has a face-down Spell or Trap and the bot means to attack
   or summon this turn, and never when the bot needs its own Traps this turn. The same rule would cover 2017's
   Anti-Magic Arrows. Want it?
3. **Protection only in answer.** Rule 2 never protects ahead of time, for example at the start of your Battle Phase
   against a monster that could attack. *Recommended: keep it answer-only.* The engine offers the chance again when
   the attack is declared.
4. **Cards that only Special Summon** (384 in 2017, Kozmo, the Tour Guide kind) stay "use it when offered". *Recommended:
   leave them.* In 2017 an extra body is nearly always right, and YGO-272 already summons toward a Synchro or Xyz.
5. **Pushing.** YGO-276 and YGO-277 are committed on their branches, stacked on YGO-275. Say "push" and I'll push both.

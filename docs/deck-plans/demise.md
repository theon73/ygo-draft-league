# Deck plan: Demise, King of Armageddon (`demise-koa`)

The first bot game plan (YGO-152). A plan is deck-specific knowledge over the card rules (docs/bot-card-rules.md):
it answers the decisions it has an opinion on and leaves the rest to the card rules and the generic bot. Where Theo's
rules here contradict the general ones (attack order, when to wipe), **his rules win for this deck** (Theo,
2026-12-10).

- Code: `backend/duel-service/.../bot/plans/DemisePlan.java`; registered in `Plans.java`.
- Picked per bot deck on its deck page in the [Bot Decks] library ("Game plan", YGO-153); it travels in the duel spec as the bot player's `plan`.
- Tests: `DemisePlanTest` (hand rules, no engine) and `DemisePlanEngineTest` (a position per rule, in the engine).
- Deck: `backend/duel-service/src/spike/decks/demise-koa.ydk` (Theo's league list, his "[Bot] Demise" bot deck).

## Theo's notes (from his old duel sim), as given

**Fixing the hand**

- Trade-In: Always pitch spare Level 8s: any Metal Armored Bug, a second Doom Dozer or a second Demise. On a bad hand,
  also pitch Doom Dozer, then Demise if you have no ritual spell. A bad hand means you're missing Demise or a ritual
  spell and have no searcher.
- Gold Sarcophagus: Take Manju on a bad hand. Otherwise take Heavy Storm, or Giant Trunade if Storm is gone.
- Searchers: Normal Summon one only when a combo piece is missing.
  - Missing both pieces: Manju, then Senju, then Sonic Bird.
  - Missing only Demise: Senju, then Manju.
  - Missing only the ritual: Sonic Bird, then Manju.
  - Manju gets whichever piece your other searchers in hand can't cover, and Advanced Ritual Art by default.
- Ritual searches always take Advanced Ritual Art before End of the World. This one change took the sim from 33% to 45%.
- Hand Destruction: Use it to dig for a missing piece, or to dump Normal Insects so Doom Dozer can be summoned (Dozer in
  hand and fewer than 2 Insects in the Graveyard). Discard Normal Insects first. Keep Demise, ritual spells, searchers,
  Storm/Trunade and Dozer.

**When to wipe**

- Wipe if opponent has any backrow (Hunting Ground counts) or more than one monster.
- If opponent's board is weak and Demise is already on the field, don't wipe; just attack.
- If his board is weak and Demise isn't out yet, wipe only if you have no other monster worth keeping.
- Clear his backrow before wiping. Priority: Heavy Storm, then Trunade, then Forced Ceasefire.
- Never ritual summon on turn 1 when you go first.
- The wipe can't be used at 2000 LP or less, since it costs 2000.

**Ritual tributes**

- Advanced Ritual Art: Send 2 Normal Level 4 Insects (Neo Bug first) to stock the Graveyard for Doom Dozer. Send Metal
  Armored Bug instead if you're holding Swing of Memories and no Dozer.
- End of the World when wiping (your board dies anyway), in this order: Metal Armored Bug from hand; a Level 8 on the
  field; two Level 4s on the field; a second Demise; one Level 4 on the field plus one from hand; two Level 4s from hand;
  Doom Dozer.
- End of the World when not wiping: Tribute from hand first (Metal Armored Bug, then the second Demise, then two Level
  4s, then Dozer) before touching the field.
- Swing of Memories can revive a Normal Insect just to use it as a tribute.

**After the combo**

- Summon Doom Dozer whenever there are 2 Insects in the Graveyard.
- Use Swing only after a wipe or into an empty board. **Added 2026-12-14 (YGO-178):** also to revive a Normal Insect
  as Great Maju Garzett's Tribute, when that makes him big (below).
- Normal Summon priority: Insect Knight, then Neo Bug, then searchers.
- Use Megamorph only after a wipe, when you're behind on LP and it makes lethal. **Added 2026-12-14 (YGO-178):** also
  on the opponent's Garzett at any LP (he drops to 0), and on their monster when you have more LP (it halves it).
- Attack with your biggest monster first, and only into something it beats.

**End phase**

- Positions: A searcher summoned this turn stays in attack. Anything else goes to defense if its ATK is below his best
  attacker plus 300, or below 1900 if that's higher. Demise always stays in attack.
- Common Charity: Set only with a Normal monster in hand.
- Forced Ceasefire: Set only when holding Demise and no Storm or Trunade.
- Karma Cut: Set only with 2 or more cards in hand. Fire it at his attacker if it would kill a key monster, deal
  lethal, or has 2400+ ATK. Also chain it when Hunting Ground pops it.

"Hunting Ground" is Harpies' Hunting Ground (a Field Spell, so it counts as backrow).

**Added 2026-12-10 (Theo), Great Maju Garzett:**

- Think of him as a Megamorph: lethal only. The dream turn: Demise, Advanced Ritual Art and Doom Dozer in hand, with
  the Normal Summon free (no searcher needed). Ritual Summon Demise, wipe, Special Summon Dozer by banishing the two
  Level 4 Insects Advanced Ritual Art sent, then Tribute Dozer for Garzett (5600). Demise and Garzett attack the empty
  board for 8000.
- With Doom Dozer in hand and fewer than 2 Insects in the Graveyard, always use Advanced Ritual Art when possible, so
  Dozer can come out; unless the Insects still needed are on the field and go to the Graveyard with End of the World.
- Megamorph with Garzett is fine as a backup line (on another monster), when Garzett alone isn't lethal.

## How it plays them

**Which card is asking.** While an effect asks for a pick, the top of the chain is that card (traced in the engine):
Trade-In's discard, Gold Sarcophagus's and each searcher's pick, the Ritual Spells' monster and materials, Hand
Destruction's and Karma Cut's discards, Swing's and Megamorph's targets. Attacks and the turn's wipe are remembered by
the plan itself, since it answers what follows from its own choices.

**Main Phase, in order:** Trade-In (only with a card Theo's rule lets go; otherwise it waits); a searcher when a piece
is missing; Hand Destruction (a piece missing, or Normal Insects to dump for Dozer; otherwise it waits); the wipe
(their backrow first with Heavy Storm, Giant Trunade or Forced Ceasefire, then the Ritual, then Demise's effect);
Doom Dozer whenever it can come out; Swing of Memories; Great Maju Garzett when he makes lethal (below) or is big;
the Normal Summon (Insect Knight, Neo Bug, then searchers); Megamorph for lethal, then on their Garzett; positions
before the turn ends. Everything else goes to the card rules, with what Theo forbids taken out of
their options (Setting Common Charity, Forced Ceasefire and Karma Cut against his conditions; Trade-In, Hand
Destruction, Swing and Demise's effect outside his conditions, Megamorph unless the bot has more LP; a Ritual Spell on
turn 1 going first).

**Great Maju Garzett:** with the opponent's field empty (after the wipe), the plan works out the attack with each of its
monsters (never Demise) Tributed for Garzett: the others' ATK, plus Garzett at double the Tribute's original ATK. If the
best one is lethal (Dozer or Metal Armored Bug, 5600, before Insect Knight, 3800), or would be with Megamorph played
afterwards on another monster, it Tribute Summons him with that monster. Otherwise he stays in hand (the card rules
can't summon or Set him). The Garzett check comes before the Normal Summon, so the dream turn keeps it for him.

**Megamorph and Garzett:** Megamorph sets ATK to double the monster's *original* ATK, and Garzett's original ATK is 0
(his 5600 is set by his effect), so Megamorph on Garzett would make him 0 (in the engine and by the real ruling).
Megamorph goes on another monster (Demise: 4800). Megamorph also checks LP all the time: once an attack puts the bot
ahead, it halves instead. So the equipped monster attacks first, while the bot is still behind (the first test run
attacked with Garzett first and Demise dropped to 1200).

**Battle:** the biggest monster that can beat something attacks first, into the strongest monster it beats (or
directly); with nothing to beat, no attack. The exception is a Megamorph-equipped monster, which goes first (above).

**Responses:** Karma Cut only by Theo's rule; Common Charity only with a Normal monster in hand; the rest is the card
rules'.

## Claude's calls (where the notes don't say)

1. **Which Ritual Spell:** End of the World when the wipe is coming and the field holds its Tribute (those monsters die
   anyway); otherwise Advanced Ritual Art (it costs no cards and stocks the Graveyard for Dozer); otherwise End of the
   World. Theo's notes rank the searches, not the two spells.
2. **"A monster worth keeping"** (the weak-board wipe): anything but a searcher.
3. **Once the wipe is planned it stays planned for the turn**, so clearing their backrow first (which can leave a "weak"
   board) doesn't call it off. It's decided on the board before anything is played.
4. **"Demise is already on the field"** means it was there when the turn began.
5. **Face-down monsters** ("only into something it beats" can't be known): attacked only by a monster with 2400+ ATK.
6. **The Normal Summon's position** uses the End Phase threshold: a monster below it is Set instead (Insect Knight into
   a face-up 1900 is Set). **Changed 2026-12-13 (Theo, YGO-171):** summoned face-up anyway when its ATK beats every
   face-up monster of theirs (Neo Bug into an empty field; search right 23 to 2).
7. **Megamorph's lethal** counts every Attack Position monster attacking directly after the wipe, the equipped one at
   double its original ATK; Megamorph isn't played when the attack is lethal without it.
8. **Karma Cut's lethal** is a direct attack for at least the bot's LP; "a key monster" is Demise or Doom Dozer.
9. **Swing of Memories as a Tribute:** only when Demise and End of the World are in hand and neither Ritual Spell can be
   played without it; it revives the lowest-Level Normal monster that completes the Levels.
10. **Gold Sarcophagus** with a good hand and neither Storm nor Trunade left in the Deck: the card rules pick.
11. **Garzett needs an empty opponent field** (no monsters and no backrow, so a Set Mirror Force can't stop the
    lethal turn); in practice that's after the wipe.
12. **Hand Destruction's discards** after the Normal Insects: anything outside the combo, then the combo from least to most
    needed (Dozer, Storm/Trunade, searchers, Ritual Spells, Demise last). Karma Cut's cost uses the same order.

## The deck and the notes differ

Theo's current list has Threatening Roar (2) and Great Maju Garzett (1), which the notes don't mention (the card rules
play them), and no Forced Ceasefire (its rules are built anyway and simply never come up).

## Measured (bot-vs-bot, 600 duels each, seeds 1-600)

The Demise list played by the generic bot vs by the plan, against the same opponents (both sides go first half the time):

| Opponent | Generic bot | With the plan |
| --- | --- | --- |
| gauntlet-player-10 | 70.7% | 89.0% |
| gauntlet-player-19 | 71.2% | 92.8% |
| gauntlet-player-20 | 67.7% | 84.3% |
| The same list, generic bot (mirror) | | 75.2% |

With the Garzett rule (YGO-152, same seeds): 89.0%, 93.0%, 84.3%, 75.3%. One Garzett in 40 cards rarely sees the
dream turn, and the bot was usually winning those games already; the rule makes sure it takes the win when it's there
(tested in the engine).

No answer refused by the engine and no script errors in any run. The opponents are the spike's Gauntlet decks, weaker
than league lists; worth rerunning against other bot decks as they're published. To rerun, from `backend/`:

```
./gradlew :duel-service:duelSim --args="src/spike/decks/demise-koa.ydk src/spike/decks/gauntlet-player-20.ydk duels=600 planA=demise-koa"
```

## Not tested in the engine yet

Karma Cut firing at an attacker or in answer to Harpies' Hunting Ground (the tests' opponent does nothing); positions
changed in Main Phase 2. They're in the plan and run in the simulations above. (Megamorph's line is tested with
Garzett: their LP at 10000, Megamorph on Demise.)

## Could help every deck (general-rule candidates)

Theo, 2026-12-10: build these Demise-only first, and keep them tracked. Theo, 2026-12-12: all four become card rules
for every deck (YGO-170, docs/bot-card-rules.md "General rules from the deck plans").

1. **Discard priority:** spares and duplicates before key cards (Trade-In's spare Level 8s, Hand Destruction's Normal
   Insects first).
2. **Search for the missing piece:** a search takes what completes the hand rather than the most valuable card.
3. **Set only what you'll use:** Common Charity with a Normal monster to banish; Karma Cut with a card to discard.
4. **Chain a Set card that's about to be destroyed:** Karma Cut in answer to Harpies' Hunting Ground.

**Changed 2026-12-12 (Theo), from the branch-point test (YGO-166):**

- Searchers: Normal Summon them face-up whenever their search finds something, not only when a combo piece is
  missing; Set, they search nothing (search right 65 times, the old rule 17). The "searcher when a piece is missing"
  step still comes first; the Normal Summon step now summons a searcher rather than Setting it.
- Great Maju Garzett: also when he's big, not only for lethal: his Tribute (any monster with 1400+ original ATK,
  Demise only when nothing else will do) makes him stronger than their strongest face-up monster and at least 1000
  stronger than the Tribute (search right 44, the old rule 2; nearly always Garzett off Demise after the wipe, 4800).
- Claude's call: with Demise already on the field and the wipe wanted, the wipe comes before a searcher's Normal
  Summon, which it would otherwise destroy (search right 25, the old order 0).

**Changed 2026-12-14 (Theo), from the branch-point test (YGO-178, 1000 mirrors, chance left out):**

- Megamorph on the opponent's Great Maju Garzett (or Maju Garzett) at any LP but equal: his original ATK is 0, so
  doubled or halved he's 0 (search right 28, wrong 1). Step 9b, after the lethal rule.
- Megamorph when the bot has more LP than the opponent: it halves their monster, and the card rules' weakener test
  decides (it lets one of the bot's monsters win a battle, or keeps theirs from running the bot over), and where it
  goes (search right 50, wrong 19). At equal LP Megamorph does nothing. Behind on LP the lethal-only rule stands (its
  own cases were a wash, 31 to 27).
- Swing of Memories for Garzett: with Garzett in hand and the Normal Summon unused, Swing revives the Normal monster
  (1400+ ATK) that makes him beat their strongest face-up monster, and the "Garzett when he's big" step Tributes it.
  The revived monster is destroyed at the End Phase anyway (search right 18, wrong 2; without Garzett in hand Swing's
  cases showed no pattern, 24 to 12, so the rest of the rule stands).

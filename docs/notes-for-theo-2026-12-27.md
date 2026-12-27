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

(Filled in as the ticket goes.)

## Things I'd like your view on

(Filled in as the ticket goes.)

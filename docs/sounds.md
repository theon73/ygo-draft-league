# Sounds

Every sound the site plays, for finding recordings to replace them (YGO-248).

Today all 28 are generated in the browser by `frontend/src/pages/duel/sound.ts` (tones and bursts of noise), so
there are no audio files anywhere. Each sound has a name that the animations play; replacing a sound means
giving that name a recording, and nothing else changes.

## What to look for

- **Licence.** CC0 (public domain) is simplest. A licence that asks for attribution is fine, but note the
  author and the link for each file: they go in a credits list here and on the site. Skip anything marked
  non-commercial or "no redistribution".
- **Length.** Stay near the lengths below. A duel can play several within a second (a draw, a card landing, a
  chain link), so a long tail piles up on the next sound.
- **One file per sound.** `hit` and `damage` get louder with the size of the blow; one recording each is
  enough, its volume is scaled.
- **Format.** Any common one (WAV, MP3, OGG, FLAC). They are converted and trimmed when they are added.
- **Name.** Call each file by its sound's name (`draw.wav`, `yourTurn.mp3`), so it is clear which is which.

Lengths are approximate.

## Duel: cards

| Sound | Plays when | Today | Length |
|---|---|---|---|
| `draw` | A card goes from the deck to a hand | Short paper swish | 0.1 s |
| `land` | A face-up card lands on the field (a Normal Summon, an activation) | Low thud with a slap | 0.3 s |
| `set` | A card is Set face-down | Soft thump | 0.1 s |
| `summon` | A Special Summon lands; also the volume preview in Settings | Thud, a rush, a rising chord | 0.7 s |
| `ace` | A deck's ace arrives, with its intro | Sweep, deep hit, slow rising chord | 1.5 s |
| `flip` | A card is flipped | Quick flick | 0.05 s |
| `turn` | A monster changes battle position | Short rising blip | 0.1 s |
| `toGrave` | A card lands in the Graveyard or is banished | Dull falling swish | 0.2 s |
| `shatter` | A card is destroyed | Thump, glass fragments, two pings | 0.4 s |
| `tribute` | A card is Tributed | Rising rush with climbing notes | 0.5 s |
| `shuffle` | A deck is shuffled | Five quick riffles | 0.3 s |

## Duel: battle and Life Points

| Sound | Plays when | Today | Length |
|---|---|---|---|
| `attack` | An attack winds up | Rising whoosh | 0.3 s |
| `hit` | The attack connects | Deep punch with a crack | 0.35 s |
| `damage` | Life Points drop (louder for a bigger hit) | Low buzzing drop | 0.3 to 0.6 s |
| `gain` | Life Points go up | Two soft rising notes | 0.5 s |

## Duel: chains, turns and the end

| Sound | Plays when | Today | Length |
|---|---|---|---|
| `chain` | A chain link is added | Held bell tone | 0.6 s |
| `negate` | A chain link is negated | Falling buzz | 0.35 s |
| `coin` | A coin is tossed | Four high pings | 0.4 s |
| `dice` | A die is rolled | Six rattles | 0.4 s |
| `phase` | The turn moves to its next phase | Faint tick | 0.1 s |
| `yourTurn` | Your turn begins; also when it becomes your pick in the draft room | Two notes going up | 0.55 s |
| `theirTurn` | The opponent's turn begins | Two notes going down | 0.55 s |
| `victory` | You win | Four rising notes | 1.3 s |
| `defeat` | You lose | Four falling notes | 1.5 s |

## Draft room: a pick's reveal

The four play in order over about four seconds as a pick is shown to the room.

| Sound | Plays when | Today | Length |
|---|---|---|---|
| `rumble` | The face-down card shakes | Low rumble | 0.55 s |
| `shimmer` | It flips over; also when you turn the room's sound on | Bright sparkle | 0.5 s |
| `reveal` | The card lands big | Deep hit with a chord | 1.4 s |
| `whoosh` | The card flies off to its drafter | Long rising whoosh | 0.6 s |

## Nothing plays for

Drafting your own pick (beyond the reveal), a trade or a message arriving, a Gauntlet pick, a match result, or
anything on the league pages. If one of those should have a sound, it is a new name here first.

## Credits

None yet. One line per file once recordings are in: the sound, the author, the source link and the licence.

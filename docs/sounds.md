# Sounds

Every sound the site plays, for finding recordings to replace them (YGO-248).

Of the 30 sounds, 21 play recordings, and 2 of those (`land` and `spell`) are mixes of two recordings or a slowed-down one.
The files are in `frontend/public/sounds/` (AAC, trimmed and normalised; about 480 KB in all). They are fetched on the first
duel, not built into the page. `frontend/src/pages/duel/recordings.ts` holds each file's level. The other 9 (`summon`, `turn`,
`toGrave`, `tribute`, `chain`, `rumble`, `shimmer`, `reveal`, `whoosh`; the last two are the draft room's) are still
generated in the browser by `frontend/src/pages/duel/sound.ts`. Each sound has a name that the animations play, so replacing one
means giving that name a recording; nothing else changes. Credits are at the end.

The duel's Settings has three volumes: master, **Tunes** (`yourTurn`, `theirTurn`, `ace`, `victory`, `defeat`) and **Card
sounds** (everything else). Tunes and Card sounds are shares of the master volume, and the draft room follows them too.

## Levels (YGO-304)

The sounds are levelled against each other in three tiers, each with its own loudness (`frontend/src/pages/duel/levels.ts`):
**moments** (a hit, a summon, a Spell or Trap, a card breaking or Tributed, a negation, Life Points changing, a card
landing) at -27, **small sounds** (a draw, a Set, a flip, the attack's swing, a card to the Graveyard, a shuffle, dice,
a coin, a chain link, a phase, a turn) at -35, and the **tunes** at -29. Loudness is the loudest 100 ms, K-weighted (as
LUFS is), at the default volume. Before this the recordings had been set to match the made sounds they replaced, which
spread them over almost 30 dB: the hit, which every attack plays, was the loudest by far.

`cd frontend && npm run sound-levels` measures every sound (the real player into an offline context, in headless Chrome;
`CHROME=<path>` picks the browser) and prints, for each, its loudness, its tier's, and the level to set: a recording's
`gain` in `recordings.ts`, or a made sound's in `MADE_LEVEL`. A new sound: give it a tier in `TIER`, run it, set what it
says. No sound is raised more than 6 dB in one go, and the held ones aren't raised at all: `land`, `damage` and
`yourTurn`, which Theo turned down by ear, and the eight raised partway in YGO-304 (`trap`, `tribute`, `attack`,
`toGrave`, `shuffle`, `dice`, `phase`, `turn`), so the rest of their way is by ear too.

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

## Where to look

- **[Kenney](https://kenney.nl/assets/category:Audio)**: everything is CC0 (no credit needed), and its packs sound
  alike, which matters more than any one sound being great. Start here:
  - *Casino Audio*: card slides, placing, shuffles, chips, dice (`draw`, `set`, `flip`, `shuffle`, `coin`, `dice`).
  - *Impact Sounds*: thuds and punches (`land`, `hit`, `set`).
  - *Interface Sounds*: ticks and blips (`phase`, `turn`).
  - *Music Jingles*: short stingers (`victory`, `defeat`, `yourTurn`, `theirTurn`).
- **[Freesound](https://freesound.org)**, filtered to CC0, for what Kenney lacks: glass, magic whooshes, bells.
  Quality varies a lot, so listen to several.
- **[Pixabay sound effects](https://pixabay.com/sound-effects/)**: free to use, no credit needed; good cinematic
  hits and risers (`ace`, `reveal`, `summon`).
- **Sonniss's yearly free game audio bundle**: several GB, free for commercial use with no credit; very high
  quality, but a lot of digging.
- Nothing taken from the Yu-Gi-Oh games or the anime, however many "Yu-Gi-Oh summon sound" uploads there are.

## What to search for

| Sounds | Search for |
|---|---|
| `draw`, `set`, `flip`, `shuffle` | "card slide", "card place", "card flip", "card shuffle", "paper flick" |
| `land`, `hit` | "impact thud", "punch heavy", "body hit", "deep impact" |
| `summon`, `ace`, `reveal` | "magic summon", "cinematic hit", "riser impact", "boom with reverb", "power up" |
| `shatter` | "glass shatter short", "crystal break", "ice break" |
| `tribute` | "magic dissolve", "energy absorb", "soul whoosh" |
| `toGrave` | "whoosh down", "fade swish", "disappear" |
| `attack`, `whoosh` | "sword whoosh", "swoosh fast", "air swipe" |
| `damage`, `negate` | "hurt buzz", "energy zap down", "error buzz", "power down" |
| `gain` | "heal", "restore chime", "potion" |
| `chain` | "bell hit", "chime single", "magic bell" |
| `coin`, `dice` | "coin flip", "coin spin", "dice roll" |
| `rumble`, `shimmer` | "rumble low", "earthquake short", "sparkle", "magic twinkle" |
| `yourTurn`, `theirTurn`, `victory`, `defeat` | "notification up", "jingle win", "jingle lose", "stinger" |

- **Big moments first:** `summon`, `ace`, `reveal`, `victory`, `defeat` and `hit` are where generated sounds show
  most. Small ones (`phase`, `turn`, `flip`) can stay generated; they're barely noticed.
- **Too long beats too short:** files are trimmed and their volumes matched when they're wired in.
- **Keep the link** next to any file that asks for credit; it goes in Credits below.

## The sounds

Lengths are approximate.

## Duel: cards

| Sound | Plays when | Today | Length |
|---|---|---|---|
| `draw` | A card goes from the deck to a hand | Short paper swish | 0.1 s |
| `land` | A monster is Normal Summoned, or another face-up card lands | Low thud with a slap | 0.3 s |
| `spell` | A Spell Card is activated | Recording | 0.5 s |
| `trap` | A Trap Card is activated, a Set card springing face-up | Recording | 0.3 s |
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

Kenney's packs are CC0 (no credit needed; credited anyway). The Pixabay files are under the
[Pixabay Content License](https://pixabay.com/service/license-summary/): free to use, no credit needed.

| Sound | Recording | Author | Source |
|---|---|---|---|
| `draw` | card-slide-5 | Kenney | [Casino Audio](https://kenney.nl/assets/casino-audio) |
| `land` | impactSoft_heavy_000 + forceField_000, low-passed | Kenney | [Impact Sounds](https://kenney.nl/assets/impact-sounds), [Sci-fi Sounds](https://kenney.nl/assets/sci-fi-sounds) |
| `spell` | impactBell_heavy_000, slowed to 0.8x | Kenney | [Impact Sounds](https://kenney.nl/assets/impact-sounds) |
| `trap` | Synth bass drop impact | freesound_community | [Pixabay](https://pixabay.com/sound-effects/synth-bass-drop-impact-14706/) |
| `set` | card-place-2 | Kenney | [Casino Audio](https://kenney.nl/assets/casino-audio) |
| `ace` | Suspense sting (cellos) | chisper | [Pixabay](https://pixabay.com/sound-effects/suspense-sting-cellos-641770/) |
| `flip` | bookFlip3 | Kenney | [RPG Audio](https://kenney.nl/assets/rpg-audio) |
| `shatter` | Small rock break | lordsonny | [Pixabay](https://pixabay.com/sound-effects/small-rock-break-194553/) |
| `shuffle` | card-fan-1 | Kenney | [Casino Audio](https://kenney.nl/assets/casino-audio) |
| `attack` | Funny swish | freesound_community | [Pixabay](https://pixabay.com/sound-effects/funny-swish-101878/) |
| `hit` | metal_bash3 | freesound_community | [Pixabay](https://pixabay.com/sound-effects/metal-bash3-46584/) |
| `damage` | Turning down power | freesound_community | [Pixabay](https://pixabay.com/sound-effects/turning-down-power-48657/) |
| `gain` | Cheerful ping | koiroylers | [Pixabay](https://pixabay.com/sound-effects/cheerful-ping-356011/) |
| `negate` | 049 | voxmusic | [Pixabay](https://pixabay.com/sound-effects/049-375660/) |
| `coin` | Coin flip shimmer | freesound_community | [Pixabay](https://pixabay.com/sound-effects/coin-flip-shimmer-85750/) |
| `dice` | dice-throw-1 | Kenney | [Casino Audio](https://kenney.nl/assets/casino-audio) |
| `phase` | click3 | Kenney | [UI Audio](https://kenney.nl/assets/ui-audio) |
| `yourTurn` | Sliding notes synth intro | squarebun | [Pixabay](https://pixabay.com/sound-effects/sliding-notes-synth-intro-316786/) |
| `theirTurn` | Showdown sting | freesound_community | [Pixabay](https://pixabay.com/sound-effects/showdown-sting-99978/) |
| `victory` | Synth sting | freesound_community | [Pixabay](https://pixabay.com/sound-effects/synth-sting-94734/) |
| `defeat` | Horror sting | chisper | [Pixabay](https://pixabay.com/sound-effects/horror-sting-641761/) |

The Pixabay links are built from the downloaded files' names (author-title-id); a link that has moved can be found by its id.

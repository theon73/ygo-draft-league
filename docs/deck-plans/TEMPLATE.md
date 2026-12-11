# Deck plan: <Deck name> (`<plan-id>`)

Copy this file to `docs/deck-plans/<plan-id>.md` for each new bot deck. Fill in what you have an opinion on and delete
the rest: anything left out is decided by the general card rules (docs/bot-card-rules.md). `demise.md` is the worked
example.

## Deck

- Bot deck name on the Bot Decks page: `[Bot] ...`
- Folder / format:
- List exported as .ydk to: `backend/duel-service/src/spike/decks/<plan-id>.ydk`
- Win condition in one sentence:
- Key cards (never discard, never use as a cost):
- Spare cards (discard / tribute / pitch these first, in order):

## Baseline (before the plan)

From `backend/`: `./gradlew :duel-service:duelSim --args="duel-service/src/spike/decks/<plan-id>.ydk duel-service/src/spike/decks/<opponent>.ydk duels=200"`
(paths are relative to `backend/duel-service`, so from there use `src/spike/decks/...`).

| Opponent deck | Duels | Win rate | Notes |
|---|---|---|---|
| gauntlet-player-10 | 200 | | |
| gauntlet-player-19 | 200 | | |
| gauntlet-player-20 | 200 | | |

## Rules

Write each rule as **when / do / unless**, one card or decision per bullet. Orders of preference as numbered lists.
Say "always" and "never" when you mean it. Group them under whichever headings fit; these are the ones Demise needed.

**Opening hand / fixing the hand** (what counts as a bad hand; searchers: what to fetch, in what order; discards)

- When ..., do ..., unless ...

**Main Phase sequencing** (what to play first; what to hold back; when to go all in)

-

**Removal and board wipes** (what's worth answering; what to clear first)

-

**Costs and tributes** (what to pay with, in order)

-

**Combat** (attack order; what to attack into; when not to attack)

-

**Set and chain** (which Traps / Quick-Plays to Set, and when to fire them)

-

**End Phase** (positions; what to keep in hand)

-

**Going second vs going first** (anything different)

-

## Misplays seen

From bot duels with "see everything" on, or replays. One line each: turn, what it did, what it should have done.
These become tests.

| Duel / replay | Turn | Bot did | Should have |
|---|---|---|---|
| | | | |

## Open questions

-

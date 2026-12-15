# Human-vs-human duels: spike (YGO-148)

The question (Theo, 2026-12-07; [duel-sim-plan.md](duel-sim-plan.md#tickets), "Later (spike)"): how complex and how
costly would it be for two people to play a live duel in the app, so Gauntlet matches are played here and their results
recorded automatically instead of reported?

## Verdict: go

The hard part already exists. The duel service was built for humans on sockets (YGO-110), and nothing in it assumes
the opponent is a bot. A prototype test now plays **two humans against each other over two real sockets**, start to
finish, with a disconnect and reconnect in the middle. It passes with no change to the service. What's missing is all
in the league app and the duel screen: setting up a match between two people, the clock, and recording the result.
Hosting cost doesn't change at our scale.

## What the prototype showed

Tests: `DuelSocketTest.twoHumansPlayEachOtherOverTheirOwnSockets` and `eitherHumanMayConcede` (in `engineTest`).

- **Both seats human:** a `DuelSpec` with two `HUMAN` players is accepted; each player gets a token for their own
  seat. Each sees their own hand and only the other's count.
- **The other player's moves arrive as steps**, the same playback the screen uses for the bot's turn today, followed by
  the new state. Both players' states stay in step (same `seq` after every answer).
- **A player who drops and reconnects** gets the same board back while the duel goes on.
- **Either player can concede**, on their own turn or not; both see the same result.
- **A whole duel:** 204 answers from the two players in about 1 second (about 5 ms per answer, saving to Postgres
  included), so the service's work is negligible next to people's thinking time.
- **Two harmless quirks:** when the second player connects, both players get the current state again (a duplicate the
  screen already ignores). The answer log also records the "respond?" prompts passed automatically for a player
  (532 entries for those 204 answers), as it does in bot duels.

## Cost

- **CPU:** about 5 ms per answer. Even with every league member in a duel at once, that's idle time.
- **Memory:** a duel in progress takes about 2 MB of native memory plus its share of the 256 MB heap. That cap allows
  dozens of duels at once, against maybe five for our league on a busy night.
- **One instance:** a duel in progress lives in one server's memory, so the duel service has to stay a single Railway
  instance. That's what we run today, and it's fine well beyond our scale.
- **Database:** one row per answer, the same as bot duels.

Expected change to the Railway bill: none measurable (today about $9–12 a month in total).

## What's left to build

In order, each one shippable on its own:

1. **Challenge and lobby** (medium). In a Gauntlet, two players whose decks are done can challenge each other (the
   same players who can record a match today). The other accepts; who goes first is decided by rock-paper-scissors
   (each picks, or a Random button), with a coin toss shown to both as an animation (Theo, 2026-12-07). The league app
   starts the duel with both seats human and records a `player_duel` row per player (today only player 0 has one).
   Notifications go through the inbox.
2. **Duel screen for a human opponent** (small). The opponent's name and avatar, "Waiting for <name>", and no bot
   wording. Playback of the opponent's moves already works.
3. **Clock, disconnects and respond modes** (medium). There is no time limit today: a bot never stalls, so it never
   needed one. Against a person, someone who walks away freezes the duel. This adds the optional turn clock, the rule
   for players who are away, and each player's respond mode (decisions below).
4. **Results into the Gauntlet** (medium). A finished duel is recorded as a game of the match, so a best-of-3 is up
   to three duels in a row. No report-and-confirm step, since the duel service decides the winner and the browser
   can't forge it. A **mutual void**: either player asks, the other agrees, and the game is struck. The duel service
   already has a `VOID` status, used when a duel can't be replayed.
5. **Docs:** the duel plan's "PvP stays on Dueling Nexus" (docs/duel-sim-plan.md, top and Scope) changes once this
   ships.

The deck editor (new modes, standard dueling) isn't needed for Gauntlet matches, since the drafted deck is the deck.
It stays a separate ticket.

## Decisions (Theo, 2026-12-09)

1. **Clock: a setting.** On or off, and when it's on, how long a turn may take. How running out is handled (lose the
   duel, or the turn ends) is still to settle when the clock is built.
2. **Disconnects: a player can rejoin.** The prototype shows it: reconnecting gives the same board and the duel goes
   on. With the clock on, it keeps running while they're away. With it off, proposed: after a few minutes away (say
   5), the opponent may claim the win or wait; the mutual void covers a real technical problem.
3. **"Respond?" prompts: each player chooses how they're asked**, a setting of their own:
   - **Automatic** (today's behaviour): asked only when they have a card they could use; otherwise passed at once.
   - **Manual:** asked at every chance to respond, usable card or not.
   - **Bluff:** passed for them as in Automatic, but after a short random pause, so the opponent can't tell a pass
     from a decision.

   Proposed default: Automatic, as in bot duels. The setting can sit on the duel screen, so it can be changed
   mid-duel.
4. **Matches: best of 1 by default, best of 3 as an option.** Each game starts from the match page, with the loser of
   the last game choosing who goes first; games are recorded as they finish. The Gauntlet already has a match-length
   setting for reported results (YGO-76: 1, 3 or 5, default 3); open: whether in-app matches use it (and its default
   becomes 1 for new Gauntlets) or get their own.

## Built (YGO-148)

Theo, 2026-12-09: build the general version now; Gauntlet results (recording matches, the mutual void) come later.

- **Player Duel** (Play menu, `/duels/players`): open a lobby with your deck and the rules (ban list, LP, starting
  hand, draws, best of 1 or 3, the turn clock, rock-paper-scissors or a coin toss). Share the lobby's link
  (`/duels/match/<code>`, anyone signed in can join) or invite friends and people you share a Gauntlet or league with
  (an inbox notification). The host is told when someone joins.
- **The match page**: joining with a deck, rock-paper-scissors (drawn icons; ties replayed; Random picks for you) or
  a coin toss the host calls heads or tails, animated for both; the winner of either chooses to go first or second
  (Theo, 2026-12-10), and in a best-of-3 the last game's loser chooses; the score and games with
  replays. A drawn or void game is decided afresh and doesn't count. Either player can forfeit between games; the host
  can close an open lobby. The page checks every 2 seconds for the other player's moves.
- **The duel screen**: the opponent's name, the turn clock (yours and theirs, the running one counting down), "Alice
  left 1:23 ago" and "Claim the win" after 5 minutes, and the Respond setting (Automatic, Bluff, Manual) in Settings.
  Results read right for either player (the screen used to assume you were player 0).
- **Code**: league app `duels.Matches` (+ `FirstTurn`, Spring-free), `api.duel.MatchController`, table `duel_match`
  (V64) and `player_duel.match_id`; duel service `TurnClock`, presence, claims, respond modes and the socket heartbeat
  (`DuelSessions`, `DuelSocket`); details in `backend/duel-service/README.md`.
- **Technical calls**: the clock lives in the duel service's memory (a replay restarts the turn's time); live updates
  on the match page are a 2-second poll (a lobby is short-lived; the duel itself is on its socket); PvP games aren't
  counted against the 3-unfinished-duels cap once a match is under way (its games must start).

Smoke test: two dev users in headless Chrome through lobby, join, a tied and a won round of rock-paper-scissors, a game
lost on time (the clock ran out for real), the loser's choice, a concession, a coin-toss match and a claimed win.

## Spectating (YGO-193)

Theo, 2026-12-15: anyone with a match's link can watch, live, with no delay; leagues get a fast track.

- **One link** (Theo): `/duels/match/<code>` is the link to share. Its players get their match; anyone else signed in
  watches it (an open lobby they could join offers "just watch" on the page). A game's own link (`/duels/<duelId>`,
  what a player's address bar shows) opened by anyone else leads to its match; a practice duel's is watched where it is
  (YGO-194).
- **Watching a match**: the spectator's page shows the score, what's happening
  between games (waiting for an opponent, rock-paper-scissors, who chooses first or second), and the game being played,
  live, on the duel screen in a watch mode: the host's side at the bottom, both players named, nothing to answer. The
  last game stays on screen with its result until the next one starts.
- **The neutral seat**: the duel service sends a spectator only what's public (neither hand, no Set card) and every move
  as steps, like a player's opponent sees them. Spectators can't open the players' replays.
- **Leagues**: a league match being played on the site says "watch" on its schedule and bracket tile, and the league's
  home page lists the matches being played right now ("Live now", looked at every 30 seconds), each one click to watch.
- **The turn clock pauses while both players are away** (Theo, 2026-12-15; spectators don't count): before, whoever's
  move it was could lose on time with nobody there, or get the turn's time back once the idle duel left memory,
  depending on the clock's length. One player away still doesn't pause it (their opponent can claim the win).
- **Practice duels against the bot** (YGO-194, Theo): a practice duel's own link (`/duels/<duelId>`) is the one to
  share ("Copy link to watch" on its player's screen). Its player plays; anyone else signed in watches it there from the
  same neutral seat, the player at the bottom and the bot's moves played out like a person's. A spectator never sees a
  site admin's revealed view. Hand tests and admins' test duels stay private. League app: `Duels.watchable`
  (`GET /api/duels/{id}/watchable`: a match's game names its match, a practice duel its player and the bot's deck) and
  `Duels.watchPractice` (`POST /api/duels/{id}/watch`).
- **Code**: duel service `EngineDuel.neutralBoard`, `Views.spectatorState`, spectator tokens (`DuelTokens.SPECTATOR`) and
  connections in `DuelSessions`; league app `Matches.watch` (`POST /api/duels/matches/{code}/games/{duelId}/watch`);
  frontend `WatchMatch` (MatchPage) and `WatchScreen` (DuelPage).

# AI tools: the league brief and a Claude connector

Players already plan with AI assistants outside the app. Theo's league runs a Claude project with read access to the
league spreadsheet (rosters, schedule, pool, ban list), and he asks it things like "help me prepare for my match this
week" or "what should I look at on free agency for my matchup against Zach?". The app holds all of that data, better
structured, and more besides: card text and effect tags, ownership history, saved decks, the duel sim. This doc covers
getting that data to the assistant, in two levels:

1. **The league brief** (YGO-173, built): files a player downloads and adds to a Claude project. A snapshot.
2. **A Claude connector** (designed here, not built): an MCP server in the backend that the assistant asks directly.
   Always current, and it can search the pool rather than read all of it.

A third level, tools only the app can offer (deck checks, combo odds, simulating a deck against a bot built from an
opponent's roster), comes after the connector, as more tools on it.

## 1. The league brief (YGO-173)

On the Rosters tab, **For AI tools** downloads two files; each player's roster page has **Download .ydk**.

- **League brief** (`<league>-brief.md`): when it was generated (UTC), the brief format version and the league's time
  zone; a short note telling the assistant how a draft league works and what the other file holds; the rules (status,
  pool cutoff, ban list, or a plain "none" when the league hasn't chosen one, copy limits, soft bans and "must own",
  match length, free agency and trade limits, that week 0 shares week 1's allowance, off weeks with their dates (YGO-180), deadline, tiebreakers); your week (this week's match, or that it's
  already played, your next match still to play, your other results against this opponent, and the free-agency claims
  and trades you have left); the standings; the schedule with every result and game note; every roster by card name;
  with the number of shared cards (YGO-174); and every claim and trade, newest first. Brief format 2 since YGO-179 (the
  pool file's `shared` column, shared cards in the brief and the .ydk). Dates are YYYY-MM-DD. About 10 KB for a 10-player league.
- **Card pool** (`<league>-pool.csv`): every card in the pool, one row each: passcode (the stable key), name, card
  type, attribute, type, level/rank/link, ATK, DEF, archetype, TCG release date, added by the league, the most copies
  a deck may play (0 when Forbidden or soft-banned), ban list status, soft-banned, must own, shared (YGO-174), who holds it, free agent
  (the Free agents page's rule), and the card's text. About 600 KB for a March 2008 pool, too big to paste into a chat
  but fine as a project file the assistant searches. It's both the free-agent list and the card text for the rosters.
  File names stay the same from one download to the next, so a newer file replaces the older one in a project; the
  brief's "Generated" line dates both.
- **Roster .ydk** (`<league>-<player>.ydk`): every card the player may play, as a deck file to build from (YGO-179):
  each held card at the copies they may play (its `max_copies`; cards at 0, such as Forbidden, soft-banned or out of
  the pool, are left out), then the shared cards at theirs under a `#shared cards` comment line, Main Deck then Extra
  Deck. Dueling Nexus, YGOPro and EDOPro import it. Any member can download any roster (rosters are public
  in a league), which also helps scout an opponent.

**What's in them is what you see in the app** (Claude's call, per the connector's visibility rule below): the files
are built from the same views as the app's pages, with the same access checks. Never another player's draft queue,
trade offers they're part of, or decks. Non-members get 404 like every league endpoint.

**Its limits:** it's a snapshot (download again after the week's moves), and the assistant reads the pool file
rather than querying it. Both are what the connector fixes. Not in it because the app doesn't have them yet: the
decklists played in each match.

**Theo's first review** (2026-12-13, read by his Claude project): fixed a brief that said "as the ban list says" on a
league with no ban list, "earlier this season" for a later week's result, a "this week" match already played, and
dates without a year; added the passcode, release date and added-by-league columns, the generated time and format
version, the moves left this week and the transaction log, and dropped the "×2 copies" wording (a roster holds each
card once and plays it up to its limit).

Code: `season.brief.BriefService`, `api.season.BriefController` (`GET …/brief`, `…/brief/pool`,
`…/rosters/{memberId}/ydk`). Tests: `BriefApiTest`.

## 2. A Claude connector (design)

### What it is

A **remote MCP server** (Model Context Protocol, the open standard Claude uses for connectors) served by the backend,
read-only. A player adds it once as a custom connector in claude.ai (it then works in the Claude apps too) or in
Claude Code, signs in with their usual account, and from then on any chat can ask about their leagues. Other MCP
clients work the same way.

### Tools

Each takes a league (by name or id; optional when you're in only one) and returns compact text or JSON, paged where
lists can be long. They answer as the signed-in player, so "you" works as in the app.

| Tool | Returns |
| --- | --- |
| `my_leagues` | Your leagues: name, status, week, your role |
| `league_overview` | The brief's top: rules, your match this week, standings |
| `roster` | A player's cards (default: yours) with stats, limit and how each was acquired; text on request |
| `search_pool` | The pool filtered like the Pool tab (text search in name or card text, card kind, attribute, type, level, ATK/DEF ranges, archetype, ban status, holder: free agents, yours, a player's, anyone's), 25 a page |
| `card` | One card: full text, limit, flags, who holds it, ownership history this league |
| `schedule` | Weeks and matches (all, or one player's), results and game notes |
| `transactions` | Claims, drops and trades, newest first, optionally since a week |
| `draft_board` | During the draft: picks so far, who's on the clock, and your own queue |

`search_pool` is the reason for the connector: "which free agents can deal with Zach's Spellcasters?" becomes the
assistant reading Zach's roster, then searching free agents for removal and floodgates, with no 600 KB file in the
way. The tools reuse the services the pages use (`PoolService.cards` with `PoolQuery`, `RosterService`,
`ScheduleService`, `StandingsService`, the transaction feed), so the filters and the rules are the app's.

Later, as more tools: `check_deck` (a deck list against your roster and the league's rules), `combo_odds`, and
`simulate` (a deck against a bot playing a deck built from an opponent's roster, via the duel service).

### Visibility

The connector sees exactly what the player sees in the app, nothing more: every tool runs as the signed-in user
through `LeagueAccess` / `SeasonAccess`, like the pages. Not exposed: other players' draft queues, trade offers between
other players, anyone's decks, admin data, other leagues. Read-only in v1: no picks, claims or trades through the
assistant.

### Sign-in (OAuth)

Remote connectors sign in with OAuth 2.1, as the MCP authorization spec describes. The backend becomes an
authorization server alongside its existing Google login:

- `/mcp` is a protected resource: it publishes its metadata (RFC 9728) and answers unauthenticated calls with 401 and
  a pointer to it.
- The authorization server (Spring Authorization Server, part of Spring Security) publishes its metadata (RFC 8414)
  and accepts dynamic client registration (RFC 7591), which is how claude.ai registers itself; PKCE is required.
- The player signs in as usual (Google), then sees a consent page: "Claude wants to read your leagues on YGO Draft
  Duel". One scope, `leagues:read`.
- Access tokens are short-lived and tied to the user; refresh tokens are revocable. A **Connected apps** page in the
  account menu lists what's connected and disconnects it.
- Nothing Google-issued is kept, as today (PLANNING.md §5, auth).

### Building it

- **MCP server:** the official MCP Java SDK, or Spring AI's MCP server starter on top of it, with the Streamable HTTP
  transport, mounted in the existing app at `/mcp`. Check Spring AI's Spring Boot 4 support when building; the SDK
  alone is the fallback.
- **Tickets, in order:** (a) the OAuth server, consent page and Connected apps; (b) the MCP endpoint with the tools
  above; (c) the later tools. (a) is the larger part.
- **Testing:** the MCP Inspector against a local server, then claude.ai against production.
- **Privacy page:** a line that a player who connects an assistant sends their view of the league to that assistant's
  provider, at their request.

### For Theo to decide before it's built

1. **Fairness:** every member gets the same access, so it's on for every league. Should an owner be able to turn it
   off as a house rule? (Claude's suggestion: not in v1; the brief can already be downloaded by anyone.)
2. **Read-only:** v1 makes no changes (no "claim this free agent for me"). Agreed?
3. **Decks:** players' decks stay private to their owners. Does your league share decks with opponents at any point
   (after a match, say), which a tool could then show?

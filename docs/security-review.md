# Security review (YGO-288, 28 Dec 2026)

**Every finding below is fixed (YGO-289 to YGO-297, 28 Dec)**, except 16 (left as it is: Theo's call) and the second
half of 27 (moving the Cloudflare token into the `production` environment). This file stayed out of the repository
until the high and medium ones were fixed, since it listed ways to break the site.

## Fixed so far

- **YGO-289** (1, 2, 7, 21, 29):
  - An upload's shape is cut out while it's decoded, and only the cut is scaled.
  - Uploads must be PNG, JPEG or WebP, at most 16 megapixels.
  - At most 3 pictures are decoded at once, and full slots are refused before decoding.
  - Decoding happens outside the database transaction.
  - A file is served only while its upload row exists.
  - Card names are normalised once per import; lists are capped at 500 lines of 200 characters; only the first 50
    unmatched lines get suggestions.
  - Request bodies are capped at 1 MB, 16 MB for admin tools (multipart keeps its 6 MB).
  - **Checked live:** the 1 × 500 px mat stores in 1.4 s and the server stays up; 500 junk lines against the real
    catalog answer in 0.5 s; a 2 MB body gets 413.

- **YGO-290** (5):
  - A request waits at most 5 s for an image that isn't stored, and at most 32 wait at once. The rest get 503 +
    Retry-After at once, while their fetch carries on, so the page's retry finds the image stored.
  - At most 300 fetches queue; past that, a request is refused without queueing.
  - **Checked live:** 80 requests for unstored images at once; an ordinary request answered in 2–3 ms throughout.

- **YGO-291** (3, 4, 15, 23, 33; 16 dropped, Theo):
  - New duels shuffle from the seed through HMAC-SHA256, one stream per deck and one for the core
    (`DuelSpec.shuffle` 2). What a player sees gives away neither the seed nor the other deck. Old duels keep the old
    shuffle (absent = 1), so they still replay.
  - A finished game's replay is sealed while its match goes on, or while its Gauntlet is open with private picks: each
    step as the player saw it live, and only their own deck listed. The replay bar says so.
  - Deck cards in a prompt (a search) show position 0, not their real place in the deck.
  - The hidden-deck check decodes the address's deck id, as the controller does.
  - Non-admins can't pick a hidden bot deck as their opponent by its id, in a check or a duel (404).

- **YGO-292** (6, 13, 14, 17, 24):
  - A site invite joins once: used before and still in, it answers as before; used and since removed, or closed, 410.
    Removing a member closes their waiting site invites to that league.
  - An archived league takes no result from a site match (none recorded, no game started), and auto-confirm passes
    its reports by.
  - Deleting an unfinished Gauntlet bot duel records a loss (Theo); a finished one not yet recorded is recorded as it
    ended.
  - A game against a person can't be deleted as a duel (409): a casual match's unfinished game goes through its
    match, as before.
  - The admin flag is checked against the allowlist on every request: someone taken off `APP_ADMINS` is an ordinary
    user from their next request, without signing out.

- **YGO-293** (8, 9, 22, 25):
  - Each duel socket has an outbox and its own (virtual) thread to write it. A socket that stops reading fills only
    its outbox, and is closed 256 messages behind; nothing waits on its writes holding the duel's lock.
  - The duel's lock is a `ReentrantLock`: the turn-clock check and the idle sweep pass a duel that's busy (a hung
    engine call) instead of waiting on it. The scheduler has three threads; the heartbeat's "left the duel" runs off
    it.
  - A duel takes 20 spectators and 4 sockets per player. A socket may send 10 messages a second (40 at once); past
    that it's closed.
  - Two replays are rebuilt at once; past that, 503 "Replays are busy: try again in a moment".
  - A duel takes at most 60 Main Deck and 30 Extra Deck cards: the duel service refuses more, and the lobby says so
    first.
  - Starting a duel and counting the unfinished ones happen under one lock per user, so a burst can't pass the cap of
    three.
  - Each person has at most 10 live streams open in each kind (inbox, draft, messages); one more ends the oldest.
  - A socket token connects once (a nonce in it); tokens from before it are refused, and the page fetches a new one.
  - Not done: a cap on duels per user held in the duel service's memory, which doesn't know users. The caps per duel
    and the 10-minute idle close bound it for now.

- **YGO-294** (11, 12, 18, 19, 20, 26, 27, code side):
  - Backups leave out the sign-in sessions' rows (`--exclude-table-data='spring_session*'`). Webhook URLs stay in,
    since a restore needs them.
  - Spring Boot 4.0.0 → 4.0.11. `.github/dependabot.yml` proposes Gradle, npm, Actions and Docker updates weekly
    (patches grouped).
  - The Worker: no cookies or Authorization to the duel service; client `X-Forwarded-*` dropped before the backend;
    pages and files get a CSP (own scripts only, no inline; images from here, the card domain and Google avatars;
    `frame-ancestors 'none'`), HSTS, nosniff, `X-Frame-Options`, Referrer-Policy and Permissions-Policy. The inline
    theme script is now `/theme-init.js`. The smoke test checks the headers.
  - No `workers.dev` or preview copy of the site (`wrangler.jsonc`).
  - Dev Postgres and the dev backend listen on 127.0.0.1 only.
  - Third-party actions pinned to commit SHAs (the commit each tag points at now). The deploy job already runs in the
    `production` environment.
  - Left for Theo (dashboards): 10 (a role of its own for the duel service), moving the Cloudflare secrets into the
    `production` environment limited to `main`, and the checks below. The secret header (26) is YGO-296.

- **YGO-295** (28, 30, 31, 32):
  - Names in Discord messages can't mention (`<` escaped) or link (`://` broken by a zero-width space); messages
    post without link previews; a webhook name Discord refuses ("discord", "clyde") posts as "Draft league".
  - Usernames are NFKC-normalised; Latin, Greek and Cyrillic can't be mixed in one; a few are reserved (admin,
    moderator, staff, support, system, official, the site's name, bot). Keeping the name you have is always fine.
    First and last names refuse control and invisible characters.
  - Asking, cancelling and asking again notifies once a day.
  - The public catalog summary shows a failed sync's error to site admins only.

- **YGO-296** (26, the rest): the Worker adds a secret `X-Origin-Secret` header (a Worker secret) and the backend answers
  404 to any request without it, except Railway's health check (`api/OriginSecret`, compared in constant time; two
  values accepted at once, for changing it). Off until `ORIGIN_SECRET` is set on both sides: Worker first, then Railway
  (`docs/deploy.md` section 4). The smoke test notes the direct address still answers until then, and checks it
  refuses after. Turned on by Theo, 28 Dec.

- **10** (Theo, in Railway, 28 Dec; YGO-297 writes it into `docs/deploy.md`): the duel service signs in as
  `duel_service`, a role that owns schema `duel` and nothing else, not as the superuser `postgres`. Checked: the role
  isn't a superuser, owns the schema and its three tables, and can't read `public.app_user`; duels play. Restoring a
  backup (`--no-owner`) hands the duel tables to `postgres`, so `deploy.md` §8 now gives them back. Not done: the
  league backend still signs in as `postgres` (lower risk: it runs no player-supplied scripts or native code).

## How it was done

Four read-only passes over the code, one per area:
- league access and sign-in;
- uploads, images and outside services;
- the duel service and the league app's side of duels;
- the frontend, the Worker, hosting, CI and secrets.

Nothing was run against the live site. I re-read the code behind every high and medium finding myself. Each finding
says whether it was traced end to end (**confirmed**) or follows from the code but wasn't tried (**likely**).

**Grades:**
- **Severity:** what an attacker gets.
  - **Critical:** take over accounts or data.
  - **High:** take the site down, or cheat at will.
  - **Medium:** real harm with limits.
  - **Low:** small harm or unlikely.
  - **Info:** worth knowing.
- **Exploit:**
  - **Easy:** one request or a few clicks.
  - **Moderate:** a script or some setup.
  - **Hard:** real expertise, or another bug first.
- **Fix:**
  - **S:** under an hour.
  - **M:** a few hours.
  - **L:** a day or more.

**Bottom line:**
- No critical findings. No way found to take over an account, read another league, forge a result or act as
  another player.
- Access checks are consistent: every league and season endpoint goes through LeagueAccess / SeasonAccess.
- No secrets in git, and no XSS paths.
- The real risks are of three kinds:
  - **Denial of service:** any signed-in player can crash or freeze the backend with one crafted upload or deck
    import.
  - **Hidden information in duels:** replays show too much too early, and the shuffle can be predicted by someone
    determined.
  - **Hosting hardening.**

## All findings, ranked

| # | Finding | Severity | Who | Exploit | Fix | |
|---|---|---|---|---|---|---|
| 1 | A narrow sleeve/mat upload crashes the backend | **High** | signed in | easy | S | confirmed |
| 2 | A junk deck import ties up a CPU and a DB connection for minutes | **High** | signed in | easy | S–M | confirmed |
| 3 | Predictable deck shuffle reveals both decks' order | **High** | a player in the duel | hard | M | likely |
| 4 | Replays show the opponent's whole deck mid-match or mid-Gauntlet | **Medium** | the opponent | easy | S | confirmed |
| 5 | Requests for uncached card images can tie up every server thread | **Medium** | anyone | easy | S | likely |
| 6 | A removed member rejoins with their old site invite | **Medium** | ex-member | easy | S | confirmed |
| 7 | Big-but-allowed pictures can still run the backend out of memory | **Medium** | signed in | easy | S | confirmed |
| 8 | A slow spectator socket freezes a duel and every turn clock | **Medium** | anyone with a watch link | moderate | M | likely |
| 9 | No limits on finished duels held open, replays, socket messages, deck size | **Medium** | signed in | easy | S–M | confirmed |
| 10 | The duel service has full database rights (probably superuser) | **Medium** | after an engine exploit | hard | S–M | confirmed |
| 11 | Nightly backups contain live session ids and webhook URLs | Low–Med | whoever gets a dump | moderate | S | confirmed |
| 12 | Spring Boot pinned at 4.0.0, no Dependabot | Low–Med | — | — | S | likely |
| 13 | Results can still be recorded in an archived league | Low | its two players | easy | S | confirmed |
| 14 | Deleting a Gauntlet bot duel before it ends erases the loss | Low | Gauntlet player | easy | S | confirmed |
| 15 | Hidden [Bot Decks] decks readable through a percent-encoded id | Low | signed in | moderate | S | likely |
| 16 | Practice duels can borrow any ended Gauntlet's decks, members or not | Low | signed in | easy | S | confirmed |
| 17 | Admin rights outlive removal from APP_ADMINS (up to 90 days) | Low | an ex-admin | easy | S | confirmed |
| 18 | The Worker forwards the site's session cookie to the duel service | Low | after a duel-service exploit | hard | S | confirmed |
| 19 | Local dev database and dev backend listen on the whole network | Low | same Wi-Fi | easy | S | confirmed |
| 20 | Pages have no security headers (CSP, HSTS, frame-ancestors…) | Low | needs another bug | — | S | confirmed |
| 21 | JSON request bodies have no size limit | Low | signed in | easy | S | likely |
| 22 | No cap on live-update (SSE) streams per user | Low | signed in | easy | S | likely |
| 23 | Deck-search prompts send your deck cards' real positions | Low | a player | — | S | confirmed |
| 24 | `DELETE /api/duels/{id}` works on league and Gauntlet match games | Low | a player | easy | S | confirmed |
| 25 | Duel socket tokens are reusable and sit in the URL | Low | whoever reads logs | hard | S | likely |
| 26 | The Railway address skips the Worker; forwarded headers trusted from anyone | Low | anyone | easy | S–M | confirmed |
| 27 | The Cloudflare deploy token is readable by any branch's workflow | Low | push access | moderate | S | likely |
| 28 | Discord posts show names as links or mentions; a "discord" league name loses every post | Low | member | easy | S | confirmed |
| 29 | A removed upload can stay reachable if the R2 delete fails | Low | — | hard | S | confirmed |
| 30 | Lookalike usernames (Cyrillic "Тheo"), invisible and direction-flipping characters in names | Low | signed in | easy | S | confirmed |
| 31 | Friend-request notification spam | Low | shares a league | easy | S | confirmed |
| 32 | A failed catalog sync's raw error is shown to visitors | Low | anyone | — | S | confirmed |
| 33 | Hidden bot decks can be chosen as a practice opponent by id | Info | signed in | moderate | S | confirmed |

**Info, nothing to fix unless you want to:**
- Worker logs record duel tokens and invite codes, which are in URLs.
- With the default automatic "respond?" setting, a pause tells you the opponent can respond. EDOPro behaves the same,
  and the Bluff setting covers it.
- Gauntlet bot duels let the player set the bot's LP to 1. They count for nothing.

## The findings

### 1. A narrow sleeve or mat upload crashes the backend: High, easy, S
`cosmetic/CosmeticImages.java` (`toWebp`, `downscale`)

**What's wrong:** the picture is scaled so both sides cover the target, and only then cropped. The 50-megapixel cap
applies to the upload, not to that scaled copy.
- A 1 × 500 px PNG (about 100 bytes) sent as a mat scales by 1600, to 1600 × 800,000 px: about 5 GB.
- That throws `OutOfMemoryError`, which the `catch` doesn't stop, and the Dockerfile's `-XX:+ExitOnOutOfMemoryError`
  ends the JVM.
- The site is down until Railway restarts it, and it can be repeated at will.
- The browser's cropper doesn't stand in the way: it's one direct POST.

**Fix:**
- Cut the target's shape out of the source first, then shrink it.
- Refuse shapes far from the target, say more than 4× off.

### 2. A junk deck import ties up a CPU and a DB connection for minutes: High, easy, S–M
`deck/DeckService.resolve`, `banlist/CardNameIndex.suggest`

**What's wrong:**
- Every import loads the whole card table and builds a new name index.
- Each line that matches no card re-normalises all ~13,000 card names (Unicode normalisation plus two regexes), and
  does it twice.
- A 50,000-character list of junk lines repeats that hundreds of millions of times, inside a transaction.
- About 10 of these in parallel hold every pooled database connection, and the whole site stops answering.
- A smaller contributor: a regex in `DeckLists` (`COUNT_LAST`) backtracks badly on long lines of spaces.

**Fix:**
- Normalise the names once, when the index is built, and cache the index until the next catalog sync.
- Cap lines (about 300) and line length (about 120).
- Cap suggestions to about 50 problems.
- Resolve outside the transaction.
- Make the regex possessive.

### 3. Predictable deck shuffle reveals both decks' order: High, hard, M
`duel-service/.../engine/DuelEngine.java:135`

**What's wrong:**
- Both Main Decks are shuffled by one `java.util.Random`, seeded from the duel's seed.
- `java.util.Random` keeps only 48 bits and can be stepped forwards and backwards.
- Your opening hand and draws are its outputs, and so are deck positions in a search prompt (see 23). With your own
  list's order, which a finished replay shows, a script can recover the generator in seconds.
- From there it gives your draw order and the opponent's whole opening hand and draws, if you know their list (see 4).
- Not demonstrated: it's a known technique, but it takes a custom script.

**Fix:**
- Shuffle each seat with a strong generator keyed by a secret per duel.
- Keep the old shuffle for existing duels, so their replays still play back the same.
- Fix 23 alongside.

### 4. Replays show the opponent's whole deck mid-match or mid-Gauntlet: Medium, easy, S
`duels/Duels.replay`, duel service `DuelSessions.replay`

**What's wrong:** a replay is allowed once that one duel has finished, and it includes the opponent's full Main and
Extra Deck lists.
- **In a best-of-3:** game 1's replay hands over the opponent's exact deck before game 2. Real side-decking hides it,
  and so does `changeDeck`'s own rule: "your opponent isn't told".
- **In an open Gauntlet,** whose picks are meant to stay private until it ends: challenge a rival, concede on turn 1,
  open the replay, and you have their deck.

**Fix:** until the match (or the Gauntlet's private phase) is over, leave the opponent's deck lists and hidden cards
out of the replay, or refuse it. **Your call:** see "Questions for Theo".

### 5. Requests for uncached card images can tie up every server thread: Medium, easy, S
`image/CardImageService` (waits up to 20 s), with the fetch throttle at 5 a second

**What's wrong:**
- A request for an image that isn't stored yet holds its thread while it waits its turn at YGOPRODeck.
- Many variants are never warmed: cover crops, most art crops and alternate arts.
- A signed-out script asking for about 10 new ones a second fills all 200 threads, and the site stops answering, for
  hours.

**Fix:** if the image isn't stored and its fetch isn't already running, answer 503 with Retry-After at once. Or cap the
waiters, or turn on virtual threads.

### 6. A removed member rejoins with their old site invite: Medium, easy, S
`inbox/SiteInvites.accept`, `league/LeagueMembership.joinByInvite`

**What's wrong:**
- Accepting refuses only invites you declined. An already-accepted invite runs the join again, and the join adds
  anyone who isn't currently a member.
- So a removed member posts `/api/site-invites/{id}/accept` (the id is in their own inbox) and is silently back. The
  owner isn't told.
- Invites that archiving closed work too, and they bypass the archived-league guard.

**Fix:**
- Act on pending invites only. Already accepted and already a member: answer OK without joining. Anything else: 410.
- When a member is removed, close their site invites for that league.

### 7. Big-but-allowed pictures can still run the backend out of memory: Medium, easy, S
`cosmetic/CosmeticImages.decode`, `cosmetic/Cosmetics`

**What's wrong:**
- Any image format ImageIO knows is accepted, TIFF and BMP included.
- A flat-colour 7071 × 7071 PNG is tiny on the wire but about 400 MB once decoded. 10–20 of them in parallel end the
  JVM, as in 1.
- The upload-slot check comes after decoding, so a user with all six slots full can keep sending.

**Fix:**
- Accept PNG, JPEG and WebP only.
- Cap at about 16 megapixels: the browser already sends a cropped picture.
- Check the slots first.
- Allow only 2–4 decodes at a time.

### 8. A slow spectator socket freezes a duel and every turn clock: Medium, moderate, M
Duel service `DuelSocket`, `DuelSessions` (sends under the duel's lock), and Spring's one-thread scheduler

**What's wrong:**
- Every message to a duel's sockets is sent while holding that duel's lock. A watcher that stops reading blocks the
  send, up to about 20 s a message, and the player whose turn it is loses clock time.
- The heartbeat and the turn-clock check wait on those same locks on Spring's single scheduler thread, so one stalled
  duel stops clocks and away detection in every duel.
- The known engine hang (board: `engine-hang`) does the same, forever.
- There's no limit on spectator sockets per duel or per user.

**Fix:**
- Queue each connection's messages and send them outside the lock, closing a socket that falls behind.
- Limit spectators per duel.
- Give the scheduler its own threads, use `tryLock` in the sweeps, and add a watchdog on native calls.

### 9. No limits on finished duels held open, replays, socket messages, deck size: Medium, easy, S–M
- **Finished duels:** only three unfinished practice duels are allowed, and that check isn't atomic. Finished ones
  are unlimited, and any socket on a finished duel loads a full engine and keeps it in memory. Many held open run the
  duel service out of memory.
- **Replays:** each one replays the duel from the start, with no rate limit.
- **Socket messages:** no rate limit.
- **Deck size:** a deck can hold 12,000 cards, and nothing in the duel caps the Main Deck.

**Fix:**
- Cap sockets and in-memory duels per user.
- Rate-limit replays and socket messages.
- Cap the Main Deck at 60 for duels.
- Make the three-duel check atomic.

### 10. The duel service has full database rights: Medium, hard, S–M
`docs/deploy.md`: the duel service gets `${{Postgres.PGUSER}}`, which is normally the superuser `postgres`.

**What's wrong:** the duel service is the riskiest part. It runs a C++ engine and Lua scripts on players' input, and
it's public for the sockets. A bug there that gives code execution would get every league table, every session (sign
in as anyone, admins included), the webhooks, and through `COPY … TO PROGRAM` the database host.

**Fix:**
- Give the duel service its own role that owns only the `duel` schema.
- Ideally the backend's role isn't superuser either.
- Check in the Railway dashboard what PGUSER is.

### 11. Nightly backups contain live session ids and webhook URLs: Low–Medium, moderate, S
`backup/backup.sh` dumps everything, `spring_session` included.

**What's wrong:** anyone who gets a dump can sign in as any active user, with no Google login: from a leaked R2 token,
or a copy left on a laptop, which `deploy.md` suggests downloading.

**Fix:** `--exclude-table-data='spring_session*'`. Optionally, encrypt each dump to a public key before upload.

### 12. Spring Boot pinned at 4.0.0, no Dependabot: Low–Medium, S
`backend/build.gradle`

**What's wrong:** that's the release from about a year ago, so Tomcat, Spring Security and Spring Framework have
missed every patch since. The frontend's packages look current.

**Fix:** move to the latest 4.0.x or 4.x release, and add `.github/dependabot.yml` for gradle, npm, actions and docker.

### 13–33 in brief

- **13. Archived league:** a site match in an archived league still records a confirmed result, because the archive
  guard only covers `/api/leagues/**` (`ResultService.playable` / `siteMatch` / `recordPlayed`, auto-confirm). Refuse
  there when the league is archived.
- **14. Gauntlet bot duel delete:** deleting the duel before the last hit means `settle` records nothing, so a
  player can retry until they win. Refuse deleting an unfinished Gauntlet bot duel, or count it as a loss. **Your
  call.**
- **15. Encoded deck id:** `BotLibraryFilter` reads the deck id from the raw, still-encoded address, while Spring
  decodes it. `/api/decks/%43S4…` with the bots header skips the hidden-deck 404. Reading only. Decode first, or move
  the check into `DeckService`.
- **16. Ended Gauntlets:** in `Practice.opponent`, the "ended Gauntlet" branch has no membership check, and public
  ids can be enumerated, so decks from other people's private Gauntlets can be borrowed (and then read through the
  replay). Require membership.
- **17. Admin flag:** it's set at sign-in and kept in the session (30 days idle, 90 at most). Check the allowlist on
  each `/api/admin/**` request.
- **18. Worker cookies:** `toDuelService` passes the browser's headers on, cookies included, to the duel service,
  which never needs them. Strip `Cookie` and `Authorization`.
- **19. Dev servers on the network:** `docker-compose.yml` publishes Postgres on every interface, with password
  `ygoleague`, and the dev backend listens on all interfaces, with password-free dev login and admin alice. Use
  `127.0.0.1:5432:5432` and `server.address: 127.0.0.1` in the dev profile. Matters most when a copy of production is
  restored locally.
- **20. Security headers:** none are added to pages: CSP, `frame-ancestors`, HSTS, nosniff, Referrer-Policy. API
  responses get Spring's. Add them in the Worker. A strict CSP is easy here: no third-party scripts, one inline theme
  script.
- **21. JSON body size:** only multipart has a limit, so a few 100 MB JSON bodies exhaust memory. Add a body cap
  of about 1 MB, or Jackson's document-length limit.
- **22. SSE streams:** inbox, draft and trade event streams are uncapped per user. Close the oldest past about 10.
- **23. Deck positions:** a search lists your cards with their real deck positions, which feeds 3. Renumber them.
- **24. Deleting match games:** deleting your seat drops a game out of a match's list and win counts, and if both
  players delete an active game it's silently voided. Refuse for match games.
- **25. Socket tokens:** they're reusable for 10 minutes and sit in the query string (logs). Make them single-use, or
  send them in the first message.
- **26. Direct Railway address:** `*.up.railway.app` bypasses any Cloudflare rule, and `X-Forwarded-For` / `-Prefix` /
  `-Port` from the client pass through. Little to gain today: nothing uses the client IP. Strip those headers in the
  Worker, and have the backend require a secret header the Worker adds.
- **27. CI deploy token:** the Cloudflare token is a repository secret, so any pushed workflow can read it, and actions
  are pinned by tag. Move it into the `production` environment (main only) and pin third-party actions to commit SHAs.
- **28. Discord names:** a league name like `https://…`, `<@&role>` or `<#channel>` shows as a link or mention. Pings are
  already blocked. Discord also refuses webhook names containing "discord" or "clyde". Escape `<` and `://`, suppress
  link previews, and clean the webhook name.
- **29. Removed upload still served:** if the R2 delete fails after the row is gone, `/api/cosmetic-files/<key>` still
  serves the file and can't be removed again. Check that the row exists when serving.
- **30. Names:** any Unicode letter, compared only without case, so lookalike usernames are possible. Profile names
  allow control, invisible and direction-flipping characters. Normalise (NFKC), refuse mixed scripts and format
  characters, and reserve a few names.
- **31. Friend requests:** request → remove → request notifies the target every time. Group per sender, or add a
  cooldown.
- **32. Catalog sync error:** `/api/explore/summary` (public) returns `e.toString()` of a failed sync. Show the status
  and time only.
- **33. Hidden bot decks as opponents:** they can still be picked by id in `Practice.opponent`. Refuse for non-admins.

## Checked and sound

- **League access:**
  - Every league endpoint starts with `LeagueAccess.require`, every season endpoint with `SeasonAccess`. Seasons are
    checked against their league.
  - Commissioner-only and owner-only actions are enforced.
  - Nobody can pick, trade, claim, report or confirm for someone else, and ids are checked against their parent (no
    IDOR found).
- **Invites:** expiry, use limits and revocation are enforced under row locks, and no invite carries a role.
- **Sign-in:**
  - Sessions are HttpOnly, Secure, SameSite=Lax and stored in Postgres; the id changes at login.
  - CSRF uses SPA mode with no exemptions.
  - OAuth has state and a fixed callback.
  - Accounts are keyed on Google's subject, never linked by email.
- **Admin and dev:**
  - `/api/admin/**` needs the admin role, which comes from the allowlist only.
  - The dev profile can't run with `prod` or against a non-local database.
- **Privacy:**
  - Emails and Google ids are never shown to others; first and last names go to friends only.
  - Webhook URLs are never returned and are strictly checked (no SSRF).
  - Draft queues and trade threads are private.
- **Uploads:**
  - Everything is re-encoded to WebP (no SVG, HTML or metadata survives) and served as `image/webp` with nosniff.
  - Keys are 128-bit random and checked before any path is built.
  - Uploads are owner-scoped, colours must be `#rrggbb`, and libwebp is patched against the 2023 CVE.
- **Card images:** a fixed set of variants and numeric passcodes only (no SSRF, no path traversal), JPEG only and 2 MB
  at most.
- **Parsing:** SnakeYAML uses SafeConstructor, Jackson has no polymorphic typing, there's no XML or Java
  deserialization, and LIKE searches are escaped.
- **Frontend:**
  - No `dangerouslySetInnerHTML` and no markdown.
  - Links must be http(s).
  - No tokens in localStorage, no third-party scripts, no source maps, no postMessage from other windows.
- **Duels:**
  - Internal calls use a constant-time secret check.
  - Socket tokens are HMAC-signed, issued only for a seat you hold, and expire.
  - Answers are validated before they reach native code.
  - Results are decided by the duel service, never the browser.
  - Per-seat views hide the opponent's hand, face-down cards, Extra Deck and deck order.
  - Spectators get both hands hidden.
  - Seeds come from SecureRandom and are never sent; match codes are 128-bit.
- **Hosting:**
  - Actuator exposes health and info only, with no stack traces in errors.
  - Containers run as non-root, and required production settings are enforced at start.
  - No private data is cached at Cloudflare, and there's no open redirect.
  - CI uses `pull_request`, not `pull_request_target`, with read-only permissions.
  - No secrets in git or its history.

## In the dashboards (I can't see these)

- **Railway Postgres:** make sure the public TCP proxy is off. `deploy.md` turns it on for restores; if it was left
  on, the database is reachable from the internet behind its password alone.
- **Railway variables:** what `PGUSER` is (see 10).
- **Cloudflare:**
  - ~~is the `*.workers.dev` copy of the site on~~: off from the next deploy (YGO-294);
  - is HSTS on (SSL/TLS → Edge Certificates).
- **GitHub:** whether the Cloudflare token is a repository or an environment secret (see 27).

## Theo's calls (28 Dec)

1. **Replays during a match (4):** replays stay available, but leave out the opponent's deck list and the cards they
   never showed until the match ends. In an open Gauntlet, the same until the Gauntlet's picks are public.
2. **Deleting an unfinished Gauntlet bot duel (14):** it counts as a loss, as conceding does.

## Suggested fix tickets, in order

| Ticket | Covers | Size |
|---|---|---|
| YGO-289: Uploads and imports can't take the server down (**built**) | 1, 2, 7, 21, 29 | M |
| YGO-290: Card images answer quickly when not stored (**built**) | 5 | S |
| YGO-291: Hidden cards stay hidden (**built**; 16 dropped, Theo) | 3, 4, 15, 23, 33 | M |
| YGO-292: Membership and records (**built**) | 6, 13, 14, 24, 17 | S–M |
| YGO-293: The duel service under load (**built**) | 8, 9, 22, 25 | M–L |
| YGO-294: Hosting hardening (**built**, code side; 10, 26's secret header and the dashboards are Theo's) | 11, 12, 18, 19, 20, 26, 27 | M |
| YGO-295: Names and Discord text (**built**) | 28, 30, 31, 32 | S |

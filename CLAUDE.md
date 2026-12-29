# CLAUDE.md

General-purpose web app for running Yu-Gi-Oh draft leagues, fantasy-football style: users create accounts, create leagues (a group of people they own), and run seasons in them, configuring card pool and rules per season. Theo's classic-format league is the first tenant, not the spec (see PLANNING.md §0). **Read `PLANNING.md` first**: it covers goals, domain model, rules config, feature backlog and phases.

## Layout
- `backend/`: Spring Boot 4, Java 25, Gradle (Groovy DSL, wrapper committed). Package root `com.ygoleague`. The root project is the league app; two subprojects (YGO-106): `backend/duel-service` (the duel engine's own Spring Boot app, port 8090; see its README) and `backend/duel-api` (types both apps share). Plan: `docs/duel-sim-plan.md`.
- `frontend/`: React + TypeScript + Vite. Dev server proxies `/api` to `localhost:8080`.
- `docker-compose.yml`: local Postgres 17 (db/user/pass: `ygoleague`).

## Commands
- DB: `docker compose up -d`
- Backend: `cd backend && ./gradlew bootRun` (`-Pdev` for the dev profile: "log in as…" switcher, seeded test users and Dev League; never use `dev` outside local work)
- Duel service: `cd backend && ./gradlew :duel-service:bootRun` (port 8090; needs `DUEL_SERVICE_SECRET` in `backend/.env`, shared with the league app, and the engine built once with `./gradlew :duel-service:buildEngineCore`). README.md "Duel service".
- Google sign-in: set `GOOGLE_CLIENT_ID` / `GOOGLE_CLIENT_SECRET` (env or gitignored `backend/.env`); site admins via `APP_ADMINS=google:<subject>` (see `/api/auth/session` for your identity)
- Backend tests: `cd backend && ./gradlew test` (repository tests use Testcontainers, so Docker must be running)
- Card catalog: `cd backend && ./gradlew syncCatalog` (one-shot YGOPRODeck sync into the local DB; `-Pforce` re-imports an unchanged version)
- Ban lists: `cd backend && ./gradlew importBanLists` (imports `src/main/resources/banlists/**.yaml`; exits 1 on any card name it can't match, so run it after adding or editing a list). New official TCG lists: from `backend/`, `python3 tools/yugipedia_banlists.py --page "<newest list's page>" --follow --write`, then `importBanLists`
- Card images: cached on first view under `backend/data/card-images` (gitignored). Production warms itself (`image.ImageWarmer`: every card's thumbnail and full image, oldest first, at start and after catalog syncs; status for admins at the bottom of the Gauntlets page). Manual warm-up of a whole format as a site admin: `POST /api/admin/card-images/prefetch?tcgCutoff=YYYY-MM-DD&size=small`.
- Bot work starts at `docs/bot-development.md`: how bots decide, where their rules live, the improvement loop and its tools (`duelSim`, `branchBench`).
- Bot card tags: `cd backend/duel-service && python3 tools/card_tags.py` (rereads the card scripts into `src/main/resources/bot/card-tags.jsonl` for the bot's card rules, docs/bot-card-rules.md; run after a pool or script change; doubtful effects listed in `pools/tags-review.md`). Check them against the engine with `cd backend && ./gradlew :duel-service:tagAudit --args="out=pools/tag-audit.md"` (YGO-199)
- Token pictures: `cd backend/duel-service && python3 tools/token_art.py` (YGO-146) rewrites `backend/src/main/resources/card-images/token-stand-ins.tsv` (which card's art stands in for a token the catalog has no image of: usually the card that makes it) and `pools/tokens.md` (every token, readable). Run after a vendor update.
- Bot rule coverage: `cd backend && ./gradlew :duel-service:botRuleCoverage` (YGO-143; no native core needed) rewrites `backend/duel-service/pools/rule-coverage.md`: the pool cards whose effects the bot leaves to its generic "use it when offered" fallback, highest Gauntlet tier first. Run it after adding a card rule or retagging.
- Duel engine: `cd backend && ./gradlew :duel-service:checkEngineCoverage :duel-service:engineTest` (fetches the pinned core, scripts and card data, builds the core with the local C++ compiler, then fails if a card in `duel-service/pools/*.tsv` can't be played, and runs the tests that play real duels; needs git and clang++/g++). See `backend/duel-service/README.md`.
- Production image: `cd backend && docker build -t ygo-draft-duel .` (runs with the `prod` profile; required env vars are listed in `application-prod.yml`)
- Frontend: `cd frontend && npm install && npm run dev`
- Sound levels: `cd frontend && npm run sound-levels` (YGO-304; headless Chrome) measures every duel sound against its tier in `src/pages/duel/levels.ts` and says what to set. Run it after adding or changing a sound (docs/sounds.md "Levels").
- Frontend typecheck/build: `npm run build`. Frontend tests (Vitest, `src/**/*.test.ts`): `npm test`; CI runs both.
- Hosting: see `docs/deploy.md` (Cloudflare Worker in `frontend/worker` + `frontend/wrangler.jsonc`, Railway settings in `.railway/railway.ts`: Railway's Infrastructure as Code, applied with `railway config plan` / `apply`; variables stay in the dashboard). Frontend deploys from CI on `main` (the Deploy frontend job); by hand: `cd frontend && npm run deploy`. Nightly database backups: `backup/` (Railway cron service, `pg_dump` to the private R2 bucket `db-backups`, 30 days)
- Production smoke test: `scripts/smoke-test.sh` (read-only checks of the live site; `--commit <sha>` waits for a deploy; also runs in CI after the frontend deploy and every 6 hours, `.github/workflows/smoke-test.yml`). See `docs/deploy.md` §5.
- CI: `.github/workflows/ci.yml` runs the backend tests, the Docker image build and the frontend build on every PR and push to `main`.

## Conventions
- Schema changes only via new Flyway migrations in `backend/src/main/resources/db/migration` (never edit an applied one). The duel service has its own schema (`duel`) and migrations in `backend/duel-service/src/main/resources/db/duel`, same rule.
- League rules (card pool, copy limits, ban list, draft rounds, transaction limits, tiebreakers) come from season config. Don't hardcode 10 players / 25 rounds / March 2008; our league's values belong in dev seed data and examples only. Migrating the current league from its sheet is not a goal.
- Design wide, build narrow: schema and interfaces must allow every option in PLANNING.md §0 "Scope decisions", but only implement the v1 column unless asked.
- Everything is league-scoped: season data hangs off a `League`. A league is a group of people: one `OWNER` and `MEMBER`s. Commissioner and player are **per-season** roles (the owner commissions every season). Every league-scoped endpoint starts with `LeagueAccess.require(publicId, user, minimumRole)` (non-members get 404, not 403); season endpoints go through `SeasonAccess.member` / `SeasonAccess.commissioner` (403 for members who don't commission that season). Never query league data by id without these.
- State changes (picks, trades, FA, results) are append-only events; ownership is derived from them.
- Keep domain logic (e.g. `draft/SnakeOrder`) free of Spring so it's unit-testable.
- **Frontend data (YGO-214).** GETs that pages show go through `useApi`; its answers are kept for the tab (`api/cache.ts`) and shared between pages.
  - Never change an object from `useApi` in place: copy it, then sort or edit the copy. Dev builds freeze them, so it throws there.
  - After a change, `reload()` what the page shows. Other pages refresh on their own: any POST, PUT, PATCH or DELETE marks every kept answer stale.
  - A new league tab (or a new call on one): add its calls to `TAB_CALLS` in `api/prefetch.ts`, with exactly the paths the page uses, or to `NOT_AHEAD` if they can't be known from the address. Then open the tab in dev: a "prefetch missed" console warning names any call in neither.
  - An answer that depends on more than its path (a header, like the deck library) must say so in `requestKey` (`api/client.ts`).
  - Before an action that can't be undone, the backend's own check is what counts; a page may show an answer a moment old.
  - Changing `api/cache.ts`: keep `cache.test.ts` passing (`npm test`) and add a test for the new behaviour.
- **Backwards compatible by default:** a new feature must work on leagues and seasons created before it.
  - **Stored JSON** (`season_rules`, draft config, `draft.result`): every new field must read correctly when it's missing. Use boxed types (`Boolean`, `Integer`) normalized in the record's compact constructor, never a bare primitive (Jackson refuses `null` into `boolean`). Add a test that reads the old shape.
  - **Migrations:** new columns get a default or are nullable, and existing rows get sensible values.
  - **APIs:** new request fields are optional, and new statuses or enum values don't break existing data.
- Sprint board (YGO-142): `/dev/board` under the dev profile. Git fills Done (merged into `main`) and Awaiting merge (pushed `ygo-<n>-` branches); `docs/board.yaml` holds ideas, next and in progress, plus notes. Keep that file current as part of each ticket: add ideas Theo raises, move the ticket being built to `doing`, and remove entries once git covers them.
- Commit messages start with a ticket prefix in place of Jira: `YGO-<n>: <summary>`. One number per piece of work (shared by its commits); the next number is one more than the highest `YGO-` in `git log`. YGO-1 was the product vision / planning docs.
- UI follows `docs/ux-guidelines.md` (YGO-144): wording (there are only leagues, no seasons), controls (`components/Select`, never a native `<select>`), layout and colour.
- Theo is strongest in Java/Spring; explain non-obvious frontend choices briefly.

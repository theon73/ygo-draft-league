# YGO Draft League

Fantasy-style platform for Yu-Gi-Oh draft leagues: create a league, configure the card pool and rules, then run the draft, transactions, deck validation and standings.

See [PLANNING.md](PLANNING.md) for the plan.

## Quick start

```bash
docker compose up -d                       # Postgres on :5432

cd backend
./gradlew syncCatalog                      # first time: load ~14k cards from YGOPRODeck (~10 s)
./gradlew importBanLists                   # first time: load the official ban lists (needs the catalog)
./gradlew bootRun -Pdev                    # API on :8080, with dev login + test users (Windows: gradlew.bat bootRun -Pdev)

cd ../frontend
npm install
npm run dev                                # UI on :5173
```

Check: http://localhost:8080/api/health and http://localhost:5173 (use "Dev: log in as…" in the header).

The dev profile also seeds demo leagues named `[Demo] …` (owned by alice), one per stage of a season: setup, draft in progress, mid-season, playoffs, complete, and a second season. They need the card catalog and ban lists, so on a fresh database run `syncCatalog` and `importBanLists` before the first `bootRun -Pdev`. If you started it without them, the log says the demos were skipped: run both commands and restart.

### Duel service (for duels against bots or players)

Duels run in a second Spring Boot app, `backend/duel-service`, on port 8090. The league app and the Vite dev server already point at it; it only needs a shared secret and the duel engine built once.

1. Add a line to `backend/.env` (copy `backend/.env.example` first if you have none). Both apps read it, so they share the secret; restart the league app after adding it:
   ```
   DUEL_SERVICE_SECRET=any-long-string
   ```
2. Build the engine once (fetches the pinned core, card scripts and card data, then compiles the core; needs git and clang++ or g++):
   ```bash
   cd backend && ./gradlew :duel-service:buildEngineCore
   ```
3. Start it next to the league app:
   ```bash
   cd backend && ./gradlew :duel-service:bootRun     # :8090, same Postgres, schema `duel`
   ```

Check: http://localhost:8090/actuator/health. More in [backend/duel-service/README.md](backend/duel-service/README.md).

### Google sign-in (optional locally)

1. In [Google Cloud Console](https://console.cloud.google.com/), create a project, configure the OAuth consent screen (External, Testing; add yourself as a test user), then create an **OAuth client ID** of type *Web application*.
2. Authorized redirect URI: `http://localhost:5173/api/login/oauth2/code/google`. Authorized JavaScript origin: `http://localhost:5173`.
3. Copy `backend/.env.example` to `backend/.env` (gitignored) and fill in the credentials:
   ```
   GOOGLE_CLIENT_ID=...apps.googleusercontent.com
   GOOGLE_CLIENT_SECRET=...
   ```
4. Restart the backend and use **Sign in with Google**. To make yourself a site admin, copy the identity shown when hovering your name (`google:<number>`) into `backend/.env` as `APP_ADMINS=google:<number>` and restart.

Backend tests: `cd backend && ./gradlew test` (needs Docker running for Testcontainers). Prereqs: JDK 25 (Gradle downloads it if missing), Docker, Node 22 LTS (Vite 7 needs 20.19+ or 22.12+). The Gradle wrapper downloads Gradle itself, so no separate install is needed.

## Production

The live site is **https://ygodraftduel.com**, built from `main`:

| Piece | Runs on | What it does |
|---|---|---|
| Frontend | Cloudflare Worker (`frontend/worker`, `frontend/wrangler.jsonc`) | Serves the built React app, redirects `www.` to the apex domain, and forwards `/api/*` to the backend |
| Backend | Railway (`backend/Dockerfile`; settings in `.railway/railway.ts`) | The Spring Boot app with the `prod` profile; required env vars are listed in `application-prod.yml` |
| Database | Railway Postgres | In the same region as the backend |
| Card images | Cloudflare R2 bucket `card-images`, public at `cards.ygodraftduel.com` | Browsers load images from Cloudflare's cache; the backend fetches each image from YGOPRODeck once and stores it there |
| Backups | Railway cron service (`backup/`) and the private R2 bucket `db-backups` | `pg_dump` every night at 09:00 UTC; R2 deletes dumps after 30 days |
| Sign-in | Google OAuth client for `ygodraftduel.com` | Separate from the localhost client used in development |

- **Backend deploys** happen automatically on every push to `main` once CI passes.
- **Frontend deploys** happen in CI after the checks pass on `main`; `cd frontend && npm run deploy` deploys by hand (needs `npx wrangler login` once per machine).
- **Backups:** the database is dumped nightly to a private R2 bucket and kept 30 days (`backup/`, a Railway cron service).
- **Takedown switch:** `CARD_IMAGES_ENABLED=false` on Railway shows cards as text only.

Setup steps, the variables each service needs, and day-to-day operations (logs, costs, redeploying) are in [docs/deploy.md](docs/deploy.md). Hosting decisions and costs are in [PLANNING.md](PLANNING.md) §2.

## Licence

[GNU AGPL-3.0](LICENSE). Card names, text and images belong to Konami; this project is not affiliated with or endorsed by Konami.

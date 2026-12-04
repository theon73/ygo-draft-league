# Deploying YGO Draft Duel

How the hosted site is put together, and the steps to set it up (YGO-89). Decisions and costs are in PLANNING.md §2 "Hosting".

```
browser ──► ygodraftduel.com            Cloudflare Worker (frontend/worker): the built frontend,
            www.ygodraftduel.com          www → apex redirect, /api/* forwarded to Railway
              │ /api/*
              ▼
            Railway: backend service (backend/Dockerfile, backend/railway.json) ──► Railway Postgres
              │ fills
              ▼
            cards.ygodraftduel.com      R2 bucket "card-images" behind Cloudflare's cache (YGO-88)
```

## Status (update as steps are done)

Where the first deploy stands. A new session starts here: the code is merged, and the steps below are what's left. This section is temporary: delete it once every step is done. The rest of this file is the long-lived runbook (rebuilding from scratch, operations).

| Step | What | Status |
|------|------|--------|
| 0 | Code: Docker image and prod profile (YGO-87), R2 store and text-only switch (YGO-88), Worker, `railway.json` and this runbook (YGO-89) | Done, merged |
| 0 | Domain `ygodraftduel.com` bought on Cloudflare Registrar; Railway account (GitHub login) | Done (2026-12-04) |
| 1 | R2 bucket, API token, `cards.` domain | Done (2026-12-04) |
| 2 | Google production OAuth client | Done (2026-12-04) |
| 3 | Railway project, Postgres, variables, first boot (`ygo-draft-league-production.up.railway.app`) | Done (2026-12-04) |
| 4 | `BACKEND_ORIGIN` in `wrangler.jsonc`, `wrangler login`, `npm run deploy` | Done (2026-12-04) |
| 1b | Cache rule: don't cache 404s on `cards.` | Not started |
| 5 | Smoke test | In progress: site, sign-in, admin and a Gauntlet work; images slow until warmed |
| 6 | Email routing for `privacy@` | Not started |

**After this (YGO-93):** deploy the Worker from CI on merge to `main` (a Cloudflare API token as a GitHub secret), and the nightly `pg_dump` of the Railway database to a private R2 bucket, kept 30 days (the privacy page promises 30; Railway Hobby has no backups of its own). **Optional hardening:** a shared-secret header from the Worker so the Railway domain refuses direct requests (PLANNING.md §2).

**Your local data:** production starts with an empty database. Your dev data is in the `ygo-draft-league_pgdata` Docker volume, exported to `backend/data/backups/ygoleague-2026-12-04.dump` (gitignored; restore with `docker compose exec -T db pg_restore -U ygoleague -d ygoleague --clean --if-exists < backend/data/backups/ygoleague-2026-12-04.dump`). Never run `docker compose down -v`.

Do the steps in this order: Railway needs the R2 and Google values, and the Worker needs Railway's address. Keep every secret in the dashboard it belongs to. Nothing secret goes in the repo or in chat.

## 1. R2: the card image bucket (Cloudflare dashboard)

1. **R2 Object Storage** → turn R2 on. Cloudflare may ask for a card, even for the free tier (10 GB; we use about 0.5–2.5 GB).
2. **Create bucket**: name `card-images`, location Automatic, Standard storage.
3. Bucket → **Settings → Custom Domains → Connect Domain**: `cards.ygodraftduel.com`. This is the public address browsers load images from. Leave the `r2.dev` public URL off.
4. Back on the R2 overview → **API → Manage API tokens → Create API token**:
   - Permissions: **Object Read & Write**
   - Specify bucket: **only `card-images`**
   - TTL: forever
5. The token page shows these values once. Paste them straight into Railway in step 3 (or keep them in a password manager):
   - **Access Key ID** → `R2_ACCESS_KEY_ID`
   - **Secret Access Key** → `R2_SECRET_ACCESS_KEY`
   - **S3 endpoint** `https://<account id>.r2.cloudflarestorage.com` → `R2_ENDPOINT` (without the bucket name)
6. **Don't cache misses.** An image the bucket doesn't have yet answers 404, and by default Cloudflare caches that (and tells browsers to keep it for 4 hours), so a freshly stored image keeps looking missing. The domain → **Caching → Cache Rules → Create rule**: hostname equals `cards.ygodraftduel.com`; Eligible for cache; Edge TTL "use cache-control header if present", with a status code TTL of **No store** for `404`; Browser TTL **Respect origin**. Stored images carry their own one-year `Cache-Control`.

## 2. Google sign-in: the production OAuth client (console.cloud.google.com)

A separate client from the dev one, so its secret rotates on its own and it never accepts localhost. It can live in the dev client's project (the consent screen is per project, so dev sign-in then shows the same branding) or in a project of its own.

1. Pick the project: the dev client's, or a new one named **YGO Draft Duel**.
2. **Google Auth Platform → Branding** (the consent screen): app name *YGO Draft Duel*, your support email, app home page `https://ygodraftduel.com`, privacy policy `https://ygodraftduel.com/privacy`, authorized domain `ygodraftduel.com`.
3. **Audience**: External, then **Publish app** (to "In production"). The app only asks for basic sign-in scopes (openid, email, profile), so Google doesn't need to review it.
4. **Clients → Create client** → Web application, name *ygodraftduel.com*:
   - Authorized JavaScript origins: `https://ygodraftduel.com`
   - Authorized redirect URIs: `https://ygodraftduel.com/api/login/oauth2/code/google`
5. Copy the **Client ID** → `GOOGLE_CLIENT_ID` and the **Client secret** → `GOOGLE_CLIENT_SECRET`.

## 3. Railway: the backend and its database (railway.com)

1. Choose a plan: **Hobby** ($5/month, which counts toward usage).
2. **New Project → Deploy from GitHub repo** → `ygo-draft-league`. Railway creates a service, which will fail its first build until the settings below are in. That's expected.
3. In the same project: **+ Create → Database → PostgreSQL**. Put it in the same region as the backend.
4. Backend service → **Settings**:
   - **Source → Root Directory**: `/backend`
   - **Config-as-code → Railway config file**: `/backend/railway.json` (it sets the Dockerfile build, the `/actuator/health` health check and restarts on failure)
   - **Source → Branch**: `main`; turn on **Wait for CI**, so a deploy waits for the GitHub checks to pass
   - **Deploy → Serverless**: off. The pick timer and result confirmation run inside the app, so it must always be up.
   - **Networking → Generate Domain** (port 8080). Note the `….up.railway.app` address for step 4.
   - Region: the one closest to your players.
5. Backend service → **Variables** (Raw Editor), then **Deploy**:

   ```
   DB_URL=jdbc:postgresql://${{Postgres.PGHOST}}:${{Postgres.PGPORT}}/${{Postgres.PGDATABASE}}
   DB_USER=${{Postgres.PGUSER}}
   DB_PASSWORD=${{Postgres.PGPASSWORD}}
   GOOGLE_CLIENT_ID=<step 2>
   GOOGLE_CLIENT_SECRET=<step 2>
   APP_ADMINS=<the APP_ADMINS line from backend/.env: google:<your subject>>
   R2_ENDPOINT=<step 1>
   R2_BUCKET=card-images
   R2_ACCESS_KEY_ID=<step 1>
   R2_SECRET_ACCESS_KEY=<step 1>
   JAVA_TOOL_OPTIONS=-Xmx512m -XX:+UseSerialGC -XX:+ExitOnOutOfMemoryError
   ```

   `${{Postgres.…}}` are Railway references to the database service, over the private network. `JAVA_TOOL_OPTIONS` caps the heap: Railway bills memory actually used, and without a cap the JVM sizes itself to Railway's large limit and keeps more memory than it needs.
6. Watch **Deployments → View logs** for the first boot:
   - `The following 1 profile is active: "prod"` and the Flyway migrations
   - `The card catalog is empty: syncing from YGOPRODeck now`, then `Catalog sync finished … SUCCEEDED` (about a minute) and the ban list import
   - If it stops at `The 'prod' profile needs these environment variables set: …`, it names the missing ones.

## 4. The Worker: the site itself (your terminal)

1. In `frontend/wrangler.jsonc`, set `BACKEND_ORIGIN` to the Railway domain from step 3 (`https://….up.railway.app`), and commit it (it isn't secret).
2. `cd frontend && npx wrangler login` (opens the browser to authorize your Cloudflare account; once per machine).
3. `npm run deploy` builds the frontend with `.env.production` and deploys the Worker. Wrangler attaches `ygodraftduel.com` and `www.ygodraftduel.com` to it and creates their DNS records.

Redeploy the frontend the same way after frontend changes. YGO-93 moves this into CI.

## 5. Smoke test

1. `https://www.ygodraftduel.com` redirects to `https://ygodraftduel.com`, and the home page loads with the footer.
2. **Sign in with Google** → back on the site, signed in, asked to pick a username.
3. `https://ygodraftduel.com/api/auth/session` shows `"admin":true` for you (APP_ADMINS worked).
4. The Cards page shows card images. The first view of each comes through the backend, and later views come straight from `cards.ygodraftduel.com`. Refresh, then check in the browser's dev tools that images now load from `cards.ygodraftduel.com`.
5. Create a test league and season and set its pool. Generating a pool queues its thumbnails (about 2.8k for a 2008 pool, ~10 minutes at 5 per second). The backend also warms every card's images at each start (YGO-90; ~1.5 h the first time, oldest cards first); the bottom of the Gauntlets page shows admins how far along it is.
6. Open a draft room in two browsers: picks show up live in both.

## 6. Email: privacy@ygodraftduel.com

Cloudflare dashboard → the domain → **Email → Email Routing** → turn it on (it adds the MX records) → **Routing rules → Create address** `privacy` → send to your Gmail → verify the address from the email Google receives. Then send a test message to `privacy@ygodraftduel.com`.

## Day to day

- **Backend deploys** happen automatically on every push to `main` once CI passes (Railway's GitHub integration). There are deliberately no watch paths: Railway judged a merge commit by its own (empty) file list and skipped a backend change (YGO-91). A docs-only merge rebuilds the backend too, which is harmless: the new version takes over only after its health check passes.
- **Takedown switch**: set `CARD_IMAGES_ENABLED=false` on the Railway service (it redeploys), then empty the `card-images` bucket.
- **Logs**: Railway service → Deployments → View logs. The Worker: Cloudflare → Workers → ygo-draft-duel → Logs.
- **Cost**: Railway → Usage. Expect about $9–12 a month in total (PLANNING.md §2).

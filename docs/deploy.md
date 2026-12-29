# Deploying YGO Draft Duel

How the hosted site is put together, and the steps to set it up (YGO-89). Decisions and costs are in PLANNING.md §2 "Hosting".

```
browser ──► ygodraftduel.com            Cloudflare Worker (frontend/worker): the built frontend,
            www.ygodraftduel.com          www → apex redirect, /api/* forwarded to Railway
              │ /api/*
              ▼
            Railway: backend service (backend/Dockerfile; settings in .railway/railway.ts) ──► Railway Postgres
              │ fills
              ▼
            cards.ygodraftduel.com      R2 bucket "card-images" behind Cloudflare's cache (YGO-88)
```

## Status (update as steps are done)

Where the first deploy stands. A new session starts here: the code is merged, and the steps below are what's left. This section is temporary: delete it once every step is done. The rest of this file is the long-lived runbook (rebuilding from scratch, operations).

| Step | What | Status |
|------|------|--------|
| 0 | Code: Docker image and prod profile (YGO-87), R2 store and text-only switch (YGO-88), Worker and this runbook (YGO-89) | Done, merged |
| 0 | Domain `ygodraftduel.com` bought on Cloudflare Registrar; Railway account (GitHub login) | Done (2026-12-04) |
| 1 | R2 bucket, API token, `cards.` domain | Done (2026-12-04) |
| 2 | Google production OAuth client | Done (2026-12-04) |
| 3 | Railway project, Postgres, variables, first boot (`ygo-draft-league-production.up.railway.app`) | Done (2026-12-04) |
| 4 | `BACKEND_ORIGIN` in `wrangler.jsonc`, `wrangler login`, `npm run deploy` | Done (2026-12-04) |
| 1b | Cache rule: don't cache 404s on `cards.` | Done (2026-12-04) |
| 5 | Smoke test: `scripts/smoke-test.sh` (YGO-101), then the manual list | Script passes (22 checks, 2026-12-04); manual: sign-in, admin and a Gauntlet confirmed; the rest of the list not yet |
| 6 | Email routing for `privacy@` | Not started |
| — | Cloudflare SSL/TLS → Always Use HTTPS | Done (2026-12-04) |
| 7 | Frontend deploys from CI: Cloudflare API token as GitHub secrets (YGO-93) | Done (2026-12-04) |
| 8 | Nightly backups: `db-backups` bucket, lifecycle rule, Railway cron service (YGO-93) | Done (2026-12-04; first backup ran) |
| 9 | Duel service: `railway config apply`, variables, domain, `DUEL_ORIGIN`, backend variables, test duel (YGO-111) | Done except the test duel (2026-12-06): service at `duel-service-production.up.railway.app`, smoke test's duel socket check passes. Test duel: once YGO-112 is deployed, play a practice duel from **Duels** (step 7) |

**Optional hardening:** a shared-secret header from the Worker so the Railway domain refuses direct requests: built (YGO-296), turned on by the steps under "Only through the Worker" in section 4.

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

**Only through the Worker (YGO-296).** The backend's Railway address is public, and a request sent there straight skips
Cloudflare and the Worker (which alone sets the forwarded headers Spring trusts). With a shared secret, the Worker adds
an `X-Origin-Secret` header and the backend answers 404 to anything without it, except Railway's health check
(`/actuator/health`). Both sides are off until set, so the order matters: Worker first, or the site goes down.

1. Make a secret: `openssl rand -hex 32`. Keep it out of the repo and chat.
2. `cd frontend && npx wrangler secret put ORIGIN_SECRET`, and paste it. That takes effect at once; the backend
   ignores the header until step 3.
3. Railway → backend service → Variables: `ORIGIN_SECRET` = the same value. It redeploys.
4. Check: `scripts/smoke-test.sh` now passes "The Railway address refuses requests that skip the site" (before
   step 3 it only notes the address still answers), and `curl -i https://ygo-draft-league-production.up.railway.app/api/health`
   is a 404.

To change the secret without a gap: set the backend's `ORIGIN_SECRET` to `old,new` (both accepted), then put `new` on
the Worker, then set the backend to `new` alone.

**Caching and deploys (YGO-213).** Each page's code is its own file under `/assets/`, named by a hash of its contents, and loaded when the page is first opened (`frontend/src/lazyPages.tsx`). The Worker serves those files with a one-year immutable `Cache-Control`; `index.html` is rechecked on every visit, so a deploy reaches everyone on their next page load. A deploy removes the previous build's files: a tab opened before it gets a 404 for a page it hasn't loaded yet, and reloads once to pick up the new build.

## 5. Smoke test

**Automated (YGO-101):** `scripts/smoke-test.sh` checks the live site from outside in a few seconds and changes nothing, so run it whenever something feels off. It covers:
- the redirects (http, www.), the app and its app routes, and the script bundle being a production build, cached for a year (its name changes with every build), with a missing script file answering 404 (YGO-213);
- the API through the Worker: health, signed-out session, dev login off, sign-in required where it should be, and the Google sign-in redirect coming back to `ygodraftduel.com` (the forwarded headers) with a Secure, HttpOnly cookie;
- the data: catalog loaded, last sync succeeded, every official ban list in the repo imported, and Railway's database health check;
- card images: the backend serves one, `cards.` serves it cached for a year, a missing image is a 404 that isn't cached (step 1b). Skipped in text-only mode.

```sh
scripts/smoke-test.sh                          # the site as it is now
scripts/smoke-test.sh --commit <sha>           # first wait (15 min max) until the backend runs that merge or later
SMOKE_SESSION=<cookie> scripts/smoke-test.sh   # plus signed-in checks: you're an admin, admin pages answer
```

For `SMOKE_SESSION`, copy the value of the `SESSION` cookie on ygodraftduel.com (dev tools → Application → Cookies). It is your sign-in: pass it on the command line only, never in a file, chat or CI.

It also runs:
- **after every frontend deploy** (CI's Smoke test production job). That job doesn't wait for the backend's new version (Railway holds it until CI finishes), and it can't fail the run, since a failed run makes Railway skip the backend deploy, which could be the fix. Read its result on the run.
- **every 6 hours** (`.github/workflows/smoke-test.yml`), which emails on failure if GitHub's failed-workflow email is on (see Day to day). Run it by hand from GitHub → Actions → Smoke test, optionally with a commit to wait for.

**By hand, after a change to sign-in, live updates or the hosting setup:**
1. **Sign in with Google** → back on the site, signed in (a new account is asked to pick a username).
2. Cards page: images show. In the browser's dev tools, they load from `cards.ygodraftduel.com`.
3. Create a test league and season and set its pool. Generating a pool queues its thumbnails. The backend also warms every card's images at each start (YGO-90; ~1.5 h the first time, oldest cards first); the bottom of the Gauntlets page shows admins how far along it is.
4. Open a draft room in two browsers: picks show up live in both. Same for a Gauntlet with a friend, and Messages.

## 6. Email: privacy@ygodraftduel.com

Cloudflare dashboard → the domain → **Email → Email Routing** → turn it on (it adds the MX records) → **Routing rules → Create address** `privacy` → send to your Gmail → verify the address from the email Google receives. Then send a test message to `privacy@ygodraftduel.com`.

## 7. Frontend deploys from CI (YGO-93)

The `Deploy frontend` job in `.github/workflows/ci.yml` runs `npm run deploy` on every push to `main`, once the backend tests, the Docker builds and the frontend build pass. It needs a Cloudflare API token.

1. Cloudflare dashboard → your profile icon (top right) → **My Profile → API Tokens → Create Token** → template **Edit Cloudflare Workers** → **Use template**. (A user token: the templates are only offered there, not under Account API Tokens.)
   - **Trim the permissions** to what a deploy needs. Keep: Account → Workers Scripts: Edit, Account Settings: Read, Workers Observability: Edit; Zone → Workers Routes: Edit; User → User Details: Read, Memberships: Read. Remove the rest, above all **Workers R2 Storage**: it would let a leaked CI token read or delete the backups.
   - Account Resources: Include → your account
   - Zone Resources: Include → **Specific zone → ygodraftduel.com**
   - TTL: forever
   Name it e.g. *ygodraftduel GitHub CI - Worker deploy* and copy the token (shown once). If a deploy is ever refused, the job's log names the missing permission: add it to the token and rerun the job (the secret stays the same).
2. Your **Account ID**: Cloudflare dashboard → the domain's **Overview** page, right-hand column (or Workers & Pages → right-hand column). It isn't secret.
3. GitHub → the repo → **Settings → Secrets and variables → Actions → New repository secret**, twice:
   - `CLOUDFLARE_API_TOKEN`: the token
   - `CLOUDFLARE_ACCOUNT_ID`: the account ID
4. The next merge to `main` deploys the frontend: GitHub → **Actions** → the run → **Deploy frontend**. The job also creates a `production` environment in the repo's settings, which lists past deploys.

`npm run deploy` from your machine still works, e.g. to redeploy without a merge.

## 8. Nightly backups (YGO-93)

A Railway cron service (`backup/`: `pg_dump`, then an upload to R2) runs every night at 09:00 UTC. It reaches the database over Railway's private network, so the database never needs a public address. A lifecycle rule on the bucket deletes dumps after 30 days, as the privacy page promises. Railway Hobby has no backups of its own.

1. **R2 bucket** (Cloudflare dashboard → R2 → **Create bucket**): name `db-backups`, Automatic location, Standard storage. **No custom domain and no public access**: it holds everyone's data.
2. Bucket → **Settings → Object lifecycle rules → Add rule**: name *Delete after 30 days*, applies to all objects, **Delete objects 30 days after upload**.
3. **R2 API token** (R2 → **Manage API tokens → Create Account API token**): Object Read & Write, **only `db-backups`**, TTL forever. A separate token from the card images one, so neither can touch the other's bucket. Keep the Access Key ID and Secret Access Key in your password manager.
4. Railway → the project → **+ Create → GitHub Repo** → `ygo-draft-league` again (a second service from the same repo). Rename it `backup`. Then in its **Settings**:
   - **Root Directory**: `/backup`
   - **Branch**: `main`, **Wait for CI** on
   - No public domain: it serves nothing.
5. Its **Variables** (Raw Editor), then **Deploy**:

   ```
   DATABASE_URL=${{Postgres.DATABASE_URL}}
   R2_ENDPOINT=<the same S3 endpoint as the backend's R2_ENDPOINT>
   R2_BUCKET=db-backups
   R2_ACCESS_KEY_ID=<step 3>
   R2_SECRET_ACCESS_KEY=<step 3>
   ```

6. Check it once without waiting for the night: the service → **Deployments** → the latest → **Run now** (or wait for 09:00 UTC). Its log ends `Backup uploaded: daily/ygoleague-….dump (… bytes)`, and the file is in the bucket (R2 → `db-backups` → Objects).

**Restoring.** Download a dump from the bucket (R2 → `db-backups` → the file → Download), then:

- Into your local Postgres, to look at production data: `docker compose exec -T db createdb -U ygoleague prodcopy`, then `docker compose exec -T db pg_restore -U ygoleague -d prodcopy --no-owner --no-acl < ygoleague-….dump`. Point a backend at it with `SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5432/prodcopy`.
- Into production, after losing data: stop the backend first (Railway → backend → Settings → scale to 0 replicas, or remove its deployment) so nothing writes meanwhile. Then, with the database's public URL (Postgres service → **Variables → DATABASE_PUBLIC_URL**, enabling its TCP proxy under Settings → Networking if needed): `pg_restore --clean --if-exists --no-owner --no-acl -d "<DATABASE_PUBLIC_URL>" ygoleague-….dump`, using pg_restore 18 or newer (`docker run --rm -i postgres:18-alpine pg_restore …` if yours is older). Start the backend again, and turn the TCP proxy back off.
  `--no-owner` leaves every restored table owned by `postgres`, which locks the duel service out of its own (its
  role, section 9 step 3). Give them back before starting it, in Postgres → **Database → Query**:

  ```sql
  ALTER SCHEMA duel OWNER TO duel_service;
  DO $$ DECLARE t text; BEGIN
    FOR t IN SELECT tablename FROM pg_tables WHERE schemaname = 'duel' LOOP
      EXECUTE format('ALTER TABLE duel.%I OWNER TO duel_service', t);
    END LOOP;
  END $$;
  ```

The dumps hold users' data: delete local copies when you're done with them.

## 9. The duel service (YGO-111)

The duel engine runs as its own Railway service (`backend/duel-service`, its README explains it), so a crash in the
engine or a card script can't take the site down. The backend calls it over the private network with a shared secret;
browsers reach a duel's WebSocket through the Worker at `/duel-socket`. Its tables live in the same Postgres, in schema
`duel`, so the nightly backups cover them. Until these steps are done the site works as before, and duel endpoints
answer 503.

1. **Two secrets**, from your terminal: one both services share, `openssl rand -base64 48`, for steps 3 and 5; and the
   duel service's database password, `openssl rand -hex 32` (letters and digits, so it needs no escaping), for step 3.
2. **Create the service** from the repo root: `railway config plan`. It should only **add** `duel-service`; if it
   shows anything removed or changed that you didn't expect, stop and ask. Then `railway config apply`.
3. **A database role of its own** (YGO-297, security review finding 10). The duel service runs a C++ engine and card
   scripts on what players send, so it signs in as a role that owns schema `duel` and nothing else: not as `postgres`,
   the superuser, which can read every league table and session and run commands on the database host. Postgres →
   **Database → Query**, with the password from step 1:

   ```sql
   CREATE ROLE duel_service LOGIN PASSWORD '<password>' NOSUPERUSER NOCREATEDB NOCREATEROLE;
   CREATE SCHEMA duel AUTHORIZATION duel_service;   -- the duel service's Flyway fills it on first start
   REVOKE CREATE ON SCHEMA public FROM PUBLIC;      -- only the owner makes tables in the league's schema
   ```

   Then duel-service → **Variables** (Raw Editor):

   ```
   DB_URL=jdbc:postgresql://${{Postgres.PGHOST}}:${{Postgres.PGPORT}}/${{Postgres.PGDATABASE}}
   DB_USER=duel_service
   DB_PASSWORD=<the database password from step 1>
   DUEL_SERVICE_SECRET=<step 1>
   DUEL_ALLOWED_ORIGINS=https://ygodraftduel.com
   PORT=8090
   JAVA_TOOL_OPTIONS=-Xmx256m -XX:+UseSerialGC -XX:+ExitOnOutOfMemoryError
   ```

   `PORT` is fixed so the backend's private URL (step 5) stays right. The heap is capped low on purpose: each open duel
   also takes about 2 MB of native memory outside it.
4. duel-service → **Settings → Networking → Generate Domain** (port 8090). Put the `https://….up.railway.app` address in
   `DUEL_ORIGIN` in `frontend/wrangler.jsonc` and push it (CI deploys the Worker), or send it to Claude.
5. **Backend** service → **Variables**, add:

   ```
   DUEL_SERVICE_URL=http://duel-service.railway.internal:8090
   DUEL_SERVICE_SECRET=${{duel-service.DUEL_SERVICE_SECRET}}
   ```

   The reference keeps the secret in one place. The backend redeploys with the new variables.
6. **First boot** (duel-service → Deployments → View logs): Flyway creating schema `duel` and applying `V1__duels`,
   `Duel engine loaded from /app/native/libocgcore.so`, `Started DuelServiceApplication`. The first build takes a few
   minutes (it compiles the engine); later builds reuse that layer unless the engine pins change.
7. **Check it:** `scripts/smoke-test.sh` now includes "A duel socket reaches the duel service". Then a real duel: since
   YGO-112, **Duels** in the top bar → pick a finished Gauntlet deck → "Duel the bot", play a few moves, redeploy the duel
   service, and watch the page reconnect to the same state. Without the duel screen, as a site admin in the browser
   console:

   ```js
   const h = {"Content-Type": "application/json",
     "X-XSRF-TOKEN": decodeURIComponent(document.cookie.match(/XSRF-TOKEN=([^;]+)/)[1])};
   const deck = (code) => ({main: Array(40).fill(code)});
   const spec = {seed: 1, players: [{controller: "HUMAN", deck: deck(69140098)}, {controller: "BOT", deck: deck(15025844)}]};
   const {id} = await (await fetch("/api/admin/duels", {method: "POST", headers: h, body: JSON.stringify(spec)})).json();
   const {socketPath, token} = await (await fetch(`/api/duels/${id}/connection`, {method: "POST", headers: h})).json();
   const ws = new WebSocket(`wss://${location.host}${socketPath}?token=${token}`);
   ws.onmessage = (e) => console.log(JSON.parse(e.data));
   ```

   A `state` message arrives with your hand and a `SelectIdleCmd` prompt. Redeploy the duel service, then run the last
   three lines again (a new token, a new socket): the same `seq` and board come back, replayed from the log. Finish:

   ```js
   ws.send(JSON.stringify({type: "concede"}));
   await (await fetch(`/api/duels/${id}`)).json();   // status FINISHED, result.reason CONCEDED
   ```

If the backend can't reach the duel service (503 "The duel service didn't answer"), check `DUEL_SERVICE_URL`'s port
matches `PORT`. **Optional hardening:** the duel service's Railway domain is public; `/internal/**` needs the secret and
sockets need a token and the site's origin, but only `/duel-socket` has to be reachable from outside.

## Railway settings live in the repo (YGO-94)

Railway retired config files (`railway.json`) on 2027-01-01. The project's settings are now declared in [`.railway/railway.ts`](../.railway/railway.ts), Railway's Infrastructure as Code: the services' sources (repo, branch, root directory, Wait for CI), Dockerfile builds, the backend's health check, the backup's cron schedule and "never restart", regions, and Postgres with its 5 GB volume, and the duel service (YGO-111). **Variables are not in it** (`variables: { managed: false }`): they stay in the Railway dashboard, so secrets never enter the repo and the file can't delete one.

**Where to change what:**

| Change | Where | How |
|---|---|---|
| Environment variables and secrets (Google client, R2 keys, `APP_ADMINS`, `CARD_IMAGES_ENABLED`, …) | **Dashboard**: service → Variables | as before; the file never touches them |
| Build (Dockerfile), health check, cron schedule, restart policy, replicas, region | **Code**: `.railway/railway.ts` | edit, `railway config plan`, `railway config apply` |
| Which repo, branch and folder a service deploys from, and Wait for CI | **Code** | same |
| Postgres's volume size | **Code**: `sizeMB` on `postgres-volume` (grow only: shrinking is destructive) | same |
| Adding or removing a service or database | **Code** | same; a removal shows as destructive in `plan` |
| Railway's generated `….up.railway.app` domain, viewing logs and usage, rerunning a deploy or the backup | **Dashboard** | not in the file |

If you change a code-managed setting in the dashboard, it works until the next `apply`, which sets it back to the file's value (the `plan` before it shows that as a change). So either make the change in the file, or run `railway config pull` afterwards to copy the dashboard's settings into the file, and commit that.

To change a setting, edit the file, then from the repo root (once per machine: `brew install railway`, `railway login`, `railway link` to the project's `production` environment, `npm install`):

- `railway config plan` shows what would change, and marks anything destructive. Read it: **anything the file leaves out is deleted**, Postgres and its volume included.
- `railway config apply` makes the changes. It doesn't redeploy; each service picks them up on its next deploy.

A setting changed in the dashboard instead shows up in the next `plan` as a change back to the file's value. Either copy it into the file, or let the next apply undo it. `railway config pull` writes the live settings into the file when you want to start from the dashboard.

The steps in §3 and §8 above still describe setting up from scratch; after that, `railway config apply` sets everything the file declares.

## Day to day

- **Backend deploys** happen automatically on every push to `main` once CI passes (Railway's GitHub integration). There are deliberately no watch paths: Railway judged a merge commit by its own (empty) file list and skipped a backend change (YGO-91). A docs-only merge rebuilds the backend too, which is harmless: the new version takes over only after its health check passes.
- **Frontend deploys** happen in CI after the checks pass on `main` (the Deploy frontend job). A run that fails to deploy shows red under GitHub → Actions; rerun it from there.
- **A failed CI run blocks both deploys**: Deploy frontend waits for every check, and Railway's Wait for CI holds the backend. The macOS engine check is kept out of CI for that reason (`engine-macos.yml`, weekly and by hand, YGO-253): when GitHub had no Mac free, its queued job held both deploys. Turn on GitHub's email for failed workflows (GitHub → Settings → Notifications → Actions) so a red run doesn't go unnoticed. A download error such as `429 Too Many Requests` is the package servers, not the code: GitHub → Actions → the run → **Re-run failed jobs** (YGO-97 made these rare: a Maven Central mirror and cached Docker layers).
- **Smoke test**: `scripts/smoke-test.sh` any time (§5). It runs after each frontend deploy and every 6 hours in GitHub Actions; a red scheduled run means the live site broke.
- **Backups**: nightly at 09:00 UTC, kept 30 days (R2 → `db-backups`). A failed run shows in the backup service's Deployments in Railway.
- **Takedown switch**: set `CARD_IMAGES_ENABLED=false` on the Railway service (it redeploys), then empty the `card-images` bucket.
- **Logs**: Railway service → Deployments → View logs. The Worker: Cloudflare → Workers → ygo-draft-duel → Logs.
- **Cost**: Railway → Usage. Expect about $9–12 a month in total (PLANNING.md §2).

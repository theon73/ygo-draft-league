// The site's front door on Cloudflare (YGO-89). One Worker on ygodraftduel.com (and www.):
//   - www.ygodraftduel.com/...  -> 301 to ygodraftduel.com/... (one canonical host, which Google's sign-in needs)
//   - /api/...                  -> forwarded to the backend on Railway (BACKEND_ORIGIN), streamed both ways
//   - /duel-socket              -> a duel's WebSocket, forwarded to the duel service on Railway (DUEL_ORIGIN, YGO-111)
//   - /assets/...               -> the build's script and style files, cached for a year (YGO-213; see assetFile)
//   - everything else           -> the built frontend (dist/), with index.html for app routes like /leagues/abc
//
// Serving the API under the site's own domain is what keeps the session cookie first-party and needs no CORS,
// exactly like the Vite dev proxy. Card images don't come through here: they're on cards.ygodraftduel.com (R2).

interface Env {
  ASSETS: { fetch(request: Request): Promise<Response> };
  BACKEND_ORIGIN: string; // e.g. https://ygo-backend-production.up.railway.app
  CANONICAL_HOST: string; // ygodraftduel.com
  DUEL_ORIGIN?: string; // the duel service's public Railway domain; unset, there are no duels
  // Proves to the backend that a request came through here (YGO-296): a Worker secret (`wrangler secret put
  // ORIGIN_SECRET`), never in wrangler.jsonc. The backend's own ORIGIN_SECRET must accept it (docs/deploy.md section 4).
  ORIGIN_SECRET?: string;
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const url = new URL(request.url);
    if (url.hostname === `www.${env.CANONICAL_HOST}`) {
      url.hostname = env.CANONICAL_HOST;
      return Response.redirect(url.toString(), 301);
    }
    if (url.pathname === "/api" || url.pathname.startsWith("/api/")) return toBackend(request, url, env);
    if (url.pathname === "/duel-socket") return toDuelService(request, url, env);
    if (url.pathname.startsWith("/assets/")) return withSecurityHeaders(await assetFile(request, env), url);
    return withSecurityHeaders(await env.ASSETS.fetch(request), url);
  },
};

// The site's own pages and files carry these (YGO-294, from the security review). The API's answers have Spring's.
//   - The policy lets pages run only the site's own scripts (no inline ones: the theme script is a file), load
//     images from here, the card image domain and Google's profile pictures, and talk only to this host.
//   - No other site may frame a page (frame-ancestors), so none can lay its own buttons over ours.
// A new outside source (fonts, an embed) must be added here, or the browser refuses it: the console says so.
function withSecurityHeaders(res: Response, url: URL): Response {
  const out = new Response(res.body, res);
  out.headers.set("Content-Security-Policy", [
    "default-src 'self'",
    "script-src 'self'",
    "style-src 'self' 'unsafe-inline'", // React's style attributes
    "img-src 'self' data: blob: https://cards.ygodraftduel.com https://*.googleusercontent.com",
    "font-src 'self' data:",
    "media-src 'self' blob: data:",
    `connect-src 'self' wss://${url.host}`,
    "worker-src 'self' blob:",
    "object-src 'none'",
    "base-uri 'self'",
    "form-action 'self'",
    "frame-ancestors 'none'",
  ].join("; "));
  out.headers.set("Strict-Transport-Security", "max-age=31536000");
  out.headers.set("X-Content-Type-Options", "nosniff");
  out.headers.set("X-Frame-Options", "DENY");
  out.headers.set("Referrer-Policy", "strict-origin-when-cross-origin");
  out.headers.set("Permissions-Policy", "camera=(), microphone=(), geolocation=(), payment=()");
  return out;
}

// Vite names every file under /assets/ by a hash of its contents, so a given address never changes: browsers may keep
// it for a year without asking again (the default made them check on every visit). index.html itself keeps the
// default, so a deploy is picked up on the next visit.
//
// A file this deploy doesn't have (one from an earlier build, asked for by a tab opened before the deploy) is a 404.
// The single-page fallback would otherwise answer with index.html, which the browser can't run as a script; the
// 404 lets the app notice and reload (lazyPages.tsx).
const IMMUTABLE = "public, max-age=31536000, immutable";

async function assetFile(request: Request, env: Env): Promise<Response> {
  const res = await env.ASSETS.fetch(request);
  if (res.headers.get("content-type")?.startsWith("text/html")) {
    return new Response("Not found", { status: 404, headers: { "content-type": "text/plain", "cache-control": "no-store" } });
  }
  if (res.status !== 200 && res.status !== 304) return res;
  const out = new Response(res.body, res);
  out.headers.set("cache-control", IMMUTABLE);
  return out;
}

function toBackend(request: Request, url: URL, env: Env): Promise<Response> {
  const headers = new Headers(request.headers);
  // Only this Worker says where the request came from (YGO-294): whatever a browser sent as X-Forwarded-* goes.
  for (const name of [...headers.keys()]) if (name.startsWith("x-forwarded-")) headers.delete(name);
  const proto = url.protocol.replace(":", "");
  // Tell Spring the address the browser used (server.forward-headers-strategy: framework), so redirects and
  // Google's sign-in callback point at ygodraftduel.com, not at Railway. The standard Forwarded header wins in
  // Spring, and no proxy between here and the app rewrites it; X-Forwarded-* are sent too for anything else.
  headers.set("Forwarded", `proto=${proto};host="${url.host}"`);
  headers.set("X-Forwarded-Host", url.host);
  headers.set("X-Forwarded-Proto", proto);
  // The backend answers only requests carrying this (YGO-296): its Railway address is public, and a request sent
  // there straight would skip Cloudflare and could claim any X-Forwarded-* it liked.
  headers.delete("x-origin-secret");
  if (env.ORIGIN_SECRET) headers.set("X-Origin-Secret", env.ORIGIN_SECRET);
  return fetch(new URL(url.pathname + url.search, env.BACKEND_ORIGIN), {
    method: request.method,
    headers,
    body: request.body,
    // Pass redirects (sign-in, sign-out) to the browser instead of following them here.
    redirect: "manual",
  });
}

// A duel's WebSocket (YGO-111). Same origin for the browser, so the duel service's origin check sees the site; the
// token in the query string says which duel and player. Passing the request on keeps the Upgrade, and Cloudflare
// joins the two sockets. The browser's cookies and any Authorization stay here (YGO-294): the duel service never
// needs the site's session, so it never sees it.
function toDuelService(request: Request, url: URL, env: Env): Promise<Response> | Response {
  if (!env.DUEL_ORIGIN) return new Response("Duels aren't set up", { status: 503 });
  if (request.headers.get("Upgrade")?.toLowerCase() !== "websocket")
    return new Response("Expected a WebSocket", { status: 426 });
  const headers = new Headers(request.headers);
  headers.delete("Cookie");
  headers.delete("Authorization");
  return fetch(new Request(new URL(url.pathname + url.search, env.DUEL_ORIGIN), new Request(request, { headers })));
}

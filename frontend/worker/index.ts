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
    if (url.pathname.startsWith("/assets/")) return assetFile(request, env);
    return env.ASSETS.fetch(request);
  },
};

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
  const proto = url.protocol.replace(":", "");
  // Tell Spring the address the browser used (server.forward-headers-strategy: framework), so redirects and
  // Google's sign-in callback point at ygodraftduel.com, not at Railway. The standard Forwarded header wins in
  // Spring, and no proxy between here and the app rewrites it; X-Forwarded-* are sent too for anything else.
  headers.set("Forwarded", `proto=${proto};host="${url.host}"`);
  headers.set("X-Forwarded-Host", url.host);
  headers.set("X-Forwarded-Proto", proto);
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
// joins the two sockets.
function toDuelService(request: Request, url: URL, env: Env): Promise<Response> | Response {
  if (!env.DUEL_ORIGIN) return new Response("Duels aren't set up", { status: 503 });
  if (request.headers.get("Upgrade")?.toLowerCase() !== "websocket")
    return new Response("Expected a WebSocket", { status: 426 });
  return fetch(new Request(new URL(url.pathname + url.search, env.DUEL_ORIGIN), request));
}

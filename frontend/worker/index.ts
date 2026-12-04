// The site's front door on Cloudflare (YGO-89). One Worker on ygodraftduel.com (and www.):
//   - www.ygodraftduel.com/...  -> 301 to ygodraftduel.com/... (one canonical host, which Google's sign-in needs)
//   - /api/...                  -> forwarded to the backend on Railway (BACKEND_ORIGIN), streamed both ways
//   - everything else           -> the built frontend (dist/), with index.html for app routes like /leagues/abc
//
// Serving the API under the site's own domain is what keeps the session cookie first-party and needs no CORS,
// exactly like the Vite dev proxy. Card images don't come through here: they're on cards.ygodraftduel.com (R2).

interface Env {
  ASSETS: { fetch(request: Request): Promise<Response> };
  BACKEND_ORIGIN: string; // e.g. https://ygo-backend-production.up.railway.app
  CANONICAL_HOST: string; // ygodraftduel.com
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const url = new URL(request.url);
    if (url.hostname === `www.${env.CANONICAL_HOST}`) {
      url.hostname = env.CANONICAL_HOST;
      return Response.redirect(url.toString(), 301);
    }
    if (url.pathname === "/api" || url.pathname.startsWith("/api/")) return toBackend(request, url, env);
    return env.ASSETS.fetch(request);
  },
};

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

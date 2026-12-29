#!/usr/bin/env bash
# Production smoke test (YGO-101): checks the live site from the outside, the way a browser sees it. It changes
# nothing (starting a sign-in leaves an unused session row, which expires), so it's safe to run any time, from a
# laptop or from CI. See docs/deploy.md §5.
#
#   scripts/smoke-test.sh                       check the site as it is now
#   scripts/smoke-test.sh --commit <sha>        first wait (up to --wait seconds, default 900) until the backend
#                                               runs that commit or a later one, e.g. right after a merge
#   SMOKE_SESSION=<cookie> scripts/smoke-test.sh
#                                               also the signed-in checks, as you: the value of your SESSION cookie
#                                               on ygodraftduel.com (dev tools → Application → Cookies). It is your
#                                               sign-in, so keep it out of files, chat and CI.
#
# Settings (environment): SITE (https://ygodraftduel.com), CARDS (https://cards.ygodraftduel.com),
# BACKEND_ORIGIN (Railway's domain, read from frontend/wrangler.jsonc).
#
# What it can't check: signing in with Google, live updates between two browsers, and anything that writes. Those
# stay on the manual list in docs/deploy.md §5.
#
# Written for the bash 3.2 that macOS ships, so no associative arrays or ${x,,}.

set -u

ROOT=$(cd "$(dirname "$0")/.." && pwd)
SITE=${SITE:-https://ygodraftduel.com}
CARDS=${CARDS:-https://cards.ygodraftduel.com}
HOST=${SITE#https://}
if [ -z "${BACKEND_ORIGIN:-}" ]; then
  BACKEND_ORIGIN=$(sed -n 's/.*"BACKEND_ORIGIN": *"\([^"]*\)".*/\1/p' "$ROOT/frontend/wrangler.jsonc" 2>/dev/null | head -1)
fi
COMMIT=""
WAIT=900

while [ $# -gt 0 ]; do
  case $1 in
    --commit) COMMIT=${2:?--commit needs a sha}; shift 2 ;;
    --wait) WAIT=${2:?--wait needs seconds}; shift 2 ;;
    -h|--help) sed -n '2,20p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    *) echo "Unknown option: $1 (see --help)" >&2; exit 2 ;;
  esac
done

if [ -t 1 ]; then GREEN=$'\033[32m'; RED=$'\033[31m'; DIM=$'\033[2m'; BOLD=$'\033[1m'; RESET=$'\033[0m'
else GREEN=""; RED=""; DIM=""; BOLD=""; RESET=""; fi

TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT
FAILED=0
PASSED=0

# ---- helpers -------------------------------------------------------------------------------------------------

# req URL [curl options...]: one request, no redirects followed. Sets CODE; headers in $TMP/h, body in $TMP/b.
req() {
  local url=$1; shift
  CODE=$(curl -sS --max-time 30 -o "$TMP/b" -D "$TMP/h.raw" -w '%{http_code}' "$@" "$url" 2>"$TMP/err") || CODE=000
  tr -d '\r' < "$TMP/h.raw" > "$TMP/h" 2>/dev/null || : > "$TMP/h"
  [ -f "$TMP/b" ] || : > "$TMP/b"
}
# header NAME: the last value of that response header (case-insensitive), or nothing.
header() { grep -i "^$1:" "$TMP/h" | tail -1 | cut -d' ' -f2-; }
body_has() { grep -q -- "$1" "$TMP/b"; }
# json_field NAME: a top-level-ish scalar from the body ("x":"v" or "x":123), good enough for these small answers.
json_field() { sed -n "s/.*\"$1\":\"\{0,1\}\([^\",}]*\).*/\1/p" "$TMP/b" | head -1; }

section() { printf '\n%s%s%s\n' "$BOLD" "$1" "$RESET"; }
note() { printf '  %s%s%s\n' "$DIM" "$1" "$RESET"; }
# check NAME DETAIL COMMAND...: passes when COMMAND succeeds; DETAIL is printed under a failure.
check() {
  local name=$1 detail=$2; shift 2
  if "$@"; then
    printf '  %s✓%s %s\n' "$GREEN" "$RESET" "$name"; PASSED=$((PASSED + 1))
  else
    printf '  %s✗ %s%s\n      %s\n' "$RED" "$name" "$RESET" "$detail"; FAILED=$((FAILED + 1))
  fi
}
got() { # a one-line summary of the last response, for failure details
  local err; err=$(head -c 200 "$TMP/err" 2>/dev/null)
  printf 'got HTTP %s%s%s' "$CODE" "$( [ -n "$(header location)" ] && printf ', Location %s' "$(header location)")" \
    "$( [ -n "$err" ] && printf ' (%s)' "$err")"
}
is() { [ "$1" = "$2" ]; }
starts_with() { case $1 in "$2"*) return 0 ;; *) return 1 ;; esac; }
contains() { case $1 in *"$2"*) return 0 ;; *) return 1 ;; esac; }
at_least() { [ -n "$1" ] && [ "$1" -ge "$2" ] 2>/dev/null; }

# is_live WANTED DEPLOYED: true when the deployed commit is the wanted one or comes after it on main.
is_live() {
  [ -n "$2" ] || return 1
  starts_with "$2" "$1" && return 0
  git -C "$ROOT" cat-file -e "$2^{commit}" 2>/dev/null || git -C "$ROOT" fetch -q origin 2>/dev/null
  git -C "$ROOT" merge-base --is-ancestor "$1" "$2" 2>/dev/null
}

printf '%sSmoke test: %s%s\n' "$BOLD" "$SITE" "$RESET"

# ---- 0. wait for a deploy ----------------------------------------------------------------------------------------

if [ -n "$COMMIT" ]; then
  section "Deploy"
  deadline=$((SECONDS + WAIT))
  while :; do
    req "$SITE/api/health"
    deployed=$(json_field commit)
    if is_live "$COMMIT" "$deployed"; then
      check "Backend runs ${COMMIT:0:7} or later" "" true
      break
    fi
    if [ $SECONDS -ge $deadline ]; then
      check "Backend runs ${COMMIT:0:7} or later" \
        "after ${WAIT}s it reports ${deployed:-no commit} ($(got)). Railway → Deployments shows why." false
      break
    fi
    note "backend is at ${deployed:-?} ($CODE), waiting for ${COMMIT:0:7}…"
    sleep 20
  done
fi

# ---- 1. the site (Cloudflare Worker) ------------------------------------------------------------------------------

section "Site"

req "http://$HOST/"
check "http:// redirects to https://" "expected 301 to $SITE/, $(got)" \
  eval 'starts_with "$CODE" 30 && is "$(header location)" "$SITE/"'

req "https://www.$HOST/cards?q=smoke"
check "www. redirects to the bare domain, keeping path and query" "expected 301 to $SITE/cards?q=smoke, $(got)" \
  eval 'is "$CODE" 301 && is "$(header location)" "$SITE/cards?q=smoke"'

req "$SITE/"
check "Home page is the app" "expected 200 text/html with <div id=\"root\">, $(got)" \
  eval 'is "$CODE" 200 && contains "$(header content-type)" text/html && body_has "<div id=\"root\">"'
check "Pages carry the security headers (YGO-294, worker/index.ts)" \
  "expected a Content-Security-Policy with frame-ancestors and nosniff, got CSP: $(header content-security-policy)" \
  eval 'contains "$(header content-security-policy)" frame-ancestors && contains "$(header x-content-type-options)" nosniff'
bundle=$(sed -n 's/.*src="\(\/assets\/[^"]*\.js\)".*/\1/p' "$TMP/b" | head -1)

req "$SITE/leagues/smoke-test"
check "App routes get the app too (React Router)" "expected 200 text/html, $(got)" \
  eval 'is "$CODE" 200 && contains "$(header content-type)" text/html && body_has "<div id=\"root\">"'

if [ -n "$bundle" ]; then
  req "$SITE$bundle"
  check "Script bundle loads and was built for production (images from $CARDS)" \
    "expected 200 JavaScript containing $CARDS (.env.production), $(got), $(header content-type)" \
    eval 'is "$CODE" 200 && contains "$(header content-type)" javascript && body_has "$CARDS"'
  check "…and is cached for a year (its name changes with its contents)" \
    "expected cache-control with immutable, got: $(header cache-control)" contains "$(header cache-control)" immutable
  # A tab opened before a deploy asks for files the new build doesn't have: a 404 lets it reload (YGO-213), where the
  # single-page fallback would send index.html as the "script".
  req "$SITE/assets/smoke-test-missing.js"
  check "A missing script file is a 404, not the app page" "expected 404, $(got)" is "$CODE" 404
else
  check "Home page links a script bundle" "no /assets/*.js in the home page" false
fi

# ---- 2. the API through the Worker --------------------------------------------------------------------------------

section "API"

req "$SITE/api/health"
check "Backend answers through the site" "expected 200 {\"status\":\"ok\"}, $(got)" \
  eval 'is "$CODE" 200 && is "$(json_field status)" ok'
deployed=$(json_field commit)
[ -n "$deployed" ] && note "backend commit ${deployed:0:7}"

req "$SITE/api/auth/session"
check "Session endpoint: signed out, Google sign-in offered" "expected 200 with \"user\":null and google, $(got)" \
  eval 'is "$CODE" 200 && body_has "\"user\":null" && body_has "\"google\""'
check "Dev login is off (no dev profile)" "the session says devLogin is not false" body_has '"devLogin":false'
# A duel's socket (YGO-111): the Worker forwards /duel-socket to the duel service, which accepts the WebSocket (101)
# and sends a close frame at once for a bad token. curl doesn't answer the close, so it waits out --max-time: the
# status is read from -w whatever curl's exit code. HTTP/1.1, as browsers open sockets (over HTTP/2 the Upgrade
# header is dropped and the Worker answers 426). Skipped while duels aren't set up (the Worker answers 503).
CODE=$(curl -s --http1.1 --max-time 5 -o /dev/null -w '%{http_code}' -H "Connection: Upgrade" -H "Upgrade: websocket" \
  -H "Sec-WebSocket-Version: 13" -H "Sec-WebSocket-Key: c21va2UtdGVzdC1rZXkxMg==" -H "Origin: $SITE" \
  "$SITE/duel-socket?token=smoke-test" 2>/dev/null) || :
if is "$CODE" 503; then
  note "duels aren't set up (no DUEL_ORIGIN in wrangler.jsonc): duel socket not checked"
else
  check "A duel socket reaches the duel service" "expected 101 Switching Protocols, got HTTP $CODE" is "$CODE" 101
fi

images=on
body_has '"cardImages":false' && images=off

req "$SITE/api/dev/users"
check "Dev endpoints don't exist" "expected 404, $(got)" is "$CODE" 404

req "$SITE/api/leagues"
check "League data needs a sign-in" "expected 401, $(got)" is "$CODE" 401

req "$SITE/api/admin/card-images/status"
check "Admin endpoints need a sign-in" "expected 401, $(got)" is "$CODE" 401

# Starting a sign-in is the only part of it a script can do: the backend sends the browser to Google. The callback
# address in that redirect proves the Worker's forwarded headers reach Spring; a Railway address there would break
# sign-in (Google refuses an unregistered redirect URI).
req "$SITE/api/oauth2/authorization/google"
location=$(header location)
check "Sign-in sends you to Google" "expected 302 to accounts.google.com, $(got)" \
  eval 'is "$CODE" 302 && starts_with "$location" https://accounts.google.com/'
check "…with $SITE as the way back" "expected redirect_uri=$SITE/api/login/oauth2/code/google in $location" \
  contains "$location" "redirect_uri=$SITE/api/login/oauth2/code/google"
cookie=$(grep -i '^set-cookie: SESSION=' "$TMP/h" | tail -1)
check "Session cookie is Secure and HttpOnly" "got: ${cookie:-no SESSION cookie}" \
  eval 'contains "$cookie" "; Secure" && contains "$cookie" "; HttpOnly"'

# ---- 3. data -------------------------------------------------------------------------------------------------------

section "Data"

req "$SITE/api/explore/summary"
cards=$(json_field cards)
check "Card catalog is loaded (${cards:-?} cards)" "expected at least 10000 cards, $(got)" at_least "$cards" 10000
sync=$(sed -n 's/.*"lastSync":{"status":"\([A-Z_]*\)".*/\1/p' "$TMP/b")
# SKIPPED is healthy too: YGOPRODeck's database hadn't changed since the last import, so there was nothing to do (the
# usual result between their updates). FAILED, or no sync at all, is the problem.
check "Last catalog sync worked (${sync:-none})" "last sync status: ${sync:-none} (Railway logs: CatalogSync)" \
  eval 'is "$sync" SUCCEEDED || is "$sync" SKIPPED' 
lists=$(grep -o '"effectiveDate"' "$TMP/b" | wc -l | tr -d ' ')
expected_lists=$(ls "$ROOT"/backend/src/main/resources/banlists/tcg/*.yaml 2>/dev/null | wc -l | tr -d ' ')
if at_least "$expected_lists" 1; then
  check "Every official ban list is imported ($lists of $expected_lists)" \
    "the site has $lists official lists, the repo $expected_lists" at_least "$lists" "$expected_lists"
else
  check "Official ban lists are imported ($lists)" "none on the site" at_least "$lists" 1
fi

if [ -n "$BACKEND_ORIGIN" ]; then
  req "$BACKEND_ORIGIN/actuator/health"
  check "Backend health, database included (Railway's own check)" "expected 200 \"status\":\"UP\", $(got)" \
    eval 'is "$CODE" 200 && is "$(json_field status)" UP'
  # Everything else on that address needs the Worker's secret header (YGO-296, api/OriginSecret). Until ORIGIN_SECRET
  # is set (docs/deploy.md section 4) the backend still answers there, which is only a note.
  req "$BACKEND_ORIGIN/api/health"
  if is "$CODE" 200; then
    note "the Railway address answers without the site (ORIGIN_SECRET not set yet, docs/deploy.md section 4)"
  else
    check "The Railway address refuses requests that skip the site" "expected 404, $(got)" is "$CODE" 404
  fi
fi

# ---- 4. card images ------------------------------------------------------------------------------------------------

section "Card images"

if [ "$images" = off ]; then
  note "skipped: text-only mode is on (CARD_IMAGES_ENABLED=false, the takedown switch)"
else
  req "$SITE/api/explore/catalog"
  passcode=$(sed -n 's/[^[]*\[{[^}]*"passcode":\([0-9]*\).*/\1/p' "$TMP/b" | head -1)
  if [ -z "$passcode" ]; then
    check "A card to test images with" "the catalog's first page has no passcode, $(got)" false
  else
    # The backend first: it stores the image in the bucket if it isn't there yet, so the bucket check below can
    # expect a hit even on a fresh bucket.
    req "$SITE/api/card-images/small/$passcode.jpg"
    check "Backend serves a card image ($passcode)" "expected 200 image/jpeg, $(got)" \
      eval 'is "$CODE" 200 && is "$(header content-type)" image/jpeg'
    req "$CARDS/small/$passcode.jpg"
    check "$CARDS serves it, cached for a year" \
      "expected 200 image/jpeg with immutable caching, $(got), cache-control: $(header cache-control)" \
      eval 'is "$CODE" 200 && is "$(header content-type)" image/jpeg && contains "$(header cache-control)" immutable'
    # YGO-215: pages load the WebP, made from that JPEG.
    req "$SITE/api/card-images/small/$passcode.webp"
    check "Backend serves it as WebP" "expected 200 image/webp, $(got)" \
      eval 'is "$CODE" 200 && is "$(header content-type)" image/webp'
    req "$CARDS/small/$passcode.webp"
    check "$CARDS serves the WebP, cached for a year" \
      "expected 200 image/webp with immutable caching, $(got), cache-control: $(header cache-control)" \
      eval 'is "$CODE" 200 && is "$(header content-type)" image/webp && contains "$(header cache-control)" immutable'
  fi

  # Step 1b's cache rule: an image the bucket doesn't have yet must not be cached as missing, or it would stay
  # broken after the backend stores it.
  req "$CARDS/small/1.webp"
  check "A missing image is a 404 that isn't cached" \
    "expected 404, no max-age, cf-cache-status not HIT; $(got), cache-control: $(header cache-control), cf-cache-status: $(header cf-cache-status)" \
    eval 'is "$CODE" 404 && ! contains "$(header cache-control)" max-age && ! is "$(header cf-cache-status)" HIT'
fi

req "$SITE/api/card-images/huge/1.jpg"
check "Unknown image sizes are a 404" "expected 404, $(got)" is "$CODE" 404

# ---- 5. signed in (optional) --------------------------------------------------------------------------------------

if [ -n "${SMOKE_SESSION:-}" ]; then
  section "Signed in"
  req "$SITE/api/auth/session" -H "Cookie: SESSION=$SMOKE_SESSION"
  check "The cookie signs you in" "the session is signed out: the cookie expired or was mistyped" \
    eval '! body_has "\"user\":null" && body_has "\"displayName\""'
  check "You're a site admin (APP_ADMINS)" "\"admin\" isn't true: check APP_ADMINS on Railway against \"identity\" here" \
    body_has '"admin":true'
  req "$SITE/api/admin/card-images/status" -H "Cookie: SESSION=$SMOKE_SESSION"
  check "Admin endpoints answer" "expected 200, $(got)" is "$CODE" 200
  [ "$CODE" = 200 ] && note "image warm-up: $(head -c 300 "$TMP/b")"
fi

# ---- summary -------------------------------------------------------------------------------------------------------

echo
if [ "$FAILED" -eq 0 ]; then
  printf '%s%d checks passed.%s\n' "$GREEN" "$PASSED" "$RESET"
  [ -z "${SMOKE_SESSION:-}" ] && note "signed-in checks skipped (set SMOKE_SESSION to run them)"
  exit 0
fi
printf '%s%d of %d checks failed.%s\n' "$RED" "$FAILED" $((PASSED + FAILED)) "$RESET"
exit 1

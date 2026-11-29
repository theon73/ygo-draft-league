#!/usr/bin/env python3
"""Generate official ban list YAML files (see OfficialBanListFile) from Yugipedia.

Each Yugipedia list page, e.g. "September 2007 Lists (TCG)", holds one {{Limitation list}}
template with the full list, its start date and the previous / next page titles. This reads
that template through the MediaWiki API (one request per page, one every 3 seconds, backing off on HTTP 429) and writes
banlists/tcg/<start date>.yaml. The app never calls Yugipedia: the files are committed, and
`./gradlew importBanLists` checks every name against the catalog.

  # one page, printed (nothing written)
  python3 tools/yugipedia_banlists.py --page "September 2007 Lists (TCG)"

  # one page, written to src/main/resources/banlists/tcg/
  python3 tools/yugipedia_banlists.py --page "September 2007 Lists (TCG)" --write

  # follow `next` from a page to the newest list, writing each one
  python3 tools/yugipedia_banlists.py --page "..." --follow --write

Existing files are never overwritten (they may have hand-added passcodes) unless --overwrite.
Standard library only.
"""

import argparse
import datetime
import json
import pathlib
import re
import subprocess
import sys
import time
import urllib.parse

API = "https://yugipedia.com/api.php"
WIKI = "https://yugipedia.com/wiki/"
USER_AGENT = "ygo-league-banlist-import/0.1 (one-off ban list transcription)"
OUT_DIR = pathlib.Path(__file__).resolve().parent.parent / "src/main/resources/banlists/tcg"
SECTIONS = [("forbidden", "forbidden"), ("limited", "limited"), ("semi_limited", "semiLimited")]
DELAY_SECONDS = 3.0
RETRIES = 5
# Yugipedia page titles can't contain '#' or '<>', so these cards are listed under a stand-in
# name. Map them to the official name the catalog uses (found by `./gradlew importBanLists`).
OFFICIAL_NAMES = {
    "Morphing Jar 2": "Morphing Jar #2",
    "Maliss P Dormouse": "Maliss <P> Dormouse",
    "Maliss P White Rabbit": "Maliss <P> White Rabbit",
    "Maliss P Chessy Cat": "Maliss <P> Chessy Cat",
    "Maliss P March Hare": "Maliss <P> March Hare",
    "Maliss Q White Binder": "Maliss <Q> White Binder",
    "Maliss Q Red Ransom": "Maliss <Q> Red Ransom",
    "Maliss Q Hearts Crypter": "Maliss <Q> Hearts Crypter",
    "Maliss C GWC-06": "Maliss <C> GWC-06",
    "Maliss C MTP-07": "Maliss <C> MTP-07",
    "Maliss C TB-11": "Maliss <C> TB-11",
}


class ListError(Exception):
    pass


def fetch_wikitext(title):
    query = urllib.parse.urlencode({
        "action": "parse", "page": title, "prop": "wikitext",
        "redirects": 1, "format": "json", "formatversion": 2,
    })
    # curl rather than urllib: the python.org macOS build has no root certificates until its
    # "Install Certificates" step is run, and curl uses the system's trust store.
    # Yugipedia answers 429 when we go too fast; back off and retry rather than fail the walk.
    for attempt in range(1, RETRIES + 1):
        result = subprocess.run(
            ["curl", "-sS", "--max-time", "30", "-A", USER_AGENT,
             "-w", "\n%{http_code}", f"{API}?{query}"],
            capture_output=True, text=True)
        if result.returncode != 0:
            raise ListError(f"{title}: request failed: {result.stderr.strip()}")
        body, _, status = result.stdout.rpartition("\n")
        if status == "200":
            break
        if status in ("429", "503") and attempt < RETRIES:
            wait = 30 * attempt
            print(f"  HTTP {status}, waiting {wait}s (attempt {attempt}/{RETRIES})", file=sys.stderr)
            time.sleep(wait)
            continue
        raise ListError(f"{title}: HTTP {status}")
    data = json.loads(body)
    if "error" in data:
        raise ListError(f"{title}: {data['error'].get('info', data['error'])}")
    return data["parse"]["title"], data["parse"]["wikitext"]


def template_params(wikitext, title):
    """The {{Limitation list}} template's parameters, as {name: raw value}."""
    starts = [m.start() for m in re.finditer(r"\{\{\s*Limitation list\b", wikitext)]
    if len(starts) != 1:
        raise ListError(f"{title}: expected one {{{{Limitation list}}}} template, found {len(starts)}")
    # The template ends at the }} that closes it; card lines hold no nested templates we keep,
    # but count braces anyway so a stray {{...}} inside doesn't end it early.
    depth, i, start = 0, starts[0], starts[0]
    while i < len(wikitext):
        if wikitext.startswith("{{", i):
            depth += 1; i += 2; continue
        if wikitext.startswith("}}", i):
            depth -= 1; i += 2
            if depth == 0: break
            continue
        i += 1
    body = wikitext[start + 2:i - 2]
    params = {}
    for m in re.finditer(r"^\|\s*(\w+)\s*=(.*?)(?=^\||\Z)", body, re.M | re.S):
        params[m.group(1)] = m.group(2)
    return params


def card_names(raw, title, section):
    names = []
    for line in raw.splitlines():
        line = line.split("//", 1)[0].strip()          # "Card // prev::Limited" notes
        if not line:
            continue
        line = re.sub(r"\[\[(?:[^|\]]*\|)?([^\]]*)\]\]", r"\1", line)  # [[Card]] / [[Page|Card]]
        if re.search(r"[\[\]{}<>|]", line):
            raise ListError(f"{title}: unexpected markup in {section}: {line!r}")
        names.append(OFFICIAL_NAMES.get(line, line))
    return names


def parse_list(title, wikitext):
    p = template_params(wikitext, title)
    medium = p.get("medium", "").strip()
    if medium != "TCG":
        raise ListError(f"{title}: medium is {medium!r}, not TCG")
    try:
        # Some pages end the date with a period or a <ref>: "February 7, 2022."
        raw = re.sub(r"<ref.*", "", p["start_date"], flags=re.S).strip().rstrip(".").strip()
        start = datetime.datetime.strptime(raw, "%B %d, %Y").date()
    except (KeyError, ValueError):
        raise ListError(f"{title}: can't read start_date {p.get('start_date')!r}")
    sections = {key: card_names(p.get(param, ""), title, param) for param, key in SECTIONS}
    seen = {}
    for key, names in sections.items():
        for n in names:
            if n.casefold() in seen:
                raise ListError(f"{title}: {n!r} is in both {seen[n.casefold()]} and {key}")
            seen[n.casefold()] = key
    return {
        "title": title,
        "start": start,
        "end": p.get("end_date", "").strip() or None,
        "format": p.get("format", "").strip() or None,
        "prev": p.get("prev", "").strip() or None,
        "next": p.get("next", "").strip() or None,
        "sections": sections,
    }


def yaml_quote(s):
    return '"' + s.replace("\\", "\\\\").replace('"', '\\"') + '"'


def to_yaml(lst):
    url = WIKI + urllib.parse.quote(lst["title"].replace(" ", "_"), safe="()_,'-")
    name = f"TCG {lst['start']:%B %Y}"
    out = [
        f"# {name} Forbidden & Limited List"
        + (f" ({lst['format']})." if lst["format"] else "."),
        f"# Generated from Yugipedia by tools/yugipedia_banlists.py on {datetime.date.today()}.",
        "# Card names are quoted because some contain ': ' (see OfficialBanListFile).",
        f"name: {yaml_quote(name)}",
        f"effective: {lst['start']}",
        f"source: {yaml_quote(url)}",
    ]
    for key, names in lst["sections"].items():
        if not names:
            continue
        out.append(f"{key}:")
        out.extend(f"  - {yaml_quote(n)}" for n in names)
    return "\n".join(out) + "\n"


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--page", required=True, help='Yugipedia page title, e.g. "September 2007 Lists (TCG)"')
    ap.add_argument("--follow", action="store_true", help="continue through each list's `next` page")
    ap.add_argument("--write", action="store_true", help=f"write files to {OUT_DIR} instead of printing")
    ap.add_argument("--out", type=pathlib.Path, default=OUT_DIR, help="output directory for --write")
    ap.add_argument("--overwrite", action="store_true", help="replace files that already exist")
    args = ap.parse_args()

    title, seen = args.page, set()
    while title:
        if title in seen:
            raise ListError(f"loop in next links at {title}")
        seen.add(title)
        actual, text = fetch_wikitext(title)
        lst = parse_list(actual, text)
        counts = ", ".join(f"{len(v)} {k}" for k, v in lst["sections"].items())
        print(f"{lst['start']}  {actual}: {counts}", file=sys.stderr)
        doc = to_yaml(lst)
        if args.write:
            path = args.out / f"{lst['start']}.yaml"
            if path.exists() and not args.overwrite:
                print(f"  skipped, {path.name} exists (use --overwrite)", file=sys.stderr)
            else:
                args.out.mkdir(parents=True, exist_ok=True)
                path.write_text(doc, encoding="utf-8")
                print(f"  wrote {path.name}", file=sys.stderr)
        else:
            sys.stdout.write(doc)
        title = lst["next"] if args.follow else None
        if title:
            time.sleep(DELAY_SECONDS)


if __name__ == "__main__":
    try:
        main()
    except ListError as e:
        sys.exit(f"error: {e}")

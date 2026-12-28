#!/usr/bin/env python3
"""Generate the bot's card tags (YGO-119) from the vendored EDOPro card scripts.

The duel bot's card rules (docs/bot-card-rules.md) work on families of cards: a wipe that hits both sides, removal
that targets one monster, an equip that adds 1000 ATK, a monster that destroys its attacker when destroyed in battle.
This reads each pool card's Lua script and records what each of its effects does, in a form the bot can reason with:

    {"code": 53129443, "name": "Dark Hole", "effects": [
        {"action": "destroy", "side": "both", "zone": "monster", "scope": "all", "when": "spell", ...}]}

Scripts are regular (one Effect.CreateEffect block per effect, targets and groups chosen with
Duel.SelectTarget / Duel.GetMatchingGroup(filter, tp, my locations, opponent's locations, ...)), so a pattern reader
gets most of them; whatever it can't follow is marked "review" with the reason, for a person to check. Hand-made
corrections live in pools/tag-overrides.jsonl and replace a card's generated effects; they survive regeneration.

Run from backend/duel-service:
    python3 tools/card_tags.py            # writes src/main/resources/bot/card-tags.jsonl and pools/tags-review.md
"""
import argparse
import json
import math
import pathlib
import re
import sqlite3
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
SCRIPTS = ROOT / "vendor" / "CardScripts"
POOLS = ROOT / "pools"
OUT = ROOT / "src" / "main" / "resources" / "bot" / "card-tags.jsonl"
REVIEW = POOLS / "tags-review.md"
OVERRIDES = POOLS / "tag-overrides.jsonl"

# ---- Lua reading

def strip_comments(src):
    src = re.sub(r"--\[\[.*?\]\]", "", src, flags=re.S)
    return re.sub(r"--[^\n]*", "", src)


BLOCK_OPEN = re.compile(r"\b(function|if|do|repeat)\b")
BLOCK_CLOSE = re.compile(r"\b(end|until)\b")


def functions(src):
    """Every `function s.name(...) ... end` (and local function name), by name: its body text."""
    out = {}
    for m in re.finditer(r"function\s+(?:s\.|[A-Za-z_]\w*\.)?([A-Za-z_]\w*)\s*\(", src):
        name, i, depth = m.group(1), m.end(), 1
        # Walk tokens, counting blocks; `for/while ... do` open one block (counted at `do`).
        for t in re.finditer(r"\b(function|if|do|repeat|end|until)\b|\"(?:\\.|[^\"])*\"|'(?:\\.|[^'])*'", src[i:]):
            w = t.group(1)
            if not w:
                continue
            if w in ("function", "if", "do", "repeat"):
                depth += 1
            else:
                depth -= 1
                if depth == 0:
                    out.setdefault(name, src[i:i + t.start()])
                    break
    return out


def args(call_text):
    """Top-level comma-separated arguments of the first parenthesised list in `call_text`."""
    start = call_text.find("(")
    if start < 0:
        return []
    depth, cur, out = 0, "", []
    for ch in call_text[start:]:
        if ch in "([{":
            depth += 1
            if depth == 1:
                continue
        elif ch in ")]}":
            depth -= 1
            if depth == 0:
                out.append(cur.strip())
                return out
        if ch == "," and depth == 1:
            out.append(cur.strip())
            cur = ""
        else:
            cur += ch
    return out


def calls(body, name):
    """Every call `name(...)` in `body`, as its argument lists."""
    out = []
    for m in re.finditer(re.escape(name) + r"\s*\(", body):
        out.append(args(body[m.start():]))
    return out

# ---- effects

class Effect:
    def __init__(self):
        self.props = {}

    def get(self, key):
        return self.props.get(key)


# YGO-276: the summon procedures the scripts build with a helper instead of Effect.CreateEffect: a Fusion Spell
# (Fusion.CreateSummonEff, Polymerization's Fusion.RegisterSummonEff), a Ritual Spell (Ritual.AddProc..., Ritual.CreateProc).
HELPER_EFFECTS = [(r"Fusion\.(?:CreateSummonEff|RegisterSummonEff)", "fusionsummon"),
                  (r"Ritual\.(?:CreateProc|AddProcGreater|AddProcGreaterCode|AddProcEqual|AddProcEqualCode)", "ritualsummon")]


def helper_effect(kind):
    e = Effect()
    e.props = {"Type": "EFFECT_TYPE_ACTIVATE", "Code": "EVENT_FREE_CHAIN", "Helper": kind}
    return e


def logical_lines(src):
    """The script's lines, with a call whose brackets close on a later line joined into one (YGO-276: a function written
    in place, `e1:SetOperation(function(e,tp) ... end)`, over several lines)."""
    out, buf, depth = [], "", 0
    for line in src.splitlines():
        stripped = line.strip()
        if not buf and not re.match(r"\w+:Set\w+\(", stripped):
            out.append(stripped)
            continue
        buf = (buf + "\n" + stripped) if buf else stripped
        depth = sum(1 for ch in re.sub(r"\"(?:\\.|[^\"])*\"|'(?:\\.|[^'])*'", "", buf) if ch == "(") - \
            sum(1 for ch in re.sub(r"\"(?:\\.|[^\"])*\"|'(?:\\.|[^'])*'", "", buf) if ch == ")")
        if depth <= 0:
            out.append(buf)
            buf = ""
    if buf:
        out.append(buf)
    return out


def effect_blocks(src):
    """The effects a script registers: Effect.CreateEffect(...) variables with their Set* calls, and :Clone() copies."""
    effects, order = {}, []
    for line in logical_lines(src):
        line = line.strip()
        m = re.match(r"(?:local\s+)?(\w+)\s*=\s*Effect\.CreateEffect\(", line)
        if m:
            effects[m.group(1)] = Effect()
            continue
        helper = next(((p, kind) for p, kind in HELPER_EFFECTS if re.search(p + r"\(", line)), None)
        if helper:
            m = re.match(r"(?:local\s+)?(\w+)\s*=\s*" + helper[0] + r"\(", line)
            if m:   # local e1=Fusion.CreateSummonEff(c,...), then its Set* calls and c:RegisterEffect(e1)
                effects[m.group(1)] = helper_effect(helper[1])
            else:   # registered at once: Fusion.RegisterSummonEff(c), c:RegisterEffect(Fusion.CreateSummonEff(...))
                order.append(helper_effect(helper[1]))
            continue
        m = re.match(r"(?:local\s+)?(\w+)\s*=\s*(\w+):Clone\(\)", line)
        if m and m.group(2) in effects:
            e = Effect()
            e.props = dict(effects[m.group(2)].props)
            effects[m.group(1)] = e
            continue
        m = re.match(r"(\w+):Set(\w+)\((.*)\)\s*$", line, re.S)
        if m and m.group(1) in effects:
            effects[m.group(1)].props[m.group(2)] = m.group(3).strip()
            continue
        m = re.search(r"RegisterEffect\((\w+)", line)
        if m and m.group(1) in effects:
            order.append(effects[m.group(1)])
    return order


LOC = {"LOCATION_MZONE": "monster", "LOCATION_SZONE": "spelltrap", "LOCATION_ONFIELD": "field",
       "LOCATION_HAND": "hand", "LOCATION_GRAVE": "grave", "LOCATION_DECK": "deck", "LOCATION_REMOVED": "banished",
       "LOCATION_EXTRA": "extra", "LOCATION_FZONE": "fieldzone", "LOCATION_PZONE": "pzone",
       "LOCATION_STZONE": "spelltrap"}   # with the stzone filter: not the Field Zone (YGO-200)


def zones(expr):
    expr = expr.replace(" ", "")
    if expr in ("0", "nil", ""):
        return set()
    found = {v for k, v in LOC.items() if k in expr}
    if not found:
        found = {"?" + expr}
    return found


def side_and_zone(mine, theirs):
    a, b = zones(mine), zones(theirs)
    side = "both" if a and b else "opp" if b else "own" if a else "?"
    z = a | b
    zone = "field" if "field" in z or {"monster", "spelltrap"} <= z else next(iter(sorted(z))) if len(z) == 1 else "+".join(sorted(z))
    return side, zone


ACTIONS = [  # (Duel function, action name)
    ("Duel.Destroy", "destroy"), ("Duel.Remove", "banish"), ("Duel.SendtoHand", "tohand"),
    ("Duel.SendtoDeck", "todeck"), ("Duel.SendtoGrave", "tograve"), ("Duel.ChangePosition", "position"),
    ("Duel.GetControl", "control"), ("Duel.Draw", "draw"), ("Duel.Damage", "damage"), ("Duel.Recover", "recover"),
    ("Duel.SpecialSummon", "specialsummon"), ("Duel.NegateActivation", "negate"), ("Duel.NegateSummon", "negate"),
    ("Duel.NegateEffect", "negate"), ("Duel.Equip", "equip"), ("Duel.DiscardHand", "discard"),
    ("Duel.SendtoExtraP", "toextra"), ("Duel.SwapControl", "control"), ("Duel.SpecialSummonStep", "specialsummon"),
    ("Duel.NegateAttack", "negate-attack"),
    # YGO-276: the 2017 pool's. A card attached to an Xyz as material (Number 101 takes the opponent's monster), a Synchro
    # or Xyz Summon an effect makes (Urgent Tuning, Wonder Xyz), a card Set by an effect.
    ("Duel.Overlay", "attach"), ("Duel.SynchroSummon", "synchrosummon"), ("Duel.XyzSummon", "xyzsummon"),
    ("Duel.SSet", "set"), ("Duel.MoveToField", "place"),   # Crystal Pair: a Crystal Beast from the Deck to the Spell Zone
]
# YGO-276: the Fusion and Ritual helpers an ordinary effect calls (Absorb Fusion's Fusion.SummonEffOP(params)).
HELPER_CALLS = [(r"Fusion\.(?:SummonEffOP|CreateSummonEff)\(", "fusionsummon"), (r"Ritual\.(?:Operation|CreateProc)\(", "ritualsummon")]

FILTERS = [  # (pattern in a filter body, tag)
    (r"IsFaceup\(\)", "faceup"), (r"IsFacedown\(\)", "facedown"), (r"IsDefensePos\(\)", "defense"),
    (r"IsAttackPos\(\)", "attack"), (r"IsPosition\(POS_FACEDOWN_DEFENSE\)", "facedown-defense"),
    # YGO-199: positions named in IsPosition, and checks that say a position or a kind without naming it.
    (r"IsPosition\(POS_FACEUP_ATTACK\)", "faceup"), (r"IsPosition\(POS_FACEUP_ATTACK\)", "attack"),
    (r"IsPosition\(POS_FACEUP_DEFENSE\)", "faceup"), (r"IsPosition\(POS_FACEUP_DEFENSE\)", "defense"),
    (r"IsPosition\(POS_FACEUP\)", "faceup"), (r"IsPosition\(POS_FACEDOWN\)", "facedown"),
    (r"IsPosition\(POS_ATTACK\)", "attack"), (r"IsPosition\(POS_DEFENSE\)", "defense"),
    (r"IsCanTurnSet\(", "faceup"), (r"HasNonZero(?:Attack|Defense)\(", "faceup"),
    (r"HasNonZeroAttack\(", "atk>=1"), (r"HasNonZeroDefense\(", "def>=1"),   # YGO-200: Catnipped Kitty, DEF to 0
    (r"IsContinuousSpellTrap\(", "faceup"), (r"IsContinuousSpellTrap\(", "continuous"), (r"IsCanBeSpecialSummoned\(", "monster"), (r"IsType\(TYPE_NORMAL\)", "normal"),
    (r"IsSpellTrap\(\)", "spelltrap"), (r"IsMonster\(\)", "monster"), (r"IsSpell\(\)", "spell"), (r"IsTrap\(\)", "trap"),
    (r"IsSummonType\(SUMMON_TYPE_SPECIAL\)|IsSpecialSummoned\(\)", "specialsummoned"), (r"IsType\(TYPE_TOKEN\)", "token"),
    (r"GetEquipCount\(\)\s*>\s*0|GetEquipGroup", "equipped"), (r"IsType\(TYPE_EQUIP\)", "equipspell"),
    (r"IsType\(TYPE_CONTINUOUS\)", "continuous"), (r"IsType\(TYPE_FIELD\)", "fieldspell"),
    (r"GetSequence\(\)\s*<\s*5", "stzone"),
    # YGO-200: the Extra Deck kinds and Tuners (the 2017 pool), and effects that can be negated (face-up)
    (r"IsType\(TYPE_TUNER\)", "tuner"), (r"IsType\(TYPE_SYNCHRO\)", "synchro"), (r"IsType\(TYPE_XYZ\)", "xyz"),
    (r"IsType\(TYPE_PENDULUM\)", "pendulum"), (r"IsType\(TYPE_RITUAL\)|IsRitualMonster\(", "ritual"),
    (r"IsType\(TYPE_EFFECT\)", "effect"), (r"IsNegatable\(", "faceup"), (r"IsNegatable\(", "has-effect"),
    (r"IsNegatableSpellTrap\(", "faceup"), (r"IsNegatableSpellTrap\(", "spelltrap"),
    (r"IsNegatableMonster\(", "faceup"), (r"IsNegatableMonster\(", "has-effect"), (r"IsNegatableMonster\(", "monster"),   # YGO-200: Tornado: a Spell & Trap Zone, not the Field Zone
    (r"IsContinuousSpell\(", "continuous"), (r"IsContinuousSpell\(", "spell"),
    (r"IsContinuousTrap\(", "continuous"), (r"IsContinuousTrap\(", "trap"), (r"IsType\(TYPE_FUSION\)", "fusion"),
]
VALUE_FILTERS = [  # (method, tag prefix): IsRace(RACE_MACHINE) -> race:MACHINE, IsLevelBelow(4) -> level<=4
    ("IsRace", "race:"), ("IsAttribute", "attribute:"), ("IsLevelBelow", "level<="), ("IsLevelAbove", "level>="),
    ("IsAttackBelow", "atk<="), ("IsAttackAbove", "atk>="), ("IsDefenseBelow", "def<="), ("IsDefenseAbove", "def>="),
    ("IsCode", "code:"), ("IsOriginalCode", "code:"), ("IsSetCard", "set:"),
    ("IsAttributeExcept", "attribute!:"), ("IsRaceExcept", "race!:"),   # YGO-200: Evilswarm Golem, not DARK
]


# Checks that a card *can* be affected, which every target must pass anyway: they restrict nothing.
NEUTRAL = re.compile(r"Is(?:AbleTo\w+|Destructable|CanBe\w+|Releasable\w*|Controler(?:CanBeChanged)?|CanTurnSet|CanChangePosition|"
                     r"RelateTo\w+|Location|OnField|HasLevel|Status|Previous\w*|Reason)\(|GetSequence\(|IsSSetable\(")


OPPOSITE = {"IsAttackPos": "IsDefensePos", "IsDefensePos": "IsAttackPos", "IsFaceup": "IsFacedown", "IsFacedown": "IsFaceup"}


def without_negations(body):
    """A filter body with its negated checks read right (YGO-198: Shield Crush's `not c:IsAttackPos()` was tagged
    "attack"): a negated position or face check becomes its opposite, any other negated check is dropped. Not in a
    guard clause."""
    if re.search(r"then\s+return\s+false", body):
        return body   # `if not c:IsX() then return false end` is a guard: the check is a requirement (Level Up!)
    body = re.sub(r"not\s+([\w.]+):(IsAttackPos|IsDefensePos|IsFaceup|IsFacedown)\(\)",
                  lambda m: m.group(1) + ":" + OPPOSITE[m.group(2)] + "()", body)
    return re.sub(r"not\s+[\w.]+:Is\w+\((?:[^()]|\([^()]*\))*\)", "true", body)


def filter_tags(fn_name, fns, seen=None):
    """What a filter function (or Card.IsX / aux.TRUE / aux.FaceupFilter(...)) requires of a card."""
    seen = seen or set()
    fn_name = fn_name.strip()
    m = re.match(r"aux\.NecroValleyFilter\((.*)\)$", fn_name)
    if m:
        fn_name = m.group(1).strip()
    if fn_name in ("aux.TRUE", "nil", ""):
        return [], True
    m = re.match(r"aux\.AND\((.*)\)$", fn_name)
    if m:   # YGO-199: Spiritualism's aux.AND(Card.IsSpellTrap,Card.IsAbleToHand): every part's checks
        tags, ok = [], True
        for part in args("(" + m.group(1) + ")"):
            t, k = filter_tags(part, fns, seen)
            tags += t
            ok = ok and k
        return sorted(set(tags)), ok
    m = re.match(r"Card\.(\w+)(?:\((.*)\))?$", fn_name, re.S)
    if m:   # YGO-200: Card.IsPosition with SelectTarget's extra argument (D2 Shield's POS_FACEUP_DEFENSE)
        body = "c:" + m.group(1) + "(" + (m.group(2) or "") + ")"
    else:
        m = re.match(r"aux\.FaceupFilter\((.*)\)$", fn_name)
        if m:
            inner = args("(" + m.group(1) + ")")
            tags, ok = (["faceup"], True)
            if inner:
                t, ok2 = value_filter(inner[0].replace("Card.", ""), inner[1:])
                tags += t
                ok = ok and ok2
            return tags, ok
        name = fn_name.replace("s.", "")
        if name not in fns or name in seen:
            return ["?" + fn_name], False
        seen.add(name)
        body = fns[name]
    body = without_negations(body)
    tags = alternatives_tags(body, fns, seen)
    known = len(tags) > 0 or re.fullmatch(r"\s*return\s+true\s*", body or "") is not None or (
        bool(NEUTRAL.search(body or "")) and not re.search(r"\b(?:Is|Get)(?!AbleTo|Destructable|CanBe|Releasable|Controler|"
        r"CanTurnSet|CanChangePosition|RelateTo|Location|OnField|HasLevel|Status|Previous|Reason|Sequence|SSetable)\w+\(", body or ""))
    return sorted(set(tags)), known


def body_tags(body, fns, seen):
    """The checks in a filter body with no `or` left in it."""
    tags = [t for p, t in FILTERS if re.search(p, body)]
    for method, prefix in VALUE_FILTERS:
        for a in calls(body, ":" + method) + calls(body, "Card." + method):
            if a:
                v = a[-1] if method in ("IsCode", "IsOriginalCode") else a[0]
                if not v.strip():
                    continue   # Card.IsCode passed as a filter, its code an argument the reader didn't see
                if prefix.endswith("=") and not re.fullmatch(r"\s*\d+\s*", v):
                    continue   # YGO-199: Cyber Laser Dragon's IsAttackAbove(atk), a number from the duel, was tagged atk>=atk
                if prefix in ("race:", "attribute:", "set:", "race!:", "attribute!:") and not CONSTANTS.fullmatch(v.strip()):
                    continue   # YGO-200: Genex Ally Duradark's IsAttribute(att), an Attribute from the duel
                tags.append(prefix + clean_const(v))
    # YGO-200: comparisons written out (Level Eater's c:GetLevel()>=5), with a plain number only, and only in a filter
    # with no `if` (Agido's guard and Blind Destruction's die roll compare in one case of several).
    for stat, key in [] if re.search(r"\bif\b", body) else (("GetLevel", "level"), ("GetRank", "level"), ("GetAttack", "atk"), ("GetDefense", "def"),
                      ("GetBaseAttack", "atk"), ("GetBaseDefense", "def"), ("GetOriginalLevel", "level")):
        for op, n in re.findall(r"\b" + stat + r"\(\)\s*(>=|<=|>|<|==)\s*(\d+)\b(?!\s*[*/+-])", body):
            n = int(n)
            if op in (">=", ">"):
                tags.append(f"{key}>={n + (1 if op == '>' else 0)}")
            elif op in ("<=", "<"):
                tags.append(f"{key}<={n - (1 if op == '<' else 0)}")
            elif n > 0:
                tags += [f"{key}>={n}", f"{key}<={n}"]
    # Calls to other s.filters inside: follow them.
    for inner in re.findall(r"s\.(\w+filter\w*)\(", body):
        t, _ = filter_tags("s." + inner, fns, seen)
        tags += t
    return tags


def split_top(expr, word="or"):
    """`expr` split at `word` where it stands outside every bracket."""
    parts, depth, start = [], 0, 0
    for m in re.finditer(r"[()]|\b" + word + r"\b", expr):
        t = m.group(0)
        if t == "(":
            depth += 1
        elif t == ")":
            depth -= 1
        elif depth <= 0:   # a filter's text starts with the `)` closing its parameters
            parts.append(expr[start:m.start()])
            start = m.end()
    parts.append(expr[start:])
    return parts


def or_group(body):
    """The first bracketed group with an `or` of its own (not inside a deeper bracket): (start, end, inside), or None."""
    stack = []
    for i, ch in enumerate(body):
        if ch == "(":
            stack.append(i)
        elif ch == ")" and stack:
            start = stack.pop()
            inside = body[start + 1:i]
            if len(split_top(inside)) > 1:
                return start, i + 1, inside
    return None


def guarded_tags(body, fns, seen):
    """
    YGO-200: a filter with guard clauses. `if not X then return false end` requires X (Level Up!); `if X then return
    false end` requires X's opposite where it has one (Metalfoes Silverd's `if c:IsFacedown()`: face-up), else nothing;
    other `if` blocks (Silverd's free-zone count) say nothing. Then whatever the filter's last return requires.
    """
    tags = []
    for cond in re.findall(r"\bif\s+((?:(?!\bthen\b)[\s\S])*?)\s+then\s+return\s+false\b", body):
        # `if not A or not B then return false`: A and B are both required (Level Up!); so are A, B and C in
        # `if not (A and B and C)` (Level Down!?)
        m = re.fullmatch(r"\s*not\s*\(([\s\S]*)\)\s*", cond)
        if m and len(split_top(" " + m.group(1) + " ")) == 1:
            cond = " or ".join("not " + p.strip() for p in split_top(" " + m.group(1) + " ", "and"))
        for part in split_top(" " + cond + " "):
            m = re.fullmatch(r"\s*(not\s+)?([\w.]+:(\w+)\((?:[^()]|\([^()]*\))*\))\s*", part)
            if not m:
                continue
            call, method = m.group(2), m.group(3)
            if m.group(1):
                tags += body_tags(call, fns, set(seen))
            elif method in OPPOSITE:
                tags += body_tags(call.replace(method, OPPOSITE[method]), fns, set(seen))
    rest = body
    while True:   # the if blocks out, innermost first
        shorter = re.sub(r"\bif\b(?:(?!\bif\b)[\s\S])*?\bend\b", " ", rest, count=1)
        if shorter == rest:
            break
        rest = shorter
    def returned(text):
        out = []
        for r in re.findall(r"\breturn\b([\s\S]*?)(?=\breturn\b|\bend\b|\belse(?:if)?\b|$)", text):
            if not re.fullmatch(r"\s*(?:true|false|nil)?\s*", r):
                out.append(set(alternatives_tags(without_negations(r), fns, set(seen))))
        return out
    final = returned(rest)
    if final:
        tags += sorted(final[-1])
    else:   # every return inside a branch (Blind Destruction's die roll): what all of them require
        branches = returned(body)
        if branches:
            tags += sorted(set.intersection(*branches))
    return tags


def alternatives_tags(body, fns, seen):
    """
    YGO-199: a check joined by `or` was read as if joined by `and` (De-Spell's `c:IsFacedown() or c:IsSpell()` became
    facedown and spell). Now only what every alternative requires is kept: a bracketed `(a or b)` keeps the checks
    both a and b make, and so does a filter that is `a or b` as a whole. Guard clauses are read as before.
    """
    if re.search(r"then\s+return\b", body):
        return guarded_tags(body, fns, seen)
    common = []
    while True:
        g = or_group(body)
        if not g:
            break
        start, end, inside = g
        alts = [set(alternatives_tags(a, fns, set(seen))) for a in split_top(inside)]
        common += sorted(set.intersection(*alts))
        body = body[:start] + "true" + body[end:]
    alts = split_top(body)
    if len(alts) > 1:
        return common + sorted(set.intersection(*[set(body_tags(a, fns, set(seen))) for a in alts]))
    return common + body_tags(body, fns, seen)


def value_filter(method, rest):
    for m, prefix in VALUE_FILTERS:
        if method == m and rest:
            return [prefix + clean_const(rest[0])], True
    for p, t in FILTERS:
        if re.search(p, method + "()"):
            return [t], True
    return ["?" + method], False


# One constant or several (`RACE_FIEND|RACE_ZOMBIE`, `{SET_PHOTON,SET_GALAXY}`): not a variable from the duel.
CONSTANTS = re.compile(r"\{?\s*(?:[A-Z][A-Z0-9_]*|0x[0-9a-fA-F]+)(?:\s*[|,+]\s*(?:[A-Z][A-Z0-9_]*|0x[0-9a-fA-F]+))*\s*\}?")


def clean_const(v):
    parts = re.split(r"[|,+]", v.strip().strip("{}"))
    out = []
    for x in parts:
        x = re.sub(r"^(RACE|ATTRIBUTE|TYPE)_", "", x.strip())
        if re.fullmatch(r"0x[0-9a-fA-F]+", x):   # a set code written as a number: its name (YGO-200)
            x = SET_NAMES.get(int(x, 16), x)
        elif x.startswith("CARD_") and x in CARD_CODES:   # a card named by constant: its code (YGO-200)
            x = str(CARD_CODES[x])
        out.append(x)
    return "|".join(out)


# ---- archetypes (YGO-200): each pool card's, so the bot can tell which cards a `set:` filter admits

def archetype_constants():
    """SET_X = 0x... from the scripts' archetype list."""
    out = {}
    path = SCRIPTS / "archetype_setcode_constants.lua"
    if path.exists():
        for name, val in re.findall(r"^(SET_\w+)\s*=\s*(0x[0-9a-fA-F]+)", path.read_text(errors="ignore"), re.M):
            out[name] = int(val, 16)
    return out


SETS = archetype_constants()


def card_constants():
    """CARD_X = <code> from the scripts' constants (CARD_JINZO = 77585513)."""
    out = {}
    for path in SCRIPTS.glob("*.lua"):
        for name, val in re.findall(r"^(CARD_\w+)\s*=\s*(\d+)", path.read_text(errors="ignore"), re.M):
            out.setdefault(name, int(val))
    return out


CARD_CODES = card_constants()
SET_NAMES = {v: k for k, v in SETS.items()}


def in_archetype(card_setcode, set_value):
    """The engine's rule (IsSetCard): the base archetype matches, and a sub-archetype's bits must all be there."""
    return (card_setcode & 0xfff) == (set_value & 0xfff) and (card_setcode & 0xf000 & set_value) == (set_value & 0xf000)


def card_sets(codes):
    """Every archetype name each card belongs to, from its set codes in the card database."""
    out = {}
    for db in sorted((ROOT / "vendor" / "BabelCDB").glob("*.cdb")):
        con = sqlite3.connect(db)
        for code, setcode in con.execute("select id, setcode from datas"):
            if code in codes and code not in out:
                own = [(setcode >> (16 * i)) & 0xffff for i in range(4)]
                names = sorted(n for n, v in SETS.items() if any(sc and in_archetype(sc, v) for sc in own))
                out[code] = names
        con.close()
    return out


def first_number(expr):
    m = re.fullmatch(r"\s*(\d+)\s*", expr or "")
    return int(m.group(1)) if m else None

# ---- reading one effect

WHEN_CODES = {
    "EVENT_FREE_CHAIN": "free", "EVENT_SUMMON_SUCCESS": "summon", "EVENT_FLIP_SUMMON_SUCCESS": "flipsummon",
    "EVENT_SPSUMMON_SUCCESS": "spsummon", "EVENT_ATTACK_ANNOUNCE": "attack", "EVENT_BE_BATTLE_TARGET": "battletarget",
    "EVENT_BATTLE_DESTROYED": "destroyed-by-battle", "EVENT_BATTLED": "battled", "EVENT_BATTLE_DESTROYING": "destroys-by-battle",
    "EVENT_DESTROYED": "destroyed", "EVENT_TO_GRAVE": "to-grave", "EVENT_FLIP": "flip", "EVENT_CHAINING": "chaining",
    "EVENT_SUMMON": "summoning", "EVENT_SPSUMMON": "spsummoning", "EVENT_FLIP_SUMMON": "flipsummoning",
    "EVENT_PHASE+PHASE_STANDBY": "standby", "EVENT_PHASE+PHASE_END": "end", "EVENT_DAMAGE_STEP_END": "damage-step-end",
    "EVENT_BATTLE_DAMAGE": "battle-damage", "EVENT_PRE_DAMAGE_CALCULATE": "damage-calc", "EVENT_LEAVE_FIELD": "leaves-field",
}


def when_of(e):
    t = e.get("Type") or ""
    code = (e.get("Code") or "").replace(" ", "").replace("|", "+")
    ev = WHEN_CODES.get(code, code.lower().replace("event_", "") if code else "")
    if "EFFECT_TYPE_ACTIVATE" in t:
        return "activate" + (":" + ev if ev and ev != "free" else "")
    if "EFFECT_TYPE_FLIP" in t:
        return "flip"
    if "EFFECT_TYPE_IGNITION" in t:
        return "ignition"
    if "EFFECT_TYPE_QUICK" in t:
        return "quick" + (":" + ev if ev and ev != "free" else "")
    if "EFFECT_TYPE_TRIGGER" in t:
        return "trigger:" + (ev or "?")
    if "EFFECT_TYPE_EQUIP" in t:
        return "equip"
    if "EFFECT_TYPE_FIELD" in t or "EFFECT_TYPE_SINGLE" in t:
        return "continuous"
    return "?" + t


def costs_of(e, fns):
    name = (e.get("Cost") or "").replace("s.", "")
    out, ok = [], True
    if not name:
        return out, ok
    m = re.match(r"Cost\.(\w+)(?:\((.*)\))?$", name, re.S)
    if m:
        kind, arg = m.group(1), (m.group(2) or "").strip()
        known = {"SelfTribute": "tribute-self", "SelfToGrave": "send-self", "SelfDiscardToGrave": "discard-self",
                 "SelfDiscard": "discard-self", "SelfBanish": "banish-self", "SelfToDeck": "self-to-deck",
                 "SelfToHand": "self-to-hand", "SelfRelease": "tribute-self",
                 # YGO-276
                 "SelfReveal": "reveal-self", "SelfToExtra": "self-to-extra", "SelfChangePosition": "position-self",
                 "RemoveCounterFromSelf": "counters", "RemoveCounterFromField": "counters"}
        if kind in ("HintSelectedEffect", "SoftOncePerBattle"):
            return [], True   # YGO-276: bookkeeping, nothing paid
        if kind == "Replaceable":
            # YGO-276: Cost.Replaceable(base): the base cost, which another card may pay instead
            parts = args("(" + arg + ")")
            return costs_of({"Cost": parts[0]}, fns) if parts else (["?Cost.Replaceable"], False)
        if kind == "Discard":
            # YGO-276: Cost.Discard(filter, other, min, max): min cards, 1 when it isn't given
            parts = args("(" + arg + ")")
            n = first_number(parts[2]) if len(parts) > 2 else 1
            return [f"discard:{n if n is not None else '?'}"], n is not None
        if kind == "PayLP":
            n = first_number(arg)
            return [f"lp:{n}" if n is not None else "lp:?"], n is not None
        if kind == "DetachFromSelf":
            # YGO-221: an Xyz's material, the fewest the cost takes (Castel's 1 and 2, Number 101's 2).
            n = re.match(r"\s*(\d+)", arg)
            return [f"detach:{n.group(1)}" if n else "detach:1"], True
        if kind == "AND":
            # Cost.AND(a, b...): every part is paid (Coach King Giantrainer: a material and the LP).
            out = []
            for part in args("(" + arg + ")"):
                sub, sub_ok = costs_of({"Cost": part}, fns)
                out += sub
                ok = ok and sub_ok
            return out, ok
        if kind in known:
            return [known[kind]], True
        return ["?Cost." + kind], False
    if name.startswith("DragonRuler.") and "Discard" in name:
        return ["discard-self", "discard:1"], True   # YGO-276: this card and another of its Attribute (or a Dragon)
    if name in ("aux.RemainFieldCost", "aux.TRUE"):
        return [], True   # YGO-276: a Continuous Trap that stays on the field: bookkeeping, nothing paid
    if name.startswith("aux.IceBarrierDiscardCost"):
        return ["discard:1"], True
    if name.startswith("aux."):
        if "bfgcost" in name:
            return ["banish-self-from-grave"], True
        if "selfreleasecost" in name or "SelfReleaseCost" in name:
            return ["tribute-self"], True
        if "dxmcostgen" in name or "PayLPCost" in name:
            pass
        return ["?" + name], False
    body = fns.get(name)
    if body is None:
        return ["?" + name], False
    for a in calls(body, "Duel.PayLPCost"):
        amount = a[1] if len(a) > 1 else ""
        if "GetLP" in amount and "/2" in amount.replace(" ", ""):
            out.append("lp:half")
        elif first_number(amount) is not None:
            out.append(f"lp:{first_number(amount)}")
        else:
            out.append("lp:?")
            ok = False
    for a in calls(body, "Duel.DiscardHand"):
        n = first_number(a[2]) if len(a) > 2 else None
        out.append(f"discard:{n or '?'}")
    if re.search(r"Duel\.Release\(|SelectReleaseGroup|CheckReleaseGroup", body):
        n = None
        for a in calls(body, "Duel.SelectReleaseGroupCost") + calls(body, "Duel.SelectReleaseGroup"):
            n = first_number(a[2]) if len(a) > 2 else None
        out.append(f"tribute:{n or '?'}")
    if re.search(r"Duel\.Remove\(", body):
        out.append("banish")
    if re.search(r"Duel\.SendtoGrave\(e:GetHandler\(\)|SendtoGrave\(c,", body):
        out.append("send-self")
    if re.search(r"Duel\.SendtoGrave\(", body) and "send-self" not in out and "discard" not in " ".join(out):
        out.append("send-to-grave")
    if re.search(r"RemoveCounter\(", body):
        out.append("counters")
    for a in calls(body, "RemoveOverlayCard") + calls(body, "Duel.RemoveOverlayCard"):
        # YGO-221: c:RemoveOverlayCard(tp,min,max,REASON_COST), or Duel's with the sides first
        nums = [first_number(x) for x in a if re.fullmatch(r"\d+", x.strip())]
        out.append(f"detach:{nums[0] if nums else 1}")
    if re.search(r"DiscardDeck\(", body):
        out.append("mill")
    # YGO-276: more of what a cost function does
    if re.search(r"Duel\.SendtoDeck\(", body):
        out.append("return-to-deck")   # Card Trader, Assault Teleport: cards back to the Deck
    if re.search(r"Duel\.SendtoHand\(", body):
        out.append("return-to-hand")   # Blackwing - Zephyros: a face-up card back to the hand
    if re.search(r"Duel\.ConfirmCards\(", body) and not out:
        out.append("reveal")   # a card in hand shown to the opponent
    if re.search(r"Duel\.Destroy\(", body) and not out:
        out.append("destroy-own")
    if not out:
        calls_other = [n for n in re.findall(r"\bs\.(\w+)\(", body) if "filter" not in n.lower() and "chk" not in n.lower()]
        if re.search(r"(?:Duel|\w+):RegisterEffect\(|Duel\.RegisterEffect\(", body) and not calls_other:
            # "You can't Special Summon except ... this turn": a restriction the player takes on, nothing paid
            return ["lock-self"], True
        if not calls_other and not re.search(r"Duel\.(?!Hint|IsExisting|Get|IsPlayer|SetTarget|SetOperationInfo|"
                                             r"RegisterFlagEffect|SelectYesNo|SelectOption|HintSelection|Is)\w+\(", body):
            # Only a label or a flag. Often the label tells the target function to pay the cost there (Gift of the
            # Martyr, Metamorphosis: `e:SetLabel(1)`, then the Tribute in the target): read what that one pays.
            target = fns.get((e.get("Target") or "").replace("s.", ""), "")
            if "SetLabel" in body and re.search(r"REASON_COST|Duel\.Release\(|PayLPCost|DiscardHand\(", target):
                if re.search(r"SelectOption|SelectEffect", target):
                    return ["?mode-cost"], False   # paid for one of its modes only (Enemy Controller's Tribute)
                paid, paid_ok = costs_of({"Cost": "s._paid_in_target"}, dict(fns, _paid_in_target=target))
                return paid, paid_ok
            return [], True   # nothing paid (Assault Mode Activate's label is read again by its operation)
        ok = False
        out.append("?other")
    return out, ok


# What a target selection is for, from the hint the player sees as it's made (Duel.Hint(HINT_SELECTMSG,tp,HINTMSG_X)).
HINT_ACTIONS = {"DESTROY": "destroy", "REMOVE": "banish", "CONTROL": "control", "SPSUMMON": "specialsummon",
                "RTOHAND": "bounce", "ATOHAND": "search", "TODECK": "todeck", "TOGRAVE": "tograve",
                "POSCHANGE": "position", "EQUIP": "equip"}
HARMFUL = {"destroy", "banish", "bounce", "todeck", "tograve", "control"}


def with_extra(a):
    """A SelectTarget's filter, with the argument passed after `nil` when it's a Card method (Card.IsPosition,
    POS_FACEUP_ATTACK): the check it makes."""
    f = a[1].strip()
    if re.fullmatch(r"Card\.\w+", f) and len(a) > 8 and re.fullmatch(r"[A-Z][A-Z0-9_|]*|0x[0-9a-fA-F]+|\d+", a[8].strip()):
        return f + "(" + a[8].strip() + ")"
    return f


def target_groups(bodies, sel, fns):
    """
    YGO-199: the cards an effect targets, one group per Duel.SelectTarget: Mystic Box targets one of the opponent's
    monsters (destroyed) and one of the player's own (given to the opponent). Each group has its side, zone, count,
    filter and the action its selection hint names (None when the hint names none). Only when there are groups in
    different places; one place is one group, as before.
    """
    starts = [m.start() for m in re.finditer(r"Duel\.SelectTarget\(", bodies)]
    groups, prev = [], 0
    for b, at in zip(sel, starts):
        between = bodies[prev:at]
        hints = re.findall(r"HINTMSG_(\w+)", between)
        prev = at
        if groups and re.search(r"\belse(?:if)?\b", between):
            # a mode the player picks instead (Orca: a monster, or a Spell/Trap): another effect, not another target
            groups[0]["modes"] = True
            break
        if len(b) < 6:
            continue
        side, zone = side_and_zone(b[3], b[4])
        filt, known = filter_tags(with_extra(b), fns)
        if "LOCATION_STZONE" in b[3] + b[4] and "stzone" not in filt:
            filt = sorted(filt + ["stzone"])
        if "grave" in zone and "SpElimFilter" in fns.get(b[1].strip().replace("s.", ""), ""):
            zone = zone.replace("grave+monster", "grave")
        groups.append({"side": side, "zone": zone, "count": first_number(b[6]) if len(b) > 6 else None,
                       "filter": filt, "filterKnown": known, "action": HINT_ACTIONS.get(hints[-1]) if hints else None})
    if len({(g["side"], g["zone"]) for g in groups}) < 2:
        return groups[:1]
    return groups


def main_group(groups):
    """The group the effect is judged by: the first, unless that one only costs the player their own cards (Two-Pronged
    Attack's two monsters) and another reaches the opponent's: then the effect is removal with a price."""
    first = groups[0]
    if first["side"] == "own" and first["action"] in HARMFUL:
        for want in (lambda g: g["side"] == "opp",
                     lambda g: g["side"] == "both" and g["action"] in HARMFUL,   # Diamond Dire Wolf: any card (YGO-200)
                     lambda g: g["side"] == "own" and g["action"] == "specialsummon"):   # Baxia: a revival for a price
            for i, g in enumerate(groups):
                if i and want(g):
                    return i
    return 0


def target_info(e, fns):
    """Who and what an effect acts on, from its target and operation functions."""
    bodies = ""
    for key in ("Target", "Operation"):
        name = (e.get(key) or "").replace("s.", "")
        if name in fns:
            bodies += "\n" + fns[name]
    info = {"bodies": bodies}
    sel = calls(bodies, "Duel.SelectTarget")
    grp = calls(bodies, "Duel.GetMatchingGroup") + calls(bodies, "Duel.GetFieldGroup")
    choose = calls(bodies, "Duel.SelectMatchingCard")
    # YGO-195: Duel.GetFirstMatchingCard(filter, tp, mine, theirs, ex): the one card a fixed search takes (Harpie Queen's
    # Harpies' Hunting Ground), so the bot can tell when it already holds it.
    first = calls(bodies, "Duel.GetFirstMatchingCard")
    if sel:
        a = sel[0]
        if len(a) >= 6:
            info["side"], info["zone"] = side_and_zone(a[3], a[4])
            info["scope"] = "target"
            info["count"] = first_number(a[6]) if len(a) > 6 else None
            info["filter"], info["filterKnown"] = filter_tags(with_extra(a), fns)
            if "LOCATION_STZONE" in a[3] + a[4] and "stzone" not in info["filter"]:
                info["filter"] = sorted(info["filter"] + ["stzone"])
            # YGO-199: aux.SpElimFilter lets a monster on the field count only under Spirit Elimination: the Graveyard.
            if "grave" in info["zone"] and "SpElimFilter" in fns.get(a[1].strip().replace("s.", ""), ""):
                info["zone"] = info["zone"].replace("grave+monster", "grave")
            groups = target_groups(bodies, sel, fns)
            if groups and groups[0].get("modes"):
                info["modes"] = True
            if len(groups) > 1:
                primary = main_group(groups)
                g = groups[primary]
                info.update({k: g[k] for k in ("side", "zone", "count", "filter", "filterKnown")})
                info["primaryAction"] = g["action"]
                info["also"] = [x for i, x in enumerate(groups) if i != primary]
    elif grp:
        a = grp[0]
        if a and a[0].startswith("tp") or len(a) in (3, 4) and not grp[0][0].startswith(("aux", "s.", "Card", "function")):
            # GetFieldGroup(tp, mine, theirs)
            info["side"], info["zone"] = side_and_zone(a[1], a[2]) if len(a) >= 3 else ("?", "?")
            info["filter"], info["filterKnown"] = [], True
        elif len(a) >= 4:
            info["side"], info["zone"] = side_and_zone(a[2], a[3])
            info["filter"], info["filterKnown"] = filter_tags(a[0], fns)
        info["scope"] = "all"
        if re.search(r"GetMinGroup\(Card\.GetAttack\)", bodies):
            info["scope"], info["pick"] = "pick", "lowest-atk"
        elif re.search(r"GetMaxGroup\(Card\.GetAttack\)", bodies):
            info["scope"], info["pick"] = "pick", "highest-atk"
        elif re.search(r"GetMaxGroup\(Card\.GetDefense\)", bodies):
            info["scope"], info["pick"] = "pick", "highest-def"
        elif re.search(r"GetMinGroup\(Card\.GetDefense\)", bodies):
            info["scope"], info["pick"] = "pick", "lowest-def"
        elif re.search(r"RandomSelect\(", bodies):
            info["scope"], info["pick"] = "pick", "random"
        elif re.search(r":Select\(tp,", bodies):
            info["scope"] = "choose"
    elif choose:
        a = choose[0]
        if len(a) >= 5:
            info["side"], info["zone"] = side_and_zone(a[3], a[4])
            info["scope"] = "choose"
            info["count"] = first_number(a[6]) if len(a) > 6 else None
            info["filter"], info["filterKnown"] = filter_tags(a[1], fns)
    elif first and len(first[0]) >= 4:
        a = first[0]
        info["side"], info["zone"] = side_and_zone(a[2], a[3])
        info["scope"], info["count"] = "choose", 1
        info["filter"], info["filterKnown"] = filter_tags(a[0], fns)
    elif re.search(r"\beg\b", bodies) and re.search(r"Duel\.(Destroy|Remove|SendtoHand|SendtoDeck|NegateSummon|ChangePosition)\(\s*(eg|g|tc|sg)\b", bodies):
        info["side"], info["zone"], info["scope"] = "event", "monster", "event"
        for a in calls(bodies, "eg:Filter") + calls(bodies, "eg:IsExists"):
            if a:
                info["filter"], info["filterKnown"] = filter_tags(a[0], fns)
                break
    elif re.search(r"Duel\.GetAttacker\(\)", bodies):
        info["side"], info["zone"], info["scope"] = "opp", "monster", "attacker"
    elif re.search(r"e:GetHandler\(\)|GetHandler\(\)", bodies) and not re.search(r"Duel\.(Select|GetMatching|GetField)", bodies):
        info["side"], info["zone"], info["scope"] = "own", "self", "self"
    return info


def variable_amount(expr, bodies):
    """What a damage or recover amount that depends on the duel is made of (rules 11-12): {"each": 500, "per":
    "opp-monster"} for Just Desserts, "turn" for Wave-Motion Cannon's turn counter, "attacker-atk" for Magic Cylinder,
    "target-atk" for a target's ATK. Empty when it can't be followed."""
    expr = expr.strip()
    if re.fullmatch(r"\w+", expr):
        m = re.search(r"(?:local\s+)?" + re.escape(expr) + r"\s*=\s*([^\n]+)", bodies)
        if m and m.group(1).strip() != expr and "GetChainInfo" not in m.group(1):
            expr = m.group(1).strip()
        elif re.search(r"SetTargetParam\((\w+)\)", bodies):
            inner = re.search(r"SetTargetParam\((\w+)\)", bodies).group(1)
            m = re.search(r"(?:local\s+)?" + re.escape(inner) + r"\s*=\s*([^\n]+)", bodies)
            if m:
                expr = m.group(1).strip()
    each = re.search(r"\*\s*(\d+)", expr)
    out = {"each": int(each.group(1))} if each else {}
    flat = expr.replace(" ", "")
    if "GetTurnCounter()" in flat:
        out["per"] = "turn"
    elif re.search(r"GetFieldGroupCount\(1-tp,LOCATION_MZONE,0\)|GetFieldGroupCount\(tp,0,LOCATION_MZONE\)", flat):
        out["per"] = "opp-monster"
    elif "GetAttack()" in flat and ("GetAttacker()" in bodies.replace(" ", "")) and not each:
        out["per"] = "attacker-atk"
    elif re.search(r"tc:GetAttack\(\)$", flat):
        out["per"] = "target-atk"
    return out if "per" in out else {}


# YGO-276: what an effect registers when it calls nothing that acts on cards: locks, extra attacks, Levels, immunity.
REGISTERED = [(r"EFFECT_CANNOT_ACTIVATE\b", "no-activate", True),
              (r"EFFECT_CANNOT_(?:SPECIAL_SUMMON|SUMMON|FLIP_SUMMON|MSET)\b", "no-summon", True),
              (r"EFFECT_EXTRA_ATTACK(?:_MONSTER)?\b", "extra-attack", False),
              (r"EFFECT_(?:UPDATE_LEVEL|CHANGE_LEVEL(?:_FINAL)?)\b", "level", False),
              (r"EFFECT_IMMUNE_EFFECT\b", "immune", False),
              (r"EFFECT_INDESTRUCTABLE(?:_COUNT)?\b", "protect", False),
              (r"EFFECT_AVOID_BATTLE_DAMAGE\b", "no-battle-damage", False)]


def registered_actions(e, code, bodies):
    """The actions an effect registers (REGISTERED). A lock on players counts only when it reaches the opponent: one on
    its own player alone (SetTargetRange(1,0): "you can't Special Summon this turn") is a drawback, not what it does."""
    out = []
    text = code + "\n" + bodies
    for pattern, action, players in REGISTERED:
        found = [m for m in re.finditer(pattern, text)]
        if not found:
            continue
        if players:
            ranges = [re.search(r"SetTargetRange\(\s*(\d)\s*,\s*(\d)\s*\)", text[m.end():m.end() + 400]) for m in found]
            if pattern and code and re.fullmatch(pattern, code):
                ranges.append(re.match(r"\s*(\d)\s*,\s*(\d)\s*", e.get("TargetRange") or "") )
            if ranges and all(r and r.group(1) == "1" and r.group(2) == "0" for r in ranges if r) and any(ranges):
                continue
        if action not in out:
            out.append(action)
    return out


SPELL_TRAP_VALUE = re.compile(r"IsSpellTrapEffect\(\)|IsActiveType\(\s*TYPE_SPELL\s*[+|]\s*TYPE_TRAP\s*\)"
                              r"|IsHasType\(\s*EFFECT_TYPE_ACTIVATE\s*\)")


def stops_spell_traps(e, code, bodies, fns):
    """YGO-277: a lock on activating (EFFECT_CANNOT_ACTIVATE) that stops every Spell and Trap, from its value function
    (Sasuke Samurai #2, Anti-Magic Arrows: re:IsSpellTrapEffect(); Whirlwind Weasel: every card's activation). Locks on
    a named card, a declared type, only Spells or only Traps, or monsters' effects don't count."""
    values = []
    for m in re.finditer(r"EFFECT_CANNOT_ACTIVATE\b", bodies):
        v = re.search(r"SetValue\(\s*(s\.\w+|function[\s\S]*?end\s*\))", bodies[m.end():m.end() + 400])
        if v:
            values.append(fns.get(v.group(1)[2:], "") if v.group(1).startswith("s.") else v.group(1))
    if code == "EFFECT_CANNOT_ACTIVATE" and e.get("Value"):
        values.append(fns.get(e["Value"].replace("s.", ""), ""))
    # "and" narrows it: Barkion's Bark stops only Traps (IsTrap() and ...), Spellbreaker only Spells.
    return bool(values) and all(SPELL_TRAP_VALUE.search(v) and not re.search(r"\band\b", v) for v in values)


def lock_side(e, code, bodies):
    """Who a lock on players reaches (YGO-276): opp, both, or None when it isn't one (SetTargetRange(own, theirs))."""
    text = code + "\n" + bodies
    sides = set()
    for m in re.finditer(r"EFFECT_CANNOT_(?:ACTIVATE|SPECIAL_SUMMON|SUMMON|FLIP_SUMMON|MSET)\b", text):
        r = re.search(r"SetTargetRange\(\s*(\d)\s*,\s*(\d)\s*\)", text[m.end():m.end() + 400])
        if r is None and re.fullmatch(r"EFFECT_CANNOT_\w+", code or ""):
            r = re.match(r"\s*(\d)\s*,\s*(\d)\s*", e.get("TargetRange") or "")
        if r:
            sides.add({("0", "1"): "opp", ("1", "1"): "both", ("1", "0"): "own"}.get((r.group(1), r.group(2)), "?"))
    sides.discard("own")
    return None if not sides else "both" if "both" in sides or len(sides) > 1 else sides.pop()


def read_effect(e, fns, card_kind):
    if e.get("Helper"):
        # YGO-276: a Fusion or Ritual Spell's summon, built by the scripts' helper: the bot's own monster from the Extra
        # Deck (Fusion) or the hand (Ritual), its materials from the hand or field.
        out = {"when": when_of(e), "actions": [e.get("Helper")], "side": "own",
               "zone": "extra" if e.get("Helper") == "fusionsummon" else "hand", "scope": "choose", "count": 1}
        if e.get("CountLimit"):
            out["oncePerTurn"] = True
        if e.get("Condition"):
            out["conditional"] = True
        return out
    t = target_info(e, fns)
    bodies = t.pop("bodies")
    out = {"when": when_of(e)}
    review = []
    actions = []
    for fn, action in ACTIONS:
        if fn + "(" in bodies and action not in actions:
            actions.append(action)
    for pattern, action in HELPER_CALLS:
        if re.search(pattern, bodies + (e.get("Operation") or "")) and action not in actions:
            actions.append(action)
            if "side" not in t:
                t.update({"side": "own", "zone": "extra" if action == "fusionsummon" else "hand", "scope": "choose"})
    cat = e.get("Category") or ""
    if not actions:
        # Stat changes and restrictions are registered effects, not Duel calls.
        code = e.get("Code") or ""
        if re.search(r"EFFECT_UPDATE_ATTACK|EFFECT_SET_ATTACK|EFFECT_UPDATE_DEFENSE|EFFECT_SET_DEFENSE", code + bodies):
            actions.append("stat")
        if re.search(r"EFFECT_CANNOT_ATTACK", code + bodies):
            actions.append("cannot-attack")
        if re.search(r"EFFECT_INDESTRUCTABLE_BATTLE", code + bodies):
            actions.append("battle-protect")
        if re.search(r"EFFECT_INDESTRUCTABLE_EFFECT", code + bodies):
            actions.append("effect-protect")
        if re.search(r"EFFECT_PIERCE", code + bodies):
            actions.append("pierce")
        if re.search(r"EFFECT_DIRECT_ATTACK", code + bodies):
            actions.append("direct-attack")
        if re.search(r"EFFECT_DISABLE\b|EFFECT_DISABLE_EFFECT", code + bodies):
            actions.append("negate-effects")
        if re.search(r"EFFECT_SET_CONTROL", code + bodies):
            actions.append("control")   # Snatch Steal: control while equipped
        if code == "EFFECT_ATTACK_COST":
            actions.append("attack-cost")   # Dark Elf: LP paid to attack (rule 13)
        if code == "EFFECT_CANNOT_ACTIVATE":
            cond = fns.get((e.get("Condition") or "").replace("s.", ""), "")
            value = fns.get((e.get("Value") or "").replace("s.", ""), "")
            if "IsBattlePhase" in cond and "IsTrap" in value:
                actions.append("no-traps-in-battle")   # Mirage Dragon (YGO-123)
        if not actions and when_of(e) != "continuous":
            # Only for an effect the player uses: the lasting effects a resolving effect registers on cards (Level
            # Tuning's -1 Level) are read with the effect that registers them, not as the card's own.
            actions += registered_actions(e, code, bodies)
            if "no-activate" in actions and stops_spell_traps(e, code, bodies, fns):
                actions.append("no-spell-trap")
            lock = lock_side(e, code, bodies)
            if lock:
                t.update({"side": lock, "zone": "player", "scope": "all"})
    if "EFFECT_EXTRA_RELEASE" in bodies:
        actions.append("tribute-theirs")   # Soul Exchange: the opponent's monster can be Tributed this turn (YGO-126)
    if "EFFECT_CANNOT_BP" in fns.get((e.get("Cost") or "").replace("s.", ""), "") + bodies:
        actions.append("no-battle")   # ...and its player skips this turn's Battle Phase
    if re.search(r"EFFECT_SKIP_DP\)[\s\S]{0,120}?SetTargetRange\(1,\s*0\)", bodies):
        actions.append("skip-draw")   # Reckless Greed: its player skips their Draw Phase (YGO-123)
    if not actions:
        return None
    out["actions"] = actions
    if "tohand" in actions:
        # Searching (from the deck or graveyard) or bouncing (from the field)?
        if t.get("zone") in ("deck", "grave", "deck+grave") or "CATEGORY_SEARCH" in cat:
            out["actions"] = ["search" if a == "tohand" else a for a in actions]
        elif t.get("zone") in ("monster", "spelltrap", "field"):
            out["actions"] = ["bounce" if a == "tohand" else a for a in actions]
    for k in ("side", "zone", "scope", "count", "pick", "filter"):
        if t.get(k) not in (None, [], ""):
            out[k] = t[k]
    if t.get("filterKnown") is False:
        review.append("filter not understood: " + ",".join(t.get("filter", [])))
    if t.get("modes"):
        review.append("the effect has modes; the tag holds the first one's target")
    if t.get("also"):
        # YGO-199: the effect's other targets, each with its own action; the effect's actions are its main target's,
        # plus those no target names (a draw after the destruction).
        named = {g["action"] for g in t["also"] if g["action"]}
        if t.get("primaryAction"):
            out["actions"] = [a for a in out["actions"] if a == t["primaryAction"] or a not in named]
        also = []
        for g in t["also"]:
            x = {"actions": [g["action"]] if g["action"] else list(out["actions"]), "side": g["side"], "zone": g["zone"]}
            if g["count"] is not None:
                x["count"] = g["count"]
            if g["filter"]:
                x["filter"] = g["filter"]
            if not g["action"]:
                review.append(f"a further target's action is a guess: {g['side']} {g['zone']}")
            if g["filterKnown"] is False:
                review.append("a further target's filter not understood: " + ",".join(g["filter"]))
            also.append(x)
        out["also"] = also
    if out["when"] == "equip" or "upkeep" in out["actions"]:
        pass   # the equipped monster, or the card itself when its upkeep isn't paid
    elif "side" not in out and set(out["actions"]) & {"destroy", "banish", "bounce", "todeck", "tograve", "position", "control"}:
        review.append("no target or group found")
    elif out.get("side") == "?" or "?" in str(out.get("zone", "")):
        review.append("locations not understood")
    # Amounts: damage, recover, draw count, stat change.
    param = [first_number(a[0]) for a in calls(bodies, "Duel.SetTargetParam") if a]
    player = [a[0].replace(" ", "") for a in calls(bodies, "Duel.SetTargetPlayer") if a]
    for fn, key in (("Duel.Damage", "damage"), ("Duel.Recover", "recover"), ("Duel.Draw", "draw")):
        for a in calls(bodies, fn):
            if len(a) >= 2:
                n = first_number(a[1])
                if n is None and param and param[0] is not None and re.fullmatch(r"\w+", a[1]):
                    n = param[0]   # Duel.SetTargetParam(800) ... Duel.Damage(p, d, ...)
                p_expr = a[0].replace(" ", "")
                if p_expr in ("p",) and player:
                    p_expr = player[0]
                who = "opp" if p_expr in ("1-tp", "1-p") else "own" if p_expr in ("tp",) else "both" if p_expr in ("PLAYER_ALL",) else "?"
                amount = {key: n if n is not None else "?", "to": who}
                if n is None:
                    amount.update(variable_amount(a[1], bodies))
                out.setdefault("amounts", []).append(amount)
                if n is None and "per" not in amount:
                    review.append(f"{key} amount depends on the duel: {a[1]}")
    stat = e.get("Value") if e.get("Code") in ("EFFECT_UPDATE_ATTACK", "EFFECT_UPDATE_DEFENSE") else None
    if stat is not None:
        n = re.fullmatch(r"\s*(-?\d+)\s*", stat)
        if n:
            out.setdefault("stat", {})["atk" if "ATTACK" in e.get("Code") else "def"] = int(n.group(1))
        elif out["when"] in ("equip",) or out["when"].startswith("activate"):
            # Equips and tricks are judged before they're played, so their value matters; a monster's own continuous
            # change already shows in the board's ATK and DEF.
            out["statVaries"] = stat
            review.append(f"stat change depends on the duel: {stat}")
        else:
            out["statVaries"] = stat
    # YGO-195: a Field Spell's or Continuous card's boost to monsters on the field (Harpies' Hunting Ground: Winged
    # Beasts +200, both sides): which side and which monsters, so a monster in hand is judged with the boost it would get.
    if stat is not None and "stat" in out and "EFFECT_TYPE_FIELD" in (e.get("Type") or "") and e.get("TargetRange"):
        rng = [x.strip() for x in e.get("TargetRange").split(",")]
        if len(rng) == 2 and all(x in ("0", "LOCATION_MZONE") for x in rng) and rng != ["0", "0"]:
            out["side"] = {("LOCATION_MZONE", "LOCATION_MZONE"): "both", ("LOCATION_MZONE", "0"): "own",
                           ("0", "LOCATION_MZONE"): "opp"}[tuple(rng)]
            out["zone"], out["scope"] = "monster", "all"
            target = (e.get("Target") or "").strip()
            m = re.fullmatch(r"aux\.TargetBoolFunction\(Card\.(\w+),\s*([\w|]+)\)", target) or \
                re.fullmatch(r"function\(e,\s*c\)\s*return\s+c:(\w+)\(([\w|]+)\)\s*end", target)
            if not target:
                out["filter"] = []
            elif m:
                out["filter"], known = value_filter(m.group(1), [m.group(2)])
                if not known:
                    review.append("boost target not understood: " + target)
            else:
                out["filter"], known = filter_tags(target, fns)
                if not known:
                    review.append("boost target not understood: " + target)
    for m in re.finditer(r"SetCode\((EFFECT_UPDATE_(?:ATTACK|DEFENSE))\)[\s\S]{0,200}?SetValue\(\s*(-?\d+)\s*\)", bodies):
        out.setdefault("stat", {})["atk" if "ATTACK" in m.group(1) else "def"] = int(m.group(2))
    if re.search(r"RESET_PHASE\s*\+\s*PHASE_END|RESETS_STANDARD_PHASE_END", bodies):
        out["untilEndOfTurn"] = True
    costs, ok = costs_of(e, fns)
    paid = [first_number(a[1]) for a in calls(bodies, "Duel.PayLPCost") if len(a) > 1]
    if "attack-cost" in out["actions"] or out["when"] in ("continuous", "trigger:standby") and \
            "STANDBY" in (e.get("Code") or "") and paid:
        # Dark Elf's attack cost, Messenger of Peace's upkeep: the LP are paid in the operation, not as a cost.
        if "attack-cost" not in out["actions"]:
            out["actions"].append("upkeep")
        costs, ok = ([f"lp:{paid[0]}"], True) if paid and paid[0] is not None else (["lp:?"], False)
    if costs:
        out["cost"] = costs
    if not ok:
        review.append("cost not understood: " + ",".join(costs))
    # Black Luster Soldier - Envoy, Chaos Sorcerer (YGO-122, rule 26): an effect usable only if the monster hasn't
    # attacked, which then stops it attacking this turn.
    cost_body = fns.get((e.get("Cost") or "").replace("s.", ""), "")
    if out["when"] == "ignition" and re.search(r"GetAttackAnnouncedCount\(\)\s*==\s*0", cost_body + bodies) \
            and "EFFECT_CANNOT_ATTACK" in cost_body + bodies:
        out["noAttackAfter"] = True
    if "TRIGGER_F" in (e.get("Type") or ""):
        out["forced"] = True   # a mandatory trigger: Zaborg must destroy one of its own when the opponent has none
    count_limit = e.get("CountLimit")
    if count_limit:
        out["oncePerTurn"] = True
    if e.get("Condition"):
        out["conditional"] = True
    if out["when"].startswith("?"):
        review.append("timing not understood")
    if "upkeep" in out["actions"]:
        review = [r for r in review if r != "no target or group found"]
    if review:
        out["review"] = sorted(set(review))
    return out


def card_types_answered(body):
    """Which cards' effects a protection answers, from its condition and operation: spell, trap, monster, or any."""
    out = set()
    for m in re.finditer(r"Is(Spell|Trap|SpellTrap|Monster)Effect\(\)", body):
        out |= {"spell", "trap"} if m.group(1) == "SpellTrap" else {m.group(1).lower()}
    for m in re.finditer(r"(?:Is(?:Active|Has)Type\(|GetActiveType\(\)\s*==\s*)([A-Z_|+ ]+)", body):
        for t in re.findall(r"TYPE_(SPELL|TRAP|MONSTER)", m.group(1)):
            out.add(t.lower())
    narrower = out & {"spell", "trap"}
    if "IsHasType(EFFECT_TYPE_ACTIVATE)" in body and not narrower:
        out |= {"spell", "trap"}   # a Spell or Trap Card's activation
    return sorted(out) or ["any"]


def dice_chance(body):
    """The chance a die-roll protection works (the Archfiends: Terrorking's 2 or 5), or None without a die."""
    if "TossDice" not in body:
        return None
    m = re.search(r"dc\s*~=\s*(\d)((?:\s*and\s*dc\s*~=\s*\d)*)\s*then\s*return", body)
    if m:
        faces = {m.group(1)} | set(re.findall(r"\d", m.group(2)))
        return round(len(faces) / 6, 3)
    faces = set(re.findall(r"dc\s*==\s*(\d)", body))
    return round(len(faces) / 6, 3) if faces else None


def protection(src, fns, kind, e_costs):
    """
    How a monster answers being targeted (YGO-232, board: target-protection): it can't be targeted (untargetable), it
    negates what targets it (Superancient Deepsea King Coelacanth, the Archfiends' die rolls), it's destroyed when targeted
    (Spirit Reaper), or it makes other monsters untargetable (Lord of D.). Each with the cards it answers (spell, trap,
    monster, any), a die's chance and a cost when it has them.
    """
    if kind in ("spell", "trap"):
        return []
    out = []
    for e in effect_blocks(src):
        typ, code = e.get("Type") or "", e.get("Code") or ""
        cond = fns.get((e.get("Condition") or "").replace("s.", ""), "")
        op = fns.get((e.get("Operation") or "").replace("s.", ""), "")
        if code == "EFFECT_CANNOT_BE_EFFECT_TARGET":
            value = e.get("Value") or ""
            p = {"kind": "untargetable" if "SINGLE" in typ else "grants-untargetable",
                 "by": "opp" if "tgoval" in value or "1-" in value or "rp==1-" in value.replace(" ", "") else "any"}
            vfn = fns.get(value.replace("s.", ""), value)
            types = card_types_answered(vfn)
            if types != ["any"]:
                p["types"] = types
            out.append(p)
            continue
        body = cond + op
        if not (re.search(r"GetChainInfo\(ev,\s*CHAININFO_TARGET_CARDS", body)
                and re.search(r"IsContains\((c|e:GetHandler\(\))\)", body)):
            continue
        negates = re.search(r"Negate(Effect|Activation)", op) is not None
        p = {"kind": "negates-targeting" if negates else "destroyed-when-targeted"}
        types = card_types_answered(body)
        if types != ["any"]:
            p["types"] = types
        chance = dice_chance(op)
        if chance is not None:
            p["chance"] = chance
        costs, _ = e_costs(e, fns)
        if costs:
            p["cost"] = costs
        out.append(p)
    return out


def read_card(code, name, kind):
    path = next(iter(sorted(SCRIPTS.glob(f"*/c{code}.lua"))), None)
    if path is None:
        if kind == "normal":
            return {"code": code, "name": name, "kind": kind, "effects": []}   # vanilla: nothing to read
        return {"code": code, "name": name, "kind": kind, "effects": [], "review": ["no script"]}
    src = strip_comments(path.read_text(errors="ignore"))
    fns = functions(src)
    card = {"code": code, "name": name, "kind": kind, "effects": []}
    blocks = effect_blocks(src)
    for i, e in enumerate(blocks):
        # YGO-221: a function written in place (Utopia's SetOperation(function() Duel.NegateAttack() end)) is read like a
        # named one. YGO-276: for every card, and over several lines (the 2008 cards it changes are checked by hand in
        # docs/bot-card-rules.md, "Tag reader for 2017 scripts").
        for key in ("Target", "Operation", "Cost", "Condition"):
            v = e.get(key) or ""
            m = re.match(r"function\s*\([^)]*\)(.*)\bend\s*$", v, re.S)
            if m:
                fns[f"inline{i}{key}"] = m.group(1)
                e.props[key] = f"s.inline{i}{key}"
    # YGO-221: an Xyz that loses something with no material left (Utopia destroyed when attacked, Tiras's protection):
    # its last material is worth more than the others.
    if kind.startswith("xyz") and any(re.search(r"GetOverlayCount\(\)\s*(?:==\s*0|>\s*0|~=\s*0)",
            fns.get((e.get(k) or "").replace("s.", ""), "")) for e in blocks for k in ("Condition", "Value")):
        card["needsMaterial"] = True
    if "aux.AddEquipProcedure" in src:
        card["equip"] = equip_target(src)
        fit = equip_filter(src, fns)
        if fit:
            card["equipFilter"] = fit
        elif fit is None:
            card.setdefault("review", []).append("equip filter not understood")
    summons = tribute_summons(src) if kind not in ("spell", "trap") else []
    if summons:
        card["tributeSummons"] = summons
    for e in blocks:
        eff = read_effect(e, fns, kind)
        if eff:
            # YGO-221: which of the card's texts the effect shows (aux.Stringid(id,N)), so the bot tells Castel's two
            # Ignition Effects apart: the engine's activation names it.
            d = re.match(r"aux\.Stringid\(id,\s*(\d+)\)$", (e.get("Description") or "").strip())
            if d:
                eff["desc"] = int(d.group(1))
            # YGO-200: `id` is the card's own code (local s,id=GetID()): "a copy of this card"
            for holder in [eff] + eff.get("also", []):
                if "filter" in holder:
                    holder["filter"] = [f"code:{code}" if f == "code:id" else f for f in holder["filter"]]
            card["effects"].append(eff)
    protect = protection(src, fns, kind, costs_of)
    if protect:
        card["protect"] = protect
    if len(card["effects"]) < 2:   # only a card with more than one effect needs its texts to tell them apart
        for eff in card["effects"]:
            eff.pop("desc", None)
    return card


def tribute_summons(src):
    """Tribute Summons other than the Level's (YGO-122, rule 23): Gilford the Lightning's 3 Tributes (its summon effect
    only then: a summon type of SUMMON_TYPE_TRIBUTE+1), the Wicked Gods' 3 instead of 2 ("only": the Level's way is
    replaced), Darklord Zerato's 1."""
    out = []
    for m in re.finditer(r"aux\.AddNormalSummonProcedure\(c,\s*(true|false),\s*(true|false),\s*(\d+),\s*(\d+)(?:,\s*([^,)]+))?", src):
        s = {"tributes": int(m.group(3)), "max": int(m.group(4))}
        if re.search(r"SUMMON_TYPE_TRIBUTE\s*\+\s*\d", m.group(5) or ""):
            s["effect"] = True
        if m.group(2) == "false":
            s["only"] = True
        out.append(s)
    out.extend(no_tribute_summons(src))
    return out


def no_tribute_summons(src):
    """A Level 5+ monster's own way to Normal Summon it without a Tribute (YGO-178): an EFFECT_SUMMON_PROC on itself
    whose condition asks for no Tributes (`minc==0`). What the way costs, from its operation: `leaves` when it's sent
    away at the End Phase (Majestic Mech - Ohka, Mist Archfiend), `selfDamage` the damage that then deals its owner
    (Mist Archfiend's 1000), `atk` the ATK it's set to (Fusilier Dragon's 1400); `alone` when it must be the only card
    in the hand (Swift Gaia)."""
    fns = functions(src)
    out = []
    for e in effect_blocks(src):
        if e.props.get("Code") != "EFFECT_SUMMON_PROC" or "EFFECT_TYPE_SINGLE" not in (e.props.get("Type") or ""):
            continue
        cond = fns.get((e.props.get("Condition") or "").replace("s.", ""), "")
        if not re.search(r"minc\s*==\s*0", cond):
            continue
        op = fns.get((e.props.get("Operation") or "").replace("s.", ""), "")
        s = {"tributes": 0, "max": 0}
        if re.search(r"EVENT_PHASE\s*\+\s*PHASE_END", op):
            s["leaves"] = True
            ops = "".join(fns.get(n.replace("s.", ""), "") for n in re.findall(r"SetOperation\(([\w.]+)\)", op))
            dmg = re.search(r"Duel\.Damage\(\s*tp\s*,\s*(\d+)", ops)
            if dmg:
                s["selfDamage"] = int(dmg.group(1))
        atk = re.search(r"SetCode\(EFFECT_SET_BASE_ATTACK\)[\s\S]{0,80}?SetValue\(\s*(\d+)\s*\)", op)
        if atk:
            s["atk"] = int(atk.group(1))
        if re.search(r"LOCATION_HAND\s*,\s*0\s*\)\s*==\s*1", cond):
            s["alone"] = True
        out.append(s)
    return out


def equip_target(src):
    m = re.search(r"aux\.AddEquipProcedure\(c(?:,([^,)]*))?(?:,([^,)]*))?", src)
    who = (m.group(1) or "").strip() if m else ""
    return {"0": "own", "1": "opp", "nil": "any", "": "any"}.get(who, "any")


def equip_filter(src, fns):
    """YGO-200: what a monster must be to take the equip (Wattcube: a Thunder monster), from AddEquipProcedure's
    filter: [] for any, None when the reader can't follow it."""
    calls_ = calls(src, "aux.AddEquipProcedure")
    if not calls_ or len(calls_[0]) < 3 or calls_[0][2].strip() in ("nil", ""):
        return []
    f = calls_[0][2].strip()
    m = re.fullmatch(r"aux\.FilterBoolFunction\((Card\.\w+)\s*(?:,\s*(.*))?\)", f, re.S)
    if m:
        f = m.group(1) + ("(" + m.group(2).strip() + ")" if m.group(2) else "")
    tags, known = filter_tags(f, fns)
    return tags if known else None

# ---- the pools, the output and the review list

def pool_cards():
    cards = {}
    for f in sorted(POOLS.glob("*.tsv")):
        for line in f.read_text().splitlines():
            parts = line.split("\t")
            if len(parts) >= 3 and parts[0].isdigit():
                cards[int(parts[0])] = (parts[2], parts[1])
    return cards


def next_turn_baseline(pool):
    """The ATK that beats 95% of the pool's Level 1-4 main-deck monsters (docs/bot-card-rules.md, rule 5): what the
    opponent can likely summon next turn without a Tribute. Rounded up to the next 100."""
    atks = []
    wanted = set(pool)
    for db in sorted((ROOT / "vendor" / "BabelCDB").glob("*.cdb")):
        con = sqlite3.connect(db)
        for code, atk, level, typ in con.execute("select id, atk, level, type from datas"):
            extra = typ & (0x40 | 0x2000 | 0x800000 | 0x4000000)    # Fusion, Synchro, Xyz, Link
            if code in wanted and typ & 0x1 and not extra and not typ & 0x4000 and 1 <= (level & 0xFF) <= 4 and atk >= 0:
                atks.append(atk)
                wanted.discard(code)
        con.close()
    if not atks:
        return 1900
    atks.sort()
    p95 = atks[min(len(atks) - 1, math.ceil(0.95 * len(atks)) - 1)]
    return (p95 // 100 + 1) * 100


def overrides():
    out = {}
    if OVERRIDES.exists():
        for line in OVERRIDES.read_text().splitlines():
            line = line.strip()
            if line and not line.startswith("#"):
                o = json.loads(line)
                out[int(o["code"])] = o
    return out


# ---- pass 3 of the tag audit (YGO-199): the tags against the card's own text

TEXT_WORDS = {"faceup": "face-up", "facedown": "face-down", "attack": "Attack Position", "defense": "Defense Position",
              "facedown-defense": "face-down Defense Position", "normal": "Normal Monster", "continuous": "Continuous"}
RACE_WORDS = {"WINGEDBEAST": "Winged Beast", "SEASERPENT": "Sea Serpent", "BEASTWARRIOR": "Beast-Warrior",
              "WINDBEAST": "Winged Beast", "DIVINE": "Divine-Beast"}


def card_texts(codes):
    out = {}
    for db in sorted((ROOT / "vendor" / "BabelCDB").glob("*.cdb")):
        con = sqlite3.connect(db)
        for code, desc in con.execute("select id, desc from texts"):
            if code in codes and code not in out:
                out[code] = desc
        con.close()
    return out


def filter_words(f):
    """The words, any of which in the card text backs filter f; None when the text needn't say it (face-up is implied
    wherever a monster's ATK matters, so it's checked the other way round, from the target clause)."""
    if f == "facedown":
        return ["face-down", "Set "]
    if f in ("attack", "defense"):
        return ["Attack Position", "Defense Position"]
    if f in ("facedown-defense", "normal", "continuous"):
        return [TEXT_WORDS[f]]
    if f.startswith("race:"):
        return [RACE_WORDS.get(r, r.capitalize()) for r in f[5:].split("|")]
    if f.startswith("attribute:"):
        return f[10:].split("|")
    return None


def text_reasons(card, desc):
    """Where a target tag and the card's text disagree: a filter the text never mentions, or a word in the text's
    "target N ..." clause that no target tag has."""
    targets = [e for e in card.get("effects", []) if e.get("scope") == "target"]
    if not targets or not desc:
        return []
    out = []
    flat = re.sub(r"\s+", " ", desc)
    for f in sorted({f for e in targets for f in e.get("filter", [])}):
        words = filter_words(f)
        if words and not any(w.lower() in flat.lower() for w in words):
            out.append(f"text: the tag's {f} isn't in the card text")
    have = {f for e in targets for f in e.get("filter", [])} | {f for e in targets for t in e.get("also", [])
                                                                  for f in t.get("filter", [])}
    clauses = " ".join(m.group(0) for m in re.finditer(r"\b[Tt]arget (?:\d+|up to \d+|one|any number of)[^;:.]*", flat))
    for f, word in (("faceup", "face-up"), ("facedown", "face-down"), ("attack", "Attack Position"),
                    ("defense", "Defense Position")):
        if word in clauses and f not in have and not (f in ("facedown", "defense") and "facedown-defense" in have):
            out.append(f"text: \"{word}\" is in the target clause, the tag has no {f}")
    return out


# ---- pass 2 of the tag audit (YGO-199): what the reader skips in the target filters

GAPS = POOLS / "tag-reader-gaps.md"
CONSTRUCTS = [(r"~=", "`~=` (not equal)"), (r"\bnot\b", "`not`"), (r"then\s+return\b", "guard clause"),
              (r"\bfor\b|\bwhile\b", "loop")]


def covered(call):
    """Whether the reader reads `call` (a method with its arguments, `IsType(TYPE_NORMAL)`) into a tag or as neutral."""
    method = call.split("(")[0]
    return (any(re.search(p, call) for p, _ in FILTERS)
            or any(method == m for m, _ in VALUE_FILTERS) or NEUTRAL.search(call) is not None)


def filter_gaps(cards):
    """For the cards with a target tag: every Card method and construct in their filter functions that the reader
    neither turns into a tag nor knows to restrict nothing, with the cards that use it."""
    seen = {}
    for code, name in cards:
        path = next(iter(sorted(SCRIPTS.glob(f"*/c{code}.lua"))), None)
        if path is None:
            continue
        fns = functions(strip_comments(path.read_text(errors="ignore")))
        for fname, body in fns.items():
            if "filter" not in fname.lower():
                continue
            found = {m.group(1) + ("(" + m.group(2) + ")" if m.group(1) in ("IsType", "IsPosition", "IsOriginalType") else "")
                     for m in re.finditer(r"[:.]((?:Is|Get|Has|Can)\w+)\(([^()]*)\)?", body)
                     if not covered(m.group(1) + "(" + m.group(2) + ")")}
            found |= {label for pat, label in CONSTRUCTS if re.search(pat, body)}
            for f in found:
                seen.setdefault(f, set()).add(name)
    return sorted(seen.items(), key=lambda kv: (-len(kv[1]), kv[0]))


def write_gaps(rows):
    targeting = [(r["code"], r["name"]) for r in rows if any(e.get("scope") == "target" for e in r.get("effects", []))]
    gaps = filter_gaps(targeting)
    lines = ["# What the tag reader skips in target filters", "",
             f"Generated by `tools/card_tags.py` (YGO-199, pass 2 of the tag audit) over the {len(targeting)} pool cards",
             "with a target tag: every check in their filter functions the reader neither turns into a tag nor knows to",
             "restrict nothing, and the constructs it reads only partly (`not`, `~=`, guard clauses). Mostly checks on",
             "numbers from the duel, which a tag can't hold; anything that names a position, a kind or a side is a",
             "reader gap worth a rule. The engine side of the audit: `./gradlew :duel-service:tagAudit`.", "",
             "| Check | Cards | Some of them |", "|---|---|---|"]
    lines += [f"| {k} | {len(v)} | {', '.join(sorted(v)[:6])}{' …' if len(v) > 6 else ''} |" for k, v in gaps]
    GAPS.write_text("\n".join(lines) + "\n")


def main():
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("--card", help="print one card's tags (a passcode or a name) and exit")
    a = ap.parse_args()
    pool = pool_cards()
    if a.card:
        for code, (name, kind) in pool.items():
            if a.card in (str(code), name):
                print(json.dumps(read_card(code, name, kind), indent=1))
                return
        sys.exit(f"no pool card {a.card}")
    fixed = overrides()
    texts = card_texts(set(pool))
    archetypes = card_sets(set(pool))
    rows, review = [], []
    for code, (name, kind) in sorted(pool.items(), key=lambda x: x[1][0]):
        card = fixed.get(code) or read_card(code, name, kind)
        card.setdefault("name", name)
        if archetypes.get(code):
            card["sets"] = archetypes[code]
        if code in fixed:
            card["reviewed"] = True
        rows.append(card)
        reasons = sorted({r for e in card.get("effects", []) for r in e.get("review", [])} | set(card.get("review", []))
                         | set(text_reasons(card, texts.get(code))))
        if reasons and code not in fixed:
            review.append((name, code, kind, reasons))
    OUT.parent.mkdir(parents=True, exist_ok=True)
    meta = {"meta": {"nextTurnBaseline": next_turn_baseline(pool), "pools": sorted(f.stem for f in POOLS.glob("*.tsv"))}}
    OUT.write_text("".join(json.dumps(r, separators=(",", ":")) + "\n" for r in [meta] + rows))
    lines = ["# Card tags to review", "",
             f"Generated by `tools/card_tags.py` (YGO-119, YGO-120) from the card scripts. {len(review)} of {len(rows)} pool",
             "cards have an effect the script reader couldn't fully follow. Correct one by adding its tags to",
             "`pools/tag-overrides.jsonl` (they replace the generated ones and survive regeneration).", "",
             "| Card | Code | Kind | Why |", "|---|---|---|---|"]
    lines += [f"| {n} | {c} | {k} | {'; '.join(r)} |" for n, c, k, r in review]
    REVIEW.write_text("\n".join(lines) + "\n")
    write_gaps(rows)
    print(f"{len(rows)} cards, {sum(len(r.get('effects', [])) for r in rows)} effects; {len(review)} to review "
          f"-> {OUT.relative_to(ROOT)}, {REVIEW.relative_to(ROOT)}")


if __name__ == "__main__":
    main()

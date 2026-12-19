#!/usr/bin/env python3
"""Check paired-branch data (YGO-234, `learnBranches`): is there a signal, and how well does a judge read it?

Every decision's candidates were each played out several times from the same position (playout r shares its cards to
come across the candidates). The script asks:

  1. Signal: split each candidate's playouts into two halves. If one half's ranking of the candidates predicts the
     other's, the playouts measure something real about the choices, not only the luck of the draw.
  2. Judges: today's model (`model` column) and Values' score. Over pairs of candidates whose playouts differ, how
     often does each judge order them the same way?
  3. The search's own call: where today's model would override the rules' pick (the best candidate beats the rules'
     by the margin), did that candidate's playouts do better than the rules' pick's?

  python3 tools/learned_bot/branch_check.py <data> [--margin 0.03] [--model-col model]

<data> is a path without extension. Values' "override" uses a margin of 300 points (illustrative only).
"""
import argparse
import json
import sys

import numpy as np


def load(path):
    header = json.load(open(path + ".json"))
    cols = header["columns"]
    x = np.memmap(path + ".f32", "<f4", mode="r").reshape(-1, header["width"])
    k = cols.index("model") + 1   # the leading columns are all this script reads
    return header, cols[:k], np.array(x[:, :k])


def by_position(x, cols):
    """{position: {candidate: [row indices]}}"""
    pos = x[:, cols.index("position")].astype(np.int64)
    cand = x[:, cols.index("candidate")].astype(np.int64)
    out = {}
    for i, (p, c) in enumerate(zip(pos, cand)):
        out.setdefault(int(p), {}).setdefault(int(c), []).append(i)
    return out


def pct(a, b):
    return f"{100.0 * a / b:.1f}%" if b else "n/a"


def check(x, cols, judge, name, margin, groups=None):
    label = x[:, cols.index("label")]
    roll = x[:, cols.index("rollout")].astype(np.int64)
    positions = by_position(x, cols)
    if groups is not None:
        group = x[:, cols.index("group")].astype(np.int64)
    half_agree = half_pairs = 0
    agree = pairs = 0
    overrides = better = worse = 0
    gain = []
    decisive_positions = 0
    for p, cands in positions.items():
        if groups is not None and group[next(iter(cands.values()))[0]] not in groups:
            continue
        if len(cands) < 2 or 0 not in cands:
            continue
        mean = {c: float(np.mean(label[r])) for c, r in cands.items()}
        score = {c: float(np.mean(judge[r])) for c, r in cands.items()}
        if len(set(mean.values())) > 1:
            decisive_positions += 1
        # 1. halves: even playouts against odd ones
        ev = {c: [i for i in r if roll[i] % 2 == 0] for c, r in cands.items()}
        od = {c: [i for i in r if roll[i] % 2 == 1] for c, r in cands.items()}
        cs = [c for c in cands if ev[c] and od[c]]
        for i in range(len(cs)):
            for j in range(i + 1, len(cs)):
                a, b = cs[i], cs[j]
                de = np.mean(label[ev[a]]) - np.mean(label[ev[b]])
                do = np.mean(label[od[a]]) - np.mean(label[od[b]])
                if de != 0 and do != 0:
                    half_pairs += 1
                    half_agree += (de > 0) == (do > 0)
        # 2. pairs
        cl = list(cands)
        for i in range(len(cl)):
            for j in range(i + 1, len(cl)):
                a, b = cl[i], cl[j]
                if mean[a] == mean[b] or score[a] == score[b]:
                    continue
                pairs += 1
                agree += (mean[a] > mean[b]) == (score[a] > score[b])
        # 3. the search's override
        best = max((c for c in cands if c != 0), key=lambda c: score[c])
        if score[best] - score[0] > margin:
            overrides += 1
            d = mean[best] - mean[0]
            gain.append(d)
            better += d > 0
            worse += d < 0
    print(f"### {name}{'' if groups is None else ' (groups ' + str(groups) + ')'}")
    print(f"- Positions where the candidates' playouts differ: {decisive_positions}")
    if half_pairs:
        print(f"- Halves agree on which of two candidates did better: {pct(half_agree, half_pairs)} of {half_pairs} pairs (50% is noise)")
    print(f"- Judge orders two candidates as their playouts did: {pct(agree, pairs)} of {pairs} pairs")
    print(f"- Would override the rules: {overrides}; the override did better {better}, worse {worse}, "
          f"right {pct(better, better + worse)} of decisive; mean change in win rate {100 * np.mean(gain) if gain else 0:+.1f} points")
    print()


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("data")
    ap.add_argument("--margin", type=float, default=0.03)
    args = ap.parse_args()
    header, cols, x = load(args.data)
    print(f"{len(x)} rows, {len(by_position(x, cols))} positions, {header.get('rollouts')} playouts a candidate")
    print(f"Mean label {x[:, cols.index('label')].mean():.3f}; rules' pick {x[x[:, cols.index('rules')] == 1, cols.index('label')].mean():.3f}\n")
    groups = header["groups"]
    model = x[:, cols.index("model")]
    values = x[:, cols.index("values-score")]
    for judge, name, m in [(model, "Today's model", args.margin), (values, "Values' score", 300)]:
        check(x, cols, judge, name, m)
        for g in ("random-pool", "gauntlet", "bot-deck"):
            check(x, cols, judge, name, m, groups=[groups.index(g)])


if __name__ == "__main__":
    sys.exit(main())

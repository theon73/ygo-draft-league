#!/usr/bin/env python3
"""Retrain the learned bot's board judge on paired-branch data (YGO-234, after Phase 3's gates failed).

Starts from a model (train.py's JSON) and trains it further on two losses at once:

  - the paired loss, on `learnBranches` data: within one decision and one playout (the same cards to come), a
    candidate that won should score above one that lost. This is what teaches "this choice, here" rather than "boards
    like this tend to win";
  - the log loss on rows with their duel's result (generation 0's positions and the branch rows themselves), so the
    chances stay honest.

Whole duels are held out (10% test, 10% validation), as in train.py. The report compares the starting model with the
retrained one on the held-out decisions: how often each orders two candidates as their playouts did, and where each
would override the rules' pick (by the search's margin), how often that pick did better in its playouts.

  python3 tools/learned_bot/finetune.py --model <in.json> --branches <data> [<data> ...] [--gen0 <data>]
      [--people <data>] --out <model.json> --report <report.md>
"""
import argparse
import base64
import json
import math
import sys
import time

import numpy as np

from train import LEADING, Net, brier, load, log_loss, sigmoid, split, values_input

EXTRA = ["position", "candidate", "rules", "rollout", "model"]


def load_mapped(path):
    """Like train.load, but memory-mapped: rows are read from disk when used."""
    header = json.load(open(path + ".json"))
    cols = header["columns"]
    x = np.memmap(path + ".f32", "<f4", mode="r").reshape(-1, header["width"])
    return header, cols, x


def b64(arr):
    return base64.b64encode(np.ascontiguousarray(arr, "<f4").tobytes()).decode()


def unb64(s):
    return np.frombuffer(base64.b64decode(s), "<f4").copy()


def read_model(path):
    m = json.load(open(path))
    net = Net.__new__(Net)
    net.w, net.b = [], []
    for layer in m["layers"]:
        net.w.append(unb64(layer["weights"]).reshape(layer["in"], layer["out"]))
        net.b.append(unb64(layer["bias"]))
    return m, net, unb64(m["mean"]), unb64(m["std"])


def logits(net, x, batch=65536):
    out = np.empty(len(x), np.float64)
    for i in range(0, len(x), batch):
        out[i:i + batch] = net.forward(x[i:i + batch])[-1][:, 0]
    return out


def backward(net, acts, dz, l2):
    """Gradients of the weights for dLoss/dlogit = dz (one per row of the batch)."""
    delta = dz.astype(np.float32)[:, None]
    gw, gb = [None] * len(net.w), [None] * len(net.w)
    for layer in range(len(net.w) - 1, -1, -1):
        gw[layer] = acts[layer].T @ delta + l2 * net.w[layer]
        gb[layer] = delta.sum(axis=0)
        if layer > 0:
            delta = (delta @ net.w[layer].T) * (acts[layer] > 0)
    return gw + gb


def pairs_of(x, cols, rows):
    """(winner row, loser row) for every two candidates of one decision and one playout whose results differ."""
    pos = x[:, cols.index("position")].astype(np.int64)
    roll = x[:, cols.index("rollout")].astype(np.int64)
    label = x[:, cols.index("label")]
    groups = {}
    for i in rows:
        groups.setdefault((pos[i], roll[i]), []).append(i)
    win, lose = [], []
    for members in groups.values():
        for a in members:
            for b in members:
                if label[a] > label[b]:
                    win.append(a)
                    lose.append(b)
    return np.array(win, np.int64), np.array(lose, np.int64)


def decisions(x, cols, rows, score, margin):
    """
    Over the held-out decisions: how often the judge orders two candidates as their playouts' mean did, and where it
    would override the rules' pick, how often that pick's playouts did better.
    """
    pos = x[:, cols.index("position")].astype(np.int64)
    cand = x[:, cols.index("candidate")].astype(np.int64)
    label = x[:, cols.index("label")]
    by = {}
    for i in rows:
        by.setdefault(pos[i], {}).setdefault(cand[i], []).append(i)
    agree = pairs = overrides = better = worse = 0
    gains = []
    for cands in by.values():
        if 0 not in cands or len(cands) < 2:
            continue
        mean = {c: float(label[r].mean()) for c, r in cands.items()}
        s = {c: float(score[r].mean()) for c, r in cands.items()}
        cl = list(cands)
        for i in range(len(cl)):
            for j in range(i + 1, len(cl)):
                a, b = cl[i], cl[j]
                if mean[a] != mean[b] and s[a] != s[b]:
                    pairs += 1
                    agree += (mean[a] > mean[b]) == (s[a] > s[b])
        best = max((c for c in cands if c != 0), key=lambda c: s[c])
        if s[best] - s[0] > margin:
            overrides += 1
            d = mean[best] - mean[0]
            gains.append(d)
            better += d > 0
            worse += d < 0
    return dict(pairs=pairs, agree=agree, overrides=overrides, better=better, worse=worse,
                gain=float(np.mean(gains)) if gains else 0.0, decisions=len(by))


def main():
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("--model", required=True)
    ap.add_argument("--branches", nargs="+", required=True)
    ap.add_argument("--gen0", help="positions with their duel's result (learnData), to keep the chances honest")
    ap.add_argument("--gen0-rows", type=int, default=400_000)
    ap.add_argument("--people", nargs="*", default=[], help="positions from people's duels (humanDuels positions=): a check")
    ap.add_argument("--out", required=True)
    ap.add_argument("--report")
    ap.add_argument("--pair-weight", type=float, default=1.0)
    ap.add_argument("--epochs", type=int, default=20)
    ap.add_argument("--lr", type=float, default=3e-4)
    ap.add_argument("--margin", type=float, default=0.03)
    ap.add_argument("--seed", type=int, default=1)
    ap.add_argument("--values-input", action="store_true",
                    help="give the network Values' score as one more input (its weights start at 0)")
    ap.add_argument("--blend", action="store_true",
                    help="also judge by the model's logit plus a weight times Values' score, the weight fitted on validation")
    a = ap.parse_args()
    rng = np.random.default_rng(a.seed)
    lines = []

    def log(s=""):
        print(s, flush=True)
        lines.append(s)

    model, net, mean, std = read_model(a.model)
    start_net = read_model(a.model)[1]
    names = model["inputs"]
    lead = LEADING + EXTRA

    # The branch rows, one table; each duel keyed by (file, duel) for the split.
    # Read from disk (memory-mapped): the leading columns kept in memory, the descriptions standardized in chunks.
    parts, keys, maps, cols = [], [], [], lead
    for fi, p in enumerate(a.branches):
        h, c, x = load_mapped(p)
        if c[:len(lead)] != lead or c[len(lead):] != names:
            sys.exit(f"{p}: its columns differ from the model's inputs")
        x_lead = np.array(x[:, :len(lead)], np.float64)   # float64: the position offset below must stay exact
        x_lead[:, lead.index("position")] += fi * 100_000_000   # positions unique across files
        parts.append(x_lead)
        maps.append(x)
        keys.append(fi * 10_000_000 + x_lead[:, lead.index("duel")].astype(np.int64))
    bx, bkeys = np.concatenate(parts), np.concatenate(keys)   # bx: the leading columns only
    vin_b = values_input(bx[:, cols.index("values-score")].astype(np.float64))
    vmean, vstd = float(vin_b.mean()), float(vin_b.std() or 1.0)
    n_base = len(names)

    def featurize(x, xcols, first, chunk=100_000):
        """The model's inputs, standardized, as float32; with --values-input, Values' score last. Reads in chunks."""
        out = np.empty((len(x), n_base + (1 if a.values_input else 0)), np.float32)
        for i in range(0, len(x), chunk):
            part = np.asarray(x[i:i + chunk])
            out[i:i + len(part), :n_base] = (part[:, first:first + n_base] - mean) / std
            if a.values_input:
                v = values_input(part[:, xcols.index("values-score")].astype(np.float64))
                out[i:i + len(part), n_base] = (v - vmean) / vstd
        return out

    if a.values_input:
        net.w[0] = np.vstack([net.w[0], np.zeros((1, net.w[0].shape[1]), np.float32)])
    bf = np.concatenate([featurize(x, load_mapped(p)[1], len(lead)) for x, p in zip(maps, a.branches)])
    by = bx[:, cols.index("label")].astype(np.float64)
    tr, va, te = split(bkeys, a.seed)
    w_tr, l_tr = pairs_of(bx, cols, np.flatnonzero(tr))
    w_va, l_va = pairs_of(bx, cols, np.flatnonzero(va))
    log(f"Branch rows: {len(bx)} from {len(np.unique(bkeys))} duels; train {tr.sum()}, validation {va.sum()}, test {te.sum()} "
        f"(by duel); {len(w_tr)} training pairs, {len(w_va)} validation pairs")

    # Rows with their duel's result: generation 0 (a fixed sample) and the branch rows.
    if a.gen0:
        gh, gc, gx = load_mapped(a.gen0)
        if gc[len(LEADING):] != names:
            sys.exit(f"{a.gen0}: its description differs from the model's inputs")
        gtr, gva, gte = split(gx[:, gc.index("duel")].astype(np.int64), a.seed)
        pick = np.flatnonzero(gtr)
        if len(pick) > a.gen0_rows:
            pick = np.sort(rng.choice(pick, a.gen0_rows, replace=False))
        gtest = np.flatnonzero(gte)[:100_000]
        gf_tr = featurize(gx[pick], gc, len(LEADING))
        gy_tr = gx[pick, gc.index("label")].astype(np.float64)
        gf_te = featurize(gx[gtest], gc, len(LEADING))
        gy_te = gx[gtest, gc.index("label")].astype(np.float64)
        del gx
    else:
        gf_tr, gy_tr = np.zeros((0, bf.shape[1]), np.float32), np.zeros(0)
        gf_te = gy_te = None
    af = np.concatenate([gf_tr, bf[tr].astype(np.float32)])
    ay = np.concatenate([gy_tr, by[tr]])
    log(f"Rows for the log loss: {len(af)} ({len(gf_tr)} from generation 0)")

    def val_score():
        z = logits(net, bf)
        d = z[w_va] - z[l_va]
        pair_loss = float(np.mean(np.logaddexp(0, -d))) if len(d) else 0.0
        ll = log_loss(sigmoid(z[va]), by[va])
        return pair_loss, ll, float(np.mean(d > 0)) if len(d) else 0.0

    p0, ll0, acc0 = val_score()
    log(f"Start: validation pair loss {p0:.4f} (pairs ordered right {acc0:.1%}), log loss {ll0:.4f}")
    params = net.params()
    m = [np.zeros_like(p) for p in params]
    v = [np.zeros_like(p) for p in params]
    t = 0
    best, best_params, since = p0 + ll0, [p.copy() for p in params], 0
    lr = a.lr
    batch_pairs, batch_rows = 512, 1024
    steps = max(1, len(w_tr) // batch_pairs)
    for epoch in range(a.epochs):
        start = time.time()
        order = rng.permutation(len(w_tr))
        for s in range(steps):
            idx = order[s * batch_pairs:(s + 1) * batch_pairs]
            wi, li = w_tr[idx], l_tr[idx]
            ri = rng.integers(0, len(af), batch_rows)
            xb = np.concatenate([bf[wi], bf[li], af[ri]]).astype(np.float32)
            acts = net.forward(xb)
            z = acts[-1][:, 0].astype(np.float64)
            n = len(idx)
            d = z[:n] - z[n:2 * n]
            g_pair = -sigmoid(-d) * a.pair_weight / max(1, n)   # d/dd of log(1 + e^-d)
            dz = np.zeros(len(xb))
            dz[:n] += g_pair
            dz[n:2 * n] -= g_pair
            dz[2 * n:] = (sigmoid(z[2 * n:]) - ay[ri]) / batch_rows
            grads = backward(net, acts, dz, 1e-5)
            t += 1
            for j, (pj, g) in enumerate(zip(params, grads)):
                m[j] = 0.9 * m[j] + 0.1 * g
                v[j] = 0.999 * v[j] + 0.001 * g * g
                pj -= (lr * (m[j] / (1 - 0.9 ** t)) / (np.sqrt(v[j] / (1 - 0.999 ** t)) + 1e-8)).astype(np.float32)
        pl, ll, acc = val_score()
        log(f"  epoch {epoch + 1}: validation pair loss {pl:.4f} (ordered right {acc:.1%}), log loss {ll:.4f} ({time.time() - start:.0f} s)")
        if pl + ll < best - 1e-4:
            best, best_params, since = pl + ll, [p.copy() for p in params], 0
        else:
            since += 1
            if since >= 3:
                break
        lr *= 0.85
    for p, b in zip(params, best_params):
        p[...] = b

    # The report: held-out decisions
    old, new = sigmoid(logits(start_net, bf[:, :n_base])), sigmoid(logits(net, bf))
    group = bx[:, cols.index("group")].astype(int)
    gnames = load_mapped(a.branches[0])[0].get("groups", [])
    log("")
    log("## Held-out decisions")
    log("")
    log(f"Override: the best other candidate beats the rules' pick by {a.margin:.0%} or more. Right: its playouts did better.")
    log("")
    log("| Set | Decisions | Model | Pairs ordered right | Overrides | Right of decisive | Mean change |")
    log("|---|---|---|---|---|---|---|")
    sets = [("all", te)] + [(g, te & (group == gnames.index(g))) for g in ("random-pool", "gauntlet", "bot-deck") if g in gnames]
    for sname, mask in sets:
        rows = np.flatnonzero(mask)
        for mname, score in (("today's", old), ("retrained", new)):
            r = decisions(bx, cols, rows, score, a.margin)
            dec = r["better"] + r["worse"]
            log(f"| {sname} | {r['decisions']} | {mname} | {r['agree'] / max(1, r['pairs']):.1%} of {r['pairs']} | {r['overrides']} | "
                f"{(r['better'] / dec if dec else float('nan')):.1%} ({r['better']}-{r['worse']}) | {100 * r['gain']:+.1f} points |")
    log("")
    log("## Chances (log loss, Brier; lower is better)")
    log("")
    log("| Set | Rows | Today's | Retrained |")
    log("|---|---|---|---|")
    log(f"| branch rows, held out | {int(te.sum())} | {log_loss(old[te], by[te]):.4f} ({brier(old[te], by[te]):.4f}) | "
        f"{log_loss(new[te], by[te]):.4f} ({brier(new[te], by[te]):.4f}) |")
    if gf_te is not None:
        go, gn = start_net.predict(gf_te[:, :n_base]), net.predict(gf_te)
        log(f"| generation 0, held out | {len(gy_te)} | {log_loss(go, gy_te):.4f} ({brier(go, gy_te):.4f}) | "
            f"{log_loss(gn, gy_te):.4f} ({brier(gn, gy_te):.4f}) |")
    for p in a.people:
        _, pc, px = load(p)
        if pc[len(LEADING):] != names:
            sys.exit(f"{p}: its description differs from the model's inputs")
        pf = featurize(px, pc, len(LEADING))
        py = px[:, pc.index("label")].astype(np.float64)
        po, pn = start_net.predict(pf[:, :n_base]), net.predict(pf)
        log(f"| people: {p.rsplit('/', 1)[-1]} | {len(py)} | {log_loss(po, py):.4f} ({brier(po, py):.4f}) | "
            f"{log_loss(pn, py):.4f} ({brier(pn, py):.4f}) |")

    if a.blend:
        vb = vin_b   # Values' score in cards
        log("")
        log("## Judged by the model and Values together")
        log("")
        log("The score is sigmoid(model's logit + w * Values' score in cards); w minimizes the validation pair loss.")
        log("")
        log("| Set | Decisions | Judge | w | Pairs ordered right | Overrides | Right of decisive | Mean change |")
        log("|---|---|---|---|---|---|---|---|")
        for mname, z in (("today's", logits(start_net, bf[:, :n_base])), ("retrained", logits(net, bf))):
            best_w, best_loss = 0.0, float("inf")
            for wv in np.arange(0.0, 3.01, 0.05):
                d = (z[w_va] + wv * vb[w_va]) - (z[l_va] + wv * vb[l_va])
                loss = float(np.mean(np.logaddexp(0, -d)))
                if loss < best_loss:
                    best_w, best_loss = float(wv), loss
            score = sigmoid(z + best_w * vb)
            for sname, mask in sets:
                r = decisions(bx, cols, np.flatnonzero(mask), score, a.margin)
                dec = r["better"] + r["worse"]
                log(f"| {sname} | {r['decisions']} | {mname} + Values | {best_w:.2f} | {r['agree'] / max(1, r['pairs']):.1%} of {r['pairs']} | "
                    f"{r['overrides']} | {(r['better'] / dec if dec else float('nan')):.1%} ({r['better']}-{r['worse']}) | {100 * r['gain']:+.1f} points |")

    raw = np.array(maps[0][np.flatnonzero(te[:len(maps[0])])[:8], len(lead):])
    if a.values_input:
        raw = np.hstack([raw, values_input(bx[np.flatnonzero(te[:len(maps[0])])[:8], cols.index("values-score")].astype(np.float64))[:, None]])
        mean, std = np.append(mean, vmean).astype(np.float32), np.append(std, vstd).astype(np.float32)
        model["inputs"] = names + ["values-score (in cards, clipped to 20; experimental: the Java evaluator doesn't read it yet)"]
        model["mean"], model["std"] = b64(mean), b64(std)
    model["layers"] = [{"in": int(w.shape[0]), "out": int(w.shape[1]), "weights": b64(w), "bias": b64(b)}
                       for w, b in zip(net.w, net.b)]
    model["samples"] = [{"inputs": b64(r), "chance": float(net.predict((((r - mean) / std).astype(np.float32))[None, :])[0])}
                        for r in raw]
    model["trained"] = dict(model.get("trained", {}), finetuned={"branches": [p.rsplit("/", 1)[-1] for p in a.branches],
                                                                 "pairs": int(len(w_tr)), "pairWeight": a.pair_weight,
                                                                 "gen0Rows": int(len(gf_tr)), "seed": a.seed})
    with open(a.out, "w") as f:
        json.dump(model, f)
    log("")
    log(f"Model -> {a.out}")
    if a.report:
        with open(a.report, "w") as f:
            f.write("\n".join(lines) + "\n")


if __name__ == "__main__":
    sys.exit(main())

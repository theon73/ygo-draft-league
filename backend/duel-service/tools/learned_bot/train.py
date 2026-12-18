#!/usr/bin/env python3
"""Train the learned bot's board judge (YGO-233, Phase 2) and check gate G1.

Reads positions written by `learnData` / `duelSim positions=` / `humanDuels positions=` (a `.f32` of float32 rows and a
`.json` header naming the columns; docs/learned-bot/phase1-board-description.md), and fits three judges of "the chance
the row's player wins from here":

  1. Values' curve: today's hand-tuned score (`values-score`) turned into a chance by one fitted logistic curve. The bar.
  2. A logistic regression on every number of the board description. Readable: one weight each.
  3. The model: a small network (two hidden layers of 128, ReLU), trained with Adam, stopped early on a validation
     slice.

Whole duels are held out (never single rows of a duel): 10% to test, 10% to stop training. Gate G1 (design doc): on
held-out duels the model's log loss is lower than Values' curve on random decks and on bot decks, and of the boards it
calls about 70% (65 to 75%), 65 to 75% are wins.

Writes the model as JSON (`--out`: weights as base64 little-endian float32, the input names, their mean and spread,
and test vectors the Java evaluator must reproduce) and a Markdown report (`--report`). Needs only numpy.

  python3 tools/learned_bot/train.py <data> [<data> ...] [--people <people data>] --out model.json --report report.md

<data> is a path without extension (gen0 for gen0.f32 + gen0.json).
"""
import argparse
import base64
import json
import math
import sys
import time

import numpy as np

LEADING = ["duel", "player", "turn", "label", "group", "deck", "opponent-deck", "values-score"]
EPS = 1e-6


def load(path):
    header = json.load(open(path + ".json"))
    cols = header["columns"]
    x = np.fromfile(path + ".f32", "<f4").reshape(-1, header["width"])
    missing = [c for c in LEADING if c not in cols]
    if missing:
        sys.exit(f"{path}: no column {missing}; rewrite it with this ticket's writer")
    return header, cols, x


def load_all(paths):
    """Several files with the same columns, as one table; each duel keyed by (file, duel)."""
    headers, parts, keys = [], [], []
    cols = None
    for i, p in enumerate(paths):
        h, c, x = load(p)
        if cols is not None and c != cols:
            sys.exit(f"{p}: different columns from {paths[0]}")
        cols = c
        headers.append(h)
        parts.append(x)
        keys.append(i * 10_000_000 + x[:, c.index("duel")].astype(np.int64))
    return headers, cols, np.concatenate(parts), np.concatenate(keys)


def split(keys, seed):
    """Each duel to train (80%), validation (10%) or test (10%), by a hash of its key: the same every run."""
    h = ((keys * 2654435761 + seed * 97) % 4294967296) / 4294967296.0
    return h >= 0.2, (h >= 0.1) & (h < 0.2), h < 0.1


def sigmoid(z):
    return 1.0 / (1.0 + np.exp(-np.clip(z, -40, 40)))


def log_loss(p, y):
    p = np.clip(p, EPS, 1 - EPS)
    return float(-np.mean(y * np.log(p) + (1 - y) * np.log(1 - p)))


def brier(p, y):
    return float(np.mean((p - y) ** 2))


# ---- 1. Values' curve


def values_input(v):
    """Values' score in cards (1000), a decided duel (LETHAL, 100000) clipped to 20 cards."""
    return np.clip(v, -20000, 20000) / 1000.0


def fit_curve(s, y, iters=50):
    """One logistic curve p = sigmoid(a*s + b), by Newton's method."""
    a, b = 0.1, 0.0
    for _ in range(iters):
        p = sigmoid(a * s + b)
        w = p * (1 - p) + 1e-9
        g = np.array([np.sum((p - y) * s), np.sum(p - y)])
        hss = np.array([[np.sum(w * s * s), np.sum(w * s)], [np.sum(w * s), np.sum(w)]])
        step = np.linalg.solve(hss + 1e-6 * np.eye(2), g)
        a, b = a - step[0], b - step[1]
        if np.max(np.abs(step)) < 1e-9:
            break
    return a, b


# ---- 2. Logistic regression


def fit_logistic(x, y, l2=1.0, iters=12, log=print):
    """
    Logistic regression on every input by Newton's method (iteratively reweighted least squares), an L2 penalty of
    {l2} on the weights (not the bias): exact, and the weights read as "per standard deviation of the input".
    """
    n, d = x.shape
    xb = np.hstack([x, np.ones((n, 1), np.float32)]).astype(np.float64)
    beta = np.zeros(d + 1)
    reg = np.full(d + 1, l2)
    reg[-1] = 0
    for it in range(iters):
        p = sigmoid(xb @ beta)
        w = p * (1 - p) + 1e-9
        g = xb.T @ (p - y) + reg * beta
        h = (xb * w[:, None]).T @ xb + np.diag(reg) + 1e-6 * np.eye(d + 1)
        step = np.linalg.solve(h, g)
        beta -= step
        if np.max(np.abs(step)) < 1e-6:
            break
    net = Net.__new__(Net)
    net.w = [beta[:-1, None].astype(np.float32)]
    net.b = [np.array([beta[-1]], np.float32)]
    return net


# ---- 3. The network


class Net:
    def __init__(self, sizes, rng):
        self.w, self.b = [], []
        for n_in, n_out in zip(sizes[:-1], sizes[1:]):
            self.w.append((rng.standard_normal((n_in, n_out)) * math.sqrt(2.0 / n_in)).astype(np.float32))
            self.b.append(np.zeros(n_out, np.float32))

    def forward(self, x):
        acts = [x]
        for i, (w, b) in enumerate(zip(self.w, self.b)):
            z = acts[-1] @ w + b
            acts.append(np.maximum(z, 0) if i < len(self.w) - 1 else z)
        return acts

    def predict(self, x, batch=65536):
        out = np.empty(len(x), np.float64)
        for i in range(0, len(x), batch):
            out[i:i + batch] = sigmoid(self.forward(x[i:i + batch])[-1][:, 0].astype(np.float64))
        return out

    def params(self):
        return self.w + self.b


def train(net, x, y, xv, yv, epochs, lr, batch, l2, rng, log):
    """Adam on the log loss, the best epoch on the validation slice kept (stops after 3 epochs without gain)."""
    params = net.params()
    m = [np.zeros_like(p) for p in params]
    v = [np.zeros_like(p) for p in params]
    t = 0
    best, best_params, since = float("inf"), [p.copy() for p in params], 0
    for epoch in range(epochs):
        start = time.time()
        order = rng.permutation(len(x))
        for i in range(0, len(x), batch):
            idx = order[i:i + batch]
            xb, yb = x[idx], y[idx]
            acts = net.forward(xb)
            p = sigmoid(acts[-1][:, 0])
            delta = ((p - yb) / len(idx)).astype(np.float32)[:, None]
            grads_w, grads_b = [None] * len(net.w), [None] * len(net.w)
            for layer in range(len(net.w) - 1, -1, -1):
                grads_w[layer] = acts[layer].T @ delta + l2 * net.w[layer]
                grads_b[layer] = delta.sum(axis=0)
                if layer > 0:
                    delta = (delta @ net.w[layer].T) * (acts[layer] > 0)
            grads = grads_w + grads_b
            t += 1
            for j, (pj, g) in enumerate(zip(params, grads)):
                m[j] = 0.9 * m[j] + 0.1 * g
                v[j] = 0.999 * v[j] + 0.001 * g * g
                pj -= (lr * (m[j] / (1 - 0.9 ** t)) / (np.sqrt(v[j] / (1 - 0.999 ** t)) + 1e-8)).astype(np.float32)
        loss = log_loss(net.predict(xv), yv)
        log(f"  epoch {epoch + 1}: validation log loss {loss:.4f} ({time.time() - start:.0f} s)")
        if loss < best - 1e-4:
            best, best_params, since = loss, [p.copy() for p in params], 0
        else:
            since += 1
            if since >= 3:
                break
        lr *= 0.8
    for p, b in zip(params, best_params):
        p[...] = b
    return best


# ---- the report


def calibration(p, y, bins=10):
    rows = []
    for k in range(bins):
        lo, hi = k / bins, (k + 1) / bins
        m = (p >= lo) & (p < hi if k < bins - 1 else p <= hi)
        if m.sum():
            rows.append((lo, hi, int(m.sum()), float(p[m].mean()), float(y[m].mean())))
    return rows


def near_70(p, y):
    m = (p >= 0.65) & (p <= 0.75)
    return int(m.sum()), (float(y[m].mean()) if m.sum() else float("nan"))


def main():
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("data", nargs="+", help="positions files, without extension")
    ap.add_argument("--people", help="positions from people's duels (humanDuels positions=): a further check, not trained on")
    ap.add_argument("--out", required=True, help="the model's JSON")
    ap.add_argument("--report", help="a Markdown report")
    ap.add_argument("--epochs", type=int, default=30)
    ap.add_argument("--hidden", type=int, default=128)
    ap.add_argument("--seed", type=int, default=1)
    a = ap.parse_args()
    rng = np.random.default_rng(a.seed)
    lines = []

    def log(s):
        print(s, flush=True)
        lines.append(s)

    headers, cols, x, keys = load_all(a.data)
    groups, decks = headers[0].get("groups", []), headers[0].get("decks", [])
    names = cols[len(LEADING):]
    col = {c: i for i, c in enumerate(cols)}
    y = x[:, col["label"]].astype(np.float64)
    group = x[:, col["group"]].astype(int)
    vin = values_input(x[:, col["values-score"]].astype(np.float64))
    feats = x[:, len(LEADING):]   # a view: standardized in place below
    train_m, val_m, test_m = split(keys, a.seed)
    log(f"{len(x)} positions from {len(np.unique(keys))} duels, {feats.shape[1]} numbers each; "
        f"train {train_m.sum()}, validation {val_m.sum()}, test {test_m.sum()} (by duel)")

    # Standardize by the training rows; a constant number becomes 0.
    mean = feats[train_m].mean(axis=0, dtype=np.float64).astype(np.float32)
    std = feats[train_m].std(axis=0, dtype=np.float64).astype(np.float32)
    std[std < 1e-6] = 1.0
    raw_samples = feats[np.flatnonzero(test_m)[:8]].copy()
    feats -= mean
    feats /= std

    # 1. Values' curve
    ca, cb = fit_curve(vin[train_m], y[train_m])
    p_values = sigmoid(ca * vin + cb)
    log(f"Values' curve: p = sigmoid({ca:.4f} * score/1000 + {cb:.4f})")

    # 2. Logistic regression
    log("Logistic regression:")
    sub = np.flatnonzero(train_m)
    if len(sub) > 300_000:   # Newton's method needs the whole slice in float64: a fixed sample of it is plenty
        sub = np.sort(rng.choice(sub, 300_000, replace=False))
    logistic, best = None, float("inf")
    for l2 in (1.0, 30.0, 1000.0, 30000.0):   # the penalty the validation duels like best
        log(f" L2 {l2:g}:")
        candidate = fit_logistic(feats[sub], y[sub], l2=l2, log=log)
        loss = log_loss(candidate.predict(feats[val_m]), y[val_m])
        log(f"  validation log loss {loss:.4f}")
        if loss < best:
            logistic, best = candidate, loss
    p_logistic = logistic.predict(feats)

    # 3. The network
    log(f"Network ({a.hidden}, {a.hidden}):")
    net = Net([feats.shape[1], a.hidden, a.hidden, 1], rng)
    train(net, feats[train_m], y[train_m], feats[val_m], y[val_m], a.epochs, 1e-3, 1024, 1e-5, rng, log)
    p_net = net.predict(feats)

    # Gate G1 on the test duels
    judges = [("Values' curve", p_values), ("Logistic", p_logistic), ("Network", p_net)]
    sets = [("all", test_m)]
    for gi, gname in enumerate(groups):
        m = test_m & (group == gi)
        if m.sum():
            sets.append((gname, m))
    random_decks = test_m & np.isin(group, [groups.index(g) for g in ("random-pool", "gauntlet") if g in groups])
    bot_decks = test_m & (group == groups.index("bot-deck")) if "bot-deck" in groups else test_m & False
    log("")
    log("## Held-out duels: log loss (lower is better), Brier, rows")
    log("")
    log("| Set | Rows | " + " | ".join(n for n, _ in judges) + " |")
    log("|---|---|" + "---|" * len(judges))
    for sname, m in sets + [("random decks (random pool + Gauntlet)", random_decks), ("bot decks", bot_decks)]:
        if m.sum():
            log(f"| {sname} | {int(m.sum())} | " + " | ".join(f"{log_loss(p[m], y[m]):.4f} ({brier(p[m], y[m]):.4f})"
                                                       for _, p in judges) + " |")
    n70, w70 = near_70(p_net[test_m], y[test_m])
    beats_random = random_decks.sum() and log_loss(p_net[random_decks], y[random_decks]) < log_loss(p_values[random_decks], y[random_decks])
    beats_bots = bot_decks.sum() and log_loss(p_net[bot_decks], y[bot_decks]) < log_loss(p_values[bot_decks], y[bot_decks])
    honest = 0.65 <= w70 <= 0.75
    log("")
    log("## Gate G1")
    log("")
    log(f"- Better than Values' curve on random decks: {'yes' if beats_random else 'no'}")
    log(f"- Better than Values' curve on bot decks: {'yes' if beats_bots else 'no'}")
    log(f"- Honest at 70%: of {n70} boards it calls 65-75%, {w70:.1%} were won: {'yes' if honest else 'no'}")
    passed = bool(beats_random and beats_bots and honest)
    log(f"- **G1 {'passes' if passed else 'fails'}**")
    log("")
    log("## Calibration (held-out duels, network)")
    log("")
    log("| Called | Boards | Mean call | Won |")
    log("|---|---|---|---|")
    for lo, hi, n, mp, my in calibration(p_net[test_m], y[test_m]):
        log(f"| {lo:.0%}-{hi:.0%} | {n} | {mp:.1%} | {my:.1%} |")

    if a.people:
        _, pc, px = load(a.people)
        if pc != cols:
            sys.exit("--people: different columns")
        py = px[:, col["label"]].astype(np.float64)
        pf = (px[:, len(LEADING):] - mean) / std
        pv = sigmoid(ca * values_input(px[:, col["values-score"]].astype(np.float64)) + cb)
        log("")
        log("## People's duels (not trained on)")
        log("")
        log("| Seat | Rows | Values' curve | Logistic | Network |")
        log("|---|---|---|---|---|")
        for seat, m in (("all", np.ones(len(px), bool)),):
            log(f"| {seat} | {int(m.sum())} | {log_loss(pv[m], py[m]):.4f} | {log_loss(logistic.predict(pf[m]), py[m]):.4f} | "
                f"{log_loss(net.predict(pf[m]), py[m]):.4f} |")

    # The logistic regression's strongest weights, readable.
    w = logistic.w[0][:, 0]
    top = np.argsort(-np.abs(w))[:20]
    log("")
    log("## Logistic regression: the 20 strongest inputs (per standard deviation)")
    log("")
    log("| Input | Weight |")
    log("|---|---|")
    for i in top:
        log(f"| {names[i]} | {w[i]:+.3f} |")

    def b64(arr):
        return base64.b64encode(np.ascontiguousarray(arr, "<f4").tobytes()).decode()

    samples = []
    for row in raw_samples:
        z = ((row - mean) / std).astype(np.float32)[None, :]
        samples.append({"inputs": b64(row), "chance": float(net.predict(z)[0])})
    model = {
        "format": "YGO-233 learned board judge: inputs standardized by mean and std, dense layers with ReLU between, "
                  "a sigmoid at the end; arrays are base64 little-endian float32, weights row-major [inputs][outputs]",
        "inputs": names,
        "mean": b64(mean),
        "std": b64(std),
        "layers": [{"in": int(w.shape[0]), "out": int(w.shape[1]), "weights": b64(w), "bias": b64(b)}
                   for w, b in zip(net.w, net.b)],
        "trained": {"data": [p.rsplit("/", 1)[-1] for p in a.data], "positions": int(train_m.sum()), "seed": a.seed, "groups": groups, "decks": decks,
                    "valuesCurve": [ca, cb], "g1": passed},
        "samples": samples,
    }
    with open(a.out, "w") as f:
        json.dump(model, f)
    log("")
    log(f"Model -> {a.out}")
    if a.report:
        with open(a.report, "w") as f:
            f.write("\n".join(lines) + "\n")


if __name__ == "__main__":
    main()

// `npm run sound-levels` (YGO-304): measures every duel sound against its tier (src/pages/duel/levels.ts) and prints
// what to change. Starts Vite on a free port and a headless Chrome (CHROME=<path> to pick one), then stops both.
import { spawn } from "node:child_process";
import { mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { createServer } from "vite";

const chromePath = process.env.CHROME ?? (process.platform === "darwin"
  ? "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome" : "google-chrome");
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

const vite = await createServer({ root: new URL("../..", import.meta.url).pathname, server: { port: 0, strictPort: false }, logLevel: "error" });
await vite.listen();
const port = vite.httpServer.address().port;
const profile = mkdtempSync(join(tmpdir(), "sound-levels-"));
const debugPort = 9300 + Math.floor(Math.random() * 600);
const chrome = spawn(chromePath, ["--headless=new", `--remote-debugging-port=${debugPort}`, `--user-data-dir=${profile}`, "about:blank"], { stdio: "ignore" });
try {
  let ws;
  for (let i = 0; i < 60 && !ws; i++) {
    await sleep(250);
    try {
      const page = (await (await fetch(`http://127.0.0.1:${debugPort}/json`)).json()).find((t) => t.type === "page");
      if (page) ws = new WebSocket(page.webSocketDebuggerUrl);
    } catch { /* not up yet */ }
  }
  if (!ws) throw new Error(`no headless Chrome at ${chromePath} (set CHROME)`);
  await new Promise((r) => ws.addEventListener("open", r));
  let id = 0;
  const waiting = new Map();
  ws.addEventListener("message", (e) => { const m = JSON.parse(e.data); waiting.get(m.id)?.(m); waiting.delete(m.id); });
  const cmd = (method, params = {}) => new Promise((r) => { waiting.set(++id, r); ws.send(JSON.stringify({ id, method, params })); });
  const evaluate = async (expression) => {
    const r = (await cmd("Runtime.evaluate", { expression, awaitPromise: true, returnByValue: true })).result;
    if (r.exceptionDetails) throw new Error(r.exceptionDetails.exception?.description ?? r.exceptionDetails.text);
    return r.result.value;
  };
  await cmd("Page.navigate", { url: `http://localhost:${port}/tools/sound-levels/index.html` });
  for (let i = 0; i < 80 && !(await evaluate("window.levelsReady === true").catch(() => false)); i++) await sleep(250);
  const rows = await evaluate("window.levels()");
  ws.close();

  const f = (n, d = 1) => (n >= 0 ? " " : "") + n.toFixed(d);
  console.log(`Loudness: the loudest 100 ms, K-weighted, at the default volume. Targets: src/pages/duel/levels.ts.\n`);
  console.log(`${"sound".padEnd(11)}${"tier".padEnd(8)}${"source".padEnd(11)}${"LUFS".padStart(7)}${"target".padStart(8)}${"to go".padStart(8)}  ${"level now".padStart(9)} -> suggested`);
  for (const t of ["moment", "small", "tune"]) {
    for (const r of rows.filter((r) => r.tier === t)) {
      const note = r.limit ? `  ${r.limit}` : "";
      const same = Math.abs(r.change) < 0.5;
      console.log(`${r.sound.padEnd(11)}${r.tier.padEnd(8)}${r.source.padEnd(11)}${f(r.loudness).padStart(7)}${String(r.target).padStart(8)}${f(r.wanted).padStart(8)}  ${r.level.toFixed(4).padStart(9)} -> ${same ? "keep" : r.suggested.toFixed(4)}${note}`);
    }
  }
} finally {
  chrome.kill();
  await vite.close();
  await sleep(300);
  rmSync(profile, { recursive: true, force: true });
}

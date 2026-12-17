import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

// api/cache.ts (YGO-214): the kept API answers every page shares. The backend is a fake whose requests each test
// answers by hand, so the order things arrive in is under the test's control.

const backend = vi.hoisted(() => {
  type Call = { path: string; resolve: (text: string) => void; reject: (e: Error) => void };
  const state = { calls: [] as Call[], changeListeners: [] as Array<() => void> };
  return {
    state,
    /** The n-th request made (0 first), answered with `body` as JSON. */
    answer(n: number, body: unknown) {
      state.calls[n].resolve(JSON.stringify(body));
    },
    fail(n: number) {
      state.calls[n].reject(new Error("503 Service Unavailable"));
    },
    paths: () => state.calls.map((c) => c.path),
  };
});

vi.mock("./client", () => ({
  apiGetText: (path: string) =>
    new Promise<string>((resolve, reject) => backend.state.calls.push({ path, resolve, reject })),
  // The deck library header makes the same path a different answer (see client.ts).
  requestKey: (path: string) => (path.endsWith("?bots") ? `${path}#bots` : path),
  onApiChange: (listener: () => void) => backend.state.changeListeners.push(listener),
}));

let cache: typeof import("./cache");

beforeEach(async () => {
  backend.state.calls = [];
  backend.state.changeListeners = [];
  vi.resetModules();   // a fresh cache (module state) for every test
  cache = await import("./cache");
});

afterEach(() => {
  vi.useRealTimers();
});

/** Lets promise callbacks run. */
const settle = () => new Promise((r) => setTimeout(r, 0));

describe("sharing requests", () => {
  it("shares a request already on its way", async () => {
    const a = cache.fetchShared("/leagues/L");
    const b = cache.fetchShared("/leagues/L");
    expect(backend.paths()).toEqual(["/leagues/L"]);
    backend.answer(0, { name: "League" });
    expect(await a).toBe(await b);
  });

  it("asks again when told the answer may have changed (fresh)", async () => {
    void cache.fetchShared("/leagues/L");
    void cache.fetchShared("/leagues/L", true);
    expect(backend.paths()).toEqual(["/leagues/L", "/leagues/L"]);
  });

  it("keeps different answers apart when the request key differs", async () => {
    void cache.fetchShared("/decks?bots");
    void cache.fetchShared("/decks");
    expect(backend.paths()).toHaveLength(2);
  });
});

describe("kept answers", () => {
  it("keeps the same object when the backend sends the same answer again", async () => {
    const first = cache.fetchShared("/s/rosters");
    backend.answer(0, { rosters: [1, 2] });
    const a = await first;
    const second = cache.fetchShared("/s/rosters", true);
    backend.answer(1, { rosters: [1, 2] });
    expect(await second).toBe(a);
    expect(cache.peek("/s/rosters")).toBe(a);
  });

  it("replaces the answer when it changed", async () => {
    const first = cache.fetchShared("/s/rosters");
    backend.answer(0, { rosters: [1] });
    await first;
    const second = cache.fetchShared("/s/rosters", true);
    backend.answer(1, { rosters: [1, 2] });
    expect(await second).toEqual({ rosters: [1, 2] });
    expect(cache.peek("/s/rosters")).toEqual({ rosters: [1, 2] });
  });

  it("never lets an older answer that arrives late overwrite a newer one", async () => {
    const older = cache.fetchShared("/s/draft");
    const newer = cache.fetchShared("/s/draft", true);
    backend.answer(1, { picks: 2 });
    expect(await newer).toEqual({ picks: 2 });
    backend.answer(0, { picks: 1 });
    expect(await older).toEqual({ picks: 2 });   // the caller gets the newest kept answer, not its stale one
    expect(cache.peek("/s/draft")).toEqual({ picks: 2 });
  });

  it("keeps nothing for a failed request", async () => {
    const p = cache.fetchShared("/s/standings");
    backend.fail(0);
    await expect(p).rejects.toThrow("503");
    expect(cache.peek("/s/standings")).toBeNull();
  });

  it("forgets the least recently stored answers past 200", async () => {
    for (let i = 0; i <= 200; i++) {
      const p = cache.fetchShared(`/p/${i}`);
      backend.answer(i, { i });
      await p;
    }
    expect(cache.peek("/p/0")).toBeNull();
    expect(cache.peek("/p/1")).toEqual({ i: 1 });
    expect(cache.peek("/p/200")).toEqual({ i: 200 });
  });

  it("freezes answers in dev builds, so a page can't change what others share", async () => {
    const p = cache.fetchShared<{ list: number[] }>("/s/rosters");
    backend.answer(0, { list: [3, 1, 2] });
    const data = await p;
    expect(Object.isFrozen(data.list)).toBe(true);
    expect(() => data.list.sort()).toThrow(TypeError);
  });
});

describe("fetching ahead", () => {
  it("lets the first page that opens a fetched-ahead answer use it without asking again", async () => {
    const p = cache.prefetch("/s/overview");
    backend.answer(0, { ok: true });
    await p;
    expect(cache.takeAhead("/s/overview")).toBe(true);
    expect(cache.takeAhead("/s/overview")).toBe(false);   // used: the next page asks again
  });

  it("doesn't count an answer the page fetched itself", async () => {
    const p = cache.fetchShared("/s/overview");
    backend.answer(0, { ok: true });
    await p;
    expect(cache.takeAhead("/s/overview")).toBe(false);
  });

  it("stops counting a fetched-ahead answer as fresh after 15 seconds", async () => {
    vi.useFakeTimers({ toFake: ["Date"] });
    const p = cache.prefetch("/s/overview");
    backend.answer(0, { ok: true });
    await p;
    vi.setSystemTime(Date.now() + 15_001);
    expect(cache.takeAhead("/s/overview")).toBe(false);
  });

  it("doesn't fetch ahead what was just fetched, or is on its way", async () => {
    void cache.prefetch("/s/draft");
    void cache.prefetch("/s/draft");
    backend.answer(0, {});
    await settle();
    void cache.prefetch("/s/draft");
    expect(backend.paths()).toEqual(["/s/draft"]);
  });

  it("never throws, and keeps nothing, when a fetch ahead fails", async () => {
    const p = cache.prefetch("/s/playoffs");
    backend.fail(0);
    expect(await p).toBeNull();
    expect(cache.peek("/s/playoffs")).toBeNull();
  });
});

describe("after a change the site sends", () => {
  it("is wired to the API client's changes", () => {
    expect(backend.state.changeListeners).toHaveLength(1);
  });

  it("asks again for answers fetched ahead before the change", async () => {
    const p = cache.prefetch("/s/rosters");
    backend.answer(0, { v: 1 });
    await p;
    backend.state.changeListeners.forEach((l) => l());
    expect(cache.takeAhead("/s/rosters")).toBe(false);
  });

  it("doesn't share a request that was on its way before the change", async () => {
    void cache.fetchShared("/s/rosters");
    backend.state.changeListeners.forEach((l) => l());
    void cache.fetchShared("/s/rosters");
    expect(backend.paths()).toEqual(["/s/rosters", "/s/rosters"]);
  });

  it("doesn't treat a fetch ahead that was answered after the change as fresh", async () => {
    const p = cache.prefetch("/s/rosters");
    backend.state.changeListeners.forEach((l) => l());
    backend.answer(0, { v: 1 });
    await p;
    expect(cache.takeAhead("/s/rosters")).toBe(false);
  });

  it("fetches ahead again rather than reuse an answer from before the change", async () => {
    const p = cache.prefetch("/s/rosters");
    backend.answer(0, { v: 1 });
    await p;
    backend.state.changeListeners.forEach((l) => l());
    void cache.prefetch("/s/rosters");
    expect(backend.paths()).toEqual(["/s/rosters", "/s/rosters"]);
  });
});

describe("when the signed-in user changes", () => {
  it("forgets every kept answer", async () => {
    const p = cache.fetchShared("/leagues");
    backend.answer(0, ["bob's league"]);
    await p;
    cache.clearApiCache();
    expect(cache.peek("/leagues")).toBeNull();
  });

  it("doesn't keep answers to requests made for the previous user", async () => {
    const p = cache.fetchShared("/leagues");
    cache.clearApiCache();
    backend.answer(0, ["bob's league"]);
    await p;
    expect(cache.peek("/leagues")).toBeNull();
    void cache.fetchShared("/leagues");
    expect(backend.paths()).toHaveLength(2);   // and the new user's page asks again rather than share it
  });
});

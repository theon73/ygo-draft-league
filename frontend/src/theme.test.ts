import { describe, expect, it } from "vitest";
import { readThemeSetting, resolveTheme } from "./theme";

describe("the site's theme (YGO-238, YGO-246)", () => {
  it("is dark until you choose, and for a value it doesn't know", () => {
    expect(readThemeSetting(null)).toBe("dark");
    expect(readThemeSetting("")).toBe("dark");
    expect(readThemeSetting("sepia")).toBe("dark");
  });

  it("keeps a stored choice", () => {
    expect(readThemeSetting("light")).toBe("light");
    expect(readThemeSetting("device")).toBe("device");
    expect(readThemeSetting("dark")).toBe("dark");
  });

  it("follows the device only when asked to", () => {
    expect(resolveTheme("device", true)).toBe("light");
    expect(resolveTheme("device", false)).toBe("dark");
    expect(resolveTheme("dark", true)).toBe("dark");
    expect(resolveTheme("light", false)).toBe("light");
  });
});

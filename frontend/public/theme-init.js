// Runs before the first paint (index.html, YGO-246): a light page never flashes dark. Keep in step with src/theme.ts.
try {
  var t = localStorage.getItem("theme");
  if (t === "light" || (t === "device" && matchMedia("(prefers-color-scheme: light)").matches)) {
    document.documentElement.dataset.theme = "light";
    document.querySelector('meta[name="theme-color"]').setAttribute("content", "#e6e1f7");
  }
} catch (e) { /* no storage: dark */ }

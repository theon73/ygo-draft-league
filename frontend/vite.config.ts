import { defineConfig, loadEnv, type Plugin } from "vite";
import react from "@vitejs/plugin-react";

// When card images come from their own domain (production's VITE_CARD_IMAGE_BASE, see CardImage.tsx), the page tells
// the browser to connect to it right away (YGO-213). Otherwise that connection (DNS, TCP, TLS: about three round
// trips) only starts with the first card image, after the script and the API calls. Dev loads images from /api, so
// there's nothing to add.
function preconnectCardImages(base: string | undefined): Plugin {
  return {
    name: "preconnect-card-images",
    transformIndexHtml() {
      if (!base || !/^https?:\/\//.test(base)) return [];
      return [{ tag: "link", attrs: { rel: "preconnect", href: new URL(base).origin }, injectTo: "head-prepend" }];
    },
  };
}

export default defineConfig(({ mode }) => ({
  plugins: [react(), preconnectCardImages(loadEnv(mode, process.cwd()).VITE_CARD_IMAGE_BASE)],
  server: {
    port: 5173,
    proxy: {
      // changeOrigin: false keeps the browser's Host header (localhost:5173). Spring builds the
      // OAuth redirect URI from it, and Google only accepts the registered :5173 callback.
      // (The string shorthand "/api": "http://..." silently sets changeOrigin: true.)
      "/api": { target: "http://localhost:8080", changeOrigin: false },
      // A duel's socket goes straight to the duel service (YGO-111), as the Worker does in production.
      "/duel-socket": { target: "ws://localhost:8090", ws: true },
    },
  },
}));

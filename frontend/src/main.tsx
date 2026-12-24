import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { BrowserRouter } from "react-router-dom";
import App from "./App";
import { SessionProvider } from "./auth/session";
import { FeedbackProvider } from "./components/Feedback";
import { prefetchPages, preloadArea } from "./lazyPages";
import { prefetchFor } from "./api/prefetch";
import { startTheme } from "./theme";
import "@fontsource-variable/oxanium";
import "@fontsource-variable/rubik";
import "./styles.css";

// The theme (YGO-246) before anything renders: index.html has already put the stored choice on the page.
startTheme();

// Page code loads on demand (YGO-213): fetch this address's pages now, and the rest once the page is up. Its API calls
// start now too, side by side (YGO-214), rather than one by one as the page's parts render.
preloadArea(window.location.pathname);
prefetchFor(window.location.pathname);
prefetchPages();

createRoot(document.getElementById("root")!).render(
  <StrictMode>
    <BrowserRouter>
      <SessionProvider>
        <FeedbackProvider>
          <App />
        </FeedbackProvider>
      </SessionProvider>
    </BrowserRouter>
  </StrictMode>,
);

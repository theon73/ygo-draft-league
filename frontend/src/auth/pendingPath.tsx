import { useEffect } from "react";
import { useNavigate } from "react-router-dom";
import { useSession } from "./session";

// Moved out of InvitePage (YGO-213) so the site frame can use it without loading the invite page's code.
//
// Google sign-in leaves the app and comes back to "/", which would lose the invite. So before
// sending someone to Google we remember the invite code in sessionStorage (per browser tab), and
// PendingInviteRedirect brings them back to the invite after they sign in.
const PENDING_KEY = "pendingInvite";

/**
 * Remembers a page to come back to after Google sign-in (e.g. a Gauntlet invite, YGO-43). The key
 * holds either a league invite code (as before) or a path starting with "/".
 */
export function rememberPendingPath(path: string) {
  try {
    sessionStorage.setItem(PENDING_KEY, path);
  } catch {
    /* storage unavailable: they'll just need to reopen the link after signing in */
  }
}

export function PendingInviteRedirect() {
  const { session } = useSession();
  const navigate = useNavigate();
  useEffect(() => {
    if (!session?.user) return;
    let code: string | null = null;
    try {
      code = sessionStorage.getItem(PENDING_KEY);
      sessionStorage.removeItem(PENDING_KEY);
    } catch {
      /* storage unavailable: nothing to resume */
    }
    if (code) navigate(code.startsWith("/") ? code : `/invite/${code}`, { replace: true });
  }, [session?.user, navigate]);
  return null;
}

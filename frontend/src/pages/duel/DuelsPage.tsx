import { useCallback, useEffect, useState } from "react";
import { setDeckLibrary } from "../../api/client";
import { Link, useSearchParams } from "react-router-dom";
import { type DuelSummary, duelApi } from "../../api/duel";
import { useSession } from "../../auth/session";
import DuelLobby, { type LobbyTab } from "./DuelLobby";
import { useWorkspace } from "../../hooks/useWorkspace";
import { Menu } from "../decks/DeckDialogs";
import { ByDay, timeOfDay, useDeleteDuel, without } from "./duelLists";

/**
 * The duel lobby (YGO-127) and your duels (YGO-112): carry on the ones in progress (YGO-114), watch finished ones again
 * (YGO-125), or delete one (YGO-113). `?deck=` preselects one of your decks in the lobby: the Gauntlet's "Duel a bot
 * with this deck" comes here with it. `?tab=gauntlet` opens the lobby's Gauntlet tab (YGO-159); without it, the lobby picks.
 */
export default function DuelsPage() {
  const { session } = useSession();
  useWorkspace();
  const [params, setParams] = useSearchParams();
  const tabParam = params.get("tab");
  const lobbyTab: LobbyTab | null = tabParam === "gauntlet" || tabParam === "decks" ? tabParam : null;
  const [duels, setDuels] = useState<DuelSummary[] | null>(null);

  const reload = useCallback(() => {
    duelApi.list().then(setDuels).catch(() => setDuels([]));
  }, []);

  useEffect(() => {
    if (!session?.user) return;
    reload();
  }, [session?.user, reload]);

  if (session && !session.user) {
    return (
      <div className="page">
        <h1>Bot Duel</h1>
        <p>Sign in to duel.</p>
      </div>
    );
  }

  // YGO-203: this page lists the duels still open, against the bot (games against people are under their match, on
  // Player Duel); finished ones and their replays are on your profile.
  const open = duels?.filter((d) => d.status === "ACTIVE" && d.purpose !== "PERSON") ?? [];

  return (
    <div className="page duels-page">
      <h1>Bot Duel</h1>
      {/* YGO-202: from tablet width up, the form on the left and your duels in a narrower column on the right, the page
          the window's height and each column scrolling on its own; a phone stacks them. */}
      <div className="duels-columns">
        <div className="duels-main">
          <DuelLobby initialDeck={params.get("deck")} tab={lobbyTab}
                     onTab={(t) => setParams((p) => { p.set("tab", t); return p; }, { replace: true })} />
          {session?.user?.admin && (
            <div className="admin-tools small">
              <span className="pill">Admin</span>
              <Link to="/decks" onClick={() => setDeckLibrary("bots")}>Bot decks</Link>
              <span className="muted">the [Bot Decks] library: its top-level folders are the formats</span>
            </div>
          )}
        </div>
        <section className="duels-side">
          <h2>Open duels</h2>
          <div className="duels-side-list">
            {duels === null ? <p className="muted">Loading…</p>
              : open.length === 0 ? <p className="muted">No duel in progress.</p>
              : <ByDay items={open} when={(d) => d.createdAt} keyOf={(d) => d.id} label="Open duels"
                       render={(d) => <DuelRow key={d.id} duel={d} onDeleted={(id) => { setDuels((l) => without(l, (x) => x.id === id)); reload(); }} />} />}
          </div>
          {session?.user?.userId && (
            <p className="muted small duels-side-foot">
              Finished duels and their replays are on <Link to={`/players/${session.user.userId}?tab=replays`}>your profile</Link>.
            </p>
          )}
        </section>
      </div>
    </div>
  );
}

function DuelRow({ duel, onDeleted }: { duel: DuelSummary; onDeleted: (id: string) => void }) {
  const { remove, deleting } = useDeleteDuel(duel, onDeleted);
  const title = duel.purpose === "HAND_TEST" ? "Hand test" : duel.opponent ? `vs ${duel.opponent}` : duel.purpose === "TEST" ? "Test duel" : "Duel";
  return (
    <li className={`duel-list-item${deleting ? " deleting" : ""}`} aria-busy={deleting}>
      <div>
        <strong className="duel-list-name" title={title}>{title}</strong>
        {duel.hardBot && <> <span className="pill kind-pill">Hard bot</span></>}
      </div>
      <span className="muted duel-list-date">{deleting ? "Deleting…" : timeOfDay(duel.createdAt)}</span>
      <div className="duel-row-actions">
        <Link to={`/duels/${duel.id}`} className="button sm primary">Resume</Link>
        <Menu label="More" items={[{ label: "Delete", danger: true, onClick: () => void remove() }]} />
      </div>
    </li>
  );
}

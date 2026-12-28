import { useState } from "react";
import { Link, useParams, useSearchParams } from "react-router-dom";
import { apiPut, type MyProfile, type PlayerProfile, type WinRecord } from "../api/client";
import AvatarPicker from "../components/AvatarPicker";
import { useSession } from "../auth/session";
import CardImage from "../components/CardImage";
import { Loading, useConfirm, useToast } from "../components/Feedback";
import PlayerAvatar from "../components/PlayerAvatar";
import { useApi } from "../hooks/useApi";
import { FriendButton } from "./FriendsPage";
import { HistoryTable, RatingChart } from "./gauntlet/PlayerHistoryPage";
import { UsernameField } from "./AccountPage";
import MyDiscordWidget from "../components/MyDiscord";
import DuelHistory from "./duel/DuelHistory";
import { useWorkspace } from "../hooks/useWorkspace";
import DuelLookTab from "./DuelLookTab";

// A player's profile (YGO-84; Theo 2026-12-03): widgets rather than one long page. Who they are (their first and last
// name only for friends); their Gauntlet stats with the rating chart and results; their top 3 most-picked cards; the
// leagues you share (their record, place and form there, and your head to head); and your record against them
// overall. Everyone signed in can open one; leagues show only where you're in them too. On your own profile the avatar,
// username and name are edited in place (Theo, 2026-12-04): click one; a username change asks to confirm.

const RECENT = 5;

type ProfileTab = "overview" | "replays" | "look" | "discord";
const PROFILE_TABS: [ProfileTab, string][] = [["overview", "Overview"], ["replays", "Replays"], ["look", "Duel look"], ["discord", "Discord"]];

function since(iso: string): string {
  return new Date(iso).toLocaleDateString(undefined, { month: "long", year: "numeric" });
}

/** "3–1–2" (won–drawn–lost), leaving out draws when there are none. */
function wdl(r: WinRecord): string {
  return r.draws > 0 ? `${r.wins}–${r.draws}–${r.losses}` : `${r.wins}–${r.losses}`;
}

function ordinal(n: number): string {
  const s = ["th", "st", "nd", "rd"], v = n % 100;
  return n + (s[(v - 20) % 10] || s[v] || s[0]);
}

export default function ProfilePage() {
  const { userId = "" } = useParams();
  const { session } = useSession();
  const user = session?.user;
  const profile = useApi<PlayerProfile>(user ? `/players/${userId}` : null, `${user?.identity}-${userId}`);
  const [allResults, setAllResults] = useState(false);
  const [params] = useSearchParams();
  // YGO-203: the profile fits the window from tablet width up (its panels scroll on their own), with tabs on your own.
  useWorkspace();

  if (!session) return <Loading />;
  if (!user) return <section><h1>Player</h1><p>Sign in to see players' profiles.</p></section>;
  if (profile.status === 404) return <section><h1>Player not found</h1><p><Link to="/gauntlets/stats">Back to the ladder</Link></p></section>;
  if (profile.error) return <p className="bad">Couldn't load the profile ({profile.error})</p>;
  const p = profile.data;
  if (!p) return <Loading />;
  const h = p.header;
  const ladder = p.gauntlet.ladder;
  const entries = ladder.entries;
  // Your own profile has tabs (YGO-203): the overview, your finished duels and matches with their replays, and your
  // Discord pings, and your sleeve and mat (YGO-279).
  const asked = params.get("tab");
  const tab: ProfileTab = h.you && (asked === "replays" || asked === "look" || asked === "discord") ? asked : "overview";

  return (
    <section className="profile">
      {h.you ? <OwnHeader profile={p} onChanged={profile.reload} /> : (
        <div className="profile-head">
          <PlayerAvatar name={h.username} passcode={h.avatarPasscode} size="lg" />
          <div className="profile-who">
            <h1>{h.username}</h1>
            <p className="muted">
              {h.realName && <><span className="profile-real">{h.realName}</span> · </>}
              Playing since {since(h.memberSince)}
            </p>
          </div>
          <div className="profile-actions">
            <FriendButton userId={h.userId} name={h.username} relation={h.friend.relation} canRequest={h.friend.canRequest} onChanged={profile.reload} />
          </div>
        </div>
      )}

      {h.you && (
        <nav className="tabs profile-tabs" aria-label="Your profile">
          {PROFILE_TABS.map(([id, label]) => (
            <Link key={id} to={id === "overview" ? "?" : `?tab=${id}`} replace className={tab === id ? "active" : ""}
                  aria-current={tab === id ? "page" : undefined}>{label}</Link>
          ))}
        </nav>
      )}

      {tab === "replays" && (
        <section className="panel widget widget-duels duels-side profile-tab-panel">
          <DuelHistory />
        </section>
      )}
      {tab === "look" && <div className="profile-tab-panel"><DuelLookTab /></div>}
      {tab === "discord" && <section className="panel widget widget-discord profile-tab-panel"><MyDiscordWidget /></section>}

      {tab === "overview" && <div className="profile-grid">
        {/* Gauntlet stats: the numbers, then the rating chart. */}
        <section className="panel widget widget-gauntlet">
          <h2>Gauntlet</h2>
          <div className="stat-row">
            <div className="stat"><span className="stat-value">{ladder.rating ?? "–"}{ladder.provisional && <span className="rating-q" title="Provisional: fewer than 10 games">?</span>}</span><span className="stat-label">rating</span></div>
            <div className="stat"><span className="stat-value">{ladder.rank !== null ? `#${ladder.rank}` : "–"}</span><span className="stat-label">on the ladder</span></div>
            <div className="stat"><span className="stat-value">{ladder.won}–{ladder.lost}</span><span className="stat-label">games</span></div>
            <div className="stat"><span className="stat-value">{p.gauntlet.decks}</span><span className="stat-label">{p.gauntlet.decks === 1 ? "deck" : "decks"} drafted</span></div>
            <div className="stat"><span className="stat-value">{p.gauntlet.averageScore?.toFixed(1) ?? "–"}</span><span className="stat-label">avg deck score</span></div>
          </div>
          {entries.length > 0 ? <RatingChart entries={[...entries].reverse()} start={ladder.start} fill />
            : <p className="muted small">No confirmed Gauntlet games yet.</p>}
        </section>

        {/* Their 3 most-picked cards: single-card choices in finished drafts. */}
        <section className="panel widget widget-cards">
          <h2>Most picked</h2>
          {p.topCards.length === 0 ? <p className="muted small">No finished Gauntlet drafts yet.</p> : (
            <ol className="top-cards">
              {p.topCards.map((c) => (
                <li key={c.cardId}>
                  <Link to={`/cards/${c.cardId}`} className="top-card">
                    {c.passcode && <CardImage passcode={c.passcode} size="small" alt={c.name} />}
                    <span className="top-card-name">{c.name}</span>
                    <span className="muted small">picked {c.picks}×</span>
                  </Link>
                </li>
              ))}
            </ol>
          )}
        </section>

        {/* Your record against them, everywhere you've met. */}
        {p.headToHead && (
          <section className="panel widget widget-h2h">
            <h2>You v {h.username}</h2>
            {p.headToHead.gauntletGamesWon + p.headToHead.gauntletGamesLost === 0 && p.headToHead.leagues.wins + p.headToHead.leagues.draws + p.headToHead.leagues.losses === 0
              ? <p className="muted small">You haven't played each other yet.</p> : (
                <div className="stat-row">
                  <div className="stat"><span className="stat-value">{p.headToHead.gauntletGamesWon}–{p.headToHead.gauntletGamesLost}</span><span className="stat-label">Gauntlet games</span></div>
                  <div className="stat"><span className="stat-value">{wdl(p.headToHead.leagues)}</span><span className="stat-label">league matches</span></div>
                </div>
              )}
          </section>
        )}

        {/* Leagues you share (the 3 most recent): their place, record and form in their latest season there, and your head to head. */}
        <section className="panel widget widget-leagues">
          <h2>{h.you ? "Your leagues" : "Leagues you share"}</h2>
          {p.leagues.length === 0 ? <p className="muted small">{h.you ? "You're not in a league yet." : "None: you're not in a league together."}</p> : (
            <ul className="profile-leagues">
              {p.leagues.map((l) => (
                <li key={l.leagueId}>
                  <div className="profile-league-head">
                    <Link to={l.seasonId ? `/leagues/${l.leagueId}/seasons/${l.seasonId}/standings` : `/leagues/${l.leagueId}`}><strong>{l.league}</strong></Link>
                    {l.season && l.season !== l.league && <span className="muted small">{l.season}</span>}
                    {l.nameThere !== h.username && <span className="muted small">as {l.nameThere}</span>}
                  </div>
                  {!l.season ? <p className="muted small">Not set up yet.</p>
                    : l.form.length === 0 && l.record.wins + l.record.draws + l.record.losses === 0 ? (
                      <p className="muted small">No results yet.</p>
                    ) : (
                    <div className="profile-league-body">
                      <span>{l.rank ? <strong>{ordinal(l.rank)}</strong> : <span className="muted">unranked</span>} <span className="muted small">of {l.players}</span></span>
                      <span><strong>{wdl(l.record)}</strong> <span className="muted small">W–{l.record.draws > 0 ? "D–" : ""}L</span></span>
                      <span className="form" aria-label={`Form, newest first: ${l.form.join(" ") || "none"}`}>
                        {l.form.map((f, i) => <span key={i} className={`form-${f}`} title={f === "W" ? "Won" : f === "L" ? "Lost" : "Drew"}>{f}</span>)}
                      </span>
                      {l.headToHead && (l.headToHead.wins + l.headToHead.draws + l.headToHead.losses > 0) && (
                        <span className="muted small">you {wdl(l.headToHead)} v them</span>
                      )}
                    </div>
                  )}
                </li>
              ))}
            </ul>
          )}
          {/* Only the most recent few show (YGO-144); the Leagues page has every one of yours. */}
          {(p.leagueCount ?? 0) > p.leagues.length && (
            <p className="small"><Link to="/leagues">See all {p.leagueCount} {h.you ? "of your leagues" : "leagues you share"} on the Leagues page</Link></p>
          )}
        </section>

        {/* Gauntlet results, newest first: the latest few, or all. */}
        {entries.length > 0 && (
          <section className="panel widget widget-results">
            <h2>Gauntlet results</h2>
            <HistoryTable entries={allResults ? entries : entries.slice(0, RECENT)} />
            {entries.length > RECENT && (
              <button className="link small" onClick={() => setAllResults((a) => !a)}>{allResults ? "Show fewer" : `Show all ${entries.length}`}</button>
            )}
          </section>
        )}

      </div>}
    </section>
  );
}

/**
 * Your own profile's header: the avatar, username and name are buttons that edit in place. A new username is checked as
 * you type and confirmed before it's saved, since everyone sees it and the old one becomes free for others.
 */
function OwnHeader({ profile: p, onChanged }: { profile: PlayerProfile; onChanged: () => void }) {
  const h = p.header;
  const { refresh } = useSession();
  const me = useApi<MyProfile>("/me/profile", h.userId);
  const confirm = useConfirm();
  const toast = useToast();
  const [editing, setEditing] = useState<"username" | "name" | null>(null);
  const [picking, setPicking] = useState(false);
  const [username, setUsername] = useState(h.username);
  const [valid, setValid] = useState(false);
  const [first, setFirst] = useState("");
  const [last, setLast] = useState("");
  const [busy, setBusy] = useState(false);

  const save = async (body: Partial<MyProfile>, done: string) => {
    setBusy(true);
    try {
      await apiPut("/me/profile", body);
      if (body.username) await refresh();   // the header shows it too
      me.reload();
      onChanged();
      setEditing(null);
      toast(done, "good");
    } catch (e) {
      toast((e as Error).message, "bad");
    } finally {
      setBusy(false);
    }
  };
  const saveUsername = async () => {
    const next = username.trim();
    if (next === h.username) { setEditing(null); return; }
    if (!(await confirm({
      title: "Change your username?",
      message: <>From <strong>{h.username}</strong> to <strong>{next}</strong>. Everyone sees the new name: on the ladder, in Gauntlets, results and friends. <strong>{h.username}</strong> becomes free for anyone else to take.</>,
      confirmLabel: "Change username",
    }))) return;
    await save({ username: next }, "Username changed.");
  };
  const editName = () => {
    setFirst(me.data?.firstName ?? "");
    setLast(me.data?.lastName ?? "");
    setEditing("name");
  };

  return (
    <div className="profile-head">
      <button className="avatar-button profile-avatar-button" onClick={() => setPicking(true)} title="Change your avatar" aria-label="Change your avatar">
        <PlayerAvatar name={h.username} passcode={h.avatarPasscode} size="lg" />
      </button>
      {picking && (
        <AvatarPicker name={h.username} current={h.avatarPasscode} scopes={[{ scope: "profile", label: "Everywhere (your profile)" }]}
                      note="Your profile avatar shows in the header and in every league where you haven't picked a different one."
                      onClose={() => setPicking(false)}
                      onSave={async (choice) => {
                        await apiPut("/me/avatar", choice ?? { cardId: null });
                        await refresh();
                        onChanged();
                      }} />
      )}
      <div className="profile-who">
        {editing === "username" ? (
          <form className="profile-edit" onSubmit={(e) => { e.preventDefault(); if (valid || username.trim() === h.username) void saveUsername(); }}>
            <UsernameField value={username} current={h.username} onChange={setUsername} onValid={setValid} />
            <div className="profile-edit-actions">
              <button className="primary sm" type="submit" disabled={busy || (!valid && username.trim() !== h.username)}>Save</button>
              <button className="ghost sm" type="button" onClick={() => { setEditing(null); setUsername(h.username); }}>Cancel</button>
            </div>
          </form>
        ) : (
          <h1>
            <button className="editable" onClick={() => { setUsername(h.username); setEditing("username"); }} title="Change your username">{h.username}</button>
            <span className="badge you">you</span>
          </h1>
        )}
        {editing === "name" ? (
          <form className="profile-edit" onSubmit={(e) => { e.preventDefault(); void save({ firstName: first, lastName: last }, "Name saved."); }}>
            <div className="profile-name-fields">
              <input value={first} maxLength={40} placeholder="First name" aria-label="First name" autoFocus autoComplete="given-name" onChange={(e) => setFirst(e.target.value)} />
              <input value={last} maxLength={40} placeholder="Last name" aria-label="Last name" autoComplete="family-name" onChange={(e) => setLast(e.target.value)} />
            </div>
            <span className="muted small">Only your friends see your first and last name. Leave both empty to remove it.</span>
            <div className="profile-edit-actions">
              <button className="primary sm" type="submit" disabled={busy}>Save</button>
              <button className="ghost sm" type="button" onClick={() => setEditing(null)}>Cancel</button>
            </div>
          </form>
        ) : (
          <p className="muted">
            <button className={`editable${h.realName ? " profile-real" : " editable-empty"}`} onClick={editName}
                    title="Your first and last name, for friends">{h.realName ?? "Add your name"}</button>
            {" · "}Playing since {since(h.memberSince)}
          </p>
        )}
      </div>
    </div>
  );
}

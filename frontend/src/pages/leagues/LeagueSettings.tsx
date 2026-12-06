import InfoTip from "../../components/InfoTip";
import { useState } from "react";
import { useNavigate } from "react-router-dom";
import { apiDelete, apiPatch, apiPost, apiPut, type MyPings, type NotificationEvent, type NotificationSettings, type Weekday } from "../../api/client";
import { useApi } from "../../hooks/useApi";
import { useLeague } from "./LeagueLayout";
import { useConfirm, useToast } from "../../components/Feedback";

// Every IANA zone the browser knows, e.g. "America/Chicago".
const ZONES: string[] = Intl.supportedValuesOf("timeZone");
const WEEKDAYS: Weekday[] = ["MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY"];
const dayLabel = (d: Weekday) => d.charAt(0) + d.slice(1).toLowerCase();
/** "00:00" → "12:00 AM", in the viewer's locale. */
const fmtTime = (hhmm: string) => {
  const [h, m] = hhmm.split(":").map(Number);
  return new Date(2000, 0, 1, h, m).toLocaleTimeString(undefined, { hour: "numeric", minute: "2-digit" });
};

export default function LeagueSettings() {
  const { league, reload } = useLeague();
  const [zone, setZone] = useState(league.timeZone);
  const [day, setDay] = useState<Weekday>(league.weekStartsOn);
  const [time, setTime] = useState(league.weekStartsAt);
  const [message, setMessage] = useState<{ ok: boolean; text: string } | null>(null);
  const toast = useToast();

  // Every member gets their own Discord pings; the league settings are the owner's (YGO-38: each
  // group is its own panel with its own save, so it's clear what a button saves).
  // A deleted league kept for its results is read-only for everyone, its owner included (YGO-103).
  if (league.myRole !== "OWNER" || league.archivedAt) {
    return (
      <>
        <h3>Settings</h3>
        <div className="settings-grid">
          <section className="panel">
            <h4>League schedule</h4>
            <p>
              Times are in <strong>{league.timeZone.replaceAll("_", " ")}</strong>; weeks start{" "}
              <strong>{dayLabel(league.weekStartsOn)}s at {fmtTime(league.weekStartsAt)}</strong>.
            </p>
            <p className="muted small">{league.archivedAt ? "This league was deleted, so nothing can be changed." : "Only the league owner can change these."}</p>
          </section>
          {!league.archivedAt && <section className="panel"><MyDiscordPings leagueId={league.id} /></section>}
        </div>
      </>
    );
  }

  const changed = zone !== league.timeZone || day !== league.weekStartsOn || time !== league.weekStartsAt;
  const save = async () => {
    setMessage(null);
    try {
      await apiPatch(`/leagues/${league.id}`, { timeZone: zone, weekStartsOn: day, weekStartsAt: time });
      reload();
      toast("Settings saved.");
    } catch (e) {
      setMessage({ ok: false, text: (e as Error).message });
    }
  };

  // Shown in the league's zone (the saved one), whatever the viewer's own zone is.
  const fmt = (iso: string) =>
    new Date(iso).toLocaleString(undefined, { timeZone: league.timeZone, weekday: "short", month: "short", day: "numeric", hour: "numeric", minute: "2-digit" });
  const now = new Date().toLocaleString(undefined, { timeZone: zone, weekday: "short", hour: "numeric", minute: "2-digit" });

  return (
    <>
      <h3>Settings</h3>
      <div className="settings-grid">
      <section className="panel">
      <h4>League schedule</h4>
      <h5>Time zone <InfoTip>Weeks, deadlines and draft times are in this zone.</InfoTip></h5>
      <select value={zone} onChange={(e) => setZone(e.target.value)} aria-label="League time zone">
        {(ZONES.includes(league.timeZone) ? ZONES : [league.timeZone, ...ZONES]).map((z) => (
          <option key={z} value={z}>{z.replaceAll("_", " ")}</option>
        ))}
      </select>
      <p className="muted small">It's currently {now} there.</p>

      <h5>Week starts <InfoTip>
        Each league week (weekly trade and free-agent limits, match deadlines, "this week's matchups") runs from this moment to
        the same moment a week later. Seasons lock in the week start when they begin, so changing it later won't reshuffle
        a running season.
      </InfoTip></h5>
      <select value={day} onChange={(e) => setDay(e.target.value as Weekday)} aria-label="Week starts on">
        {WEEKDAYS.map((d) => <option key={d} value={d}>{dayLabel(d)}</option>)}
      </select>{" "}
      at{" "}
      <input type="time" value={time} onChange={(e) => setTime(e.target.value)} aria-label="Week starts at" required />
      <p className="muted small">
        This week{changed ? " (as saved)" : ""}: {fmt(league.currentWeek.start)} → {fmt(league.currentWeek.end)}.
      </p>

      <div className="panel-foot">
        {changed && <span className="muted small">Unsaved changes</span>}
        <button className="primary" onClick={() => void save()} disabled={!changed || !time}>Save schedule</button>
      </div>
      {message && <p className={message.ok ? "good" : "bad"}>{message.text}</p>}
      </section>

      <section className="panel"><DiscordSettings leagueId={league.id} /></section>
      <section className="panel settings-wide"><MyDiscordPings leagueId={league.id} /></section>
      <section className="panel settings-wide"><DeleteLeague /></section>
      </div>
    </>
  );
}

// A member's own pings: their Discord user id (entered by hand; the same for all their leagues) and
// whether this league's "on the clock" messages should @mention them. Discord only pings by id, so
// a typed @name wouldn't work.
export function MyDiscordPings({ leagueId }: { leagueId: string }) {
  const base = `/leagues/${leagueId}/notifications/me`;
  const mine = useApi<MyPings>(base);
  const [id, setId] = useState<string | null>(null);   // null = not edited yet: show the saved id
  const [message, setMessage] = useState<{ ok: boolean; text: string } | null>(null);
  const toast = useToast();
  if (!mine.data) return mine.error ? <p className="bad">Couldn't load your Discord settings ({mine.error})</p> : null;
  const m = mine.data;
  const shown = id ?? m.discordUserId ?? "";

  const save = async (body: { discordUserId?: string; ping?: boolean }, done: string) => {
    setMessage(null);
    try {
      await apiPut(base, body);
      setId(null);
      toast(done);
    } catch (e) {
      setMessage({ ok: false, text: (e as Error).message });
    } finally {
      mine.reload();
    }
  };

  return (
    <>
      <h4>Your Discord pings <InfoTip>
        Your user ID is saved for all your leagues; you choose per league whether to be pinged.
      </InfoTip></h4>
      <p className="muted small">
        Get @mentioned in this league's Discord when you're on the clock.
        {!m.leaguePostsOnTheClock && " This league doesn't post \"on the clock\" messages yet, so there's nothing to ping you with."}
      </p>
      <details className="how-to">
        <summary>How do I find my Discord user ID?</summary>
        <ol>
          <li>In Discord, open User Settings → Advanced and turn on Developer Mode.</li>
          <li>Right-click your name (or tap and hold it) and choose Copy User ID.</li>
          <li>Paste it below.</li>
        </ol>
      </details>
      <p className="input-row">
        <input value={shown} onChange={(e) => setId(e.target.value)} inputMode="numeric" placeholder="e.g. 284104569123456789"
               aria-label="Your Discord user ID" />
        <button disabled={id === null || id.trim() === (m.discordUserId ?? "")}
                onClick={() => void save({ discordUserId: (id ?? "").trim() }, (id ?? "").trim() ? "Discord user ID saved." : "Discord user ID removed.")}>
          Save ID
        </button>
      </p>
      <label className="check">
        <input type="checkbox" checked={m.ping} disabled={!m.discordUserId}
               onChange={(e) => void save({ ping: e.target.checked }, e.target.checked ? "You'll be pinged in this league." : "No more pings in this league.")} />{" "}
        Ping me in this league when I'm on the clock {!m.discordUserId && <span className="muted">(save your Discord user ID first)</span>}
      </label>
      {message && <p className={message.ok ? "good" : "bad"}>{message.text}</p>}
    </>
  );
}

const EVENTS: { value: NotificationEvent; label: string; hint: string }[] = [
  { value: "DRAFT_PICKS", label: "Draft news", hint: "start and finish, every pick (auto-picks, skips, make-ups), undos, pauses, timer changes" },
  { value: "DRAFT_ON_THE_CLOCK", label: "On the clock", hint: "who's up next, with a countdown Discord shows in everyone's own time zone" },
  { value: "RESULTS", label: "Results", hint: "final match results (confirmed, auto-confirmed or entered by a commissioner) and disputes" },
  { value: "TRANSACTIONS", label: "Transactions", hint: "free-agent claims (and what was dropped) and completed trades; offers stay private" },
];

// The league's Discord webhook. The saved URL never comes back from the server (anyone holding it
// can post to the channel), so the box is for a new URL only; the hint shows which one is saved.
function DiscordSettings({ leagueId }: { leagueId: string }) {
  const base = `/leagues/${leagueId}/notifications`;
  const settings = useApi<NotificationSettings>(base);
  const [url, setUrl] = useState("");
  const [message, setMessage] = useState<{ ok: boolean; text: string } | null>(null);
  const [busy, setBusy] = useState(false);
  const confirm = useConfirm();
  const toast = useToast();
  if (!settings.data) return settings.error ? <p className="bad">Couldn't load notification settings ({settings.error})</p> : null;
  const s = settings.data;

  const act = async (change: () => Promise<unknown>, done: string) => {
    setBusy(true);
    setMessage(null);
    try {
      await change();
      toast(done);
      setUrl("");
    } catch (e) {
      setMessage({ ok: false, text: (e as Error).message });
    } finally {
      setBusy(false);
      settings.reload();
    }
  };
  const toggle = (event: NotificationEvent, on: boolean) => {
    const events = on ? [...s.events, event] : s.events.filter((e) => e !== event);
    void act(() => apiPut(base, { events }), "Saved.");
  };

  return (
    <>
      <h4>Discord channel {s.webhookSet ? <span className="pill accent">Connected</span> : <span className="pill">Not set up</span>}</h4>
      <p className="muted small">Post draft news, transactions and results to a channel in your server.</p>
      <details className="how-to">
        <summary>How do I get a webhook URL?</summary>
        <ol>
          <li>In Discord, open Server Settings → Integrations → Webhooks → New Webhook.</li>
          <li>Pick the channel to post in.</li>
          <li>Choose Copy Webhook URL and paste it below.</li>
        </ol>
      </details>
      {s.webhookSet && <p className="small">Webhook ending <code>{s.webhookHint}</code>.</p>}
      <p className="input-row">
        <input type="password" value={url} onChange={(e) => setUrl(e.target.value)} autoComplete="off"
               placeholder={s.webhookSet ? "Paste a new webhook URL to replace it" : "https://discord.com/api/webhooks/…"} aria-label="Discord webhook URL" />
        <button disabled={busy || !url.trim()}
                onClick={() => void act(() => apiPut(base, { webhookUrl: url.trim(), ...(s.webhookSet ? {} : { events: EVENTS.map((e) => e.value) }) }), "Webhook saved.")}>
          Save webhook
        </button>
      </p>
      {s.webhookSet && (
        <>
          <h5>What to post</h5>
          {EVENTS.map((e) => (
            <label key={e.value} className="check">
              <input type="checkbox" checked={s.events.includes(e.value)} disabled={busy} onChange={(ev) => toggle(e.value, ev.target.checked)} />{" "}
              {e.label} <span className="muted">({e.hint})</span>
            </label>
          ))}
          <p>
            <button disabled={busy} onClick={() => void act(() => apiPost(`${base}/test`), "Test message sent. Check the channel.")}>Send test message</button>{" "}
            <button className="link" disabled={busy}
                    onClick={async () => {
                      if (await confirm({ title: "Remove the webhook?", message: "Nothing will be posted to Discord until you add one again.", confirmLabel: "Remove webhook", danger: true })) {
                        void act(() => apiPut(base, { webhookUrl: "" }), "Webhook removed.");
                      }
                    }}>
              remove webhook
            </button>
          </p>
        </>
      )}
      {message && <p className={message.ok ? "good" : "bad"}>{message.text}</p>}
    </>
  );
}

// Deleting the league (YGO-103), the owner's call. Like a Gauntlet: with no result reported it's deleted outright;
// once one is, it's kept read-only for its members instead, under their Past leagues.
function DeleteLeague() {
  const { league } = useLeague();
  const confirm = useConfirm();
  const toast = useToast();
  const navigate = useNavigate();
  const others = league.members.filter((m) => !m.you && !m.placeholder).length;
  const seasons = league.seasons.length;
  const kept = !!league.keptOnDelete;

  const remove = async () => {
    if (!(await confirm({
      title: `Delete ${league.name}?`,
      message: kept
        ? <>A result has been reported, so the league is kept, read-only: nothing in it can be changed, its invite links stop
            working, and you{others > 0 && <> and its {others} other member{others === 1 ? "" : "s"}</>} can still open it under{" "}
            <strong>Past leagues</strong> to look back at its seasons. It can't be undone.</>
        : <>This deletes the league and everything in it{seasons === 1 && <>: its season, with its pool, draft and trades</>}
            {seasons > 1 && <>: {seasons} seasons, with their pools, drafts and trades</>}
            {others > 0 && <>, for its {others} other member{others === 1 ? "" : "s"} too</>}. It can't be undone.</>,
      confirmLabel: "Delete league", danger: true,
    }))) return;
    try {
      await apiDelete(`/leagues/${league.id}`);
      toast(kept ? `Deleted ${league.name}; it's kept under Past leagues` : `Deleted ${league.name}`, "good");
      navigate("/leagues");
    } catch (e) {
      toast((e as Error).message, "bad");
    }
  };

  return (
    <>
      <h4>Delete league</h4>
      <p className="muted small">
        {kept
          ? "A result has been reported, so deleting keeps the league read-only for its members instead of removing it."
          : "No result has been reported yet, so deleting removes the league and everything in it, for everyone."}
      </p>
      <div className="panel-foot">
        <button className="danger" onClick={() => void remove()}>Delete league…</button>
      </div>
    </>
  );
}

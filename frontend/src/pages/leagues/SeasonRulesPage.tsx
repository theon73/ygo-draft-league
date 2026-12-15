import { Link } from "react-router-dom";
import InfoTip from "../../components/InfoTip";
import { Fragment, useEffect, useState, type ReactNode } from "react";
import { apiPut, type BanListOption, type SeasonRules, type Tiebreaker } from "../../api/client";
import { useApi } from "../../hooks/useApi";
import { currentWeekNote } from "./currentWeek";
import { useLeague } from "./LeagueLayout";
import { useSeason } from "./SeasonLayout";
import { Loading } from "../../components/Feedback";
import Select from "../../components/Select";
import { numberOptions } from "../../components/selectOptions";
import { CURRENT_MASTER_RULE, MASTER_RULES } from "../../api/duel";

const dayLabel = (d: string) => d.charAt(0) + d.slice(1).toLowerCase();
// The same description the server gives (PlayoffService.shape), live while editing.
function playoffShape(direct: number, playIn: number): string {
  if (!direct || direct < 1) return "Set how many teams qualify directly.";
  const bracket = direct + playIn / 2;
  if (bracket < 2) return "The bracket needs at least two teams.";
  let size = 1;
  while (size < bracket) size *= 2;
  const byes = size - bracket;
  let s = direct === 1 ? "Seed 1 qualifies directly" : `Seeds 1-${direct} qualify directly`;
  if (playIn === 2) s += `; ${direct + 1} v ${direct + 2} play in for 1 spot`;
  if (playIn === 4) s += `; ${direct + 1}-${direct + 4} play in for 2 spots (the winner of ${direct + 1} v ${direct + 2} is in, its loser plays the winner of ${direct + 3} v ${direct + 4} for the last spot)`;
  s += `; ${bracket} in the bracket`;
  if (byes === 1) s += ", seed 1 has a bye";
  else if (byes > 1) s += `, seeds 1${byes === 2 ? " and 2" : `-${byes}`} have byes`;
  return s + ".";
}

/** Today's date (YYYY-MM-DD) in a time zone. */
const today = (zone: string) => new Intl.DateTimeFormat("en-CA", { timeZone: zone }).format(new Date());

const BEST_OF = numberOptions([1, 3, 5, 7, 9]);

const TIEBREAKERS: Record<Tiebreaker, string> = { GAME_DIFF: "Game difference", GAMES_WON: "Games won", HEAD_TO_HEAD: "Head-to-head" };

export type RulesSection = "competition" | "calendar" | "format" | "transactions" | "results" | "playoffs";

/**
 * The Rules tab, or (for the setup wizard, YGO-32) some of its sections: `sections` limits what's
 * shown, `saveLabel` renames the button and `onSaved` runs after a save. The form always saves the
 * whole rules, so the sections not shown keep their values.
 */
export default function SeasonRulesPage({ sections, saveLabel, onSaved: afterSave, extraFooter }: {
  sections?: RulesSection[]; saveLabel?: string; onSaved?: () => void; extraFooter?: ReactNode;
} = {}) {
  const { league } = useLeague();
  const { season } = useSeason();
  const base = `/leagues/${league.id}/seasons/${season.id}`;
  const rules = useApi<SeasonRules>(`${base}/rules`);
  const banLists = useApi<BanListOption[]>(`/leagues/${league.id}/ban-lists`);

  // The tab opens on a plain-language summary (YGO-33); commissioners open the form from it. The
  // setup wizard (sections given) goes straight to the form.
  const [editing, setEditing] = useState(false);

  if (rules.error) return <p className="bad">Couldn't load the rules ({rules.error})</p>;
  if (!rules.data) return <Loading />;
  if (!sections && !editing) return <RulesSummary rules={rules.data} onEdit={rules.data.canManage ? () => setEditing(true) : undefined} />;
  return <RulesForm key={rules.data.version ?? 0} rules={rules.data} banLists={banLists.data ?? []} base={base}
                    onSaved={() => { rules.reload(); afterSave?.(); if (!sections) setEditing(false); }} sections={sections}
                    saveLabel={saveLabel} extraFooter={extraFooter ?? (!sections && <button type="button" className="ghost" onClick={() => setEditing(false)}>Cancel</button>)} />;
}

function RulesForm({ rules, banLists, base, onSaved, sections, saveLabel, extraFooter }: {
  rules: SeasonRules; banLists: BanListOption[]; base: string; onSaved: () => void; sections?: RulesSection[]; saveLabel?: string;
  extraFooter?: ReactNode;
}) {
  const edit = rules.canManage;
  const show = (s: RulesSection) => !sections || sections.includes(s);
  const [startDate, setStartDate] = useState(rules.calendar.startDate ?? "");
  // A new season starts from sensible defaults (round-robin, each pair once, best of 3), so saving
  // the form gives a playable season; the format is only prefilled before the season starts.
  const [format, setFormat] = useState(rules.competition.format ?? (rules.started ? "" : "ROUND_ROBIN"));
  const [cycles, setCycles] = useState(rules.competition.roundRobinCycles?.toString() ?? (rules.started ? "" : "1"));
  const [bestOf, setBestOf] = useState(String(rules.competition.matchBestOf ?? rules.competition.bestOf));
  const [playAll, setPlayAll] = useState(rules.competition.playAllGames);
  // Only kept for formats with an explicit week count; a round-robin's weeks are derived.
  const [weeks, setWeeks] = useState(rules.calendar.weeksDerived ? "" : rules.calendar.regularWeeks?.toString() ?? "");
  const roundRobin = format === "ROUND_ROBIN";
  const [cutoff, setCutoff] = useState(rules.format.tcgCutoff ?? "");
  const [banList, setBanList] = useState(rules.format.banList?.revisionId.toString() ?? "");
  const [masterRule, setMasterRule] = useState(String(rules.format.masterRule ?? CURRENT_MASTER_RULE));   // YGO-192
  const [faPerWeek, setFaPerWeek] = useState(rules.transactions.freeAgencyPerWeek?.toString() ?? "");
  const [tradesPerWeek, setTradesPerWeek] = useState(rules.transactions.tradesPerWeek?.toString() ?? "");
  const [deadline, setDeadline] = useState(rules.transactions.tradeDeadlineWeek?.toString() ?? "");
  const [approval, setApproval] = useState(rules.transactions.commissionerApproval);
  const [confirmHours, setConfirmHours] = useState(String(rules.results.autoConfirmHours ?? rules.results.confirmHours));
  const [tiebreakers, setTiebreakers] = useState<Tiebreaker[]>(rules.results.tiebreakers);
  const po = rules.playoffs;
  const [poOn, setPoOn] = useState(po.enabled);
  const [direct, setDirect] = useState(po.directQualifiers?.toString() ?? "");
  const [playIn, setPlayIn] = useState(String(po.playInTeams ?? 0));
  // Best-ofs follow the regular season unless a box is ticked (then the input appears).
  const [poOwnBo, setPoOwnBo] = useState(po.bestOf !== null);
  const [poBo, setPoBo] = useState(String(po.bestOf ?? rules.competition.bestOf));
  const [piOwnBo, setPiOwnBo] = useState(po.playInBestOf !== null);
  const [piBo, setPiBo] = useState(String(po.playInBestOf ?? po.bestOf ?? rules.competition.bestOf));
  const [fromWeek, setFromWeek] = useState(rules.minEffectiveWeek.toString());
  // YGO-180: off weeks, each as the week it comes before (sorted; a week listed twice has two before it).
  const [offWeeks, setOffWeeks] = useState<number[]>(rules.calendar.offWeeks);
  const [offPick, setOffPick] = useState("");
  const [message, setMessage] = useState<{ ok: boolean; text: string } | null>(null);
  useEffect(() => setMessage(null), [startDate, weeks, offWeeks, cutoff, banList, masterRule, fromWeek, format, cycles, bestOf, playAll, faPerWeek, tradesPerWeek, deadline, approval, confirmHours, tiebreakers, poOn, direct, playIn, poOwnBo, poBo, piOwnBo, piBo]);

  const save = async () => {
    try {
      await apiPut(`${base}/rules`, {
        startDate: startDate || null,
        regularWeeks: !roundRobin && weeks ? Number(weeks) : null,
        competitionFormat: format || null,
        roundRobinCycles: roundRobin && cycles ? Number(cycles) : null,
        matchBestOf: Number(bestOf),
        playAllGames: playAll,
        // An empty cutoff means "today" (in the league's zone): every card released so far.
        // (Unless the cutoff isn't on screen, e.g. an earlier step of the setup wizard: then it stays unset.)
        tcgCutoff: cutoff || (show("format") ? today(rules.calendar.timeZone) : null),
        banListRevisionId: banList ? Number(banList) : null,
        masterRule: Number(masterRule),
        freeAgencyPerWeek: faPerWeek === "" ? null : Number(faPerWeek),
        tradesPerWeek: tradesPerWeek === "" ? null : Number(tradesPerWeek),
        tradeDeadlineWeek: deadline === "" ? null : Number(deadline),
        commissionerApproval: approval,
        autoConfirmHours: confirmHours === "" ? null : Number(confirmHours),
        tiebreakers,
        playoffsEnabled: poOn,
        playoffDirectQualifiers: direct ? Number(direct) : null,
        playInTeams: Number(playIn),
        playoffBestOf: poOn && poOwnBo ? Number(poBo) : null,
        playInBestOf: poOn && Number(playIn) > 0 && piOwnBo ? Number(piBo) : null,
        offWeeks,
        ...(rules.started && { effectiveFromWeek: Number(fromWeek) }),
      });
      onSaved();
    } catch (e) {
      setMessage({ ok: false, text: (e as Error).message });
    }
  };

  // Picking a list pins its newest revision. If the season is pinned to an older revision, keep
  // that as its own option so the form doesn't silently move it.
  const pinned = rules.format.banList;
  const pinnedIsOld = pinned && pinned.revisionId !== pinned.latestRevisionId;
  // The ban list comes first and sets the cutoff to its own date (YGO-144). A cutoff typed by hand stays: it only
  // follows the list while it's empty or still the previous list's date.
  const listDate = (revisionId: string) => banLists.find((b) => String(b.latestRevisionId) === revisionId)?.effectiveDate ?? null;
  const chooseBanList = (revisionId: string) => {
    const previous = listDate(banList);
    const next = listDate(revisionId);
    if (next && (!cutoff || cutoff === previous)) setCutoff(next);
    setBanList(revisionId);
  };
  const fmtWeek = (iso: string) =>
    new Date(iso).toLocaleString(undefined, { timeZone: rules.calendar.timeZone, weekday: "short", month: "short", day: "numeric", hour: "numeric", minute: "2-digit" });

  return (
    <>
      {rules.started && (
        <p className="muted">
          The league has started: changes take effect from a week you choose (never earlier than week {rules.minEffectiveWeek}). The
          calendar can still change from this week on: off weeks, the league's length and, until week 1 begins, the start date.
        </p>
      )}

      {show("competition") && (<>
      <h4>Competition</h4>
      <div className="form-grid">
        <label><span className="label-text">Format <InfoTip>
          Round-robin: every pair of players meets the chosen number of times, one round per week. The rounds follow the player
          list until the league starts. Swiss, weekly head-to-head and ladder formats come later.
        </InfoTip></span>
          <Select value={format} onChange={setFormat} disabled={!edit || rules.started}
                  options={[{ value: "", label: "Not chosen" }, { value: "ROUND_ROBIN", label: "Round-robin" }]} />
        </label>
        {roundRobin && (
          <label>Each pair plays
            <span>
              {/* YGO-180: the league can get longer or shorter mid-league; weeks that have begun or have results stay. */}
              <input type="number" className="narrow-num" min={1} max={10} value={cycles} onChange={(e) => setCycles(e.target.value)}
                     disabled={!edit || rules.calendar.lengthFixed} /> time{cycles === "1" ? "" : "s"}
            </span>
          </label>
        )}
        <label>Matches are best of
          {/* Unlike the format, this can change mid-season (from the week you choose below). */}
          <Select className="compact" value={bestOf} onChange={setBestOf} disabled={!edit} options={BEST_OF} />
        </label>
      </div>
      {/* YGO-175: every game is played and counts (3-0 is not 2-0), regular season only; also mid-season. */}
      <label className="check">
        <input type="checkbox" checked={playAll} onChange={(e) => setPlayAll(e.target.checked)} disabled={!edit} />{" "}
        Play every game <InfoTip>Matches go the full {bestOf} games even once someone has a majority, so 3–0 and 2–1 are
        different results and game difference counts them all. Playoff matches still stop at a majority.</InfoTip>
      </label>
      {rules.competition.format === "ROUND_ROBIN" && rules.competition.rounds !== null && (
        <p className="muted">
          {rules.competition.players < 2
            ? "Add at least two players on the Players tab to lay out the rounds."
            : `${rules.competition.players} players: ${rules.competition.rounds} rounds, one per week, so ${rules.competition.matchesPerPlayer} matches each` +
              (rules.competition.byes ? "; with an odd number, one player has a bye each round." : ".")}
        </p>
      )}

      </>)}
      {show("calendar") && (<>
      <h4>Calendar</h4>
      <div className="form-grid">
        <label><span className="label-text">Start date <InfoTip>
          Week 1 begins at the first week start on or after this date. Weeks start {dayLabel(rules.calendar.weekStartsOn)} {rules.calendar.weekStartsAt}
          {" "}({rules.calendar.timeZone.replaceAll("_", " ")}){rules.calendar.weekStartLocked ? ", locked in when the league began." : ", from the league settings; that's locked in when the league begins."}
        </InfoTip></span>
          <input type="date" value={startDate} onChange={(e) => setStartDate(e.target.value)} disabled={!edit || rules.calendar.startDateFixed} />
        </label>
        {roundRobin ? (
          <label>Regular-season weeks
            <span className="derived">{weekCountFor(rules, roundRobin, cycles, weeks) || "—"} (from the round-robin)</span>
          </label>
        ) : (
          <label>Regular-season weeks
            <input type="number" min={1} max={52} value={weeks} onChange={(e) => setWeeks(e.target.value)} disabled={!edit || rules.calendar.lengthFixed} />
          </label>
        )}
      </div>
      <OffWeeksEditor offWeeks={offWeeks} setOffWeeks={setOffWeeks} pick={offPick} setPick={setOffPick} edit={edit && !rules.calendar.lengthFixed}
                      weekCount={weekCountFor(rules, roundRobin, cycles, weeks)} rules={rules} />
      {rules.weeks.length > 0 && (
        <details>
          <summary>
            {rules.weeks.length} weeks: {fmtWeek(rules.weeks[0].start)} → {fmtWeek(rules.weeks[rules.weeks.length - 1].end)}
            {rules.offWeekNow ? " · now an off week" : rules.currentWeek !== null && rules.currentWeek > 0 && rules.currentWeek <= rules.weeks.length && ` · now week ${rules.currentWeek}`}
          </summary>
          <ol className="weeks">
            {rules.weeks.map((w) => (<Fragment key={w.number}>
              {rules.offWeeks.filter((o) => o.beforeWeek === w.number).map((o) => (
                <li key={o.start} className="off">Off week: {fmtWeek(o.start)} → {fmtWeek(o.end)}</li>
              ))}
              <li value={w.number} className={w.number === rules.currentWeek && !rules.offWeekNow ? "current" : undefined}>
                {fmtWeek(w.start)} → {fmtWeek(w.end)}
              </li>
            </Fragment>))}
          </ol>
        </details>
      )}

      </>)}
      {show("format") && (<>
      <h4>Format</h4>
      <div className="form-grid">
        <label><span className="label-text">Ban list <InfoTip>The league keeps the exact revision you pick, even if the list is updated later.</InfoTip></span>
          <Select value={banList} onChange={chooseBanList} disabled={!edit} options={[
            { value: "", label: "None" },
            ...(pinnedIsOld && pinned ? [{ value: String(pinned.revisionId), label: pinned.name, hint: `revision ${pinned.revision}, current` }] : []),
            ...banLists.map((b) => ({
              value: String(b.latestRevisionId), label: b.name,
              hint: `${b.official ? "official" : "league list"}, revision ${b.latestRevision}`,
            })),
          ]} />
        </label>
        <label><span className="label-text">TCG cutoff <InfoTip>
          Cards released in the TCG on or before the cutoff make up the dated pool; add exceptions on top of it on the Pool tab.
          Picking a ban list sets it to the list's date; change it for a different cutoff. Left empty, it's set to today when you save.
        </InfoTip></span>
          <input type="date" value={cutoff} onChange={(e) => setCutoff(e.target.value)} disabled={!edit} />
        </label>
        <label><span className="label-text">Master Rule <InfoTip>
          The game rules the league's matches are played under on the site. Pick the one of the format's time: Master Rule 3
          for a 2014 to 2017 format, before Link Monsters.
        </InfoTip></span>
          <Select value={masterRule} onChange={setMasterRule} disabled={!edit}
            options={MASTER_RULES.map((r) => ({ value: String(r.value), label: r.label, hint: r.hint }))} />
        </label>
      </div>
      {pinnedIsOld && pinned && (
        <p className="muted small">A newer revision of {pinned.name} (revision {pinned.latestRevision}) exists; pick it from the list to switch.</p>
      )}
      {(() => {
        // The chosen official list, and this format, on the Cards page (YGO-38). League lists aren't public there.
        const chosen = banLists.find((b) => String(b.latestRevisionId) === banList && b.official) ?? null;
        const preview = new URLSearchParams();
        if (cutoff) preview.set("cutoff", cutoff);
        if (chosen) preview.set("banList", String(chosen.listId));
        return (chosen || cutoff) && (
          <p className="small format-links">
            {chosen && <><Link to={`/cards/banlists/${chosen.listId}`}>See {chosen.name}</Link> · </>}
            <Link to={`/cards?${preview.toString()}`}>Preview this format's cards</Link>
          </p>
        );
      })()}

      </>)}
      {show("transactions") && (<>
      <h4>Transactions <InfoTip>
        Limits reset when each week starts; the time between the draft and week 1 counts as week 1. This week's claims and trades
        can themselves be traded.
      </InfoTip></h4>
      <div className="form-grid">
        <label><span className="label-text">Free-agent claims per week <InfoTip>
          A claim picks up a free agent and drops a card from the roster, so rosters keep their size. Blank means unlimited; 0 turns claims off.
        </InfoTip></span>
          <input type="number" min={0} max={50} value={faPerWeek} onChange={(e) => setFaPerWeek(e.target.value)} disabled={!edit}
                 placeholder="Unlimited" />
        </label>
        <label><span className="label-text">Trades per week <InfoTip>
          A trade counts for both players, and must be even: the same number of cards each way. Blank means unlimited.
        </InfoTip></span>
          <input type="number" min={0} max={50} value={tradesPerWeek} onChange={(e) => setTradesPerWeek(e.target.value)} disabled={!edit}
                 placeholder="Unlimited" />
        </label>
        <label>Trade deadline (last week)
          <input type="number" min={0} max={52} value={deadline} onChange={(e) => setDeadline(e.target.value)} disabled={!edit} placeholder="None" />
        </label>
      </div>
      <label className="check">
        <input type="checkbox" checked={approval} onChange={(e) => setApproval(e.target.checked)} disabled={!edit} />{" "}
        Commissioners approve accepted trades
      </label>

      </>)}
      {show("results") && (<>
      <h4>Results and standings</h4>
      <div className="form-grid">
        <label><span className="label-text">Unanswered reports confirm after (hours) <InfoTip>
          Either player reports a match and the other confirms it; a report nobody answers becomes final after this delay.
        </InfoTip></span>
          <input type="number" min={1} max={336} value={confirmHours} onChange={(e) => setConfirmHours(e.target.value)} disabled={!edit}
                 placeholder="48" />
        </label>
      </div>
      <p>Standings rank by wins, then:</p>
      <ol className="tiebreakers">
        {tiebreakers.map((t, i) => (
          <li key={t}>
            <span className="tiebreaker-name">{TIEBREAKERS[t]}</span>
            {edit && (
              <span className="tiebreaker-moves">
                <button type="button" aria-label={`Move ${TIEBREAKERS[t]} up`} disabled={i === 0}
                        onClick={() => setTiebreakers((x) => { const y = [...x]; [y[i - 1], y[i]] = [y[i], y[i - 1]]; return y; })}>↑</button>
                <button type="button" aria-label={`Move ${TIEBREAKERS[t]} down`} disabled={i === tiebreakers.length - 1}
                        onClick={() => setTiebreakers((x) => { const y = [...x]; [y[i], y[i + 1]] = [y[i + 1], y[i]]; return y; })}>↓</button>
              </span>
            )}
          </li>
        ))}
      </ol>

      </>)}
      {show("playoffs") && (<>
      <h4>Playoffs</h4>
      {rules.playoffsStarted && <p className="muted">The playoffs have started, so these settings are fixed.</p>}
      <label className="check">
        <input type="checkbox" checked={poOn} onChange={(e) => setPoOn(e.target.checked)} disabled={!edit || rules.playoffsStarted} /> This league has playoffs
        <InfoTip>Without playoffs, the regular-season standings decide the champion.</InfoTip>
      </label>
      {poOn && (
        <>
          <div className="form-grid">
            <label>Teams that qualify directly
              <input type="number" min={1} max={64} value={direct} onChange={(e) => setDirect(e.target.value)} disabled={!edit || rules.playoffsStarted} />
            </label>
            <label>Play-in
              <Select value={playIn} onChange={setPlayIn} disabled={!edit || rules.playoffsStarted} options={[
                { value: "0", label: "None" },
                { value: "2", label: "2 teams: one match for one spot" },
                { value: "4", label: "4 teams: two spots" },
              ]} />
            </label>
          </div>
          <p className="muted">{playoffShape(Number(direct), Number(playIn))}</p>
          <label className="check">
            <input type="checkbox" checked={poOwnBo} onChange={(e) => setPoOwnBo(e.target.checked)} disabled={!edit || rules.playoffsStarted} /> Playoff matches use a different best-of
            {!poOwnBo && <span className="muted"> (now best of {rules.competition.bestOf}, like the regular season)</span>}
          </label>
          {poOwnBo && (
            <label className="inline-label indent">Playoff matches are best of{" "}
              <Select className="compact" value={poBo} onChange={setPoBo} disabled={!edit || rules.playoffsStarted} options={BEST_OF} />
            </label>
          )}
          {Number(playIn) > 0 && (
            <>
              <label className="check">
                <input type="checkbox" checked={piOwnBo} onChange={(e) => setPiOwnBo(e.target.checked)} disabled={!edit || rules.playoffsStarted} /> Play-in matches use a different best-of
                {!piOwnBo && <span className="muted"> (now the same as the playoffs)</span>}
              </label>
              {piOwnBo && (
                <label className="inline-label indent">Play-in matches are best of{" "}
                  <Select className="compact" value={piBo} onChange={setPiBo} disabled={!edit || rules.playoffsStarted} options={BEST_OF} />
                </label>
              )}
            </>
          )}
        </>
      )}

      </>)}
      {edit && (
        // On the Rules tab the save bar stays in view at the bottom of the screen while editing.
        <p className={sections ? "form-actions" : "save-bar"}>
          {rules.started && (
            <label className="inline-label">Takes effect from week{" "}
              <input type="number" className="narrow-num" min={rules.minEffectiveWeek} value={fromWeek} onChange={(e) => setFromWeek(e.target.value)} />
            </label>
          )}{" "}
          {rules.started && <span className="muted">{currentWeekNote(rules.currentWeek, rules.calendar.regularWeeks)}</span>}{" "}
          {extraFooter}
          <button className="primary" onClick={() => void save()}>{saveLabel ?? "Save rules"}</button>
        </p>
      )}
      {message && <p className={message.ok ? "good" : "bad"}>{message.text}</p>}

      {!sections && rules.history.length > 0 && (
        <details>
          <summary>History ({rules.history.length} version{rules.history.length === 1 ? "" : "s"})</summary>
          <ul>
            {rules.history.map((h) => (
              <li key={h.version}>
                Version {h.version}, in effect from {h.effectiveFromWeek === 0 ? "the start" : `week ${h.effectiveFromWeek}`}: {h.by ?? "system"},{" "}
                {new Date(h.at).toLocaleString()}
              </li>
            ))}
          </ul>
        </details>
      )}
    </>
  );
}

// ---- Off weeks (YGO-180) -------------------------------------------------------------------

/** The league's week count as the form stands: a round-robin's follows its cycles, others the number typed. */
function weekCountFor(rules: SeasonRules, roundRobin: boolean, cycles: string, weeks: string): number {
  if (!roundRobin) return Number(weeks) || 0;
  const saved = rules.competition.roundRobinCycles;
  const rounds = rules.competition.rounds;
  if (!saved || !rounds || !Number(cycles)) return rules.calendar.regularWeeks ?? 0;
  return (rounds / saved) * Number(cycles);
}

/**
 * Off weeks: weeks without matches, between two weeks of matches. Each is chosen as the week it comes before, so
 * week numbers keep counting rounds. Once the league has started, ones already past stay (the server refuses
 * changing the past); this week can become one, which moves its matches to the next week.
 */
function OffWeeksEditor({ offWeeks, setOffWeeks, pick, setPick, edit, weekCount, rules }: {
  offWeeks: number[]; setOffWeeks: (w: number[]) => void; pick: string; setPick: (p: string) => void; edit: boolean; weekCount: number;
  rules: SeasonRules;
}) {
  const now = Date.now();
  const saved = rules.offWeeks;
  // The nth off week before a given week, among the saved ones: its dates, to label it and to tell if it's past.
  const datesOf = (week: number, nth: number) => saved.filter((o) => o.beforeWeek === week)[nth];
  // Once started, off weeks go before this week at the earliest (in week 0, before week 2: week 1 can't be preceded by one).
  const earliest = Math.max(2, rules.started && rules.currentWeek ? rules.currentWeek : 2);
  const options = Array.from({ length: Math.max(0, weekCount - earliest + 1) }, (_, i) => earliest + i);
  const zone = rules.calendar.timeZone;
  const fmt = (iso: string) => new Date(iso).toLocaleDateString(undefined, { timeZone: zone, month: "short", day: "numeric" });
  const seen: Record<number, number> = {};
  return (
    <div className="off-weeks">
      <span className="label-text">Off weeks <InfoTip>
        Weeks without matches, such as holidays. An off week has no number: week numbers count rounds of matches, so the weeks
        after it move back a week. Claims and trades made in an off week count towards the week after it.
      </InfoTip></span>
      {offWeeks.length === 0 && <span className="muted small">None</span>}
      <span className="chip-group">
        {offWeeks.map((w, i) => {
          const nth = (seen[w] = (seen[w] ?? -1) + 1);
          const d = datesOf(w, nth);
          const past = !!d && new Date(d.end).getTime() <= now;
          return (
            <span key={`${w}-${i}`} className="chip-removable">
              Before week {w}{d && <span className="muted"> · {fmt(d.start)}</span>}
              {edit && !past && (
                <button type="button" className="ghost sm" aria-label={`Remove the off week before week ${w}`}
                        onClick={() => setOffWeeks(offWeeks.filter((_, j) => j !== i))}>✕</button>
              )}
            </span>
          );
        })}
      </span>
      {edit && options.length > 0 && (
        <span className="off-weeks-add">
          <Select className="compact" value={pick} onChange={setPick} placeholder="Before week…"
                  options={options.map((w) => ({ value: String(w), label: `Before week ${w}` }))} />
          <button type="button" className="sm" disabled={!pick}
                  onClick={() => { setOffWeeks([...offWeeks, Number(pick)].sort((a, b) => a - b)); setPick(""); }}>Add</button>
        </span>
      )}
    </div>
  );
}

// ---- The summary (YGO-33) ------------------------------------------------------------------

const fmtShort = (iso: string, zone: string) => new Date(iso).toLocaleDateString(undefined, { timeZone: zone, month: "short", day: "numeric" });
const fmtDay = (iso: string) => new Date(`${iso}T12:00:00`).toLocaleDateString(undefined, { weekday: "short", month: "short", day: "numeric", year: "numeric" });
const times = (n: number) => (n === 1 ? "once" : n === 2 ? "twice" : `${n} times`);
const perWeek = (n: number | null, what: string) => (n === null ? `unlimited ${what}` : n === 0 ? `no ${what}` : `${n} ${what.replace(/s$/, n === 1 ? "" : "s")}`);

/** The season's rules in plain words, a card per section. */
function RulesSummary({ rules: r, onEdit }: { rules: SeasonRules; onEdit?: () => void }) {
  const c = r.competition;
  const t = r.transactions;
  const po = r.playoffs;
  const card = (title: string, lines: ReactNode[]) => (
    <section className="rule-card">
      <h5>{title}</h5>
      <ul>{lines.filter(Boolean).map((l, i) => <li key={i}>{l}</li>)}</ul>
    </section>
  );
  return (
    <>
      <div className="section-head">
        <h4>The rules</h4>
        {r.version === null && <span className="muted small">Not set yet</span>}
        {onEdit && <button className="primary sm push-right" onClick={onEdit}>Edit rules</button>}
      </div>
      {r.started && onEdit && <p className="muted small">The league has started: changes take effect from a week you choose. The format is fixed; off weeks and the league's length can still change from this week on.</p>}
      <div className="rule-cards">
        {card("Matches", [
          c.format === "ROUND_ROBIN" ? <>Round-robin: each pair of players meets <strong>{times(c.roundRobinCycles ?? 1)}</strong></> : "Format not chosen yet",
          c.playAllGames ? <>Matches are <strong>{c.bestOf} games, all played</strong></> : <>Matches are <strong>best of {c.bestOf}</strong></>,
          c.format === "ROUND_ROBIN" && c.rounds !== null && c.players >= 2 && `${c.players} players: ${c.rounds} rounds, ${c.matchesPerPlayer} matches each${c.byes ? " (one bye a round)" : ""}`,
        ])}
        {card("Calendar", [
          r.calendar.startDate ? <>Starts <strong>{fmtDay(r.calendar.startDate)}</strong></> : "No start date yet",
          r.weeks.length > 0 && `${r.weeks.length} weeks, one round a week`,
          // YGO-180: off weeks have no number; each is named by its dates and the week it comes before.
          r.offWeeks.length > 0 && <>Off week{r.offWeeks.length === 1 ? "" : "s"}: {r.offWeeks.map((o) => `${fmtShort(o.start, r.calendar.timeZone)} (before week ${o.beforeWeek})`).join(", ")}</>,
          `Weeks start ${r.calendar.weekStartsOn.charAt(0) + r.calendar.weekStartsOn.slice(1).toLowerCase()} ${r.calendar.weekStartsAt} (${r.calendar.timeZone.replaceAll("_", " ")})`,
        ])}
        {card("Cards", [
          r.format.banList
            ? <>Ban list: <strong>{r.format.banList.official
                ? <Link to={`/cards/banlists/${r.format.banList.listId}`}>{r.format.banList.name}</Link>
                : r.format.banList.name}</strong></>
            : "No ban list: up to 3 copies of anything",
          r.format.tcgCutoff ? <>Released in the TCG by <strong>{fmtDay(r.format.tcgCutoff)}</strong></> : "No cutoff yet",
          <>Matches on the site play <strong>Master Rule {r.format.masterRule ?? CURRENT_MASTER_RULE}</strong></>,
          "One owner per card; house rules per card are on the Pool tab",
        ])}
        {card("Trades and free agents", [
          <>Each week: <strong>{perWeek(t.freeAgencyPerWeek, "claims")}</strong> and <strong>{perWeek(t.tradesPerWeek, "trades")}</strong></>,
          t.tradeDeadlineWeek !== null ? `Trade deadline: the end of week ${t.tradeDeadlineWeek}` : "No trade deadline",
          t.commissionerApproval ? "Accepted trades need a commissioner's approval" : "Accepted trades go through right away",
          "Trades are even: the same number of cards each way",
        ])}
        {card("Results and standings", [
          `Either player reports, the other confirms; unanswered reports confirm after ${r.results.confirmHours} hours`,
          <>Ranked by wins, then {r.results.tiebreakers.map((x) => TIEBREAKERS[x].toLowerCase()).join(", then ")}</>,
        ])}
        {card("Playoffs", po.enabled ? [
          playoffShape(po.directQualifiers ?? 0, po.playInTeams ?? 0),
          `Playoff matches are best of ${po.bestOf ?? c.bestOf}${(po.playInTeams ?? 0) > 0 ? `; the play-in, best of ${po.playInBestOf ?? po.bestOf ?? c.bestOf}` : ""}`,
        ] : ["No playoffs: the regular-season standings decide the champion"])}
      </div>
      {r.history.length > 0 && (
        <details className="rules-history-summary">
          <summary>History ({r.history.length} version{r.history.length === 1 ? "" : "s"})</summary>
          <ul>
            {r.history.map((h) => (
              <li key={h.version}>
                Version {h.version}, in effect from {h.effectiveFromWeek === 0 ? "the start" : `week ${h.effectiveFromWeek}`}: {h.by ?? "system"},{" "}
                {new Date(h.at).toLocaleString()}
              </li>
            ))}
          </ul>
        </details>
      )}
    </>
  );
}

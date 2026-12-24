import { useState } from "react";
import { Link, useNavigate, useParams } from "react-router-dom";
import type { Roster } from "../../api/client";
import { deckApi } from "../../api/decks";
import { NameDialog } from "../decks/DeckDialogs";
import TeamAvatarPicker, { avatarScopes } from "./TeamAvatar";
import PlayerAvatar from "../../components/PlayerAvatar";
import { useLeague } from "./LeagueLayout";
import { useSeason } from "./SeasonLayout";
import PoolGrid from "./PoolGrid";
import { countsLine, GroupToggle, GROUPS, playable, RosterNav, useCollapsedGroups, useRosters } from "./RostersPage";
import { Loading } from "../../components/Feedback";
import { downloadFile } from "../../api/download";

// One player's roster with card art, grouped by deck. Under each card: how many copies they may
// play (the league's copy limit, or the ban list's), and the pick or claim it came from.
export default function RosterPage() {
  const { memberId = "" } = useParams();
  const rosters = useRosters();
  const groups = useCollapsedGroups();

  if (rosters.error) return <p className="bad">Couldn't load the rosters ({rosters.error})</p>;
  if (!rosters.data) return <Loading />;
  const roster = rosters.data.players.find((p) => p.memberId === memberId);

  return (
    <>
      {roster ? <RosterHeader roster={roster} onChanged={rosters.reload} /> : <h4>Roster</h4>}
      <RosterNav rosters={rosters.data} current={roster?.memberId} />
      {!roster ? (
        <p>That player isn't playing in this league. <Link to="..">All rosters</Link></p>
      ) : (
        <>
          {roster.cards.length === 0 && <p className="muted">No cards yet.</p>}
          {GROUPS.map(({ group, label }) => {
            const entries = roster.cards.filter((c) => c.group === group);
            if (entries.length === 0) return null;
            const byCard = new Map(entries.map((e) => [e.card.cardId, e]));
            return (
              <section key={group}>
                <GroupToggle as="h5" label={label} count={`(${entries.length})`} open={!groups.isCollapsed(group)} onToggle={() => groups.toggle(group)} />
                {!groups.isCollapsed(group) && <PoolGrid
                  cards={entries.map((e) => e.card)}
                  hideOwner
                  action={(c) => {
                    const n = playable(c);
                    const entry = byCard.get(c.cardId);
                    return (
                      <span className="muted">
                        {n === 0 ? "Can't be played" : `Play up to ${n}`}
                        {entry?.source === "DRAFT" && entry.draftPick != null && ` · pick ${entry.draftPick}`}
                        {entry?.source === "FREE_AGENCY" && ` · claimed ${entry.acquiredWeek === 0 ? "before week 1" : `week ${entry.acquiredWeek}`}`}
                        {entry?.source === "TRADE" && ` · traded ${entry.acquiredWeek === 0 ? "before week 1" : `week ${entry.acquiredWeek}`}`}
                      </span>
                    );
                  }}
                />}
              </section>
            );
          })}
        </>
      )}
    </>
  );
}

// The player's avatar, name, team and counts, with "Change avatar" for whoever may set it: the player
// (for this season or as their default), a commissioner for a placeholder this season, or the
// league owner for a placeholder's default (YGO-30).
function RosterHeader({ roster, onChanged }: { roster: Roster; onChanged: () => void }) {
  const { league } = useLeague();
  const { season, openChat } = useSeason();
  const [picking, setPicking] = useState(false);
  const [naming, setNaming] = useState(false);
  const navigate = useNavigate();
  // Roughly when trading is open (the Messages page knows about the deadline and says so).
  const tradingOpen = season.status === "ACTIVE" && !season.playoffsStarted;
  const scopes = avatarScopes(league, season, roster.you, roster.placeholder);

  return (
    <div className="roster-header">
      <PlayerAvatar name={roster.displayName} passcode={roster.avatar} size="lg" />
      <div className="roster-header-text">
        <h4>{roster.displayName}{roster.you && <span className="badge you">you</span>}</h4>
        <p className="muted">
          {roster.teamName && <><strong className="team-name">{roster.teamName}</strong> · </>}
          {countsLine(roster)}
        </p>
      </div>
      {/* Trades are made in Messages (YGO-35); this is the way in from the cards you want. */}
      {season.youPlay && !roster.you && (
        <button className="sm" onClick={() => openChat({ with: roster.memberId, as: "", propose: tradingOpen })}>
          {tradingOpen ? "Propose a trade" : `Message ${roster.displayName}`}
        </button>
      )}
      {/* YGO-133: a deck built for this season, searching your roster and the free agents. */}
      {roster.you && (
        <button className="sm" onClick={() => setNaming(true)} title="A deck built for this league: your roster and the free agents in the search, checked against the league's rules">
          New deck from my roster
        </button>
      )}
      {naming && (
        <NameDialog title="New deck from my roster" label="Deck name" saveLabel="Create" initial={`${roster.teamName ?? roster.displayName} - ${league.name}`}
                    onClose={() => setNaming(false)}
                    onSave={async (name) => {
                      const d = await deckApi.create(name, null, { leagueId: league.id, seasonId: season.id });
                      navigate(`/decks/${d.id}`);
                    }} />
      )}
      {/* YGO-173, YGO-179: what the player may play as a deck file, to build with in Dueling Nexus (yours, or to scout an opponent's). */}
      <button className="sm" title="Every card this player may play, at its copy limit, and the shared cards: for Dueling Nexus, YGOPro and EDOPro"
              onClick={() => downloadFile(`/api/leagues/${league.id}/seasons/${season.id}/rosters/${roster.memberId}/ydk`)}>
        Download .ydk
      </button>
      {scopes.length > 0 && <button className="sm" onClick={() => setPicking(true)}>{roster.avatar ? "Change avatar" : "Choose an avatar"}</button>}
      {picking && (
        <TeamAvatarPicker memberId={roster.memberId} name={roster.displayName} current={roster.avatar} scopes={scopes}
                          onClose={() => setPicking(false)} onChanged={onChanged} />
      )}
    </div>
  );
}

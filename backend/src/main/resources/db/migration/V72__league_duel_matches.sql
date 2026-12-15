-- YGO-192: league matches played on the site, and replaying a game both players agree to void.

-- The league match a duel match plays (null for Player Duels and Gauntlet duels). At most one unfinished one per
-- league match, so both players always land in the same match.
alter table duel_match add column season_match_id bigint references season_match (id) on delete set null;
create unique index duel_match_one_live_per_league_match on duel_match (season_match_id)
    where season_match_id is not null and status in ('OPEN', 'DECIDING', 'PLAYING');

-- A player's request to replay a game (the one being played, or the last one): {"by": 0|1, "duel": uuid}. Cleared
-- when answered or when another game starts.
alter table duel_match add column replay_request jsonb;

-- A game both players agreed to replay: it doesn't count. Existing games all counted.
alter table player_duel add column replayed boolean not null default false;

-- The site match a result was recorded from (null for results reported by hand or entered by a commissioner).
alter table match_report add column duel_match_id bigint references duel_match (id) on delete set null;

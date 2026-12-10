-- Gauntlet duels played in the app (YGO-149). A Player Duel match (V64) can belong to a Gauntlet: a challenge from one
-- of its players to another, both playing their Gauntlet decks. Each game it plays is recorded as a Gauntlet result
-- at once (a one-game sitting, confirmed), so nobody reports anything.

-- The Gauntlet a match is played in; null for a Player Duel between any two users.
alter table duel_match add column gauntlet_id bigint references gauntlet (id);
-- The match a rematch was asked from ("Play again"), so both players find the same one.
alter table duel_match add column rematch_of bigint references duel_match (id) on delete set null;
create index duel_match_rematch on duel_match (rematch_of) where rematch_of is not null;
-- Games in progress, for the sweep that records the ones that ended while nobody was looking.
create index duel_match_playing on duel_match (updated_at) where status = 'PLAYING';

-- A result played in the app: the match it came from, and its game (null for games given up by a forfeit).
alter table gauntlet_match add column duel_match_id bigint references duel_match (id) on delete set null;
alter table gauntlet_match add column duel_id uuid unique;
-- Won without being played out: the opponent left the duel, or forfeited the match. It counts for standings and the
-- ladder (no dodging a loss), but not for card stats, where nothing was really played.
alter table gauntlet_match add column walkover boolean not null default false;

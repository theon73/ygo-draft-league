-- Old matches close on their own (YGO-205): a lobby or challenge nobody accepted closes after a day (CANCELLED), a
-- match with no game for 7 days closes between games (FINISHED, no winner). League matches never do. Null for every
-- match closed any other way, and for all matches from before.
alter table duel_match add column expired_at timestamptz;

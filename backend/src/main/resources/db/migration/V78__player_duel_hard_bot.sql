-- A duel against the hard bot (YGO-263), so duel lists and replays can say so (YGO-269). Duels from before this read as
-- the normal bot: the league app didn't keep the choice (the duel service's spec did).
alter table player_duel add column hard_bot boolean not null default false;

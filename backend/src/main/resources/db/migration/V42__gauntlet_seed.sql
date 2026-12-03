-- A Gauntlet's own random seed (YGO-72), for draws every player shares: the starter tier of a fair Gauntlet.
-- Gauntlets created before it have none; they don't use fair starters (the setting reads as off for them).
alter table gauntlet add column seed bigint;

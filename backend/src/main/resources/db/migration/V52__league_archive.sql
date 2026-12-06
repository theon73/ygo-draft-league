-- Deleting a league (YGO-103). Like Gauntlets (YGO-80/96): a league where no match result was ever reported is
-- deleted outright; one with results is archived instead: kept, read-only, for its members. Null = not archived,
-- so every existing league stays as it is.
alter table league add column archived_at timestamptz;

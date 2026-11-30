-- Gauntlet card ratings made on the rating page (YGO-46). The committed CSVs under
-- gauntlet/ratings/ are the source; a row here is a site admin's review of one card in one ratings
-- file (rating_set is the file's name without .csv) and overrides that file's tier. Exporting the
-- file writes these back, so they can be committed; rows that the file then already says are
-- dropped at startup.
create table gauntlet_card_rating (
    rating_set text        not null,
    passcode   bigint      not null,
    tier       smallint    not null check (tier between 1 and 6),
    rated_by   bigint      references app_user (id) on delete set null,
    rated_at   timestamptz not null default now(),
    primary key (rating_set, passcode)
);

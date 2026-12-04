-- The core pool (YGO-85, docs/hosting-readiness.md item 4b). Theo, 2026-12-04: for now, only the ability to go through
-- the cards and flag the ones that belong in a smaller pool for simpler drafts; a Gauntlet setting and preset that draw
-- from it come later. Starts from an empty list. Like gauntlet_card_done, a row overrides the ratings file's `core`
-- column until the file is exported and committed; rows the file already agrees with are dropped at startup.
create table gauntlet_card_core (
    rating_set text        not null,
    passcode   bigint      not null,
    core       boolean     not null,
    marked_by  bigint      references app_user (id) on delete set null,
    marked_at  timestamptz not null default now(),
    primary key (rating_set, passcode)
);

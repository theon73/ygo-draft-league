-- "Done" on the card review page (YGO-55): every decision about the card (tier, how it's offered,
-- its bundles, its unlock rule) has been made. Separate from `reviewed`, which is about the tier
-- alone. Like gauntlet_card_locked, a row overrides the ratings file's `done` column until the file
-- is exported and committed; rows the file already agrees with are dropped at startup.
create table gauntlet_card_done (
    rating_set text        not null,
    passcode   bigint      not null,
    done       boolean     not null,
    marked_by  bigint      references app_user (id) on delete set null,
    marked_at  timestamptz not null default now(),
    primary key (rating_set, passcode)
);

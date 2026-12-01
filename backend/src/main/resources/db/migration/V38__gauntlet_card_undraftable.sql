-- "Undraftable" on the card rating page (YGO-51): a site admin marks a card the Gauntlet never
-- offers, on its own or in a bundle (a mediocre fusion nobody would spend picks on). Kept apart from
-- the tier and the package flag. Like gauntlet_card_flag, a row overrides the committed ratings file
-- (its `undraftable` column) until the file is exported and committed; undraftable = false clears
-- what the file says. Rows the file already agrees with are dropped at startup.
create table gauntlet_card_undraftable (
    rating_set  text        not null,
    passcode    bigint      not null,
    undraftable boolean     not null,
    marked_by   bigint      references app_user (id) on delete set null,
    marked_at   timestamptz not null default now(),
    primary key (rating_set, passcode)
);

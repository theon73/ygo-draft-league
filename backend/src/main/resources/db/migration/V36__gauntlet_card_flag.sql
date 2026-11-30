-- "Flag for package" on the card rating page (YGO-47): a site admin marks a card that probably
-- belongs with other cards (in a bundle or package), to be worked out later. Kept apart from the
-- tier, so a card can be flagged without being rated. Like gauntlet_card_rating, a row overrides
-- the committed ratings file (its `package` column) until the file is exported and committed;
-- flagged = false unflags a card the file flags. Rows the file already agrees with are dropped at
-- startup.
create table gauntlet_card_flag (
    rating_set text        not null,
    passcode   bigint      not null,
    flagged    boolean     not null,
    flagged_by bigint      references app_user (id) on delete set null,
    flagged_at timestamptz not null default now(),
    primary key (rating_set, passcode)
);

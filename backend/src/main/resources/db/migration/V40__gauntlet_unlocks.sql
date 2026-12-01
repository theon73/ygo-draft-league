-- Conditional ratings and locked cards (YGO-54).
--
-- "Locked" on the card rating page (key L): the Gauntlet doesn't offer the card on its own until an
-- unlock rule is met (Gladiator Beast support until 2 Gladiator Beasts). Bundles still offer it. Like
-- gauntlet_card_undraftable, a row overrides the ratings file's `locked` column until the file is
-- exported and committed; rows the file already agrees with are dropped at startup.
create table gauntlet_card_locked (
    rating_set text        not null,
    passcode   bigint      not null,
    locked     boolean     not null,
    marked_by  bigint      references app_user (id) on delete set null,
    marked_at  timestamptz not null default now(),
    primary key (rating_set, passcode)
);

-- Unlock rules made in the bundle workshop, by card name. A row overrides the committed rules file
-- (gauntlet/unlocks/<set>.yaml) until it's exported and committed; definition null deletes the
-- file's rule. Rows the committed file already agrees with are dropped at startup.
create table gauntlet_unlock_draft (
    rating_set text        not null,
    card       text        not null,
    definition jsonb,
    updated_by bigint      references app_user (id) on delete set null,
    updated_at timestamptz not null default now(),
    primary key (rating_set, card)
);

-- Suggested rules dismissed in the workshop (dismissed = false brings back one the file dismisses).
-- Exported into the rules file's `dismissed` list, so the queue stays short across databases.
create table gauntlet_unlock_dismissal (
    rating_set text        not null,
    card       text        not null,
    dismissed  boolean     not null,
    updated_by bigint      references app_user (id) on delete set null,
    updated_at timestamptz not null default now(),
    primary key (rating_set, card)
);

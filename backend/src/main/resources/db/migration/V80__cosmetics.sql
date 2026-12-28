-- Cosmetics (YGO-279, docs/cosmetics.md): a player's card sleeve and duel mat.
--
-- A player's own pictures, up to six of each kind. The file is stored under file_key (random, never reused; it's also
-- the upload's id in the API) in the upload store (local disk in dev, R2 in production), already cut to shape.
create table cosmetic_upload (
    id         bigserial   primary key,
    user_id    bigint      not null references app_user (id) on delete cascade,
    kind       text        not null check (kind in ('SLEEVE', 'MAT')),
    file_key   text        not null unique,
    created_at timestamptz not null default now()
);
create index cosmetic_upload_user on cosmetic_upload (user_id, kind);

-- What each player shows: null is the standard look (every account before YGO-279). Otherwise
-- 'upload:<file_key>' (one of their uploads), 'card:<passcode>' (a card's artwork) or 'design:<name>' (a designed
-- pattern, drawn by the site in the player's colour).
alter table app_user add column sleeve text, add column mat text;

-- Someone reported an upload they saw in a duel. A site admin removes it (the file and the upload go; the reports stay,
-- resolved, with its key) or dismisses the reports. One report per person per upload.
create table cosmetic_report (
    id          bigserial   primary key,
    upload_id   bigint      references cosmetic_upload (id) on delete set null,
    file_key    text        not null,
    owner_id    bigint      not null references app_user (id) on delete cascade,
    reporter_id bigint      not null references app_user (id) on delete cascade,
    created_at  timestamptz not null default now(),
    resolved_at timestamptz,
    resolved_by bigint      references app_user (id) on delete set null,
    resolution  text        check (resolution in ('REMOVED', 'DISMISSED')),
    unique (file_key, reporter_id)
);
create index cosmetic_report_open on cosmetic_report (file_key) where resolved_at is null;

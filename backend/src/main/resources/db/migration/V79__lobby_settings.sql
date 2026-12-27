-- The duel lobbies' last settings (YGO-270): what a player last started a bot duel (BOT) or opened a match against a
-- person (PLAYER) with, as the lobby sent it, so the lobby opens on it again. One row per player and lobby, replaced
-- at each start; none until then (the lobby's defaults).
create table lobby_settings (
    user_id    bigint      not null references app_user (id) on delete cascade,
    lobby      text        not null check (lobby in ('BOT', 'PLAYER')),
    settings   jsonb       not null,
    updated_at timestamptz not null default now(),
    primary key (user_id, lobby)
);

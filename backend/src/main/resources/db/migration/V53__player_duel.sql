-- Duels played on the duel service (YGO-111): which user sits at which player of which duel. The duel itself (spec,
-- answers, result) lives in the duel service's own schema; this is the league app's side: who may connect, and the
-- result once known.
create table player_duel (
    duel_id    uuid        not null,                 -- the duel service's id
    player     smallint    not null,                 -- the DuelSpec's player (0 or 1)
    user_id    bigint      not null references app_user (id) on delete cascade,
    purpose    text        not null,                 -- TEST (a site admin's check that duels work); modes add more
    status     text        not null default 'ACTIVE',-- ACTIVE, FINISHED, VOID: as the duel service last reported
    result     jsonb,                                -- its DuelResult once finished
    created_at timestamptz not null default now(),
    primary key (duel_id, player)
);
create index player_duel_user on player_duel (user_id, created_at desc);

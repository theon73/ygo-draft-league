-- The duel service's own tables (YGO-110), in their own schema of the league's database, with their own Flyway
-- history (duel.flyway_schema_history). The league app never reads them; it asks the duel service.

-- One row per duel with a human in it (bot-vs-bot runs aren't saved: their spec alone replays them).
create table duel (
    id         uuid primary key,
    spec       jsonb       not null,   -- the DuelSpec: with the answers below, the whole duel
    status     text        not null,   -- ACTIVE, FINISHED, VOID (could no longer be replayed)
    result     jsonb,                  -- the DuelResult once FINISHED
    answers    integer     not null default 0,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

-- Every answer given, by humans and bots alike, in order: resume = replay the spec with these. Append-only.
create table duel_answer (
    duel_id    uuid        not null references duel (id) on delete cascade,
    seq        integer     not null,   -- 0, 1, 2, ... within the duel
    player     smallint    not null,   -- the spec's player (0 or 1), not the seat
    answer     bytea       not null,   -- as the core takes it (engine.Answers)
    created_at timestamptz not null default now(),
    primary key (duel_id, seq)
);

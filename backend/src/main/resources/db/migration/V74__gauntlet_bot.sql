-- Solo Gauntlet (YGO-212): a bot that drafts beside the players, and duels against it.

-- The bot's seat is a Gauntlet player like any other, played by the system user 'gauntlet-bot', made on first use by
-- GauntletService (as the site's bot decks are owned by 'bot-decks', V68). It has no username or sign-in, so nobody can
-- find, befriend or message it.

-- A game against the bot: recorded in the Gauntlet's results like a game between two players, but never counted for
-- standings, the ladder or card stats (Theo, 2026-12-16).
alter table gauntlet_match add column against_bot boolean not null default false;

-- Duels against a Gauntlet's bot, each recorded once it ends: who played (their seat and the bot's), and when it was
-- recorded (null: not yet, or still being played).
create table gauntlet_bot_duel (
    duel_id       uuid        primary key,
    gauntlet_id   bigint      not null references gauntlet (id) on delete cascade,
    player_id     bigint      not null references gauntlet_player (id) on delete cascade,
    bot_player_id bigint      not null references gauntlet_player (id) on delete cascade,
    user_id       bigint      not null references app_user (id),
    created_at    timestamptz not null default now(),
    recorded_at   timestamptz
);
create index gauntlet_bot_duel_open on gauntlet_bot_duel (created_at) where recorded_at is null;
create index gauntlet_bot_duel_gauntlet on gauntlet_bot_duel (gauntlet_id);

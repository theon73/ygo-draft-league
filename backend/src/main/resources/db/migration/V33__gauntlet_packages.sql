-- Gauntlet packages (YGO-44): a draft can open with a choice of 3 packages of 5 cards. The chosen
-- package's cards are recorded as the first picks in gauntlet_offer (one row each, already chosen),
-- marked with the package's name; every earlier row is from a plain offer (null).
alter table gauntlet_offer add column package_name text;

-- The packages a player was offered, as shown (name, strategy, why and card ids), so later edits to
-- the package files never change a choice already on screen. options = [] means none fitted the
-- format, and the draft started without one.
create table gauntlet_package_offer (
    player_id  bigint      primary key references gauntlet_player (id) on delete cascade,
    options    jsonb       not null,
    chosen     text,
    offered_at timestamptz not null default now(),
    chosen_at  timestamptz
);

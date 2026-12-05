-- YGO-100: a player's own name for their Gauntlet deck, used for the .ydk file name.
-- Null: the default, "<player> - Gauntlet <deck id>", so existing decks need no value.
alter table gauntlet_player add column deck_name text;

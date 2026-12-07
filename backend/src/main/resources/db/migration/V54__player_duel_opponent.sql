-- Practice duels (YGO-112): who the duel is against, as shown in the player's list ("Kaiba's deck, Battle City").
-- Null for duels from before, and for test duels.
alter table player_duel add column opponent text;

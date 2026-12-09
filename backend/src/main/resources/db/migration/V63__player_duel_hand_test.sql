-- Hand-test duels (YGO-137, docs/deck-editor-plan.md): a duel against an opponent that does nothing, for trying a deck's
-- starts. Its settings (the deck, the chosen opening cards, going first or second) are kept with the duel so "New hand"
-- can deal again from them. Null for every other duel, and for existing ones.
alter table player_duel add column hand_test jsonb;

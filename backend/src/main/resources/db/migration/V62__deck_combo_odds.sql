-- A deck's combos and draw cards for the Stats panel's combo odds (YGO-135, docs/deck-editor-plan.md): which cards fill
-- each slot of a combo, and which cards draw (and discard) more. One JSON document per deck, shared by its variants,
-- read and replaced whole by DeckCombos. Existing decks have none (null reads as no combos).
alter table deck add column combo_odds jsonb;

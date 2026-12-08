-- Deck variants (YGO-131, docs/deck-editor-plan.md decision 1): a variant other than the base stores only its changes
-- to the base, one row per section, card and artwork, with copies added (positive) or taken out (negative). The base
-- variant's rows are its list, always positive (the service keeps them so). A change is never zero.
alter table deck_entry drop constraint deck_entry_copies_check;
alter table deck_entry add constraint deck_entry_copies_check check (copies <> 0);

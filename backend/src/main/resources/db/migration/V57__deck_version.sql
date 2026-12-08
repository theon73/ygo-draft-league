-- The deck editor (YGO-129) saves a deck's whole list at a time. `version` counts those saves, so a save made from an
-- older copy (another tab, another device) is refused instead of silently overwriting newer changes. Existing decks
-- start at 0.
alter table deck add column version int not null default 0;

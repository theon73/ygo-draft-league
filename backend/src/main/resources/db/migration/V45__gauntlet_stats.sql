-- Gauntlet stats (YGO-77). What each offer looked like when it was made, so pick rates by tier stay exact after cards are
-- re-rated, and stable bundle ids (gauntlet/bundles/*.yaml), so stats follow a bundle through renames. Rows made before
-- this have nulls: stats count them with the tiers cards have now, and find their bundle by its current name.

-- Each offered card's tier when shown (unlocks included), in card_ids' order; an unrated card is null.
alter table gauntlet_offer add column card_tiers smallint[];
-- The offered bundle's id and tier when shown.
alter table gauntlet_offer add column bundle_id int;
alter table gauntlet_offer add column bundle_tier smallint;

-- The preset a Gauntlet was started from: a built-in's id ('standard', 'high-power', 'no-packages', 'pure-random') when
-- its settings were that preset's, else 'custom' (a saved preset or the full form). Null before this: stats work it out
-- from the settings.
alter table gauntlet add column preset text;

-- A deck's score (DeckView's) when it was finished, as it stood. Null for decks finished before this, and unfinished ones.
alter table gauntlet_player add column final_score numeric(3, 1);

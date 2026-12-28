-- A name for each of a player's uploaded sleeves and mats (YGO-279, Theo: "the opportunity to name the custom sleeves
-- or the mats"). Only its owner (and a site admin, for a reported one) sees it. Null: unnamed, as every upload before
-- this.
alter table cosmetic_upload add column name text;

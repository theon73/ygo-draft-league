-- Gauntlet bundles (YGO-47): 2 to 5 cards that only work together, offered mid-draft as one option
-- that counts as one pick per card (definitions in gauntlet/bundles/*.yaml).

-- An offer can hold a bundle beside its cards, stored as shown (name and card ids), so later edits
-- to the bundle files never change an offer already on screen.
alter table gauntlet_offer add column bundle_name text;
alter table gauntlet_offer add column bundle_card_ids bigint[];

-- Taking a bundle: the offer's row records the bundle's card of the offer's kind, and each other
-- card gets a row of its own (bundle_part, already chosen) at the next pick numbers. Every one of
-- those rows names the bundle in chosen_bundle. Rows written before bundles read as plain picks.
alter table gauntlet_offer add column chosen_bundle text;
alter table gauntlet_offer add column bundle_part boolean not null default false;

alter table gauntlet_offer drop constraint gauntlet_offer_check;
alter table gauntlet_offer add constraint gauntlet_offer_check
    check (chosen_card_id is null or chosen_card_id = any (card_ids) or chosen_card_id = any (bundle_card_ids));

-- Bundle ratings made on the rating page, like gauntlet_card_rating (V34) but keyed by bundle name.
create table gauntlet_bundle_rating (
    rating_set  text        not null,
    bundle_name text        not null,
    tier        smallint    not null check (tier between 1 and 6),
    rated_by    bigint      references app_user (id) on delete set null,
    rated_at    timestamptz not null default now(),
    primary key (rating_set, bundle_name)
);

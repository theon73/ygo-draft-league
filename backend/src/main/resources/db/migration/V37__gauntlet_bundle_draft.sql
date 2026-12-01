-- The bundle workshop (YGO-51): site admins add, edit and delete bundle families in the app. Like
-- gauntlet_card_rating, a row overrides the committed bundles file (gauntlet/bundles/<set>.yaml) by
-- family name until the file is exported and committed; definition null deletes a family the file
-- has. Rows the committed file already agrees with are dropped at startup.
create table gauntlet_bundle_draft (
    rating_set text        not null,
    family     text        not null,
    definition jsonb,
    updated_by bigint      references app_user (id) on delete set null,
    updated_at timestamptz not null default now(),
    primary key (rating_set, family)
);

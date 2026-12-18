-- YGO-222: a variant can be built for its own ban list (its card cutoff the list's date); null: the deck's format, as
-- every variant before this.
alter table deck_variant add column format_ban_list_id bigint references ban_list (id) on delete set null;

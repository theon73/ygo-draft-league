-- A deck's format can be a league season (YGO-133, docs/deck-editor-plan.md): the deck is built from that season's pool
-- (with the commissioners' exceptions and removals) and checked against its ban list, house limits and your roster there.
-- Pinned to one season (Theo, 2026-12-08: seasons have their own rules and drafts); never follows the league on its own.
-- A season format replaces the ban list and cutoff: at most one kind of format at a time. Existing decks have none.
-- Decks are personal and outlive leagues: deleting a league (and its seasons) drops the format, as for its lists (V59).
alter table deck add column format_season_id bigint references season (id) on delete set null;
alter table deck add constraint deck_one_format_kind
    check (format_season_id is null or (format_ban_list_id is null and format_tcg_cutoff is null));

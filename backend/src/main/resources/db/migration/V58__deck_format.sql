-- A deck's format (YGO-130, docs/deck-editor-plan.md §3): the ban list it's built for and, optionally, a TCG release
-- cutoff (none: the list's own date). It sets the editor's default check and limits its card search. Both null: no
-- format (any card, up to 3 copies). Later kinds of format (a season, a collection) get their own columns.
alter table deck add column format_ban_list_id bigint references ban_list (id);
alter table deck add column format_tcg_cutoff date;

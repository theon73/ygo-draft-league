-- Deleting a casual match's unfinished game (YGO-269): who did it, when the match had games before it and so closes
-- with no winner (expired_at is set too, as for an idle match). Null for every other match, existing ones included.
alter table duel_match add column game_deleted_by bigint references app_user (id) on delete set null;

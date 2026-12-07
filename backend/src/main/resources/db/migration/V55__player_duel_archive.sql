-- Archiving a finished duel (YGO-113): hidden from your duel list, kept until you delete it. Null: not archived.
alter table player_duel add column archived_at timestamptz;

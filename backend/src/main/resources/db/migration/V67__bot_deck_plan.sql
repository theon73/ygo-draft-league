-- A bot deck's game plan (YGO-152): deck-specific bot knowledge in the duel service, by its id (e.g. 'demise-koa').
-- Null: none, the generic bot alone, as every deck before this.
alter table bot_deck add column plan text check (plan is null or length(plan) between 1 and 60);

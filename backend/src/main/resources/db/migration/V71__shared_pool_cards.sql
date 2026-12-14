-- YGO-174: shared pool cards. Theo, 2026-12-13: specific cards (chosen per card or archetype by the commissioner) that
-- everyone may play, up to their copy limit, without holding them: they're never drafted or claimed. Existing pools
-- have none.
alter table pool_card add column shared boolean not null default false;

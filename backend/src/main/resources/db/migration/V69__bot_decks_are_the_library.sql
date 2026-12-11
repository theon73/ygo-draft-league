-- Bot decks are the [Bot Decks] library (YGO-153): every library deck inside a top-level library folder is a bot deck,
-- played as it is now; that folder is its format, with the duel lobby's default ban list. Replaces publishing into
-- bot_deck / bot_deck_folder (V66), which stay as they were but are no longer read.
alter table deck_folder add column ban_list_id bigint references ban_list (id) on delete set null;

-- A library deck's bot settings: its game plan (YGO-152) and whether the lobby offers it. New decks start hidden, so a
-- deck in development isn't drawn until an admin shows it. Meaningless on anyone else's decks.
alter table deck add column bot_plan text check (bot_plan is null or length(bot_plan) between 1 and 60);
alter table deck add column bot_shown boolean not null default false;

-- Carry over what V66/V68 set up: each bot deck folder becomes a top-level library folder with its ban list, and each
-- bot deck that played a library deck live passes its plan and visibility to that deck (into its folder, if unfiled).
-- Frozen copies of admins' own decks aren't carried over: import them into the library.
insert into app_user (display_name, system_key)
select '[Bot Decks]', 'bot-decks' where exists (select 1 from bot_deck_folder)
on conflict (system_key) do nothing;

insert into deck_folder (user_id, parent_id, name, ban_list_id)
select u.id, null, f.name, f.ban_list_id
from bot_deck_folder f cross join app_user u
where u.system_key = 'bot-decks'
  and not exists (select 1 from deck_folder x where x.user_id = u.id and x.parent_id is null and lower(x.name) = lower(f.name));

update deck_folder x set ban_list_id = f.ban_list_id
from bot_deck_folder f, app_user u
where u.system_key = 'bot-decks' and x.user_id = u.id and x.parent_id is null and lower(x.name) = lower(f.name)
  and x.ban_list_id is null;

update deck d set bot_plan = b.plan, bot_shown = not b.hidden,
                  folder_id = coalesce(d.folder_id, (select x.id from deck_folder x where x.user_id = d.user_id
                                                     and x.parent_id is null and lower(x.name) = lower(f.name) limit 1))
from bot_deck b join bot_deck_folder f on f.id = b.folder_id join deck_variant v on v.id = b.source_variant_id,
     app_user u
where u.system_key = 'bot-decks' and d.id = v.deck_id and d.user_id = u.id;

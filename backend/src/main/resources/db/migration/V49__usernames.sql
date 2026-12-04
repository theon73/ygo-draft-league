-- Usernames (YGO-83, docs/hosting-readiness.md item 12). Theo, 2026-12-03: app_user.display_name becomes a username every
-- player picks, unique ignoring case: 3 to 24 letters, numbers, spaces, _ - and . (checked by the app when it's set, so
-- today's names stay as they are). New players choose one at first sign-in; existing accounts keep theirs, and where two
-- share a name the oldest keeps it and later ones get " 2", " 3", ... Plus an optional first and last name, shown to
-- friends on the profile. League display names (league_member.display_name) stay per league, unchanged.

-- Duplicates, oldest first: later ones get the lowest free number.
do $$
declare
    r record;
    n int;
    candidate text;
begin
    for r in
        select id, display_name from (
            select id, display_name, row_number() over (partition by lower(display_name) order by created_at, id) as rn
            from app_user) x
        where rn > 1 order by id
    loop
        n := 2;
        loop
            candidate := left(r.display_name, 21) || ' ' || n;
            exit when not exists (select 1 from app_user where lower(display_name) = lower(candidate));
            n := n + 1;
        end loop;
        update app_user set display_name = candidate where id = r.id;
    end loop;
end $$;

create unique index app_user_display_name_unique on app_user (lower(display_name));

-- False only for an account made at sign-in whose player hasn't picked a username yet (the app asks first). Existing
-- accounts count as chosen.
alter table app_user add column username_chosen boolean not null default true;

alter table app_user add column first_name text check (length(first_name) <= 40);
alter table app_user add column last_name text check (length(last_name) <= 40);

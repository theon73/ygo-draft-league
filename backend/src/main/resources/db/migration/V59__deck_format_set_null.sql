-- A deck's format can name a league's own ban list (YGO-130). Decks are personal and outlive leagues: when a league is
-- deleted (and its lists with it), decks that used one of its lists lose their format instead of blocking the delete.
alter table deck drop constraint deck_format_ban_list_id_fkey;
alter table deck add constraint deck_format_ban_list_id_fkey
    foreign key (format_ban_list_id) references ban_list (id) on delete set null;

-- A colour each player picks for their looks (YGO-280, docs/cosmetics.md): the border of their card sleeves, and the
-- outlines and text of their half of the field. '#rrggbb', lower case; null is the site's own (every account before
-- this).
alter table app_user
    add column sleeve_colour text check (sleeve_colour ~ '^#[0-9a-f]{6}$'),
    add column mat_colour    text check (mat_colour ~ '^#[0-9a-f]{6}$');

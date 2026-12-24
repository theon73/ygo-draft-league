-- A deck's ace (YGO-243): one monster, in one of its artworks, that gets an intro on the duel screen the first time
-- its player summons it in a duel. Until the player chooses (ace_chosen), the ace is the deck's chosen cover when that
-- card is a monster, so decks made before this have one where their cover says so and none otherwise. Chosen with no
-- card: the player wants no ace.
alter table deck
    add column ace_card_id  bigint references card (id),
    add column ace_passcode bigint,
    add column ace_chosen   boolean not null default false,
    add constraint deck_ace_artwork check ((ace_card_id is null) = (ace_passcode is null)),
    add constraint deck_ace_is_chosen check (ace_card_id is null or ace_chosen);

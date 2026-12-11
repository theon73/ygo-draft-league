-- The shared [Bot Decks] library (YGO-153): editor decks every site admin can edit, the source of truth for bot decks.
-- They belong to a system user, found by its system_key ('bot-decks', made on first use by deck.BotLibrary); admins
-- act as that user in the deck editor (api/deck/BotLibraryFilter). A bot deck published from there plays it live.
alter table app_user add column system_key text unique;

-- A hidden bot deck (e.g. one in development) is left out of random draws, and of the lobby for everyone but admins.
alter table bot_deck add column hidden boolean not null default false;

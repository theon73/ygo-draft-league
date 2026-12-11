-- YGO-159: the deck each player duelled with (a lobby deck id: an editor variant's or a Gauntlet player's public id),
-- so the duel lobby can preselect the deck you used last. Null for practice duels from before it (not recorded then).
alter table player_duel add column deck text;

-- Games against a person: their match names both decks (the host is always player 0, the guest player 1).
update player_duel d set deck = case d.player when 0 then m.host_deck else m.guest_deck end
from duel_match m where m.id = d.match_id;

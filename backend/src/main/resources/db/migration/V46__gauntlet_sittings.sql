-- Gauntlet results by games (YGO-78; Theo, 2026-12-03): a result is a sitting, the games two players played and won
-- each, any number from 1 to 20, with no best-of. Results recorded before keep their best_of, and read the same way.
alter table gauntlet_match alter column best_of drop not null;   -- null: a sitting (its check still allows only 1, 3, 5)
alter table gauntlet_match_report drop constraint gauntlet_match_report_games_a_check;
alter table gauntlet_match_report drop constraint gauntlet_match_report_games_b_check;
alter table gauntlet_match_report add constraint gauntlet_match_report_games_check
    check (games_a >= 0 and games_b >= 0 and games_a + games_b <= 20);

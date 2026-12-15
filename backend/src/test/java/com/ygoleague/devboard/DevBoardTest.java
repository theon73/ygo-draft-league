package com.ygoleague.devboard;

import static org.assertj.core.api.Assertions.assertThat;

import com.ygoleague.devboard.DevBoard.Item;
import com.ygoleague.devboard.DevBoard.Status;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DevBoardTest {

    static final String MAIN_LOG = """
            Merge pull request #136 from theon73/ygo-140-league-is-the-season\u001f2026-12-09T12:00:00-08:00
            YGO-140: League is the season, fix-up\u001f2026-12-09T11:00:00-08:00
            YGO-140: League is the season\u001f2026-12-09T10:00:00-08:00
            YGO-139: League UX notes\u001f2026-12-08T10:00:00-08:00
            """;

    @Test
    void ticketsInTheLogTakeTheFirstCommitsTitleAndTheLatestDate() {
        Map<Integer, DevBoard.GitTicket> t = DevBoard.ticketsInLog(MAIN_LOG, null);
        assertThat(t).containsOnlyKeys(140, 139);
        assertThat(t.get(140).title()).isEqualTo("League is the season");
        assertThat(t.get(140).date()).isEqualTo("2026-12-09T11:00:00-08:00");
    }

    @Test
    void gitsFactsWinAndTheFileAddsIdeasAndNotes() {
        String yaml = """
                items:
                  - id: YGO-140
                    status: doing
                    notes: Merged already; the file is stale.
                  - id: YGO-143
                    title: Bot rule-coverage report
                    status: next
                  - id: card-power-sim
                    title: Card-power sim for Gauntlet ratings
                    status: idea
                """;
        Map<Integer, DevBoard.GitTicket> unmerged =
                DevBoard.ticketsInLog("YGO-141: Bot fixes\u001f2026-12-09T13:00:00-08:00", "ygo-141-bot-fixes");
        List<Item> board = DevBoard.merge(DevBoard.fileItems(yaml), DevBoard.ticketsInLog(MAIN_LOG, null), unmerged,
                "ygo-142-dev-board");

        assertThat(board).extracting(Item::id, Item::status).containsExactly(
                org.assertj.core.groups.Tuple.tuple("card-power-sim", Status.IDEA),
                org.assertj.core.groups.Tuple.tuple("YGO-143", Status.NEXT),
                org.assertj.core.groups.Tuple.tuple("YGO-142", Status.DOING),
                org.assertj.core.groups.Tuple.tuple("YGO-141", Status.REVIEW),
                org.assertj.core.groups.Tuple.tuple("YGO-140", Status.DONE),
                org.assertj.core.groups.Tuple.tuple("YGO-139", Status.DONE));
        Item done = board.stream().filter(i -> i.id().equals("YGO-140")).findFirst().orElseThrow();
        assertThat(done.title()).isEqualTo("League is the season");
        assertThat(done.notes()).isEqualTo("Merged already; the file is stale.");
        assertThat(board.stream().filter(i -> i.id().equals("YGO-142")).findFirst().orElseThrow().title()).isEqualTo("dev board");
        assertThat(board.stream().filter(i -> i.id().equals("YGO-141")).findFirst().orElseThrow().branch()).isEqualTo("ygo-141-bot-fixes");
    }

    @Test
    void epicsGroupItemsAndNeedsSayWhatsReady() {
        String yaml = """
                epics:
                  - id: league
                    title: Run the next league
                    goal: Everything a league needs.
                    when: now
                    built: [YGO-139]
                  - id: someday
                    title: Someday
                items:
                  - id: matches
                    title: League matches on the site
                    epic: league
                    needs: [YGO-140, YGO-141]
                  - id: dry-run
                    epic: league
                    needs: [ygo-139]
                  - id: unknown-need
                    needs: [nothing-by-this-name]
                """;
        Map<Integer, DevBoard.GitTicket> unmerged =
                DevBoard.ticketsInLog("YGO-141: Bot fixes\u001f2026-12-09T13:00:00-08:00", "ygo-141-bot-fixes");
        List<Item> board = DevBoard.merge(DevBoard.fileItems(yaml), DevBoard.ticketsInLog(MAIN_LOG, null), unmerged, "main");

        assertThat(DevBoard.fileEpics(yaml)).extracting(DevBoard.Epic::id, DevBoard.Epic::when).containsExactly(
                org.assertj.core.groups.Tuple.tuple("league", DevBoard.When.NOW),
                org.assertj.core.groups.Tuple.tuple("someday", DevBoard.When.LATER));
        assertThat(DevBoard.fileEpics(yaml).getFirst().built()).containsExactly("YGO-139");
        Item matches = item(board, "matches");
        assertThat(matches.epic()).isEqualTo("league");
        assertThat(matches.waitingOn()).containsExactly("YGO-141");   // merged YGO-140 is met; YGO-141 is only pushed
        assertThat(item(board, "dry-run").waitingOn()).isEmpty();      // ids match case-blind
        assertThat(item(board, "unknown-need").waitingOn()).containsExactly("nothing-by-this-name");
    }

    @Test
    void aFileFromBeforeEpicsStillReads() {
        List<Item> items = DevBoard.fileItems("""
                items:
                  - id: card-power-sim
                    title: Card-power sim
                    status: idea
                """);
        assertThat(items.getFirst().epic()).isNull();
        assertThat(items.getFirst().needs()).isEmpty();
        assertThat(DevBoard.fileEpics("items: []")).isEmpty();
    }

    private static Item item(List<Item> board, String id) {
        return board.stream().filter(i -> i.id().equals(id)).findFirst().orElseThrow();
    }

    @Test
    void anEmptyOrOddFileGivesNoItems() {
        assertThat(DevBoard.fileItems(null)).isEmpty();
        assertThat(DevBoard.fileItems("just: text")).isEmpty();
        assertThat(DevBoard.status("In progress")).isEqualTo(Status.DOING);
        assertThat(DevBoard.status("someday")).isEqualTo(Status.IDEA);
    }
}

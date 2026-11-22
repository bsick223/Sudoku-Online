package edu.usc.sudoku.leaderboard;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import edu.usc.sudoku.leaderboard.LeaderBoard.Entry;
import edu.usc.sudoku.leaderboard.LeaderBoard.RatingRecord;
import edu.usc.sudoku.puzzle.Difficulty;

/** Testing Plan section 6 (Leaderboard), unit and white-box cases. */
class LeaderBoardTest {

    private static RatingRecord record(long id, String name, Difficulty difficulty, int rating) {
        return new RatingRecord(id, name, name, "fox", difficulty, rating);
    }

    @Test
    @DisplayName("Sort by rank: [1000, 1800, 1400] is ordered [1800, 1400, 1000]")
    void sortByRank() {
        List<RatingRecord> sorted = LeaderBoard.sortByRating(List.of(
                record(1, "a", Difficulty.EASY, 1000),
                record(2, "b", Difficulty.EASY, 1800),
                record(3, "c", Difficulty.EASY, 1400)));
        assertThat(sorted).extracting(RatingRecord::rating).containsExactly(1800, 1400, 1000);
    }

    @Test
    @DisplayName("Filter difficulty entries: an Easy leaderboard returns only Easy records")
    void filterDifficulty() {
        List<RatingRecord> mixed = List.of(
                record(1, "a", Difficulty.EASY, 1000),
                record(1, "a", Difficulty.HARD, 1300),
                record(2, "b", Difficulty.EASY, 1100),
                record(2, "b", Difficulty.HARD, 900));
        assertThat(LeaderBoard.filterByDifficulty(mixed, Difficulty.EASY))
                .hasSize(2).allMatch(r -> r.difficulty() == Difficulty.EASY);
    }

    @Test
    @DisplayName("Positions: ties share a position (1, 2, 2, 4) and ties list alphabetically")
    void positionsWithTies() {
        List<Entry> entries = LeaderBoard.assignPositions(LeaderBoard.sortByRating(List.of(
                record(1, "zed", Difficulty.EASY, 1200),
                record(2, "amy", Difficulty.EASY, 1500),
                record(3, "bob", Difficulty.EASY, 1200),
                record(4, "cat", Difficulty.EASY, 1100))));
        assertThat(entries).extracting(Entry::position).containsExactly(1, 2, 2, 4);
        assertThat(entries).extracting(Entry::username).containsExactly("amy", "bob", "zed", "cat");
    }

    @Test
    @DisplayName("Current player branch: the viewer at position 20 is found and still listed in place")
    void currentPlayerAtPosition20() {
        List<RatingRecord> records = new java.util.ArrayList<>();
        for (int i = 1; i <= 30; i++) {
            records.add(record(i, "player" + i, Difficulty.EASY, 2000 - i * 10));
        }
        List<Entry> ranked = LeaderBoard.assignPositions(LeaderBoard.sortByRating(records));
        Entry viewer = ranked.stream().filter(e -> e.userId() == 20).findFirst().orElseThrow();
        assertThat(viewer.position()).isEqualTo(20);
        assertThat(ranked.get(19).userId()).isEqualTo(20);
    }
}

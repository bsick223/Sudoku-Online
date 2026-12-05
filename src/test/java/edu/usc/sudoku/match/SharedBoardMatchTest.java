package edu.usc.sudoku.match;

import static edu.usc.sudoku.match.CompetitiveMatchTest.SOLUTION;
import static edu.usc.sudoku.match.CompetitiveMatchTest.START;
import static edu.usc.sudoku.match.CompetitiveMatchTest.WAIT;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import edu.usc.sudoku.game.SharedBoardGame;
import edu.usc.sudoku.player.Player;
import edu.usc.sudoku.player.RegisteredPlayer;
import edu.usc.sudoku.puzzle.Difficulty;
import edu.usc.sudoku.puzzle.SudokuPuzzle;

/** Shared-board matches against the real match engine and its threads, with an in-memory notifier. */
class SharedBoardMatchTest {

    private final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor();
    private final Fakes.Notifier notifier = new Fakes.Notifier();
    private final Fakes.Recorder recorder = new Fakes.Recorder();
    private final Player alice = new RegisteredPlayer(1, "alice", "fox", 1000);
    private final Player bob = new RegisteredPlayer(2, "bob", "owl", 1000);

    @AfterEach
    void tearDown() {
        threads.shutdownNow();
    }

    private CompetitiveMatch start(MatchTimings timings) throws InterruptedException {
        SudokuPuzzle puzzle = SudokuPuzzle.of(Difficulty.EASY, START, SOLUTION);
        CompetitiveMatch match = new CompetitiveMatch("77", GameMode.SHARED, puzzle, alice, bob, timings,
                notifier, recorder, threads, Clock.systemUTC());
        threads.execute(match);
        notifier.await(alice.getPlayerID(), "match.started", WAIT);
        notifier.await(bob.getPlayerID(), "match.started", WAIT);
        return match;
    }

    private CompetitiveMatch start() throws InterruptedException {
        return start(new MatchTimings(50, 60_000, 400));
    }

    private static List<Integer> emptyCells() {
        List<Integer> cells = new ArrayList<>();
        for (int i = 0; i < 81; i++) {
            if (START.charAt(i) == '0') {
                cells.add(i);
            }
        }
        return cells;
    }

    private static void enter(CompetitiveMatch match, Player player, int index) {
        match.submitMove(player.getPlayerID(), index / 9, index % 9, SOLUTION.charAt(index) - '0');
    }

    private static int wrongValue(int index) {
        return SOLUTION.charAt(index) == '9' ? 1 : 9;
    }

    @Test
    @DisplayName("Each player sees the other's changes: claimed cells, wrong entries and erasures")
    void opponentSeesEveryChange() throws Exception {
        CompetitiveMatch match = start();
        enter(match, alice, 2);
        Map<String, Object> mine = notifier.await(alice.getPlayerID(), "move.result", WAIT);
        assertThat(mine.get("correct")).isEqualTo(true);
        Map<String, Object> seen = notifier.await(bob.getPlayerID(), "board.update", WAIT);
        assertThat(seen).containsEntry("row", 0).containsEntry("col", 2).containsEntry("value", 4)
                .containsEntry("correct", true);
        assertThat(seen.get("opponentScore")).isEqualTo(Map.of("entries", 1, "mistakes", 0, "points", 1));

        match.submitMove(alice.getPlayerID(), 0, 3, 9); // wrong (the answer is 6)
        assertThat(notifier.await(alice.getPlayerID(), "move.result", WAIT).get("correct")).isEqualTo(false);
        Map<String, Object> mistake = notifier.await(bob.getPlayerID(), "board.update", WAIT);
        assertThat(mistake).containsEntry("row", 0).containsEntry("col", 3).containsEntry("value", 9)
                .containsEntry("correct", false);
        assertThat(mistake.get("opponentScore")).isEqualTo(Map.of("entries", 1, "mistakes", 1, "points", 0));

        // After a reload both players get the same board, labelled from their own side.
        Map<String, Object> bobState = match.stateFor(bob.getPlayerID());
        assertThat(((String) bobState.get("board")).charAt(3)).isEqualTo('9');
        assertThat(((String) bobState.get("owners")).charAt(2)).isEqualTo('2'); // the opponent's cell
        assertThat(((String) bobState.get("wrongBy")).charAt(3)).isEqualTo('2');
        assertThat(bobState.get("incorrect")).isEqualTo(List.of(3));
        Map<String, Object> aliceState = match.stateFor(alice.getPlayerID());
        assertThat(((String) aliceState.get("owners")).charAt(2)).isEqualTo('1');
        assertThat(((String) aliceState.get("wrongBy")).charAt(3)).isEqualTo('1');

        match.submitErase(alice.getPlayerID(), 0, 3);
        Map<String, Object> erased = notifier.await(bob.getPlayerID(), "board.update", WAIT);
        assertThat(erased).containsEntry("row", 0).containsEntry("col", 3).containsEntry("value", 0);
    }

    @Test
    @DisplayName("Shared-board matches are ranked: two accounts are required")
    void rankedOnly() {
        SudokuPuzzle puzzle = SudokuPuzzle.of(Difficulty.EASY, START, SOLUTION);
        Player guest = new edu.usc.sudoku.player.GuestPlayer("g", "Guest 1234");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new CompetitiveMatch("1", GameMode.SHARED, puzzle,
                alice, guest, new MatchTimings(1, 1, 1), notifier, recorder, threads, Clock.systemUTC()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(GameMode.SHARED.isRated()).isTrue();
    }

    @RepeatedTest(value = 5, name = "Both players entering the same cell at once: exactly one claims it (run {currentRepetition})")
    void raceForOneCell() throws Exception {
        CompetitiveMatch match = start();
        CyclicBarrier barrier = new CyclicBarrier(2);
        Thread a = Thread.ofPlatform().start(() -> awaitThen(barrier, () -> enter(match, alice, 2)));
        Thread b = Thread.ofPlatform().start(() -> awaitThen(barrier, () -> enter(match, bob, 2)));
        a.join();
        b.join();
        Map<String, Object> rejected;
        long deadline = System.currentTimeMillis() + 5000;
        while (match.getSharedBoard().getSnapshot().filled() < 1 && System.currentTimeMillis() < deadline) {
            Thread.onSpinWait();
        }
        SharedBoardGame.Snapshot board = match.getSharedBoard().getSnapshot();
        assertThat(board.filled()).isEqualTo(1);
        assertThat(board.score1().entries() + board.score2().entries()).isEqualTo(1);
        Player loser = board.owners().charAt(2) == '1' ? bob : alice;
        rejected = notifier.await(loser.getPlayerID(), "move.rejected", WAIT);
        assertThat(rejected.get("reason").toString()).contains("already claimed");
        assertThat(board.score1().mistakes() + board.score2().mistakes()).isZero(); // losing a race isn't a mistake
    }

    @Test
    @DisplayName("When the board is full, the higher score (entries - mistakes) wins")
    void boardFullHigherScoreWins() throws Exception {
        CompetitiveMatch match = start();
        List<Integer> cells = emptyCells(); // 51 cells
        // Bob claims more cells (30 vs 21) but makes 10 mistakes: 20 points against alice's 21.
        for (int i = 0; i < 10; i++) {
            int index = cells.get(i);
            match.submitMove(bob.getPlayerID(), index / 9, index % 9, wrongValue(index));
        }
        for (int i = 0; i < cells.size(); i++) {
            enter(match, i < 21 ? alice : bob, cells.get(i));
        }
        Map<String, Object> over = notifier.await(alice.getPlayerID(), "match.over", WAIT);
        assertThat(over.get("result")).isEqualTo("win");
        assertThat(over.get("reason")).isEqualTo("board_full");
        assertThat(over.get("score")).isEqualTo(Map.of("entries", 21, "mistakes", 0, "points", 21));
        assertThat(over.get("opponentScore")).isEqualTo(Map.of("entries", 30, "mistakes", 10, "points", 20));
        assertThat(notifier.await(bob.getPlayerID(), "match.over", WAIT).get("result")).isEqualTo("loss");
        assertThat(match.awaitFinish(WAIT)).isTrue();
        assertThat(match.getResult().getWinner()).isEqualTo(alice);
        assertThat(match.mistakesFor(2)).isEqualTo(10);
        assertThat(match.boardSnapshotFor(1)).isEqualTo(SOLUTION);
        assertThat(recorder.results.get()).isEqualTo(1);
    }

    @Test
    @DisplayName("At the time limit, equal scores go to the player with fewer mistakes")
    void timeLimitTieBreak() throws Exception {
        CompetitiveMatch match = start(new MatchTimings(50, 800, 5_000));
        List<Integer> cells = emptyCells();
        // alice: 3 entries, 1 mistake = 2 points. bob: 2 entries, 0 mistakes = 2 points.
        match.submitMove(alice.getPlayerID(), cells.get(0) / 9, cells.get(0) % 9, wrongValue(cells.get(0)));
        enter(match, alice, cells.get(1));
        enter(match, alice, cells.get(2));
        enter(match, alice, cells.get(3));
        enter(match, bob, cells.get(4));
        enter(match, bob, cells.get(5));
        Map<String, Object> over = notifier.await(bob.getPlayerID(), "match.over", WAIT);
        assertThat(over.get("result")).isEqualTo("win");
        assertThat(over.get("reason")).isEqualTo("time_limit");
    }

    @Test
    @DisplayName("Equal scores and equal mistakes at the time limit are a draw")
    void timeLimitDraw() throws Exception {
        CompetitiveMatch match = start(new MatchTimings(50, 700, 5_000));
        List<Integer> cells = emptyCells();
        enter(match, alice, cells.get(0));
        enter(match, bob, cells.get(1));
        Map<String, Object> over = notifier.await(alice.getPlayerID(), "match.over", WAIT);
        assertThat(over.get("result")).isEqualTo("draw");
        assertThat(over.get("reason")).isEqualTo("time_limit");
    }

    @Test
    @DisplayName("Forfeiting still gives the opponent the win")
    void forfeit() throws Exception {
        CompetitiveMatch match = start();
        enter(match, bob, 2);
        match.forfeit(bob.getPlayerID());
        Map<String, Object> over = notifier.await(alice.getPlayerID(), "match.over", WAIT);
        assertThat(over.get("result")).isEqualTo("win");
        assertThat(over.get("reason")).isEqualTo("forfeit");
        assertThat(match.awaitFinish(WAIT)).isTrue();
    }

    private static void awaitThen(CyclicBarrier barrier, Runnable action) {
        try {
            barrier.await();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        action.run();
    }
}

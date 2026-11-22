package edu.usc.sudoku.match;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import edu.usc.sudoku.player.GuestPlayer;
import edu.usc.sudoku.player.Player;
import edu.usc.sudoku.player.RegisteredPlayer;
import edu.usc.sudoku.puzzle.Difficulty;
import edu.usc.sudoku.puzzle.SudokuPuzzle;

/**
 * Testing Plan integration/game-sync cases run against the real match engine and its threads,
 * with an in-memory notifier instead of WebSockets (G36-G41, MM14-MM16).
 */
class CompetitiveMatchTest {

    static final String START = "530070000600195000098000060800060003400803001700020006060000280000419005000080079";
    static final String SOLUTION = "534678912672195348198342567859761423426853791713924856961537284287419635345286179";
    static final Duration WAIT = Duration.ofSeconds(5);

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
        CompetitiveMatch match = new CompetitiveMatch("42", GameMode.RANKED, puzzle, alice, bob, timings,
                notifier, recorder, threads, Clock.systemUTC());
        threads.execute(match);
        notifier.await(alice.getPlayerID(), "match.started", WAIT);
        notifier.await(bob.getPlayerID(), "match.started", WAIT);
        return match;
    }

    private CompetitiveMatch start() throws InterruptedException {
        return start(new MatchTimings(50, 60_000, 400));
    }

    private static void solveAllBut(CompetitiveMatch match, Player player, int skip) {
        for (int i = 0, n = 0; i < 81; i++) {
            if (START.charAt(i) == '0') {
                if (n++ >= skip) {
                    match.submitMove(player.getPlayerID(), i / 9, i % 9, SOLUTION.charAt(i) - '0');
                }
            }
        }
    }

    private static int lastEmpty() {
        return START.lastIndexOf('0');
    }

    @Test
    @DisplayName("G38 / MM14 Both players receive the same puzzle and the match starts")
    void samePuzzleForBoth() throws Exception {
        SudokuPuzzle puzzle = SudokuPuzzle.of(Difficulty.EASY, START, SOLUTION);
        CompetitiveMatch match = new CompetitiveMatch("7", GameMode.RANKED, puzzle, alice, bob,
                new MatchTimings(50, 60_000, 400), notifier, recorder, threads, Clock.systemUTC());
        threads.execute(match);
        Map<String, Object> a = notifier.await(alice.getPlayerID(), "match.found", WAIT);
        Map<String, Object> b = notifier.await(bob.getPlayerID(), "match.found", WAIT);
        assertThat(a.get("puzzle")).isEqualTo(START).isEqualTo(b.get("puzzle"));
        assertThat(((Map<?, ?>) a.get("opponent")).get("name")).isEqualTo("bob");
        notifier.await(alice.getPlayerID(), "match.started", WAIT);
        assertThat(match.getStatus()).isEqualTo(CompetitiveMatch.MatchStatus.IN_PROGRESS);
        assertThat(match.getGame1().getPuzzle()).isSameAs(match.getGame2().getPuzzle());
        assertThat(recorder.started.get()).isEqualTo(1);
    }

    @Test
    @DisplayName("G36 / G40 / MM15 First to solve wins; both clients get the same result")
    void winnerDetection() throws Exception {
        CompetitiveMatch match = start();
        solveAllBut(match, alice, 0);
        Map<String, Object> aliceOver = notifier.await(alice.getPlayerID(), "match.over", WAIT);
        Map<String, Object> bobOver = notifier.await(bob.getPlayerID(), "match.over", WAIT);
        assertThat(aliceOver.get("result")).isEqualTo("win");
        assertThat(bobOver.get("result")).isEqualTo("loss");
        assertThat(aliceOver.get("winner")).isEqualTo("alice").isEqualTo(bobOver.get("winner"));
        assertThat(aliceOver.get("reason")).isEqualTo("solved");
        assertThat(match.awaitFinish(WAIT)).isTrue();
        assertThat(match.getStatus()).isEqualTo(CompetitiveMatch.MatchStatus.FINISHED);
        assertThat(match.getResult().getWinner()).isEqualTo(alice);
        assertThat(match.getResult().getLoser()).isEqualTo(bob);
        assertThat(recorder.results.get()).isEqualTo(1);
    }

    @RepeatedTest(value = 5, name = "G37 Simultaneous completion yields exactly one winner (run {currentRepetition})")
    void simultaneousCompletion() throws Exception {
        CompetitiveMatch match = start();
        solveAllBut(match, alice, 1);
        solveAllBut(match, bob, 1);
        int first = START.indexOf('0');
        // wait until both boards are one cell from done
        long deadline = System.currentTimeMillis() + 5000;
        while ((match.getGame1().getProgress().correctCells() < 50 || match.getGame2().getProgress().correctCells() < 50)
                && System.currentTimeMillis() < deadline) {
            Thread.onSpinWait();
        }
        CyclicBarrier barrier = new CyclicBarrier(2);
        Thread a = Thread.ofPlatform().start(() -> awaitThen(barrier, () -> match.submitMove(alice.getPlayerID(), first / 9, first % 9, SOLUTION.charAt(first) - '0')));
        Thread b = Thread.ofPlatform().start(() -> awaitThen(barrier, () -> match.submitMove(bob.getPlayerID(), first / 9, first % 9, SOLUTION.charAt(first) - '0')));
        a.join();
        b.join();
        assertThat(match.awaitFinish(WAIT)).isTrue();
        MatchResult result = match.getResult();
        assertThat(result.isDraw()).isFalse();
        assertThat(List.of(alice, bob)).contains(result.getWinner());
        assertThat(result.getLoser()).isNotEqualTo(result.getWinner());
        assertThat(recorder.results.get()).as("result recorded exactly once").isEqualTo(1);
    }

    @Test
    @DisplayName("G26 / G39 Simultaneous entries on both boards never overwrite each other")
    void simultaneousEntriesStayIndependent() throws Exception {
        CompetitiveMatch match = start();
        CyclicBarrier barrier = new CyclicBarrier(2);
        Thread a = Thread.ofPlatform().start(() -> awaitThen(barrier, () -> solveAllBut(match, alice, 10)));
        Thread b = Thread.ofPlatform().start(() -> awaitThen(barrier, () -> match.submitMove(bob.getPlayerID(), 0, 2, 1)));
        a.join();
        b.join();
        long deadline = System.currentTimeMillis() + 5000;
        while ((match.getGame1().getProgress().correctCells() < 41 || match.getGame2().getBoardSnapshot().charAt(2) != '1')
                && System.currentTimeMillis() < deadline) {
            Thread.onSpinWait();
        }
        assertThat(match.getGame1().getProgress().correctCells()).isEqualTo(41);
        assertThat(match.getGame2().getBoardSnapshot().charAt(2)).isEqualTo('1');
        assertThat(match.getGame1().getBoardSnapshot().charAt(2)).isEqualTo('0'); // alice skipped this cell
        Map<String, Object> progress = notifier.await(bob.getPlayerID(), "opponent.progress", WAIT);
        assertThat(progress).containsKey("progress");
        assertThat(progress.toString()).doesNotContain(SOLUTION); // preview never leaks answers
    }

    @Test
    @DisplayName("G41 / MM16 A player who disconnects and doesn't return forfeits; the match is abandoned")
    void disconnectAbandons() throws Exception {
        CompetitiveMatch match = start();
        match.submitMove(alice.getPlayerID(), 0, 2, 4);
        notifier.disconnected.add(bob.getPlayerID());
        match.playerDisconnected(bob.getPlayerID());
        Map<String, Object> status = notifier.await(alice.getPlayerID(), "opponent.status", WAIT);
        assertThat(status.get("connected")).isEqualTo(false);
        Map<String, Object> over = notifier.await(alice.getPlayerID(), "match.over", WAIT);
        assertThat(over.get("result")).isEqualTo("win");
        assertThat(over.get("reason")).isEqualTo("abandoned");
        assertThat(match.awaitFinish(WAIT)).isTrue();
        assertThat(match.getStatus()).isEqualTo(CompetitiveMatch.MatchStatus.ABANDONED);
        assertThat(match.getGame1().getBoardSnapshot().charAt(2)).isEqualTo('4'); // boards intact
    }

    @Test
    @DisplayName("A player who reconnects within the grace period continues and receives the full state")
    void reconnectWithinGrace() throws Exception {
        CompetitiveMatch match = start(new MatchTimings(50, 60_000, 2_000));
        match.submitMove(bob.getPlayerID(), 0, 2, 4);
        notifier.await(bob.getPlayerID(), "move.result", WAIT);
        notifier.disconnected.add(bob.getPlayerID());
        match.playerDisconnected(bob.getPlayerID());
        notifier.await(alice.getPlayerID(), "opponent.status", WAIT);
        notifier.disconnected.remove(bob.getPlayerID());
        match.playerReconnected(bob.getPlayerID());
        Map<String, Object> state = notifier.await(bob.getPlayerID(), "match.state", WAIT);
        assertThat(((String) state.get("board")).charAt(2)).isEqualTo('4');
        assertThat(notifier.await(alice.getPlayerID(), "opponent.status", WAIT).get("connected")).isEqualTo(true);
        Thread.sleep(2_300); // past the original grace deadline
        assertThat(match.isOver()).isFalse();
    }

    @Test
    @DisplayName("Forfeiting gives the opponent the win")
    void forfeit() throws Exception {
        CompetitiveMatch match = start();
        match.forfeit(bob.getPlayerID());
        Map<String, Object> over = notifier.await(alice.getPlayerID(), "match.over", WAIT);
        assertThat(over.get("result")).isEqualTo("win");
        assertThat(over.get("reason")).isEqualTo("forfeit");
        assertThat(match.awaitFinish(WAIT)).isTrue();
    }

    @Test
    @DisplayName("At the time limit, the player with more correct cells wins")
    void timeLimit() throws Exception {
        CompetitiveMatch match = start(new MatchTimings(50, 700, 5_000));
        match.submitMove(alice.getPlayerID(), 0, 2, 4);
        match.submitMove(alice.getPlayerID(), 0, 3, 6);
        match.submitMove(bob.getPlayerID(), 0, 2, 4);
        Map<String, Object> over = notifier.await(alice.getPlayerID(), "match.over", WAIT);
        assertThat(over.get("result")).isEqualTo("win");
        assertThat(over.get("reason")).isEqualTo("time_limit");
    }

    @Test
    @DisplayName("Moves during the countdown are rejected; fixed cells are rejected by the game thread")
    void rejectedMoves() throws Exception {
        SudokuPuzzle puzzle = SudokuPuzzle.of(Difficulty.EASY, START, SOLUTION);
        CompetitiveMatch match = new CompetitiveMatch("9", GameMode.RANKED, puzzle, alice, bob,
                new MatchTimings(1_000, 60_000, 400), notifier, recorder, threads, Clock.systemUTC());
        threads.execute(match);
        notifier.await(alice.getPlayerID(), "match.found", WAIT);
        assertThat(match.submitMove(alice.getPlayerID(), 0, 2, 4)).isFalse();
        assertThat(notifier.await(alice.getPlayerID(), "move.rejected", WAIT).get("reason").toString())
                .contains("hasn't started");
        notifier.await(alice.getPlayerID(), "match.started", WAIT);
        match.submitMove(alice.getPlayerID(), 0, 0, 9);
        assertThat(notifier.await(alice.getPlayerID(), "move.rejected", WAIT).get("reason").toString())
                .contains("Starting numbers");
        assertThat(match.getGame1().getBoardSnapshot().charAt(0)).isEqualTo('5');
    }

    @Test
    @DisplayName("Ranked matches need two registered players; nobody can play themselves")
    void constructionRules() {
        SudokuPuzzle puzzle = SudokuPuzzle.of(Difficulty.EASY, START, SOLUTION);
        Player guest = new GuestPlayer("abc", "Guest 1234");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new CompetitiveMatch("1", GameMode.RANKED, puzzle, alice,
                guest, new MatchTimings(1, 1, 1), notifier, recorder, threads, Clock.systemUTC()))
                .isInstanceOf(IllegalArgumentException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new CompetitiveMatch("1", GameMode.CASUAL, puzzle, alice,
                alice, new MatchTimings(1, 1, 1), notifier, recorder, threads, Clock.systemUTC()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static void awaitThen(CyclicBarrier barrier, Runnable action) {
        try {
            barrier.await();
            action.run();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}

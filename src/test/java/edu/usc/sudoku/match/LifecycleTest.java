package edu.usc.sudoku.match;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import edu.usc.sudoku.player.RegisteredPlayer;
import edu.usc.sudoku.puzzle.Difficulty;
import edu.usc.sudoku.puzzle.SudokuPuzzle;

class LifecycleTest {
    private static final Duration WAIT = Duration.ofSeconds(5);

    @Test
    void terminalMatchAndPracticeStatesCannotRestart() {
        for (var status : CompetitiveMatch.MatchStatus.values()) {
            if (status.isTerminal()) {
                for (var target : CompetitiveMatch.MatchStatus.values()) {
                    assertThat(status.canTransitionTo(target)).isFalse();
                }
            }
        }
        assertThat(CompetitiveMatch.MatchStatus.WAITING.canTransitionTo(CompetitiveMatch.MatchStatus.FINISHED)).isTrue();
        assertThat(CompetitiveMatch.MatchStatus.IN_PROGRESS.canTransitionTo(CompetitiveMatch.MatchStatus.WAITING)).isFalse();
        for (var status : PracticeSession.Status.values()) {
            if (status.isTerminal()) {
                for (var target : PracticeSession.Status.values()) assertThat(status.canTransitionTo(target)).isFalse();
            }
        }
        assertThat(PracticeSession.Status.PLAYING.canTransitionTo(PracticeSession.Status.SOLVED)).isFalse();
        assertThat(PracticeSession.Status.FINISHING.canTransitionTo(PracticeSession.Status.SOLVED)).isTrue();
    }

    @Test
    void failedMatchStartupBecomesTerminalAndStopsBothBoards() {
        var notifier = new Fakes.Notifier();
        var first = new RegisteredPlayer(1, "alice", "fox", 1000);
        var second = new RegisteredPlayer(2, "bob", "owl", 1000);
        var puzzle = SudokuPuzzle.of(Difficulty.EASY, CompetitiveMatchTest.START, CompetitiveMatchTest.SOLUTION);
        var match = new CompetitiveMatch("failed-start", GameMode.RANKED, puzzle, first, second,
                new MatchTimings(0, 60_000, 200), notifier, new Fakes.Recorder(),
                work -> { throw new java.util.concurrent.RejectedExecutionException("Executor stopped"); }, Clock.systemUTC());
        var closed = new java.util.concurrent.atomic.AtomicInteger();
        match.setOnClose(closed::incrementAndGet);
        match.run();
        assertThat(match.getStatus()).isEqualTo(CompetitiveMatch.MatchStatus.CANCELLED);
        assertThat(match.isOver()).isTrue();
        assertThat(match.isAcceptingMoves()).isFalse();
        assertThat(match.getGame1().isRunning()).isFalse();
        assertThat(match.getGame2().isRunning()).isFalse();
        assertThat(closed.get()).isEqualTo(1);
        assertThat(match.stateFor(first.getPlayerID()).get("status")).isEqualTo("cancelled");
    }

    @Test
    void leavingPracticeStopsTheWorkerAndCannotBeRestarted() throws Exception {
        var notifier = new Fakes.Notifier();
        var player = new RegisteredPlayer(1, "alice", "fox", 1000);
        var puzzle = SudokuPuzzle.of(Difficulty.EASY, CompetitiveMatchTest.START, CompetitiveMatchTest.SOLUTION);
        try (var threads = Executors.newVirtualThreadPerTaskExecutor()) {
            var session = new PracticeSession("practice-1", player, puzzle, new MatchTimings(0, 60_000, 200),
                    notifier, new Fakes.Recorder(), threads, Clock.systemUTC());
            CountDownLatch closed = new CountDownLatch(1);
            session.setOnClose(closed::countDown);
            assertThat(session.getStatus()).isEqualTo(PracticeSession.Status.CREATED);
            assertThat(session.isAcceptingMoves()).isFalse();
            threads.execute(session);
            notifier.await(player.getPlayerID(), "practice.started", WAIT);
            assertThat(session.getStatus()).isEqualTo(PracticeSession.Status.PLAYING);
            session.forfeit(player.getPlayerID());
            assertThat(closed.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(session.getStatus()).isEqualTo(PracticeSession.Status.LEFT);
            assertThat(session.isOver()).isTrue();
            assertThat(session.isAcceptingMoves()).isFalse();
            assertThat(session.getGame().isRunning()).isFalse();
            session.run();
            assertThat(session.getStatus()).isEqualTo(PracticeSession.Status.LEFT);
        }
    }

    @Test
    void solvedPracticeStopsAcceptingMovesBeforeRecordingAndRecordsOnce() throws Exception {
        var notifier = new Fakes.Notifier();
        var player = new RegisteredPlayer(1, "alice", "fox", 1000);
        String solution = CompetitiveMatchTest.SOLUTION;
        var puzzle = SudokuPuzzle.of(Difficulty.EASY, "0" + solution.substring(1), solution);
        CountDownLatch recording = new CountDownLatch(1), release = new CountDownLatch(1), closed = new CountDownLatch(1);
        var count = new java.util.concurrent.atomic.AtomicInteger();
        MatchRecorder recorder = new MatchRecorder() {
            public void matchStarted(CompetitiveMatch match) { }
            public java.util.Map<String, PlayerOutcome> recordResult(CompetitiveMatch match, MatchResult result) { return java.util.Map.of(); }
            public PlayerOutcome recordPractice(PracticeSession session, long duration) {
                count.incrementAndGet();
                recording.countDown();
                try { release.await(5, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                return null;
            }
        };
        try (var threads = Executors.newVirtualThreadPerTaskExecutor()) {
            var session = new PracticeSession("practice-2", player, puzzle, new MatchTimings(0, 60_000, 200),
                    notifier, recorder, threads, Clock.systemUTC());
            session.setOnClose(closed::countDown);
            threads.execute(session);
            notifier.await(player.getPlayerID(), "practice.started", WAIT);
            session.submitMove(player.getPlayerID(), 0, 0, solution.charAt(0) - '0');
            assertThat(recording.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(session.getStatus()).isEqualTo(PracticeSession.Status.FINISHING);
            assertThat(session.isAcceptingMoves()).isFalse();
            assertThat(session.stateFor(player.getPlayerID()).get("outcomeFinal")).isEqualTo(false);
            session.onSolved(session.getGame(), System.currentTimeMillis());
            release.countDown();
            assertThat(closed.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(session.getStatus()).isEqualTo(PracticeSession.Status.SOLVED);
            assertThat(session.stateFor(player.getPlayerID()).get("outcomeFinal")).isEqualTo(true);
            assertThat(count.get()).isEqualTo(1);
        } finally {
            release.countDown();
        }
    }
}

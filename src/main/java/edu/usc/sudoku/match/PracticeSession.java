package edu.usc.sudoku.match;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import edu.usc.sudoku.game.MoveResult;
import edu.usc.sudoku.game.SudokuGame;
import edu.usc.sudoku.player.Player;
import edu.usc.sudoku.puzzle.SudokuPuzzle;

/**
 * A solo practice puzzle. It uses the same {@link SudokuGame} engine as matches, so every move is
 * still checked on the server, and solving it awards XP.
 */
public class PracticeSession implements Runnable, GameSession, SudokuGame.Listener {

    private static final Logger log = LoggerFactory.getLogger(PracticeSession.class);
    private static final long TICK_MILLIS = 250;

    private sealed interface Event permits Solved, Leave, Disconnected, Reconnected {
    }

    private record Solved(long at) implements Event {
    }

    private record Leave() implements Event {
    }

    private record Disconnected() implements Event {
    }

    private record Reconnected() implements Event {
    }

    private final String sessionId;
    private final Player player;
    private final SudokuPuzzle puzzle;
    private final SudokuGame game;
    private final MatchTimings timings;
    private final PlayerNotifier notifier;
    private final MatchRecorder recorder;
    private final Executor threads;
    private final Clock clock;
    private final BlockingQueue<Event> events = new LinkedBlockingQueue<>();

    /** The session thread owns transitions; readers observe one coherent lifecycle value. */
    public enum Status {
        CREATED, PLAYING, FINISHING, SOLVED, LEFT, ABANDONED, STOPPED;

        public boolean isTerminal() {
            return this == SOLVED || this == LEFT || this == ABANDONED || this == STOPPED;
        }

        public boolean canTransitionTo(Status next) {
            return switch (this) {
                case CREATED -> next == PLAYING || next == STOPPED;
                case PLAYING -> next == FINISHING || next == LEFT || next == ABANDONED || next == STOPPED;
                case FINISHING -> next == SOLVED || next == STOPPED;
                default -> false;
            };
        }
    }

    private volatile Status status = Status.CREATED;
    private volatile Msg resultMessage;
    private volatile long startTime;
    private volatile Runnable onClose = () -> { };

    public PracticeSession(String sessionId, Player player, SudokuPuzzle puzzle, MatchTimings timings,
                           PlayerNotifier notifier, MatchRecorder recorder, Executor threads, Clock clock) {
        this.sessionId = sessionId;
        this.player = player;
        this.puzzle = puzzle;
        this.timings = timings;
        this.notifier = notifier;
        this.recorder = recorder;
        this.threads = threads;
        this.clock = clock;
        this.game = new SudokuGame(puzzle, player, this);
    }

    public void setOnClose(Runnable onClose) {
        this.onClose = onClose == null ? () -> { } : onClose;
    }

    @Override
    public void run() {
        if (!begin()) return;
        Thread.currentThread().setName("practice-" + sessionId);
        Long disconnectedAt = null;
        try {
            threads.execute(() -> {
                Thread.currentThread().setName("game-" + sessionId);
                game.run();
            });
            notifier.send(player.getPlayerID(), Msg.of("practice.started")
                    .with("sessionId", sessionId)
                    .with("mode", GameMode.PRACTICE.id())
                    .with("difficulty", puzzle.getDifficulty().id())
                    .with("puzzle", puzzle.givensString())
                    .with("total", puzzle.cellsToFill())
                    .with("you", Msg.player(player, false)));
            while (true) {
                Event event = events.poll(TICK_MILLIS, TimeUnit.MILLISECONDS);
                long now = clock.millis();
                if (event instanceof Solved solved) {
                    transitionTo(Status.FINISHING);
                    finish(solved.at() - startTime);
                    transitionTo(Status.SOLVED);
                    break;
                } else if (event instanceof Leave) {
                    transitionTo(Status.LEFT);
                    notifier.send(player.getPlayerID(), Msg.of("practice.left").with("sessionId", sessionId));
                    break;
                } else if (event instanceof Disconnected) {
                    if (!notifier.isConnected(player.getPlayerID())) {
                        disconnectedAt = now;
                    }
                } else if (event instanceof Reconnected) {
                    disconnectedAt = null;
                    notifier.send(player.getPlayerID(), stateFor(player.getPlayerID()));
                }
                if (disconnectedAt != null && now - disconnectedAt >= timings.reconnectGraceMillis()) {
                    transitionTo(Status.ABANDONED);
                    break; // the player left; nothing to save for an unsolved practice puzzle
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            if (!status.isTerminal()) transitionTo(Status.STOPPED);
            game.stop();
            onClose.run();
        }
    }

    private synchronized boolean begin() {
        if (status != Status.CREATED) return false;
        startTime = clock.millis();
        transitionTo(Status.PLAYING);
        return true;
    }

    private void transitionTo(Status next) {
        if (!status.canTransitionTo(next)) {
            throw new IllegalStateException("Invalid practice transition: " + status + " -> " + next);
        }
        status = next;
    }

    public Status getStatus() {
        return status;
    }

    private void finish(long durationMillis) {
        PlayerOutcome outcome = null;
        try {
            outcome = recorder.recordPractice(this, durationMillis);
        } catch (RuntimeException e) {
            log.error("Could not save practice session {}", sessionId, e);
        }
        Msg message = Msg.of("practice.over")
                .with("sessionId", sessionId)
                .with("result", "solved")
                .with("durationMs", durationMillis)
                .with("mistakes", game.getMistakes());
        if (outcome != null) {
            message.with("xpGained", outcome.xpGained())
                    .with("level", outcome.level())
                    .with("achievements", outcome.achievements());
        }
        resultMessage = message;
        notifier.send(player.getPlayerID(), message);
    }

    @Override
    public boolean isAcceptingMoves() {
        return status == Status.PLAYING;
    }

    @Override
    public void onMoveApplied(SudokuGame source, MoveResult result) {
        notifier.send(player.getPlayerID(), Msg.of("move.result")
                .with("matchId", sessionId)
                .with("row", result.row())
                .with("col", result.col())
                .with("value", result.value())
                .with("correct", result.correct())
                .with("conflict", result.conflict())
                .with("correctCells", result.correctCells())
                .with("total", result.cellsToFill())
                .with("mistakes", result.mistakes())
                .with("solved", result.solved()));
    }

    @Override
    public void onMoveRejected(SudokuGame source, int row, int col, String reason) {
        notifier.send(player.getPlayerID(), Msg.of("move.rejected").with("matchId", sessionId)
                .with("row", row).with("col", col).with("reason", reason));
    }

    @Override
    public void onSolved(SudokuGame source, long solvedAtMillis) {
        events.offer(new Solved(solvedAtMillis));
    }

    @Override
    public boolean submitMove(String playerId, int row, int col, int value) {
        return submit(playerId, row, col, value, false);
    }

    @Override
    public boolean submitErase(String playerId, int row, int col) {
        return submit(playerId, row, col, 0, true);
    }

    private boolean submit(String playerId, int row, int col, int value, boolean erase) {
        if (!player.getPlayerID().equals(playerId)) {
            return false;
        }
        if (!isAcceptingMoves() || !(erase ? game.submitErase(row, col) : game.submitMove(row, col, value))) {
            onMoveRejected(game, row, col, isAcceptingMoves() ? "Too many moves at once. Slow down a little."
                    : "This puzzle is finished.");
            return false;
        }
        return true;
    }

    @Override
    public void forfeit(String playerId) {
        if (player.getPlayerID().equals(playerId)) {
            events.offer(new Leave());
        }
    }

    @Override
    public void playerDisconnected(String playerId) {
        if (player.getPlayerID().equals(playerId)) {
            events.offer(new Disconnected());
        }
    }

    @Override
    public void playerReconnected(String playerId) {
        if (player.getPlayerID().equals(playerId)) {
            events.offer(new Reconnected());
        }
    }

    @Override
    public Map<String, Object> stateFor(String playerId) {
        String board = game.getBoardSnapshot();
        List<Integer> incorrect = new ArrayList<>();
        for (int i = 0; i < 81; i++) {
            int value = board.charAt(i) - '0';
            if (value != 0 && !puzzle.isGiven(i / 9, i % 9) && value != puzzle.solutionAt(i / 9, i % 9)) {
                incorrect.add(i);
            }
        }
        return Msg.of("match.state")
                .with("matchId", sessionId)
                .with("mode", GameMode.PRACTICE.id())
                .with("difficulty", puzzle.getDifficulty().id())
                .with("status", status.isTerminal() ? "completed" : "in_progress")
                .with("outcomeFinal", resultMessage != null)
                .with("outcome", resultMessage)
                .with("puzzle", puzzle.givensString())
                .with("board", board)
                .with("incorrect", incorrect)
                .with("mistakes", game.getMistakes())
                .with("correctCells", game.getProgress().correctCells())
                .with("total", puzzle.cellsToFill())
                .with("you", Msg.player(player, false))
                .with("elapsedMs", clock.millis() - startTime)
                .with("countdownMs", 0);
    }

    @Override
    public boolean isOver() {
        return status.isTerminal();
    }

    @Override
    public String getSessionId() {
        return sessionId;
    }

    @Override
    public boolean involves(String playerId) {
        return player.getPlayerID().equals(playerId);
    }

    public Player getPlayer() {
        return player;
    }

    public SudokuPuzzle getPuzzle() {
        return puzzle;
    }

    public SudokuGame getGame() {
        return game;
    }
}

package edu.usc.sudoku.match;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import edu.usc.sudoku.game.MoveResult;
import edu.usc.sudoku.game.SudokuGame;
import edu.usc.sudoku.player.Player;
import edu.usc.sudoku.puzzle.Difficulty;
import edu.usc.sudoku.puzzle.SudokuPuzzle;

/**
 * A one-on-one match: two players race to solve the same puzzle on their own boards.
 *
 * <p><b>Threading.</b> The match runs on its own thread and starts one more thread per player
 * ({@link SudokuGame}). Everything that can decide the match (a solved board, a forfeit, a
 * disconnect, the clock) arrives as an event on one {@link BlockingQueue} and is handled by the match
 * thread alone, so the outcome is decided exactly once, in arrival order, even when both players
 * finish at nearly the same moment. WebSocket threads only enqueue work and return immediately.
 */
public class CompetitiveMatch implements Runnable, GameSession, SudokuGame.Listener {

    /** Lifecycle of a match; {@link #dbValue()} is the value stored in {@code matches.status}. */
    public enum MatchStatus {
        WAITING("waiting"),
        IN_PROGRESS("in_progress"),
        FINISHED("completed"),
        ABANDONED("abandoned");

        private final String dbValue;

        MatchStatus(String dbValue) {
            this.dbValue = dbValue;
        }

        public String dbValue() {
            return dbValue;
        }
    }

    private static final Logger log = LoggerFactory.getLogger(CompetitiveMatch.class);
    private static final long TICK_MILLIS = 200;

    private sealed interface Event permits Solved, Forfeit, Disconnected, Reconnected {
    }

    private record Solved(SudokuGame game, long at) implements Event {
    }

    private record Forfeit(String playerId) implements Event {
    }

    private record Disconnected(String playerId) implements Event {
    }

    private record Reconnected(String playerId) implements Event {
    }

    private final String matchID;
    private final GameMode mode;
    private final SudokuPuzzle puzzle;
    private final Player player1;
    private final Player player2;
    private final SudokuGame game1;
    private final SudokuGame game2;
    private final MatchTimings timings;
    private final PlayerNotifier notifier;
    private final MatchRecorder recorder;
    private final Executor threads;
    private final Clock clock;
    private final long createdAt;

    private final BlockingQueue<Event> events = new LinkedBlockingQueue<>();
    private final Map<String, Long> disconnectedSince = new ConcurrentHashMap<>();
    private final AtomicReference<MatchResult> outcome = new AtomicReference<>();
    private final CountDownLatch finished = new CountDownLatch(1);

    private volatile MatchStatus status = MatchStatus.WAITING;
    private volatile long startTime;
    private volatile long currentTime;
    private volatile Map<String, PlayerOutcome> recordedOutcomes = Map.of();
    private volatile Runnable onClose = () -> { };

    public CompetitiveMatch(String matchID, GameMode mode, SudokuPuzzle puzzle, Player player1, Player player2,
                            MatchTimings timings, PlayerNotifier notifier, MatchRecorder recorder,
                            Executor threads, Clock clock) {
        if (mode == GameMode.PRACTICE) {
            throw new IllegalArgumentException("Practice games are not matches.");
        }
        if (player1.equals(player2)) {
            throw new IllegalArgumentException("A player cannot be matched against themselves.");
        }
        if (mode == GameMode.RANKED && (player1.isGuest() || player2.isGuest())) {
            throw new IllegalArgumentException("Ranked matches need two registered players.");
        }
        this.matchID = matchID;
        this.mode = mode;
        this.puzzle = puzzle;
        this.player1 = player1;
        this.player2 = player2;
        this.timings = timings;
        this.notifier = notifier;
        this.recorder = recorder;
        this.threads = threads;
        this.clock = clock;
        this.createdAt = clock.millis();
        this.currentTime = createdAt;
        // Both games share the same puzzle; each keeps its own board.
        this.game1 = new SudokuGame(puzzle, player1, this);
        this.game2 = new SudokuGame(puzzle, player2, this);
    }

    /** Called by the registry so the match can unregister itself when it ends. */
    public void setOnClose(Runnable onClose) {
        this.onClose = onClose == null ? () -> { } : onClose;
    }

    @Override
    public void run() {
        Thread.currentThread().setName("match-" + matchID);
        try {
            for (Player player : List.of(player1, player2)) {
                if (!notifier.isConnected(player.getPlayerID())) {
                    disconnectedSince.put(player.getPlayerID(), clock.millis());
                }
            }
            startMatch();
            while (outcome.get() == null) {
                Event event = events.poll(TICK_MILLIS, TimeUnit.MILLISECONDS);
                currentTime = clock.millis();
                if (event != null) {
                    handle(event);
                }
                checkGameOver();
            }
            updatePlayerStats();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt(); // server shutting down; the match is cancelled at next startup
        } catch (RuntimeException e) {
            log.error("Match {} failed", matchID, e);
            Msg error = Msg.of("error").with("matchId", matchID)
                    .with("message", "The match stopped because of a server error.");
            notifier.send(player1.getPlayerID(), error);
            notifier.send(player2.getPlayerID(), error);
        } finally {
            game1.stop();
            game2.stop();
            finished.countDown();
            onClose.run();
        }
    }

    /**
     * Announces the pairing, waits out the countdown (still handling forfeits and disconnects), then
     * starts both players' game threads at the same moment.
     */
    public void startMatch() throws InterruptedException {
        boolean ranked = mode == GameMode.RANKED;
        for (Player me : List.of(player1, player2)) {
            Player them = opponentOf(me);
            notifier.send(me.getPlayerID(), Msg.of("match.found")
                    .with("matchId", matchID)
                    .with("mode", mode.id())
                    .with("difficulty", getDifficulty().id())
                    .with("puzzle", puzzle.givensString())
                    .with("total", puzzle.cellsToFill())
                    .with("you", Msg.player(me, ranked))
                    .with("opponent", Msg.player(them, ranked))
                    .with("countdownMs", timings.countdownMillis())
                    .with("timeLimitMs", timings.timeLimitMillis()));
        }
        long countdownEnds = createdAt + timings.countdownMillis();
        while (outcome.get() == null) {
            long wait = countdownEnds - clock.millis();
            if (wait <= 0) {
                break;
            }
            Event event = events.poll(Math.min(wait, TICK_MILLIS), TimeUnit.MILLISECONDS);
            currentTime = clock.millis();
            if (event != null) {
                handle(event);
            }
            checkGameOver();
        }
        if (outcome.get() != null) {
            return;
        }
        startTime = clock.millis();
        currentTime = startTime;
        status = MatchStatus.IN_PROGRESS;
        try {
            recorder.matchStarted(this);
        } catch (RuntimeException e) {
            log.warn("Could not record the start of match {}", matchID, e);
        }
        threads.execute(named(game1, "game-" + matchID + "-p1"));
        threads.execute(named(game2, "game-" + matchID + "-p2"));
        Msg started = Msg.of("match.started").with("matchId", matchID).with("elapsedMs", 0)
                .with("timeLimitMs", timings.timeLimitMillis());
        notifier.send(player1.getPlayerID(), started);
        notifier.send(player2.getPlayerID(), started);
    }

    private void handle(Event event) {
        switch (event) {
            case Solved solved -> {
                if (status == MatchStatus.IN_PROGRESS) {
                    Player winner = solved.game().getPlayer();
                    outcome.compareAndSet(null, new MatchResult(winner, opponentOf(winner),
                            solved.at() - startTime, EndReason.SOLVED));
                }
            }
            case Forfeit forfeit -> {
                Player quitter = playerById(forfeit.playerId());
                if (quitter != null) {
                    outcome.compareAndSet(null, new MatchResult(opponentOf(quitter), quitter, elapsed(), EndReason.FORFEIT));
                }
            }
            case Disconnected gone -> {
                Player player = playerById(gone.playerId());
                if (player != null && !notifier.isConnected(gone.playerId())
                        && disconnectedSince.putIfAbsent(gone.playerId(), currentTime) == null) {
                    notifier.send(opponentOf(player).getPlayerID(), Msg.of("opponent.status")
                            .with("matchId", matchID).with("connected", false)
                            .with("graceMs", timings.reconnectGraceMillis()));
                }
            }
            case Reconnected back -> {
                Player player = playerById(back.playerId());
                if (player != null) {
                    if (disconnectedSince.remove(back.playerId()) != null) {
                        notifier.send(opponentOf(player).getPlayerID(), Msg.of("opponent.status")
                                .with("matchId", matchID).with("connected", true));
                    }
                    notifier.send(back.playerId(), stateFor(back.playerId()));
                }
            }
        }
    }

    /**
     * Decides the match if a disconnected player's grace period has run out or the time limit has
     * passed. Returns whether the match is over.
     */
    public boolean checkGameOver() {
        if (outcome.get() != null) {
            return true;
        }
        long now = currentTime;
        List<Player> leavers = new ArrayList<>(2);
        for (Player player : List.of(player1, player2)) {
            Long since = disconnectedSince.get(player.getPlayerID());
            if (since != null && now - since >= timings.reconnectGraceMillis()) {
                leavers.add(player);
            }
        }
        if (leavers.size() == 2) {
            outcome.compareAndSet(null, MatchResult.draw(elapsed(), EndReason.ABANDONED));
        } else if (leavers.size() == 1) {
            Player leaver = leavers.get(0);
            outcome.compareAndSet(null, new MatchResult(opponentOf(leaver), leaver, elapsed(), EndReason.ABANDONED));
        }
        if (status == MatchStatus.IN_PROGRESS && now - startTime >= timings.timeLimitMillis()) {
            int correct1 = game1.getProgress().correctCells();
            int correct2 = game2.getProgress().correctCells();
            MatchResult byProgress = correct1 == correct2
                    ? MatchResult.draw(elapsed(), EndReason.TIME_LIMIT)
                    : correct1 > correct2
                            ? new MatchResult(player1, player2, elapsed(), EndReason.TIME_LIMIT)
                            : new MatchResult(player2, player1, elapsed(), EndReason.TIME_LIMIT);
            outcome.compareAndSet(null, byProgress);
        }
        return outcome.get() != null;
    }

    /** Stops both games, saves the result (ratings, XP, achievements) and tells both players. */
    private void updatePlayerStats() {
        MatchResult result = outcome.get();
        status = result.getReason() == EndReason.ABANDONED ? MatchStatus.ABANDONED : MatchStatus.FINISHED;
        game1.stop();
        game2.stop();
        currentTime = clock.millis();
        Map<String, PlayerOutcome> saved;
        try {
            saved = recorder.recordResult(this, result);
        } catch (RuntimeException e) {
            log.error("Could not save the result of match {}", matchID, e);
            saved = Map.of();
        }
        recordedOutcomes = saved;
        for (Player me : List.of(player1, player2)) {
            notifier.send(me.getPlayerID(), matchOverMessage(me, result, saved.get(me.getPlayerID())));
        }
        log.info("Match {} ({} {}) ended: {}", matchID, mode.id(), getDifficulty().id(), result);
    }

    private Msg matchOverMessage(Player me, MatchResult result, PlayerOutcome saved) {
        String verdict = result.isNoContest() ? "no_contest"
                : result.isDraw() ? "draw"
                : result.getWinner().equals(me) ? "win" : "loss";
        Msg message = Msg.of("match.over")
                .with("matchId", matchID)
                .with("result", verdict)
                .with("reason", result.getReason().id())
                .with("winner", result.isDraw() ? null : result.getWinner().getUsername())
                .with("durationMs", result.getCompletionTime())
                .with("mistakes", gameFor(me.getPlayerID()).getMistakes())
                .with("opponentProgress", Msg.progress(otherGame(gameFor(me.getPlayerID())).getProgress()));
        if (saved != null) {
            message.with("ratingBefore", saved.ratingBefore())
                    .with("ratingAfter", saved.ratingAfter())
                    .with("ratingChange", saved.ratingChange())
                    .with("xpGained", saved.xpGained())
                    .with("level", saved.level())
                    .with("achievements", saved.achievements());
        }
        return message;
    }

    // ---------------------------------------------------------------- SudokuGame.Listener (game threads)

    @Override
    public boolean isAcceptingMoves() {
        return status == MatchStatus.IN_PROGRESS && outcome.get() == null;
    }

    @Override
    public void onMoveApplied(SudokuGame game, MoveResult result) {
        notifier.send(game.getPlayer().getPlayerID(), Msg.of("move.result")
                .with("matchId", matchID)
                .with("row", result.row())
                .with("col", result.col())
                .with("value", result.value())
                .with("correct", result.correct())
                .with("conflict", result.conflict())
                .with("correctCells", result.correctCells())
                .with("total", result.cellsToFill())
                .with("mistakes", result.mistakes())
                .with("solved", result.solved()));
        notifier.send(opponentOf(game.getPlayer()).getPlayerID(), Msg.of("opponent.progress")
                .with("matchId", matchID)
                .with("progress", Msg.progress(game.getProgress())));
    }

    @Override
    public void onMoveRejected(SudokuGame game, int row, int col, String reason) {
        notifier.send(game.getPlayer().getPlayerID(), rejection(row, col, reason));
    }

    @Override
    public void onSolved(SudokuGame game, long solvedAtMillis) {
        events.offer(new Solved(game, solvedAtMillis));
    }

    // ---------------------------------------------------------------- GameSession (WebSocket threads)

    @Override
    public boolean submitMove(String playerId, int row, int col, int value) {
        return submit(playerId, row, col, value, false);
    }

    @Override
    public boolean submitErase(String playerId, int row, int col) {
        return submit(playerId, row, col, 0, true);
    }

    private boolean submit(String playerId, int row, int col, int value, boolean erase) {
        SudokuGame game = gameFor(playerId);
        if (game == null) {
            return false;
        }
        if (!isAcceptingMoves()) {
            notifier.send(playerId, rejection(row, col,
                    status == MatchStatus.WAITING ? "The match hasn't started yet." : "The match is over."));
            return false;
        }
        boolean queued = erase ? game.submitErase(row, col) : game.submitMove(row, col, value);
        if (!queued) {
            notifier.send(playerId, rejection(row, col, "Too many moves at once. Slow down a little."));
            return false;
        }
        return true;
    }

    @Override
    public void forfeit(String playerId) {
        events.offer(new Forfeit(playerId));
    }

    @Override
    public void playerDisconnected(String playerId) {
        events.offer(new Disconnected(playerId));
    }

    @Override
    public void playerReconnected(String playerId) {
        events.offer(new Reconnected(playerId));
    }

    @Override
    public Map<String, Object> stateFor(String playerId) {
        SudokuGame mine = gameFor(playerId);
        if (mine == null) {
            return Msg.of("error").with("message", "You are not in this match.");
        }
        Player me = mine.getPlayer();
        Player them = opponentOf(me);
        boolean ranked = mode == GameMode.RANKED;
        String board = mine.getBoardSnapshot();
        List<Integer> incorrect = new ArrayList<>();
        for (int i = 0; i < 81; i++) {
            int value = board.charAt(i) - '0';
            if (value != 0 && !puzzle.isGiven(i / 9, i % 9) && value != puzzle.solutionAt(i / 9, i % 9)) {
                incorrect.add(i);
            }
        }
        long now = clock.millis();
        return Msg.of("match.state")
                .with("matchId", matchID)
                .with("mode", mode.id())
                .with("difficulty", getDifficulty().id())
                .with("status", status.dbValue())
                .with("puzzle", puzzle.givensString())
                .with("board", board)
                .with("incorrect", incorrect)
                .with("mistakes", mine.getMistakes())
                .with("correctCells", mine.getProgress().correctCells())
                .with("total", puzzle.cellsToFill())
                .with("you", Msg.player(me, ranked))
                .with("opponent", Msg.player(them, ranked))
                .with("opponentProgress", Msg.progress(otherGame(mine).getProgress()))
                .with("opponentConnected", notifier.isConnected(them.getPlayerID()))
                .with("elapsedMs", status == MatchStatus.IN_PROGRESS ? now - startTime : 0)
                .with("countdownMs", status == MatchStatus.WAITING
                        ? Math.max(0, createdAt + timings.countdownMillis() - now) : 0)
                .with("timeLimitMs", timings.timeLimitMillis());
    }

    @Override
    public boolean isOver() {
        return outcome.get() != null;
    }

    @Override
    public String getSessionId() {
        return matchID;
    }

    @Override
    public boolean involves(String playerId) {
        return player1.getPlayerID().equals(playerId) || player2.getPlayerID().equals(playerId);
    }

    // ---------------------------------------------------------------- accessors

    /** The decided result, or {@code null} while the match is still being played. */
    public MatchResult getResult() {
        return outcome.get();
    }

    /** Waits for the match thread to finish (used by tests). */
    public boolean awaitFinish(Duration timeout) throws InterruptedException {
        return finished.await(timeout.toMillis(), TimeUnit.MILLISECONDS);
    }

    public String getMatchID() {
        return matchID;
    }

    public GameMode getMode() {
        return mode;
    }

    public Difficulty getDifficulty() {
        return puzzle.getDifficulty();
    }

    public SudokuPuzzle getPuzzle() {
        return puzzle;
    }

    public Player getPlayer1() {
        return player1;
    }

    public Player getPlayer2() {
        return player2;
    }

    public SudokuGame getGame1() {
        return game1;
    }

    public SudokuGame getGame2() {
        return game2;
    }

    public MatchStatus getStatus() {
        return status;
    }

    public long getStartTime() {
        return startTime;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public Map<String, PlayerOutcome> getRecordedOutcomes() {
        return recordedOutcomes;
    }

    public SudokuGame gameFor(String playerId) {
        if (player1.getPlayerID().equals(playerId)) {
            return game1;
        }
        if (player2.getPlayerID().equals(playerId)) {
            return game2;
        }
        return null;
    }

    private SudokuGame otherGame(SudokuGame game) {
        return game == game1 ? game2 : game1;
    }

    private Player playerById(String playerId) {
        SudokuGame game = gameFor(playerId);
        return game == null ? null : game.getPlayer();
    }

    private Player opponentOf(Player player) {
        return player.equals(player1) ? player2 : player1;
    }

    private long elapsed() {
        return status == MatchStatus.IN_PROGRESS ? Math.max(0, currentTime - startTime) : 0;
    }

    private Msg rejection(int row, int col, String reason) {
        return Msg.of("move.rejected").with("matchId", matchID).with("row", row).with("col", col)
                .with("reason", reason);
    }

    private static Runnable named(Runnable task, String name) {
        return () -> {
            Thread.currentThread().setName(name);
            task.run();
        };
    }
}

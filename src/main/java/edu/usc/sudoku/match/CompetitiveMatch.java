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
import edu.usc.sudoku.game.SharedBoardGame;
import edu.usc.sudoku.game.SharedBoardGame.Score;
import edu.usc.sudoku.game.SharedBoardGame.SharedMove;
import edu.usc.sudoku.game.SharedBoardGame.Snapshot;
import edu.usc.sudoku.game.SudokuGame;
import edu.usc.sudoku.player.Player;
import edu.usc.sudoku.puzzle.Difficulty;
import edu.usc.sudoku.puzzle.SudokuPuzzle;

/**
 * A one-on-one match: two players race to solve the same puzzle on their own boards or, in
 * {@link GameMode#SHARED shared-board mode}, compete for the cells of a single board.
 *
 * <p><b>Threading.</b> The match runs on its own thread and starts one more thread per player
 * ({@link SudokuGame}), or one thread for the shared board ({@link SharedBoardGame}). Everything that can decide the match (a solved board, a forfeit, a
 * disconnect, the clock) arrives as an event on one {@link BlockingQueue} and is handled by the match
 * thread alone, so the outcome is decided exactly once, in arrival order, even when both players
 * finish at nearly the same moment. WebSocket threads only enqueue work and return immediately.
 *
 * <p><b>Previews.</b> Before an individual-board match, both players are asked whether to allow
 * previews. Only if both agree may each player, a limited number of times, look at which cells the
 * opponent has filled (never the numbers) for a few seconds. Votes and preview requests are events
 * too, so the match thread counts them exactly once.
 */
public class CompetitiveMatch implements Runnable, GameSession, SudokuGame.Listener, SharedBoardGame.Listener {

    /** Lifecycle of a match; {@link #dbValue()} is the value stored in {@code matches.status}. */
    public enum MatchStatus {
        WAITING("waiting"),
        IN_PROGRESS("in_progress"),
        FINISHED("completed"),
        ABANDONED("abandoned"),
        CANCELLED("cancelled"); // interrupted/failed worker; startup cancels the unfinished DB row

        private final String dbValue;

        MatchStatus(String dbValue) {
            this.dbValue = dbValue;
        }

        public String dbValue() {
            return dbValue;
        }

        public boolean isTerminal() {
            return this == FINISHED || this == ABANDONED || this == CANCELLED;
        }

        public boolean canTransitionTo(MatchStatus next) {
            return switch (this) {
                case WAITING -> next == IN_PROGRESS || next == FINISHED || next == ABANDONED || next == CANCELLED;
                case IN_PROGRESS -> next == FINISHED || next == ABANDONED || next == CANCELLED;
                case FINISHED, ABANDONED, CANCELLED -> false;
            };
        }
    }

    private static final Logger log = LoggerFactory.getLogger(CompetitiveMatch.class);
    private static final long TICK_MILLIS = 200;

    private sealed interface Event permits Solved, BoardFull, Forfeit, Disconnected, Reconnected, PreviewVote,
            PreviewRequest {
    }

    private record PreviewVote(String playerId, boolean allow) implements Event {
    }

    private record PreviewRequest(String playerId) implements Event {
    }

    private record BoardFull() implements Event {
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
    private final SudokuGame game1;      // null in shared-board mode
    private final SudokuGame game2;      // null in shared-board mode
    private final SharedBoardGame shared; // null unless shared-board mode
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
    public enum ResultPhase { PENDING, RECORDING, READY }

    private volatile ResultPhase resultPhase = ResultPhase.PENDING;
    private volatile Map<String, PlayerOutcome> recordedOutcomes = Map.of();
    private volatile Runnable onClose = () -> { };
    private volatile long countdownEnds = Long.MAX_VALUE;

    // Previews: offered on individual boards when the vote is configured; votes and uses are only
    // changed by the match thread and read by others (stateFor).
    public enum PreviewStatus { NOT_OFFERED, VOTING, ENABLED, DISABLED }

    private volatile PreviewStatus previewStatus;
    private final Map<String, Boolean> previewVotes = new ConcurrentHashMap<>();
    private final Map<String, Integer> previewsLeft = new ConcurrentHashMap<>();

    public CompetitiveMatch(String matchID, GameMode mode, SudokuPuzzle puzzle, Player player1, Player player2,
                            MatchTimings timings, PlayerNotifier notifier, MatchRecorder recorder,
                            Executor threads, Clock clock) {
        if (mode == GameMode.PRACTICE) {
            throw new IllegalArgumentException("Practice games are not matches.");
        }
        if (player1.equals(player2)) {
            throw new IllegalArgumentException("A player cannot be matched against themselves.");
        }
        if (mode.isRated() && (player1.isGuest() || player2.isGuest())) {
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
        if (mode == GameMode.SHARED) {
            // One board that both players fill in.
            this.game1 = null;
            this.game2 = null;
            this.shared = new SharedBoardGame(puzzle, player1, player2, this);
        } else {
            // Both games share the same puzzle; each keeps its own board.
            this.game1 = new SudokuGame(puzzle, player1, this);
            this.game2 = new SudokuGame(puzzle, player2, this);
            this.shared = null;
        }
        // On a shared board you already see everything, so previews are only for individual boards.
        this.previewStatus = shared == null && timings.previewVoteMillis() > 0
                ? PreviewStatus.VOTING : PreviewStatus.NOT_OFFERED;
    }

    /** Whether both players play on one shared board. */
    public boolean isShared() {
        return shared != null;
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
            if (!status.isTerminal()) transitionTo(MatchStatus.CANCELLED);
            stopBoards();
            finished.countDown();
            onClose.run();
        }
    }

    /**
     * Announces the pairing, collects the "allow previews?" answers (when offered), waits out the
     * countdown (still handling forfeits and disconnects), then starts both players' game threads at
     * the same moment.
     */
    public void startMatch() throws InterruptedException {
        boolean ranked = mode.isRated();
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
                    .with("timeLimitMs", timings.timeLimitMillis())
                    .with("previews", Msg.object()
                            .with("offered", previewsOffered())
                            .with("voteMs", previewsOffered() ? timings.previewVoteMillis() : 0)
                            .with("uses", timings.previewUses())
                            .with("durationMs", timings.previewMillis())));
        }
        long voteEnds = createdAt + timings.previewVoteMillis();
        countdownEnds = previewsOffered() ? Long.MAX_VALUE : createdAt + timings.countdownMillis();
        while (outcome.get() == null) {
            long now = clock.millis();
            if (previewStatus == PreviewStatus.VOTING && (previewVotes.size() == 2 || now >= voteEnds)) {
                decidePreviews(now); // the countdown starts once both have answered or time is up
            }
            long wait = (previewStatus == PreviewStatus.VOTING ? voteEnds : countdownEnds) - now;
            if (previewStatus != PreviewStatus.VOTING && wait <= 0) {
                break;
            }
            Event event = events.poll(Math.max(1, Math.min(wait, TICK_MILLIS)), TimeUnit.MILLISECONDS);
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
        transitionTo(MatchStatus.IN_PROGRESS);
        try {
            recorder.matchStarted(this);
        } catch (RuntimeException e) {
            log.warn("Could not record the start of match {}", matchID, e);
        }
        if (shared != null) {
            threads.execute(named(shared, "board-" + matchID));
        } else {
            threads.execute(named(game1, "game-" + matchID + "-p1"));
            threads.execute(named(game2, "game-" + matchID + "-p2"));
        }
        Msg started = Msg.of("match.started").with("matchId", matchID).with("elapsedMs", 0)
                .with("timeLimitMs", timings.timeLimitMillis());
        notifier.send(player1.getPlayerID(), started);
        notifier.send(player2.getPlayerID(), started);
    }

    private void transitionTo(MatchStatus next) {
        if (!status.canTransitionTo(next)) {
            throw new IllegalStateException("Invalid match transition: " + status + " -> " + next);
        }
        status = next;
    }

    private boolean previewsOffered() {
        return previewStatus != PreviewStatus.NOT_OFFERED;
    }

    public PreviewStatus getPreviewStatus() {
        return previewStatus;
    }

    /** Closes the vote: previews are on only if both players said yes; no answer counts as no. */
    private void decidePreviews(long now) {
        Boolean vote1 = previewVotes.get(player1.getPlayerID());
        Boolean vote2 = previewVotes.get(player2.getPlayerID());
        previewStatus = Boolean.TRUE.equals(vote1) && Boolean.TRUE.equals(vote2)
                ? PreviewStatus.ENABLED : PreviewStatus.DISABLED;
        if (previewStatus == PreviewStatus.ENABLED) {
            previewsLeft.put(player1.getPlayerID(), timings.previewUses());
            previewsLeft.put(player2.getPlayerID(), timings.previewUses());
        }
        countdownEnds = now + timings.countdownMillis();
        for (Player me : List.of(player1, player2)) {
            notifier.send(me.getPlayerID(), Msg.of("previews.decided")
                    .with("matchId", matchID)
                    .with("enabled", previewStatus == PreviewStatus.ENABLED)
                    .with("uses", previewStatus == PreviewStatus.ENABLED ? timings.previewUses() : 0)
                    .with("durationMs", timings.previewMillis())
                    .with("yourVote", previewVotes.get(me.getPlayerID()))
                    .with("opponentVote", previewVotes.get(opponentOf(me).getPlayerID()))
                    .with("countdownMs", timings.countdownMillis()));
        }
    }

    /** Shows a player which cells the opponent has filled, if they still have a preview left. */
    private void preview(String playerId) {
        Player me = playerById(playerId);
        if (me == null) {
            return;
        }
        int left = previewsLeft.getOrDefault(playerId, 0);
        String problem = previewStatus != PreviewStatus.ENABLED ? "Previews are off for this match."
                : status != MatchStatus.IN_PROGRESS || outcome.get() != null ? "Previews work only while the match is on."
                : left <= 0 ? "You've used all your previews." : null;
        if (problem != null) {
            notifier.send(playerId, Msg.of("preview.rejected").with("matchId", matchID).with("reason", problem));
            return;
        }
        previewsLeft.put(playerId, left - 1);
        SudokuGame theirs = otherGame(gameFor(playerId));
        notifier.send(playerId, Msg.of("preview.show")
                .with("matchId", matchID)
                .with("cells", previewOf(theirs))
                .with("progress", Msg.progress(theirs.getProgress()))
                .with("durationMs", timings.previewMillis())
                .with("usesLeft", left - 1));
        notifier.send(opponentOf(me).getPlayerID(), Msg.of("preview.used")
                .with("matchId", matchID)
                .with("by", me.getUsername())
                .with("usesLeft", left - 1));
    }

    /**
     * A board's progress without its numbers: per cell 'g' for a starting number, '1' for a correct
     * entry, '2' for a wrong entry, '0' for empty.
     */
    private String previewOf(SudokuGame game) {
        String board = game.getBoardSnapshot();
        StringBuilder cells = new StringBuilder(81);
        for (int i = 0; i < 81; i++) {
            int row = i / 9;
            int col = i % 9;
            int value = board.charAt(i) - '0';
            cells.append(puzzle.isGiven(row, col) ? 'g' : value == 0 ? '0'
                    : value == puzzle.solutionAt(row, col) ? '1' : '2');
        }
        return cells.toString();
    }

    private Msg previewState(String playerId) {
        long now = clock.millis();
        return Msg.object()
                .with("offered", previewsOffered())
                .with("voting", previewStatus == PreviewStatus.VOTING)
                .with("voteMsLeft", previewStatus == PreviewStatus.VOTING ? Math.max(0, createdAt + timings.previewVoteMillis() - now) : 0)
                .with("yourVote", previewVotes.get(playerId))
                .with("enabled", previewStatus == PreviewStatus.ENABLED)
                .with("uses", timings.previewUses())
                .with("usesLeft", previewsLeft.getOrDefault(playerId, 0))
                .with("durationMs", timings.previewMillis());
    }

    private void handle(Event event) {
        switch (event) {
            case PreviewVote vote -> {
                if (previewStatus == PreviewStatus.VOTING && playerById(vote.playerId()) != null) {
                    previewVotes.putIfAbsent(vote.playerId(), vote.allow()); // the first answer counts
                }
            }
            case PreviewRequest request -> preview(request.playerId());
            case Solved solved -> {
                if (status == MatchStatus.IN_PROGRESS) {
                    Player winner = solved.game().getPlayer();
                    outcome.compareAndSet(null, new MatchResult(winner, opponentOf(winner),
                            solved.at() - startTime, EndReason.SOLVED));
                }
            }
            case BoardFull full -> {
                if (status == MatchStatus.IN_PROGRESS) {
                    outcome.compareAndSet(null, byScore(EndReason.BOARD_FULL));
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
        if (status == MatchStatus.IN_PROGRESS && now - startTime >= timings.timeLimitMillis() && shared != null) {
            outcome.compareAndSet(null, byScore(EndReason.TIME_LIMIT));
        } else if (status == MatchStatus.IN_PROGRESS && now - startTime >= timings.timeLimitMillis()) {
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

    /** Shared board: the higher score ({@code entries - mistakes}) wins; then fewer mistakes; else a draw. */
    private MatchResult byScore(EndReason reason) {
        Snapshot board = shared.getSnapshot();
        int comparison = Score.compare(board.score1(), board.score2());
        if (comparison == 0) {
            return MatchResult.draw(elapsed(), reason);
        }
        return comparison > 0 ? new MatchResult(player1, player2, elapsed(), reason)
                : new MatchResult(player2, player1, elapsed(), reason);
    }

    private void stopBoards() {
        if (shared != null) {
            shared.stop();
        } else {
            game1.stop();
            game2.stop();
        }
    }

    /** Stops both games, saves the result (ratings, XP, achievements) and tells both players. */
    private void updatePlayerStats() {
        resultPhase = ResultPhase.RECORDING;
        MatchResult result = outcome.get();
        transitionTo(result.getReason() == EndReason.ABANDONED ? MatchStatus.ABANDONED : MatchStatus.FINISHED);
        stopBoards();
        currentTime = clock.millis();
        Map<String, PlayerOutcome> saved;
        try {
            saved = recorder.recordResult(this, result);
        } catch (RuntimeException e) {
            log.error("Could not save the result of match {}", matchID, e);
            saved = Map.of();
        }
        recordedOutcomes = saved;
        resultPhase = ResultPhase.READY;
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
                .with("mistakes", mistakesFor(slotOf(me.getPlayerID())));
        if (shared != null) {
            Snapshot board = shared.getSnapshot();
            int mine = slotOf(me.getPlayerID());
            message.with("score", Msg.score(board.scoreOf(mine)))
                    .with("opponentScore", Msg.score(board.scoreOf(3 - mine)));
        } else {
            message.with("opponentProgress", Msg.progress(otherGame(gameFor(me.getPlayerID())).getProgress()));
        }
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

    // ---------------------------------------------------------------- SharedBoardGame.Listener (board thread)

    /**
     * The mover gets a {@code move.result} for their entry; the opponent sees the same change (a
     * claimed cell, a wrong entry or an erase) with {@code board.update}.
     */
    @Override
    public void onSharedMove(SharedBoardGame game, SharedMove move) {
        Player mover = move.slot() == 1 ? player1 : player2;
        Player other = opponentOf(mover);
        Score mine = move.scoreOf(move.slot());
        Score theirs = move.scoreOf(3 - move.slot());
        notifier.send(mover.getPlayerID(), Msg.of("move.result")
                .with("matchId", matchID)
                .with("row", move.row())
                .with("col", move.col())
                .with("value", move.value())
                .with("correct", move.claimed())
                .with("conflict", false)
                .with("correctCells", mine.entries())
                .with("total", move.total())
                .with("mistakes", mine.mistakes())
                .with("solved", false)
                .with("filled", move.filled())
                .with("score", Msg.score(mine))
                .with("opponentScore", Msg.score(theirs)));
        notifier.send(other.getPlayerID(), Msg.of("board.update")
                .with("matchId", matchID)
                .with("row", move.row())
                .with("col", move.col())
                .with("value", move.value())
                .with("correct", move.claimed())
                .with("filled", move.filled())
                .with("total", move.total())
                .with("score", Msg.score(theirs))
                .with("opponentScore", Msg.score(mine)));
    }

    @Override
    public void onSharedMoveRejected(SharedBoardGame game, int slot, int row, int col, String reason) {
        notifier.send((slot == 1 ? player1 : player2).getPlayerID(), rejection(row, col, reason));
    }

    @Override
    public void onBoardFull(SharedBoardGame game) {
        events.offer(new BoardFull());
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
        int slot = slotOf(playerId);
        SudokuGame game = gameFor(playerId);
        if (slot == 0 || (shared == null && game == null)) {
            return false;
        }
        if (!isAcceptingMoves()) {
            notifier.send(playerId, rejection(row, col,
                    status == MatchStatus.WAITING ? "The match hasn't started yet." : "The match is over."));
            return false;
        }
        boolean queued = shared != null
                ? (erase ? shared.submitErase(slot, row, col) : shared.submitMove(slot, row, col, value))
                : (erase ? game.submitErase(row, col) : game.submitMove(row, col, value));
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
    public void votePreviews(String playerId, boolean allow) {
        if (!previewsOffered()) {
            throw new IllegalStateException("Previews aren't offered in this match.");
        }
        events.offer(new PreviewVote(playerId, allow));
    }

    @Override
    public void requestPreview(String playerId) {
        events.offer(new PreviewRequest(playerId));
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
        if (shared != null) {
            return sharedStateFor(playerId);
        }
        SudokuGame mine = gameFor(playerId);
        if (mine == null) {
            return Msg.of("error").with("message", "You are not in this match.");
        }
        Player me = mine.getPlayer();
        Player them = opponentOf(me);
        boolean ranked = mode.isRated();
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
                .with("outcomeFinal", resultPhase == ResultPhase.READY)
                .with("outcome", outcome.get() == null ? null : matchOverMessage(me, outcome.get(), recordedOutcomes.get(playerId)))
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
                .with("countdownMs", countdownLeft(now))
                .with("timeLimitMs", timings.timeLimitMillis())
                .with("previews", previewState(me.getPlayerID()));
    }

    /** Shared board after a reload: everything on the board, who entered it (from this player's view) and scores. */
    private Map<String, Object> sharedStateFor(String playerId) {
        int slot = slotOf(playerId);
        if (slot == 0) {
            return Msg.of("error").with("message", "You are not in this match.");
        }
        Player me = slot == 1 ? player1 : player2;
        Player them = opponentOf(me);
        Snapshot board = shared.getSnapshot();

        Score mine = board.scoreOf(slot);
        long now = clock.millis();
        return Msg.of("match.state")
                .with("matchId", matchID)
                .with("mode", mode.id())
                .with("difficulty", getDifficulty().id())
                .with("status", status.dbValue())
                .with("outcomeFinal", resultPhase == ResultPhase.READY)
                .with("outcome", outcome.get() == null ? null : matchOverMessage(me, outcome.get(), recordedOutcomes.get(playerId)))
                .with("puzzle", puzzle.givensString())
                .with("board", board.visibleBoard())
                .with("owners", relativeTo(board.owners(), slot))
                .with("wrongBy", relativeTo(board.wrongBy(), slot))
                .with("incorrect", board.wrongCells())
                .with("mistakes", mine.mistakes())
                .with("correctCells", mine.entries())
                .with("filled", board.filled())
                .with("total", puzzle.cellsToFill())
                .with("score", Msg.score(mine))
                .with("opponentScore", Msg.score(board.scoreOf(3 - slot)))
                .with("you", Msg.player(me, true))
                .with("opponent", Msg.player(them, true))
                .with("opponentConnected", notifier.isConnected(them.getPlayerID()))
                .with("elapsedMs", status == MatchStatus.IN_PROGRESS ? now - startTime : 0)
                .with("countdownMs", countdownLeft(now))
                .with("timeLimitMs", timings.timeLimitMillis());
    }

    /** Countdown left before play starts; 0 once started (and while players are still answering). */
    private long countdownLeft(long now) {
        long ends = countdownEnds;
        return status == MatchStatus.WAITING && ends != Long.MAX_VALUE ? Math.max(0, ends - now) : 0;
    }

    /** Rewrites a per-cell slot string ('1'/'2') so that 1 means this player and 2 the opponent. */
    private static String relativeTo(String slots, int slot) {
        StringBuilder relative = new StringBuilder(slots.length());
        for (int i = 0; i < slots.length(); i++) {
            int owner = slots.charAt(i) - '0';
            relative.append(owner == 0 ? '0' : owner == slot ? '1' : '2');
        }
        return relative.toString();
    }

    @Override
    public boolean isOver() {
        return status.isTerminal() || outcome.get() != null;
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

    /** The shared board, or {@code null} unless this is a shared-board match. */
    public SharedBoardGame getSharedBoard() {
        return shared;
    }

    /** Final board of player {@code slot} (1 or 2); in shared-board mode, the shared board. */
    public String boardSnapshotFor(int slot) {
        if (shared != null) {
            return shared.getSnapshot().board();
        }
        return (slot == 1 ? game1 : game2).getBoardSnapshot();
    }

    /** Wrong answers entered by player {@code slot} (1 or 2). */
    public int mistakesFor(int slot) {
        if (shared != null) {
            return shared.getSnapshot().scoreOf(slot).mistakes();
        }
        return (slot == 1 ? game1 : game2).getMistakes();
    }

    /** 1 or 2 for a player in this match, 0 for anyone else. */
    public int slotOf(String playerId) {
        if (player1.getPlayerID().equals(playerId)) {
            return 1;
        }
        return player2.getPlayerID().equals(playerId) ? 2 : 0;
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

    /** The player's own game, or {@code null} for anyone else (and always in shared-board mode). */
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
        int slot = slotOf(playerId);
        return slot == 0 ? null : slot == 1 ? player1 : player2;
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

package edu.usc.sudoku.game;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;

import edu.usc.sudoku.player.Player;
import edu.usc.sudoku.puzzle.SudokuPuzzle;

/**
 * One player's game: their own board for the shared puzzle.
 *
 * <p>Each {@code SudokuGame} runs on its own thread. Network threads hand moves to it through a
 * {@link BlockingQueue}; the game thread applies them one at a time, checks each against the solved
 * board, and reports back to its {@link Listener} (the match). The board is only ever touched by the
 * game thread, so the two players' boards are updated in parallel without locks, and other threads
 * read progress through immutable, {@code volatile} snapshots.
 */
public class SudokuGame implements Runnable {

    /** Receives the results of this game's moves; implemented by the match or practice session. */
    public interface Listener {
        /** Whether moves may currently be applied (false before the countdown ends or after the match). */
        boolean isAcceptingMoves();

        void onMoveApplied(SudokuGame game, MoveResult result);

        void onMoveRejected(SudokuGame game, int row, int col, String reason);

        void onSolved(SudokuGame game, long solvedAtMillis);
    }

    private static final int MAX_PENDING_MOVES = 128;
    private static final Move STOP = new Move(-1, -1, -1, false);

    private record Move(int row, int col, int value, boolean erase) {
    }

    private final Player myPlayer;
    private final SudokuPuzzle myPuzzle;
    private final SudokuBoard currBoard;
    private final Listener listener;
    private final BlockingQueue<Move> inbox = new LinkedBlockingQueue<>(MAX_PENDING_MOVES);

    private final WorkerLifecycle lifecycle = new WorkerLifecycle();
    public enum PuzzleStatus { EDITING, SOLVED }

    private volatile PuzzleStatus puzzleStatus = PuzzleStatus.EDITING;
    private volatile int mistakes;
    private volatile String boardSnapshot;
    private volatile BoardProgress progress;

    public SudokuGame(SudokuPuzzle puzzle, Player player) {
        this(puzzle, player, null);
    }

    public SudokuGame(SudokuPuzzle puzzle, Player player, Listener listener) {
        this.myPuzzle = puzzle;
        this.myPlayer = player;
        this.listener = listener;
        this.currBoard = new SudokuBoard(puzzle);
        this.boardSnapshot = currBoard.toCompactString();
        this.progress = BoardProgress.of(currBoard, puzzle);
    }

    /**
     * Queues an answer (1-9) from a network thread. Returns {@code false} if the game has stopped or
     * the player is sending moves faster than they can be processed.
     */
    public boolean submitMove(int row, int col, int value) {
        return lifecycle.acceptsWork() && inbox.offer(new Move(row, col, value, false));
    }

    /** Queues an erase from a network thread. */
    public boolean submitErase(int row, int col) {
        return lifecycle.acceptsWork() && inbox.offer(new Move(row, col, 0, true));
    }

    /** Stops the game thread after any move it is currently applying. */
    public void stop() {
        lifecycle.stop();
        inbox.clear();
        inbox.offer(STOP);
    }

    @Override
    public void run() {
        if (!lifecycle.start()) return;
        try {
            while (lifecycle.acceptsWork()) {
                Move move = inbox.take();
                if (move == STOP) {
                    break;
                }
                process(move);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            stop();
        }
    }

    private void process(Move move) {
        if (listener != null && !listener.isAcceptingMoves()) {
            listener.onMoveRejected(this, move.row(), move.col(), "The match isn't accepting moves right now.");
            return;
        }
        MoveResult result;
        try {
            result = move.erase() ? erase(move.row(), move.col()) : play(move.row(), move.col(), move.value());
        } catch (IllegalArgumentException | IllegalStateException | IndexOutOfBoundsException e) {
            if (listener != null) {
                listener.onMoveRejected(this, move.row(), move.col(), e.getMessage());
            }
            return;
        }
        if (listener != null) {
            listener.onMoveApplied(this, result);
            if (result.solved()) {
                listener.onSolved(this, System.currentTimeMillis());
            }
        }
    }

    /**
     * Enters or changes an answer. Used by the game thread, and by unit tests without a thread.
     *
     * @throws IndexOutOfBoundsException if the cell is off the board
     * @throws IllegalArgumentException  if the value is not 1-9 (0 and 10 are rejected)
     * @throws IllegalStateException     if the cell is a starting number or the puzzle is already solved
     */
    public MoveResult play(int row, int col, int value) {
        if (value < 1 || value > 9) {
            throw new IllegalArgumentException("Enter a number from 1 to 9.");
        }
        return apply(row, col, value);
    }

    /**
     * Erases an answer.
     *
     * @throws IndexOutOfBoundsException if the cell is off the board
     * @throws IllegalStateException     if the cell is a starting number or the puzzle is already solved
     */
    public MoveResult erase(int row, int col) {
        return apply(row, col, 0);
    }

    private MoveResult apply(int row, int col, int value) {
        if (isSolved()) {
            throw new IllegalStateException("This puzzle is already solved.");
        }
        Cell cell = currBoard.getCell(row, col);
        if (cell.isFixed()) {
            throw new IllegalStateException("Starting numbers can't be changed.");
        }
        int previous = currBoard.updateBoard(value, row, col);
        boolean correct = SudokuValidator.matchesSolution(myPuzzle, row, col, value);
        boolean conflict = value != 0 && !SudokuValidator.isValidMove(currBoard, value, row, col);
        if (value != 0 && !correct && value != previous) {
            mistakes++;
        }
        progress = BoardProgress.of(currBoard, myPuzzle);
        boardSnapshot = currBoard.toCompactString();
        if (checkCompletion()) puzzleStatus = PuzzleStatus.SOLVED;
        return new MoveResult(row, col, value, previous, correct, conflict,
                progress.correctCells(), progress.cellsToFill(), mistakes, isSolved());
    }

    /** The puzzle is complete when every cell matches the solved board. */
    public boolean checkCompletion() {
        for (int r = 0; r < 9; r++) {
            for (int c = 0; c < 9; c++) {
                if (currBoard.getValue(r, c) != myPuzzle.solutionAt(r, c)) {
                    return false;
                }
            }
        }
        return true;
    }

    /** The live board; only safe to use from the game thread or before the game starts. */
    public SudokuBoard getBoard() {
        return currBoard;
    }

    public Player getPlayer() {
        return myPlayer;
    }

    public SudokuPuzzle getPuzzle() {
        return myPuzzle;
    }

    public boolean isSolved() {
        return puzzleStatus == PuzzleStatus.SOLVED;
    }

    public int getMistakes() {
        return mistakes;
    }

    /** Latest board as 81 digits; safe to read from any thread. */
    public String getBoardSnapshot() {
        return boardSnapshot;
    }

    /** Latest progress; safe to read from any thread. */
    public BoardProgress getProgress() {
        return progress;
    }

    public boolean isRunning() {
        return lifecycle.acceptsWork();
    }
}

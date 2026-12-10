package edu.usc.sudoku.game;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;

import edu.usc.sudoku.player.Player;
import edu.usc.sudoku.puzzle.SudokuPuzzle;

/**
 * Shared-board mode: one board that both players of a match fill in.
 *
 * <p>Both players see every change. The first correct entry in a cell claims it for that player and
 * locks it. A wrong entry stays on the board (shown as wrong to both players) until either player
 * types over it or the player who made it erases it; each wrong entry costs its player a point.
 * A player's score is {@code entries - mistakes} (see {@link Score}).
 *
 * <p><b>Threading.</b> The board runs on its own thread. Both players' moves go into one
 * {@link BlockingQueue} and are applied one at a time, so when both players enter the same cell at
 * nearly the same moment, the move that reached the queue first claims it and the other is rejected.
 * The board is only touched by this thread; other threads read the latest {@link Snapshot}.
 */
public class SharedBoardGame implements Runnable {

    /** Receives the results of moves; implemented by the match. Called on the board thread. */
    public interface Listener {
        /** Whether moves may currently be applied (false before the countdown ends or after the match). */
        boolean isAcceptingMoves();

        void onSharedMove(SharedBoardGame game, SharedMove move);

        void onSharedMoveRejected(SharedBoardGame game, int slot, int row, int col, String reason);

        /** Every empty cell has been claimed. */
        void onBoardFull(SharedBoardGame game);
    }

    /**
     * One player's standing. A wrong entry costs as much as a correct entry earns, so guessing
     * numbers until one is accepted loses points on average.
     *
     * @param entries  cells this player claimed (correct entries)
     * @param mistakes wrong entries this player made
     */
    public record Score(int entries, int mistakes) {

        public int points() {
            return entries - mistakes;
        }

        /**
         * Positive if {@code a} beats {@code b}, negative if {@code b} wins, 0 for a draw: the higher
         * score wins, and on equal scores the player with fewer mistakes wins.
         */
        public static int compare(Score a, Score b) {
            int byPoints = Integer.compare(a.points(), b.points());
            return byPoints != 0 ? byPoints : Integer.compare(b.mistakes(), a.mistakes());
        }
    }

    /**
     * Outcome of one accepted move.
     *
     * @param slot    1 or 2: the player who moved
     * @param value   the value entered, 0 for an erase
     * @param claimed whether the entry was correct and claimed the cell (otherwise a wrong entry or an erase)
     * @param score1  player 1's score after the move
     * @param score2  player 2's score after the move
     * @param filled  claimed cells on the board after the move
     * @param total   empty cells in the starting puzzle
     */
    public record SharedMove(int slot, int row, int col, int value, boolean claimed, Score score1, Score score2,
                             int filled, int total) {

        public Score scoreOf(int playerSlot) {
            return playerSlot == 1 ? score1 : score2;
        }
    }

    /**
     * A consistent view of the board for other threads.
     *
     * @param board       81 digits: starting numbers and claimed cells, 0 elsewhere
     * @param owners      81 characters: '1' or '2' for a claimed cell, '0' otherwise
     * @param wrongValues 81 digits: the wrong entry in each unclaimed cell, 0 if none
     * @param wrongBy     81 characters: '1' or '2' for the player who made that wrong entry, '0' if none
     */
    public record Snapshot(String board, String owners, String wrongValues, String wrongBy, Score score1, Score score2,
                           int filled, int total) {

        public Score scoreOf(int slot) {
            return slot == 1 ? score1 : score2;
        }

        /** What both players see: starting numbers, claimed cells and wrong entries. */
        public String visibleBoard() {
            char[] cells = board.toCharArray();
            for (int i = 0; i < cells.length; i++) {
                if (wrongValues.charAt(i) != '0') {
                    cells[i] = wrongValues.charAt(i);
                }
            }
            return new String(cells);
        }

        /** Cells holding a wrong entry, in cell order. */
        public List<Integer> wrongCells() {
            List<Integer> cells = new ArrayList<>();
            for (int i = 0; i < wrongValues.length(); i++) {
                if (wrongValues.charAt(i) != '0') {
                    cells.add(i);
                }
            }
            return cells;
        }
    }

    private static final int MAX_PENDING_MOVES = 256;
    private static final Move STOP = new Move(0, -1, -1, -1, false);

    private record Move(int slot, int row, int col, int value, boolean erase) {
    }

    private final SudokuPuzzle puzzle;
    private final Player player1;
    private final Player player2;
    private final Listener listener;
    private final SudokuBoard board;
    private final int[] owners = new int[81];
    private final int[] entries = new int[3];
    private final int[] mistakes = new int[3];
    /** The wrong entry in each unclaimed cell (0 if none) and who made it; board thread only. */
    private final int[] wrongValue = new int[81];
    private final int[] wrongBy = new int[81];
    private final BlockingQueue<Move> inbox = new LinkedBlockingQueue<>(MAX_PENDING_MOVES);

    private final WorkerLifecycle lifecycle = new WorkerLifecycle();
    private volatile Snapshot snapshot;
    private int filled;

    public SharedBoardGame(SudokuPuzzle puzzle, Player player1, Player player2, Listener listener) {
        this.puzzle = puzzle;
        this.player1 = player1;
        this.player2 = player2;
        this.listener = listener;
        this.board = new SudokuBoard(puzzle);
        publish();
    }

    /** Queues an answer (1-9) from a network thread for player {@code slot} (1 or 2). */
    public boolean submitMove(int slot, int row, int col, int value) {
        return lifecycle.acceptsWork() && inbox.offer(new Move(slot, row, col, value, false));
    }

    /** Queues an erase of the player's own wrong entry. */
    public boolean submitErase(int slot, int row, int col) {
        return lifecycle.acceptsWork() && inbox.offer(new Move(slot, row, col, 0, true));
    }

    /** Stops the board thread after any move it is currently applying. */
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
            listener.onSharedMoveRejected(this, move.slot(), move.row(), move.col(),
                    "The match isn't accepting moves right now.");
            return;
        }
        SharedMove result;
        try {
            result = move.erase() ? erase(move.slot(), move.row(), move.col())
                    : play(move.slot(), move.row(), move.col(), move.value());
        } catch (IllegalArgumentException | IllegalStateException | IndexOutOfBoundsException e) {
            if (listener != null) {
                listener.onSharedMoveRejected(this, move.slot(), move.row(), move.col(), e.getMessage());
            }
            return;
        }
        if (listener != null) {
            listener.onSharedMove(this, result);
            if (isFull()) {
                listener.onBoardFull(this);
            }
        }
    }

    /**
     * Enters an answer for player {@code slot}. Used by the board thread, and by unit tests without a thread.
     *
     * @throws IndexOutOfBoundsException if the cell is off the board
     * @throws IllegalArgumentException  if the slot is not 1 or 2, or the value is not 1-9
     * @throws IllegalStateException     if the cell is a starting number or already claimed, or the board is full
     */
    public SharedMove play(int slot, int row, int col, int value) {
        checkSlot(slot);
        if (value < 1 || value > 9) {
            throw new IllegalArgumentException("Enter a number from 1 to 9.");
        }
        int index = checkEditable(row, col);
        if (value == puzzle.solutionAt(row, col)) {
            board.updateBoard(value, row, col);
            owners[index] = slot;
            entries[slot]++;
            filled++;
            wrongValue[index] = 0; // a correct entry replaces any wrong one in the cell
            wrongBy[index] = 0;
            return publish(slot, row, col, value, true);
        }
        if (wrongBy[index] != slot || wrongValue[index] != value) {
            mistakes[slot]++; // re-entering your own wrong number is not a new mistake
        }
        wrongValue[index] = value; // replaces any wrong entry already there, from either player
        wrongBy[index] = slot;
        return publish(slot, row, col, value, false);
    }

    /**
     * Erases player {@code slot}'s wrong entry in a cell. Claimed cells and the opponent's entries
     * can't be erased (the opponent's wrong entry can be typed over).
     *
     * @throws IndexOutOfBoundsException if the cell is off the board
     * @throws IllegalStateException     if the cell is a starting number, claimed, or holds the opponent's entry
     */
    public SharedMove erase(int slot, int row, int col) {
        checkSlot(slot);
        int index = checkEditable(row, col);
        if (wrongBy[index] != 0 && wrongBy[index] != slot) {
            throw new IllegalStateException("You can only erase your own entries.");
        }
        wrongValue[index] = 0;
        wrongBy[index] = 0;
        return publish(slot, row, col, 0, false);
    }

    private int checkEditable(int row, int col) {
        if (isFull()) {
            throw new IllegalStateException("The board is already full.");
        }
        board.getCell(row, col); // throws if off the board
        if (puzzle.isGiven(row, col)) {
            throw new IllegalStateException("Starting numbers can't be changed.");
        }
        int index = row * 9 + col;
        int owner = owners[index];
        if (owner != 0) {
            throw new IllegalStateException(owner == 1 || owner == 2
                    ? playerIn(owner).getUsername() + " already claimed that cell."
                    : "That cell is already claimed.");
        }
        return index;
    }

    private static void checkSlot(int slot) {
        if (slot != 1 && slot != 2) {
            throw new IllegalArgumentException("Unknown player.");
        }
    }

    private SharedMove publish(int slot, int row, int col, int value, boolean claimed) {
        Snapshot now = publish();
        return new SharedMove(slot, row, col, value, claimed, now.score1(), now.score2(), now.filled(), now.total());
    }

    private Snapshot publish() {
        snapshot = new Snapshot(board.toCompactString(), digits(owners), digits(wrongValue), digits(wrongBy),
                new Score(entries[1], mistakes[1]), new Score(entries[2], mistakes[2]), filled, puzzle.cellsToFill());
        return snapshot;
    }

    private static String digits(int[] values) {
        StringBuilder text = new StringBuilder(values.length);
        for (int value : values) {
            text.append((char) ('0' + value));
        }
        return text.toString();
    }

    private Player playerIn(int slot) {
        return slot == 1 ? player1 : player2;
    }

    // ---------------------------------------------------------------- reads (any thread)

    /** Whether every empty cell has been claimed. */
    public boolean isFull() {
        return snapshot.filled() >= snapshot.total();
    }

    /** Latest board, owners and scores; safe to read from any thread. */
    public Snapshot getSnapshot() {
        return snapshot;
    }

    public SudokuPuzzle getPuzzle() {
        return puzzle;
    }

    public boolean isRunning() {
        return lifecycle.acceptsWork();
    }
}

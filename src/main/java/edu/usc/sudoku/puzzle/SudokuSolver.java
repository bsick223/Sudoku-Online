package edu.usc.sudoku.puzzle;

/**
 * Backtracking Sudoku solver used to verify that generated puzzles have exactly one solution.
 *
 * <p>Candidates for each row, column and 3x3 box are tracked as bit masks, and the search always
 * branches on the empty cell with the fewest candidates (the "minimum remaining values" heuristic),
 * which keeps even 22-clue uniqueness checks to a few milliseconds. The solver is stateless and
 * safe to share between threads.
 */
public final class SudokuSolver {

    /** Counting stops here by default: for uniqueness we only need to know 0, 1, or "more than one". */
    public static final int DEFAULT_LIMIT = 2;

    private static final int ALL_DIGITS = 0b11_1111_1110; // bits 1..9

    /**
     * Counts the solutions of {@code board}, stopping once {@link #DEFAULT_LIMIT} have been found.
     *
     * @return 0 (unsolvable or contradictory clues), 1 (unique), or 2 (two or more)
     */
    public int countSolutions(int[][] board) {
        return countSolutions(board, DEFAULT_LIMIT);
    }

    /** Counts solutions, stopping at {@code limit}. The board is not modified. */
    public int countSolutions(int[][] board, int limit) {
        if (limit < 1) {
            throw new IllegalArgumentException("limit must be at least 1");
        }
        State state = State.from(board);
        if (state == null) {
            return 0;
        }
        int[] found = {0};
        countSolutionsRecursive(state, limit, found);
        return found[0];
    }

    /**
     * Solves {@code board} in place.
     *
     * @return {@code true} if a solution was written into the board, {@code false} if none exists
     */
    public boolean solve(int[][] board) {
        State state = State.from(board);
        if (state == null || !solveRecursive(state)) {
            return false;
        }
        for (int i = 0; i < 81; i++) {
            board[i / 9][i % 9] = state.cells[i];
        }
        return true;
    }

    private void countSolutionsRecursive(State state, int limit, int[] found) {
        int cell = findEmptyCell(state);
        if (cell < 0) {
            found[0]++;
            return;
        }
        int candidates = state.candidates(cell);
        while (candidates != 0 && found[0] < limit) {
            int bit = candidates & -candidates;
            candidates ^= bit;
            int digit = Integer.numberOfTrailingZeros(bit);
            state.place(cell, digit);
            countSolutionsRecursive(state, limit, found);
            state.remove(cell, digit);
        }
    }

    private boolean solveRecursive(State state) {
        int cell = findEmptyCell(state);
        if (cell < 0) {
            return true;
        }
        int candidates = state.candidates(cell);
        while (candidates != 0) {
            int bit = candidates & -candidates;
            candidates ^= bit;
            int digit = Integer.numberOfTrailingZeros(bit);
            state.place(cell, digit);
            if (solveRecursive(state)) {
                return true;
            }
            state.remove(cell, digit);
        }
        return false;
    }

    /**
     * Returns the empty cell with the fewest candidates, or -1 when the board is full.
     * A cell with zero candidates is returned immediately so the caller backtracks at once.
     */
    private int findEmptyCell(State state) {
        int best = -1;
        int bestCount = 10;
        for (int i = 0; i < 81; i++) {
            if (state.cells[i] != 0) {
                continue;
            }
            int count = Integer.bitCount(state.candidates(i));
            if (count < bestCount) {
                best = i;
                bestCount = count;
                if (count <= 1) {
                    break;
                }
            }
        }
        return best;
    }

    /** Mutable search state: cell values plus the digits already used in each unit. */
    private static final class State {
        final int[] cells = new int[81];
        final int[] rowUsed = new int[9];
        final int[] colUsed = new int[9];
        final int[] boxUsed = new int[9];

        /** Returns {@code null} if the clues already break a Sudoku rule. */
        static State from(int[][] board) {
            if (board == null || board.length != 9) {
                throw new IllegalArgumentException("Board must be 9x9.");
            }
            State state = new State();
            for (int r = 0; r < 9; r++) {
                if (board[r] == null || board[r].length != 9) {
                    throw new IllegalArgumentException("Board must be 9x9.");
                }
                for (int c = 0; c < 9; c++) {
                    int value = board[r][c];
                    if (value < 0 || value > 9) {
                        throw new IllegalArgumentException("Cell values must be 0-9.");
                    }
                    if (value == 0) {
                        continue;
                    }
                    int cell = r * 9 + c;
                    if (((state.rowUsed[r] | state.colUsed[c] | state.boxUsed[box(cell)]) & (1 << value)) != 0) {
                        return null;
                    }
                    state.place(cell, value);
                }
            }
            return state;
        }

        int candidates(int cell) {
            return ~(rowUsed[cell / 9] | colUsed[cell % 9] | boxUsed[box(cell)]) & ALL_DIGITS;
        }

        void place(int cell, int digit) {
            int bit = 1 << digit;
            cells[cell] = digit;
            rowUsed[cell / 9] |= bit;
            colUsed[cell % 9] |= bit;
            boxUsed[box(cell)] |= bit;
        }

        void remove(int cell, int digit) {
            int mask = ~(1 << digit);
            cells[cell] = 0;
            rowUsed[cell / 9] &= mask;
            colUsed[cell % 9] &= mask;
            boxUsed[box(cell)] &= mask;
        }

        static int box(int cell) {
            return (cell / 27) * 3 + (cell % 9) / 3;
        }
    }
}

package edu.usc.sudoku.game;

import edu.usc.sudoku.puzzle.SudokuPuzzle;

/**
 * Standard Sudoku rule checks: each row, column and 3x3 box may contain each of 1-9 only once.
 */
public final class SudokuValidator {

    private static final int ALL_DIGITS = 0b11_1111_1110; // bits 1..9

    private SudokuValidator() {
    }

    /**
     * Whether {@code value} may sit at (row, col) without repeating a number in the same row,
     * column or box. The cell's own current value is ignored.
     */
    public static boolean isValidMove(SudokuBoard board, int value, int row, int col) {
        if (value < 1 || value > 9 || row < 0 || row > 8 || col < 0 || col > 8) {
            return false;
        }
        for (int i = 0; i < 9; i++) {
            if (i != col && board.getValue(row, i) == value) {
                return false;
            }
            if (i != row && board.getValue(i, col) == value) {
                return false;
            }
        }
        int boxRow = row - row % 3;
        int boxCol = col - col % 3;
        for (int r = boxRow; r < boxRow + 3; r++) {
            for (int c = boxCol; c < boxCol + 3; c++) {
                if ((r != row || c != col) && board.getValue(r, c) == value) {
                    return false;
                }
            }
        }
        return true;
    }

    /** A board is solved when every cell is filled and no row, column or box repeats a number. */
    public static boolean isSolved(SudokuBoard board) {
        return isSolved(board.toArray());
    }

    public static boolean isSolved(int[][] grid) {
        if (grid == null || grid.length != 9) {
            return false;
        }
        int[] rows = new int[9];
        int[] cols = new int[9];
        int[] boxes = new int[9];
        for (int r = 0; r < 9; r++) {
            if (grid[r] == null || grid[r].length != 9) {
                return false;
            }
            for (int c = 0; c < 9; c++) {
                int value = grid[r][c];
                if (value < 1 || value > 9) {
                    return false; // empty or out of range
                }
                int bit = 1 << value;
                int box = (r / 3) * 3 + c / 3;
                if ((rows[r] & bit) != 0 || (cols[c] & bit) != 0 || (boxes[box] & bit) != 0) {
                    return false;
                }
                rows[r] |= bit;
                cols[c] |= bit;
                boxes[box] |= bit;
            }
        }
        for (int i = 0; i < 9; i++) {
            if (rows[i] != ALL_DIGITS || cols[i] != ALL_DIGITS || boxes[i] != ALL_DIGITS) {
                return false;
            }
        }
        return true;
    }

    /** Whether a player's answer matches the puzzle's solution at that cell. */
    public static boolean matchesSolution(SudokuPuzzle puzzle, int row, int col, int value) {
        return value >= 1 && value <= 9 && puzzle.solutionAt(row, col) == value;
    }
}

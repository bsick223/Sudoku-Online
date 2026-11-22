package edu.usc.sudoku.game;

import edu.usc.sudoku.puzzle.SudokuPuzzle;

/**
 * A player's own copy of the puzzle. Each player in a match has an independent board, so one
 * player's entries never affect the other's.
 */
public final class SudokuBoard {

    public static final int SIZE = 9;

    private final Cell[][] board = new Cell[SIZE][SIZE];

    public SudokuBoard(SudokuPuzzle puzzle) {
        for (int r = 0; r < SIZE; r++) {
            for (int c = 0; c < SIZE; c++) {
                int given = puzzle.givenAt(r, c);
                board[r][c] = new Cell(r, c, given, given != 0);
            }
        }
    }

    /**
     * Enters, changes ({@code value} 1-9) or erases ({@code value} 0) the answer in a cell.
     *
     * @return the value the cell held before the update
     * @throws IndexOutOfBoundsException if the cell is off the board
     * @throws IllegalStateException     if the cell holds a starting number
     * @throws IllegalArgumentException  if the value is not 0-9
     */
    public int updateBoard(int value, int row, int col) {
        Cell cell = getCell(row, col);
        if (value < 0 || value > 9) {
            throw new IllegalArgumentException("Enter a number from 1 to 9.");
        }
        int previous = cell.getValue();
        if (value == 0) {
            cell.clear();
        } else {
            cell.setValue(value);
        }
        return previous;
    }

    public Cell getCell(int row, int col) {
        if (row < 0 || row >= SIZE || col < 0 || col >= SIZE) {
            throw new IndexOutOfBoundsException("Cell (" + row + ", " + col + ") is off the board.");
        }
        return board[row][col];
    }

    public int getValue(int row, int col) {
        return getCell(row, col).getValue();
    }

    public int filledCount() {
        int count = 0;
        for (Cell[] row : board) {
            for (Cell cell : row) {
                if (!cell.isEmpty()) {
                    count++;
                }
            }
        }
        return count;
    }

    public boolean isFull() {
        return filledCount() == SIZE * SIZE;
    }

    public int[][] toArray() {
        int[][] grid = new int[SIZE][SIZE];
        for (int r = 0; r < SIZE; r++) {
            for (int c = 0; c < SIZE; c++) {
                grid[r][c] = board[r][c].getValue();
            }
        }
        return grid;
    }

    /** The board as 81 digits, '0' for empty cells (the CHAR(81) database format). */
    public String toCompactString() {
        StringBuilder text = new StringBuilder(SIZE * SIZE);
        for (Cell[] row : board) {
            for (Cell cell : row) {
                text.append((char) ('0' + cell.getValue()));
            }
        }
        return text.toString();
    }
}

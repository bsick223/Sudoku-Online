package edu.usc.sudoku.game;

/**
 * One square of a player's board. Starting numbers are fixed and can never be changed or erased.
 */
public final class Cell {

    private final int row;
    private final int col;
    private final boolean isFixed;
    private int value;

    public Cell(int row, int col, int value, boolean isFixed) {
        if (value < 0 || value > 9) {
            throw new IllegalArgumentException("Cell values must be 0-9.");
        }
        if (isFixed && value == 0) {
            throw new IllegalArgumentException("A fixed cell needs a starting number.");
        }
        this.row = row;
        this.col = col;
        this.value = value;
        this.isFixed = isFixed;
    }

    /**
     * Places a player's answer.
     *
     * @throws IllegalStateException    if this is a starting number
     * @throws IllegalArgumentException if {@code value} is not 1-9
     */
    public void setValue(int value) {
        if (isFixed) {
            throw new IllegalStateException("Starting numbers can't be changed.");
        }
        if (value < 1 || value > 9) {
            throw new IllegalArgumentException("Enter a number from 1 to 9.");
        }
        this.value = value;
    }

    /**
     * Erases a player's answer.
     *
     * @throws IllegalStateException if this is a starting number
     */
    public void clear() {
        if (isFixed) {
            throw new IllegalStateException("Starting numbers can't be erased.");
        }
        this.value = 0;
    }

    public int getRow() {
        return row;
    }

    public int getCol() {
        return col;
    }

    public int getValue() {
        return value;
    }

    public boolean isFixed() {
        return isFixed;
    }

    public boolean isEmpty() {
        return value == 0;
    }
}

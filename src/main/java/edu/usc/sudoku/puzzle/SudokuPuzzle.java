package edu.usc.sudoku.puzzle;

import java.util.Objects;

import edu.usc.sudoku.game.SudokuValidator;

/**
 * An immutable puzzle: the starting board (0 = empty) and its single solution.
 * Every participant in a match receives the same {@code SudokuPuzzle} instance.
 */
public final class SudokuPuzzle {

    public static final int CELLS = 81;

    private final Difficulty difficulty;
    private final int[] initialBoard;
    private final int[] solution;

    /** Trusted constructor used by {@link PuzzleGenerator}, which has already verified the puzzle. */
    SudokuPuzzle(Difficulty difficulty, int[] initialBoard, int[] solution) {
        this.difficulty = Objects.requireNonNull(difficulty, "difficulty");
        this.initialBoard = initialBoard.clone();
        this.solution = solution.clone();
    }

    /**
     * Builds a puzzle from 81-character strings ('0' or '.' for empty cells) and verifies it:
     * the solution must be a valid solved grid, every clue must agree with it, and the clues
     * must have exactly one solution.
     *
     * @throws IllegalArgumentException if the puzzle is malformed, contradictory, or not unique
     */
    public static SudokuPuzzle of(Difficulty difficulty, String givens, String solution) {
        int[] start = parse(givens, true);
        int[] solved = parse(solution, false);
        if (!SudokuValidator.isSolved(toGrid(solved))) {
            throw new IllegalArgumentException("The solution is not a valid completed Sudoku grid.");
        }
        for (int i = 0; i < CELLS; i++) {
            if (start[i] != 0 && start[i] != solved[i]) {
                throw new IllegalArgumentException("Clue at cell " + i + " does not match the solution.");
            }
        }
        int solutions = new SudokuSolver().countSolutions(toGrid(start));
        if (solutions != 1) {
            throw new IllegalArgumentException("A puzzle must have exactly one solution; found "
                    + (solutions == 0 ? "none" : "more than one") + ".");
        }
        return new SudokuPuzzle(difficulty, start, solved);
    }

    public Difficulty getDifficulty() {
        return difficulty;
    }

    /** Copy of the starting board as a 9x9 grid (0 = empty). */
    public int[][] getInitBoard() {
        return toGrid(initialBoard);
    }

    /** Copy of the solved board as a 9x9 grid. */
    public int[][] getSolution() {
        return toGrid(solution);
    }

    public int givenAt(int row, int col) {
        return initialBoard[index(row, col)];
    }

    public int solutionAt(int row, int col) {
        return solution[index(row, col)];
    }

    public boolean isGiven(int row, int col) {
        return givenAt(row, col) != 0;
    }

    public int clueCount() {
        int count = 0;
        for (int value : initialBoard) {
            if (value != 0) {
                count++;
            }
        }
        return count;
    }

    /** Number of empty cells a player has to fill. */
    public int cellsToFill() {
        return CELLS - clueCount();
    }

    /** Starting board as 81 digits, '0' for empty cells (the CHAR(81) database format). */
    public String givensString() {
        return encode(initialBoard);
    }

    public String solutionString() {
        return encode(solution);
    }

    static int index(int row, int col) {
        if (row < 0 || row > 8 || col < 0 || col > 8) {
            throw new IndexOutOfBoundsException("Cell (" + row + ", " + col + ") is off the board.");
        }
        return row * 9 + col;
    }

    static int[][] toGrid(int[] flat) {
        int[][] grid = new int[9][9];
        for (int i = 0; i < CELLS; i++) {
            grid[i / 9][i % 9] = flat[i];
        }
        return grid;
    }

    static int[] flatten(int[][] grid) {
        int[] flat = new int[CELLS];
        for (int r = 0; r < 9; r++) {
            for (int c = 0; c < 9; c++) {
                flat[r * 9 + c] = grid[r][c];
            }
        }
        return flat;
    }

    private static String encode(int[] cells) {
        StringBuilder text = new StringBuilder(CELLS);
        for (int value : cells) {
            text.append((char) ('0' + value));
        }
        return text.toString();
    }

    private static int[] parse(String text, boolean allowEmpty) {
        if (text == null || text.length() != CELLS) {
            throw new IllegalArgumentException("A board must have exactly 81 cells.");
        }
        int[] cells = new int[CELLS];
        for (int i = 0; i < CELLS; i++) {
            char ch = text.charAt(i);
            if (ch == '.' || ch == '0') {
                if (!allowEmpty) {
                    throw new IllegalArgumentException("The solution cannot contain empty cells.");
                }
                cells[i] = 0;
            } else if (ch >= '1' && ch <= '9') {
                cells[i] = ch - '0';
            } else {
                throw new IllegalArgumentException("Invalid character '" + ch + "' at cell " + i + ".");
            }
        }
        return cells;
    }

    @Override
    public String toString() {
        return "SudokuPuzzle[" + difficulty.id() + ", " + clueCount() + " clues]";
    }
}

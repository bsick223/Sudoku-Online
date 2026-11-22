package edu.usc.sudoku.puzzle;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Generates puzzles with exactly one solution using the algorithm from the Detailed Design:
 * <ol>
 *   <li>Fill a complete grid cell by cell (left to right, top to bottom), choosing random digits
 *       that keep the row, column and box valid, and backtracking when a cell has no option.</li>
 *   <li>Visit the filled cells in random order and remove each clue only if the puzzle still has
 *       exactly one solution; otherwise restore it and never try that cell again.</li>
 *   <li>Stop when the target clue count for the difficulty is reached.</li>
 *   <li>If every cell has been tried and the clue count is still above the difficulty's range,
 *       discard the grid and start over.</li>
 * </ol>
 * Instances are not thread-safe because they share a {@link Random}; each worker thread uses its own.
 */
public class PuzzleGenerator {

    private static final int MAX_ATTEMPTS = 1_000;

    private final SudokuSolver solver;
    private final Random random;

    public PuzzleGenerator() {
        this(new SudokuSolver(), new Random());
    }

    public PuzzleGenerator(SudokuSolver solver, Random random) {
        this.solver = solver;
        this.random = random;
    }

    /** Generates a uniquely solvable puzzle whose clue count lies in the difficulty's range. */
    public SudokuPuzzle generate(Difficulty difficulty) {
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            int[][] solution = generateFullBoard();
            int[][] puzzle = copy(solution);
            int clues = removeClues(puzzle, getTargetClueCount(difficulty));
            if (clues >= difficulty.getMinClues() && clues <= difficulty.getMaxClues()) {
                return new SudokuPuzzle(difficulty, SudokuPuzzle.flatten(puzzle), SudokuPuzzle.flatten(solution));
            }
        }
        throw new IllegalStateException("Could not generate a " + difficulty.id() + " puzzle.");
    }

    /** Step 1: a complete, valid grid built by randomized backtracking. */
    public int[][] generateFullBoard() {
        int[][] board = new int[9][9];
        if (!fill(board, 0)) {
            throw new IllegalStateException("Backtracking failed to fill an empty board.");
        }
        return board;
    }

    /**
     * Steps 2-3: removes clues in random order while the solution stays unique.
     *
     * @return the number of clues left on the board
     */
    public int removeClues(int[][] board, int targetClues) {
        List<Integer> cells = new ArrayList<>(81);
        for (int i = 0; i < 81; i++) {
            cells.add(i);
        }
        Collections.shuffle(cells, random);

        int clues = 0;
        for (int[] row : board) {
            for (int value : row) {
                if (value != 0) {
                    clues++;
                }
            }
        }
        for (int cell : cells) {
            if (clues <= targetClues) {
                break;
            }
            int row = cell / 9;
            int col = cell % 9;
            int saved = board[row][col];
            if (saved == 0) {
                continue;
            }
            board[row][col] = 0;
            if (solver.countSolutions(board, 2) == 1) {
                clues--;
            } else {
                board[row][col] = saved; // removing it would allow a second solution
            }
        }
        return clues;
    }

    /** A random clue count inside the difficulty's range. */
    public int getTargetClueCount(Difficulty difficulty) {
        int span = difficulty.getMaxClues() - difficulty.getMinClues() + 1;
        return difficulty.getMinClues() + random.nextInt(span);
    }

    private boolean fill(int[][] board, int cell) {
        if (cell == 81) {
            return true;
        }
        int row = cell / 9;
        int col = cell % 9;
        List<Integer> digits = new ArrayList<>(List.of(1, 2, 3, 4, 5, 6, 7, 8, 9));
        Collections.shuffle(digits, random);
        for (int digit : digits) {
            if (canPlace(board, row, col, digit)) {
                board[row][col] = digit;
                if (fill(board, cell + 1)) {
                    return true;
                }
                board[row][col] = 0;
            }
        }
        return false;
    }

    private static boolean canPlace(int[][] board, int row, int col, int digit) {
        for (int i = 0; i < 9; i++) {
            if (board[row][i] == digit || board[i][col] == digit) {
                return false;
            }
        }
        int boxRow = row - row % 3;
        int boxCol = col - col % 3;
        for (int r = boxRow; r < boxRow + 3; r++) {
            for (int c = boxCol; c < boxCol + 3; c++) {
                if (board[r][c] == digit) {
                    return false;
                }
            }
        }
        return true;
    }

    private static int[][] copy(int[][] board) {
        int[][] copy = new int[9][];
        for (int r = 0; r < 9; r++) {
            copy[r] = board[r].clone();
        }
        return copy;
    }
}

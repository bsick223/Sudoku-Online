package edu.usc.sudoku.game;

import edu.usc.sudoku.puzzle.SudokuPuzzle;

/**
 * A simplified view of a player's progress that reveals no answers: how many cells are correct and
 * which rows, columns and boxes are completely and correctly filled. Opponents see only this.
 *
 * @param correctCells number of player-filled cells that match the solution
 * @param cellsToFill  number of empty cells in the starting puzzle
 * @param rowsDone     bit i set when row i is complete and correct
 * @param colsDone     bit i set when column i is complete and correct
 * @param boxesDone    bit i set when box i (left to right, top to bottom) is complete and correct
 */
public record BoardProgress(int correctCells, int cellsToFill, int rowsDone, int colsDone, int boxesDone) {

    public static BoardProgress of(SudokuBoard board, SudokuPuzzle puzzle) {
        boolean[][] right = new boolean[9][9];
        int correct = 0;
        for (int r = 0; r < 9; r++) {
            for (int c = 0; c < 9; c++) {
                right[r][c] = board.getValue(r, c) == puzzle.solutionAt(r, c);
                if (right[r][c] && !puzzle.isGiven(r, c)) {
                    correct++;
                }
            }
        }
        int rows = 0;
        int cols = 0;
        int boxes = 0;
        for (int i = 0; i < 9; i++) {
            boolean rowOk = true;
            boolean colOk = true;
            boolean boxOk = true;
            for (int j = 0; j < 9; j++) {
                rowOk &= right[i][j];
                colOk &= right[j][i];
                boxOk &= right[(i / 3) * 3 + j / 3][(i % 3) * 3 + j % 3];
            }
            if (rowOk) {
                rows |= 1 << i;
            }
            if (colOk) {
                cols |= 1 << i;
            }
            if (boxOk) {
                boxes |= 1 << i;
            }
        }
        return new BoardProgress(correct, puzzle.cellsToFill(), rows, cols, boxes);
    }

    public static BoardProgress start(SudokuPuzzle puzzle) {
        return of(new SudokuBoard(puzzle), puzzle);
    }

    /** Share of the empty cells filled correctly, 0.0 to 1.0. */
    public double fraction() {
        return cellsToFill == 0 ? 1.0 : (double) correctCells / cellsToFill;
    }
}

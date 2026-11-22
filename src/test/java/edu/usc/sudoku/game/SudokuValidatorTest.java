package edu.usc.sudoku.game;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import edu.usc.sudoku.puzzle.Difficulty;
import edu.usc.sudoku.puzzle.SudokuPuzzle;

/** Testing Plan section 2, white-box cases G27-G31 and black-box G09-G11 for the validator. */
class SudokuValidatorTest {

    private static int[][] solved() {
        int[][] grid = new int[9][9];
        for (int i = 0; i < 81; i++) {
            grid[i / 9][i % 9] = SudokuGameTest.SOLUTION.charAt(i) - '0';
        }
        return grid;
    }

    @Test
    @DisplayName("G27 A completed grid with 1-9 once per row, column and box is valid")
    void validSolvedBoard() {
        assertThat(SudokuValidator.isSolved(solved())).isTrue();
    }

    @Test
    @DisplayName("G28 Duplicate values in a row are invalid")
    void duplicateRow() {
        int[][] grid = solved();
        int tmp = grid[0][0];
        grid[0][0] = grid[1][0]; // now column-swapped value duplicates within row 0
        grid[1][0] = tmp;
        assertThat(SudokuValidator.isSolved(grid)).isFalse();
    }

    @Test
    @DisplayName("G29 Duplicate values in a column are invalid")
    void duplicateColumn() {
        int[][] grid = solved();
        int tmp = grid[0][0];
        grid[0][0] = grid[0][1];
        grid[0][1] = tmp; // row 0 still has 1-9, but columns 0 and 1 now repeat
        assertThat(SudokuValidator.isSolved(grid)).isFalse();
    }

    @Test
    @DisplayName("G30 Duplicate values in a 3x3 box are invalid")
    void duplicateBox() {
        // Swapping rows 2 and 3 keeps every row and column a permutation but breaks boxes.
        int[][] grid = solved();
        int[] row = grid[2];
        grid[2] = grid[3];
        grid[3] = row;
        assertThat(SudokuValidator.isSolved(grid)).isFalse();
    }

    @Test
    @DisplayName("G31 An incomplete board is not solved")
    void emptyCells() {
        int[][] grid = solved();
        grid[4][4] = 0;
        assertThat(SudokuValidator.isSolved(grid)).isFalse();
        assertThat(SudokuValidator.isSolved(new int[9][9])).isFalse();
        assertThat(SudokuValidator.isSolved((int[][]) null)).isFalse();
    }

    @Test
    @DisplayName("G09 / G10 / G11 isValidMove rejects repeats in the row, column and box")
    void moveValidation() {
        SudokuBoard board = new SudokuBoard(SudokuPuzzle.of(Difficulty.EASY, SudokuGameTest.START, SudokuGameTest.SOLUTION));
        assertThat(SudokuValidator.isValidMove(board, 3, 0, 2)).as("row repeat").isFalse();
        assertThat(SudokuValidator.isValidMove(board, 6, 2, 0)).as("column repeat (6 at r1c0)").isFalse();
        assertThat(SudokuValidator.isValidMove(board, 9, 1, 1)).as("box repeat").isFalse();
        assertThat(SudokuValidator.isValidMove(board, 4, 0, 2)).isTrue();
        assertThat(SudokuValidator.isValidMove(board, 0, 0, 2)).isFalse();
        assertThat(SudokuValidator.isValidMove(board, 4, 9, 2)).isFalse();
    }
}

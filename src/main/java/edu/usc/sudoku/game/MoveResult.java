package edu.usc.sudoku.game;

/**
 * Outcome of one accepted move, sent back to the player who made it.
 *
 * @param row           0-8
 * @param col           0-8
 * @param value         the new value, 0 when erased
 * @param previousValue the value before the move
 * @param correct       whether the new value matches the solved board (false for erasures)
 * @param conflict      whether the new value repeats a number in its row, column or box
 * @param correctCells  correctly filled cells after the move
 * @param cellsToFill   empty cells in the starting puzzle
 * @param mistakes      wrong answers entered so far in this game
 * @param solved        whether this move completed the puzzle
 */
public record MoveResult(int row, int col, int value, int previousValue, boolean correct, boolean conflict,
                         int correctCells, int cellsToFill, int mistakes, boolean solved) {
}

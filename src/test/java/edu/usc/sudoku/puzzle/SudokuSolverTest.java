package edu.usc.sudoku.puzzle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import edu.usc.sudoku.game.SudokuValidator;

/** Testing Plan section 3 (Puzzles and Difficulty Levels): the solution counter. */
class SudokuSolverTest {

    /** A published puzzle with exactly one solution (the classic Wikipedia example). */
    static final String UNIQUE = "530070000600195000098000060800060003400803001700020006060000280000419005000080079";
    static final String UNIQUE_SOLUTION = "534678912672195348198342567859761423426853791713924856961537284287419635345286179";
    /** A notoriously hard 17-clue puzzle with a unique solution. */
    static final String SEVENTEEN_CLUES = "000000010400000000020000000000050407008000300001090000300400200050100000000806000";

    private final SudokuSolver solver = new SudokuSolver();

    static int[][] grid(String text) {
        int[][] board = new int[9][9];
        for (int i = 0; i < 81; i++) {
            board[i / 9][i % 9] = text.charAt(i) - '0';
        }
        return board;
    }

    @Test
    @DisplayName("PD01 Solver returns 1 for verified boards with a unique solution")
    void uniqueBoardsHaveOneSolution() {
        assertThat(solver.countSolutions(grid(UNIQUE))).isEqualTo(1);
        assertThat(solver.countSolutions(grid(SEVENTEEN_CLUES))).isEqualTo(1);
    }

    @Test
    @DisplayName("PD02 Solver returns more than 1 for boards with multiple solutions")
    void ambiguousBoardsHaveSeveralSolutions() {
        int[][] board = grid(UNIQUE);
        board[0][0] = 0;
        board[0][1] = 0;
        board[1][0] = 0;
        board[4][4] = 0;
        board[2][1] = 0;
        int[][] empty = new int[9][9];
        assertThat(solver.countSolutions(empty)).isGreaterThan(1);
        assertThat(solver.countSolutions(grid(
                "000000000000000000000000000000000000000000000000000000000000000000000000123456789")))
                .isGreaterThan(1);
        assertThat(solver.countSolutions(empty, 50)).isEqualTo(50); // counting stops at the limit
    }

    @Test
    @DisplayName("Solver fills in the unique solution and leaves an unsolvable board unchanged")
    void solvesInPlace() {
        int[][] board = grid(UNIQUE);
        assertThat(solver.solve(board)).isTrue();
        assertThat(SudokuValidator.isSolved(board)).isTrue();
        assertThat(board).isDeepEqualTo(grid(UNIQUE_SOLUTION));

        int[][] contradictory = grid(UNIQUE);
        contradictory[0][2] = 5; // second 5 in row 0
        assertThat(solver.countSolutions(contradictory)).isZero();
        assertThat(solver.solve(contradictory)).isFalse();
    }

    @Test
    @DisplayName("Solver rejects malformed boards and does not modify its input when counting")
    void validatesInput() {
        assertThatThrownBy(() -> solver.countSolutions(new int[8][9])).isInstanceOf(IllegalArgumentException.class);
        int[][] bad = grid(UNIQUE);
        bad[3][3] = 10;
        assertThatThrownBy(() -> solver.countSolutions(bad)).isInstanceOf(IllegalArgumentException.class);
        int[][] board = grid(UNIQUE);
        solver.countSolutions(board);
        assertThat(board).isDeepEqualTo(grid(UNIQUE));
    }
}

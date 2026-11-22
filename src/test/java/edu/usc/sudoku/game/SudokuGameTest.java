package edu.usc.sudoku.game;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import edu.usc.sudoku.player.RegisteredPlayer;
import edu.usc.sudoku.puzzle.Difficulty;
import edu.usc.sudoku.puzzle.SudokuPuzzle;

/** Testing Plan section 2 (Gameplay Mechanics): entering, changing and erasing answers. */
class SudokuGameTest {

    static final String START = "530070000600195000098000060800060003400803001700020006060000280000419005000080079";
    static final String SOLUTION = "534678912672195348198342567859761423426853791713924856961537284287419635345286179";

    private SudokuPuzzle puzzle;
    private SudokuGame game;

    @BeforeEach
    void setUp() {
        puzzle = SudokuPuzzle.of(Difficulty.EASY, START, SOLUTION);
        game = new SudokuGame(puzzle, new RegisteredPlayer(1, "alice", "fox", 1000));
    }

    private int solutionAt(int row, int col) {
        return SOLUTION.charAt(row * 9 + col) - '0';
    }

    @Test
    @DisplayName("G02 / G20 Starting numbers cannot be changed or erased")
    void fixedNumbersAreLocked() {
        assertThat(game.getBoard().getCell(0, 0).isFixed()).isTrue();
        assertThatThrownBy(() -> game.play(0, 0, 9)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> game.erase(0, 0)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> game.getBoard().getCell(0, 0).setValue(1)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> game.getBoard().getCell(0, 0).clear()).isInstanceOf(IllegalStateException.class);
        assertThat(game.getBoard().getValue(0, 0)).isEqualTo(5);
    }

    @Test
    @DisplayName("G03 Entering a number places it in the selected cell")
    void enterAnswer() {
        MoveResult result = game.play(0, 2, 4);
        assertThat(game.getBoard().getValue(0, 2)).isEqualTo(4);
        assertThat(result.value()).isEqualTo(4);
        assertThat(result.previousValue()).isZero();
    }

    @Test
    @DisplayName("G04 Entering a different number replaces the previous answer")
    void changeAnswer() {
        game.play(0, 2, 1);
        MoveResult result = game.play(0, 2, 4);
        assertThat(game.getBoard().getValue(0, 2)).isEqualTo(4);
        assertThat(result.previousValue()).isEqualTo(1);
    }

    @Test
    @DisplayName("G05 Erasing clears a player answer; starting numbers stay")
    void eraseAnswer() {
        game.play(0, 2, 4);
        game.erase(0, 2);
        assertThat(game.getBoard().getValue(0, 2)).isZero();
        assertThat(game.getBoard().getValue(0, 0)).isEqualTo(5);
        assertThat(game.getBoardSnapshot()).isEqualTo(START);
    }

    @Test
    @DisplayName("G06 0, 10 and non-numbers are rejected and the board is unchanged")
    void invalidNumbersRejected() {
        assertThatThrownBy(() -> game.play(0, 2, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> game.play(0, 2, 10)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> game.play(0, 2, -1)).isInstanceOf(IllegalArgumentException.class); // non-numeric input arrives as -1
        assertThat(game.getBoardSnapshot()).isEqualTo(START);
    }

    @Test
    @DisplayName("G07 / G33 A number matching the solved board is reported correct")
    void correctAnswer() {
        MoveResult result = game.play(0, 2, solutionAt(0, 2));
        assertThat(result.correct()).isTrue();
        assertThat(result.correctCells()).isEqualTo(1);
        assertThat(result.mistakes()).isZero();
        assertThat(SudokuValidator.matchesSolution(puzzle, 0, 2, solutionAt(0, 2))).isTrue();
    }

    @Test
    @DisplayName("G08 / G33 A number not matching the solved board is reported incorrect")
    void incorrectAnswer() {
        int wrong = solutionAt(0, 2) == 1 ? 2 : 1;
        MoveResult result = game.play(0, 2, wrong);
        assertThat(result.correct()).isFalse();
        assertThat(result.mistakes()).isEqualTo(1);
        assertThat(SudokuValidator.matchesSolution(puzzle, 0, 2, wrong)).isFalse();
    }

    @Test
    @DisplayName("G09-G11 Moves that repeat a number in a row, column or box are flagged as conflicts")
    void conflictsAreFlagged() {
        assertThat(game.play(0, 2, 3).conflict()).isTrue();   // 3 already in row 0
        assertThat(game.play(0, 2, 8).conflict()).isTrue();   // 8 already in column 2? (row 2 has 8 in col 2)
        assertThat(game.play(0, 2, 9).conflict()).isTrue();   // 9 in the top-left box
        assertThat(game.play(0, 2, 4).conflict()).isFalse();
    }

    @Test
    @DisplayName("G12 / G24 Filling every empty cell correctly completes the puzzle")
    void completion() {
        for (int i = 0; i < 81; i++) {
            if (START.charAt(i) == '0') {
                game.play(i / 9, i % 9, SOLUTION.charAt(i) - '0');
            }
        }
        assertThat(game.checkCompletion()).isTrue();
        assertThat(game.isSolved()).isTrue();
        assertThat(SudokuValidator.isSolved(game.getBoard())).isTrue();
        assertThatThrownBy(() -> game.play(0, 2, 4)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("G13 An incomplete board is not marked solved")
    void incomplete() {
        game.play(0, 2, 4);
        assertThat(game.checkCompletion()).isFalse();
        assertThat(game.isSolved()).isFalse();
    }

    @Test
    @DisplayName("G14 / G25 A full board with one wrong answer is not marked solved")
    void fullButWrong() {
        int lastEmpty = START.lastIndexOf('0');
        for (int i = 0; i < 81; i++) {
            if (START.charAt(i) == '0') {
                int value = SOLUTION.charAt(i) - '0';
                game.play(i / 9, i % 9, i == lastEmpty ? (value % 9) + 1 : value);
            }
        }
        assertThat(game.getBoard().isFull()).isTrue();
        assertThat(game.checkCompletion()).isFalse();
        assertThat(game.isSolved()).isFalse();
    }

    @Test
    @DisplayName("G32 The first (0,0) and last (8,8) cells are reachable; off-board cells are rejected")
    void boundaryCells() {
        assertThat(game.getBoard().getCell(0, 0).getValue()).isEqualTo(5);
        assertThat(game.getBoard().getCell(8, 8).getValue()).isEqualTo(9);
        assertThat(game.play(8, 0, solutionAt(8, 0)).correct()).isTrue();
        assertThatThrownBy(() -> game.play(9, 0, 1)).isInstanceOf(IndexOutOfBoundsException.class);
        assertThatThrownBy(() -> game.play(-1, 0, 1)).isInstanceOf(IndexOutOfBoundsException.class);
        assertThatThrownBy(() -> game.getBoard().getCell(0, 9)).isInstanceOf(IndexOutOfBoundsException.class);
    }

    @Test
    @DisplayName("G39 Two players' boards are independent")
    void independentBoards() {
        SudokuGame other = new SudokuGame(puzzle, new RegisteredPlayer(2, "bob", "owl", 1000));
        game.play(0, 2, 4);
        assertThat(game.getBoard().getValue(0, 2)).isEqualTo(4);
        assertThat(other.getBoard().getValue(0, 2)).isZero();
    }

    @Test
    @DisplayName("Opponent preview reports completed rows, columns and boxes without the answers")
    void progressPreview() {
        BoardProgress start = BoardProgress.start(puzzle);
        assertThat(start.correctCells()).isZero();
        assertThat(start.cellsToFill()).isEqualTo(51);
        for (int c = 0; c < 9; c++) {
            if (START.charAt(c) == '0') {
                game.play(0, c, solutionAt(0, c));
            }
        }
        BoardProgress progress = game.getProgress();
        assertThat(progress.rowsDone()).isEqualTo(1); // row 0 complete
        assertThat(progress.colsDone()).isZero();
        assertThat(progress.fraction()).isBetween(0.0, 1.0);
    }
}

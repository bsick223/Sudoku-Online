package edu.usc.sudoku.puzzle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Random;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import edu.usc.sudoku.game.SudokuValidator;

/** Testing Plan sections 2 and 3: generation, clue ranges, uniqueness and invalid boards. */
class PuzzleGeneratorTest {

    private final SudokuSolver solver = new SudokuSolver();

    @ParameterizedTest(name = "PD03-PD05 generate({0}) x10: clue count in range and exactly one solution")
    @EnumSource(Difficulty.class)
    void generatedPuzzlesAreUniqueAndInRange(Difficulty difficulty) {
        PuzzleGenerator generator = new PuzzleGenerator(solver, new Random(difficulty.ordinal() * 31L + 7));
        for (int i = 0; i < 10; i++) {
            SudokuPuzzle puzzle = generator.generate(difficulty);
            assertThat(puzzle.clueCount()).isBetween(difficulty.getMinClues(), difficulty.getMaxClues());
            assertThat(solver.countSolutions(puzzle.getInitBoard())).as("solution count").isEqualTo(1);
            assertThat(SudokuValidator.isSolved(puzzle.getSolution())).isTrue();
            for (int r = 0; r < 9; r++) {
                for (int c = 0; c < 9; c++) {
                    if (puzzle.isGiven(r, c)) {
                        assertThat(puzzle.givenAt(r, c)).isEqualTo(puzzle.solutionAt(r, c));
                    }
                }
            }
        }
    }

    @Test
    void retriesWithTheOriginalClueTargetWhenFirstBoardStallsInRange() {
        // This seed selects 23 clues, then stalls at 25 on the first grid.
        PuzzleGenerator generator = new PuzzleGenerator(solver, new Random(17));

        SudokuPuzzle puzzle = generator.generate(Difficulty.HARD);

        assertThat(puzzle.clueCount()).isEqualTo(23);
        assertThat(solver.countSolutions(puzzle.getInitBoard())).isEqualTo(1);
    }

    @Test
    @DisplayName("Difficulty ranges match the Detailed Design: easy 36-45, medium 27-35, hard 22-26")
    void difficultyRanges() {
        assertThat(Difficulty.EASY.getMinClues()).isEqualTo(36);
        assertThat(Difficulty.EASY.getMaxClues()).isEqualTo(45);
        assertThat(Difficulty.MEDIUM.getMinClues()).isEqualTo(27);
        assertThat(Difficulty.MEDIUM.getMaxClues()).isEqualTo(35);
        assertThat(Difficulty.HARD.getMinClues()).isEqualTo(22);
        assertThat(Difficulty.HARD.getMaxClues()).isEqualTo(26);
        assertThat(Difficulty.fromId("Medium")).isEqualTo(Difficulty.MEDIUM);
        assertThatThrownBy(() -> Difficulty.fromId("expert")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("G01 A new board is a valid 9x9 grid with starting numbers and empty cells")
    void newBoardHasCluesAndBlanks() {
        SudokuPuzzle puzzle = new PuzzleGenerator(solver, new Random(1)).generate(Difficulty.EASY);
        int[][] start = puzzle.getInitBoard();
        assertThat(start).hasDimensions(9, 9);
        assertThat(puzzle.clueCount()).isPositive();
        assertThat(puzzle.cellsToFill()).isPositive();
        assertThat(puzzle.givensString()).hasSize(81).matches("[0-9]{81}");
    }

    @Test
    @DisplayName("Full-board generation produces a valid solved grid every time")
    void fullBoards() {
        PuzzleGenerator generator = new PuzzleGenerator(solver, new Random(99));
        for (int i = 0; i < 25; i++) {
            assertThat(SudokuValidator.isSolved(generator.generateFullBoard())).isTrue();
        }
    }

    @Test
    @DisplayName("G34 The solution counter finds exactly one solution on a generated puzzle")
    void solutionCounterOnGeneratedPuzzle() {
        SudokuPuzzle puzzle = new PuzzleGenerator(solver, new Random(5)).generate(Difficulty.HARD);
        assertThat(solver.countSolutions(puzzle.getInitBoard())).isEqualTo(1);
    }

    @Test
    @DisplayName("G15 Unique solution generation: every generated puzzle has exactly one solution")
    void uniqueSolutionGeneration() {
        PuzzleGenerator generator = new PuzzleGenerator(solver, new Random(2026));
        for (Difficulty difficulty : Difficulty.values()) {
            assertThat(solver.countSolutions(generator.generate(difficulty).getInitBoard())).isEqualTo(1);
        }
    }

    @Test
    @DisplayName("G16 A puzzle with multiple solutions is rejected as an invalid board")
    void multipleSolutionsRejected() {
        String ambiguous = "000070000600195000098000060800060003400803001700020006060000280000419005000080079";
        assertThatThrownBy(() -> SudokuPuzzle.of(Difficulty.EASY, ambiguous, SudokuSolverTest.UNIQUE_SOLUTION))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("exactly one solution");
        assertThat(SudokuPuzzle.of(Difficulty.EASY, SudokuSolverTest.UNIQUE, SudokuSolverTest.UNIQUE_SOLUTION)
                .clueCount()).isEqualTo(30);
    }

    @Test
    @DisplayName("G35 A board with duplicate values is rejected")
    void duplicateValuesRejected() {
        String duplicateSolution = "534678912672195348198342567859761423426853791713924856961537284287419635345286177";
        assertThatThrownBy(() -> SudokuPuzzle.of(Difficulty.EASY, SudokuSolverTest.UNIQUE, duplicateSolution))
                .isInstanceOf(IllegalArgumentException.class);
        String clueContradictsSolution = "550070000600195000098000060800060003400803001700020006060000280000419005000080079";
        assertThatThrownBy(() -> SudokuPuzzle.of(Difficulty.EASY, clueContradictsSolution, SudokuSolverTest.UNIQUE_SOLUTION))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SudokuPuzzle.of(Difficulty.EASY, "123", SudokuSolverTest.UNIQUE_SOLUTION))
                .isInstanceOf(IllegalArgumentException.class);
    }
}

package edu.usc.sudoku.game;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import edu.usc.sudoku.game.SharedBoardGame.Score;
import edu.usc.sudoku.game.SharedBoardGame.SharedMove;
import edu.usc.sudoku.player.Player;
import edu.usc.sudoku.player.RegisteredPlayer;
import edu.usc.sudoku.puzzle.Difficulty;
import edu.usc.sudoku.puzzle.SudokuPuzzle;

/** Shared-board rules, applied directly without the board thread. */
class SharedBoardGameTest {

    static final String START = "530070000600195000098000060800060003400803001700020006060000280000419005000080079";
    static final String SOLUTION = "534678912672195348198342567859761423426853791713924856961537284287419635345286179";

    private final Player alice = new RegisteredPlayer(1, "alice", "fox", 1000);
    private final Player bob = new RegisteredPlayer(2, "bob", "owl", 1000);
    private final SharedBoardGame game = new SharedBoardGame(SudokuPuzzle.of(Difficulty.EASY, START, SOLUTION),
            alice, bob, null);

    @Test
    @DisplayName("A correct entry claims the cell for that player and scores a point")
    void correctEntryClaims() {
        SharedMove move = game.play(1, 0, 2, 4);
        assertThat(move.claimed()).isTrue();
        assertThat(move.score1()).isEqualTo(new Score(1, 0));
        assertThat(move.score2()).isEqualTo(new Score(0, 0));
        assertThat(game.getSnapshot().board().charAt(2)).isEqualTo('4');
        assertThat(game.getSnapshot().owners().charAt(2)).isEqualTo('1');
        assertThat(game.getSnapshot().filled()).isEqualTo(1);
    }

    @Test
    @DisplayName("A claimed cell is locked for both players")
    void claimedCellLocked() {
        game.play(1, 0, 2, 4);
        assertThatThrownBy(() -> game.play(2, 0, 2, 4)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("alice already claimed");
        assertThatThrownBy(() -> game.erase(1, 0, 2)).isInstanceOf(IllegalStateException.class);
        assertThat(game.getSnapshot().scoreOf(2)).isEqualTo(new Score(0, 0)); // a rejected move costs nothing
    }

    @Test
    @DisplayName("A wrong entry costs a point, is on the board for both players, and repeating it is not a new mistake")
    void wrongEntry() {
        SharedMove move = game.play(2, 0, 2, 9);
        assertThat(move.claimed()).isFalse();
        assertThat(move.score2()).isEqualTo(new Score(0, 1));
        assertThat(move.score2().points()).isEqualTo(-1);
        game.play(2, 0, 2, 9);
        assertThat(game.getSnapshot().scoreOf(2).mistakes()).isEqualTo(1);
        game.play(2, 0, 2, 8);
        assertThat(game.getSnapshot().scoreOf(2).mistakes()).isEqualTo(2);

        SharedBoardGame.Snapshot board = game.getSnapshot();
        assertThat(board.board().charAt(2)).isEqualTo('0');        // not claimed
        assertThat(board.visibleBoard().charAt(2)).isEqualTo('8'); // but visible to both
        assertThat(board.wrongBy().charAt(2)).isEqualTo('2');
        assertThat(board.wrongCells()).containsExactly(2);
    }

    @Test
    @DisplayName("Erasing removes your own wrong entry (the mistake still counts); you can't erase the opponent's")
    void eraseWrongEntry() {
        game.play(1, 0, 2, 9);
        assertThatThrownBy(() -> game.erase(2, 0, 2)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("your own");
        game.erase(1, 0, 2);
        assertThat(game.getSnapshot().wrongCells()).isEmpty();
        assertThat(game.getSnapshot().scoreOf(1)).isEqualTo(new Score(0, 1));
    }

    @Test
    @DisplayName("Either player can type over a wrong entry; a correct entry claims the cell")
    void overwriteWrongEntries() {
        game.play(2, 0, 2, 9);
        game.play(1, 0, 2, 8); // alice replaces bob's wrong 9 with her own wrong 8
        assertThat(game.getSnapshot().visibleBoard().charAt(2)).isEqualTo('8');
        assertThat(game.getSnapshot().wrongBy().charAt(2)).isEqualTo('1');
        game.play(2, 0, 2, 4);
        assertThat(game.getSnapshot().wrongCells()).isEmpty();
        assertThat(game.getSnapshot().visibleBoard().charAt(2)).isEqualTo('4');
        assertThat(game.getSnapshot().score1()).isEqualTo(new Score(0, 1));
        assertThat(game.getSnapshot().score2()).isEqualTo(new Score(1, 1));
    }

    @Test
    @DisplayName("Starting numbers, bad values and unknown players are rejected")
    void invalidMoves() {
        assertThatThrownBy(() -> game.play(1, 0, 0, 5)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> game.play(1, 0, 2, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> game.play(1, 0, 2, 10)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> game.play(3, 0, 2, 4)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> game.play(1, 9, 0, 4)).isInstanceOf(IndexOutOfBoundsException.class);
    }

    @Test
    @DisplayName("The board is full once every empty cell is claimed")
    void fullBoard() {
        int slot = 1;
        for (int i = 0; i < 81; i++) {
            if (START.charAt(i) == '0') {
                game.play(slot, i / 9, i % 9, SOLUTION.charAt(i) - '0');
                slot = 3 - slot;
            }
        }
        assertThat(game.isFull()).isTrue();
        assertThat(game.getSnapshot().board()).isEqualTo(SOLUTION);
        assertThat(game.getSnapshot().score1().entries() + game.getSnapshot().score2().entries())
                .isEqualTo(START.chars().filter(c -> c == '0').count());
        assertThatThrownBy(() -> game.play(1, 0, 2, 4)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("Score = entries - mistakes; equal scores go to fewer mistakes; otherwise a draw")
    void scoring() {
        assertThat(Score.compare(new Score(10, 0), new Score(9, 0))).isPositive();
        assertThat(Score.compare(new Score(12, 4), new Score(9, 0))).isNegative(); // 8 points vs 9
        assertThat(Score.compare(new Score(10, 2), new Score(8, 0))).isNegative(); // 8 vs 8: fewer mistakes
        assertThat(Score.compare(new Score(8, 1), new Score(8, 1))).isZero();
    }
}

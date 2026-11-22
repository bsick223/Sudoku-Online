package edu.usc.sudoku.rating;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import edu.usc.sudoku.player.RegisteredPlayer;
import edu.usc.sudoku.puzzle.Difficulty;

/** Testing Plan section 5 (Leveling and Competitive Ranking). */
class EloRatingServiceTest {

    @Test
    @DisplayName("LR03 Equal ratings: winner +16, loser -16 (K = 32)")
    void equalRatings() {
        assertThat(EloRatingService.getWinnerRatingChange(1000, 1000)).isEqualTo(16);
        assertThat(EloRatingService.getLoserRatingChange(1000, 1000)).isEqualTo(-16);
        RegisteredPlayer a = new RegisteredPlayer(1, "a", "fox", 1000);
        RegisteredPlayer b = new RegisteredPlayer(2, "b", "fox", 1000);
        assertThat(EloRatingService.getWinnerRatingChange(a, b)).isEqualTo(16);
    }

    @ParameterizedTest(name = "LR03/LR06 winner {0} beats loser {1}: winner +{2}")
    @CsvSource({
            "1000, 1000, 16",
            "1400, 1000, 3",    // favourite wins: small gain
            "1000, 1400, 29",   // upset: large gain
            "1200, 1100, 12",
            "1500, 1300, 8",
            "2000, 1000, 0",    // overwhelming favourite gains (almost) nothing
    })
    void changesScaleWithOpponentRating(int winner, int loser, int expected) {
        int gain = EloRatingService.getWinnerRatingChange(winner, loser);
        assertThat(gain).isEqualTo(expected);
        assertThat(EloRatingService.getLoserRatingChange(winner, loser)).isEqualTo(-gain);
    }

    @Test
    @DisplayName("LR06 Consistency: every combination is zero-sum and beating stronger players pays more")
    void consistencyAcrossCombinations() {
        for (int winner = 400; winner <= 2400; winner += 100) {
            for (int loser = 400; loser <= 2400; loser += 100) {
                int gain = EloRatingService.getWinnerRatingChange(winner, loser);
                assertThat(gain).isBetween(0, EloRatingService.K_FACTOR);
                assertThat(EloRatingService.getLoserRatingChange(winner, loser)).isEqualTo(-gain);
                if (loser + 100 <= 2400) {
                    assertThat(EloRatingService.getWinnerRatingChange(winner, loser + 100)).isGreaterThanOrEqualTo(gain);
                }
                int draw = EloRatingService.getDrawRatingChange(winner, loser);
                assertThat(Integer.signum(draw)).isEqualTo(-Integer.signum(Integer.compare(winner, loser)));
            }
        }
    }

    @Test
    @DisplayName("LR02 Ratings below 0 or above 4000 are rejected without crashing")
    void invalidRatings() {
        assertThat(EloRatingService.isValid(-1)).isFalse();
        assertThat(EloRatingService.isValid(4001)).isFalse();
        assertThat(EloRatingService.isValid(0)).isTrue();
        assertThat(EloRatingService.isValid(4000)).isTrue();
        assertThatThrownBy(() -> EloRatingService.getWinnerRatingChange(-5, 1000))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("outside the valid range");
        assertThatThrownBy(() -> EloRatingService.getWinnerRatingChange(1000, 5000))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> EloRatingService.ratingChange(1000, 1000, 0.3))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(EloRatingService.clamp(-40)).isZero();
        assertThat(EloRatingService.clamp(4100)).isEqualTo(4000);
        RegisteredPlayer low = new RegisteredPlayer(1, "low", "fox", 5);
        low.updateEloRating(-16);
        assertThat(low.getEloRating()).isZero();
    }

    @Test
    @DisplayName("Levels: 100 XP to level 2, 200 more to level 3, progress within the level")
    void levels() {
        assertThat(LevelService.levelFor(0)).isEqualTo(new LevelInfo(1, 0, 100, 0));
        assertThat(LevelService.levelFor(99).level()).isEqualTo(1);
        assertThat(LevelService.levelFor(100)).isEqualTo(new LevelInfo(2, 0, 200, 100));
        assertThat(LevelService.levelFor(350)).isEqualTo(new LevelInfo(3, 50, 300, 350));
        assertThat(LevelService.levelFor(350).progress()).isEqualTo(50 / 300.0);
        assertThatThrownBy(() -> LevelService.levelFor(-1)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("XP: completing matches earns XP (more for winning and harder puzzles); quitting earns none")
    void experience() {
        assertThat(LevelService.matchXp(Difficulty.EASY, LevelService.MatchOutcome.WIN)).isEqualTo(80);
        assertThat(LevelService.matchXp(Difficulty.EASY, LevelService.MatchOutcome.LOSS)).isEqualTo(40);
        assertThat(LevelService.matchXp(Difficulty.HARD, LevelService.MatchOutcome.WIN)).isEqualTo(160);
        assertThat(LevelService.matchXp(Difficulty.MEDIUM, LevelService.MatchOutcome.DRAW)).isEqualTo(90);
        assertThat(LevelService.matchXp(Difficulty.HARD, LevelService.MatchOutcome.QUIT)).isZero();
        assertThat(LevelService.practiceXp(Difficulty.EASY)).isEqualTo(20);
    }
}

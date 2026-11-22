package edu.usc.sudoku.rating;

import edu.usc.sudoku.player.Player;

/**
 * Elo ratings, as used in chess. Each difficulty has its own rating, starting at 1000.
 *
 * <p>The expected score of A against B is {@code 1 / (1 + 10^((Rb - Ra) / 400))}; after a game A's
 * rating changes by {@code K * (actual - expected)}, where actual is 1 for a win, 0.5 for a draw and
 * 0 for a loss. Beating a stronger player therefore earns more than beating a weaker one. Changes are
 * zero-sum: the loser drops by exactly what the winner gains. With K = 32, two 1000-rated players
 * end on 1016 and 984.
 */
public final class EloRatingService {

    public static final int K_FACTOR = 32;
    public static final int DEFAULT_RATING = 1000;
    public static final int MIN_RATING = 0;
    public static final int MAX_RATING = 4000;

    private EloRatingService() {
    }

    /** Probability-like expected score of a player rated {@code rating} against {@code opponent}. */
    public static double expectedScore(int rating, int opponent) {
        validate(rating);
        validate(opponent);
        return 1.0 / (1.0 + Math.pow(10.0, (opponent - rating) / 400.0));
    }

    /**
     * Rating change for a player given their actual score (1 win, 0.5 draw, 0 loss).
     *
     * @throws IllegalArgumentException if a rating is outside 0-4000 or the score is not 0, 0.5 or 1
     */
    public static int ratingChange(int rating, int opponent, double score) {
        if (score != 0.0 && score != 0.5 && score != 1.0) {
            throw new IllegalArgumentException("Score must be 0, 0.5 or 1.");
        }
        return (int) Math.round(K_FACTOR * (score - expectedScore(rating, opponent)));
    }

    public static int getWinnerRatingChange(int winnerRating, int loserRating) {
        return ratingChange(winnerRating, loserRating, 1.0);
    }

    /** Always the negative of the winner's change, so no rating points are created or lost. */
    public static int getLoserRatingChange(int winnerRating, int loserRating) {
        return -getWinnerRatingChange(winnerRating, loserRating);
    }

    public static int getWinnerRatingChange(Player winner, Player loser) {
        return getWinnerRatingChange(winner.getEloRating(), loser.getEloRating());
    }

    public static int getLoserRatingChange(Player winner, Player loser) {
        return getLoserRatingChange(winner.getEloRating(), loser.getEloRating());
    }

    /** Change for the first player in a draw; the second player's change is its negative. */
    public static int getDrawRatingChange(int rating, int opponent) {
        return ratingChange(rating, opponent, 0.5);
    }

    public static boolean isValid(int rating) {
        return rating >= MIN_RATING && rating <= MAX_RATING;
    }

    /**
     * @throws IllegalArgumentException if the rating is outside the valid range
     */
    public static void validate(int rating) {
        if (!isValid(rating)) {
            throw new IllegalArgumentException(
                    "Rating " + rating + " is outside the valid range " + MIN_RATING + "-" + MAX_RATING + ".");
        }
    }

    /** Keeps a rating inside the valid range after a change. */
    public static int clamp(int rating) {
        return Math.max(MIN_RATING, Math.min(MAX_RATING, rating));
    }
}

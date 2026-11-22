package edu.usc.sudoku.match;

import edu.usc.sudoku.config.SudokuProperties;

/**
 * Timing rules for live games, in milliseconds.
 *
 * @param countdownMillis      pause between pairing and the board being revealed
 * @param timeLimitMillis      maximum match length; then the player with more correct cells wins
 * @param reconnectGraceMillis how long a disconnected player has to come back before forfeiting
 */
public record MatchTimings(long countdownMillis, long timeLimitMillis, long reconnectGraceMillis) {

    public static MatchTimings from(SudokuProperties properties) {
        SudokuProperties.Match match = properties.match();
        return new MatchTimings(match.countdown().toMillis(), match.timeLimit().toMillis(),
                match.reconnectGrace().toMillis());
    }
}

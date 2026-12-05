package edu.usc.sudoku.match;

import edu.usc.sudoku.config.SudokuProperties;

/**
 * Timing rules for live games, in milliseconds.
 *
 * @param countdownMillis      pause between pairing and the board being revealed
 * @param timeLimitMillis      maximum match length; then the player with more correct cells wins
 * @param reconnectGraceMillis how long a disconnected player has to come back before forfeiting
 * @param previewVoteMillis    how long players have to answer "allow previews?" before the countdown;
 *                             0 means the question isn't asked and previews are off
 * @param previewUses          previews each player gets when both allow them
 * @param previewMillis        how long one preview shows the opponent's board
 */
public record MatchTimings(long countdownMillis, long timeLimitMillis, long reconnectGraceMillis,
                           long previewVoteMillis, int previewUses, long previewMillis) {

    /** Timings without the preview question (previews off). */
    public MatchTimings(long countdownMillis, long timeLimitMillis, long reconnectGraceMillis) {
        this(countdownMillis, timeLimitMillis, reconnectGraceMillis, 0, 3, 5_000);
    }

    public static MatchTimings from(SudokuProperties properties) {
        SudokuProperties.Match match = properties.match();
        return new MatchTimings(match.countdown().toMillis(), match.timeLimit().toMillis(),
                match.reconnectGrace().toMillis(), match.previewVote().toMillis(), match.previewUses(),
                match.previewLength().toMillis());
    }
}

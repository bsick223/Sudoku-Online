package edu.usc.sudoku.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Tunable game settings, bound from {@code sudoku.*} properties (see application.properties).
 *
 * @param matchmaking how opponents are paired
 * @param match       timing rules for live matches
 * @param puzzles     background puzzle generation
 * @param security    session and credential settings
 * @param publicUrl   optional base URL used in password-reset links (defaults to the request's host)
 */
@ConfigurationProperties("sudoku")
public record SudokuProperties(
        @DefaultValue Matchmaking matchmaking,
        @DefaultValue Match match,
        @DefaultValue Puzzles puzzles,
        @DefaultValue Security security,
        String publicUrl) {

    /**
     * Ranked players are paired only when their ratings are within a window that widens the
     * longer they wait, so nobody waits forever on a quiet server.
     */
    public record Matchmaking(
            @DefaultValue("400") int baseRatingWindow,
            @DefaultValue("100") int windowGrowth,
            @DefaultValue("10s") Duration windowGrowthInterval,
            @DefaultValue("1600") int maxRatingWindow,
            @DefaultValue("300ms") Duration tickInterval) {
    }

    /**
     * Match timing. Before an individual-board match, both players are asked whether to allow
     * previews ({@code previewVote} to answer; 0 turns the question and previews off). If both agree,
     * each may look at the opponent's board {@code previewUses} times for {@code previewLength}.
     */
    public record Match(
            @DefaultValue("3s") Duration countdown,
            @DefaultValue("30m") Duration timeLimit,
            @DefaultValue("20s") Duration reconnectGrace,
            @DefaultValue("10s") Duration previewVote,
            @DefaultValue("3") int previewUses,
            @DefaultValue("5s") Duration previewLength) {
    }

    public record Puzzles(
            @DefaultValue("3") int poolSize,
            @DefaultValue("2") int generatorThreads) {
    }

    public record Security(
            @DefaultValue("14d") Duration rememberMeValidity,
            @DefaultValue("30m") Duration passwordResetValidity,
            @DefaultValue("") String passwordBlocklistFile) {
    }
}

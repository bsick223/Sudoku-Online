package edu.usc.sudoku.match;

import java.util.Map;

/** Persists games and applies their consequences (ratings, XP, achievements). */
public interface MatchRecorder {

    /** The countdown ended and play began. */
    void matchStarted(CompetitiveMatch match);

    /**
     * Saves a finished match and updates both players exactly once. Calling it again for the same
     * match changes nothing and returns an empty map.
     *
     * @return each participant's outcome, keyed by player ID
     */
    Map<String, PlayerOutcome> recordResult(CompetitiveMatch match, MatchResult result);

    /** Saves a solved practice puzzle and awards XP. */
    PlayerOutcome recordPractice(PracticeSession session, long durationMillis);
}

package edu.usc.sudoku.match;

import edu.usc.sudoku.player.Player;
import edu.usc.sudoku.puzzle.Difficulty;

/** Creates and starts matches for the matchmaker (a fake is used in matchmaking unit tests). */
public interface MatchFactory {

    /** Creates a match in the WAITING state; nothing runs until {@link #start} is called. */
    CompetitiveMatch createMatch(Player first, Player second, GameMode mode, Difficulty difficulty);

    void start(CompetitiveMatch match);
}

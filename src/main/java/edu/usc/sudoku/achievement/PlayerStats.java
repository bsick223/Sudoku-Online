package edu.usc.sudoku.achievement;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.TreeSet;

import edu.usc.sudoku.match.MatchRepository.GameRecord;
import edu.usc.sudoku.puzzle.Difficulty;

/**
 * Lifetime statistics derived from a player's finished games.
 *
 * @param games          competitive games with a result (wins + losses + draws)
 * @param longestStreak  most consecutive days on which the player completed a puzzle
 * @param currentStreak  consecutive days up to today (or yesterday) with a completed puzzle
 * @param bestSolveMillis fastest win by solving, or {@code null}
 */
public record PlayerStats(int games, int wins, int losses, int draws, int practiceSolved, int fastWins,
                          int flawlessWins, int hardWins, int longestStreak, int currentStreak, int maxRating,
                          Long bestSolveMillis) {

    /** A "fast" win solves the puzzle in under four minutes. */
    public static final long FAST_WIN_MILLIS = 4 * 60 * 1000;

    public static PlayerStats from(List<GameRecord> records, int maxRating, ZoneId zone, LocalDate today) {
        int wins = 0;
        int losses = 0;
        int draws = 0;
        int practice = 0;
        int fast = 0;
        int flawless = 0;
        int hard = 0;
        Long best = null;
        TreeSet<LocalDate> solvedDays = new TreeSet<>();
        for (GameRecord game : records) {
            if (game.isPractice()) {
                practice++;
            } else if (game.won()) {
                wins++;
                if (game.difficulty() == Difficulty.HARD) {
                    hard++;
                }
                if ("solved".equals(game.endReason())) {
                    if (game.durationMillis() < FAST_WIN_MILLIS) {
                        fast++;
                    }
                    if (game.mistakes() == 0) {
                        flawless++;
                    }
                    if (best == null || game.durationMillis() < best) {
                        best = game.durationMillis();
                    }
                }
            } else if (game.lost()) {
                losses++;
            } else if (game.drew()) {
                draws++;
            }
            if (game.solvedPuzzle() && game.endedAt() != null) {
                solvedDays.add(game.endedAt().atZone(zone).toLocalDate());
            }
        }
        int longest = 0;
        int run = 0;
        LocalDate previous = null;
        for (LocalDate day : solvedDays) {
            run = previous != null && previous.plusDays(1).equals(day) ? run + 1 : 1;
            longest = Math.max(longest, run);
            previous = day;
        }
        int current = 0;
        if (previous != null && (previous.equals(today) || previous.equals(today.minusDays(1)))) {
            LocalDate day = previous;
            while (solvedDays.contains(day)) {
                current++;
                day = day.minusDays(1);
            }
        }
        return new PlayerStats(wins + losses + draws, wins, losses, draws, practice, fast, flawless, hard,
                longest, current, maxRating, best);
    }

    /** Percentage of competitive games won, rounded. */
    public int winRate() {
        return games == 0 ? 0 : Math.round(100f * wins / games);
    }
}

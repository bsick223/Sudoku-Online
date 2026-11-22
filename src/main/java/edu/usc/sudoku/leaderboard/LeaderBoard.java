package edu.usc.sudoku.leaderboard;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import org.springframework.stereotype.Service;

import edu.usc.sudoku.account.UserRepository;
import edu.usc.sudoku.puzzle.Difficulty;

/**
 * Competitive standings, one leaderboard per difficulty, ordered by rating. Players with equal ratings
 * share a position ("1, 2, 2, 4"). Every registered player appears, so a new player can always find
 * their own standing.
 */
@Service
public class LeaderBoard {

    /** A player's rating in one difficulty (leaderboard input). */
    public record RatingRecord(long userId, String username, String displayName, String avatar,
                               Difficulty difficulty, int rating) {
    }

    /** A ranked row. */
    public record Entry(int position, long userId, String username, String displayName, String avatar, int rating) {
    }

    /** One page of a leaderboard plus the viewer's own standing (for the pinned row). */
    public record Page(String difficulty, int page, int size, int total, List<Entry> entries, Entry me,
                       Integer myPage) {
    }

    public static final int MAX_PAGE_SIZE = 100;

    private final UserRepository users;

    public LeaderBoard(UserRepository users) {
        this.users = users;
    }

    public Page page(Difficulty difficulty, int page, int size, Long viewerUserId) {
        int pageSize = Math.max(1, Math.min(MAX_PAGE_SIZE, size));
        List<Entry> ranked = ranked(difficulty);
        int pageNumber = Math.max(0, page);
        int from = Math.min(pageNumber * pageSize, ranked.size());
        int to = Math.min(from + pageSize, ranked.size());
        Entry me = null;
        Integer myPage = null;
        if (viewerUserId != null) {
            for (int i = 0; i < ranked.size(); i++) {
                if (ranked.get(i).userId() == viewerUserId) {
                    me = ranked.get(i);
                    myPage = i / pageSize;
                    break;
                }
            }
        }
        return new Page(difficulty.id(), pageNumber, pageSize, ranked.size(),
                List.copyOf(ranked.subList(from, to)), me, myPage);
    }

    /** The top {@code count} players for a difficulty. */
    public List<Entry> getTopPlayers(Difficulty difficulty, int count) {
        List<Entry> ranked = ranked(difficulty);
        return List.copyOf(ranked.subList(0, Math.min(Math.max(0, count), ranked.size())));
    }

    /** A player's position (1 = best), or 0 if they are not registered. */
    public int getPlayerRank(long userId, Difficulty difficulty) {
        return ranked(difficulty).stream().filter(e -> e.userId() == userId).mapToInt(Entry::position)
                .findFirst().orElse(0);
    }

    public int playerCount() {
        return (int) users.count();
    }

    private List<Entry> ranked(Difficulty difficulty) {
        List<RatingRecord> records = users.ratings(difficulty).stream()
                .map(row -> new RatingRecord(row.userId(), row.username(), row.displayName(), row.avatar(),
                        difficulty, row.rating()))
                .toList();
        return assignPositions(sortByRating(filterByDifficulty(records, difficulty)));
    }

    // ------------------------------------------------------------- pure helpers (unit tested)

    /** Highest rating first; ties are listed alphabetically by username so the order is stable. */
    public static List<RatingRecord> sortByRating(Collection<RatingRecord> records) {
        List<RatingRecord> sorted = new ArrayList<>(records);
        sorted.sort(Comparator.comparingInt(RatingRecord::rating).reversed()
                .thenComparing(r -> r.username().toLowerCase(Locale.ROOT))
                .thenComparingLong(RatingRecord::userId));
        return sorted;
    }

    /** Keeps only records for one difficulty. */
    public static List<RatingRecord> filterByDifficulty(Collection<RatingRecord> records, Difficulty difficulty) {
        return records.stream().filter(r -> r.difficulty() == difficulty).toList();
    }

    /** Numbers sorted records; equal ratings share a position (standard competition ranking). */
    public static List<Entry> assignPositions(List<RatingRecord> sorted) {
        List<Entry> entries = new ArrayList<>(sorted.size());
        int position = 0;
        Integer previousRating = null;
        for (int i = 0; i < sorted.size(); i++) {
            RatingRecord record = sorted.get(i);
            if (previousRating == null || record.rating() != previousRating) {
                position = i + 1;
                previousRating = record.rating();
            }
            entries.add(new Entry(position, record.userId(), record.username(), record.displayName(),
                    record.avatar(), record.rating()));
        }
        return entries;
    }
}

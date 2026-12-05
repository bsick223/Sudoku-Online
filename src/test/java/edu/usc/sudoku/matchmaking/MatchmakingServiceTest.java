package edu.usc.sudoku.matchmaking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import edu.usc.sudoku.config.SudokuProperties;
import edu.usc.sudoku.match.CompetitiveMatch;
import edu.usc.sudoku.match.Fakes;
import edu.usc.sudoku.match.GameMode;
import edu.usc.sudoku.match.MatchFactory;
import edu.usc.sudoku.match.MatchTimings;
import edu.usc.sudoku.player.GuestPlayer;
import edu.usc.sudoku.player.Player;
import edu.usc.sudoku.player.RegisteredPlayer;
import edu.usc.sudoku.puzzle.Difficulty;
import edu.usc.sudoku.puzzle.PuzzlePool;
import edu.usc.sudoku.puzzle.SudokuPuzzle;

/** Testing Plan section 4 (Matchmaking and Game Modes), MM01-MM13, plus a concurrency check. */
class MatchmakingServiceTest {

    private static final SudokuPuzzle PUZZLE = SudokuPuzzle.of(Difficulty.EASY,
            "530070000600195000098000060800060003400803001700020006060000280000419005000080079",
            "534678912672195348198342567859761423426853791713924856961537284287419635345286179");

    private final Fakes.MutableClock clock = new Fakes.MutableClock(1_000_000L);
    private final Fakes.Notifier notifier = new Fakes.Notifier();
    private final ConcurrentLinkedQueue<CompetitiveMatch> created = new ConcurrentLinkedQueue<>();
    private PuzzlePool puzzles;
    private MatchmakingService matchmaking;

    /** Builds real (unstarted) matches without a database. */
    private final MatchFactory factory = new MatchFactory() {
        @Override
        public CompetitiveMatch createMatch(Player first, Player second, GameMode mode, Difficulty difficulty) {
            CompetitiveMatch match = new CompetitiveMatch("m" + created.size(), mode, PUZZLE, first, second,
                    new MatchTimings(50, 60_000, 1_000), notifier, new Fakes.Recorder(), Runnable::run, Clock.systemUTC());
            created.add(match);
            return match;
        }

        @Override
        public void start(CompetitiveMatch match) {
            // not started in these tests
        }
    };

    @BeforeEach
    void setUp() {
        SudokuProperties properties = new SudokuProperties(
                new SudokuProperties.Matchmaking(400, 100, Duration.ofSeconds(10), 1600, Duration.ofMillis(300)),
                new SudokuProperties.Match(Duration.ofSeconds(3), Duration.ofMinutes(30), Duration.ofSeconds(20),
                        Duration.ZERO, 3, Duration.ofSeconds(5)),
                new SudokuProperties.Puzzles(1, 1),
                new SudokuProperties.Security(Duration.ofDays(14), Duration.ofMinutes(30), ""),
                null);
        puzzles = new PuzzlePool(properties);
        matchmaking = new MatchmakingService(factory, notifier, puzzles, null, properties, clock);
    }

    @AfterEach
    void tearDown() {
        puzzles.destroy();
    }

    private static RegisteredPlayer player(long id, int rating) {
        return new RegisteredPlayer(id, "p" + id, "fox", rating);
    }

    @Test
    @DisplayName("MM01 Joining puts the player in the Easy queue (size 1)")
    void join() {
        Player a = player(1, 1000);
        assertThat(matchmaking.joinQueue(a, GameMode.RANKED, Difficulty.EASY)).isTrue();
        assertThat(matchmaking.isQueued(a.getPlayerID())).isTrue();
        assertThat(matchmaking.queueSize(GameMode.RANKED, Difficulty.EASY)).isEqualTo(1);
    }

    @Test
    @DisplayName("MM02 Leaving removes the player (Easy queue size 0)")
    void leave() {
        Player a = player(1, 1000);
        matchmaking.joinQueue(a, GameMode.RANKED, Difficulty.EASY);
        assertThat(matchmaking.leaveQueue(a)).isTrue();
        assertThat(matchmaking.isQueued(a.getPlayerID())).isFalse();
        assertThat(matchmaking.queueSize(GameMode.RANKED, Difficulty.EASY)).isZero();
    }

    @Test
    @DisplayName("MM03 A duplicate join is rejected and the queue size stays 1")
    void duplicateJoin() {
        Player a = player(1, 1000);
        matchmaking.joinQueue(a, GameMode.RANKED, Difficulty.EASY);
        assertThat(matchmaking.joinQueue(a, GameMode.RANKED, Difficulty.EASY)).isFalse();
        assertThat(matchmaking.queueSize(GameMode.RANKED, Difficulty.EASY)).isEqualTo(1);
    }

    @Test
    @DisplayName("MM04 Joining Hard after Easy moves the player to Hard")
    void switchDifficulty() {
        Player a = player(1, 1000);
        matchmaking.joinQueue(a, GameMode.RANKED, Difficulty.EASY);
        assertThat(matchmaking.joinQueue(a, GameMode.RANKED, Difficulty.HARD)).isTrue();
        assertThat(matchmaking.queueSize(GameMode.RANKED, Difficulty.EASY)).isZero();
        assertThat(matchmaking.queueSize(GameMode.RANKED, Difficulty.HARD)).isEqualTo(1);
        assertThat(matchmaking.entryFor(a.getPlayerID())).get().extracting(QueueEntry::difficulty).isEqualTo(Difficulty.HARD);
    }

    @Test
    @DisplayName("MM05 Leaving without having joined returns false without crashing")
    void leaveWithoutJoining() {
        assertThat(matchmaking.leaveQueue(player(1, 1000))).isFalse();
    }

    @Test
    @DisplayName("MM06 Similar-rated players in the same queue are matched")
    void sameDifficulty() {
        Player a = player(1, 1000);
        Player b = player(2, 1050);
        matchmaking.joinQueue(a, GameMode.RANKED, Difficulty.MEDIUM);
        matchmaking.joinQueue(b, GameMode.RANKED, Difficulty.MEDIUM);
        assertThat(matchmaking.findOpponent(a)).isEqualTo(b);
    }

    @Test
    @DisplayName("MM07 Players in different difficulties are not matched")
    void differentDifficulties() {
        Player a = player(1, 1000);
        matchmaking.joinQueue(a, GameMode.RANKED, Difficulty.EASY);
        matchmaking.joinQueue(player(2, 1000), GameMode.RANKED, Difficulty.HARD);
        assertThat(matchmaking.findOpponent(a)).isNull();
    }

    @Test
    @DisplayName("MM08 A player alone in a queue has no opponent")
    void emptyQueue() {
        Player a = player(1, 1000);
        matchmaking.joinQueue(a, GameMode.RANKED, Difficulty.MEDIUM);
        assertThat(matchmaking.findOpponent(a)).isNull();
    }

    @Test
    @DisplayName("MM09 Creating a match returns it in WAITING status and removes both players from the queue")
    void createMatch() {
        Player a = player(1, 1000);
        Player b = player(2, 1000);
        matchmaking.joinQueue(a, GameMode.RANKED, Difficulty.EASY);
        matchmaking.joinQueue(b, GameMode.RANKED, Difficulty.EASY);
        CompetitiveMatch match = matchmaking.createMatch(a, b);
        assertThat(match.getStatus()).isEqualTo(CompetitiveMatch.MatchStatus.WAITING);
        assertThat(matchmaking.isQueued(a.getPlayerID())).isFalse();
        assertThat(matchmaking.isQueued(b.getPlayerID())).isFalse();
        assertThat(matchmaking.queueSize(GameMode.RANKED, Difficulty.EASY)).isZero();
    }

    @Test
    @DisplayName("MM10 The closest rating is chosen: A(1000) gets C(1100), not B(1300)")
    void closestRanking() {
        Player a = player(1, 1000);
        Player b = player(2, 1300);
        Player c = player(3, 1100);
        matchmaking.joinQueue(a, GameMode.RANKED, Difficulty.EASY);
        matchmaking.joinQueue(b, GameMode.RANKED, Difficulty.EASY);
        matchmaking.joinQueue(c, GameMode.RANKED, Difficulty.EASY);
        assertThat(matchmaking.findOpponent(a)).isEqualTo(c);
    }

    @Test
    @DisplayName("MM11 An opponent outside the rating window is not matched (until the window widens)")
    void outsideRankingWindow() {
        Player a = player(1, 1000);
        Player b = player(2, 1500);
        matchmaking.joinQueue(a, GameMode.RANKED, Difficulty.EASY);
        matchmaking.joinQueue(b, GameMode.RANKED, Difficulty.EASY);
        assertThat(matchmaking.findOpponent(a)).isNull();
        clock.advance(Duration.ofSeconds(10)); // window 400 -> 500
        assertThat(matchmaking.findOpponent(a)).isEqualTo(b);
    }

    @Test
    @DisplayName("MM12 With equal ratings, the player who joined first is chosen")
    void equalRankings() {
        Player a = player(1, 1000);
        Player b = player(2, 1200);
        Player c = player(3, 1200);
        matchmaking.joinQueue(a, GameMode.RANKED, Difficulty.EASY);
        matchmaking.joinQueue(b, GameMode.RANKED, Difficulty.EASY);
        matchmaking.joinQueue(c, GameMode.RANKED, Difficulty.EASY);
        assertThat(matchmaking.findOpponent(a)).isEqualTo(b);
    }

    @Test
    @DisplayName("MM13 A player can never be matched with themselves")
    void noSelfMatch() {
        Player a = player(1, 1000);
        matchmaking.joinQueue(a, GameMode.RANKED, Difficulty.EASY);
        assertThat(matchmaking.findOpponent(a)).isNull();
        assertThat(matchmaking.matchWaitingPlayers()).isEmpty();
        assertThatThrownBy(() -> matchmaking.createMatch(a, a)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("Guests can play casual but not ranked; casual pairs the longest-waiting players")
    void guestsAndCasual() {
        GuestPlayer guest = new GuestPlayer("g1", "Guest 1111");
        assertThatThrownBy(() -> matchmaking.joinQueue(guest, GameMode.RANKED, Difficulty.EASY))
                .isInstanceOf(IllegalArgumentException.class);
        Player far = player(9, 2500);
        matchmaking.joinQueue(guest, GameMode.CASUAL, Difficulty.EASY);
        matchmaking.joinQueue(far, GameMode.CASUAL, Difficulty.EASY);
        assertThat(matchmaking.findOpponent(guest)).isEqualTo(far); // no rating window in casual
    }

    @Test
    @DisplayName("Ranked on a shared board: accounts only, its own queue, and the rating window applies")
    void sharedBoardRanked() {
        GuestPlayer guest = new GuestPlayer("g2", "Guest 2222");
        assertThatThrownBy(() -> matchmaking.joinQueue(guest, GameMode.SHARED, Difficulty.EASY))
                .isInstanceOf(IllegalArgumentException.class);
        Player me = player(20, 1000);
        Player individual = player(21, 1000);
        Player far = player(22, 2500);
        Player near = player(23, 1050);
        matchmaking.joinQueue(me, GameMode.SHARED, Difficulty.EASY);
        matchmaking.joinQueue(individual, GameMode.RANKED, Difficulty.EASY);
        matchmaking.joinQueue(far, GameMode.SHARED, Difficulty.EASY);
        assertThat(matchmaking.findOpponent(me)).isNull(); // other board style, or outside the rating window
        matchmaking.joinQueue(near, GameMode.SHARED, Difficulty.EASY);
        assertThat(matchmaking.findOpponent(me)).isEqualTo(near);
    }

    @Test
    @DisplayName("Concurrency: 40 players joining from 40 threads are each paired exactly once")
    void concurrentJoinsPairEveryoneOnce() throws Exception {
        int players = 40;
        ExecutorService pool = Executors.newFixedThreadPool(8);
        CountDownLatch start = new CountDownLatch(1);
        List<Player> all = new ArrayList<>();
        for (int i = 0; i < players; i++) {
            Player p = player(100 + i, 1000 + (i % 5) * 10);
            all.add(p);
            pool.submit(() -> {
                start.await();
                return matchmaking.joinQueue(p, GameMode.RANKED, Difficulty.EASY);
            });
        }
        // The matchmaker runs concurrently with the joins.
        Thread matchmaker = Thread.ofPlatform().start(() -> {
            try {
                start.await();
                for (int i = 0; i < 200; i++) {
                    matchmaking.matchWaitingPlayers();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        start.countDown();
        pool.shutdown();
        assertThat(pool.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        matchmaker.join(10_000);
        matchmaking.matchWaitingPlayers();

        Set<String> seen = new HashSet<>();
        for (CompetitiveMatch match : created) {
            assertThat(seen.add(match.getPlayer1().getPlayerID())).as("player in two matches").isTrue();
            assertThat(seen.add(match.getPlayer2().getPlayerID())).as("player in two matches").isTrue();
            assertThat(match.getPlayer1()).isNotEqualTo(match.getPlayer2());
        }
        assertThat(seen).hasSize(players);
        assertThat(matchmaking.queueSize(GameMode.RANKED, Difficulty.EASY)).isZero();
    }
}

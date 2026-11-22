package edu.usc.sudoku.match;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import edu.usc.sudoku.player.Player;
import edu.usc.sudoku.rating.LevelService;

/** Test doubles for the game engine: an in-memory notifier, a counting recorder and a settable clock. */
public final class Fakes {

    private Fakes() {
    }

    /** Collects every message sent to each player. */
    public static final class Notifier implements PlayerNotifier {
        private final Map<String, BlockingQueue<Map<String, Object>>> inboxes = new ConcurrentHashMap<>();
        public final Set<String> disconnected = ConcurrentHashMap.newKeySet();
        public final BlockingQueue<Map<String, Object>> broadcasts = new LinkedBlockingQueue<>();

        @Override
        @SuppressWarnings("unchecked")
        public void send(String playerId, Object message) {
            inbox(playerId).add((Map<String, Object>) message);
        }

        @Override
        public boolean isConnected(String playerId) {
            return !disconnected.contains(playerId);
        }

        @Override
        @SuppressWarnings("unchecked")
        public void broadcast(Object message) {
            broadcasts.add((Map<String, Object>) message);
        }

        public BlockingQueue<Map<String, Object>> inbox(String playerId) {
            return inboxes.computeIfAbsent(playerId, id -> new LinkedBlockingQueue<>());
        }

        /** Waits for the next message of a type, skipping others. */
        public Map<String, Object> await(String playerId, String type, Duration timeout) throws InterruptedException {
            long deadline = System.nanoTime() + timeout.toNanos();
            while (true) {
                long left = deadline - System.nanoTime();
                Map<String, Object> message = inbox(playerId).poll(Math.max(0, left), TimeUnit.NANOSECONDS);
                if (message == null) {
                    throw new AssertionError("No '" + type + "' message for " + playerId + " within " + timeout);
                }
                if (type.equals(message.get("type"))) {
                    return message;
                }
            }
        }
    }

    /** Records how often results are saved. */
    public static final class Recorder implements MatchRecorder {
        public final AtomicInteger started = new AtomicInteger();
        public final AtomicInteger results = new AtomicInteger();
        public volatile MatchResult lastResult;

        @Override
        public void matchStarted(CompetitiveMatch match) {
            started.incrementAndGet();
        }

        @Override
        public Map<String, PlayerOutcome> recordResult(CompetitiveMatch match, MatchResult result) {
            results.incrementAndGet();
            lastResult = result;
            Map<String, PlayerOutcome> outcomes = new HashMap<>();
            for (Player p : List.of(match.getPlayer1(), match.getPlayer2())) {
                String verdict = result.isDraw() ? "draw" : result.getWinner().equals(p) ? "win" : "loss";
                outcomes.put(p.getPlayerID(), new PlayerOutcome(verdict, null, null, 10, LevelService.levelFor(10), List.of()));
            }
            return outcomes;
        }

        @Override
        public PlayerOutcome recordPractice(PracticeSession session, long durationMillis) {
            return new PlayerOutcome("solved", null, null, 20, LevelService.levelFor(20), List.of());
        }
    }

    /** A clock tests can move forward. */
    public static final class MutableClock extends Clock {
        private final AtomicLong millis;

        public MutableClock(long startMillis) {
            this.millis = new AtomicLong(startMillis);
        }

        public void advance(Duration duration) {
            millis.addAndGet(duration.toMillis());
        }

        @Override
        public long millis() {
            return millis.get();
        }

        @Override
        public Instant instant() {
            return Instant.ofEpochMilli(millis.get());
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }
}

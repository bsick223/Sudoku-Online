package edu.usc.sudoku.matchmaking;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;

import jakarta.annotation.PreDestroy;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import edu.usc.sudoku.config.SudokuProperties;
import edu.usc.sudoku.match.CompetitiveMatch;
import edu.usc.sudoku.match.GameMode;
import edu.usc.sudoku.match.MatchFactory;
import edu.usc.sudoku.match.Msg;
import edu.usc.sudoku.match.PlayerNotifier;
import edu.usc.sudoku.player.Player;
import edu.usc.sudoku.player.RegisteredPlayer;
import edu.usc.sudoku.puzzle.Difficulty;
import edu.usc.sudoku.puzzle.PuzzlePool;

/**
 * Matchmaking queues, one per game mode and difficulty.
 *
 * <p><b>Threading.</b> Players join and leave from WebSocket threads while a dedicated
 * "matchmaker" thread pairs them several times a second. One {@link ReentrantLock} guards all queue
 * state, so a player can never be paired twice or be paired after leaving. Matches are created
 * outside the lock so a slow database never blocks other players from joining.
 *
 * <p><b>Pairing.</b> Casual queues pair the two longest-waiting players. Ranked queues pair a player
 * (individual or shared board) with the opponent whose rating is closest, among those within a rating window that starts at
 * {@code baseRatingWindow} and widens by {@code windowGrowth} every {@code windowGrowthInterval};
 * equal distances go to whoever joined first.
 */
@Service
public class MatchmakingService {

    private static final Logger log = LoggerFactory.getLogger(MatchmakingService.class);

    private record QueueKey(GameMode mode, Difficulty difficulty) {
    }

    private final Map<QueueKey, List<QueueEntry>> queues = new HashMap<>();
    private final Map<String, QueueEntry> entriesByPlayer = new HashMap<>();
    private final ReentrantLock lock = new ReentrantLock(true);
    private final AtomicLong sequence = new AtomicLong();

    private final MatchFactory matches;
    private final PlayerNotifier notifier;
    private final PuzzlePool puzzles;
    private final QueueRepository mirror;
    private final SudokuProperties.Matchmaking settings;
    private final Clock clock;
    public enum Lifecycle { NEW, RUNNING, STOPPED }

    private volatile Lifecycle lifecycle = Lifecycle.NEW;
    private ScheduledExecutorService matchmaker;

    public MatchmakingService(MatchFactory matches, PlayerNotifier notifier, PuzzlePool puzzles, QueueRepository mirror,
                              SudokuProperties properties, Clock clock) {
        this.matches = matches;
        this.notifier = notifier;
        this.puzzles = puzzles;
        this.mirror = mirror;
        this.settings = properties.matchmaking();
        this.clock = clock;
        for (GameMode mode : List.of(GameMode.RANKED, GameMode.CASUAL, GameMode.SHARED)) {
            for (Difficulty difficulty : Difficulty.values()) {
                queues.put(new QueueKey(mode, difficulty), new ArrayList<>());
            }
        }
    }

    /** Starts the matchmaker thread once the server is ready. */
    @EventListener(ApplicationReadyEvent.class)
    public synchronized void start() {
        if (lifecycle != Lifecycle.NEW) return;
        long tick = Math.max(50, settings.tickInterval().toMillis());
        matchmaker = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "matchmaker");
            thread.setDaemon(true);
            return thread;
        });
        lifecycle = Lifecycle.RUNNING;
        matchmaker.scheduleWithFixedDelay(this::runMatchmakerSafely, tick, tick, TimeUnit.MILLISECONDS);
    }

    @PreDestroy
    public synchronized void stop() {
        lifecycle = Lifecycle.STOPPED;
        if (matchmaker != null) {
            matchmaker.shutdownNow();
        }
    }

    /**
     * Adds a player to a queue. Joining a different queue moves the player there.
     *
     * @return {@code false} if the player is already waiting in this exact queue
     */
    public boolean joinQueue(Player player, GameMode mode, Difficulty difficulty) {
        if (mode == GameMode.PRACTICE) {
            throw new IllegalArgumentException("Practice doesn't use matchmaking.");
        }
        if (mode.isRated() && player.isGuest()) {
            throw new IllegalArgumentException("Create an account to play ranked matches.");
        }
        QueueEntry entry;
        lock.lock();
        try {
            QueueEntry existing = entriesByPlayer.get(player.getPlayerID());
            if (existing != null && existing.mode() == mode && existing.difficulty() == difficulty) {
                return false;
            }
            if (existing != null) {
                removeLocked(existing);
            }
            entry = new QueueEntry(player, mode, difficulty, clock.millis(), sequence.incrementAndGet());
            queues.get(new QueueKey(mode, difficulty)).add(entry);
            entriesByPlayer.put(player.getPlayerID(), entry);
        } finally {
            lock.unlock();
        }
        puzzles.prefetch(difficulty); // have a board ready by the time an opponent turns up
        mirrorJoin(entry);
        return true;
    }

    /** @return {@code false} if the player was not in any queue */
    public boolean leaveQueue(Player player) {
        return leaveQueue(player.getPlayerID());
    }

    public boolean leaveQueue(String playerId) {
        QueueEntry removed;
        lock.lock();
        try {
            removed = entriesByPlayer.get(playerId);
            if (removed != null) {
                removeLocked(removed);
            }
        } finally {
            lock.unlock();
        }
        if (removed != null) {
            mirrorLeave(removed);
        }
        return removed != null;
    }

    /**
     * The best available opponent for a queued player, or {@code null} if there is none (empty queue,
     * nobody within the rating window, or the player is not queued). A player is never their own opponent.
     */
    public Player findOpponent(Player player) {
        lock.lock();
        try {
            QueueEntry entry = entriesByPlayer.get(player.getPlayerID());
            if (entry == null) {
                return null;
            }
            QueueEntry opponent = bestOpponentLocked(entry, Set.of(), clock.millis());
            return opponent == null ? null : opponent.player();
        } finally {
            lock.unlock();
        }
    }

    /**
     * Removes both players from their queue and creates their match (WAITING until started).
     *
     * @throws IllegalStateException if either player is not queued, or they are in different queues
     */
    public CompetitiveMatch createMatch(Player first, Player second) {
        QueueEntry a;
        QueueEntry b;
        lock.lock();
        try {
            a = entriesByPlayer.get(first.getPlayerID());
            b = entriesByPlayer.get(second.getPlayerID());
            if (a == null || b == null || first.equals(second)) {
                throw new IllegalStateException("Both players must be waiting in a queue.");
            }
            if (a.mode() != b.mode() || a.difficulty() != b.difficulty()) {
                throw new IllegalStateException("Players are waiting in different queues.");
            }
            removeLocked(a);
            removeLocked(b);
        } finally {
            lock.unlock();
        }
        mirrorLeave(a);
        mirrorLeave(b);
        return matches.createMatch(first, second, a.mode(), a.difficulty());
    }

    /**
     * One matchmaking pass over every queue (run by the matchmaker thread). Returns the matches it
     * started.
     */
    public List<CompetitiveMatch> matchWaitingPlayers() {
        List<QueueEntry[]> pairs = new ArrayList<>();
        long now = clock.millis();
        lock.lock();
        try {
            for (List<QueueEntry> queue : queues.values()) {
                Set<QueueEntry> taken = new HashSet<>();
                for (QueueEntry entry : queue) { // oldest first
                    if (taken.contains(entry)) {
                        continue;
                    }
                    QueueEntry opponent = bestOpponentLocked(entry, taken, now);
                    if (opponent != null) {
                        taken.add(entry);
                        taken.add(opponent);
                        pairs.add(new QueueEntry[] {entry, opponent});
                    }
                }
                for (QueueEntry entry : taken) {
                    removeLocked(entry);
                }
            }
        } finally {
            lock.unlock();
        }
        List<CompetitiveMatch> started = new ArrayList<>();
        for (QueueEntry[] pair : pairs) {
            mirrorLeave(pair[0]);
            mirrorLeave(pair[1]);
            try {
                CompetitiveMatch match = matches.createMatch(pair[0].player(), pair[1].player(), pair[0].mode(),
                        pair[0].difficulty());
                matches.start(match);
                started.add(match);
            } catch (RuntimeException e) {
                log.warn("Could not start a match for {} and {}", pair[0].playerId(), pair[1].playerId(), e);
                Msg error = Msg.of("queue.error").with("message", "We couldn't start your match. Please try again.");
                notifier.send(pair[0].playerId(), error);
                notifier.send(pair[1].playerId(), error);
            }
        }
        return started;
    }

    public int queueSize(GameMode mode, Difficulty difficulty) {
        lock.lock();
        try {
            return queues.get(new QueueKey(mode, difficulty)).size();
        } finally {
            lock.unlock();
        }
    }

    public Optional<QueueEntry> entryFor(String playerId) {
        lock.lock();
        try {
            return Optional.ofNullable(entriesByPlayer.get(playerId));
        } finally {
            lock.unlock();
        }
    }

    public boolean isQueued(String playerId) {
        return entryFor(playerId).isPresent();
    }

    /** How far apart two ranked ratings may be for this entry after waiting until {@code now}. */
    public int ratingWindow(QueueEntry entry, long now) {
        long waited = Math.max(0, now - entry.queuedAtMillis());
        long steps = waited / Math.max(1, settings.windowGrowthInterval().toMillis());
        long window = settings.baseRatingWindow() + steps * settings.windowGrowth();
        return (int) Math.min(settings.maxRatingWindow(), window);
    }

    private QueueEntry bestOpponentLocked(QueueEntry entry, Set<QueueEntry> taken, long now) {
        List<QueueEntry> queue = queues.get(new QueueKey(entry.mode(), entry.difficulty()));
        QueueEntry best = null;
        int bestDistance = Integer.MAX_VALUE;
        int window = ratingWindow(entry, now);
        for (QueueEntry candidate : queue) {
            if (candidate == entry || candidate.playerId().equals(entry.playerId()) || taken.contains(candidate)) {
                continue;
            }
            if (!entry.mode().isRated()) {
                return candidate; // casual: longest-waiting first
            }
            int distance = Math.abs(candidate.rating() - entry.rating());
            if (distance > window) {
                continue;
            }
            // Strictly closer wins; on a tie the earlier entry (already held in best) is kept.
            if (distance < bestDistance) {
                best = candidate;
                bestDistance = distance;
            }
        }
        return best;
    }

    private void removeLocked(QueueEntry entry) {
        queues.get(new QueueKey(entry.mode(), entry.difficulty())).remove(entry);
        entriesByPlayer.remove(entry.playerId(), entry);
    }

    private void runMatchmakerSafely() {
        try {
            matchWaitingPlayers();
        } catch (RuntimeException e) {
            log.error("Matchmaking pass failed", e);
        }
    }

    private void mirrorJoin(QueueEntry entry) {
        if (mirror != null && entry.player() instanceof RegisteredPlayer registered) {
            try {
                mirror.upsert(registered.getUserId(), entry.mode().id(), entry.difficulty().id(),
                        LocalDateTime.ofInstant(Instant.ofEpochMilli(entry.queuedAtMillis()), ZoneOffset.UTC));
            } catch (RuntimeException e) {
                log.debug("Queue mirror update failed: {}", e.getMessage());
            }
        }
    }

    private void mirrorLeave(QueueEntry entry) {
        if (mirror != null && entry.player() instanceof RegisteredPlayer registered) {
            try {
                mirror.remove(registered.getUserId());
            } catch (RuntimeException e) {
                log.debug("Queue mirror update failed: {}", e.getMessage());
            }
        }
    }
}

package edu.usc.sudoku.match;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Component;

/**
 * Live games, indexed by player so a reconnecting player finds their match and nobody can be in two
 * games at once. Backed by {@link ConcurrentHashMap}s because matchmaker, match and WebSocket threads
 * all use it.
 */
@Component
public class MatchRegistry {

    private final ConcurrentHashMap<String, GameSession> byPlayer = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, GameSession> byId = new ConcurrentHashMap<>();

    /**
     * Registers a session for its players.
     *
     * @return {@code false} (and registers nothing) if any of the players is already in a game
     */
    public synchronized boolean register(GameSession session, Collection<String> playerIds) {
        for (String playerId : playerIds) {
            if (byPlayer.containsKey(playerId)) {
                return false;
            }
        }
        for (String playerId : playerIds) {
            byPlayer.put(playerId, session);
        }
        byId.put(session.getSessionId(), session);
        return true;
    }

    public boolean register(GameSession session, String... playerIds) {
        return register(session, List.of(playerIds));
    }

    public synchronized void unregister(GameSession session) {
        byPlayer.values().removeIf(existing -> existing == session);
        byId.remove(session.getSessionId(), session);
    }

    public Optional<GameSession> findByPlayer(String playerId) {
        return Optional.ofNullable(byPlayer.get(playerId));
    }

    public Optional<GameSession> findById(String sessionId) {
        return Optional.ofNullable(byId.get(sessionId));
    }

    public boolean isPlaying(String playerId) {
        return byPlayer.containsKey(playerId);
    }

    public int activeCount() {
        return byId.size();
    }
}

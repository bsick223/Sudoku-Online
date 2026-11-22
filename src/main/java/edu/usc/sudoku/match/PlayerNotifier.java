package edu.usc.sudoku.match;

/**
 * Delivers messages to connected players. Implementations must be thread-safe: match threads, game
 * threads and the matchmaker all send concurrently.
 */
public interface PlayerNotifier {

    void send(String playerId, Object message);

    boolean isConnected(String playerId);

    void broadcast(Object message);
}

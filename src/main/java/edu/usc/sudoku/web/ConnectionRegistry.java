package edu.usc.sudoku.web;

import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;

import edu.usc.sudoku.match.PlayerNotifier;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

/**
 * The open WebSocket for each player (at most one: a new tab replaces the old one). Implements
 * {@link PlayerNotifier} for the game engine; safe to call from any thread.
 */
@Component
public class ConnectionRegistry implements PlayerNotifier {

    private static final Logger log = LoggerFactory.getLogger(ConnectionRegistry.class);

    private final ConcurrentHashMap<String, ClientConnection> connections = new ConcurrentHashMap<>();
    private final ObjectMapper json;

    public ConnectionRegistry(ObjectMapper json) {
        this.json = json;
    }

    /** Makes {@code connection} the player's active connection and returns the one it replaced. */
    public ClientConnection register(String playerId, ClientConnection connection) {
        return connections.put(playerId, connection);
    }

    /** Removes the connection only if it is still the active one (a newer tab may have replaced it). */
    public boolean unregister(String playerId, ClientConnection connection) {
        return connections.remove(playerId, connection);
    }

    @Override
    public void send(String playerId, Object message) {
        ClientConnection connection = connections.get(playerId);
        if (connection != null) {
            String text = serialize(message);
            if (text != null) {
                connection.sendText(text);
            }
        }
    }

    @Override
    public boolean isConnected(String playerId) {
        ClientConnection connection = connections.get(playerId);
        return connection != null && connection.isOpen();
    }

    @Override
    public void broadcast(Object message) {
        String text = serialize(message);
        if (text != null) {
            connections.values().forEach(connection -> connection.sendText(text));
        }
    }

    /** Closes a player's connection (used at logout). */
    public void disconnect(String playerId, CloseStatus status) {
        ClientConnection connection = connections.remove(playerId);
        if (connection != null) {
            connection.close(status);
        }
    }

    public int count() {
        return connections.size();
    }

    String serialize(Object message) {
        try {
            return json.writeValueAsString(message);
        } catch (JacksonException e) {
            log.error("Could not serialize message {}", message, e);
            return null;
        }
    }
}

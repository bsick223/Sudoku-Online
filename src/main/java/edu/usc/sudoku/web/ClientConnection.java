package edu.usc.sudoku.web;

import java.io.IOException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;

/**
 * One player's open WebSocket. A raw {@link WebSocketSession} must not be written to by two threads
 * at once, so every send goes through Spring's {@link ConcurrentWebSocketSessionDecorator}, which
 * queues messages from match, game and matchmaker threads and writes them in order.
 */
public final class ClientConnection {

    private static final Logger log = LoggerFactory.getLogger(ClientConnection.class);
    private static final int SEND_TIME_LIMIT_MILLIS = 10_000;
    private static final int BUFFER_LIMIT_BYTES = 512 * 1024;

    private final WebSocketSession session;
    private final String playerId;

    public ClientConnection(WebSocketSession session, String playerId) {
        this.session = new ConcurrentWebSocketSessionDecorator(session, SEND_TIME_LIMIT_MILLIS, BUFFER_LIMIT_BYTES);
        this.playerId = playerId;
    }

    /** Sends an already-serialized JSON message; failures close the connection. */
    public void sendText(String json) {
        if (!session.isOpen()) {
            return;
        }
        try {
            session.sendMessage(new TextMessage(json));
        } catch (IOException | RuntimeException e) {
            log.debug("Send to {} failed: {}", playerId, e.getMessage());
            close(CloseStatus.SESSION_NOT_RELIABLE);
        }
    }

    public void close(CloseStatus status) {
        try {
            session.close(status);
        } catch (IOException | RuntimeException e) {
            log.debug("Close of {} failed: {}", playerId, e.getMessage());
        }
    }

    public boolean isOpen() {
        return session.isOpen();
    }

    public String getSessionId() {
        return session.getId();
    }

    public String getPlayerId() {
        return playerId;
    }
}

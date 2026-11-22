package edu.usc.sudoku.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

import edu.usc.sudoku.web.GameSocketHandler;

/**
 * Registers the game socket at {@code /ws}. No allowed origins are configured, so Spring accepts
 * only same-origin browser connections, which blocks other websites from opening a socket with a
 * player's cookies. Message size limits are applied per connection in {@link GameSocketHandler}.
 */
@Configuration
@EnableWebSocket
public class WebSocketConfig implements WebSocketConfigurer {

    private final GameSocketHandler handler;

    public WebSocketConfig(GameSocketHandler handler) {
        this.handler = handler;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(handler, "/ws");
    }
}

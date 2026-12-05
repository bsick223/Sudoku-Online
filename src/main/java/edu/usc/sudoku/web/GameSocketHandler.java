package edu.usc.sudoku.web;

import java.time.Clock;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import edu.usc.sudoku.match.CompetitiveMatch;
import edu.usc.sudoku.match.GameMode;
import edu.usc.sudoku.match.GameSession;
import edu.usc.sudoku.match.MatchRegistry;
import edu.usc.sudoku.match.MatchService;
import edu.usc.sudoku.match.Msg;
import edu.usc.sudoku.match.PracticeSession;
import edu.usc.sudoku.matchmaking.MatchmakingService;
import edu.usc.sudoku.matchmaking.QueueEntry;
import edu.usc.sudoku.player.Player;
import edu.usc.sudoku.puzzle.Difficulty;
import edu.usc.sudoku.security.CurrentPlayer;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * The live-game protocol at {@code /ws}. Messages are JSON objects with a {@code type}:
 *
 * <pre>
 * client -> server: ping | queue.join {mode, difficulty, board?} | queue.leave | practice.start {difficulty}
 *                   | practice.leave | move {row, col, value} | erase {row, col} | forfeit | resume
 *                   | previews.vote {allow} | preview
 * server -> client: welcome | pong | queue.joined | queue.left | queue.error | match.found | match.started
 *                   | match.state | move.result | move.rejected | opponent.progress | opponent.status | board.update
 *                   | match.over | previews.decided | preview.show | preview.used | preview.rejected
 *                   | practice.started | practice.over | practice.left | leaderboard.updated
 *                   | session.replaced | error
 * </pre>
 *
 * Ranked matches are played on individual boards or, with {@code board: "shared"}, on one shared
 * board (reported back as {@code mode: "shared"}). In shared-board matches {@code board.update} shows
 * each player the opponent's changes (claimed cells, wrong entries and erasures) and both scores.
 *
 * Handlers run on WebSocket I/O threads, so they only validate input and hand work to the
 * matchmaker or to a game's own thread.
 */
@Component
public class GameSocketHandler extends TextWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(GameSocketHandler.class);
    private static final String CONNECTION = "sudoku.connection";
    private static final int MAX_MESSAGE_BYTES = 16 * 1024;

    private final ObjectMapper json;
    private final ConnectionRegistry connections;
    private final MatchmakingService matchmaking;
    private final MatchRegistry games;
    private final MatchService matchService;
    private final PlayerDirectory players;
    private final Clock clock;

    public GameSocketHandler(ObjectMapper json, ConnectionRegistry connections, MatchmakingService matchmaking,
                             MatchRegistry games, MatchService matchService, PlayerDirectory players, Clock clock) {
        this.json = json;
        this.connections = connections;
        this.matchmaking = matchmaking;
        this.games = games;
        this.matchService = matchService;
        this.players = players;
        this.clock = clock;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        String playerId = CurrentPlayer.playerKey(session.getPrincipal());
        if (playerId == null) {
            session.close(CloseStatus.POLICY_VIOLATION.withReason("Sign in or continue as a guest first."));
            return;
        }
        // Game messages are tiny; refuse anything large instead of buffering it.
        session.setTextMessageSizeLimit(MAX_MESSAGE_BYTES);
        session.setBinaryMessageSizeLimit(MAX_MESSAGE_BYTES);
        ClientConnection connection = new ClientConnection(session, playerId);
        session.getAttributes().put(CONNECTION, connection);
        ClientConnection previous = connections.register(playerId, connection);
        if (previous != null && previous != connection) {
            String replaced = connections.serialize(Msg.of("session.replaced")
                    .with("message", "Sudoku Online was opened in another tab or window."));
            if (replaced != null) {
                previous.sendText(replaced);
            }
            previous.close(CloseStatus.NORMAL.withReason("Replaced by a newer connection"));
        }
        Optional<GameSession> game = games.findByPlayer(playerId);
        Optional<QueueEntry> queued = matchmaking.entryFor(playerId);
        connections.send(playerId, Msg.of("welcome")
                .with("inGame", game.isPresent())
                .with("queue", queued.map(entry -> Msg.of("queue.joined")
                        .with("mode", entry.mode().id())
                        .with("difficulty", entry.difficulty().id())
                        .with("waitedMs", clock.millis() - entry.queuedAtMillis())).orElse(null)));
        game.ifPresent(active -> active.playerReconnected(playerId));
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        ClientConnection connection = (ClientConnection) session.getAttributes().get(CONNECTION);
        if (connection == null) {
            return;
        }
        String playerId = connection.getPlayerId();
        JsonNode msg;
        try {
            msg = json.readTree(message.getPayload());
        } catch (JacksonException e) {
            error(playerId, "That message couldn't be read.");
            return;
        }
        String type = msg.path("type").asString("");
        Authentication auth = (Authentication) session.getPrincipal();
        try {
            switch (type) {
                case "ping" -> connections.send(playerId, Msg.of("pong"));
                case "queue.join" -> joinQueue(auth, playerId, msg);
                case "queue.leave" -> connections.send(playerId, Msg.of("queue.left")
                        .with("wasQueued", matchmaking.leaveQueue(playerId)));
                case "practice.start" -> startPractice(auth, playerId, msg);
                case "move" -> activeGame(playerId).submitMove(playerId, intField(msg, "row"), intField(msg, "col"),
                        intField(msg, "value"));
                case "erase" -> activeGame(playerId).submitErase(playerId, intField(msg, "row"), intField(msg, "col"));
                case "forfeit", "practice.leave" -> games.findByPlayer(playerId)
                        .ifPresent(active -> active.forfeit(playerId));
                case "previews.vote" -> activeGame(playerId).votePreviews(playerId,
                        msg.path("allow").isBoolean() && msg.path("allow").booleanValue());
                case "preview" -> activeGame(playerId).requestPreview(playerId);
                case "resume" -> games.findByPlayer(playerId).ifPresentOrElse(
                        active -> connections.send(playerId, active.stateFor(playerId)),
                        () -> connections.send(playerId, Msg.of("no.game")));
                default -> error(playerId, "Unknown message type \"" + type + "\".");
            }
        } catch (IllegalArgumentException | IllegalStateException e) {
            error(playerId, e.getMessage());
        } catch (RuntimeException e) {
            log.error("Error handling {} from {}", type, playerId, e);
            error(playerId, "Something went wrong on the server. Please try again.");
        }
    }

    private void joinQueue(Authentication auth, String playerId, JsonNode msg) {
        GameMode mode = GameMode.fromId(msg.path("mode").asString(null));
        String board = msg.path("board").asString("individual");
        if (mode == GameMode.RANKED && "shared".equals(board)) {
            mode = GameMode.SHARED; // ranked, on a shared board
        } else if (!"individual".equals(board) && !"shared".equals(board)) {
            throw new IllegalArgumentException("Choose individual boards or a shared board.");
        } else if ("shared".equals(board) && mode != GameMode.SHARED) {
            throw new IllegalArgumentException("Shared boards are only available in ranked matches.");
        }
        Difficulty difficulty = Difficulty.fromId(msg.path("difficulty").asString(null));
        if (mode == GameMode.PRACTICE) {
            throw new IllegalArgumentException("Practice starts right away; it doesn't need an opponent.");
        }
        if (games.isPlaying(playerId)) {
            throw new IllegalStateException("Finish your current game before searching for another.");
        }
        Player player = players.playerFor(auth, difficulty);
        if (!matchmaking.joinQueue(player, mode, difficulty)) {
            connections.send(playerId, Msg.of("queue.error").with("message", "You're already searching for that match."));
            return;
        }
        connections.send(playerId, Msg.of("queue.joined")
                .with("mode", mode.id())
                .with("difficulty", difficulty.id())
                .with("rating", player.isGuest() ? null : player.getEloRating())
                .with("waitedMs", 0));
    }

    private void startPractice(Authentication auth, String playerId, JsonNode msg) {
        Difficulty difficulty = Difficulty.fromId(msg.path("difficulty").asString(null));
        Optional<GameSession> current = games.findByPlayer(playerId);
        if (current.isPresent() && current.get() instanceof CompetitiveMatch) {
            throw new IllegalStateException("Finish your match before starting a practice puzzle.");
        }
        if (current.isPresent() && current.get() instanceof PracticeSession old) {
            games.unregister(old);
            old.forfeit(playerId);
        }
        matchmaking.leaveQueue(playerId);
        matchService.startPractice(players.playerFor(auth, difficulty), difficulty);
    }

    private GameSession activeGame(String playerId) {
        return games.findByPlayer(playerId)
                .orElseThrow(() -> new IllegalStateException("You're not in a game right now."));
    }

    /** Integer field, or -1 if missing or not an integer (the game then rejects the move). */
    private static int intField(JsonNode msg, String field) {
        JsonNode node = msg.path(field);
        return node.isInt() ? node.intValue() : -1;
    }

    private void error(String playerId, String message) {
        connections.send(playerId, Msg.of("error").with("message", message));
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        ClientConnection connection = (ClientConnection) session.getAttributes().get(CONNECTION);
        if (connection == null) {
            return;
        }
        String playerId = connection.getPlayerId();
        if (connections.unregister(playerId, connection)) {
            // Only the player's current connection counts; a replaced tab closing changes nothing.
            matchmaking.leaveQueue(playerId);
            games.findByPlayer(playerId).ifPresent(active -> active.playerDisconnected(playerId));
        }
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) throws Exception {
        log.debug("WebSocket transport error: {}", exception.getMessage());
        if (session.isOpen()) {
            session.close(CloseStatus.SERVER_ERROR);
        }
    }
}

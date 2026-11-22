package edu.usc.sudoku.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.CookieManager;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

import edu.usc.sudoku.TestDatabase;
import edu.usc.sudoku.puzzle.SudokuSolver;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * End-to-end over the real network: an embedded server on a random port, real HTTP sign-in with
 * cookies and CSRF, and real WebSocket connections (Testing Plan MM14-MM16, G36-G41, LR05).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class GameSocketIntegrationTest {

    private static final Duration WAIT = Duration.ofSeconds(10);
    private static final String PASSWORD = "Cedar!River42Moon";

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private ObjectMapper json;

    private final java.util.List<Client> clients = new java.util.ArrayList<>();

    @BeforeEach
    void resetDatabase() {
        TestDatabase.reset(jdbc);
    }

    @AfterEach
    void closeSockets() {
        clients.forEach(Client::close);
    }

    /** One browser: its own cookie jar, CSRF token and game socket. */
    private final class Client {
        final CookieManager cookies = new CookieManager();
        final HttpClient http = HttpClient.newBuilder().cookieHandler(cookies).build();
        /** Every message received, in order; await() hands each one out once per type. */
        final List<JsonNode> received = new CopyOnWriteArrayList<>();
        final Map<String, Integer> handedOut = new ConcurrentHashMap<>();
        final BlockingQueue<Boolean> arrivals = new LinkedBlockingQueue<>();
        WebSocket socket;

        Client() {
            clients.add(this);
        }

        String cookie(String name) {
            return cookies.getCookieStore().getCookies().stream().filter(c -> c.getName().equals(name))
                    .map(HttpCookie::getValue).findFirst().orElse(null);
        }

        JsonNode post(String path, Object body) throws Exception {
            if (cookie("XSRF-TOKEN") == null) {
                http.send(HttpRequest.newBuilder(uri("/api/csrf")).GET().build(), HttpResponse.BodyHandlers.discarding());
            }
            HttpResponse<String> response = http.send(HttpRequest.newBuilder(uri(path))
                    .header("Content-Type", "application/json")
                    .header("X-XSRF-TOKEN", cookie("XSRF-TOKEN"))
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
                    .build(), HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).as(path + " -> " + response.body()).isBetween(200, 299);
            return json.readTree(response.body());
        }

        void connect() throws Exception {
            String cookieHeader = cookies.getCookieStore().getCookies().stream()
                    .map(c -> c.getName() + "=" + c.getValue()).collect(Collectors.joining("; "));
            socket = HttpClient.newHttpClient().newWebSocketBuilder()
                    .header("Cookie", cookieHeader)
                    .buildAsync(URI.create("ws://localhost:" + port + "/ws"), new WebSocket.Listener() {
                        private final StringBuilder buffer = new StringBuilder();

                        @Override
                        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
                            buffer.append(data);
                            if (last) {
                                received.add(json.readTree(buffer.toString()));
                                arrivals.add(Boolean.TRUE);
                                buffer.setLength(0);
                            }
                            webSocket.request(1);
                            return null;
                        }
                    }).get(10, TimeUnit.SECONDS);
            await("welcome");
        }

        void send(Map<String, Object> message) {
            socket.sendText(json.writeValueAsString(message), true).join();
        }

        /** The next not-yet-returned message of this type, waiting for it if necessary. */
        JsonNode await(String type) throws InterruptedException {
            long deadline = System.nanoTime() + WAIT.toNanos();
            while (true) {
                int wanted = handedOut.getOrDefault(type, 0);
                int seen = 0;
                for (JsonNode message : received) {
                    if (type.equals(message.path("type").asString()) && seen++ == wanted) {
                        handedOut.put(type, wanted + 1);
                        return message;
                    }
                }
                if (arrivals.poll(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS) == null) {
                    throw new AssertionError("No '" + type + "' message within " + WAIT);
                }
            }
        }

        void close() {
            if (socket != null && !socket.isOutputClosed()) {
                socket.abort();
            }
        }
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    @Test
    @DisplayName("MM14 / MM15 / G36-G40 / LR05 A full ranked match over real sockets")
    void rankedMatchOverWebSockets() throws Exception {
        Client alice = new Client();
        Client bob = new Client();
        alice.post("/api/auth/register", Map.of("username", "alice_ws", "password", PASSWORD));
        bob.post("/api/auth/register", Map.of("username", "bob_ws", "password", PASSWORD));
        alice.connect();
        bob.connect();

        alice.send(Map.of("type", "queue.join", "mode", "ranked", "difficulty", "easy"));
        assertThat(alice.await("queue.joined").path("rating").asInt()).isEqualTo(1000);
        alice.send(Map.of("type", "queue.join", "mode", "ranked", "difficulty", "easy"));
        assertThat(alice.await("queue.error").path("message").asString()).contains("already searching");
        bob.send(Map.of("type", "queue.join", "mode", "ranked", "difficulty", "easy"));

        JsonNode foundA = alice.await("match.found");
        JsonNode foundB = bob.await("match.found");
        String puzzle = foundA.path("puzzle").asString();
        assertThat(foundB.path("puzzle").asString()).isEqualTo(puzzle);
        assertThat(foundA.path("opponent").path("name").asString()).isEqualTo("bob_ws");
        alice.await("match.started");
        bob.await("match.started");

        int[][] grid = new int[9][9];
        for (int i = 0; i < 81; i++) {
            grid[i / 9][i % 9] = puzzle.charAt(i) - '0';
        }
        int[][] solution = new int[9][9];
        for (int r = 0; r < 9; r++) {
            solution[r] = grid[r].clone();
        }
        assertThat(new SudokuSolver().solve(solution)).isTrue();

        int first = puzzle.indexOf('0');
        int wrong = solution[first / 9][first % 9] % 9 + 1;
        alice.send(Map.of("type", "move", "row", first / 9, "col", first % 9, "value", wrong));
        JsonNode wrongResult = alice.await("move.result");
        assertThat(wrongResult.path("correct").asBoolean()).isFalse();
        assertThat(wrongResult.path("mistakes").asInt()).isEqualTo(1);
        alice.send(Map.of("type", "move", "row", first / 9, "col", first % 9, "value", 0)); // G06: 0 is not a number
        assertThat(alice.await("move.rejected").path("reason").asString()).contains("1 to 9");

        for (int i = 0; i < 81; i++) {
            if (puzzle.charAt(i) == '0') {
                alice.send(Map.of("type", "move", "row", i / 9, "col", i % 9, "value", solution[i / 9][i % 9]));
            }
        }
        // The first update reports alice's wrong entry (0 correct); later ones show her real progress.
        JsonNode progress = bob.await("opponent.progress");
        assertThat(progress.path("progress").path("correct").asInt()).isZero();
        progress = bob.await("opponent.progress");
        assertThat(progress.path("progress").path("correct").asInt()).isPositive();
        assertThat(progress.toString()).doesNotContain("board"); // a preview, never the answers

        JsonNode overA = alice.await("match.over");
        JsonNode overB = bob.await("match.over");
        assertThat(overA.path("result").asString()).isEqualTo("win");
        assertThat(overB.path("result").asString()).isEqualTo("loss");
        assertThat(overA.path("winner").asString()).isEqualTo("alice_ws").isEqualTo(overB.path("winner").asString());
        assertThat(overA.path("ratingAfter").asInt()).isEqualTo(1016);
        assertThat(overB.path("ratingAfter").asInt()).isEqualTo(984);
        assertThat(overA.path("ratingChange").asInt()).isEqualTo(16);
        assertThat(overA.path("achievements").get(0).path("code").asString()).isEqualTo("first_win");
        assertThat(bob.await("leaderboard.updated").path("difficulty").asString()).isEqualTo("easy");

        var row = jdbc.sql("SELECT status, end_reason, winner_slot, player1_rating_after, player2_rating_after FROM matches")
                .query().singleRow();
        assertThat(row.get("status")).isEqualTo("completed");
        assertThat(row.get("end_reason")).isEqualTo("solved");
        assertThat(jdbc.sql("SELECT rating_easy FROM users WHERE username = 'alice_ws'").query(Integer.class).single()).isEqualTo(1016);
        assertThat(jdbc.sql("SELECT rating_easy FROM users WHERE username = 'bob_ws'").query(Integer.class).single()).isEqualTo(984);
    }

    @Test
    @DisplayName("MM16 / G41 A player who disconnects mid-match forfeits after the grace period")
    void disconnectAbandonsMatch() throws Exception {
        Client one = new Client();
        Client two = new Client();
        one.post("/api/auth/guest", Map.of());
        two.post("/api/auth/guest", Map.of());
        one.connect();
        two.connect();
        one.send(Map.of("type", "queue.join", "mode", "casual", "difficulty", "medium"));
        two.send(Map.of("type", "queue.join", "mode", "casual", "difficulty", "medium"));
        one.await("match.started");
        two.await("match.started");
        two.socket.abort(); // pulled network cable
        JsonNode status = one.await("opponent.status");
        assertThat(status.path("connected").asBoolean()).isFalse();
        JsonNode over = one.await("match.over");
        assertThat(over.path("result").asString()).isEqualTo("win");
        assertThat(over.path("reason").asString()).isEqualTo("abandoned");
        assertThat(jdbc.sql("SELECT status FROM matches").query(String.class).single()).isEqualTo("abandoned");
    }

    @Test
    @DisplayName("Guests can't queue for ranked; unauthenticated sockets are refused")
    void socketSecurity() throws Exception {
        Client guest = new Client();
        guest.post("/api/auth/guest", Map.of());
        guest.connect();
        guest.send(Map.of("type", "queue.join", "mode", "ranked", "difficulty", "easy"));
        assertThat(guest.await("error").path("message").asString()).contains("account");

        assertThatThrownBy(() -> HttpClient.newHttpClient().newWebSocketBuilder()
                .buildAsync(URI.create("ws://localhost:" + port + "/ws"), new WebSocket.Listener() { })
                .get(10, TimeUnit.SECONDS)).rootCause().hasMessageContaining("401");
    }
}

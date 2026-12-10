package edu.usc.sudoku.match;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import edu.usc.sudoku.IntegrationTestSupport;
import edu.usc.sudoku.account.UserAccount;
import edu.usc.sudoku.account.UserRepository;
import edu.usc.sudoku.achievement.AchievementService;
import edu.usc.sudoku.player.Player;
import edu.usc.sudoku.player.RegisteredPlayer;
import edu.usc.sudoku.puzzle.Difficulty;
import edu.usc.sudoku.web.ConnectionRegistry;
import tools.jackson.databind.JsonNode;

/**
 * Testing Plan D01-D02, D05, LR01, LR04-LR05, MM17 and leaderboard updates: match results are
 * stored once, ratings change only in the match's difficulty, and standings refresh.
 */
class MatchPersistenceIntegrationTest extends IntegrationTestSupport {

    @Autowired
    private MatchService matchService;

    @Autowired
    private UserRepository users;

    @Autowired
    private AchievementService achievements;

    @MockitoSpyBean
    private ConnectionRegistry connections;

    @Autowired
    private MatchRegistry registry;

    private Player playerFor(String username, Difficulty difficulty) {
        UserAccount account = users.findByUsername(username).orElseThrow();
        return new RegisteredPlayer(account.id(), account.username(), account.avatar(), account.rating(difficulty));
    }

    private CompetitiveMatch finish(String winner, String loser, Difficulty difficulty, long millis) {
        Player w = playerFor(winner, difficulty);
        Player l = playerFor(loser, difficulty);
        CompetitiveMatch match = matchService.createMatch(w, l, GameMode.RANKED, difficulty);
        Map<String, PlayerOutcome> outcomes = matchService.recordResult(match, new MatchResult(w, l, millis));
        registry.unregister(match); // what the match thread does when it ends
        assertThat(outcomes).hasSize(2);
        return match;
    }

    private int rating(String username, Difficulty difficulty) {
        return users.findByUsername(username).orElseThrow().rating(difficulty);
    }

    @Test
    @DisplayName("D01 / LR04 / MM17 A finished easy match stores history and changes only easy ratings")
    void storeCompletedMatch() throws Exception {
        MockHttpSession a = register("sudoku_a");
        MockHttpSession b = register("sudoku_b");
        finish("sudoku_a", "sudoku_b", Difficulty.EASY, 120_000);
        assertThat(rating("sudoku_a", Difficulty.EASY)).isEqualTo(1016);
        assertThat(rating("sudoku_b", Difficulty.EASY)).isEqualTo(984);
        assertThat(rating("sudoku_a", Difficulty.MEDIUM)).isEqualTo(1000);
        assertThat(rating("sudoku_a", Difficulty.HARD)).isEqualTo(1000);

        JsonNode historyA = read(getJson("/api/profile/history", a)).path("rows").get(0);
        assertThat(historyA.path("opponent").asString()).isEqualTo("sudoku_b");
        assertThat(historyA.path("result").asString()).isEqualTo("win");
        assertThat(historyA.path("durationMillis").asLong()).isEqualTo(120_000);
        assertThat(historyA.path("ratingAfter").asInt()).isEqualTo(1016);
        assertThat(historyA.path("ratingChange").asInt()).isEqualTo(16);
        JsonNode historyB = read(getJson("/api/profile/history", b)).path("rows").get(0);
        assertThat(historyB.path("result").asString()).isEqualTo("loss");
        assertThat(historyB.path("ratingChange").asInt()).isEqualTo(-16);
    }

    @Test
    @DisplayName("A new account and a replacement login never inherit another player's match history")
    void newAccountHistoryIsIsolated() throws Exception {
        MockHttpSession a = register("sudoku_a");
        register("sudoku_b");
        finish("sudoku_a", "sudoku_b", Difficulty.EASY, 120_000);
        MockHttpSession fresh = register("sudoku_new");

        JsonNode profile = read(getJson("/api/profile", fresh));
        assertThat(profile.path("recentGames").size()).isZero();
        assertThat(profile.path("stats").path("games").asInt()).isZero();
        for (String filter : List.of("", "?result=wins", "?result=losses", "?mode=ranked",
                "?period=7d", "?difficulty=easy", "?page=1&size=1")) {
            JsonNode history = read(getJson("/api/profile/history" + filter, fresh));
            assertThat(history.path("rows").size()).as(filter).isZero();
            assertThat(history.path("total").asInt()).as(filter).isZero();
            assertThat(history.path("stats").path("games").asInt()).as(filter).isZero();
        }

        // Switching accounts in the same browser replaces the session's owner, too.
        var switched = postJson("/api/auth/login", body("login", "sudoku_new", "password", PASSWORD), a)
                .andExpect(status().isOk())
                .andReturn();
        MockHttpSession replacement = (MockHttpSession) switched.getRequest().getSession(false);
        assertThat(read(getJson("/api/profile", replacement)).path("recentGames").size()).isZero();
        assertThat(read(getJson("/api/profile/history", replacement)).path("rows").size()).isZero();

        // The original player's history remains attached to that account.
        MockHttpSession original = login("sudoku_a", PASSWORD);
        assertThat(read(getJson("/api/profile/history", original)).path("total").asInt()).isEqualTo(1);
    }

    @Test
    @DisplayName("D02 Multiple results and achievements are kept per player")
    void multipleResultsAndAchievements() throws Exception {
        MockHttpSession a = register("sudoku_a");
        MockHttpSession b = register("sudoku_b");
        finish("sudoku_a", "sudoku_b", Difficulty.EASY, 120_000);
        finish("sudoku_b", "sudoku_a", Difficulty.MEDIUM, 180_000);
        assertThat(rating("sudoku_a", Difficulty.EASY)).isEqualTo(1016);
        assertThat(rating("sudoku_a", Difficulty.MEDIUM)).isEqualTo(984);
        assertThat(rating("sudoku_a", Difficulty.HARD)).isEqualTo(1000);
        assertThat(read(getJson("/api/profile/history", a)).path("total").asInt()).isEqualTo(2);

        JsonNode achievementsA = read(getJson("/api/profile/achievements", a));
        JsonNode firstWin = null;
        for (JsonNode node : achievementsA) {
            if (node.path("code").asString().equals("first_win")) {
                firstWin = node;
            }
        }
        assertThat(firstWin).isNotNull();
        assertThat(firstWin.path("earned").asBoolean()).isTrue();
        // b also won one match (the medium one), so b has first_win as well; a third player does not.
        MockHttpSession c = register("sudoku_c");
        for (JsonNode node : read(getJson("/api/profile/achievements", c))) {
            assertThat(node.path("earned").asBoolean()).as(node.path("code").asString()).isFalse();
        }
    }

    @Test
    @DisplayName("D05 Delivering the same result or achievement twice changes nothing")
    void duplicateDelivery() throws Exception {
        register("sudoku_a");
        register("sudoku_b");
        CompetitiveMatch match = finish("sudoku_a", "sudoku_b", Difficulty.EASY, 120_000);
        Map<String, PlayerOutcome> again = matchService.recordResult(match,
                new MatchResult(match.getPlayer1(), match.getPlayer2(), 120_000));
        assertThat(again).isEmpty();
        assertThat(rating("sudoku_a", Difficulty.EASY)).isEqualTo(1016);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM matches").query(Long.class).single()).isEqualTo(1);
        long userA = userId("sudoku_a");
        assertThat(achievements.award(userA, "first_win")).isFalse();
        assertThat(jdbc.sql("SELECT COUNT(*) FROM user_achievements WHERE user_id = :u AND achievement_code = 'first_win'")
                .param("u", userA).query(Long.class).single()).isEqualTo(1);
    }

    @Test
    @DisplayName("LR01 / LR05 Rating changes are visible and survive logging out and back in")
    void ratingPersistence() throws Exception {
        MockHttpSession a = register("sudoku_a");
        register("sudoku_b");
        finish("sudoku_a", "sudoku_b", Difficulty.HARD, 300_000);
        postJson("/api/auth/logout", body(), a);
        MockHttpSession again = login("sudoku_a", PASSWORD);
        JsonNode profile = read(getJson("/api/profile", again));
        assertThat(profile.path("ratings").path("hard").asInt()).isEqualTo(1016);
        assertThat(profile.path("standings").path("hard").path("position").asInt()).isEqualTo(1);
        assertThat(profile.path("level").path("totalXp").asInt()).isEqualTo(160); // hard win = 160 XP
    }

    @Test
    @DisplayName("Leaderboard updates after a match, isolates difficulties, pins the viewer, and is broadcast live")
    void leaderboardUpdates() throws Exception {
        MockHttpSession a = register("sudoku_a");
        register("sudoku_b");
        register("sudoku_c");
        finish("sudoku_b", "sudoku_a", Difficulty.HARD, 200_000);

        JsonNode hard = read(getJson("/api/leaderboard?difficulty=hard", a));
        assertThat(hard.path("entries").get(0).path("username").asString()).isEqualTo("sudoku_b");
        assertThat(hard.path("entries").get(0).path("position").asInt()).isEqualTo(1);
        assertThat(hard.path("me").path("username").asString()).isEqualTo("sudoku_a");
        assertThat(hard.path("me").path("position").asInt()).isEqualTo(3); // b 1016, c 1000, a 984

        JsonNode easy = read(getJson("/api/leaderboard?difficulty=easy", a));
        for (JsonNode entry : easy.path("entries")) {
            assertThat(entry.path("rating").asInt()).isEqualTo(1000);
            assertThat(entry.path("position").asInt()).isEqualTo(1);
        }
        verify(connections, atLeastOnce()).broadcast(argThat(message ->
                message instanceof Map<?, ?> map && "leaderboard.updated".equals(map.get("type"))
                        && "hard".equals(map.get("difficulty"))));
        // Anonymous visitors can read the leaderboard but have no pinned row.
        assertThat(read(getJson("/api/leaderboard?difficulty=hard", null)).path("me").isNull()).isTrue();
    }

    @Test
    @DisplayName("Casual matches award XP but leave ratings unchanged")
    void casualMatchesAreUnrated() throws Exception {
        register("sudoku_a");
        register("sudoku_b");
        Player a = playerFor("sudoku_a", Difficulty.EASY);
        Player b = playerFor("sudoku_b", Difficulty.EASY);
        CompetitiveMatch match = matchService.createMatch(a, b, GameMode.CASUAL, Difficulty.EASY);
        Map<String, PlayerOutcome> outcomes = matchService.recordResult(match, new MatchResult(a, b, 90_000));
        registry.unregister(match);
        assertThat(outcomes.get(a.getPlayerID()).ratingChange()).isNull();
        assertThat(outcomes.get(a.getPlayerID()).xpGained()).isEqualTo(80);
        assertThat(rating("sudoku_a", Difficulty.EASY)).isEqualTo(1000);
    }
}

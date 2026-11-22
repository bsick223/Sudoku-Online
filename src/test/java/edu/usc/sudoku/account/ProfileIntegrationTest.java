package edu.usc.sudoku.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpSession;

import edu.usc.sudoku.IntegrationTestSupport;
import edu.usc.sudoku.match.MatchService;
import edu.usc.sudoku.match.PracticeSession;
import edu.usc.sudoku.player.GuestPlayer;
import edu.usc.sudoku.puzzle.Difficulty;
import edu.usc.sudoku.puzzle.PuzzlePool;
import tools.jackson.databind.JsonNode;

/** Testing Plan section 1: profile changes (P), authorization (S08), saves (N02), guests (D06), switching (D07). */
class ProfileIntegrationTest extends IntegrationTestSupport {

    @Autowired
    private MatchService matchService;

    @Autowired
    private PuzzlePool puzzles;

    private String avatarOf(String username) {
        return jdbc.sql("SELECT avatar FROM users WHERE username_key = :k").param("k", username).query(String.class).single();
    }

    @Test
    @DisplayName("P01 Changing the username: the new name logs in, the old one doesn't, the ID is unchanged")
    void changeUsername() throws Exception {
        MockHttpSession session = register("sudoku_om");
        long id = userId("sudoku_om");
        putJson("/api/profile", body("username", "sudoku_om_new"), session).andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("sudoku_om_new"));
        assertThat(login("sudoku_om_new", PASSWORD)).isNotNull();
        assertThat(login("sudoku_om", PASSWORD)).isNull();
        assertThat(userId("sudoku_om_new")).isEqualTo(id);
    }

    @Test
    @DisplayName("P02 Changing to another player's username (any case) is rejected")
    void duplicateUsernameChange() throws Exception {
        MockHttpSession a = register("sudoku_om");
        register("sudoku_peer");
        putJson("/api/profile", body("username", "sudoku_peer"), a).andExpect(status().isConflict());
        putJson("/api/profile", body("username", "SUDOKU_PEER"), a).andExpect(status().isConflict());
        assertThat(userId("sudoku_om")).isPositive();
        assertThat(userId("sudoku_peer")).isPositive();
        // changing only the capitalization of your own name is allowed
        putJson("/api/profile", body("username", "Sudoku_Om"), a).andExpect(status().isOk());
    }

    @Test
    @DisplayName("P03 Invalid username edits are rejected and nothing else changes")
    void invalidUsernameEdits() throws Exception {
        MockHttpSession a = register("sudoku_om");
        for (String bad : List.of("", "ab", "a".repeat(31), "om player", "om!")) {
            putJson("/api/profile", body("username", bad, "avatar", "owl"), a).andExpect(status().isBadRequest());
        }
        assertThat(userId("sudoku_om")).isPositive();
        assertThat(avatarOf("sudoku_om")).isEqualTo("fox");
    }

    @Test
    @DisplayName("P04 Saving an avatar changes only your own")
    void saveAvatar() throws Exception {
        MockHttpSession a = register("player_a");
        register("player_b");
        putJson("/api/profile", body("avatar", "owl"), a).andExpect(status().isOk());
        assertThat(read(getJson("/api/profile", a)).path("avatar").asString()).isEqualTo("owl");
        assertThat(avatarOf("player_a")).isEqualTo("owl");
        assertThat(avatarOf("player_b")).isEqualTo("fox");
    }

    @Test
    @DisplayName("P05 / P06 Board theme and a rebound erase key are saved and returned with the session")
    void themeAndKeybinding() throws Exception {
        MockHttpSession a = register("player_a");
        putJson("/api/profile", body("theme", "dark", "keybinds", Map.of("erase", "Delete")), a).andExpect(status().isOk());
        JsonNode prefs = read(getJson("/api/session", a)).path("user").path("preferences");
        assertThat(prefs.path("theme").asString()).isEqualTo("dark");
        assertThat(prefs.path("keybinds").path("erase").asString()).isEqualTo("Delete");
        assertThat(prefs.path("keybinds").path("notes").asString()).isEqualTo("N");
    }

    @Test
    @DisplayName("P07 Unsupported avatar, theme and key are rejected one at a time; saved values stay")
    void unsupportedPreferences() throws Exception {
        MockHttpSession a = register("player_a");
        putJson("/api/profile", body("avatar", "unknown_avatar"), a).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.field").value("avatar"));
        putJson("/api/profile", body("theme", "unknown_theme"), a).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.field").value("theme"));
        putJson("/api/profile", body("keybinds", Map.of("erase", "Hyper+Banana")), a).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.field").value("keybinds"));
        putJson("/api/profile", body("accent", "neon"), a).andExpect(status().isBadRequest());
        JsonNode prefs = read(getJson("/api/session", a)).path("user");
        assertThat(prefs.path("avatar").asString()).isEqualTo("fox");
        assertThat(prefs.path("preferences").path("theme").asString()).isEqualTo("light");
        assertThat(prefs.path("preferences").path("keybinds").path("erase").asString()).isEqualTo("Backspace");
    }

    @Test
    @DisplayName("P08 Several changes save together; password, ratings and other players are untouched")
    void multipleChanges() throws Exception {
        MockHttpSession a = register("sudoku_om");
        register("player_b");
        String hash = jdbc.sql("SELECT password_hash FROM users WHERE username_key='sudoku_om'").query(String.class).single();
        putJson("/api/profile", body("username", "sudoku_om_new", "avatar", "owl", "theme", "dark",
                "keybinds", Map.of("erase", "Delete")), a).andExpect(status().isOk());
        JsonNode user = read(getJson("/api/session", a)).path("user");
        assertThat(user.path("username").asString()).isEqualTo("sudoku_om_new");
        assertThat(user.path("avatar").asString()).isEqualTo("owl");
        assertThat(user.path("preferences").path("theme").asString()).isEqualTo("dark");
        assertThat(user.path("preferences").path("keybinds").path("erase").asString()).isEqualTo("Delete");
        assertThat(user.path("ratings").path("easy").asInt()).isEqualTo(1000);
        assertThat(jdbc.sql("SELECT password_hash FROM users WHERE username_key='sudoku_om_new'").query(String.class).single())
                .isEqualTo(hash);
        assertThat(avatarOf("player_b")).isEqualTo("fox");
    }

    @Test
    @DisplayName("S08 / W03 Another player can't read your private settings or change your profile by ID")
    void unauthorizedProfileAccess() throws Exception {
        register("player_a", PASSWORD, "a@example.com");
        long a = userId("player_a");
        MockHttpSession b = register("player_b");
        JsonNode publicView = read(getJson("/api/users/" + a + "/profile", b).andExpect(status().isOk()));
        assertThat(publicView.has("preferences")).isFalse();
        assertThat(publicView.has("email")).isFalse();
        putJson("/api/users/" + a + "/profile", body("avatar", "owl"), b).andExpect(status().isForbidden());
        putJson("/api/profile", body("userId", a, "avatar", "owl"), b).andExpect(status().isForbidden());
        assertThat(avatarOf("player_a")).isEqualTo("fox");
        assertThat(avatarOf("player_b")).isEqualTo("fox");
    }

    @Test
    @DisplayName("Guests are signed in but have no profile access and cannot change accounts")
    void guestRestrictions() throws Exception {
        var result = postJson("/api/auth/guest", body(), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.guest").value(true)).andReturn();
        MockHttpSession guest = (MockHttpSession) result.getRequest().getSession(false);
        getJson("/api/profile", guest).andExpect(status().isForbidden());
        putJson("/api/profile", body("avatar", "owl"), guest).andExpect(status().isForbidden());
        getJson("/api/leaderboard?difficulty=easy", guest).andExpect(status().isOk());
        assertThat(read(getJson("/api/session", guest)).path("guestInfo").path("name").asString()).startsWith("Guest ");
    }

    @Test
    @DisplayName("N02 Twenty profile saves each finish (committed) in under 300 ms")
    void profileSaveSpeed() throws Exception {
        MockHttpSession a = register("speedy");
        List<String> avatars = List.of("owl", "cat", "bear", "fox");
        for (int i = 0; i < 20; i++) {
            String avatar = avatars.get(i % avatars.size());
            long start = System.nanoTime();
            putJson("/api/profile", body("avatar", avatar), a).andExpect(status().isOk());
            long millis = (System.nanoTime() - start) / 1_000_000;
            assertThat(millis).as("save %d took %d ms", i, millis).isLessThan(300);
            assertThat(avatarOf("speedy")).isEqualTo(avatar);
        }
    }

    @Test
    @DisplayName("D06 A guest who registers keeps their XP and game history in one new account")
    void guestConversion() throws Exception {
        var result = postJson("/api/auth/guest", body(), null).andReturn();
        MockHttpSession guest = (MockHttpSession) result.getRequest().getSession(false);
        String token = read(getJson("/api/session", guest)).path("guestInfo").path("name").asString();
        assertThat(token).startsWith("Guest ");
        String guestKey = jdbc.sql("SELECT guest_key FROM guests").query(String.class).single();
        String guestName = jdbc.sql("SELECT guest_name FROM guests").query(String.class).single();
        // Seed guest progress: a solved practice puzzle through the real recorder.
        GuestPlayer player = new GuestPlayer(guestKey, guestName);
        PracticeSession practice = new PracticeSession("p1", player, puzzles.take(Difficulty.EASY),
                new edu.usc.sudoku.match.MatchTimings(0, 60_000, 1_000), new edu.usc.sudoku.match.Fakes.Notifier(),
                matchService, Runnable::run, java.time.Clock.systemUTC());
        matchService.recordPractice(practice, 95_000);
        assertThat(jdbc.sql("SELECT xp FROM guests").query(Integer.class).single()).isEqualTo(20);

        var registered = postJson("/api/auth/register", body("username", "sudoku_guest", "password", PASSWORD), guest)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.guestProgressTransferred").value(true)).andReturn();
        MockHttpSession account = (MockHttpSession) registered.getRequest().getSession(false);
        assertThat(countUsers()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM guests").query(Long.class).single()).isZero();
        JsonNode profile = read(getJson("/api/profile", account));
        assertThat(profile.path("level").path("totalXp").asInt()).isEqualTo(20);
        assertThat(profile.path("stats").path("practiceSolved").asInt()).isEqualTo(1);
        assertThat(read(getJson("/api/profile/history", account)).path("total").asInt()).isEqualTo(1);
    }

    @Test
    @DisplayName("D07 Signing out and in as someone else shows only the new player's data")
    void switchAccounts() throws Exception {
        MockHttpSession a = register("player_a");
        putJson("/api/profile", body("theme", "dark", "avatar", "owl"), a).andExpect(status().isOk());
        postJson("/api/auth/logout", body(), a).andExpect(status().isNoContent());
        register("player_b");
        MockHttpSession b = login("player_b", PASSWORD);
        JsonNode user = read(getJson("/api/session", b)).path("user");
        assertThat(user.path("username").asString()).isEqualTo("player_b");
        assertThat(user.path("avatar").asString()).isEqualTo("fox");
        assertThat(user.path("preferences").path("theme").asString()).isEqualTo("light");
    }
}

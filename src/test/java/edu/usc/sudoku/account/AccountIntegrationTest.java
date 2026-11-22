package edu.usc.sudoku.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpSession;

import edu.usc.sudoku.IntegrationTestSupport;
import tools.jackson.databind.JsonNode;

/** Testing Plan section 1: registration (A), sign-in and sessions (S), credential storage (W06), performance (N). */
class AccountIntegrationTest extends IntegrationTestSupport {

    @Autowired
    private PasswordBlocklist blocklist;

    @Test
    @DisplayName("A01 A valid account is created once, can log in, and starts at 1000/1000/1000 with no history")
    void createValidAccount() throws Exception {
        MockHttpSession session = register("sudoku_new");
        assertThat(countUsers()).isEqualTo(1);
        assertThat(login("sudoku_new", PASSWORD)).isNotNull();
        JsonNode profile = read(getJson("/api/profile", session).andExpect(status().isOk()));
        assertThat(profile.path("ratings").path("easy").asInt()).isEqualTo(1000);
        assertThat(profile.path("ratings").path("medium").asInt()).isEqualTo(1000);
        assertThat(profile.path("ratings").path("hard").asInt()).isEqualTo(1000);
        assertThat(profile.path("stats").path("games").asInt()).isZero();
        assertThat(profile.path("recentGames").size()).isZero();
        assertThat(profile.path("achievements").path("earned").asInt()).isZero();
    }

    @Test
    @DisplayName("A02 Missing username or password is rejected with no account and no session")
    void missingFields() throws Exception {
        postJson("/api/auth/register", body("password", PASSWORD), null).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.field").value("username"));
        postJson("/api/auth/register", body("username", "sudoku_new"), null).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.field").value("password"));
        postJson("/api/auth/register", body(), null).andExpect(status().isBadRequest());
        postJson("/api/auth/register", body("username", null, "password", null), null).andExpect(status().isBadRequest());
        assertThat(countUsers()).isZero();
        getJson("/api/profile", null).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("A03 Username length and character rules are enforced; rejected attempts create nothing")
    void usernameRules() throws Exception {
        for (String bad : List.of("ab", "a".repeat(31), "om player", "om!")) {
            postJson("/api/auth/register", body("username", bad, "password", PASSWORD), null)
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.field").value("username"));
        }
        assertThat(countUsers()).isZero();
        register("abc");
        register("a".repeat(30));
        register("om_42");
        assertThat(countUsers()).isEqualTo(3);
    }

    @Test
    @DisplayName("A04 Duplicate usernames are rejected regardless of case; the original is unchanged")
    void duplicateUsernames() throws Exception {
        register("sudoku_om");
        String hash = jdbc.sql("SELECT password_hash FROM users").query(String.class).single();
        postJson("/api/auth/register", body("username", "sudoku_om", "password", "another long passphrase"), null)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.field").value("username"));
        postJson("/api/auth/register", body("username", "SUDOKU_OM", "password", "another long passphrase"), null)
                .andExpect(status().isConflict());
        assertThat(countUsers()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT password_hash FROM users").query(String.class).single()).isEqualTo(hash);
    }

    @Test
    @DisplayName("A05 / A06 / A07 Password length, passphrases with Unicode, and compromised passwords")
    void passwordRules() throws Exception {
        postJson("/api/auth/register", body("username", "short_pw", "password", "CedarRiver42Mo"), null)
                .andExpect(status().isBadRequest());
        register("fifteen", "CedarRiver42Moo", null);
        assertThat(login("fifteen", "CedarRiver42Moo")).isNotNull();
        String sixtyFour = "Cedar!River42Moon".repeat(4).substring(0, 64);
        register("sixty_four", sixtyFour, null);
        assertThat(login("sixty_four", sixtyFour)).isNotNull();

        register("passphrase", "cedar river moon", null);
        assertThat(login("passphrase", "cedar river moon")).isNotNull();
        register("unicode_pw", "Cèdre rivière lune", null);
        assertThat(login("unicode_pw", "Cèdre rivière lune")).isNotNull();
        assertThat(login("unicode_pw", "Cedre riviere lune")).isNull();

        blocklist.add("Password123456789");
        postJson("/api/auth/register", body("username", "breached", "password", "Password123456789"), null)
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value(
                        org.hamcrest.Matchers.containsString("breach")));
        assertThat(jdbc.sql("SELECT COUNT(*) FROM users WHERE username_key = 'breached'").query(Long.class).single()).isZero();
    }

    @Test
    @DisplayName("A08 Two simultaneous registrations of one name create exactly one account")
    void simultaneousDuplicateRegistration() throws Exception {
        CyclicBarrier barrier = new CyclicBarrier(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        Callable<Integer> attempt = () -> {
            barrier.await();
            return postJson("/api/auth/register", body("username", "sudoku_race", "password", PASSWORD), null)
                    .andReturn().getResponse().getStatus();
        };
        Future<Integer> first = pool.submit(attempt);
        Future<Integer> second = pool.submit(attempt);
        List<Integer> statuses = List.of(first.get(), second.get());
        pool.shutdown();
        assertThat(statuses).containsExactlyInAnyOrder(201, 409);
        assertThat(countUsers()).isEqualTo(1);
    }

    @Test
    @DisplayName("S01 Sign-in works with any capitalization of the username, and with the email")
    void signIn() throws Exception {
        register("sudoku_om", PASSWORD, "om@usc.edu");
        long id = userId("sudoku_om");
        for (String login : List.of("sudoku_om", "SUDOKU_OM", "om@usc.edu")) {
            MockHttpSession session = login(login, PASSWORD);
            assertThat(session).as(login).isNotNull();
            assertThat(read(getJson("/api/session", session)).path("user").path("userId").asLong()).isEqualTo(id);
        }
        assertThat(countUsers()).isEqualTo(1);
    }

    @Test
    @DisplayName("S02 / W02 Wrong password, wrong case and unknown user get the same generic message and no session")
    void invalidCredentials() throws Exception {
        register("sudoku_om");
        String expected = "Incorrect username or password.";
        for (Object[] attempt : new Object[][] {{"sudoku_om", "Wrong!River42Moon"}, {"sudoku_om", "cedar!River42Moon"},
                {"sudoku_absent", PASSWORD}}) {
            var result = postJson("/api/auth/login", body("login", attempt[0], "password", attempt[1]), null)
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.error").value(expected))
                    .andReturn();
            var session = result.getRequest().getSession(false);
            assertThat(session == null || session.getAttribute("SPRING_SECURITY_CONTEXT") == null).isTrue();
        }
    }

    @Test
    @DisplayName("S03 Blank sign-in fields report missing input")
    void blankSignIn() throws Exception {
        postJson("/api/auth/login", body("login", "", "password", PASSWORD), null).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.field").value("login"));
        postJson("/api/auth/login", body("login", "sudoku_om", "password", ""), null).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.field").value("password"));
        postJson("/api/auth/login", body(), null).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("S04 After logout the old session can neither read nor update the profile")
    void logoutInvalidatesSession() throws Exception {
        MockHttpSession session = register("sudoku_om");
        postJson("/api/auth/logout", body(), session).andExpect(status().isNoContent());
        getJson("/api/profile", session).andExpect(status().isUnauthorized());
        putJson("/api/profile", body("avatar", "owl"), session).andExpect(status().isUnauthorized());
        assertThat(jdbc.sql("SELECT avatar FROM users").query(String.class).single()).isEqualTo("fox");
    }

    @Test
    @DisplayName("S05 / S06 Missing, invented and expired sessions are rejected")
    void invalidSessions() throws Exception {
        register("sudoku_om");
        getJson("/api/profile", null).andExpect(status().isUnauthorized());
        getJson("/api/profile", new MockHttpSession(null, "invented-session-id")).andExpect(status().isUnauthorized());
        MockHttpSession expired = login("sudoku_om", PASSWORD);
        expired.invalidate(); // what the server does when a session passes its timeout
        putJson("/api/profile", body("theme", "dark"), expired).andExpect(status().isUnauthorized());
        assertThat(jdbc.sql("SELECT board_theme FROM users").query(String.class).single()).isEqualTo("light");
    }

    @Test
    @DisplayName("S07 Concurrent users each see only their own data")
    void isolateUsers() throws Exception {
        MockHttpSession a = register("player_a");
        MockHttpSession b = register("player_b");
        putJson("/api/profile", body("theme", "dark"), a).andExpect(status().isOk());
        assertThat(read(getJson("/api/session", a)).path("user").path("preferences").path("theme").asString()).isEqualTo("dark");
        assertThat(read(getJson("/api/session", b)).path("user").path("preferences").path("theme").asString()).isEqualTo("light");
        assertThat(read(getJson("/api/session", b)).path("user").path("username").asString()).isEqualTo("player_b");
    }

    @Test
    @DisplayName("W06 Passwords are salted hashes: never plaintext, different for equal passwords, never returned")
    void credentialStorage() throws Exception {
        MockHttpSession a = register("hash_a");
        register("hash_b");
        List<String> hashes = jdbc.sql("SELECT password_hash FROM users ORDER BY user_id").query(String.class).list();
        assertThat(hashes).hasSize(2).doesNotContain(PASSWORD);
        assertThat(hashes.get(0)).startsWith("{pbkdf2@").isNotEqualTo(hashes.get(1));
        assertThat(login("hash_a", PASSWORD)).isNotNull();
        assertThat(login("hash_a", PASSWORD + "x")).isNull();
        String profile = getJson("/api/profile", a).andReturn().getResponse().getContentAsString();
        assertThat(profile).doesNotContain(hashes.get(0)).doesNotContain("password");
    }

    @Test
    @DisplayName("N01 Twenty registrations each complete in under 5 seconds")
    void registrationSpeed() throws Exception {
        for (int i = 0; i < 20; i++) {
            long start = System.nanoTime();
            register("speedy_" + i);
            long millis = (System.nanoTime() - start) / 1_000_000;
            assertThat(millis).as("registration %d took %d ms", i, millis).isLessThan(5000);
        }
    }

    @Test
    @DisplayName("N03 Eight simultaneous logins all succeed with distinct identities")
    void eightSimultaneousLogins() throws Exception {
        for (int i = 0; i < 8; i++) {
            register("crowd_" + i);
        }
        CyclicBarrier barrier = new CyclicBarrier(8);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        List<Future<Long>> results = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            String name = "crowd_" + i;
            results.add(pool.submit(() -> {
                barrier.await();
                MockHttpSession session = login(name, PASSWORD);
                return read(getJson("/api/session", session)).path("user").path("userId").asLong();
            }));
        }
        List<Long> ids = new ArrayList<>();
        for (Future<Long> result : results) {
            ids.add(result.get());
        }
        pool.shutdown();
        assertThat(ids).doesNotHaveDuplicates().hasSize(8);
        for (int i = 0; i < 8; i++) {
            assertThat(ids.get(i)).isEqualTo(userId("crowd_" + i));
        }
    }

    @Test
    @DisplayName("Ten failed sign-ins lock that username for a while, even with the right password next")
    void bruteForceThrottle() throws Exception {
        register("locked_out");
        for (int i = 0; i < 10; i++) {
            postJson("/api/auth/login", body("login", "locked_out", "password", "wrong guess number " + i), null)
                    .andExpect(status().isUnauthorized());
        }
        postJson("/api/auth/login", body("login", "LOCKED_OUT", "password", PASSWORD), null)
                .andExpect(status().isTooManyRequests());
        assertThat(login("someone_else", PASSWORD)).isNull(); // other accounts are unaffected (and unknown here)
    }

    @Test
    @DisplayName("Remember-me: 'keep me signed in' issues a cookie that signs the player back in")
    void rememberMe() throws Exception {
        register("stay_signed_in");
        var result = postJson("/api/auth/login", body("login", "stay_signed_in", "password", PASSWORD, "rememberMe", true), null)
                .andExpect(status().isOk()).andReturn();
        jakarta.servlet.http.Cookie cookie = result.getResponse().getCookie("remember-me");
        assertThat(cookie).isNotNull();
        assertThat(cookie.getMaxAge()).isPositive();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/profile").cookie(cookie))
                .andExpect(status().isOk());
    }
}

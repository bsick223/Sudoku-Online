package edu.usc.sudoku;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Base for integration tests: the full Spring Boot application (security, controllers, services,
 * JDBC) on a separate in-memory test database, which is emptied before every test.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class IntegrationTestSupport {

    protected static final String PASSWORD = "Cedar!River42Moon";

    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected JdbcClient jdbc;

    @Autowired
    protected ObjectMapper json;

    @BeforeEach
    void resetDatabase() {
        TestDatabase.reset(jdbc);
    }

    protected static Map<String, Object> body(Object... keyValues) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            map.put((String) keyValues[i], keyValues[i + 1]);
        }
        return map;
    }

    protected ResultActions postJson(String url, Object payload, MockHttpSession session) throws Exception {
        var request = post(url).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(payload));
        return mvc.perform(session == null ? request : request.session(session));
    }

    protected ResultActions putJson(String url, Object payload, MockHttpSession session) throws Exception {
        var request = put(url).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(payload));
        return mvc.perform(session == null ? request : request.session(session));
    }

    protected ResultActions getJson(String url, MockHttpSession session) throws Exception {
        var request = get(url).accept(MediaType.APPLICATION_JSON);
        return mvc.perform(session == null ? request : request.session(session));
    }

    /** Registers an account and returns its signed-in session. */
    protected MockHttpSession register(String username) throws Exception {
        return register(username, PASSWORD, null);
    }

    protected MockHttpSession register(String username, String password, String email) throws Exception {
        MvcResult result = postJson("/api/auth/register", body("username", username, "password", password, "email", email), null)
                .andReturn();
        if (result.getResponse().getStatus() != 201) {
            throw new AssertionError("Registration failed: " + result.getResponse().getContentAsString());
        }
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    /** Logs in and returns the session, or {@code null} if the login was rejected. */
    protected MockHttpSession login(String login, String password) throws Exception {
        MvcResult result = postJson("/api/auth/login", body("login", login, "password", password), null).andReturn();
        return result.getResponse().getStatus() == 200 ? (MockHttpSession) result.getRequest().getSession(false) : null;
    }

    protected JsonNode read(ResultActions actions) throws Exception {
        return json.readTree(actions.andReturn().getResponse().getContentAsString());
    }

    protected long userId(String username) {
        return jdbc.sql("SELECT user_id FROM users WHERE username_key = :k").param("k", username.toLowerCase())
                .query(Long.class).single();
    }

    protected long countUsers() {
        return jdbc.sql("SELECT COUNT(*) FROM users").query(Long.class).single();
    }
}

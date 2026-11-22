package edu.usc.sudoku.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import edu.usc.sudoku.IntegrationTestSupport;

/** Testing Plan white-box cases W01, W03-W05 and N05: branches, ownership checks and storage failures. */
class FaultInjectionIntegrationTest extends IntegrationTestSupport {

    @MockitoSpyBean
    private UserRepository users;

    @Test
    @DisplayName("W01 Invalid registration never reaches storage; valid registration inserts exactly once")
    void validationBranches() throws Exception {
        postJson("/api/auth/register", body("username", "om!", "password", PASSWORD), null).andExpect(status().isBadRequest());
        verify(users, never()).insert(any());
        register("sudoku_new");
        verify(users, times(1)).insert(any());
        assertThat(countUsers()).isEqualTo(1);
    }

    @Test
    @DisplayName("W03 Ownership is checked before anything is written")
    void authorizationBranches() throws Exception {
        MockHttpSession owner = register("player_a");
        MockHttpSession other = register("player_b");
        long ownerId = userId("player_a");
        reset(users);
        putJson("/api/users/" + ownerId + "/profile", body("avatar", "owl"), owner).andExpect(status().isOk());
        verify(users, times(1)).updateProfile(anyLong(), any());
        reset(users);
        putJson("/api/users/" + ownerId + "/profile", body("avatar", "cat"), other).andExpect(status().isForbidden());
        putJson("/api/users/" + ownerId + "/profile", body("avatar", "cat"), null).andExpect(status().isUnauthorized());
        verify(users, never()).updateProfile(anyLong(), any());
    }

    @Test
    @DisplayName("W04 A storage failure during registration leaves no account or session; the retry works")
    void registrationFailure() throws Exception {
        doThrow(new DataAccessResourceFailureException("database unavailable")).when(users).insert(any());
        var result = postJson("/api/auth/register", body("username", "sudoku_new", "password", PASSWORD), null)
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error").value(Matchers.containsString("nothing was saved")))
                .andReturn();
        var session = result.getRequest().getSession(false);
        assertThat(session == null || session.getAttribute("SPRING_SECURITY_CONTEXT") == null).isTrue();
        assertThat(countUsers()).isZero();
        reset(users);
        register("sudoku_new");
        assertThat(countUsers()).isEqualTo(1);
        assertThat(login("sudoku_new", PASSWORD)).isNotNull();
    }

    @Test
    @DisplayName("W05 / N05 A failed profile save reports failure and keeps every old value; the retry saves all")
    void profileSaveFailure() throws Exception {
        MockHttpSession session = register("sudoku_om");
        Map<String, Object> changes = body("username", "sudoku_om_new", "avatar", "owl", "theme", "dark",
                "keybinds", Map.of("erase", "Delete"));
        doThrow(new DataAccessResourceFailureException("database unavailable")).when(users).updateProfile(anyLong(), any());
        putJson("/api/profile", changes, session).andExpect(status().isServiceUnavailable());
        var row = jdbc.sql("SELECT username, avatar, board_theme, keybinds FROM users").query().singleRow();
        assertThat(row.get("username")).isEqualTo("sudoku_om");
        assertThat(row.get("avatar")).isEqualTo("fox");
        assertThat(row.get("board_theme")).isEqualTo("light");
        assertThat((String) row.get("keybinds")).contains("Backspace");
        reset(users);
        putJson("/api/profile", changes, session).andExpect(status().isOk());
        var saved = jdbc.sql("SELECT username, avatar, board_theme, keybinds FROM users").query().singleRow();
        assertThat(saved.get("username")).isEqualTo("sudoku_om_new");
        assertThat(saved.get("avatar")).isEqualTo("owl");
        assertThat(saved.get("board_theme")).isEqualTo("dark");
        assertThat((String) saved.get("keybinds")).contains("Delete");
    }
}

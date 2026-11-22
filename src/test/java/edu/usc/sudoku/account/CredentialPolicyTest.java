package edu.usc.sudoku.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import edu.usc.sudoku.config.SudokuProperties;
import edu.usc.sudoku.web.ApiException;

/** Testing Plan section 1, unit-level validation (A02, A03, A05, A06, A07, P03, P07). */
class CredentialPolicyTest {

    private CredentialPolicy policy;

    @BeforeEach
    void setUp() {
        SudokuProperties properties = new SudokuProperties(null, null, null,
                new SudokuProperties.Security(java.time.Duration.ofDays(14), java.time.Duration.ofMinutes(30), ""), null);
        PasswordBlocklist blocklist = new PasswordBlocklist(properties);
        blocklist.add("Password123456789"); // the compromised-password fixture
        policy = new CredentialPolicy(blocklist);
    }

    private static String letters(int n) {
        return "a".repeat(n);
    }

    @Test
    @DisplayName("A02 Missing username or password is rejected (blank and null)")
    void missingFields() {
        assertThatThrownBy(() -> policy.requireUsername(null)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> policy.requireUsername("   ")).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> policy.requirePassword(null, "om")).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> policy.requirePassword("", "om")).isInstanceOf(ApiException.class);
    }

    @Test
    @DisplayName("A03 Usernames: 3 and 30 letters and om_42 accepted; 2, 31, spaces and ! rejected")
    void usernameBoundaries() {
        assertThat(policy.requireUsername(letters(3))).isEqualTo("aaa");
        assertThat(policy.requireUsername(letters(30))).hasSize(30);
        assertThat(policy.requireUsername("om_42")).isEqualTo("om_42");
        assertThatThrownBy(() -> policy.requireUsername(letters(2))).hasMessageContaining("at least 3");
        assertThatThrownBy(() -> policy.requireUsername(letters(31))).hasMessageContaining("at most 30");
        assertThatThrownBy(() -> policy.requireUsername("om player")).hasMessageContaining("letters, numbers");
        assertThatThrownBy(() -> policy.requireUsername("om!")).hasMessageContaining("letters, numbers");
    }

    @Test
    @DisplayName("A05 Passwords: 14 characters rejected, 15 and 64 accepted exactly as entered")
    void passwordLength() {
        assertThatThrownBy(() -> policy.requirePassword("CedarRiver42Mo", "sudoku_new"))
                .hasMessageContaining("at least 15");
        assertThat(policy.requirePassword("CedarRiver42Moo", "sudoku_new")).isEqualTo("CedarRiver42Moo");
        String sixtyFour = "Cedar!River42Moon".repeat(4).substring(0, 64);
        assertThat(policy.requirePassword(sixtyFour, "sudoku_new")).isEqualTo(sixtyFour);
        assertThatThrownBy(() -> policy.requirePassword("x".repeat(64) + "y".repeat(65), "u"))
                .hasMessageContaining("at most 128");
    }

    @Test
    @DisplayName("A06 Passphrases with spaces and Unicode are accepted without a character mix")
    void passphrasesAndUnicode() {
        assertThat(policy.requirePassword("cedar river moon", "sudoku_new")).isEqualTo("cedar river moon");
        String unicode = "Cèdre rivière lune";
        assertThat(policy.requirePassword(unicode, "sudoku_new")).isEqualTo(unicode);
        // The same text typed in decomposed form normalizes to the same stored password.
        String decomposed = "Cèdre rivière lune";
        assertThat(policy.normalizePassword(decomposed)).isEqualTo(policy.normalizePassword(unicode));
    }

    @Test
    @DisplayName("A07 A compromised password is rejected despite its length")
    void compromisedPassword() {
        assertThatThrownBy(() -> policy.requirePassword("Password123456789", "sudoku_new"))
                .isInstanceOf(ApiException.class).hasMessageContaining("data breach");
        assertThatThrownBy(() -> policy.requirePassword("password123456789", "sudoku_new"))
                .hasMessageContaining("data breach");
    }

    @Test
    @DisplayName("Passwords equal to the username or a single repeated character are rejected")
    void weakPasswords() {
        assertThatThrownBy(() -> policy.requirePassword("averylongusername", "AVeryLongUsername"))
                .hasMessageContaining("username");
        assertThatThrownBy(() -> policy.requirePassword("zzzzzzzzzzzzzzzz", "u")).hasMessageContaining("repeating");
    }

    @Test
    @DisplayName("Emails are optional but must look valid when given")
    void emails() {
        assertThat(policy.optionalEmail("  ")).isNull();
        assertThat(policy.optionalEmail(" om@usc.edu ")).isEqualTo("om@usc.edu");
        assertThatThrownBy(() -> policy.optionalEmail("not-an-email")).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> policy.optionalEmail("a@b")).isInstanceOf(ApiException.class);
    }

    @Test
    @DisplayName("P07 Unsupported avatars, themes and key identifiers are rejected")
    void catalogValidation() {
        assertThat(ProfileCatalog.isAvatar("owl")).isTrue();
        assertThat(ProfileCatalog.isAvatar("unknown_avatar")).isFalse();
        assertThat(ProfileCatalog.isTheme("dark")).isTrue();
        assertThat(ProfileCatalog.isTheme("unknown_theme")).isFalse();
        assertThat(Keybinds.isSupportedKey("Delete")).isTrue();
        assertThat(Keybinds.isSupportedKey("Ctrl+Shift+F12")).isTrue();
        assertThat(Keybinds.isSupportedKey("Hyper+Banana")).isFalse();
        assertThat(Keybinds.isSupportedKey("5")).isFalse(); // digits always enter numbers
        assertThatThrownBy(() -> Keybinds.validate("standard", Map.of("erase", "Hyper+Banana")))
                .hasMessageContaining("supported key");
        assertThatThrownBy(() -> Keybinds.validate("standard", Map.of("teleport", "T")))
                .hasMessageContaining("Unknown shortcut");
    }

    @Test
    @DisplayName("Shortcuts must be unique and may not reuse the preset's movement keys")
    void keybindConflicts() {
        assertThat(Keybinds.validate("standard", Map.of("erase", "Delete")))
                .containsEntry("erase", "Delete").containsEntry("notes", "N");
        assertThatThrownBy(() -> Keybinds.validate("standard", Map.of("erase", "N")))
                .hasMessageContaining("unique");
        assertThatThrownBy(() -> Keybinds.validate("wasd", Map.of("notes", "W")))
                .hasMessageContaining("moves the selection");
        assertThat(Keybinds.validate("wasd", Map.of("notes", "Ctrl+W"))).containsEntry("notes", "Ctrl+W");
    }
}

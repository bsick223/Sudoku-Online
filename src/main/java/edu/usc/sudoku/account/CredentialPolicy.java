package edu.usc.sudoku.account;

import java.text.Normalizer;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import edu.usc.sudoku.web.ApiException;

/**
 * Rules for usernames, passwords, emails and display names (Testing Plan A02-A07).
 *
 * <p>Passwords follow current NIST guidance: at least 15 characters, no forced mix of symbols or
 * capitals (passphrases and any Unicode are welcome), and never a password known from a breach.
 * Passwords are Unicode-normalized (NFC) so the same text typed on different devices always matches.
 */
@Component
public class CredentialPolicy {

    public static final int USERNAME_MIN = 3;
    public static final int USERNAME_MAX = 30;
    public static final int PASSWORD_MIN = 15;
    public static final int PASSWORD_MAX = 128;
    public static final int DISPLAY_NAME_MAX = 40;
    public static final int EMAIL_MAX = 254;

    private static final Pattern USERNAME_CHARS = Pattern.compile("[A-Za-z0-9_]+");
    private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s.]+(\\.[^@\\s.]+)+");

    private final PasswordBlocklist blocklist;

    public CredentialPolicy(PasswordBlocklist blocklist) {
        this.blocklist = blocklist;
    }

    /** Returns the trimmed username or throws a 400 explaining what is wrong with it. */
    public String requireUsername(String raw) {
        if (raw == null || raw.isBlank()) {
            throw ApiException.badRequest("username", "Choose a username.");
        }
        String username = raw.trim();
        if (username.length() < USERNAME_MIN) {
            throw ApiException.badRequest("username", "Usernames need at least " + USERNAME_MIN + " characters.");
        }
        if (username.length() > USERNAME_MAX) {
            throw ApiException.badRequest("username", "Usernames can be at most " + USERNAME_MAX + " characters.");
        }
        if (!USERNAME_CHARS.matcher(username).matches()) {
            throw ApiException.badRequest("username", "Use only letters, numbers, and underscores.");
        }
        return username;
    }

    /** Unicode-normalizes a password exactly as it will be stored and checked (NFC). */
    public String normalizePassword(String raw) {
        return raw == null ? null : Normalizer.normalize(raw, Normalizer.Form.NFC);
    }

    /** Returns the normalized password or throws a 400 explaining what is wrong with it. */
    public String requirePassword(String raw, String username) {
        if (raw == null || raw.isEmpty()) {
            throw ApiException.badRequest("password", "Enter a password.");
        }
        String password = normalizePassword(raw);
        int length = password.codePointCount(0, password.length());
        if (length < PASSWORD_MIN) {
            throw ApiException.badRequest("password",
                    "Use at least " + PASSWORD_MIN + " characters. A short phrase works well.");
        }
        if (length > PASSWORD_MAX) {
            throw ApiException.badRequest("password", "Passwords can be at most " + PASSWORD_MAX + " characters.");
        }
        if (password.codePoints().distinct().count() == 1) {
            throw ApiException.badRequest("password", "Avoid repeating a single character.");
        }
        if (username != null && password.equalsIgnoreCase(username)) {
            throw ApiException.badRequest("password", "Your password can't be your username.");
        }
        if (blocklist.isCompromised(password)) {
            throw ApiException.badRequest("password",
                    "That password has appeared in a data breach. Please choose a different one.");
        }
        return password;
    }

    /** Email is optional: blank becomes {@code null}; anything else must look like an address. */
    public String optionalEmail(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String email = raw.trim();
        if (email.length() > EMAIL_MAX || !EMAIL.matcher(email).matches()) {
            throw ApiException.badRequest("email", "Enter a valid email address.");
        }
        return email;
    }

    /** Display names: 1-40 visible characters, inner whitespace collapsed. */
    public String requireDisplayName(String raw) {
        if (raw == null || raw.isBlank()) {
            throw ApiException.badRequest("displayName", "Enter a display name.");
        }
        String name = Normalizer.normalize(raw.strip().replaceAll("\\s+", " "), Normalizer.Form.NFC);
        if (name.codePoints().anyMatch(Character::isISOControl)) {
            throw ApiException.badRequest("displayName", "Display names can't contain control characters.");
        }
        if (name.codePointCount(0, name.length()) > DISPLAY_NAME_MAX) {
            throw ApiException.badRequest("displayName",
                    "Display names can be at most " + DISPLAY_NAME_MAX + " characters.");
        }
        return name;
    }
}

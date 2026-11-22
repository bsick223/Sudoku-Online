package edu.usc.sudoku.account;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Map;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import edu.usc.sudoku.match.MatchRepository;
import edu.usc.sudoku.web.ApiException;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/** Creating accounts and changing profiles. */
@Service
public class AccountService {

    /** Registration form values. Email and display name are optional. */
    public record Registration(String email, String username, String password, String displayName) {
    }

    /**
     * A profile edit. {@code null} fields are left unchanged. All provided fields are validated before
     * anything is written, and everything is saved in one statement, so a save is all-or-nothing.
     */
    public record ProfileUpdate(String username, String displayName, String avatar, String theme, String accent,
                                String keybindPreset, Map<String, String> keybinds, Boolean timerEnabled) {
    }

    private static final TypeReference<Map<String, String>> STRING_MAP = new TypeReference<>() {
    };

    private final UserRepository users;
    private final GuestRepository guests;
    private final MatchRepository matches;
    private final CredentialPolicy policy;
    private final PasswordEncoder encoder;
    private final TransactionTemplate transactions;
    private final ObjectMapper json;
    private final Clock clock;

    public AccountService(UserRepository users, GuestRepository guests, MatchRepository matches,
                          CredentialPolicy policy, PasswordEncoder encoder, TransactionTemplate transactions,
                          ObjectMapper json, Clock clock) {
        this.users = users;
        this.guests = guests;
        this.matches = matches;
        this.policy = policy;
        this.encoder = encoder;
        this.transactions = transactions;
        this.json = json;
        this.clock = clock;
    }

    /**
     * Creates an account. If {@code guestKey} is given, the guest's XP and games move to the new
     * account in the same transaction (guest-to-registered conversion).
     *
     * @throws ApiException 400 for invalid input, 409 if the username or email is taken
     */
    public UserAccount register(Registration form, String guestKey) {
        String username = policy.requireUsername(form.username());
        String password = policy.requirePassword(form.password(), username);
        String email = policy.optionalEmail(form.email());
        String displayName = form.displayName() == null || form.displayName().isBlank()
                ? username : policy.requireDisplayName(form.displayName());
        if (users.usernameTaken(username, null)) {
            throw ApiException.conflict("username", "That username is taken.");
        }
        if (email != null && users.emailTaken(email, null)) {
            throw ApiException.conflict("email", "An account already uses that email.");
        }
        String hash = encoder.encode(password); // slow by design; done before the transaction opens
        Long id = transactions.execute(status -> {
            long userId;
            try {
                userId = users.insert(new UserRepository.NewUser(username, displayName, email, hash,
                        ProfileCatalog.DEFAULT_AVATAR, ProfileCatalog.DEFAULT_THEME, ProfileCatalog.DEFAULT_ACCENT,
                        Keybinds.DEFAULT_PRESET, toJson(Keybinds.DEFAULTS), true, 0, LocalDateTime.now(clock)));
            } catch (DuplicateKeyException e) {
                // Another request registered the same name between our check and the insert.
                if (users.usernameTaken(username, null)) {
                    throw ApiException.conflict("username", "That username is taken.");
                }
                throw ApiException.conflict("email", "An account already uses that email.");
            }
            if (guestKey != null) {
                guests.find(guestKey).ifPresent(guest -> {
                    users.addXp(userId, guest.xp());
                    matches.reassignGuest(guestKey, userId);
                    guests.delete(guestKey);
                });
            }
            return userId;
        });
        return users.findById(id).orElseThrow();
    }

    /**
     * Saves profile changes for {@code targetUserId}. Ownership is checked before anything else:
     * players may only change their own profile.
     *
     * @throws ApiException 403 if acting on someone else's profile, 400 for invalid values,
     *                      409 if the new username is taken
     */
    public UserAccount updateProfile(long actingUserId, long targetUserId, ProfileUpdate update) {
        if (actingUserId != targetUserId) {
            throw ApiException.forbidden("You can only change your own profile.");
        }
        UserAccount current = users.findById(targetUserId)
                .orElseThrow(() -> ApiException.notFound("Player not found."));

        String username = update.username() == null ? current.username() : policy.requireUsername(update.username());
        String displayName = update.displayName() == null ? current.displayName()
                : policy.requireDisplayName(update.displayName());
        String avatar = update.avatar() == null ? current.avatar() : update.avatar();
        if (!ProfileCatalog.isAvatar(avatar)) {
            throw ApiException.badRequest("avatar", "Choose one of the available avatars.");
        }
        String theme = update.theme() == null ? current.theme() : update.theme();
        if (!ProfileCatalog.isTheme(theme)) {
            throw ApiException.badRequest("theme", "Choose one of the available board themes.");
        }
        String accent = update.accent() == null ? current.accent() : update.accent();
        if (!ProfileCatalog.isAccent(accent)) {
            throw ApiException.badRequest("accent", "Choose one of the available accent colors.");
        }
        String preset = update.keybindPreset() == null ? current.keybindPreset() : update.keybindPreset();
        if (!Keybinds.isPreset(preset)) {
            throw ApiException.badRequest("keybindPreset", "Unknown keybind preset.");
        }
        Map<String, String> keybinds = Keybinds.validate(preset,
                update.keybinds() == null ? keybinds(current) : update.keybinds());
        boolean timer = update.timerEnabled() == null ? current.timerEnabled() : update.timerEnabled();

        if (!username.equals(current.username()) && users.usernameTaken(username, targetUserId)) {
            throw ApiException.conflict("username", "That username is taken.");
        }
        try {
            users.updateProfile(targetUserId, new UserRepository.ProfileValues(username, displayName, avatar, theme,
                    accent, preset, toJson(keybinds), timer));
        } catch (DuplicateKeyException e) {
            throw ApiException.conflict("username", "That username is taken.");
        }
        return users.findById(targetUserId).orElseThrow();
    }

    /** A player's saved shortcuts, with defaults for anything missing. */
    public Map<String, String> keybinds(UserAccount account) {
        Map<String, String> saved;
        try {
            saved = json.readValue(account.keybindsJson(), STRING_MAP);
        } catch (JacksonException | IllegalArgumentException e) {
            saved = Map.of();
        }
        try {
            return Keybinds.validate(account.keybindPreset(), saved);
        } catch (ApiException e) {
            return Keybinds.validate(Keybinds.DEFAULT_PRESET, Map.of());
        }
    }

    private String toJson(Map<String, String> keybinds) {
        return json.writeValueAsString(keybinds);
    }
}

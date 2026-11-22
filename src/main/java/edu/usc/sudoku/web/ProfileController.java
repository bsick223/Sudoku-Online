package edu.usc.sudoku.web;

import java.util.List;
import java.util.Map;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import edu.usc.sudoku.account.AccountService;
import edu.usc.sudoku.account.ProfileService;
import edu.usc.sudoku.achievement.AchievementView;
import edu.usc.sudoku.security.CurrentPlayer;
import edu.usc.sudoku.security.UserPrincipal;

/**
 * Profile endpoints (registered players only). Every write goes through
 * {@link AccountService#updateProfile}, which refuses to change anyone's profile but the caller's.
 */
@RestController
public class ProfileController {

    /** Profile edit body. {@code userId}, if sent, must be the caller's own ID. */
    public record ProfileRequest(Long userId, String username, String displayName, String avatar, String theme,
                                 String accent, String keybindPreset, Map<String, String> keybinds,
                                 Boolean timerEnabled) {

        AccountService.ProfileUpdate toUpdate() {
            return new AccountService.ProfileUpdate(username, displayName, avatar, theme, accent, keybindPreset,
                    keybinds, timerEnabled);
        }
    }

    private final AccountService accounts;
    private final ProfileService profiles;

    public ProfileController(AccountService accounts, ProfileService profiles) {
        this.accounts = accounts;
        this.profiles = profiles;
    }

    @GetMapping("/api/profile")
    public Map<String, Object> myProfile(Authentication authentication) {
        return profiles.overview(CurrentPlayer.requireUser(authentication).getUserId());
    }

    @PutMapping("/api/profile")
    public Map<String, Object> updateMyProfile(@RequestBody ProfileRequest body, Authentication authentication) {
        UserPrincipal me = CurrentPlayer.requireUser(authentication);
        long target = body.userId() == null ? me.getUserId() : body.userId();
        accounts.updateProfile(me.getUserId(), target, body.toUpdate());
        return profiles.overview(me.getUserId());
    }

    @GetMapping("/api/profile/history")
    public Map<String, Object> history(Authentication authentication,
                                       @RequestParam(defaultValue = "all") String result,
                                       @RequestParam(defaultValue = "all") String period,
                                       @RequestParam(defaultValue = "all") String mode,
                                       @RequestParam(defaultValue = "all") String difficulty,
                                       @RequestParam(defaultValue = "0") int page,
                                       @RequestParam(defaultValue = "10") int size) {
        long userId = CurrentPlayer.requireUser(authentication).getUserId();
        return profiles.history(userId, result, period, mode, difficulty, page, size);
    }

    @GetMapping("/api/profile/achievements")
    public List<AchievementView> achievements(Authentication authentication) {
        return profiles.achievementList(CurrentPlayer.requireUser(authentication).getUserId());
    }

    /** Another player's public profile; private details (email, preferences) only for yourself. */
    @GetMapping("/api/users/{userId}/profile")
    public Map<String, Object> userProfile(@PathVariable long userId, Authentication authentication) {
        UserPrincipal me = CurrentPlayer.requireUser(authentication);
        return me.getUserId() == userId ? profiles.overview(userId) : profiles.publicProfile(userId);
    }

    @PutMapping("/api/users/{userId}/profile")
    public Map<String, Object> updateUserProfile(@PathVariable long userId, @RequestBody ProfileRequest body,
                                                 Authentication authentication) {
        UserPrincipal me = CurrentPlayer.requireUser(authentication);
        accounts.updateProfile(me.getUserId(), userId, body.toUpdate());
        return profiles.overview(me.getUserId());
    }
}

package edu.usc.sudoku.web;

import java.util.LinkedHashMap;
import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import edu.usc.sudoku.account.AccountService;
import edu.usc.sudoku.account.CredentialPolicy;
import edu.usc.sudoku.account.GuestService;
import edu.usc.sudoku.account.PasswordResetService;
import edu.usc.sudoku.account.UserAccount;
import edu.usc.sudoku.account.UserRepository;
import edu.usc.sudoku.config.SudokuProperties;
import edu.usc.sudoku.security.CurrentPlayer;
import edu.usc.sudoku.security.GuestPrincipal;
import edu.usc.sudoku.security.LoginThrottle;
import edu.usc.sudoku.security.SessionService;
import edu.usc.sudoku.security.UserPrincipal;

/** Sign-in, registration, guest sessions and password resets ({@code /api/auth/*}). Logout is handled by Spring Security. */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    public record LoginRequest(String login, String password, Boolean rememberMe) {
    }

    public record RegisterRequest(String email, String username, String password, String confirmPassword,
                                  String displayName, Boolean rememberMe) {
    }

    public record GuestRequest(String token) {
    }

    public record ForgotRequest(String email) {
    }

    public record ResetRequest(String token, String password, String confirmPassword) {
    }

    private static final String BAD_CREDENTIALS = "Incorrect username or password.";

    private final AuthenticationManager authenticationManager;
    private final SessionService sessions;
    private final AccountService accounts;
    private final GuestService guests;
    private final PasswordResetService resets;
    private final CredentialPolicy policy;
    private final UserRepository users;
    private final SessionController sessionViews;
    private final SudokuProperties properties;
    private final LoginThrottle throttle;

    public AuthController(AuthenticationManager authenticationManager, SessionService sessions,
                          AccountService accounts, GuestService guests, PasswordResetService resets,
                          CredentialPolicy policy, UserRepository users, SessionController sessionViews,
                          SudokuProperties properties, LoginThrottle throttle) {
        this.throttle = throttle;
        this.authenticationManager = authenticationManager;
        this.sessions = sessions;
        this.accounts = accounts;
        this.guests = guests;
        this.resets = resets;
        this.policy = policy;
        this.users = users;
        this.sessionViews = sessionViews;
        this.properties = properties;
    }

    /**
     * Signs in with a username (any capitalization) or email plus password. Unknown accounts and
     * wrong passwords get the same message, so the response never reveals which accounts exist.
     */
    @PostMapping("/login")
    public Map<String, Object> login(@RequestBody LoginRequest body, HttpServletRequest request,
                                     HttpServletResponse response) {
        boolean noLogin = body.login() == null || body.login().isBlank();
        boolean noPassword = body.password() == null || body.password().isEmpty();
        if (noLogin || noPassword) {
            throw ApiException.badRequest(noLogin ? "login" : "password",
                    noLogin && noPassword ? "Enter your username and password."
                            : noLogin ? "Enter your username or email." : "Enter your password.");
        }
        if (throttle.isBlocked(body.login())) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, null,
                    "Too many failed attempts. Please wait a few minutes and try again.");
        }
        Authentication authentication;
        try {
            authentication = authenticationManager.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(
                    body.login().trim(), policy.normalizePassword(body.password())));
        } catch (AuthenticationException e) {
            throttle.recordFailure(body.login());
            throw ApiException.unauthorized(BAD_CREDENTIALS);
        }
        throttle.recordSuccess(body.login());
        sessions.establish(authentication, request, response, Boolean.TRUE.equals(body.rememberMe()));
        return sessionViews.view(authentication);
    }

    /**
     * Creates an account and signs it in. When called from a guest session, the guest's XP and games
     * move to the new account.
     */
    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> register(@RequestBody RegisterRequest body, Authentication current,
                                        HttpServletRequest request, HttpServletResponse response) {
        if (body.confirmPassword() != null && !body.confirmPassword().equals(body.password())) {
            throw ApiException.badRequest("confirmPassword", "Passwords don't match.");
        }
        GuestPrincipal guest = CurrentPlayer.guest(current);
        UserAccount account = accounts.register(new AccountService.Registration(body.email(), body.username(),
                body.password(), body.displayName()), guest == null ? null : guest.guestKey());
        UserPrincipal principal = new UserPrincipal(account.id(), account.passwordHash());
        Authentication authentication = UsernamePasswordAuthenticationToken.authenticated(principal, null,
                principal.getAuthorities());
        sessions.establish(authentication, request, response, Boolean.TRUE.equals(body.rememberMe()));
        principal.eraseCredentials();
        Map<String, Object> view = new LinkedHashMap<>(sessionViews.view(authentication));
        view.put("guestProgressTransferred", guest != null);
        return view;
    }

    /** Starts a guest session, or resumes one when the browser still has its guest token. */
    @PostMapping("/guest")
    public Map<String, Object> guest(@RequestBody(required = false) GuestRequest body, Authentication current,
                                     HttpServletRequest request, HttpServletResponse response) {
        if (CurrentPlayer.user(current) != null) {
            throw ApiException.conflict(null, "You're already signed in.");
        }
        GuestService.GuestSession guest = guests.startOrResume(body == null ? null : body.token());
        Authentication authentication = UsernamePasswordAuthenticationToken.authenticated(guest.principal(), null,
                GuestPrincipal.authorities());
        sessions.establish(authentication, request, response, false);
        Map<String, Object> view = new LinkedHashMap<>(sessionViews.view(authentication));
        view.put("guestToken", guest.token());
        return view;
    }

    /** Live check for the registration and edit-profile forms. */
    @GetMapping("/username-available")
    public Map<String, Object> usernameAvailable(@RequestParam String username, Authentication current) {
        String candidate;
        try {
            candidate = policy.requireUsername(username);
        } catch (ApiException e) {
            return Map.of("available", false, "reason", e.getMessage());
        }
        UserPrincipal user = CurrentPlayer.user(current);
        boolean taken = users.usernameTaken(candidate, user == null ? null : user.getUserId());
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("available", !taken);
        view.put("reason", taken ? "That username is taken." : null);
        return view;
    }

    @PostMapping("/forgot-password")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Map<String, Object> forgotPassword(@RequestBody ForgotRequest body, HttpServletRequest request) {
        resets.requestReset(body.email(), baseUrl(request));
        return Map.of("message", "If an account uses that email, a reset link is on its way.");
    }

    @PostMapping("/reset-password")
    public Map<String, Object> resetPassword(@RequestBody ResetRequest body) {
        if (body.confirmPassword() != null && !body.confirmPassword().equals(body.password())) {
            throw ApiException.badRequest("confirmPassword", "Passwords don't match.");
        }
        resets.resetPassword(body.token(), body.password());
        return Map.of("message", "Password updated. You can log in with it now.");
    }

    private String baseUrl(HttpServletRequest request) {
        String configured = properties.publicUrl();
        if (configured != null && !configured.isBlank()) {
            return configured.replaceAll("/+$", "");
        }
        boolean defaultPort = (request.getScheme().equals("http") && request.getServerPort() == 80)
                || (request.getScheme().equals("https") && request.getServerPort() == 443);
        return request.getScheme() + "://" + request.getServerName() + (defaultPort ? "" : ":" + request.getServerPort());
    }
}

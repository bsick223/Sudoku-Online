package edu.usc.sudoku.web;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.security.core.Authentication;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import edu.usc.sudoku.account.GuestService;
import edu.usc.sudoku.account.ProfileService;
import edu.usc.sudoku.security.CurrentPlayer;
import edu.usc.sudoku.security.GuestPrincipal;
import edu.usc.sudoku.security.UserPrincipal;

/** Who is signed in, and the CSRF token the browser must echo on state-changing requests. */
@RestController
public class SessionController {

    private final ProfileService profiles;
    private final GuestService guests;

    public SessionController(ProfileService profiles, GuestService guests) {
        this.profiles = profiles;
        this.guests = guests;
    }

    @GetMapping("/api/session")
    public Map<String, Object> session(Authentication authentication) {
        return view(authentication);
    }

    /**
     * Reading the token makes Spring Security set the {@code XSRF-TOKEN} cookie; the front end copies
     * it into an {@code X-XSRF-TOKEN} header on every POST, PUT and DELETE.
     */
    @GetMapping("/api/csrf")
    public Map<String, String> csrf(CsrfToken token) {
        return Map.of("headerName", token.getHeaderName(), "token", token.getToken());
    }

    Map<String, Object> view(Authentication authentication) {
        Map<String, Object> view = new LinkedHashMap<>();
        UserPrincipal user = CurrentPlayer.user(authentication);
        GuestPrincipal guest = CurrentPlayer.guest(authentication);
        view.put("authenticated", user != null || guest != null);
        view.put("guest", guest != null);
        if (user != null) {
            view.put("user", profiles.sessionUser(profiles.account(user.getUserId())));
        } else if (guest != null) {
            view.put("guestInfo", guests.progress(guest));
        }
        return view;
    }
}

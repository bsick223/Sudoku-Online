package edu.usc.sudoku.security;

import java.security.Principal;

import org.springframework.security.core.Authentication;

import edu.usc.sudoku.web.ApiException;

/** Helpers for reading who is making a request (or holding a WebSocket). */
public final class CurrentPlayer {

    private CurrentPlayer() {
    }

    public static UserPrincipal user(Authentication authentication) {
        if (authentication != null && authentication.getPrincipal() instanceof UserPrincipal user) {
            return user;
        }
        return null;
    }

    public static GuestPrincipal guest(Authentication authentication) {
        if (authentication != null && authentication.getPrincipal() instanceof GuestPrincipal guest) {
            return guest;
        }
        return null;
    }

    /** The signed-in user, or a 401 if the request has no account. */
    public static UserPrincipal requireUser(Authentication authentication) {
        UserPrincipal user = user(authentication);
        if (user == null) {
            throw ApiException.unauthorized("Please sign in.");
        }
        return user;
    }

    /** Player key ("u:..." or "g:...") for a WebSocket or request principal, or {@code null}. */
    public static String playerKey(Principal principal) {
        if (principal instanceof Authentication authentication) {
            UserPrincipal user = user(authentication);
            if (user != null) {
                return user.playerKey();
            }
            GuestPrincipal guest = guest(authentication);
            if (guest != null) {
                return guest.playerKey();
            }
        }
        return null;
    }
}

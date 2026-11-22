package edu.usc.sudoku.security;

import java.io.Serializable;
import java.security.Principal;
import java.util.List;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

/**
 * A guest session. Guests can practise, play casual matches and browse the leaderboard, but have
 * no profile and cannot play ranked.
 *
 * @param guestKey  SHA-256 of the guest token stored in the browser
 * @param guestName generated display name, e.g. "Guest 4821"
 */
public record GuestPrincipal(String guestKey, String guestName) implements Principal, Serializable {

    public static final String ROLE = "ROLE_GUEST";

    public static List<GrantedAuthority> authorities() {
        return List.of(new SimpleGrantedAuthority(ROLE));
    }

    public String playerKey() {
        return "g:" + guestKey;
    }

    @Override
    public String getName() {
        return playerKey();
    }
}

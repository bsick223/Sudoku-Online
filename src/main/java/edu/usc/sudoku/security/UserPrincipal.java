package edu.usc.sudoku.security;

import java.util.Collection;
import java.util.List;

import org.springframework.security.core.CredentialsContainer;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

/**
 * The signed-in account. {@link #getUsername()} returns the numeric user ID rather than the display
 * username, so sessions and "keep me signed in" cookies survive a username change.
 */
public final class UserPrincipal implements UserDetails, CredentialsContainer {

    public static final String ROLE = "ROLE_USER";

    private final long userId;
    private String passwordHash;

    public UserPrincipal(long userId, String passwordHash) {
        this.userId = userId;
        this.passwordHash = passwordHash;
    }

    public long getUserId() {
        return userId;
    }

    public String playerKey() {
        return "u:" + userId;
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority(ROLE));
    }

    @Override
    public String getPassword() {
        return passwordHash;
    }

    @Override
    public String getUsername() {
        return Long.toString(userId);
    }

    @Override
    public void eraseCredentials() {
        passwordHash = null;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof UserPrincipal principal && principal.userId == userId;
    }

    @Override
    public int hashCode() {
        return Long.hashCode(userId);
    }

    @Override
    public String toString() {
        return "UserPrincipal[" + userId + "]";
    }
}

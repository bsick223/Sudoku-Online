package edu.usc.sudoku.security;

import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

import edu.usc.sudoku.account.UserAccount;
import edu.usc.sudoku.account.UserRepository;

/** Looks up an account by username (case-insensitive) or, if the input contains "@", by email. */
public class LoginUserDetailsService implements UserDetailsService {

    private final UserRepository users;

    public LoginUserDetailsService(UserRepository users) {
        this.users = users;
    }

    @Override
    public UserDetails loadUserByUsername(String login) {
        if (login == null || login.isBlank()) {
            throw new UsernameNotFoundException("No login given");
        }
        String value = login.trim();
        UserAccount account = (value.contains("@") ? users.findByEmail(value) : users.findByUsername(value))
                .orElseThrow(() -> new UsernameNotFoundException("Unknown account"));
        return new UserPrincipal(account.id(), account.passwordHash());
    }

    /** Variant used by "keep me signed in" cookies, which identify the account by its numeric ID. */
    public static class ById implements UserDetailsService {

        private final UserRepository users;

        public ById(UserRepository users) {
            this.users = users;
        }

        @Override
        public UserDetails loadUserByUsername(String userId) {
            try {
                UserAccount account = users.findById(Long.parseLong(userId))
                        .orElseThrow(() -> new UsernameNotFoundException("Unknown account"));
                return new UserPrincipal(account.id(), account.passwordHash());
            } catch (NumberFormatException e) {
                throw new UsernameNotFoundException("Invalid account id");
            }
        }
    }
}

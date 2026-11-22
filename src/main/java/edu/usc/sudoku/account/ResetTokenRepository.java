package edu.usc.sudoku.account;

import java.time.LocalDateTime;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Spring JDBC access to {@code password_reset_tokens}. Only SHA-256 hashes of tokens are stored. */
@Repository
public class ResetTokenRepository {

    private final JdbcClient jdbc;

    public ResetTokenRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(String tokenHash, long userId, LocalDateTime expiresAt, LocalDateTime now) {
        jdbc.sql("INSERT INTO password_reset_tokens (token_hash, user_id, expires_at, created_at) "
                        + "VALUES (:hash, :uid, :expires, :now)")
                .param("hash", tokenHash).param("uid", userId).param("expires", expiresAt).param("now", now)
                .update();
    }

    /** The user ID for an unused, unexpired token. */
    public Optional<Long> findUsable(String tokenHash, LocalDateTime now) {
        return jdbc.sql("SELECT user_id FROM password_reset_tokens "
                        + "WHERE token_hash = :hash AND used_at IS NULL AND expires_at > :now")
                .param("hash", tokenHash).param("now", now).query(Long.class).optional();
    }

    /** Marks every outstanding token for the user as used, so each link works only once. */
    public int useAll(long userId, LocalDateTime now) {
        return jdbc.sql("UPDATE password_reset_tokens SET used_at = :now WHERE user_id = :uid AND used_at IS NULL")
                .param("now", now).param("uid", userId).update();
    }
}

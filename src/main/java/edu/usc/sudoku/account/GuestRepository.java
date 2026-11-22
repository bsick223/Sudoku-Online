package edu.usc.sudoku.account;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Spring JDBC access to the {@code guests} table. */
@Repository
public class GuestRepository {

    public record GuestRecord(String guestKey, String guestName, int xp, Instant createdAt) {
    }

    private final JdbcClient jdbc;

    public GuestRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(String guestKey, String guestName, LocalDateTime now) {
        jdbc.sql("INSERT INTO guests (guest_key, guest_name, xp, created_at, last_seen_at) "
                        + "VALUES (:key, :name, 0, :now, :now)")
                .param("key", guestKey).param("name", guestName).param("now", now).update();
    }

    public Optional<GuestRecord> find(String guestKey) {
        return jdbc.sql("SELECT guest_key, guest_name, xp, created_at FROM guests WHERE guest_key = :key")
                .param("key", guestKey)
                .query((rs, i) -> new GuestRecord(rs.getString("guest_key"), rs.getString("guest_name"),
                        rs.getInt("xp"), rs.getObject("created_at", LocalDateTime.class).toInstant(ZoneOffset.UTC)))
                .optional();
    }

    public void touch(String guestKey, LocalDateTime now) {
        jdbc.sql("UPDATE guests SET last_seen_at = :now WHERE guest_key = :key")
                .param("now", now).param("key", guestKey).update();
    }

    public int addXp(String guestKey, int xp) {
        return jdbc.sql("UPDATE guests SET xp = xp + :xp WHERE guest_key = :key")
                .param("xp", xp).param("key", guestKey).update();
    }

    public int getXp(String guestKey) {
        return jdbc.sql("SELECT xp FROM guests WHERE guest_key = :key").param("key", guestKey)
                .query(Integer.class).optional().orElse(0);
    }

    public int delete(String guestKey) {
        return jdbc.sql("DELETE FROM guests WHERE guest_key = :key").param("key", guestKey).update();
    }
}

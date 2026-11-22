package edu.usc.sudoku.config;

import java.util.Optional;
import java.util.function.Supplier;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Server settings that are generated once and must survive restarts ({@code app_settings}). */
@Repository
public class AppSettingsRepository {

    private final JdbcClient jdbc;

    public AppSettingsRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<String> get(String name) {
        return jdbc.sql("SELECT setting_value FROM app_settings WHERE setting_name = :name")
                .param("name", name).query(String.class).optional();
    }

    /** Returns the stored value, creating it with {@code generator} the first time (race-safe). */
    public String getOrCreate(String name, Supplier<String> generator) {
        return get(name).orElseGet(() -> {
            jdbc.sql("INSERT IGNORE INTO app_settings (setting_name, setting_value) VALUES (:name, :value)")
                    .param("name", name).param("value", generator.get()).update();
            return get(name).orElseThrow();
        });
    }
}

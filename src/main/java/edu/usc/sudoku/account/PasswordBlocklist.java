package edu.usc.sudoku.account;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import edu.usc.sudoku.config.SudokuProperties;

/**
 * Passwords known from public data breaches, which must not be used even if they are long enough.
 * The bundled list ({@code security/compromised-passwords.txt}) can be extended with a file named by
 * {@code sudoku.security.password-blocklist-file}. Matching ignores case.
 */
@Component
public class PasswordBlocklist {

    private static final Logger log = LoggerFactory.getLogger(PasswordBlocklist.class);

    private final Set<String> entries = ConcurrentHashMap.newKeySet();

    public PasswordBlocklist(SudokuProperties properties) {
        try (InputStream in = new ClassPathResource("security/compromised-passwords.txt").getInputStream()) {
            load(in);
        } catch (IOException e) {
            log.warn("Bundled password blocklist not found", e);
        }
        String extra = properties.security().passwordBlocklistFile();
        if (extra != null && !extra.isBlank()) {
            try (InputStream in = Files.newInputStream(Path.of(extra))) {
                load(in);
            } catch (IOException e) {
                log.warn("Could not read password blocklist file {}", extra, e);
            }
        }
        log.debug("Password blocklist has {} entries", entries.size());
    }

    public boolean isCompromised(String password) {
        return password != null && entries.contains(password.toLowerCase(Locale.ROOT));
    }

    /** Adds an entry at runtime (used by tests to configure the compromised-password fixture). */
    public void add(String password) {
        entries.add(password.toLowerCase(Locale.ROOT));
    }

    public int size() {
        return entries.size();
    }

    private void load(InputStream in) throws IOException {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String entry = line.strip();
                if (!entry.isEmpty() && !entry.startsWith("#")) {
                    entries.add(entry.toLowerCase(Locale.ROOT));
                }
            }
        }
    }
}

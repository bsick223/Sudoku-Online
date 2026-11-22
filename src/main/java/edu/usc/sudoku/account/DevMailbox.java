package edu.usc.sudoku.account;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Outgoing email for a local deployment with no mail server: messages are written to the server log
 * (so the host can pass on a reset link) and the most recent ones are kept in memory for tests.
 */
@Component
public class DevMailbox {

    public record Mail(String to, String subject, String body, Instant sentAt) {
    }

    private static final Logger log = LoggerFactory.getLogger(DevMailbox.class);
    private static final int KEEP = 50;

    private final Deque<Mail> recent = new ArrayDeque<>();

    public void send(String to, String subject, String body) {
        Mail mail = new Mail(to, subject, body, Instant.now());
        synchronized (recent) {
            recent.addFirst(mail);
            while (recent.size() > KEEP) {
                recent.removeLast();
            }
        }
        log.info("""

                ======== EMAIL (no mail server configured; delivered to this log) ========
                To:      {}
                Subject: {}

                {}
                ==========================================================================""", to, subject, body);
    }

    public List<Mail> recent() {
        synchronized (recent) {
            return List.copyOf(recent);
        }
    }
}

package edu.usc.sudoku.config;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import edu.usc.sudoku.match.MatchRepository;
import edu.usc.sudoku.matchmaking.QueueRepository;

/**
 * Housekeeping at startup: matches interrupted by the last shutdown are marked cancelled, the queue
 * mirror is cleared, and the addresses players on the local network should open are printed.
 */
@Component
public class StartupTasks {

    private static final Logger log = LoggerFactory.getLogger(StartupTasks.class);

    private final MatchRepository matches;
    private final QueueRepository queue;
    private final Environment environment;
    private final Clock clock;

    public StartupTasks(MatchRepository matches, QueueRepository queue, Environment environment, Clock clock) {
        this.matches = matches;
        this.queue = queue;
        this.environment = environment;
        this.clock = clock;
    }

    @EventListener(ApplicationReadyEvent.class)
    @Order(0)
    public void onReady() {
        int cancelled = matches.cancelUnfinished(LocalDateTime.now(clock));
        if (cancelled > 0) {
            log.info("Marked {} match(es) interrupted by the last shutdown as cancelled.", cancelled);
        }
        queue.clear();
        String port = environment.getProperty("local.server.port", environment.getProperty("server.port", "8080"));
        StringBuilder banner = new StringBuilder("\n\n  Sudoku Online is running.\n");
        banner.append("    On this computer:      http://localhost:").append(port).append('\n');
        for (String address : lanAddresses()) {
            banner.append("    On your local network: http://").append(address).append(':').append(port).append('\n');
        }
        log.info(banner.toString());
    }

    /** IPv4 addresses of active, non-loopback network interfaces. */
    static List<String> lanAddresses() {
        List<String> addresses = new ArrayList<>();
        try {
            for (NetworkInterface nic : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!nic.isUp() || nic.isLoopback() || nic.isVirtual()) {
                    continue;
                }
                for (InetAddress address : Collections.list(nic.getInetAddresses())) {
                    if (address instanceof Inet4Address && !address.isLinkLocalAddress()) {
                        addresses.add(address.getHostAddress());
                    }
                }
            }
        } catch (SocketException e) {
            log.debug("Could not list network interfaces", e);
        }
        return addresses;
    }
}

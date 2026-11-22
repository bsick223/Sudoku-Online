package edu.usc.sudoku.config;

import java.time.Clock;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import edu.usc.sudoku.match.MatchTimings;

/** Shared infrastructure beans. */
@Configuration
public class AppConfig {

    /** All stored times are UTC. Tests can replace this with a fixed clock. */
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    /**
     * Runs every match, practice session and per-player game on its own virtual thread (Java 21).
     * A blocked virtual thread (waiting for the next move) costs almost nothing, so hundreds of
     * simultaneous games need no thread-pool tuning. On shutdown, running games are interrupted.
     */
    @Bean(destroyMethod = "shutdownNow")
    public ExecutorService gameThreads() {
        return Executors.newThreadPerTaskExecutor(Thread.ofVirtual().name("game-thread-", 1).factory());
    }

    @Bean
    public MatchTimings matchTimings(SudokuProperties properties) {
        return MatchTimings.from(properties);
    }
}

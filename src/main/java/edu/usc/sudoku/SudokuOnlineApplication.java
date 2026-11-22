package edu.usc.sudoku;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Sudoku Online: a competitive, browser-based Sudoku game.
 *
 * <p>The Java back end (this application) owns accounts, puzzle generation, matchmaking, live
 * matches, ratings, achievements and the leaderboard. The front end in {@code src/main/resources/static}
 * is plain HTML, CSS and JavaScript served by the same embedded Tomcat server.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class SudokuOnlineApplication {

    public static void main(String[] args) {
        SpringApplication.run(SudokuOnlineApplication.class, args);
    }
}

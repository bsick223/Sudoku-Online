package edu.usc.sudoku;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

import edu.usc.sudoku.account.AccountService;
import edu.usc.sudoku.account.UserAccount;
import edu.usc.sudoku.account.UserRepository;
import edu.usc.sudoku.achievement.AchievementService;
import edu.usc.sudoku.achievement.AchievementView;
import edu.usc.sudoku.match.CompetitiveMatch;
import edu.usc.sudoku.match.GameMode;
import edu.usc.sudoku.match.MatchRegistry;
import edu.usc.sudoku.match.MatchRepository;
import edu.usc.sudoku.match.MatchResult;
import edu.usc.sudoku.match.MatchService;
import edu.usc.sudoku.player.RegisteredPlayer;
import edu.usc.sudoku.puzzle.Difficulty;

/**
 * Testing Plan D03: stop the server and start it again on the same database; accounts, profile
 * settings, ratings, history and achievements are all still there.
 */
class RestartPersistenceTest {

    @TempDir
    Path folder;

    private ConfigurableApplicationContext startServer(String url) {
        // Command-line arguments outrank the test profile's in-memory database setting.
        return new SpringApplicationBuilder(SudokuOnlineApplication.class)
                .profiles("test")
                .run("--spring.datasource.url=" + url, "--server.port=0");
    }

    @Test
    @DisplayName("D03 Profile data, ratings, history and achievements survive a server restart")
    void dataSurvivesRestart() {
        String url = "jdbc:h2:file:" + folder.resolve("sudoku").toAbsolutePath() + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE";
        long aliceId;
        try (ConfigurableApplicationContext first = startServer(url)) {
            AccountService accounts = first.getBean(AccountService.class);
            UserAccount alice = accounts.register(new AccountService.Registration(null, "sudoku_a", "Cedar!River42Moon", null), null);
            UserAccount bob = accounts.register(new AccountService.Registration(null, "sudoku_b", "Cedar!River42Moon", null), null);
            accounts.updateProfile(alice.id(), alice.id(), new AccountService.ProfileUpdate(null, null, "owl", "dark", null,
                    null, Map.of("erase", "Delete"), null));
            MatchService matches = first.getBean(MatchService.class);
            RegisteredPlayer a = new RegisteredPlayer(alice.id(), alice.username(), "owl", 1000);
            RegisteredPlayer b = new RegisteredPlayer(bob.id(), bob.username(), "fox", 1000);
            CompetitiveMatch match = matches.createMatch(a, b, GameMode.RANKED, Difficulty.EASY);
            matches.recordResult(match, new MatchResult(a, b, 125_000));
            first.getBean(MatchRegistry.class).unregister(match);
            aliceId = alice.id();
        }

        try (ConfigurableApplicationContext second = startServer(url)) {
            UserAccount alice = second.getBean(UserRepository.class).findById(aliceId).orElseThrow();
            assertThat(alice.username()).isEqualTo("sudoku_a");
            assertThat(alice.avatar()).isEqualTo("owl");
            assertThat(alice.theme()).isEqualTo("dark");
            assertThat(second.getBean(AccountService.class).keybinds(alice)).containsEntry("erase", "Delete");
            assertThat(alice.ratingEasy()).isEqualTo(1016);
            assertThat(alice.xp()).isEqualTo(80);
            assertThat(second.getBean(MatchRepository.class).gamesForUser(aliceId)).hasSize(1);
            assertThat(second.getBean(AchievementService.class).list(aliceId))
                    .filteredOn(AchievementView::earned).extracting(AchievementView::code).contains("first_win");
            var authenticated = second.getBean(AuthenticationManager.class).authenticate(
                    UsernamePasswordAuthenticationToken.unauthenticated("SUDOKU_A", "Cedar!River42Moon"));
            assertThat(authenticated.isAuthenticated()).isTrue();
        }
    }
}

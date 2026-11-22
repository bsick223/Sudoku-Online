package edu.usc.sudoku.web;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import edu.usc.sudoku.leaderboard.LeaderBoard;
import edu.usc.sudoku.puzzle.Difficulty;
import edu.usc.sudoku.security.CurrentPlayer;
import edu.usc.sudoku.security.UserPrincipal;

/** Public leaderboards; signed-in players also get their own standing for the pinned row. */
@RestController
public class LeaderboardController {

    private final LeaderBoard leaderboard;

    public LeaderboardController(LeaderBoard leaderboard) {
        this.leaderboard = leaderboard;
    }

    @GetMapping("/api/leaderboard")
    public LeaderBoard.Page leaderboard(@RequestParam(defaultValue = "easy") String difficulty,
                                        @RequestParam(defaultValue = "0") int page,
                                        @RequestParam(defaultValue = "25") int size,
                                        Authentication authentication) {
        UserPrincipal user = CurrentPlayer.user(authentication);
        return leaderboard.page(Difficulty.fromId(difficulty), page, size, user == null ? null : user.getUserId());
    }
}

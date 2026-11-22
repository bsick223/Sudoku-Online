package edu.usc.sudoku.web;

import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import edu.usc.sudoku.account.UserAccount;
import edu.usc.sudoku.account.UserRepository;
import edu.usc.sudoku.player.GuestPlayer;
import edu.usc.sudoku.player.Player;
import edu.usc.sudoku.player.RegisteredPlayer;
import edu.usc.sudoku.puzzle.Difficulty;
import edu.usc.sudoku.security.CurrentPlayer;
import edu.usc.sudoku.security.GuestPrincipal;
import edu.usc.sudoku.security.UserPrincipal;

/** Builds the {@link Player} for whoever owns a session, with their current rating for a difficulty. */
@Component
public class PlayerDirectory {

    private final UserRepository users;

    public PlayerDirectory(UserRepository users) {
        this.users = users;
    }

    public Player playerFor(Authentication authentication, Difficulty difficulty) {
        UserPrincipal user = CurrentPlayer.user(authentication);
        if (user != null) {
            UserAccount account = users.findById(user.getUserId())
                    .orElseThrow(() -> new IllegalStateException("Your account no longer exists."));
            return new RegisteredPlayer(account.id(), account.username(), account.avatar(), account.rating(difficulty));
        }
        GuestPrincipal guest = CurrentPlayer.guest(authentication);
        if (guest != null) {
            return new GuestPlayer(guest.guestKey(), guest.guestName());
        }
        throw new IllegalStateException("Please sign in or continue as a guest.");
    }
}

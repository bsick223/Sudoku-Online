package edu.usc.sudoku.player;

import edu.usc.sudoku.rating.EloRatingService;

/**
 * A visitor playing without an account. Guests can practise and play casual (unranked) matches;
 * their XP and match history are kept under a guest key and move to their account if they register.
 */
public final class GuestPlayer extends Player {

    private final String guestKey;

    public GuestPlayer(String guestKey, String guestName) {
        super(keyFor(guestKey), guestName, "guest", EloRatingService.DEFAULT_RATING);
        this.guestKey = guestKey;
    }

    public static String keyFor(String guestKey) {
        return "g:" + guestKey;
    }

    public String getGuestKey() {
        return guestKey;
    }

    @Override
    public boolean isGuest() {
        return true;
    }
}

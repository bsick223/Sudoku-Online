package edu.usc.sudoku.player;

/**
 * A player with an account. Registered players can play ranked matches, and their ratings, XP,
 * history and achievements are saved.
 */
public final class RegisteredPlayer extends Player {

    private final long userId;

    public RegisteredPlayer(long userId, String username, String avatar, int eloRating) {
        super(keyFor(userId), username, avatar, eloRating);
        this.userId = userId;
    }

    public static String keyFor(long userId) {
        return "u:" + userId;
    }

    public long getUserId() {
        return userId;
    }

    @Override
    public boolean isGuest() {
        return false;
    }
}

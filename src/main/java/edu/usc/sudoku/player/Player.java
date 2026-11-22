package edu.usc.sudoku.player;

import java.util.Objects;

import edu.usc.sudoku.rating.EloRatingService;

/**
 * Someone taking part in matchmaking or a match. {@link #getEloRating()} is the player's rating for
 * the difficulty they are currently playing.
 */
public abstract class Player {

    private final String playerID;
    private final String username;
    private final String avatar;
    private volatile int eloRating;

    protected Player(String playerID, String username, String avatar, int eloRating) {
        this.playerID = Objects.requireNonNull(playerID, "playerID");
        this.username = Objects.requireNonNull(username, "username");
        this.avatar = avatar == null ? "fox" : avatar;
        this.eloRating = eloRating;
    }

    /** Stable key: "u:{userId}" for registered players, "g:{guestKey}" for guests. */
    public String getPlayerID() {
        return playerID;
    }

    public String getUsername() {
        return username;
    }

    public String getAvatar() {
        return avatar;
    }

    public int getEloRating() {
        return eloRating;
    }

    /** Applies a rating change, keeping the rating inside the valid range. */
    public void updateEloRating(int difference) {
        eloRating = EloRatingService.clamp(eloRating + difference);
    }

    public abstract boolean isGuest();

    @Override
    public boolean equals(Object other) {
        return other instanceof Player player && playerID.equals(player.playerID);
    }

    @Override
    public int hashCode() {
        return playerID.hashCode();
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + "[" + username + ", " + eloRating + "]";
    }
}

package edu.usc.sudoku.match;

import java.util.LinkedHashMap;

import edu.usc.sudoku.game.BoardProgress;
import edu.usc.sudoku.game.SharedBoardGame;
import edu.usc.sudoku.player.Player;

/** A JSON message for the WebSocket protocol: {@code {"type": ..., ...fields}}. */
public final class Msg extends LinkedHashMap<String, Object> {

    private Msg() {
    }

    public static Msg of(String type) {
        Msg message = new Msg();
        message.put("type", type);
        return message;
    }

    /** A nested JSON object (no {@code type}). */
    public static Msg object() {
        return new Msg();
    }

    public Msg with(String key, Object value) {
        put(key, value);
        return this;
    }

    /** Public card for a player: name, avatar and (for registered players) rating. */
    public static Msg player(Player player, boolean showRating) {
        Msg card = new Msg();
        card.put("name", player.getUsername());
        card.put("avatar", player.getAvatar());
        card.put("guest", player.isGuest());
        card.put("rating", showRating && !player.isGuest() ? player.getEloRating() : null);
        return card;
    }

    /** Opponent preview: counts and completed units only, never the opponent's answers. */
    public static Msg progress(BoardProgress progress) {
        Msg view = new Msg();
        view.put("correct", progress.correctCells());
        view.put("total", progress.cellsToFill());
        view.put("rows", progress.rowsDone());
        view.put("cols", progress.colsDone());
        view.put("boxes", progress.boxesDone());
        return view;
    }

    /** Shared-board standing: cells claimed, wrong entries, and the score (entries - mistakes). */
    public static Msg score(SharedBoardGame.Score score) {
        Msg view = new Msg();
        view.put("entries", score.entries());
        view.put("mistakes", score.mistakes());
        view.put("points", score.points());
        return view;
    }
}

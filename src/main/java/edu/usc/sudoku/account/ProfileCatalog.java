package edu.usc.sudoku.account;

import java.util.List;

/**
 * The avatars, board themes and accent colors a player may choose. The server rejects anything not
 * listed here, even if a request bypasses the UI (Testing Plan P07).
 */
public final class ProfileCatalog {

    /** A selectable option: stable ID (stored), label and short description (shown). */
    public record Option(String id, String label, String description) {
    }

    public static final String DEFAULT_AVATAR = "fox";
    public static final String DEFAULT_THEME = "light";
    public static final String DEFAULT_ACCENT = "indigo";

    public static final List<Option> AVATARS = List.of(
            new Option("fox", "Fox", "Quick and clever."),
            new Option("owl", "Owl", "Wise beyond its years."),
            new Option("cat", "Cat", "Calm under pressure."),
            new Option("bear", "Bear", "Slow, steady, unstoppable."),
            new Option("early_bird", "Early bird", "First to the last cell."),
            new Option("grid_master", "Grid master", "Sees every pattern."),
            new Option("quick_thinker", "Quick thinker", "Lightning-fast fills."),
            new Option("trailblazer", "Trailblazer", "Always climbing."));

    /** Board skins change only colors: never the puzzle, the rules, or what either player can see. */
    public static final List<Option> THEMES = List.of(
            new Option("light", "Classic", "Clean, clear, and timeless."),
            new Option("paper", "Paper", "A softer, warmer canvas."),
            new Option("dark", "Midnight", "A calm board after dark."));

    public static final List<Option> ACCENTS = List.of(
            new Option("indigo", "Indigo", "#5b5fc7"),
            new Option("teal", "Teal", "#2f8a87"),
            new Option("rose", "Rose", "#c0577a"),
            new Option("amber", "Amber", "#b07a2a"));

    private ProfileCatalog() {
    }

    public static boolean isAvatar(String id) {
        return contains(AVATARS, id);
    }

    public static boolean isTheme(String id) {
        return contains(THEMES, id);
    }

    public static boolean isAccent(String id) {
        return contains(ACCENTS, id);
    }

    public static String label(List<Option> options, String id) {
        return options.stream().filter(o -> o.id().equals(id)).map(Option::label).findFirst().orElse(id);
    }

    private static boolean contains(List<Option> options, String id) {
        return id != null && options.stream().anyMatch(option -> option.id().equals(id));
    }
}

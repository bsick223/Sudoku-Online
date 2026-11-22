package edu.usc.sudoku.account;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import edu.usc.sudoku.web.ApiException;

/**
 * Keyboard shortcuts. A preset decides which keys move the selection (the arrow keys always work);
 * the four actions below can each be rebound to any supported key or modifier combination.
 * Digits 1-9 always enter numbers and Escape always cancels, so neither can be rebound.
 */
public final class Keybinds {

    public record Action(String id, String label, String description) {
    }

    public record Preset(String id, String label, List<String> moveKeys) {
    }

    public static final List<Action> ACTIONS = List.of(
            new Action("notes", "Toggle notes", "Switch pencil marks on or off"),
            new Action("erase", "Erase cell", "Clear a digit or notes"),
            new Action("undo", "Undo", "Reverse your last move"),
            new Action("redo", "Redo", "Restore an undone move"));

    public static final List<Preset> PRESETS = List.of(
            new Preset("standard", "Standard", List.of()),
            new Preset("wasd", "WASD", List.of("W", "A", "S", "D")),
            new Preset("vim", "Vim (H J K L)", List.of("H", "J", "K", "L")));

    public static final String DEFAULT_PRESET = "standard";

    public static final Map<String, String> DEFAULTS = Map.of(
            "notes", "N",
            "erase", "Backspace",
            "undo", "Ctrl+Z",
            "redo", "Ctrl+Y");

    /** Optional modifiers in a fixed order, then one supported key. */
    private static final Pattern KEY = Pattern.compile(
            "(Ctrl\\+)?(Alt\\+)?(Shift\\+)?([A-Z0]|F(?:[1-9]|1[0-2])|Backspace|Delete|Enter|Space|Insert|Home|End|PageUp|PageDown)");

    private Keybinds() {
    }

    public static boolean isPreset(String id) {
        return PRESETS.stream().anyMatch(preset -> preset.id().equals(id));
    }

    public static boolean isSupportedKey(String key) {
        return key != null && KEY.matcher(key).matches();
    }

    /**
     * Validates a full set of bindings for a preset and returns it with defaults filled in.
     *
     * @throws ApiException (400) for an unknown preset or action, an unsupported key, a key reserved
     *                      for movement by the preset, or two actions sharing a key
     */
    public static Map<String, String> validate(String preset, Map<String, String> bindings) {
        Preset chosen = PRESETS.stream().filter(p -> p.id().equals(preset)).findFirst()
                .orElseThrow(() -> ApiException.badRequest("keybindPreset", "Unknown keybind preset."));
        Map<String, String> result = new LinkedHashMap<>();
        for (Action action : ACTIONS) {
            result.put(action.id(), DEFAULTS.get(action.id()));
        }
        if (bindings != null) {
            for (Map.Entry<String, String> entry : bindings.entrySet()) {
                if (!result.containsKey(entry.getKey())) {
                    throw ApiException.badRequest("keybinds", "Unknown shortcut action \"" + entry.getKey() + "\".");
                }
                if (!isSupportedKey(entry.getValue())) {
                    throw ApiException.badRequest("keybinds", "\"" + entry.getValue() + "\" isn't a supported key.");
                }
                result.put(entry.getKey(), entry.getValue());
            }
        }
        Map<String, String> owner = new HashMap<>();
        for (Map.Entry<String, String> entry : result.entrySet()) {
            String key = entry.getValue();
            if (chosen.moveKeys().contains(key)) {
                throw ApiException.badRequest("keybinds",
                        key + " moves the selection in the " + chosen.label() + " preset. Pick another key.");
            }
            String previous = owner.putIfAbsent(key, entry.getKey());
            if (previous != null) {
                throw ApiException.badRequest("keybinds",
                        "Each shortcut must be unique: " + key + " is assigned twice.");
            }
        }
        return result;
    }
}

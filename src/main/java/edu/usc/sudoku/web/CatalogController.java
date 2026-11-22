package edu.usc.sudoku.web;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import edu.usc.sudoku.account.CredentialPolicy;
import edu.usc.sudoku.account.Keybinds;
import edu.usc.sudoku.account.ProfileCatalog;
import edu.usc.sudoku.achievement.Achievement;
import edu.usc.sudoku.puzzle.Difficulty;

/**
 * Options and rules the front end displays (avatars, themes, shortcuts, achievements, password
 * rules), served from the same Java definitions the server validates against.
 */
@RestController
public class CatalogController {

    @GetMapping("/api/catalog")
    public Map<String, Object> catalog() {
        Map<String, Object> catalog = new LinkedHashMap<>();
        catalog.put("avatars", ProfileCatalog.AVATARS);
        catalog.put("themes", ProfileCatalog.THEMES);
        catalog.put("accents", ProfileCatalog.ACCENTS);
        catalog.put("keybindActions", Keybinds.ACTIONS);
        catalog.put("keybindPresets", Keybinds.PRESETS);
        catalog.put("keybindDefaults", Keybinds.DEFAULTS);
        catalog.put("achievements", Arrays.stream(Achievement.values()).map(a -> Map.of(
                "code", a.code(), "title", a.title(), "description", a.description(), "icon", a.icon(),
                "target", a.target(), "unit", a.unit())).toList());
        catalog.put("difficulties", Arrays.stream(Difficulty.values()).map(d -> Map.of(
                "id", d.id(), "minClues", d.getMinClues(), "maxClues", d.getMaxClues())).toList());
        catalog.put("rules", Map.of(
                "usernameMin", CredentialPolicy.USERNAME_MIN,
                "usernameMax", CredentialPolicy.USERNAME_MAX,
                "passwordMin", CredentialPolicy.PASSWORD_MIN,
                "passwordMax", CredentialPolicy.PASSWORD_MAX,
                "displayNameMax", CredentialPolicy.DISPLAY_NAME_MAX));
        return catalog;
    }
}

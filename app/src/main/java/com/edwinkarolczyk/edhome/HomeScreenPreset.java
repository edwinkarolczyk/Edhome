package com.edwinkarolczyk.edhome;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/** The Android Beta welcome layout; preferences and module data are independent. */
final class HomeScreenPreset {
    static final String APPLIED_KEY = "home_pastel_preset_offered_v1";
    static final String HIDDEN_KEY = "home_tiles_v2_hidden";
    static final List<String> TILE_ORDER = Collections.unmodifiableList(Arrays.asList(
        "tasks", "projects", "calendar",
        "places", "pantry", "audit",
        "backup", "settings", "today",
        "timers", "shopping", "paycheck",
        "waste", "scanner", "storage",
        "storage_things", "storage_boxes", "vehicles",
        "garden", "diagnostics", "updates",
        "floorplan"
    ));

    private HomeScreenPreset() { }

    /** Do not reset a chosen theme, paging, artwork, hidden tiles or custom ordering. */
    static boolean canUpgradeUntouched(Map<String,?> saved, String pastelTheme) {
        if (saved.isEmpty() || saved.containsKey(APPLIED_KEY)
                || !matches(saved, "theme", pastelTheme)
                || !matches(saved, "home_interface_mode", "current")
                || !matches(saved, HIDDEN_KEY, "")
                || !matches(saved, "home_tile_order", "")
                || !matches(saved, HomeTileLayout.PAGE_SLOTS_KEY, 24)
                || !matches(saved, "home_tile_full_art", true)
                || Boolean.TRUE.equals(saved.get("icon_style_explicit"))) return false;
        String oldOrder = HomeTileCatalog.encode(HomeTileCatalog.canonical(null, "", true));
        if (!matches(saved, HomeTileCatalog.ORDER_KEY, oldOrder)) return false;
        for (String key : saved.keySet()) {
            if (key.startsWith("tile_label_") || key.startsWith("tile_icon_")
                    || key.startsWith("tile_art_") || key.startsWith("tile_target_")
                    || key.startsWith("tile_width_") || key.startsWith("tile_tint_")) return false;
        }
        return true;
    }

    private static boolean matches(Map<String,?> saved, String key, Object defaultValue) {
        return !saved.containsKey(key) || defaultValue.equals(saved.get(key));
    }

    /** Put known targets in preset order; keep tile IDs, extras (in order) and hidden flags. */
    static List<String> orderedExisting(List<String> existing, Map<String,String> targetById) {
        LinkedHashSet<String> remaining = new LinkedHashSet<>(existing);
        ArrayList<String> result = new ArrayList<>();
        for (String target : TILE_ORDER) {
            for (String id : existing) {
                String actual = targetById.containsKey(id)
                    ? targetById.get(id) : HomeTileCatalog.defaultTarget(id);
                if (target.equals(actual) && remaining.remove(id)) result.add(id);
            }
        }
        result.addAll(remaining);
        return result;
    }

    static boolean needsDefaultArtwork(Map<String,?> saved, String tileId, String artKey) {
        return !saved.containsKey(artKey) && !saved.containsKey("tile_icon_" + tileId)
            && !saved.containsKey("tile_label_" + tileId);
    }
}

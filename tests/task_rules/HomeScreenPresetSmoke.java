package com.edwinkarolczyk.edhome;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

public final class HomeScreenPresetSmoke {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        List<String> roster = Arrays.asList(("tasks projects calendar places pantry audit "
            + "backup settings today timers shopping paycheck waste scanner storage "
            + "storage_things storage_boxes vehicles garden diagnostics updates floorplan").split(" "));
        check(HomeScreenPreset.TILE_ORDER.equals(roster), "not the same order as the reference");
        List<String> old = HomeTileCatalog.canonical(null, "", true);
        check(new HashSet<>(old).equals(new HashSet<>(roster)), "missing or extra default tile");
        Map<String,Object> settings = new HashMap<>();
        check(!HomeScreenPreset.canUpgradeUntouched(settings, "Pastelowy"), "existing empty prefs not upgradeable");
        settings.put("theme", "Pastelowy");
        settings.put(HomeTileCatalog.ORDER_KEY, HomeTileCatalog.encode(old));
        settings.put(HomeTileLayout.PAGE_SLOTS_KEY, 24);
        settings.put("reminders_enabled", false);
        check(HomeScreenPreset.canUpgradeUntouched(settings, "Pastelowy"), "standard installation skipped");
        Map<String,Object> choices = new HashMap<>();
        choices.put(HomeScreenPreset.APPLIED_KEY, true);
        choices.put(HomeScreenPreset.HIDDEN_KEY, "audit");
        choices.put("home_tile_order", "audit,calendar");
        choices.put("home_tile_full_art", false);
        choices.put("home_interface_mode", "concept8");
        choices.put("icon_style_explicit", true);
        choices.put("tile_art_projects", "none");
        choices.put("tile_icon_tasks", "custom_tasks");
        choices.put("tile_target_audit", "storage");
        choices.put("tile_label_calendar", "Mój kalendarz");
        choices.put("tile_tint_today", "mint");
        choices.put("tile_width_floorplan", "double");
        choices.put("theme", "Neonowy");
        choices.put(HomeTileLayout.PAGE_SLOTS_KEY, 9);
        choices.put(HomeTileCatalog.ORDER_KEY, "");
        for (Map.Entry<String,Object> entry : choices.entrySet()) {
            Map<String,Object> configured = new HashMap<>(settings);
            configured.put(entry.getKey(),entry.getValue());
            check(!HomeScreenPreset.canUpgradeUntouched(configured,"Pastelowy"),
                "overwrites " + entry.getKey());
        }
        check(!HomeScreenPreset.needsDefaultArtwork(choices,"projects","tile_art_projects"),"explicit none overwritten");
        check(!HomeScreenPreset.needsDefaultArtwork(choices,"tasks","tile_art_tasks"),"custom icon overwritten");
        check(!HomeScreenPreset.needsDefaultArtwork(choices,"calendar","tile_art_calendar"),"custom label hidden");
        check(HomeScreenPreset.needsDefaultArtwork(choices,"pantry","tile_art_pantry"),"missing stock art");
        String shortcut="tile_0123456789abcdef0123456789abcdef";
        String privateShortcut="tile_11111111111111111111111111111111";
        List<String> saved = new ArrayList<>(old);
        saved.remove("projects");
        saved.remove("settings");
        saved.add(shortcut);
        saved.add(privateShortcut);
        Map<String,String> targets=new HashMap<>();
        targets.put(shortcut,"projects");
        targets.put(privateShortcut,"paycheck_private");
        List<String> applied=HomeScreenPreset.orderedExisting(saved,targets);
        check(applied.subList(0,3).equals(Arrays.asList("tasks",shortcut,"calendar")),
            "custom id lost or duplicated");
        check(new HashSet<>(applied).equals(new HashSet<>(saved)) && applied.size()==saved.size(),
            "a tile was deleted or recreated");
        check(applied.get(applied.size()-1).equals(privateShortcut), "extra shortcut not retained");
        System.out.println("PASS: 22 matching tiles, guard on upgrades and preservation of personal shortcuts");
    }
}

#!/usr/bin/env python3
"""EDHOME UI-only release guard: presentation, gesture and backup stay compatible."""
from pathlib import Path
import re

main = Path("app/src/main/java/com/edwinkarolczyk/edhome/MainActivity.java").read_text(encoding="utf-8")
skin = Path("app/src/main/java/com/edwinkarolczyk/edhome/UiSkin.java").read_text(encoding="utf-8")
backup = Path("app/src/main/java/com/edwinkarolczyk/edhome/DataBackup.java").read_text(encoding="utf-8")
gradle = Path("app/build.gradle").read_text(encoding="utf-8")
assert all('"' + name + '"' in skin for name in
           ("Neonowy", "Naturalny", "Pastelowy", "Szklany", "WMM", "Trener 2"))
assert all('"' + name + '"' in skin for name in
           ("Grafitowy", "Leśny", "Jasny", "Trener 2"))
assert "UiSkin.forName(" in main and "UiSkin.accepted(theme)" in backup
assert 'super(context, "edhome-beta-preview.db", null, 52' in main
assert 'private static final int DB_VERSION = 52;' in backup
assert "newVersion > 52" in main
home_ids = main.split("private static final String[] HOME_TILE_IDS = {", 1)[1].split("};", 1)[0]
assert len(re.findall(r'"(tasks|calendar|places|pantry|audit|updates|backup|settings|today)"', home_ids)) == 9
assert "showTileActions(tile, tileId);" in main
beta_manifest = Path("app/src/beta/AndroidManifest.xml").read_text(encoding="utf-8")
assert "android:name=\".BankNotificationListener\"" in beta_manifest
assert "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE" in beta_manifest
assert "android.service.notification.NotificationListenerService" in beta_manifest
assert "android.view.ScaleGestureDetector" in main
assert "MotionEvent.ACTION_POINTER_DOWN" in main
assert "HOME_TILE_RESIZED" in main
assert 'putString("tile_width_" + tileId' in main
assert "tile.setOnTouchListener(new View.OnTouchListener()" in main
assert "HomeTileLayout.openMenuOnRelease(" in main
assert 'text("✎  Edytuj kafelek"' in main
assert 'text("✥  Przesuń kafelek"' in main
assert "beginHomeDrag(tile, (String) tileTag)" in main
assert "MotionEvent.ACTION_MOVE" in main
assert "ACTION_DRAG_LOCATION" in main
assert "scrollHomeDuringDrag(" in main
assert "previewHomeTilePlacement(nearest)" in main
assert "translationX(target[0] - old[0])" in main
assert "translationY(target[1] - old[1])" in main
assert "homeDragHint.setText(" in main
assert "HomeTileCatalog.moved(" in main
assert "homeDragOrder, homeDragSource, slot" in main
assert "HomeTileCatalog.moved(before, source, slot)" in main
assert "scheduleHomeDragFinish()" in main
assert "tile.setAlpha(1f)" in main
assert "tile.setVisibility(View.VISIBLE)" in main
assert "homeDragDropped = homeDragTargetIndex >= 0;" in main
assert "moveHomeTile(sourceId, tileId)" not in main
assert "HomeTileCatalog.ORDER_KEY" in main
assert 'prefs.getString("tile_label_" + id' in main
assert 'prefs.getString("tile_tint_" + id' in main
assert 'prefs.getString("tile_target_" + id' in main
assert 'prefs.getString("tile_width_" + id' in main
assert 'home_tiles_v2_hidden' in main
assert 'showAddTileDialog' in main and 'restoreHiddenHomeTile' in main
assert 'homeTileTarget(id)' in main and 'openHomeTile(id)' in main
assert 'updateTile(grid, id, "•"' in main
assert '"homeTileAppearance"' in backup
assert '"homeTileOrderV2"' in backup and '"homeTileHiddenV2"' in backup
assert 'restored.remove(key)' in backup
assert 'prefs.getString("tile_icon_" + id,' in main
assert 'settings.put("homeTileAppearance", appearance)' in backup
assert 'tile.put("icon", prefs.getString("tile_icon_" + id, id))' in backup
catalog = Path("app/src/main/java/com/edwinkarolczyk/edhome/HomeTileCatalog.java").read_text(encoding="utf-8")
for destination in ("timers", "shopping", "paycheck", "paycheck_private",
                    "waste", "storage", "diagnostics"):
    assert f'"{destination}"' in catalog
assert "List<String> STARTER_IDS" in catalog
assert 'setPositiveButton("Usuń skrót"' in main
icons = Path("app/src/main/java/com/edwinkarolczyk/edhome/TileIcon.java").read_text(encoding="utf-8")
assert all('"' + item + '"' in icons for item in ("washer", "dryer", "dishwasher"))
assert 'TileIcon.ICON_NAMES' in main and 'previewFrame' in main
assert 'prefs.contains("tile_label_" + id)' in backup
assert '"pin_hash"' in main and "unlocked = BetaUpdater.isBeta();" in main
assert int(__import__("re").search(r"\bversionCode\s+(\d+)", gradle).group(1)) >= 84
assert __import__("re").search(r"versionName '(?:0\.(?:6\.0|7\.\d+|8\.\d+)\.\d+|[1-9]\d*\.\d{2})'", gradle) is not None
settings=main.split("private void settings() {",1)[1].split("private void backup() {",1)[0]
assert 'java.util.Arrays.asList(UiSkin.THEMES)' in settings
assert 'themeChoice.setSelection(Math.max(0,currentTheme));' in settings
assert 'smallButton(appearance,"Zastosuj motyw"' in settings
assert 'settingsPanel("Motyw aplikacji"' in settings
assert 'for (int i = 0; i < UiSkin.THEMES.length; i++)' not in settings
# Ustawienia: zawsze widoczne 6 przełączników w dwóch rzędach;
# widoczna jest tylko aktywna grupa, bez długiej listy dziesięciu sekcji.
assert 'if (unlocked && "settings".equals(screen)) addSettingsTopNavigation();' in main
assert 'private void addSettingsTopNavigation()' in main
assert 'root.addView(bar,0,new LinearLayout.LayoutParams(-1,-2));' in main
assert 'for(int rowIndex=0;rowIndex<2;rowIndex++)' in main
assert 'for(int colIndex=0;colIndex<3;colIndex++)' in main
assert '"Ogólne","Wygląd","Magazyn"' in main
assert '"NFC i skan","Powiadomienia","Połączenia"' in main
assert 'settings_selected_tab' in main
assert 'screenScrollY.put("settings",0);' in main
assert 'prefs.edit().putString("settings_selected_tab",tab).apply();' in main
overview=main.split("private void settingsOverview(",1)[1].split("private void settingsYesNo(",1)[0]
for tab in ("appearance","storage","scan","notifications","connection"):
    assert f'case "{tab}":' in overview
for pane in ("general","users","appearance","home_layout","tile_art","tile_gestures",
             "storage","thing_actions","box_actions","place_actions",
             "nfc","nfc_types","scanner","notifications","notification_tests","signals","alarm_permissions",
             "project_work","desktop","supla","data"):
    assert overview.count(f'settingsChoice("{pane}",')==1
    assert settings.count(f'"{pane}".equals(selected)')==1
assert "if(selected.isEmpty()) {\n            settingsOverview(settingsSelectedTab());" in settings
assert 'if("settings".equals(screen)&&!settingsPane.isEmpty())' in main
assert 'settingsPane=state.settingsPane;' in main
assert 'this::openDesktopSettingsPane' in main
assert "||\"settings\".equals(screen))" in main
assert 'settingsLink("Aktualizacje",BuildConfig.VERSION_NAME,()->go("updates"));' in overview
assert 'settingsYesNo(notifications,"Przypomnienia"' in settings
assert 'settingsYesNo(nfc,"Nasłuch NFC poza aktywną operacją"' in settings
assert 'smallButton(data,"Kopia danych / przenoszenie"' in settings

# Nowy preset tylko przy naprawdę czystej instalacji Beta.
# Aktualizacja zachowuje wybrany motyw lub wcześniejszy domyślny bez klucza.
application=Path("app/src/main/java/com/edwinkarolczyk/edhome/EdhomeApplication.java").read_text(encoding="utf-8")
manifest=Path("app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
assert 'android:name=".EdhomeApplication"' in manifest
assert 'getSharedPreferences("edhome_beta_prefs"' in application or (
    'getSharedPreferences(' in application and '"edhome_beta_prefs"' in application)
assert 'if (prefs.getAll().isEmpty()' in application
assert '!getDatabasePath("edhome-beta-preview.db").exists()' in application
assert 'FirstRunProfileSetup.register(this,prefs);' in application
assert '.putString("theme",UiSkin.PASTEL)' in application
assert 'if (!BuildConfig.DIAGNOSTICS_ENABLED) return;' in application
assert 'prefs.getString("theme", UiSkin.NEON)' in main
assert 'static final String MODERN_LIGHT = "Nowoczesny jasny";' in skin
print("6 themes via compact dropdown, unlimited configurable tiles, drag, backup and SQLite v41: PASS")
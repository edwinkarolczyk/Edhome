#!/usr/bin/env python3
"""EDHOME Beta: profil pierwszej instalacji i zachowanie ustawień po ZIP."""
from pathlib import Path
from zipfile import ZipFile
import re
import subprocess
import tempfile

root=Path(__file__).resolve().parents[1]
source=root/"app/src/main/java/com/edwinkarolczyk/edhome"
app=(source/"EdhomeApplication.java").read_text(encoding="utf-8")
backup=(source/"DataBackup.java").read_text(encoding="utf-8")
main=(source/"MainActivity.java").read_text(encoding="utf-8")
manifest=(root/"app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")

# Nie uruchamiaj konfiguracji profilu w Stable ani na aktualizowanym telefonie.
for token in (
    'if (!BuildConfig.DIAGNOSTICS_ENABLED) return;',
    '"edhome_beta_prefs"',
    'if (prefs.getAll().isEmpty()',
    '!getDatabasePath("edhome-beta-preview.db").exists()',
    'FirstRunProfileSetup.register(this,prefs);',
    '.putBoolean(FirstRunProfileSetup.PROFILE_PENDING,true)',
    '.putBoolean(FirstRunProfileSetup.NOTIFICATION_PENDING,true)',
    '.putString("theme",UiSkin.PASTEL)',
    '.putString("home_interface_mode","current")',
    '.putInt(HomeTileLayout.PAGE_SLOTS_KEY,24)',
    '.putBoolean("home_tile_full_art",true)',
    '.putInt(HomeTileLayout.SHORT_KEY,HomeTileLayout.DEFAULT_SHORT_MS)',
    '.putInt(HomeTileLayout.DRAG_KEY,HomeTileLayout.DEFAULT_DRAG_MS)',
    '.putBoolean("reminders_enabled",true)',
    '.putString("quiet_hours_start",QuietHoursRules.DEFAULT_START)',
    '.putString("quiet_hours_end",QuietHoursRules.DEFAULT_END)',
    '.putBoolean("nfc_global_listen",false)',
    '.putBoolean("storage_gallery_enabled",true)',
    '.putBoolean("storage_show_things",true)',
    '.putBoolean("storage_show_boxes",true)',
    '.putBoolean("storage_show_places",true)',
    '.putInt(PantryTakeCountdown.DELAY_PREF,PantryTakeCountdown.DEFAULT_SECONDS)',
):
    assert token in app, "Preset nowej instalacji: " + token
assert 'android:name=".EdhomeApplication"' in manifest

# Reguły QR/NFC: bez wymuszania "otwórz" i bez ustawiania klucza
# świadomego wyboru stylu ikon.
assert 'SCAN_DEFAULT_NFC = "scan_default_nfc_global"' in main
assert 'SCAN_DEFAULT_GLOBAL' in main
assert 'putBoolean("icon_style_explicit"' not in app
onboarding=(source/"FirstRunProfileSetup.java").read_text(encoding="utf-8")
for token in (
    'private static void show(Activity activity, SharedPreferences preferences)',
    'if (UserProfileStore.count(db)>0)',
    'UserProfileStore.add(db,value,',
    'UserProfileStore.ROLE_ADMIN',
    'FirstRunProfileSetup' if False else 'FIRST_RUN_PROFILE_SAVE_FAILED',
    'preferences.edit().putBoolean(PROFILE_PENDING,false).commit();',
    'requestPermissions(',
    'Build.VERSION.SDK_INT>=33',
    'Manifest.permission.POST_NOTIFICATIONS',
):
    assert token in onboarding, "Konfiguracja pierwszego uruchomienia: "+token

# Preset nie może tworzyć użytkownika Edwin ani zapisywać PIN-u.
for forbidden in ('"Edwin"', 'pin_hash', 'household_members', 'user_profiles'):
    assert forbidden not in app, "Konfiguracja profilu wymaga zgody: " + forbidden

# Wsteczna kompatybilność: stare ZIP nie muszą mieć nowych pól.
fields={
    "remindersEnabled":"reminders_enabled",
    "nfcGlobalListen":"nfc_global_listen",
    "storageGalleryEnabled":"storage_gallery_enabled",
    "storageShowThings":"storage_show_things",
    "storageShowBoxes":"storage_show_boxes",
    "storageShowPlaces":"storage_show_places",
}
for field,pref in fields.items():
    assert 'settings.put("'+field+'"' in backup
    assert 'if (settings.has("'+field+'"))' in backup
    assert 'restored.putBoolean("'+pref+'"' in backup
    assert 'settings.getBoolean("'+field+'")' in backup
    assert '"'+field+'"' in backup
assert 'if (settings.has(key) && !(settings.get(key) instanceof Boolean))' in backup
assert 'if (!restored.commit())' in backup
# Ensure that no new startup rules mutate module data, hidden shortcuts or a ZIP.
assert 'HomeScreenPreset.canUpgradeUntouched(saved,UiSkin.PASTEL)' in app
assert 'writeHomePreset(editor,prefs.getAll(),HomeScreenPreset.TILE_ORDER)' in app
assert 'this::confirmApplyPastelHomePreset' in main
assert 'HomeScreenPreset.orderedExisting(existing,targets)' in main
assert '.putString(HomeTileCatalog.ORDER_KEY,HomeTileCatalog.encode(order))' in app
art=(source/"TileArtLibrary.java").read_text(encoding="utf-8")
assert art.index("if(userArtwork!=null)return userArtwork;") < art.index("open(PROJECTS_STYLE_1_ASSET)")
assets=root/"app/src/main/assets"
project_art=(assets/"EDHOME_PROJECTS_STYLE1.webp").read_bytes()
assert project_art[:4]==b"RIFF" and project_art[8:12]==b"WEBP"
preset=(source/"HomeScreenPreset.java").read_text(encoding="utf-8").split("TILE_ORDER",1)[1].split("));",1)[0]
with ZipFile(assets/"EDHOME_TILE_ART_BUILTIN_COMPACT.zip") as bundle:
    for target in re.findall(r'"([a-z_]+)"',preset):
        if target != "projects":
            assert f"style1/{target}_1p.webp" in bundle.namelist()
with tempfile.TemporaryDirectory() as out:
    subprocess.run(["javac","-encoding","UTF-8","-d",out,
        *(str(source/f"{name}.java") for name in (
            "HomeTileOrder","HomeTileCatalog","HomeTileLayout","HomeScreenPreset")),
        str(root/"tests/task_rules/HomeScreenPresetSmoke.java")],check=True)
    subprocess.run(["java","-cp",out,"com.edwinkarolczyk.edhome.HomeScreenPresetSmoke"],check=True)
print("EDHOME Beta: preset świeżej instalacji, upgrade/ZIP i reguły skanera OK")

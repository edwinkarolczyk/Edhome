#!/usr/bin/env python3
"""Beta launcher: szybka czynność, skaner NFC i zarządzanie projektami."""
from pathlib import Path
import xml.etree.ElementTree as ET

android="{http://schemas.android.com/apk/res/android}"
overlay=ET.parse("app/src/beta/AndroidManifest.xml").getroot()
entries=ET.parse("app/src/beta/res/xml/shortcuts.xml").getroot().findall("shortcut")
assert len(entries)==3
assert {item.attrib[android+"shortcutId"] for item in entries}=={"quick_task","quick_nfc","manage_projects"}
quick_task=next(item for item in entries if item.attrib[android+"shortcutId"]=="quick_task")
quick_nfc=next(item for item in entries if item.attrib[android+"shortcutId"]=="quick_nfc")
assert quick_nfc.attrib[android+"shortcutShortLabel"]=="@string/shortcut_nfc_short"
nfc_intent=quick_nfc.find("intent")
assert nfc_intent is not None
assert nfc_intent.attrib[android+"targetPackage"]=="com.edwinkarolczyk.edhome.beta"
assert nfc_intent.attrib[android+"targetClass"]=="com.edwinkarolczyk.edhome.NfcShortcutScannerActivity"
assert nfc_intent.attrib[android+"action"]=="com.edwinkarolczyk.edhome.action.QUICK_NFC"
assert quick_task.attrib[android+"shortcutId"]=="quick_task"
assert quick_task.attrib[android+"shortcutShortLabel"]=="@string/shortcut_quick_task_short"
intent=quick_task.find("intent")
assert intent is not None
assert intent.attrib[android+"targetPackage"]=="com.edwinkarolczyk.edhome.beta"
assert intent.attrib[android+"targetClass"]=="com.edwinkarolczyk.edhome.MainActivity"
assert intent.attrib[android+"action"]=="com.edwinkarolczyk.edhome.action.QUICK_TASK"
entry=overlay.find("./application/activity[@"+android+"name"+'=".MainActivity"]')
assert entry is not None
assert entry.attrib[android+"launchMode"]=="singleTask"
scan_entry=overlay.find("./application/activity[@"+android+"name"+'=".NfcShortcutScannerActivity"]')
assert scan_entry is not None and scan_entry.attrib[android+"exported"]=="true"
assert "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE" in Path(
    "app/src/beta/AndroidManifest.xml").read_text(encoding="utf-8")
assert overlay.find("./application/service[@"+android+"name"+'=".BankNotificationListener"]') is not None
assert overlay.find("./application/service[@"+android+"name"+'=".LanSyncService"]') is not None
assert len(overlay.findall("./application/provider")) == 2
assert entry.find("meta-data").attrib[android+"resource"]=="@xml/shortcuts"
assert not Path("app/src/stable/res/xml/shortcuts.xml").exists()
main=Path("app/src/main/java/com/edwinkarolczyk/edhome/MainActivity.java").read_text(encoding="utf-8")
projects=next(item for item in entries if item.attrib[android+"shortcutId"]=="manage_projects")
assert projects.attrib[android+"enabled"]=="true"
assert projects.attrib[android+"shortcutShortLabel"]=="@string/shortcut_manage_projects"
assert projects.attrib[android+"shortcutLongLabel"]=="@string/shortcut_manage_projects"
project_label=ET.parse("app/src/beta/res/values/shortcut_strings.xml").getroot().find(
    "./string[@name='shortcut_manage_projects']")
assert project_label is not None and project_label.text=="Zarządzaj projektami"
project_intent=projects.find("intent")
assert project_intent is not None
assert project_intent.attrib[android+"targetPackage"]=="com.edwinkarolczyk.edhome.beta"
assert project_intent.attrib[android+"targetClass"]=="com.edwinkarolczyk.edhome.MainActivity"
assert project_intent.attrib[android+"action"]=="com.edwinkarolczyk.edhome.action.MANAGE_PROJECTS"
assert '"com.edwinkarolczyk.edhome.action.MANAGE_PROJECTS"' in main
cold=main.split("public void onCreate(Bundle savedState)",1)[1].split("setContentView(root);",1)[0]
assert "openLauncherProjects(getIntent(), false)" in cold
warm=main.split("void onNewIntent(Intent intent)",1)[1].split("private static final class PendingNfcTarget",1)[0]
assert "if (openLauncherProjects(intent, true)) return;" in warm
route=main.split("private boolean openLauncherProjects(",1)[1].split("private boolean openLauncherQuickTask(",1)[0]
for token in (
    "ACTION_MANAGE_PROJECTS.equals(intent.getAction())",
    "intent.setAction(Intent.ACTION_MAIN);",
    "if (!BetaUpdater.isBeta() || !unlocked) return true;",
    "pushNavigationState();", "selectedProjectId = 0L;",
    'screenScrollY.put("projects", 0);',
    'if (renderNow) navigateTo("projects", false);',
    'else screen = "projects";',
):
    assert token in route,token
assert route.index("pushNavigationState();") < route.index("selectedProjectId = 0L;")
assert 'case "projects": projects(); break;' in main
assert 'if(selectedProjectId<=0)' in main.split("private void projects() {",1)[1][:500]
form=Path("app/src/main/java/com/edwinkarolczyk/edhome/QuickTaskShortcut.java").read_text(encoding="utf-8")
for token in ("root.post(() -> openLauncherQuickTask(getIntent()));",
              "if (openLauncherQuickTask(intent)) return;",
              "intent.setAction(Intent.ACTION_MAIN);",
              'long savedId=db.saveTask(null,title,due,"once",1,',
              "ReminderReceiver.schedule(this);",
              'DiagnosticLog.event("TASK_QUICK_SHORTCUT_ADDED");'):
    assert token in main, token
for token in ('"Dzisiaj","Jutro","Bez terminu",',
              '"Znajdź wolny termin","Wybierz datę…"',
              'TaskRules.validate(name,due,"once",1)',
              "onSave.save(name,due,", "dialog.dismiss();",
              "title.requestFocus();", "SOFT_INPUT_STATE_ALWAYS_VISIBLE"):
    assert token in form,token
gradle=Path("app/build.gradle").read_text(encoding="utf-8")
import re
match_code=re.search("versionCode ([0-9]+)",gradle)
match_name=re.search("versionName '([0-9.]+)'",gradle)
assert match_code and int(match_code.group(1)) >= 309 and match_name
scanner=Path("app/src/beta/java/com/edwinkarolczyk/edhome/NfcShortcutScannerActivity.java").read_text(encoding="utf-8")
for token in (
    "NfcAdapter.getDefaultAdapter(this)", "adapter.isEnabled()",
    "adapter.enableReaderMode(", "adapter.disableReaderMode(this)",
    "NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK", "SCAN_WINDOW_MS = 7_000L",
    "handler.postDelayed(timeout, SCAN_WINDOW_MS)", "NfcAdapter.ACTION_TAG_DISCOVERED",
    "NfcAdapter.EXTRA_TAG", "MainActivity.class", "void onPause()", "stopScan();"
):
    assert token in scanner,token
assert "android.nfc.action.TAG_DISCOVERED" in Path("app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
print("Launcher Beta: szybka czynność, NFC i lista projektów — kontrakt OK")

assert "SmartTaskPlanner.proposeNew(" in main
planner=Path("app/src/main/java/com/edwinkarolczyk/edhome/SmartTaskPlanner.java").read_text(encoding="utf-8")
assert "SELECT remind_time,duration_minutes FROM tasks" in planner
assert "SELECT start_at,end_at FROM device_timers" in planner
assert "ProjectPlanningStore.windows(" in planner
print("Szybka czynność: trzy propozycje wolnych dni, grafik i przypomnienie OK")

assert "members.add(new QuickTaskShortcut.Member(" in main
assert "this::launchQuickTaskSpeech" in main
assert "SmartTaskPlanner.proposeUndated(" in main
assert "RECOGNIZE_QUICK_TASK_SPEECH" in main
assert "RecognizerIntent.EXTRA_RESULTS" in main
assert 'names.add("Wybierz domownika…")' in form
assert "person.getSelectedItemPosition()" in form
assert "speech.start(title)" in form
assert 'date.setSelection(2);' in form
assert "selectedMemberId>0?selectedMemberId:null,reminder,0" not in main

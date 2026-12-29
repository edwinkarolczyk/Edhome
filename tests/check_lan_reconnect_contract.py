#!/usr/bin/env python3
"""Regresja P0 LAN: wznawianie klienta oraz heartbeat bez modyfikowania baz."""
from pathlib import Path
root=Path(__file__).resolve().parents[1]
svc=(root/"app/src/main/java/com/edwinkarolczyk/edhome/LanSyncService.java").read_text(encoding="utf-8")
sync=(root/"app/src/main/java/com/edwinkarolczyk/edhome/DesktopHubSync.java").read_text(encoding="utf-8")
pc=(root/"desktop/src/main/java/com/edhome/desktop/EdhomeDesktop.java").read_text(encoding="utf-8")
junit=(root/"desktop/src/test/java/com/edhome/desktop/DesktopHubServerRuntimeTest.java").read_text(encoding="utf-8")
service_create=svc.split("@Override public void onCreate()",1)[1].split(
    "private void updateNotificationStatus()",1)[0]
assert "DesktopHubSync.ensureScheduled(this);" in service_create
assert "START_STICKY" in svc
sync_once=sync.split("private static void syncOnce(Context context)",1)[1].split(
    "private static void register(Context context",1)[0]
assert sync_once.count("heartbeatWithoutDataTransfer(context,prefs);")==2
heartbeat=sync.split("private static void heartbeatWithoutDataTransfer(",1)[1].split(
    "private static void register(",1)[0]
assert "resolveHost(context,prefs)" in heartbeat
assert "register(context,prefs,host)" in heartbeat
assert '"API POŁĄCZONE • dane czekają na uzgodnienie"' in heartbeat
for forbidden in ("applyServerSnapshot(", '"/patch"', '"/snapshot"',
                  ".putLong(PREF_LAST_SYNC", ".remove(PREF_LAST_SYNC",
                  "clearConflict(", "restoreJson(", "applyPatch("):
    assert forbidden not in heartbeat, forbidden
assert "ensureHubApiRunning();" in pc.split("private void startReconnectLoop()",1)[1]
watchdog=pc.split("private void ensureHubApiRunning()",1)[1].split(
    "private void startReconnectLoop()",1)[0]
assert "30000L" in watchdog and "hubServer.close()" in watchdog
assert "startHubApi();" in watchdog and "HUB_API_WATCHDOG_RESTART" in watchdog
assert "repeatedApiHeartbeatDoesNotWriteDataAndHubCanRestart()" in junit
beta_manifest=(root/"app/src/beta/AndroidManifest.xml").read_text(encoding="utf-8")
main_manifest=(root/"app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
assert "android.permission.ACCESS_NETWORK_STATE" in beta_manifest
assert "android.permission.ACCESS_NETWORK_STATE" not in main_manifest
watch=sync.split("private static void watchForWifiReconnect(",1)[1].split("static void kick(",1)[0]
assert "NetworkCapabilities.TRANSPORT_WIFI" in watch
assert "removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)" in watch
assert "registerNetworkCallback" in watch and "kick(app)" in watch
request=sync.split("private static HttpResult request(",1)[1].split("private static void applyServerSnapshot(",1)[0]
assert "finally {\n            connection.disconnect();" in request
assert "equalsIgnoreCase(suppliedSha)" in sync
merge=pc.split("private String hubApplyPatch(",1)[1].split("static JsonObject applyHubRecordPatch(",1)[0]
assert merge.index("saveCache(working);") < merge.index("snapshot=working;")
assert "HUB_PATCH_REPLAY_ACK" in merge
connection=sync.split("static String connectionState(",1)[1].split(
    "static String connectionAdvice(",1)[0]
assert connection.index('return "KONFLIKT"') < connection.index('return "POŁĄCZONO"')
assert connection.index('return "NIESPAROWANO"') < connection.index('return "POŁĄCZONO"')
assert connection.index('return "POŁĄCZONO"') < connection.index('SYNCING.get()')
assert 'state.startsWith("ONLINE")' in connection and 'age<=3L*POLL_SECONDS*1000L' in connection
assert connection.index('return "KONFLIKT"') < connection.index('if(transferringData)')
assert connection.index('if(transferringData)') < connection.index('return "POŁĄCZONO"')
assert 'return "BŁĄD"' in connection and 'return "ROZŁĄCZONO"' in connection
runner=sync.split("private static void syncQuietly(",1)[1].split(
    "private static void syncOnce(",1)[0]
assert 'if(manual && !transferringData' in runner and 'transferringData=false;' in runner
assert 'verifiedDuringSync?"BŁĄD SYNCHRONIZACJI • ":"OFFLINE • "' in runner
assert 'notice.at<=8000L' in sync
ui=(root/"app/src/main/java/com/edwinkarolczyk/edhome/MainActivity.java").read_text(encoding="utf-8")
badge=ui.split("private void appTitleWithConnection()",1)[1].split("private void showShowcaseJump",1)[0]
assert all(label in badge for label in ('"● PC dostępny"','"● PC: przesyła"','"● PC: brak"'))
assert 'if(hasWindowFocus())' in badge and 'DesktopHubSync.consumeSyncNotice()' in badge
assert 'button("Sprawdź połączenie teraz",()->DesktopHubSync.checkNow(this));' in ui
print("EDHOME LAN: serwis telefonu, heartbeat konfliktu, odtwarzanie Huba OK")

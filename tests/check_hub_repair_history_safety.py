#!/usr/bin/env python3
"""EDHOME: regresja kontraktowa, ponowne QR i konflikt bez baseline."""
from pathlib import Path

root=Path(__file__).resolve().parents[1]
android=(root/"app/src/main/java/com/edwinkarolczyk/edhome/DesktopHubSync.java").read_text(encoding="utf-8")
desktop=(root/"desktop/src/main/java/com/edhome/desktop/EdhomeDesktop.java").read_text(encoding="utf-8")
sql=(root/"app/src/main/java/com/edwinkarolczyk/edhome/PaycheckBudgetSqliteStore.java").read_text(encoding="utf-8")

def section(s,start,end):
    p=s.index(start)
    return s[p:s.index(end,p+len(start))]

pair=section(android,"static void pair(Context context,","static void resolveDesktop(Context context)")
assert "boolean sameDesktop=desktopId.equalsIgnoreCase(" in pair
assert "if(!sameDesktop) {" in pair
assert "baselineFile(context).delete();" in pair
assert "conflictFile(context).delete();" in pair
assert "if(!sameDesktop)editor.remove(PREF_CONFLICT).remove(PREF_DIAG_SENT_AT)" in pair
assert ".remove(PREF_DIAG_ATTEMPT_AT);" in pair
assert pair.index("if(!sameDesktop) {")<pair.index("baselineFile(context).delete();")

sync=section(android,"private static void syncOnce(Context context)","private static void register(Context context")
missing=section(sync,"if(!baseline.isFile()) {","String base=readText(baseline)")
assert '"GET","/snapshot"' in missing
assert 'canonical(localRoot.opt("settings"))' in missing
assert 'canonical(localRoot.opt("tables"))' in missing
assert 'rememberConflict(context,prefs,' in missing
assert missing.index('rememberConflict(context,prefs,') < missing.index('applyServerSnapshot(context,prefs,server.body')
assert "HUB_NO_BASELINE_CONFLICT" in missing

resolve_phone=section(android,"static void resolvePhone(Context context)","private static void syncQuietly(Context context)")
assert 'if(!patch.isBlank())' in resolve_phone
assert 'saveConflictBackup(app,prefs);' in resolve_phone
assert '"X-EDHOME-BASE-SHA256",remoteSha' in resolve_phone
assert '"/snapshot",expectedLocal' in resolve_phone
assert 'if(result.code==409)' in resolve_phone
assert 'remote.sha256.isBlank()' in resolve_phone
assert 'applyServerSnapshot(app,prefs,result.body,result.sha256,expectedLocal)' in resolve_phone

resolve_desktop=section(android,"static void resolveDesktop(Context context)","static void resolvePhone(Context context)")
assert 'saveConflictBackup(app,prefs);' in resolve_desktop
assert 'applyServerSnapshot(app,prefs,result.body,result.sha256,expectedLocal)' in resolve_desktop

replace=section(desktop,"private String hubReplace(String incoming,String baseSha,","private String hubApplyPatch(")
assert 'saveHubBeforeFullReplace(current);' in replace
assert replace.index("DesktopBudgetIntegrity.assertSidecars(incomingRoot);") < replace.index("saveHubBeforeFullReplace(current);") < replace.index("saveCache(working);") < replace.index("snapshot=working;")
assert 'Files.writeString(destination,original,StandardCharsets.UTF_8' in desktop
assert 'StandardOpenOption.CREATE_NEW' in desktop
assert 'DesktopDiagnosticLog.error("HUB_BACKUP_PRUNE"' in desktop

assert 'static boolean sameJson(Object a,Object b)' in sql
assert 'sameJson(json,new JSONObject(current.getString(1)))' in sql
assert 'new java.math.BigDecimal(a.toString()).compareTo(' in sql
assert 'if(left.length()!=right.length())return false;' in sql
delta=(root/"desktop/src/main/java/com/edhome/desktop/DesktopBudgetDelta.java").read_text(encoding="utf-8")
assert 'if(!same(actual,incoming))' in delta
assert 'boolean alreadyUpserted=' in desktop
assert 'boolean alreadyDeleted=' in desktop
assert 'longValue(meta,"revision")==baseRevision+1L' in desktop
assert 'if(alreadyUpserted||alreadyDeleted)continue;' in desktop
print("PASS: retry ten sam UUID/rewizja nie tworzy drugiego zdarzenia finansowego")

print("PASS: QR zachowuje baseline, nowe PC wymaga decyzji, pełny CAS robi backup, historia porównywana semantycznie")

# Przy powrocie do Huba nagłówki createdAt/sourceVersion nie są zmianą danych.
# Kiedy zmieniły się wyłącznie sidecary, aplikacja nie może przywracać całej
# SQLite (tym bardziej nie może kasować budżetu/historii).
apply=section(android,"private static void applyServerSnapshot(Context context,SharedPreferences prefs,\n            String server,String suppliedSha,String expectedLocal)","private static void ensureFirstBackup(")
assert 'new String[]{"settings","tables","syncRecords"}' in apply
assert 'HUB_DATA_IDENTICAL_NO_RESTORE' in apply
assert 'HUB_METADATA_ONLY_APPLIED' in apply
assert 'SyncRecordStore.restoreMetadata(database,' in apply
assert apply.index('if(sameSettings && sameTables') < apply.index('DataBackup.restoreJson(database,prefs,server);')
assert 'DiagnosticLog.event("HUB_SNAPSHOT_REJECTED"' in apply
backup=(root/"app/src/main/java/com/edwinkarolczyk/edhome/DataBackup.java").read_text(encoding="utf-8")
assert 'safeHubFailureCode(IllegalArgumentException failure)' in backup
assert '"Niekompletny rekord: " + definition[0] + "." + key' in backup
print("PASS: nagłówek snapshotu bez restore, same metadane bez kasowania danych, szczegół bez danych użytkownika")

#!/usr/bin/env python3
"""Regression checks for the Projects editing, reopening and report entry points."""
from pathlib import Path

root = Path(__file__).resolve().parents[1]
android = root / "app/src/main/java/com/edwinkarolczyk/edhome"
main = (android / "MainActivity.java").read_text(encoding="utf-8")
store = (android / "ProjectStore.java").read_text(encoding="utf-8")
desktop = (root / "desktop/src/main/java/com/edhome/desktop/EdhomeDesktop.java").read_text(encoding="utf-8")


def section(source, start, end):
    return source.split(start, 1)[1].split(end, 1)[0]


reopen = section(main, "void reopenTaskCascade(", "void deleteTask(")
assert reopen.index("database.beginTransaction()") < reopen.index("closedProjectsForReopen")
assert reopen.index("approvedProjects.contains") < reopen.index('setStatus(database,project.id,"active")')
assert reopen.index('database.update("tasks"') < reopen.index("database.setTransactionSuccessful()")
assert "task_history" not in reopen
assert 'closed.isEmpty()?"Cofnij razem":"Wznów i cofnij"' in main

for text, start, end in (
    (store, "static int stopWork(", "static int pauseWorkAt("),
    (desktop, "private void stopDesktopProjectWork(", "private void addDesktopProjectTask("),
):
    stop = section(text, start, end)
    assert 'Math.max(started,System.currentTimeMillis())' in stop
    assert stop.index("Math.max(started") < stop.index('"ended_at"')

editor = section(main, "private void showProjectEditor(Long parentId,Long editId)", "private void showProjectStatusDialog(")
assert 'Wyczyść termin' in editor and 'Projekt nadrzędny' in editor
assert editor.index("database.beginTransaction()") < editor.index("ProjectStore.moveProject(")
assert editor.index("ProjectStore.setShowInMainTasks(") < editor.index("database.setTransactionSuccessful()")
move = section(store, "static void moveProject(", "static String projectWorkBlockReason(")
assert "tree.contains(candidate)" in move and "rootProjectId(db,outside)!=newRoot" in move
assert '"project_task_dependencies d JOIN tasks t ON t.id=d.task_id "' in move

report = section(desktop, "private JsonArray desktopProjectReportRows(", "private void showDesktopProjectPdfReport(")
assert report.index("PODSUMOWANIE KOSZTÓW") < report.index("INFORMACJE")
assert 'desktopLaborCost(projectId,0L,now)' in report
assert "Math.addExact(spent,labor)" in report and "Planowane (poza sumą)" in report
print("PASS: Projects guarded edits, reopen transaction, clock rollback and report summary")

# Zadania and Kalendarz use the general editor, not the Projects card.
desktop_editor = section(desktop, "private boolean editRow(", "private static void restoreJsonObject(")
assert "boolean reopening=intValue(before," in desktop_editor
assert "desktopCompletedDependents(taskId).isEmpty()" in desktop_editor
assert "desktopProjectWorkBlockReason(row)" in desktop_editor
assert "restoreJsonObject(row,before)" in desktop_editor

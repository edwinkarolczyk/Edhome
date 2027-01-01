#!/usr/bin/env python3
"""Android wiring: a local-only ordering of cards and a read-only project timeline."""
from pathlib import Path
src=Path("app/src/main/java/com/edwinkarolczyk/edhome")
activity=(src/"MainActivity.java").read_text(encoding="utf-8")
store=(src/"ProjectStore.java").read_text(encoding="utf-8")
graphite=activity.split("private void renderGraphiteProject(",1)[1].split(
    "private void configureGraphiteProjectCards(",1)[0]
assert 'graphiteAction("Statystyki ›"' in graphite
assert '()->showProjectWorkTimeline(project)' in graphite
assert 'configureGraphiteProjectCards(id,searchCard,progress,budget);' in graphite
assert 'graphiteProjectDock.addView(csv,importSize);' in graphite
assert 'renderProjectTasks(project);' in graphite
order=activity.split("private void configureGraphiteProjectCards(",1)[1].split(
    "private String projectTimelineTime(",1)[0]
assert "if (!BetaUpdater.isBeta()) return;" in order
assert 'getString(ProjectCardOrder.key(id)' in order
assert 'putString(ProjectCardOrder.key(id)' in order
assert "grip.setOnLongClickListener(begin);" in order
assert "ACTION_DROP" in order
assert ".setSingleChoiceItems(positions" in order
assert 'if (!"projects".equals(screen) || selectedProjectId!=id) return;' in order
search=activity.split("private LinearLayout addProjectSearch(",1)[1].split(
    "private ProjectStore.TaskItem findProjectTask",1)[0]
assert "BetaUpdater.isBeta()?firstCardIndex:content.indexOfChild(searchCard)+1" in search
assert "hidden.forEach(View::setVisibility);" in search
timeline=activity.split("private void renderProjectWorkTimeline(",1)[1].split(
    "private void bindGraphiteProjectNumbers(",1)[0]
assert "new int[]{7,30}" in timeline
assert "column.setOnClickListener(v->showDay.accept(day));" in timeline
query=store.split("static ProjectWorkTimeline workTimeline(",1)[1].split("static Stats stats",1)[0]
assert "descendantIds(db, projectId)" in query
assert "FROM project_task_work_sessions s JOIN tasks" in query
assert "getWritableDatabase" not in timeline
assert "getReadableDatabase" in timeline
assert "duration_minutes" not in query
print("Project card and timeline Android contract: PASS")

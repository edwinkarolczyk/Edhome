#!/usr/bin/env python3
"""Regression contract for project-scoped live search and last-started task shortcut."""
from pathlib import Path

main = Path("app/src/main/java/com/edwinkarolczyk/edhome/MainActivity.java").read_text(encoding="utf-8")
detail = main.split("private void projects()", 1)[1].split("private void bindProjectLaborSummary", 1)[0]
search = main.split("private void addProjectSearch", 1)[1].split("private ProjectStore.TaskItem findProjectTask", 1)[0]
results = main.split("private void renderProjectSearchResults", 1)[1].split("/** Raport jest generowany", 1)[0]

assert "addProjectSearch(project.id);" in detail
graphite = main.split("private void renderGraphiteProject(", 1)[1]
graphite = graphite.split("private void bindGraphiteProjectNumbers", 1)[0]
assert graphite.index("statusRow.addView(nextLabel") < graphite.index("addProjectSearch(id,true);")
assert graphite.index("addProjectSearch(id,true);") < graphite.index("LinearLayout progress=card();")
assert graphite.index("addProjectSearch(id,true);") < graphite.index("if(selected==0)")
assert 'graphiteAction("Ostatnia ›"' not in graphite
assert "content.indexOfChild(searchCard)+1" in search
assert "hidden.putIfAbsent(child,child.getVisibility())" in search
assert "hidden.forEach(View::setVisibility)" in search
assert 'setHint("Szukaj w projekcie:' in search
assert search.index("searchCard.addView(query)") < search.index("searchCard.addView(recent)")
assert "child.setVisibility" in search
assert "TextWatcher" in search and "renderProjectSearchResults(projectId,searchValue,results)" in search
assert "project_last_active_task_" in search
assert "openProjectTask(lastTask)" in search
assert "collectProjectTreeIds" in main
assert "ProjectStore.children" in main.split("private void collectProjectTreeIds", 1)[1].split("private void renderProjectSearchResults", 1)[0]
assert "ProjectStore.displayTasks" in results
assert "FROM project_costs WHERE project_id=?" in results
assert "FROM project_resources WHERE project_id=?" in results
assert "openProjectTask(task.id)" in results
assert "PROJECT_WORK_STARTED" in main
start = main.split("ProjectStore.startWork(db.getWritableDatabase(),taskId);", 1)[1][:750]
assert 'putLong("project_last_active_task_"+activeProjectId,taskId)' in start
assert '.putLong("project_last_active_at_"+activeProjectId,' in start
assert "System.currentTimeMillis()).apply()" in start
assert "body.addView(searchCard)" not in search  # card() attaches itself
print("Project live search and last active task shortcut: PASS")

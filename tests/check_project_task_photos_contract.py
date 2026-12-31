#!/usr/bin/env python3
"""Projekty: dwa zdjęcia czynności, osobny podgląd i bezpieczne edycje Android/Desktop."""
from pathlib import Path
import re
import sqlite3
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[1]
src = root / "app/src/main/java/com/edwinkarolczyk/edhome"
main = (src / "MainActivity.java").read_text(encoding="utf-8")
viewer = (src / "ProjectTaskPhotoDialog.java").read_text(encoding="utf-8")
preview = (src / "ProjectTaskPhotoPreview.java").read_text(encoding="utf-8")
project = (src / "ProjectStore.java").read_text(encoding="utf-8")
backup = (src / "DataBackup.java").read_text(encoding="utf-8")
desktop = (root / "desktop/src/main/java/com/edhome/desktop/EdhomeDesktop.java").read_text(
    encoding="utf-8"
)

# Zwinięta karta nadal ma dwie miniaturki, lecz nie pokazuje przycisków pracy.
cards = main.split("private void renderProjectTasks(", 1)[1].split(
    "private void showProjectDependentsDialog(", 1
)[0]
assert "projectTaskThumbnailView(taskId,slot)" in cards
assert "for(int slot=1;slot<=2;slot++)" in cards
assert 'final String expandedKey="project_expanded_task_"+project.id;' in cards
assert "details.setVisibility(expanded?View.VISIBLE:View.GONE)" in cards
assert 'compactAction(work,"Czas",()->showProjectWorkHistory(taskId,taskName))' in cards
assert 'check.setEnabled(done||!completionBlocked);' in cards
assert "bindProjectTimeStatus(projectTime,box,taskId,minutes,activeStarted)" in cards
assert "setOnClickListener(v->toggle.run())" in cards

# Kliknięcie zdjęcia NIE rozpoczyna wymiany ani nie wykonuje czynności.
thumb = main.split("private View projectTaskThumbnailView(",1)[1].split(
    "private void editProject(",1
)[0]
assert "if(bitmap==null)chooseProjectTaskPhotoSource(taskId,slot);" in thumb
assert "else showProjectTaskPhoto(taskId,slot);" in thumb
assert "confirmDeleteProjectTaskPhoto(taskId,slot);" in thumb
assert "selectProjectTaskThumbnail(taskId,slot)" not in thumb
assert "ProjectTaskPhotoDialog.show(this,first,second,selectedSlot" in main
assert 'new String[]{"Zrób zdjęcie aparatem","Wybierz z galerii"}' in main
assert "FileProvider.getUriForFile(this," in main
assert "TAKE_PROJECT_TASK_THUMBNAIL" in main
assert "PROJECT_TASK_CAMERA_PERMISSION" in main
assert "saveProjectTaskPhoto(taskId,slot,photo);" in main
assert "saveProjectTaskPhoto(taskId,slot,data.getData());" in main
assert "StorageThumbs.compress(image)" in main
assert main.index("ProjectTaskPhotoPreview.save(this,taskId,slot,thumbnail,image);") < main.index(
    "ProjectStore.setTaskThumbnail(database,taskId,slot,thumbnail);")
assert "larger!=null?larger:projectThumbnailBitmap(thumbnail)" in main
assert "MAX_EDGE = 1600" in preview and "MAX_SOURCE_EDGE = 20000" in preview
assert "new AtomicFile" in preview and "failWrite(output)" in preview
assert "ProjectTaskPhotoPreview.prune(" in main
assert "project-task-previews" not in backup
assert "ic_project_add_photo" in thumb
assert ET.parse(root / "app/src/main/res/drawable/ic_project_add_photo.xml").getroot().tag=="vector"

save = main.split("void onSaveInstanceState(",1)[1].split("void onActivityResult",1)[0]
restore = main.split("private void restorePendingProjectPhoto(",1)[1].split(
    "private void saveProjectTaskPhoto(",1)[0]
for key in ("pending_project_photo_task_id","pending_project_photo_slot",
            "pending_project_photo_camera_filename"):
    assert key in save and key in restore
assert "restorePendingProjectPhoto(savedState);" in main
assert "slot<1||slot>2" in restore and "filename.matches(" in restore
assert ".storage.files" in restore and "pendingProjectTaskFocusId=taskId" in restore
assert main.count("Nie odnaleziono czynności zdjęcia. Spróbuj ponownie.")==2
assert re.search(r"if\(!expanded\) \{\s+projectTime\.setMaxLines\(1\);", cards)
assert "ProjectStore.setTaskThumbnail(" in main

# Ekran podglądu nie ma akcji START/STOP, obsługuje gesty i świadome usunięcie.
for marker in (
    "Theme_Black_NoTitleBar_Fullscreen",
    "ScaleGestureDetector",
    "MotionEvent.ACTION_POINTER_DOWN",
    "MotionEvent.ACTION_MOVE",
    "MotionEvent.ACTION_UP",
    "Math.abs(dx)>threshold",
    "switcher.accept(dx<0?1:-1)",
    "actions.replace(slot)",
    "actions.remove(slot)",
    'button(activity,"Zamknij",0)',
    "navigation.addView(previous)",
    "navigation.addView(next)",
    "bar.addView(close)",
    "dp(activity,52)",
    "getSystemWindowInsetBottom",
    "previous.setEnabled(index[0]>0",
    "next.setEnabled(index[0]<1",
    "(count==1?1:index[0]+1)",
):
    assert marker in viewer, marker
assert "startWork(" not in viewer
assert "completeTask(" not in viewer

# Już istniejąca baza zdjęć jest podłączona do ZIP i modelu PC.
for marker in ('task_thumbnail_1_base64','task_thumbnail_2_base64'):
    assert marker in project and marker in backup and marker in desktop, marker
assert "static void setTaskThumbnail(" in project
assert "desktopProjectTaskThumbnailButton(task,1)" in desktop
assert "desktopProjectTaskThumbnailButton(task,2)" in desktop
assert "showDesktopProjectTaskPhoto(task,slot)" in desktop
assert "zoom[0]*1.25" in desktop
assert "JOptionPane.showConfirmDialog(dialog," in desktop
assert "chooseDesktopProjectTaskThumbnail(task,slot)" in desktop
print("PASS: Projekty — dwa zdjęcia, podgląd, gesty, aparat/galeria, Desktop i czas bez regresji")

# Exercise the exact SQL with a restored history and no local recent-task preference.
query_body=project.split("static long lastWorkedTask(",1)[1].split("static Stats stats(",1)[0]
parts=re.findall(r'"([^"]*)"',query_body)
query=parts[0]+parts[1]+"?,?"+parts[2]+parts[3]
assert "ProjectStore.lastWorkedTask(db.getReadableDatabase(),projectId)" in main
db=sqlite3.connect(":memory:")
db.executescript("""
CREATE TABLE tasks(id INTEGER PRIMARY KEY,project_id INTEGER);
CREATE TABLE project_task_work_sessions(id INTEGER PRIMARY KEY,task_id INTEGER,started_at INTEGER);
INSERT INTO tasks VALUES(1,10),(2,11),(3,99);
INSERT INTO project_task_work_sessions VALUES(1,1,100),(2,2,200),(3,3,300),(4,9,400);
""")
assert db.execute(query,(10,11)).fetchone()==(2,)
assert db.execute(query,(98,100)).fetchone() is None
print("PASS: powrót ze zdjęciem, osobny podgląd, pasek i ostatnia czynność z historii")

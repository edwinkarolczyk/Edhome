"""Run Android's actual eligibility query against a project tree, plus verify mutation wiring."""
import json
import re
import sqlite3
from pathlib import Path

root = Path(__file__).resolve().parents[1]
src = root / "app/src/main/java/com/edwinkarolczyk/edhome"
rule = (src / "ProjectAutoClose.java").read_text()
store = (src / "ProjectStore.java").read_text()
activity = (src / "MainActivity.java").read_text()
decl = rule.split("String STATE_SQL =", 1)[1].split(";", 1)[0]
sql = "".join(json.loads(s) for s in re.findall(r'"[^"\n]*"', decl))

db = sqlite3.connect(":memory:")
db.executescript("""
CREATE TABLE projects(id INTEGER PRIMARY KEY,parent_id INTEGER,status TEXT);
CREATE TABLE tasks(id INTEGER PRIMARY KEY,project_id INTEGER,done INTEGER);
CREATE TABLE project_costs(id INTEGER PRIMARY KEY,project_id INTEGER,status TEXT);
CREATE TABLE project_task_work_sessions(task_id INTEGER,ended_at INTEGER);
INSERT INTO projects VALUES(1,NULL,'active'),(2,1,'active'),(3,2,'paused'),
    (4,NULL,'active'),(5,NULL,'active');
INSERT INTO tasks VALUES(10,1,1),(11,3,1),(12,2,0),(13,5,0);
INSERT INTO project_costs VALUES(20,3,'planned'),(21,3,'bought'),(22,3,'paid');
INSERT INTO project_task_work_sessions VALUES(11,NULL),(10,100);
""")
state = lambda id: db.execute(sql, (id, id)).fetchone()
assert state(1) == (1, 1, 1, 2, 1)
assert state(3) == (1, 0, 1, 0, 1)
assert state(4) == (0, 0, 0, 0, 0), "empty project is not work complete"
assert state(5) == (1, 1, 0, 0, 0), "unfinished project stays open"
db.execute("UPDATE tasks SET done=1 WHERE id=12")
assert state(1) == (1, 0, 1, 2, 1), "100% tasks alone does not close parent"
db.execute("UPDATE project_costs SET status='bought' WHERE id=20")
assert state(3) == (1, 0, 0, 0, 1), "bought/paid do not block, timer still does"
db.execute("UPDATE project_task_work_sessions SET ended_at=220 WHERE task_id=11")
assert state(3) == (1, 0, 0, 0, 0)
assert state(2) == (1, 0, 0, 1, 0), "paused grandchild still blocks"
db.execute("UPDATE projects SET status='done' WHERE id=3")
assert state(2) == (1, 0, 0, 0, 0)
db.execute("UPDATE projects SET status='done' WHERE id=2")
assert state(1) == (1, 0, 0, 0, 0)
db.execute("UPDATE projects SET parent_id=3 WHERE id=1")
assert state(1) == (1, 0, 0, 0, 0), "malformed cyclic tree does not hang"

assert 'worksComplete&&plannedPurchases==0&&openSubprojects==0&&!runningTimer' in rule
assert '"active".equals(project.status)&&state(db,id).ready()' in rule
assert "id=project.parentId;" in rule
assert 'void reconcileExisting' in rule and 'db.beginTransaction()' in rule
assert 'if(BetaUpdater.isBeta()&&next==null&&!cursor.isNull(6))' in activity
assert 'ProjectAutoClose.reconcileExisting(db.getWritableDatabase());' in activity
assert 'projectClosingHint(project,closing)' in activity
assert 'Long projectId=BetaUpdater.isBeta()?costProjectId(db,id):null;' in store
assert 'if(!"planned".equals(status))ProjectAutoClose.reconcileFrom(db,projectId);' in store
assert 'ProjectStore.deleteCost(db.getWritableDatabase(),id);' in activity
assert 'ProjectStore.setStatus(database,project.id,"active");' in activity
print("Project automatic closure: real SQLite states, blockers, and mutation wiring PASS")

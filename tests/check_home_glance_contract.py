#!/usr/bin/env python3
"""Home glance stays in the root, shares the real lists, and never modifies data."""
from pathlib import Path

src=Path("app/src/main/java/com/edwinkarolczyk/edhome/MainActivity.java").read_text()
render=src.split("private void render() {",1)[1].split('applySemanticTextTree(root);',1)[0]
assert 'BetaUpdater.isBeta()&&unlocked' in render
assert '"home".equals(screen)&&!homeEditMode' in render
assert 'getBoolean(HOME_GLANCE_ENABLED,true)' in render
assert '||!homeGlanceCards.isEmpty()' in render
assert 'root.addView(scroll, scrollParams);' in render
settings=src.split("private void homeGlanceSettings()",1)[1].split("private void home()",1)[0]
assert '"Pokaż dolny pasek",HOME_GLANCE_ENABLED,true,null' in settings
assert 'putString(HOME_GLANCE_ORDER,String.join(",",cards))' in settings
assert 'root.addView(dock,new LinearLayout.LayoutParams(-1,-2))' in settings
assert 'getWritableDatabase' not in settings
assert 'ProjectStore.mainTaskClause(data,"tasks")' in settings
assert 'tasksFilter=key' in settings and 'navigateTo("tasks",false)' in settings
assert "AND due_date>=?" in settings and 'Wystaw' in Path(
    "app/src/main/java/com/edwinkarolczyk/edhome/HomeGlanceCards.java").read_text()
timer=src.split("private void scheduleHomeGlanceRotation()",1)[1].split(
    "private void openHomeGlanceSettings()",1)[0]
assert 'getBoolean(HOME_GLANCE_AUTO,false)' in timer
assert "isTouchExplorationEnabled()" in timer and "postDelayed(homeGlanceTick,8000L)" in timer
assert "homeGlanceResumed=false;\n        stopHomeGlanceRotation();" in src
print("Home glance integration contract: PASS")

"""Guard the opt-in look, exact design palette, navigation, and preserved actions."""
from pathlib import Path
root=Path(__file__).resolve().parents[1]
a=root/"app/src/main/java/com/edwinkarolczyk/edhome"
d=root/"desktop/src/main/java/com/edhome/desktop"
skin=(a/"UiSkin.java").read_text(encoding="utf-8")
main=(a/"MainActivity.java").read_text(encoding="utf-8")
desktop=(d/"EdhomeDesktop.java").read_text(encoding="utf-8")
deskskin=(d/"DesktopGraphite.java").read_text(encoding="utf-8")
colors=("10161C","1A232C","F4F7FA","7DDFC4","B2BEC9","344351","2B3946","F4BF64","17342F")
assert all(color in skin and color in deskskin for color in colors)
assert 'GRAPHITE = "Grafitowy · Mięta"' in skin
assert "PASTEL, GLASS, WMM, TRAINER, GRAPHITE" in skin
assert ".putString(\"theme\",UiSkin.PASTEL)" in (a/"EdhomeApplication.java").read_text(encoding="utf-8")
assert 'PREFS.getBoolean(DESKTOP_GRAPHITE_PREF,false)' in desktop
assert "configureDesktopAppearance();" in desktop
assert 'if(skin.graphite()) {\n            renderGraphiteProject(project);' in main
body=main.split("private void renderGraphiteProject(",1)[1].split("private void bindGraphiteProjectNumbers",1)[0]
assert body.index("POSTĘP PROJEKTU")<body.index("BUDŻET PROJEKTU")<body.index("Czynności\",\"Podprojekty\",\"Koszty")
assert "100.0*stats.doneTasks/stats.tasks" in body
assert "pendingProjectTaskFocusId>0L?0:" in body
assert "labor.elapsedMillis/60000L" in main and "projectTimeText(stats.remainingMinutes())" in body
assert "renderProjectTasks(project)" in body and "renderProjectCosts(id)" in body
assert "Import CSV" in body and "chooseProjectPlanSource(id)" in body
assert "graphiteProjectDock!=null)root.addView(graphiteProjectDock)" in main
menu=main.split("private void showGraphiteProjectMenu",1)[1].split("private void showGraphiteProjectSearch",1)[0]
assert all(x in menu for x in ("shareProjectReport","showProjectStatusDialog","editProject","showProjectPlanSuggestions","showProjectTaskSortPicker"))
assert 'costsSelected=selected==2' in body and '+ Dodaj koszt' in body
assert 'showProjectCostDialog(id)' in body
cost=main.split("private void renderCompactGraphiteCost(",1)[1].split("private void showProjectPlanSuggestions",1)[0]
assert 'if(skin.graphite()) {\n                    renderCompactGraphiteCost(' in cost
assert all(x in cost for x in ('MoneyRules.format(total)','MoneyRules.format(price)',
    'changeProjectCostQuantity(id,-1000L)','editProjectCostQuantity(id,qty,unit)',
    'changeProjectCostQuantity(id,1000L)','action.setMinHeight(dp(48))',
    'setSingleChoiceItems(actions,selected','Pokaż notatkę','setTitle("Usunąć pozycję?")'))
assert cost.index('setPositiveButton("Usuń"') < cost.index('ProjectStore.deleteCost(')
# Szczegóły projektu używają klikalnego wskaźnika PC tak jak pozostałe ekrany.
assert body.index("appTitleWithConnection();") < body.index("graphiteLine(body);")
assert '"●  GRAFITOWY"' not in body and '"●  CZARNO-BIAŁY"' not in body
assert "this::goHome" in body and "()->projectBack(project)" in body
fonts=root/"shared/src/main/resources/fonts"
assert all((fonts/(name+".ttf")).read_bytes()[:4]==b"\x00\x01\x00\x00" for name in ("inter_regular","inter_bold"))
assert "SIL OPEN FONT LICENSE" in (fonts/"inter_OFL.txt").read_text(encoding="utf-8")
def luminance(rgb):
    channels=[int(rgb[i:i+2],16)/255 for i in (0,2,4)]
    converted=[c/12.92 if c<=0.04045 else ((c+0.055)/1.055)**2.4 for c in channels]
    return sum(c*k for c,k in zip(converted,(0.2126,0.7152,0.0722)))
for fg in ("F4F7FA","B2BEC9","7DDFC4","F4BF64"):
    assert (luminance(fg)+0.05)/(luminance("1A232C")+0.05)>=4.5
mono=skin.split("if (MONOCHROME.equals(requested))",1)[1].split("if (GLASS",1)[0]
levels=__import__("re").findall(r'"#([0-9A-F]{6})"',mono)
assert levels==["000000","141414","FFFFFF","ADADAD","FFFFFF","000000",
                "191919","141414","3A3A3A","202020","000000"]
assert "GRAPHITE.equals(name) || monochrome()" in skin
for bg,fg in (("000000","FFFFFF"),("141414","ADADAD"),("FFFFFF","000000")):
    hi,lo=sorted([luminance(bg),luminance(fg)],reverse=True)
    assert (hi+0.05)/(lo+0.05)>=4.5
assert "matrix.setSaturation(0f)" in main
assert main.count("if(skin.monochrome())graphic.setColorFilter(monochromeArtworkFilter());")==2
assert "if(skin.monochrome())drawable.setColorFilter(monochromeArtworkFilter());" in main
assert "skin.projectPlanned()" in body
assert '"Obecny wygląd","Grafitowy · Mięta","Czarno-biały"' in desktop
assert 'PREFS.get(DESKTOP_THEME_PREF,fallback)' in desktop
assert 'PREFS.put(DESKTOP_THEME_PREF,wanted)' in desktop
assert 'DesktopGraphite.install(mono)' in desktop
assert 'MONO_BG=Color.BLACK' in deskskin and 'MONO_INK=Color.WHITE' in deskskin
print("Graphite palette, contrast, optional theme and project layout contract: PASS")

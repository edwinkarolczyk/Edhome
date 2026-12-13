#!/usr/bin/env python3
"""Exercise the shared importer and guard explicit, atomic writes in both UI entry points."""
from pathlib import Path
import subprocess
import tempfile

root=Path(__file__).resolve().parents[1]
android=(root/"app/src/main/java/com/edwinkarolczyk/edhome/MainActivity.java").read_text(encoding="utf-8")
android_ui=(root/"app/src/main/java/com/edwinkarolczyk/edhome/ProjectPlanImportDialog.java").read_text(encoding="utf-8")
desktop=(root/"desktop/src/main/java/com/edhome/desktop/EdhomeDesktop.java").read_text(encoding="utf-8")
desktop_ui=(root/"desktop/src/main/java/com/edhome/desktop/DesktopProjectPlanDialog.java").read_text(encoding="utf-8")

for ui in (android_ui,desktop_ui):
    assert all(x in ui for x in ("Czynności","Zakupy","Anuluj","Dodaj do projektu","checkedSelection(rows)"))
    assert ui.count("commit.accept(")==1
for source in (android,desktop):
    assert "Import planu (CSV)" in source
android_commit=android.split("private void commitProjectPlan(",1)[1].split("private void projects()",1)[0]
assert android_commit.index("beginTransaction()")<android_commit.index("db.saveTask(")<android_commit.index("setTransactionSuccessful()")
assert android_commit.index('row.price(),"planned"')<android_commit.index("setTransactionSuccessful()")
assert "finally { database.endTransaction(); }" in android_commit
desktop_commit=desktop.split("private void commitDesktopProjectPlan(",1)[1].split("private void pasteDesktopProjectTasks",1)[0]
assert desktop_commit.index("snapshot.deepCopy()")<desktop_commit.index('cost.addProperty("status","planned")')<desktop_commit.index("saveCache(working)")<desktop_commit.index("snapshot=working")

with tempfile.TemporaryDirectory() as tmp:
    smoke=Path(tmp)/"ImportSmoke.java"
    smoke.write_text(r'''
import com.edhome.shared.ProjectPlanImport;
import java.io.*;
import java.util.*;

class ImportSmoke {
    static void check(boolean yes) {if(!yes)throw new AssertionError();}
    static void rejects(Runnable attempt) {
        try {attempt.run();}catch(IllegalArgumentException expected){return;}
        throw new AssertionError("Expected validation failure");
    }
    public static void main(String[] args) throws Exception {
        try(var input=new FileInputStream(args[0])){
            var example=ProjectPlanImport.load(input);
            check(example.size()==4 && example.get(0).task && example.get(0).minutes()==30);
            check(example.get(1).date().equals("2026-12-20"));
            check(example.get(2).amount()==5250 && example.get(2).quantity()==7500);
            check(!example.get(3).hasPrice() && example.get(3).note().startsWith("Cena do ustalenia"));
        }
        var rows=ProjectPlanImport.parse("\ufeff"+ProjectPlanImport.HEADER+"\r\n"
            +"czynność;ŁÓDŹ;2026-02-29;10;;;;\r\n"
            +"czynność;lodz;;30;;;;\r\n"
            +"zakup;\"Profil; 2\"\"\";;;0,5;m;0,01;\"uwaga\r\nw drugiej linii\"\r\n");
        check(rows.get(0).error()!=null && !rows.get(0).selected);
        check(rows.get(2).name().equals("Profil; 2\"") && rows.get(2).amount()==1);
        check(rows.get(2).note().contains("\nw drugiej"));
        ProjectPlanImport.flagDuplicates(rows,Set.of("lodz"),Set.of(),true);
        check(rows.get(1).duplicate && !rows.get(1).selected);
        check(ProjectPlanImport.checkedSelection(rows).size()==1);
        rows.get(1).selected=true; // Explicit override of the preview warning.
        check(ProjectPlanImport.checkedSelection(rows).size()==2);
        rows.get(0).selected=true;
        rejects(()->ProjectPlanImport.checkedSelection(rows));
        rows.get(0).fields[2]="2026-02-28";
        rows.get(0).fields[3]="20";
        check(ProjectPlanImport.checkedSelection(rows).size()==3);
        rejects(()->ProjectPlanImport.parse("Nazwa,cena\nXYZ,100"));
        rejects(()->ProjectPlanImport.parse(ProjectPlanImport.HEADER+"\nzakup;\"otwarte"));
        rejects(()->ProjectPlanImport.parse(ProjectPlanImport.HEADER+"\n"+"zakup;Test;;;;;;\n".repeat(201)));
        rejects(()->{try {ProjectPlanImport.load(new ByteArrayInputStream(new byte[262145]));}
            catch(IOException unexpected){throw new AssertionError(unexpected);}});
        rejects(()->{try {ProjectPlanImport.load(new ByteArrayInputStream(new byte[]{(byte)0xff}));}
            catch(IOException unexpected){throw new AssertionError(unexpected);}});
    }
}
''',encoding="utf-8")
    source=root/"shared/src/main/java/com/edhome/shared/ProjectPlanImport.java"
    subprocess.run(["javac","-encoding","UTF-8","-d",tmp,str(source),str(smoke)],check=True)
    subprocess.run(["java","-cp",tmp,"ImportSmoke",str(root/"docs/examples/EDHOME-plan-przyklad.csv")],check=True)
print("Project plan CSV, validation, explicit save and atomic append: PASS")

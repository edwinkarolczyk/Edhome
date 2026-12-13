"""Verify text pasted from chat, file guidance, and the shared review gate."""
from pathlib import Path
import tempfile
import subprocess

root=Path(__file__).resolve().parents[1]
a=root/"app/src/main/java/com/edwinkarolczyk/edhome"
main=(a/"MainActivity.java").read_text(encoding="utf-8")
assert all(label in main for label in ("Wybierz plik CSV","Wklej tekst CSV","Skopiuj wzór CSV","Pokaż podgląd"))
assert "chooseProjectPlanSource(project.id)" in main and "chooseProjectPlanSource(id)" in main
paste=main.split("private void showProjectPlanPaste(",1)[1].split("private int inkForProjectPaste",1)[0]
assert paste.index("paste.setOnClickListener") < paste.index(".getPrimaryClip()")
assert "ProjectPlanText.pasted(" in paste and "showProjectPlanPreview(projectId,rows)" in paste
file=main.split("private void viewProjectPlan(",1)[1].split("private void showProjectPlanPreview",1)[0]
assert "ProjectPlanText.file(input)" in file and "showProjectPlanPreview(projectId,rows)" in file
assert "commitProjectPlan" not in file and "commitProjectPlan" not in paste

with tempfile.TemporaryDirectory() as tmp:
    smoke=Path(tmp)/"CheckPlanText.java"
    smoke.write_text(r'''
package com.edwinkarolczyk.edhome;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

class CheckPlanText {
    static void check(boolean value) {
        if(!value)throw new AssertionError();
    }
    static void invalid(byte[] bytes,String message) throws Exception {
        try {
            ProjectPlanText.file(new ByteArrayInputStream(bytes));
            throw new AssertionError("Expected "+message);
        } catch(IllegalArgumentException expected) {check(expected.getMessage().contains(message));}
    }
    public static void main(String[] args) throws Exception {
        var plain=ProjectPlanText.pasted(ProjectPlanText.EXAMPLE);
        var fenced=ProjectPlanText.pasted("```csv\r\n"+ProjectPlanText.EXAMPLE+"```\r\n");
        var raw=ProjectPlanText.file(new ByteArrayInputStream(ProjectPlanText.EXAMPLE.getBytes(StandardCharsets.UTF_8)));
        check(plain.size()==2&&fenced.size()==2&&raw.size()==2);
        check(fenced.get(0).minutes()==30&&fenced.get(1).amount()==1500L);
        check(ProjectPlanText.tooLong("ą".repeat(131073)));
        check(!ProjectPlanText.tooLong("ą".repeat(131072)));
        try { ProjectPlanText.pasted("ą".repeat(131073)); throw new AssertionError("Limit"); }
        catch(IllegalArgumentException expected) { check(expected.getMessage().contains("256 KB")); }
        invalid(new byte[]{(byte)0xff,(byte)0xd8,0,0},"zdjęcie");
        invalid(new byte[]{(byte)0x89,'P','N','G'},"zdjęcie");
        invalid(new byte[]{'%','P','D','F'},"PDF");
        invalid(new byte[]{'P','K',3,4},"Zapisz arkusz");
        invalid(new byte[262145],"256 KB");
    }
}
''',encoding="utf-8")
    project=root/"shared/src/main/java/com/edhome/shared/ProjectPlanImport.java"
    subprocess.run(["javac","-encoding","UTF-8","-d",tmp,str(project),str(a/"ProjectPlanText.java"),str(smoke)],check=True)
    subprocess.run(["java","-cp",tmp,"com.edwinkarolczyk.edhome.CheckPlanText"],check=True)
print("Project plan clipboard, format detection, byte limit and preview path: PASS")

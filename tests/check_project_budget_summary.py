#!/usr/bin/env python3
"""Exercise shared budget math and guard both project detail entry points."""
from pathlib import Path
import subprocess
import tempfile

root = Path(__file__).resolve().parents[1]
android = (root / "app/src/main/java/com/edwinkarolczyk/edhome/MainActivity.java").read_text(encoding="utf-8")
store = (root / "app/src/main/java/com/edwinkarolczyk/edhome/ProjectStore.java").read_text(encoding="utf-8")
desktop = (root / "desktop/src/main/java/com/edhome/desktop/EdhomeDesktop.java").read_text(encoding="utf-8")
detail = android.split("private void projects()", 1)[1].split("private void bindProjectLaborSummary", 1)[0]
assert detail.index("Budżet i koszty") < detail.index("Postęp:") < detail.index("renderProjectCosts(project.id)")
assert "project.budgetGrosz,stats.spentCostGrosz,labor,stats.plannedPurchasesGrosz" in detail
stats = store.split("static Stats stats(", 1)[1].split("static List<TaskItem>", 1)[0]
assert "descendantIds(db,projectId)" in stats and 'else if("planned".equals(c.getString(2)))' in stats
assert "budgetCard,BorderLayout.CENTER" in desktop and "expenses[1],labor,expenses[2]" in desktop
assert "desktopProjectDescendsFrom(owner,projectId)" in desktop
assert desktop.count("refreshBudgetExpenses.run();") == 2

with tempfile.TemporaryDirectory() as tmp:
    smoke = Path(tmp) / "BudgetSmoke.java"
    smoke.write_text(r'''
import com.edhome.shared.ProjectBudgetSummary;

class BudgetSmoke {
    static void check(boolean value) {
        if (!value) throw new AssertionError();
    }
    public static void main(String[] args) {
        var cents = new ProjectBudgetSummary(20000L, 5000, 9000, 7500);
        check(cents.currentTotal == 14000 && cents.withPlannedPurchases == 21500);
        check(cents.remainingNow == 6000 && cents.remainingWithPurchases == -1500);
        check(cents.lines(Long::toString)[7].endsWith(": 1500"));
        var actualOver = new ProjectBudgetSummary(0L, 499, 0, 0);
        check(actualOver.remainingNow == -499 && actualOver.remainingWithPurchases == -499);
        var exact = new ProjectBudgetSummary(100L, 40, 60, 0);
        check(exact.remainingWithPurchases == 0);
        var noLimit = new ProjectBudgetSummary(null, 300, 700, 500);
        check(noLimit.remainingNow == null && noLimit.remainingWithPurchases == null);
        check(noLimit.currentTotal == 1000 && noLimit.withPlannedPurchases == 1500);
        check(noLimit.lines(Long::toString)[5].isEmpty());
        try {
            new ProjectBudgetSummary(null, Long.MAX_VALUE, 1, 0);
            throw new AssertionError("overflow");
        } catch (ArithmeticException expected) {}
    }
}
''', encoding="utf-8")
    source = root / "shared/src/main/java/com/edhome/shared/ProjectBudgetSummary.java"
    subprocess.run(["javac", "-encoding", "UTF-8", "-d", tmp, str(source), str(smoke)], check=True)
    subprocess.run(["java", "-cp", tmp, "BudgetSmoke"], check=True)

print("Project budget math and both entry points: PASS")

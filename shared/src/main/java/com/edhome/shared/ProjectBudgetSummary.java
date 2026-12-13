package com.edhome.shared;

/** Project budget amounts in grosze. The forecast adds planned purchases, not future labor. */
public final class ProjectBudgetSummary {
    public final Long budget;
    public final long materials, labor, plannedPurchases, currentTotal, withPlannedPurchases;
    public final Long remainingNow, remainingWithPurchases;

    public ProjectBudgetSummary(Long budget, long materials, long labor, long plannedPurchases) {
        if ((budget != null && budget < 0) || materials < 0 || labor < 0 || plannedPurchases < 0)
            throw new IllegalArgumentException("Ujemna kwota w budżecie projektu.");
        this.budget = budget;
        this.materials = materials;
        this.labor = labor;
        this.plannedPurchases = plannedPurchases;
        currentTotal = Math.addExact(materials, labor);
        withPlannedPurchases = Math.addExact(currentTotal, plannedPurchases);
        remainingNow = budget == null ? null : budget - currentTotal;
        remainingWithPurchases = budget == null ? null : budget - withPlannedPurchases;
    }

    /** All arithmetic is shared; clients supply their own currency formatter. */
    public String[] lines(java.util.function.LongFunction<String> money) {
        return new String[] {
            budget == null ? "Budżet projektu: nie ustawiono" : "Budżet projektu: " + money.apply(budget),
            "Koszt dotąd: " + money.apply(currentTotal),
            "Materiały kupione / zapłacone: " + money.apply(materials),
            "Robocizna z licznika: " + money.apply(labor),
            "Zakupy planowane: " + money.apply(plannedPurchases),
            balance(remainingNow, "Zostało w budżecie: ", "Przekroczono budżet o: ", money),
            "Po planowanych zakupach: " + money.apply(withPlannedPurchases),
            balance(remainingWithPurchases, "Po zakupach zostanie: ", "Po zakupach zabraknie: ", money)
        };
    }

    private static String balance(Long value, String positive, String negative,
            java.util.function.LongFunction<String> money) {
        return value == null ? "" : value < 0 ? negative + money.apply(-value)
            : positive + money.apply(value);
    }
}

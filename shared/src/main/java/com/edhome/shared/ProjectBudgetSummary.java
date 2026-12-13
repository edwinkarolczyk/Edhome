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

    public boolean hasBar() { return budget != null && budget > 0L; }
    public double usedFraction() { return fraction(currentTotal); }
    public double withPurchasesFraction() { return fraction(withPlannedPurchases); }

    private double fraction(long amount) {
        return !hasBar() ? 0.0 : Math.min(1.0, amount / (double)budget);
    }

    public String limitLine(java.util.function.LongFunction<String> money) {
        return budget == null ? "Budżet · Nie ustawiono limitu" : "Budżet · " + money.apply(budget);
    }

    public String currentLine(java.util.function.LongFunction<String> money) {
        return "Koszt dotąd: " + money.apply(currentTotal);
    }

    public String currentBalanceLine(java.util.function.LongFunction<String> money) {
        return balance(remainingNow, "Zostało: ", "Przekroczono o: ", money);
    }

    public String plannedBalanceLine(java.util.function.LongFunction<String> money) {
        return balance(remainingWithPurchases, "Po zakupach zostanie: ", "Po zakupach zabraknie: ", money);
    }

    public String plannedLine(java.util.function.LongFunction<String> money) {
        return "Zakupy planowane: " + money.apply(plannedPurchases);
    }

    public String breakdown(java.util.function.LongFunction<String> money) {
        return "Materiały kupione / zapłacone: " + money.apply(materials) + "\n"
            + "Robocizna z licznika: " + money.apply(labor) + "\n"
            + "Razem po planowanych zakupach: " + money.apply(withPlannedPurchases);
    }

    public static final String FORECAST_NOTE = "Szacunek nie obejmuje przyszłej robocizny.";

    private static String balance(Long value, String positive, String negative,
            java.util.function.LongFunction<String> money) {
        return value == null ? "" : value < 0 ? negative + money.apply(-value)
            : positive + money.apply(value);
    }
}

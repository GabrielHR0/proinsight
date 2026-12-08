package com.prosup.proinsight.domain.enums;

public enum BillingCycle {
    MONTHLY(30, "Mensal"),
    QUARTERLY(90, "Trimestral"),
    SEMIANNUAL(180, "Semestral"),
    ANNUAL(365, "Anual");

    private final int days;
    private final String description;

    BillingCycle(int days, String description) {
        this.days = days;
        this.description = description;
    }

    public int getDays() {
        return days;
    }

    public String getDescription() {
        return description;
    }
}

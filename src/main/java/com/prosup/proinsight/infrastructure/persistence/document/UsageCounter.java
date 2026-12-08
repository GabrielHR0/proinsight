package com.prosup.proinsight.infrastructure.persistence.document;

import java.time.LocalDate;

public class UsageCounter {

    private LocalDate periodStart;
    private long used;

    public UsageCounter() {
    }

    public UsageCounter(LocalDate periodStart, long used) {
        this.periodStart = periodStart;
        this.used = used;
    }

    public LocalDate getPeriodStart() {
        return periodStart;
    }

    public void setPeriodStart(LocalDate periodStart) {
        this.periodStart = periodStart;
    }

    public long getUsed() {
        return used;
    }

    public void setUsed(long used) {
        this.used = used;
    }

    /**
     * Verifica e reseta o contador se a data de referência pertencer a um novo ciclo mensal.
     * @param referenceDate data de referência (ex: LocalDate.now())
     * @return true se o contador foi resetado, false caso contrário
     */
    public boolean checkAndResetPeriod(LocalDate referenceDate) {
        if (referenceDate == null) {
            return false;
        }
        if (this.periodStart == null) {
            this.periodStart = referenceDate.withDayOfMonth(1);
            return false;
        }
        if (referenceDate.getYear() > this.periodStart.getYear()
                || (referenceDate.getYear() == this.periodStart.getYear()
                && referenceDate.getMonthValue() > this.periodStart.getMonthValue())) {
            this.periodStart = referenceDate.withDayOfMonth(1);
            this.used = 0L;
            return true;
        }
        return false;
    }

    public void increment() {
        this.used++;
    }

    public void increment(long amount) {
        this.used += amount;
    }
}

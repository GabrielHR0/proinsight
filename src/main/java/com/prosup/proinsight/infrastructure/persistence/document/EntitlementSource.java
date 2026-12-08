package com.prosup.proinsight.infrastructure.persistence.document;

public enum EntitlementSource {

    PLAN(0), ADDON(1), OVERRIDE(2), TRIAL(3);

    EntitlementSource(int value) {
        this.value = value;
    }

    private final int value;

    public int getValue() {
        return value;
    }
}

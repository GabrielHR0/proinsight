package com.prosup.proinsight.infrastructure.persistence.document;

public enum TenantType {

    ACADEMIA(0),
    PERSONAL_AUTONOMO(1);

    private final int value;

    TenantType(int value) {
        this.value = value;
    }

    public int getValue() {
        return value;
    }
}

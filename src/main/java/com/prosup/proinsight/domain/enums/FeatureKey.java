package com.prosup.proinsight.domain.enums;

public enum FeatureKey {
    CLIENTES("clientes", "Limite de clientes ativos cadastrados"),
    AVALIACOES_MES("avaliacoes_mes", "Limite mensal de avaliações físicas"),
    SEATS("seats", "Limite de profissionais e avaliadores na equipe do tenant");

    private final String key;
    private final String description;

    FeatureKey(String key, String description) {
        this.key = key;
        this.description = description;
    }

    public String getKey() {
        return key;
    }

    public String getDescription() {
        return description;
    }

    public static FeatureKey fromKey(String key) {
        if (key == null) return null;
        for (FeatureKey f : values()) {
            if (f.key.equalsIgnoreCase(key) || f.name().equalsIgnoreCase(key)) {
                return f;
            }
        }
        return null;
    }
}

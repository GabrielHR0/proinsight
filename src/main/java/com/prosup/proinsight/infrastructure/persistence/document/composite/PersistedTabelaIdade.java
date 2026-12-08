package com.prosup.proinsight.infrastructure.persistence.document.composite;

import org.springframework.data.annotation.TypeAlias;

import java.util.Objects;

@TypeAlias("persistedTabelaIdade")
public class PersistedTabelaIdade extends PersistedComposite {

    private Integer idadeMin;
    private Integer idadeMax;

    public PersistedTabelaIdade() {}

    public PersistedTabelaIdade(Integer idadeMin, Integer idadeMax) {
        this.idadeMin = idadeMin;
        this.idadeMax = idadeMax;
    }

    public Integer getIdadeMin() {
        return idadeMin;
    }

    public void setIdadeMin(Integer idadeMin) {
        this.idadeMin = idadeMin;
    }

    public Integer getIdadeMax() {
        return idadeMax;
    }

    public void setIdadeMax(Integer idadeMax) {
        this.idadeMax = idadeMax;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        if (!super.equals(o)) return false;
        PersistedTabelaIdade that = (PersistedTabelaIdade) o;
        return Objects.equals(idadeMin, that.idadeMin) && Objects.equals(idadeMax, that.idadeMax);
    }

    @Override
    public int hashCode() {
        return Objects.hash(super.hashCode(), idadeMin, idadeMax);
    }
}

package com.prosup.proinsight.infrastructure.persistence.document.composite;

import com.prosup.proinsight.domain.enums.TipoLimite;
import org.springframework.data.annotation.TypeAlias;

import java.util.Objects;

@TypeAlias("persistedNivelVo2Max")
public class PersistedNivelVo2Max extends PersistedLeaf {

    private String classificacao;
    private Double min;
    private Double max;
    private TipoLimite tipoMin;
    private TipoLimite tipoMax;

    public PersistedNivelVo2Max() {}

    public PersistedNivelVo2Max(String classificacao, Double min, Double max) {
        this(classificacao, min, max, null, null);
    }

    public PersistedNivelVo2Max(String classificacao, Double min, Double max, TipoLimite tipoMin, TipoLimite tipoMax) {
        this.classificacao = classificacao;
        this.min = min;
        this.max = max;
        this.tipoMin = tipoMin;
        this.tipoMax = tipoMax;
    }

    public String getClassificacao() {
        return classificacao;
    }

    public void setClassificacao(String classificacao) {
        this.classificacao = classificacao;
    }

    public Double getMin() {
        return min;
    }

    public void setMin(Double min) {
        this.min = min;
    }

    public Double getMax() {
        return max;
    }

    public void setMax(Double max) {
        this.max = max;
    }

    public TipoLimite getTipoMin() {
        return tipoMin;
    }

    public void setTipoMin(TipoLimite tipoMin) {
        this.tipoMin = tipoMin;
    }

    public TipoLimite getTipoMax() {
        return tipoMax;
    }

    public void setTipoMax(TipoLimite tipoMax) {
        this.tipoMax = tipoMax;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        PersistedNivelVo2Max that = (PersistedNivelVo2Max) o;
        return Objects.equals(classificacao, that.classificacao)
                && Objects.equals(min, that.min)
                && Objects.equals(max, that.max)
                && tipoMin == that.tipoMin
                && tipoMax == that.tipoMax;
    }

    @Override
    public int hashCode() {
        return Objects.hash(classificacao, min, max, tipoMin, tipoMax);
    }
}

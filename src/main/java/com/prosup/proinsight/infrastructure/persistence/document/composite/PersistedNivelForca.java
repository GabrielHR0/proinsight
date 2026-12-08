package com.prosup.proinsight.infrastructure.persistence.document.composite;

import com.prosup.proinsight.domain.enums.TipoLimite;
import org.springframework.data.annotation.TypeAlias;

import java.util.Objects;

@TypeAlias("persistedNivelForca")
public class PersistedNivelForca extends PersistedLeaf {

    private String nome;
    private Integer nivel;
    private String classificacao;
    private Double min;
    private Double max;
    private TipoLimite tipoMin;
    private TipoLimite tipoMax;

    public PersistedNivelForca() {}

    public PersistedNivelForca(String classificacao, Double min, Double max) {
        this(classificacao, min, max, null, null);
    }

    public PersistedNivelForca(String classificacao, Double min, Double max, TipoLimite tipoMin, TipoLimite tipoMax) {
        this.classificacao = classificacao;
        this.min = min;
        this.max = max;
        this.tipoMin = tipoMin;
        this.tipoMax = tipoMax;
    }

    public PersistedNivelForca(String nome, Integer nivel, String classificacao, Double min, Double max, TipoLimite tipoMin, TipoLimite tipoMax) {
        this.nome = nome;
        this.nivel = nivel;
        this.classificacao = classificacao;
        this.min = min;
        this.max = max;
        this.tipoMin = tipoMin;
        this.tipoMax = tipoMax;
    }

    public String getNome() {
        return nome;
    }

    public void setNome(String nome) {
        this.nome = nome;
    }

    public Integer getNivel() {
        return nivel;
    }

    public void setNivel(Integer nivel) {
        this.nivel = nivel;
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
        PersistedNivelForca that = (PersistedNivelForca) o;
        return Objects.equals(nome, that.nome)
                && Objects.equals(nivel, that.nivel)
                && Objects.equals(classificacao, that.classificacao)
                && Objects.equals(min, that.min)
                && Objects.equals(max, that.max)
                && tipoMin == that.tipoMin
                && tipoMax == that.tipoMax;
    }

    @Override
    public int hashCode() {
        return Objects.hash(nome, nivel, classificacao, min, max, tipoMin, tipoMax);
    }
}

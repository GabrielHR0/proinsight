package com.prosup.proinsight.domain.model;

import com.prosup.proinsight.domain.enums.MedicaoTipo;
import com.prosup.proinsight.domain.model.teste.Teste;

import java.time.Instant;
import java.util.List;

public class MedicaoBioimpedancia extends Medicao<Teste> {

    private Double pesoKg;
    private Integer alturaCm;
    private Double percentualGordura;
    private Double massaMagraKg;
    private Double massaGordaKg;
    private Double aguaCorporalPercentual;
    private Double gorduraVisceral;
    private Double tmbKcal;
    private Integer idadeMetabolica;
    private String classificacaoBioimpedancia;

    public MedicaoBioimpedancia() {
    }

    public MedicaoBioimpedancia(MedicaoTipo tipo) {
        super(tipo);
    }

    public MedicaoBioimpedancia(MedicaoTipo tipo, Instant medidoEm, Instant createdAt, Instant updatedAt,
                                String observacoes, List<Teste> testes) {
        super(tipo, medidoEm, createdAt, updatedAt, observacoes, testes);
    }

    public Double getPesoKg() {
        return pesoKg;
    }

    public void setPesoKg(Double pesoKg) {
        this.pesoKg = pesoKg;
    }

    public Integer getAlturaCm() {
        return alturaCm;
    }

    public void setAlturaCm(Integer alturaCm) {
        this.alturaCm = alturaCm;
    }

    public Double getPercentualGordura() {
        return percentualGordura;
    }

    public void setPercentualGordura(Double percentualGordura) {
        this.percentualGordura = percentualGordura;
    }

    public Double getMassaMagraKg() {
        return massaMagraKg;
    }

    public void setMassaMagraKg(Double massaMagraKg) {
        this.massaMagraKg = massaMagraKg;
    }

    public Double getMassaGordaKg() {
        return massaGordaKg;
    }

    public void setMassaGordaKg(Double massaGordaKg) {
        this.massaGordaKg = massaGordaKg;
    }

    public Double getAguaCorporalPercentual() {
        return aguaCorporalPercentual;
    }

    public void setAguaCorporalPercentual(Double aguaCorporalPercentual) {
        this.aguaCorporalPercentual = aguaCorporalPercentual;
    }

    public Double getGorduraVisceral() {
        return gorduraVisceral;
    }

    public void setGorduraVisceral(Double gorduraVisceral) {
        this.gorduraVisceral = gorduraVisceral;
    }

    public Double getTmbKcal() {
        return tmbKcal;
    }

    public void setTmbKcal(Double tmbKcal) {
        this.tmbKcal = tmbKcal;
    }

    public Integer getIdadeMetabolica() {
        return idadeMetabolica;
    }

    public void setIdadeMetabolica(Integer idadeMetabolica) {
        this.idadeMetabolica = idadeMetabolica;
    }

    public String getClassificacaoBioimpedancia() {
        return classificacaoBioimpedancia;
    }

    public void setClassificacaoBioimpedancia(String classificacaoBioimpedancia) {
        this.classificacaoBioimpedancia = classificacaoBioimpedancia;
    }
}

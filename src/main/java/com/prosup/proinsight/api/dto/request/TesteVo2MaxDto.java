package com.prosup.proinsight.api.dto.request;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.prosup.proinsight.domain.enums.Protocolo;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

public class TesteVo2MaxDto {

    @NotNull(message = "protocolo é obrigatório")
    @JsonProperty("protocolo")
    private Protocolo protocolo;

    @NotNull(message = "resultado é obrigatório")
    @PositiveOrZero(message = "resultado deve ser maior ou igual a zero")
    @JsonProperty("resultado")
    private Double resultado;

    @Positive(message = "frequencia_cardiaca deve ser positiva")
    @JsonProperty("frequencia_cardiaca")
    private Integer frequenciaCardiaca;

    @Positive(message = "peso_kg deve ser positivo")
    @JsonProperty("peso_kg")
    private Double pesoKg;

    @PositiveOrZero(message = "inclinacao_percent deve ser maior ou igual a zero")
    @JsonProperty("inclinacao_percent")
    private Double inclinacaoPercent;

    public TesteVo2MaxDto() {}

    public TesteVo2MaxDto(Protocolo protocolo, Double resultado) {
        this.protocolo = protocolo;
        this.resultado = resultado;
    }

    public Protocolo getProtocolo() {
        return protocolo;
    }

    public void setProtocolo(Protocolo protocolo) {
        this.protocolo = protocolo;
    }

    public Double getResultado() {
        return resultado;
    }

    public void setResultado(Double resultado) {
        this.resultado = resultado;
    }

    public Integer getFrequenciaCardiaca() {
        return frequenciaCardiaca;
    }

    public void setFrequenciaCardiaca(Integer frequenciaCardiaca) {
        this.frequenciaCardiaca = frequenciaCardiaca;
    }

    public Double getPesoKg() {
        return pesoKg;
    }

    public void setPesoKg(Double pesoKg) {
        this.pesoKg = pesoKg;
    }

    public Double getInclinacaoPercent() {
        return inclinacaoPercent;
    }

    public void setInclinacaoPercent(Double inclinacaoPercent) {
        this.inclinacaoPercent = inclinacaoPercent;
    }
}

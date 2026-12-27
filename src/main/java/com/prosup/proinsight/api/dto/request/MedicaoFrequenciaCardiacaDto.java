package com.prosup.proinsight.api.dto.request;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

public class MedicaoFrequenciaCardiacaDto {

    @NotNull(message = "tempo_decorrido_segundos é obrigatório")
    @PositiveOrZero(message = "tempo_decorrido_segundos deve ser maior ou igual a zero")
    @JsonProperty("tempo_decorrido_segundos")
    private Integer tempoDecorridoSegundos;

    @NotNull(message = "fc_bpm é obrigatório")
    @Positive(message = "fc_bpm deve ser positivo")
    @JsonProperty("fc_bpm")
    private Integer fcBpm;

    public MedicaoFrequenciaCardiacaDto() {}

    public MedicaoFrequenciaCardiacaDto(Integer tempoDecorridoSegundos, Integer fcBpm) {
        this.tempoDecorridoSegundos = tempoDecorridoSegundos;
        this.fcBpm = fcBpm;
    }

    public Integer getTempoDecorridoSegundos() {
        return tempoDecorridoSegundos;
    }

    public void setTempoDecorridoSegundos(Integer tempoDecorridoSegundos) {
        this.tempoDecorridoSegundos = tempoDecorridoSegundos;
    }

    public Integer getFcBpm() {
        return fcBpm;
    }

    public void setFcBpm(Integer fcBpm) {
        this.fcBpm = fcBpm;
    }
}

package com.prosup.proinsight.api.dto.request;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public record AvaliacaoBioimpedanciaRequest(
    @NotBlank(message = "clienteId e obrigatorio")
    @JsonProperty("cliente_id")
    String clienteId,

    @JsonProperty("protocolo_id")
    String protocoloId,

    @NotBlank(message = "avaliadorId e obrigatorio")
    @JsonProperty("avaliador_id")
    String avaliadorId,

    @NotNull(message = "pesoKg e obrigatorio")
    @DecimalMin(value = "1.0", message = "pesoKg deve ser maior que zero")
    @JsonProperty("peso_kg")
    Double pesoKg,

    @NotNull(message = "alturaCm e obrigatorio")
    @Positive(message = "alturaCm deve ser positivo")
    @JsonProperty("altura_cm")
    Integer alturaCm,

    @NotNull(message = "percentualGordura e obrigatorio")
    @DecimalMin(value = "0.0", message = "percentualGordura nao pode ser negativo")
    @DecimalMax(value = "100.0", message = "percentualGordura nao pode ser maior que 100")
    @JsonProperty("percentual_gordura")
    Double percentualGordura,

    @PositiveOrZero(message = "massaMagraKg nao pode ser negativo")
    @JsonProperty("massa_magra_kg")
    Double massaMagraKg,

    @PositiveOrZero(message = "massaGordaKg nao pode ser negativo")
    @JsonProperty("massa_gorda_kg")
    Double massaGordaKg,

    @DecimalMin(value = "0.0", message = "aguaCorporalPercentual nao pode ser negativo")
    @DecimalMax(value = "100.0", message = "aguaCorporalPercentual nao pode ser maior que 100")
    @JsonProperty("agua_corporal_percentual")
    Double aguaCorporalPercentual,

    @PositiveOrZero(message = "gorduraVisceral nao pode ser negativo")
    @JsonProperty("gordura_visceral")
    Double gorduraVisceral,

    @PositiveOrZero(message = "tmbKcal nao pode ser negativo")
    @JsonProperty("tmb_kcal")
    Double tmbKcal,

    @PositiveOrZero(message = "idadeMetabolica nao pode ser negativa")
    @JsonProperty("idade_metabolica")
    Integer idadeMetabolica,

    @JsonProperty("medido_em")
    Instant medidoEm,

    @Size(max = 2000, message = "observacoes deve ter no maximo 2000 caracteres")
    @JsonProperty("observacoes")
    String observacoes
) {}

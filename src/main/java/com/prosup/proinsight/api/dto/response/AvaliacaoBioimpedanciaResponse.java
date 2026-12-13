package com.prosup.proinsight.api.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Map;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record AvaliacaoBioimpedanciaResponse(
    @JsonProperty("avaliacao_id") String avaliacaoId,
    @JsonProperty("cliente_id") String clienteId,
    @JsonProperty("avaliador_id") String avaliadorId,
    @JsonProperty("protocolo_id") String protocoloId,
    @JsonProperty("protocolo_nome") String protocoloNome,
    @JsonProperty("status") String status,
    @JsonProperty("medicoes") Map<String, Object> medicoes
) {}

package com.prosup.proinsight.api.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record LaudoVerificacaoResponse(
    @JsonProperty("codigo") String codigo,
    @JsonProperty("cliente_nome") String clienteNome,
    @JsonProperty("protocolo_nome") String protocoloNome,
    @JsonProperty("data_avaliacao") String dataAvaliacao,
    @JsonProperty("tipo") String tipo,
    @JsonProperty("valor") Double valor,
    @JsonProperty("unidade") String unidade,
    @JsonProperty("classificacao") String classificacao,
    @JsonProperty("avaliador_nome") String avaliadorNome,
    @JsonProperty("avaliador_cref") String avaliadorCref,
    @JsonProperty("emitido_em") String emitidoEm,
    @JsonProperty("assinatura") String assinatura,
    @JsonProperty("integro") boolean integro
) {
}

package com.prosup.proinsight.api.dto.response;

import java.util.List;

public record LaudoPdfData(
    String codigo,
    String clienteNome,
    String clienteNascimento,
    String dataAvaliacao,
    String protocoloNome,
    String tipo,
    String valor,
    String unidade,
    String classificacao,
    List<Medida> medidas,
    String observacoes,
    String avaliadorNome,
    String avaliadorCref,
    String assinatura,
    String emitidoEm,
    String qrDataUri,
    String verificationUrl
) {
    public record Medida(String rotulo, String valor) {
    }
}

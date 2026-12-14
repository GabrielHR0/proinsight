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
    String verificationUrl,
    Visual visual
) {
    public record Medida(String rotulo, String valor) {
    }

    public record Visual(
        String template,
        String clienteSexo,
        String clienteIdade,
        String classificacaoLegivel,
        String classificacaoCor,
        Referencia referencia,
        String reguaSvg,
        String graficoFcSvg
    ) {
    }

    public record Referencia(
        String titulo,
        String unidade,
        String contexto,
        Double marcador,
        Double min,
        Double max,
        List<Faixa> faixas
    ) {
    }

    public record Faixa(
        String rotulo,
        Double min,
        Double max,
        String cor,
        boolean atual
    ) {
    }
}

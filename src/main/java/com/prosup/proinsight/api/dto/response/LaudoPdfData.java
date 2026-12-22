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
        String graficoFcSvg,
        Composicao composicao,
        Funcional funcional,
        Silhueta silhueta
    ) {
        public Visual(String template,
                      String clienteSexo,
                      String clienteIdade,
                      String classificacaoLegivel,
                      String classificacaoCor,
                      Referencia referencia,
                      String reguaSvg,
                      String graficoFcSvg) {
            this(template, clienteSexo, clienteIdade, classificacaoLegivel, classificacaoCor,
                referencia, reguaSvg, graficoFcSvg, null, null, null);
        }

        public Visual(String template,
                      String clienteSexo,
                      String clienteIdade,
                      String classificacaoLegivel,
                      String classificacaoCor,
                      Referencia referencia,
                      String reguaSvg,
                      String graficoFcSvg,
                      Composicao composicao) {
            this(template, clienteSexo, clienteIdade, classificacaoLegivel, classificacaoCor,
                referencia, reguaSvg, graficoFcSvg, composicao, null, null);
        }

        public Visual(String template,
                      String clienteSexo,
                      String clienteIdade,
                      String classificacaoLegivel,
                      String classificacaoCor,
                      Referencia referencia,
                      String reguaSvg,
                      String graficoFcSvg,
                      Composicao composicao,
                      Funcional funcional) {
            this(template, clienteSexo, clienteIdade, classificacaoLegivel, classificacaoCor,
                referencia, reguaSvg, graficoFcSvg, composicao, funcional, null);
        }
    }

    public record Silhueta(
        String frenteSvg,
        String costasSvg
    ) {
    }

    public record Funcional(
        Double percentilMedio,
        List<Teste> testes
    ) {
    }

    public record Teste(
        String nome,
        String valor,
        String unidade,
        String status,
        String cor,
        Integer percentil,
        String avatarDataUri
    ) {
        public Teste(String nome,
                     String valor,
                     String unidade,
                     String status,
                     String cor,
                     Integer percentil) {
            this(nome, valor, unidade, status, cor, percentil, null);
        }
    }

    public record Composicao(
        Double pesoKg,
        Integer alturaCm,
        Double imc,
        Double percentualGordura,
        Double percentualMagra,
        Double percentualGorda,
        Double massaMagraKg,
        Double massaGordaKg,
        Double aguaPercentual,
        Double gorduraVisceral,
        Double tmbKcal,
        Integer idadeMetabolica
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

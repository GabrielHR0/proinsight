package com.prosup.proinsight.service.laudo;

import com.prosup.proinsight.api.dto.response.LaudoPdfData;
import com.prosup.proinsight.domain.enums.Sexo;
import com.prosup.proinsight.domain.enums.TesteFuncionalTipo;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

class LaudoPdfRendererTest {

    private static final List<LaudoPdfData.Medida> MEDIDAS_VO2 = List.of(
        new LaudoPdfData.Medida("VO2 máximo", "42,4 mL/kg/min"),
        new LaudoPdfData.Medida("METs", "12,1"),
        new LaudoPdfData.Medida("Distância", "2.400 m"),
        new LaudoPdfData.Medida("Tempo", "720 s"),
        new LaudoPdfData.Medida("Velocidade final", "12,0 km/h"),
        new LaudoPdfData.Medida("Inclinação final", "1,0 %"),
        new LaudoPdfData.Medida("Frequência cardíaca final", "182 bpm"),
        new LaudoPdfData.Medida("Peso", "72,4 kg")
    );

    @Test
    @DisplayName("renderiza o template Thymeleaf do laudo em um PDF valido")
    void renderizaTemplateEmPdf() throws Exception {
        SpringTemplateEngine templateEngine = templateEngine();

        LaudoPdfData dados = new LaudoPdfData(
            "codigo-teste",
            "Maria Silva",
            "01/01/1990",
            "09/12/2026",
            "Bioimpedancia",
            "Composicao corporal por bioimpedancia",
            "28,5",
            "%",
            "ELEVADO",
            List.of(
                new LaudoPdfData.Medida("Peso", "72,4 kg"),
                new LaudoPdfData.Medida("Percentual de gordura", "28,5 %")
            ),
            "Sem observacoes",
            "Carlos Avaliador",
            "123456-G/SP",
            "assinatura-teste",
            "09/12/2026 12:00",
            new QrCodeService().gerarDataUri("https://app.proinsight.test/v/codigo-teste"),
            "https://app.proinsight.test/v/codigo-teste",
            null
        );

        Context context = new Context(Locale.forLanguageTag("pt-BR"));
        context.setVariable("laudo", dados);
        String html = templateEngine.process("laudo", context);

        assertThat(html)
            .contains(
                "Maria Silva",
                "Bioimpedancia",
                "72,4 kg",
                "codigo-teste",
                "Laudo técnico",
                "Laudo de avaliação física",
                "Autenticidade do laudo",
                "Documento digital",
                "Documento gerado pelo ProInsight",
                "class=\"page-number\"",
                "Código codigo-teste",
                "class=\"doc-page\"",
                "hero--solo",
                "measures-ledger",
                "notes-text"
            )
            .doesNotContain("@import", "fonts.googleapis", "Página 1 de 1");
        assertThat(bodyOf(html)).doesNotContain(" th:");

        byte[] pdf = new LaudoPdfRenderer().render(html);

        assertThat(pdf).isNotEmpty();
        assertThat(new String(pdf, 0, 5)).isEqualTo("%PDF-");

        try (PDDocument documento = PDDocument.load(pdf)) {
            assertThat(documento.getNumberOfPages()).isEqualTo(1);
            assertThat(fontNames(documento))
                .anyMatch(name -> name.contains("Inter"))
                .anyMatch(name -> name.contains("SpaceGrotesk"))
                .anyMatch(name -> name.contains("IBMPlexMono"));
            assertThat(new PDFTextStripper().getText(documento))
                .contains("Documento gerado pelo ProInsight", "Página 1 de 1");
        }

        gravarAmostra("laudo", html, pdf);
    }

    @Test
    @DisplayName("renderiza laudo generico completo com oito medidas em uma pagina A4")
    void renderizaLaudoGenericoCompleto() throws Exception {
        LaudoPdfData dados = laudoGenerico(
            "João Pereira",
            "Protocolo VO2máx Cooper",
            "Avaliação realizada em jejum de 2 horas, com liberação médica prévia.",
            "Bom",
            new QrCodeService().gerarDataUri("https://app.proinsight.test/v/codigo-vo2"),
            MEDIDAS_VO2
        );

        Context context = new Context(Locale.forLanguageTag("pt-BR"));
        context.setVariable("laudo", dados);
        String html = templateEngine().process("laudo", context);

        assertThat(html)
            .contains(
                "João Pereira",
                "8 parâmetros registrados",
                "Frequência cardíaca final",
                "182 bpm",
                "42,4",
                "mL/kg/min",
                "Bom",
                "Avaliação realizada em jejum"
            );
        assertThat(bodyOf(html)).doesNotContain(" th:");

        byte[] pdf = new LaudoPdfRenderer().render(html);

        assertThat(new String(pdf, 0, 5)).isEqualTo("%PDF-");
        try (PDDocument documento = PDDocument.load(pdf)) {
            assertThat(documento.getNumberOfPages()).isEqualTo(1);
        }

        gravarAmostra("laudo-generico", html, pdf);
    }

    @Test
    @DisplayName("mantem laudo generico em uma pagina com nome, protocolo e observacoes longos")
    void renderizaLaudoGenericoComCamposLongos() throws Exception {
        String cliente = "Maria Aparecida de Oliveira Albuquerque dos Santos Nascimento e Silva";
        String protocolo = "Protocolo de Avaliação Cardiorrespiratória Incremental com Análise Metabólica e Monitoramento de Frequência Cardíaca";
        String observacoes = "Avaliação realizada em jejum de duas horas, com liberação médica prévia e monitoramento contínuo da frequência cardíaca. "
            + "O avaliado relatou sono regular, não fez uso de medicamentos ou substâncias estimulantes e permaneceu em repouso por dez minutos antes do protocolo. "
            + "A recuperação no primeiro minuto foi adequada, sem desconforto torácico, tontura ou claudicação. "
            + "Recomenda-se reavaliação em doze semanas após o início do treinamento aeróbio supervisionado.";

        LaudoPdfData dados = laudoGenerico(
            cliente,
            protocolo,
            observacoes,
            "Bom",
            new QrCodeService().gerarDataUri("https://app.proinsight.test/v/codigo-vo2"),
            MEDIDAS_VO2
        );

        Context context = new Context(Locale.forLanguageTag("pt-BR"));
        context.setVariable("laudo", dados);
        String html = templateEngine().process("laudo", context);

        assertThat(html).contains(cliente, protocolo, observacoes, "8 parâmetros registrados");

        byte[] pdf = new LaudoPdfRenderer().render(html);

        assertThat(new String(pdf, 0, 5)).isEqualTo("%PDF-");
        try (PDDocument documento = PDDocument.load(pdf)) {
            assertThat(documento.getNumberOfPages()).isEqualTo(1);
        }

        gravarAmostra("laudo-generico-campos-longos", html, pdf);
    }

    @Test
    @DisplayName("pagina laudo generico com muitas medidas em multiplas paginas A4")
    void renderizaLaudoGenericoComMuitasMedidasEmMultiplasPaginas() throws Exception {
        List<LaudoPdfData.Medida> medidas = new ArrayList<>();
        for (int i = 1; i <= 48; i++) {
            medidas.add(new LaudoPdfData.Medida(
                String.format("Parâmetro %02d", i),
                String.format("%d,%d un", i, i % 10)
            ));
        }

        LaudoPdfData dados = laudoGenerico(
            "João Pereira",
            "Protocolo VO2máx Cooper",
            "Avaliação realizada em jejum de 2 horas, com liberação médica prévia.",
            "Bom",
            new QrCodeService().gerarDataUri("https://app.proinsight.test/v/codigo-vo2"),
            medidas
        );

        Context context = new Context(Locale.forLanguageTag("pt-BR"));
        context.setVariable("laudo", dados);
        String html = templateEngine().process("laudo", context);

        assertThat(html).contains("48 parâmetros registrados", "Parâmetro 01", "Parâmetro 48");

        byte[] pdf = new LaudoPdfRenderer().render(html);
        gravarAmostra("laudo-generico-multipagina", html, pdf);

        try (PDDocument documento = PDDocument.load(pdf)) {
            int paginas = documento.getNumberOfPages();
            assertThat(paginas).isGreaterThan(1);

            PDFTextStripper stripper = new PDFTextStripper();
            StringBuilder textoCompleto = new StringBuilder();
            for (int pagina = 1; pagina <= paginas; pagina++) {
                stripper.setStartPage(pagina);
                stripper.setEndPage(pagina);
                String textoPagina = stripper.getText(documento);
                textoCompleto.append(textoPagina);
                assertThat(textoPagina)
                    .contains("PARÂMETRO", "VALOR")
                    .contains("Documento gerado pelo ProInsight")
                    .contains("Página " + pagina + " de " + paginas);
            }
            assertThat(textoCompleto.toString())
                .contains("Parâmetro 01", "Parâmetro 48", "AUTENTICIDADE DO LAUDO");
        }
    }

    @Test
    @DisplayName("pagina laudo generico com observacoes longas em multiplas paginas A4")
    void renderizaLaudoGenericoComObservacoesLongasEmMultiplasPaginas() throws Exception {
        StringBuilder observacoes = new StringBuilder("INICIO-DAS-OBSERVACOES ");
        for (int i = 1; i <= 80; i++) {
            observacoes.append(String.format(
                "Observação %02d: o avaliado permaneceu em repouso, realizou o protocolo completo "
                    + "com monitoramento contínuo e recuperou a frequência cardíaca sem intercorrências. ",
                i
            ));
        }
        observacoes.append("FIM-DAS-OBSERVACOES");

        LaudoPdfData dados = laudoGenerico(
            "João Pereira",
            "Protocolo VO2máx Cooper",
            observacoes.toString(),
            "Bom",
            new QrCodeService().gerarDataUri("https://app.proinsight.test/v/codigo-vo2"),
            MEDIDAS_VO2
        );

        Context context = new Context(Locale.forLanguageTag("pt-BR"));
        context.setVariable("laudo", dados);
        String html = templateEngine().process("laudo", context);

        byte[] pdf = new LaudoPdfRenderer().render(html);
        gravarAmostra("laudo-generico-observacoes-longas", html, pdf);

        try (PDDocument documento = PDDocument.load(pdf)) {
            int paginas = documento.getNumberOfPages();
            assertThat(paginas).isGreaterThan(1);

            PDFTextStripper stripper = new PDFTextStripper();
            StringBuilder textoCompleto = new StringBuilder();
            for (int pagina = 1; pagina <= paginas; pagina++) {
                stripper.setStartPage(pagina);
                stripper.setEndPage(pagina);
                String textoPagina = stripper.getText(documento);
                textoCompleto.append(textoPagina);
                assertThat(textoPagina)
                    .contains("Documento gerado pelo ProInsight")
                    .contains("Página " + pagina + " de " + paginas);
            }
            assertThat(textoCompleto.toString())
                .contains("INICIO-DAS-OBSERVACOES", "FIM-DAS-OBSERVACOES", "AUTENTICIDADE DO LAUDO");
        }
    }

    @Test
    @DisplayName("renderiza laudo generico sem classificacao, QR ou medidas registradas")
    void renderizaLaudoGenericoSemClassificacaoQrEMedidas() throws Exception {
        LaudoPdfData dados = laudoGenerico(
            "Maria Silva",
            "Protocolo sem referência",
            null,
            null,
            null,
            List.of()
        );

        Context context = new Context(Locale.forLanguageTag("pt-BR"));
        context.setVariable("laudo", dados);
        String html = templateEngine().process("laudo", context);

        assertThat(html)
            .contains(
                "Não informada",
                "Classificação não informada",
                "QR indisponível",
                "Nenhum parâmetro registrado",
                "Nenhuma medida registrada."
            );
        assertThat(bodyOf(html))
            .doesNotContain("src=\"null\"", "notes-label", " th:");

        byte[] pdf = new LaudoPdfRenderer().render(html);

        assertThat(new String(pdf, 0, 5)).isEqualTo("%PDF-");
        try (PDDocument documento = PDDocument.load(pdf)) {
            assertThat(documento.getNumberOfPages()).isEqualTo(1);
        }

        gravarAmostra("laudo-generico-sem-classificacao-qr", html, pdf);
    }

    @Test
    @DisplayName("renderiza o template Cooper com regua HTML e grafico SVG inline")
    void renderizaTemplateCooperComSvg() throws Exception {
        SpringTemplateEngine templateEngine = templateEngine();

        SvgChartRenderer charts = new SvgChartRenderer();
        LaudoPdfData.Referencia referencia = new LaudoPdfData.Referencia(
            "Régua normativa — distância percorrida (Cooper 12 min)",
            "m",
            "Masculino · 36 anos · faixa 30 a 39 anos",
            2400.0,
            0.0,
            3360.0,
            List.of(
                new LaudoPdfData.Faixa("Muito ruim", 0.0, 1600.0, ClassificacaoPalette.RISCO, false),
                new LaudoPdfData.Faixa("Ruim", 1600.0, 2200.0, ClassificacaoPalette.RISCO, false),
                new LaudoPdfData.Faixa("Médio", 2200.0, 2400.0, ClassificacaoPalette.ATENCAO, false),
                new LaudoPdfData.Faixa("Bom", 2400.0, 2800.0, ClassificacaoPalette.BOM, true),
                new LaudoPdfData.Faixa("Excelente", 2800.0, 3360.0, ClassificacaoPalette.EXCELENTE, false)
            ),
            tabelaCooperExemplo()
        );
        LaudoPdfData.Visual visual = new LaudoPdfData.Visual(
            "laudo-cooper",
            "Masculino",
            "36 anos",
            "Bom",
            ClassificacaoPalette.BOM,
            referencia,
            charts.regua(referencia),
            charts.linhaFc(List.of(
                new SvgChartRenderer.Ponto(0, 88),
                new SvgChartRenderer.Ponto(180, 128),
                new SvgChartRenderer.Ponto(360, 152),
                new SvgChartRenderer.Ponto(540, 166),
                new SvgChartRenderer.Ponto(720, 174)
            ))
        );

        LaudoPdfData dados = new LaudoPdfData(
            "codigo-cooper",
            "Maria Silva",
            "20/05/1990",
            "15/11/2026",
            "VO2max - Cooper 12 min",
            "Avaliacao cardiorrespiratoria",
            "42,5",
            "mL/kg/min",
            "Bom",
            List.of(
                new LaudoPdfData.Medida("VO2 maximo", "42,5 mL/kg/min"),
                new LaudoPdfData.Medida("METs", "12,1"),
                new LaudoPdfData.Medida("Distancia", "2400 m"),
                new LaudoPdfData.Medida("Tempo", "720 s"),
                new LaudoPdfData.Medida("Velocidade final", "10,5 km/h"),
                new LaudoPdfData.Medida("Inclinacao final", "4,0 %"),
                new LaudoPdfData.Medida("Frequencia cardiaca final", "172 bpm"),
                new LaudoPdfData.Medida("Peso", "68,4 kg")
            ),
            "Teste realizado em esteira",
            "Carlos Avaliador",
            "123456-G/SP",
            "assinatura-teste",
            "15/11/2026 10:00",
            new QrCodeService().gerarDataUri("https://app.proinsight.test/v/codigo-cooper"),
            "https://app.proinsight.test/v/codigo-cooper",
            visual
        );

        Context context = new Context(Locale.forLanguageTag("pt-BR"));
        context.setVariable("laudo", dados);
        String html = templateEngine.process("laudo-cooper", context);

        assertThat(bodyOf(html)).contains(
                "Teste de Cooper — 12 minutos",
                "Tabela de classificação",
                "Valores em m",
                "class=\"ref-table\"",
                "class=\"ref-row-current\"",
                "30–39 anos",
                "2.400–2.800",
                "class=\"ref-cell ref-cell-current\"",
                "background-color:#10b981;color:#FFFFFF;",
                "Célula destacada: Bom (resultado do cliente)",
                "<svg",
                "viewBox=\"0 0 1000 310\"",
                "class=\"doc-page\"",
                "Autenticidade do laudo",
                "Documento digital",
                "class=\"page-number\""
            )
            .doesNotContain("Régua de referência", "class=\"gauge\"", "gauge-pointer",
                "viewBox=\"0 0 1000 112\"", " th:");
        assertThat(html).doesNotContain("@import", "fonts.googleapis");

        byte[] pdf = new LaudoPdfRenderer().render(html);

        assertThat(pdf).isNotEmpty();
        assertThat(new String(pdf, 0, 5)).isEqualTo("%PDF-");
        assertThat(pdf.length).isGreaterThan(8_000);
        try (PDDocument documento = PDDocument.load(pdf)) {
            assertThat(documento.getNumberOfPages()).isEqualTo(1);
            assertThat(fontNames(documento))
                .anyMatch(name -> name.contains("Inter"))
                .anyMatch(name -> name.contains("SpaceGrotesk"))
                .anyMatch(name -> name.contains("IBMPlexMono"));
            assertThat(new PDFTextStripper().getText(documento))
                .contains("Teste de Cooper", "Documento gerado pelo ProInsight", "Página 1 de 1");
        }

        gravarAmostra("laudo-cooper", html, pdf);
    }

    @Test
    @DisplayName("renderiza o template Cooper sem referencia, grafico ou medidas")
    void renderizaTemplateCooperSemDadosOpcionais() throws Exception {
        LaudoPdfData dados = new LaudoPdfData(
            "codigo-cooper-sem-referencia",
            "Maria Silva",
            "20/05/1990",
            "15/11/2026",
            "VO2max - Cooper 12 min",
            "Avaliacao cardiorrespiratoria",
            "42,5",
            "mL/kg/min",
            null,
            List.of(),
            null,
            null,
            null,
            "assinatura-teste",
            "15/11/2026 10:00",
            null,
            "https://app.proinsight.test/v/codigo-cooper-sem-referencia",
            null
        );

        Context context = new Context(Locale.forLanguageTag("pt-BR"));
        context.setVariable("laudo", dados);
        String html = templateEngine().process("laudo-cooper", context);

        assertThat(bodyOf(html)).contains(
                "Teste de Cooper — 12 minutos",
                "Não informada",
                "Classificação do resultado principal",
                "QR indisponível",
                "Nenhum parâmetro registrado",
                "Nenhuma medida registrada."
            )
            .doesNotContain("Régua de referência", "Frequência cardíaca durante o teste",
                "gauge-pointer", "src=\"null\"", " th:");

        byte[] pdf = new LaudoPdfRenderer().render(html);

        assertThat(new String(pdf, 0, 5)).isEqualTo("%PDF-");
        try (PDDocument documento = PDDocument.load(pdf)) {
            assertThat(documento.getNumberOfPages()).isEqualTo(1);
        }

        gravarAmostra("laudo-cooper-sem-referencia", html, pdf);
    }

    @Test
    @DisplayName("renderiza o template de esteira incremental com regua VO2 e curva de FC")
    void renderizaTemplateEsteiraIncrementalComSvg() throws Exception {
        SpringTemplateEngine templateEngine = templateEngine();

        SvgChartRenderer charts = new SvgChartRenderer();
        LaudoPdfData.Referencia referencia = new LaudoPdfData.Referencia(
            "Régua normativa — VO2 máx. (ACSM/AHA)",
            "mL/kg/min",
            "ACSM/AHA · Masculino · 36 anos · faixa 30 a 39 anos",
            42.5,
            0.0,
            48.0,
            List.of(
                new LaudoPdfData.Faixa("Muito ruim", 0.0, 31.0, ClassificacaoPalette.RISCO, false),
                new LaudoPdfData.Faixa("Ruim", 31.0, 35.0, ClassificacaoPalette.RISCO, false),
                new LaudoPdfData.Faixa("Médio", 35.0, 40.0, ClassificacaoPalette.ATENCAO, false),
                new LaudoPdfData.Faixa("Bom", 40.0, 44.0, ClassificacaoPalette.BOM, true),
                new LaudoPdfData.Faixa("Excelente", 44.0, 48.0, ClassificacaoPalette.EXCELENTE, false)
            ),
            tabelaEsteiraExemplo()
        );
        LaudoPdfData.Visual visual = new LaudoPdfData.Visual(
            "laudo-esteira",
            "Masculino",
            "36 anos",
            "Bom",
            ClassificacaoPalette.BOM,
            referencia,
            charts.regua(referencia),
            charts.linhaFc(List.of(
                new SvgChartRenderer.Ponto(0, 90),
                new SvgChartRenderer.Ponto(240, 132),
                new SvgChartRenderer.Ponto(480, 158),
                new SvgChartRenderer.Ponto(720, 176)
            ))
        );

        LaudoPdfData dados = new LaudoPdfData(
            "codigo-esteira",
            "Joao Esteira",
            "20/05/1990",
            "15/11/2026",
            "Esteira Incremental",
            "Avaliacao cardiorrespiratoria",
            "42,5",
            "mL/kg/min",
            "BOM",
            List.of(
                new LaudoPdfData.Medida("VO2 maximo", "42,5 mL/kg/min"),
                new LaudoPdfData.Medida("METs", "12,1"),
                new LaudoPdfData.Medida("Tempo", "720 s"),
                new LaudoPdfData.Medida("Velocidade final", "10,5 km/h"),
                new LaudoPdfData.Medida("Inclinacao final", "4,0 %"),
                new LaudoPdfData.Medida("Frequencia cardiaca final", "176 bpm"),
                new LaudoPdfData.Medida("Peso", "68,4 kg")
            ),
            "Teste incremental em esteira",
            "Carlos Avaliador",
            "123456-G/SP",
            "assinatura-teste",
            "15/11/2026 10:00",
            new QrCodeService().gerarDataUri("https://app.proinsight.test/v/codigo-esteira"),
            "https://app.proinsight.test/v/codigo-esteira",
            visual
        );

        Context context = new Context(Locale.forLanguageTag("pt-BR"));
        context.setVariable("laudo", dados);
        String html = templateEngine.process("laudo-esteira", context);

        assertThat(bodyOf(html)).contains(
                "Esteira incremental — VO2 máximo",
                "VO2 máximo estimado",
                "Tabela de classificação",
                "Valores em mL/kg/min",
                "class=\"ref-table\"",
                "class=\"ref-row-current\"",
                "30–39 anos",
                "40–44",
                "class=\"ref-cell ref-cell-current\"",
                "background-color:#10b981;color:#FFFFFF;",
                "Célula destacada: Bom (resultado do cliente)",
                "Frequência cardíaca durante o teste incremental",
                "Carga final e medidas registradas",
                "7 parâmetros registrados",
                "<svg",
                "viewBox=\"0 0 1000 310\"",
                "class=\"doc-page\"",
                "Autenticidade do laudo",
                "Documento digital",
                "class=\"page-number\""
            )
            .doesNotContain("Régua de referência", "class=\"gauge\"", "gauge-pointer",
                "viewBox=\"0 0 1000 112\"", " th:");
        assertThat(html).doesNotContain("@import", "fonts.googleapis");

        byte[] pdf = new LaudoPdfRenderer().render(html);

        assertThat(pdf).isNotEmpty();
        assertThat(new String(pdf, 0, 5)).isEqualTo("%PDF-");
        assertThat(pdf.length).isGreaterThan(8_000);
        try (PDDocument documento = PDDocument.load(pdf)) {
            assertThat(documento.getNumberOfPages()).isEqualTo(1);
            assertThat(fontNames(documento))
                .anyMatch(name -> name.contains("Inter"))
                .anyMatch(name -> name.contains("SpaceGrotesk"))
                .anyMatch(name -> name.contains("IBMPlexMono"));
            assertThat(new PDFTextStripper().getText(documento))
                .contains("Esteira incremental", "Documento gerado pelo ProInsight", "Página 1 de 1");
        }

        gravarAmostra("laudo-esteira", html, pdf);
    }

    @Test
    @DisplayName("renderiza o template de esteira sem referencia, grafico ou medidas")
    void renderizaTemplateEsteiraSemDadosOpcionais() throws Exception {
        LaudoPdfData dados = new LaudoPdfData(
            "codigo-esteira-sem-referencia",
            "Joao Esteira",
            "20/05/1990",
            "15/11/2026",
            "Esteira Incremental",
            "Avaliacao cardiorrespiratoria",
            "42,5",
            "mL/kg/min",
            null,
            List.of(),
            null,
            null,
            null,
            "assinatura-teste",
            "15/11/2026 10:00",
            null,
            "https://app.proinsight.test/v/codigo-esteira-sem-referencia",
            null
        );

        Context context = new Context(Locale.forLanguageTag("pt-BR"));
        context.setVariable("laudo", dados);
        String html = templateEngine().process("laudo-esteira", context);

        assertThat(bodyOf(html)).contains(
                "Esteira incremental — VO2 máximo",
                "Não informada",
                "Classificação do resultado principal",
                "QR indisponível",
                "Carga final e medidas registradas",
                "Nenhum parâmetro registrado",
                "Nenhuma medida registrada."
            )
            .doesNotContain("Régua de referência", "Frequência cardíaca durante o teste incremental",
                "gauge-pointer", "src=\"null\"", " th:");

        byte[] pdf = new LaudoPdfRenderer().render(html);

        assertThat(new String(pdf, 0, 5)).isEqualTo("%PDF-");
        try (PDDocument documento = PDDocument.load(pdf)) {
            assertThat(documento.getNumberOfPages()).isEqualTo(1);
        }

        gravarAmostra("laudo-esteira-sem-referencia", html, pdf);
    }

    @Test
    @DisplayName("renderiza o template IMC com regua SVG e medidas antropometricas")
    void renderizaTemplateImcComSvg() throws Exception {
        SpringTemplateEngine templateEngine = templateEngine();

        SvgChartRenderer charts = new SvgChartRenderer();
        LaudoPdfData.Referencia referencia = new LaudoPdfData.Referencia(
            "Régua normativa — IMC (OMS)",
            "kg/m²",
            "Classificação OMS para adultos",
            26.0,
            0.0,
            48.0,
            List.of(
                new LaudoPdfData.Faixa("Abaixo do peso", 0.0, 18.5, ClassificacaoPalette.BAIXO, false),
                new LaudoPdfData.Faixa("Normal", 18.5, 25.0, ClassificacaoPalette.BOM, false),
                new LaudoPdfData.Faixa("Sobrepeso", 25.0, 30.0, ClassificacaoPalette.ATENCAO, true),
                new LaudoPdfData.Faixa("Obesidade I", 30.0, 35.0, ClassificacaoPalette.RISCO, false),
                new LaudoPdfData.Faixa("Obesidade II", 35.0, 40.0, ClassificacaoPalette.RISCO, false),
                new LaudoPdfData.Faixa("Obesidade III", 40.0, 48.0, ClassificacaoPalette.RISCO, false)
            ),
            tabelaImcExemplo()
        );
        LaudoPdfData.Visual visual = new LaudoPdfData.Visual(
            "laudo-imc",
            "Masculino",
            "36 anos",
            "Sobrepeso",
            ClassificacaoPalette.ATENCAO,
            referencia,
            charts.regua(referencia),
            null
        );

        LaudoPdfData dados = new LaudoPdfData(
            "codigo-imc",
            "Maria Silva",
            "20/05/1990",
            "15/11/2026",
            "IMC - OMS",
            "Indice de Massa Corporal",
            "26,0",
            "kg/m²",
            "SOBREPESO",
            List.of(
                new LaudoPdfData.Medida("Peso", "82,4 kg"),
                new LaudoPdfData.Medida("Altura", "178 cm"),
                new LaudoPdfData.Medida("IMC", "26,0 kg/m²"),
                new LaudoPdfData.Medida("Classificação", "Sobrepeso")
            ),
            "Avaliação antropométrica de rotina",
            "Carlos Avaliador",
            "123456-G/SP",
            "assinatura-teste",
            "15/11/2026 10:00",
            new QrCodeService().gerarDataUri("https://app.proinsight.test/v/codigo-imc"),
            "https://app.proinsight.test/v/codigo-imc",
            visual
        );

        Context context = new Context(Locale.forLanguageTag("pt-BR"));
        context.setVariable("laudo", dados);
        String html = templateEngine.process("laudo-imc", context);

        assertThat(bodyOf(html)).contains(
                "Índice de Massa Corporal — OMS",
                "Índice de Massa Corporal (IMC)",
                "Tabela de classificação",
                "Valores em kg/m²",
                "class=\"ref-table ref-table--flat\"",
                "class=\"ref-row-current\"",
                "Sobrepeso",
                "18,5–25",
                "25–30",
                "class=\"ref-label ref-cell-current\"",
                "background-color:#f59e0b;color:#0f172a;",
                "Célula destacada: Sobrepeso (resultado do cliente)",
                "Medidas registradas",
                "4 parâmetros registrados",
                "Faixa atual e interpretação",
                "Faixa atual",
                "IMC = massa corporal",
                "class=\"doc-page\"",
                "Autenticidade do laudo",
                "Documento digital",
                "class=\"page-number\""
            )
            .doesNotContain("Régua de referência", "class=\"gauge\"", "gauge-pointer",
                "viewBox=", "Frequência cardíaca durante o teste", " th:");
        assertThat(html).doesNotContain("@import", "fonts.googleapis");

        byte[] pdf = new LaudoPdfRenderer().render(html);

        assertThat(pdf).isNotEmpty();
        assertThat(new String(pdf, 0, 5)).isEqualTo("%PDF-");
        assertThat(pdf.length).isGreaterThan(8_000);
        try (PDDocument documento = PDDocument.load(pdf)) {
            assertThat(documento.getNumberOfPages()).isEqualTo(1);
            assertThat(fontNames(documento))
                .anyMatch(name -> name.contains("Inter"))
                .anyMatch(name -> name.contains("SpaceGrotesk"))
                .anyMatch(name -> name.contains("IBMPlexMono"));
            assertThat(new PDFTextStripper().getText(documento))
                .contains("Índice de Massa Corporal", "Documento gerado pelo ProInsight", "Página 1 de 1");
        }

        gravarAmostra("laudo-imc", html, pdf);
    }

    @Test
    @DisplayName("renderiza o template IMC sem referencia ou medidas")
    void renderizaTemplateImcSemDadosOpcionais() throws Exception {
        LaudoPdfData dados = new LaudoPdfData(
            "codigo-imc-sem-referencia",
            "Maria Silva",
            "20/05/1990",
            "15/11/2026",
            "IMC - OMS",
            "Indice de Massa Corporal",
            "26,0",
            "kg/m²",
            null,
            List.of(),
            null,
            null,
            null,
            "assinatura-teste",
            "15/11/2026 10:00",
            null,
            "https://app.proinsight.test/v/codigo-imc-sem-referencia",
            null
        );

        Context context = new Context(Locale.forLanguageTag("pt-BR"));
        context.setVariable("laudo", dados);
        String html = templateEngine().process("laudo-imc", context);

        assertThat(bodyOf(html)).contains(
                "Índice de Massa Corporal — OMS",
                "Não informada",
                "Classificação do resultado principal",
                "QR indisponível",
                "Medidas registradas",
                "Nenhum parâmetro registrado",
                "Nenhuma medida registrada.",
                "Faixa atual e interpretação",
                "IMC = massa corporal"
            )
            .doesNotContain("Régua de referência", "gauge-pointer", "reading-label",
                "src=\"null\"", " th:");

        byte[] pdf = new LaudoPdfRenderer().render(html);

        assertThat(new String(pdf, 0, 5)).isEqualTo("%PDF-");
        try (PDDocument documento = PDDocument.load(pdf)) {
            assertThat(documento.getNumberOfPages()).isEqualTo(1);
        }

        gravarAmostra("laudo-imc-sem-referencia", html, pdf);
    }

    @Test
    @DisplayName("renderiza o template de bioimpedancia com composicao e regua ACSM")
    void renderizaTemplateBioimpedanciaComComposicao() throws Exception {
        SpringTemplateEngine templateEngine = templateEngine();

        SvgChartRenderer charts = new SvgChartRenderer();
        LaudoPdfData.Referencia referencia = new LaudoPdfData.Referencia(
            "Régua normativa — percentual de gordura",
            "%",
            "ACSM · Masculino · 36 anos · faixa 30 a 39 anos",
            16.0,
            2.0,
            28.9,
            List.of(
                new LaudoPdfData.Faixa("Atleta", 2.0, 11.3, ClassificacaoPalette.EXCELENTE, false),
                new LaudoPdfData.Faixa("Excelente", 11.3, 13.8, ClassificacaoPalette.EXCELENTE, false),
                new LaudoPdfData.Faixa("Bom", 13.8, 17.4, ClassificacaoPalette.BOM, true),
                new LaudoPdfData.Faixa("Médio", 17.4, 20.4, ClassificacaoPalette.ATENCAO, false),
                new LaudoPdfData.Faixa("Abaixo da média", 20.4, 24.1, ClassificacaoPalette.ATENCAO, false),
                new LaudoPdfData.Faixa("Risco", 24.1, 28.9, ClassificacaoPalette.RISCO, false)
            ),
            tabelaBioExemplo()
        );
        LaudoPdfData.Composicao composicao = new LaudoPdfData.Composicao(
            72.4, 170, 25.1, 16.0, 71.5, 28.5, 51.8, 20.6, 55.0, 8.0, 1600.0, 32,
            charts.donutComposicao(71.5, 28.5)
        );
        SilhouetteRenderer silhouettes = new SilhouetteRenderer();
        LaudoPdfData.Visual visual = new LaudoPdfData.Visual(
            "laudo-bioimpedancia",
            "Masculino",
            "36 anos",
            "Bom",
            ClassificacaoPalette.BOM,
            referencia,
            charts.regua(referencia),
            null,
            composicao,
            null,
            new LaudoPdfData.Silhueta(
                silhouettes.frente(Sexo.MASCULINO),
                silhouettes.costas(Sexo.MASCULINO)
            )
        );

        LaudoPdfData dados = new LaudoPdfData(
            "codigo-bio",
            "Maria Silva",
            "20/05/1990",
            "15/11/2026",
            "Bioimpedancia",
            "Composicao corporal por bioimpedancia",
            "16,0",
            "%",
            "BOM",
            List.of(
                new LaudoPdfData.Medida("Peso", "72,4 kg"),
                new LaudoPdfData.Medida("Altura", "170 cm"),
                new LaudoPdfData.Medida("Percentual de gordura", "16,0 %"),
                new LaudoPdfData.Medida("Massa magra", "51,8 kg"),
                new LaudoPdfData.Medida("Massa gorda", "20,6 kg"),
                new LaudoPdfData.Medida("IMC", "25,1 kg/m²"),
                new LaudoPdfData.Medida("Água corporal", "55,0 %"),
                new LaudoPdfData.Medida("Gordura visceral", "8"),
                new LaudoPdfData.Medida("TMB", "1600 kcal"),
                new LaudoPdfData.Medida("Idade metabólica", "32 anos")
            ),
            "Avaliação de rotina em jejum",
            "Carlos Avaliador",
            "123456-G/SP",
            "assinatura-teste",
            "15/11/2026 10:00",
            new QrCodeService().gerarDataUri("https://app.proinsight.test/v/codigo-bio"),
            "https://app.proinsight.test/v/codigo-bio",
            visual
        );

        Context context = new Context(Locale.forLanguageTag("pt-BR"));
        context.setVariable("laudo", dados);
        String html = templateEngine.process("laudo-bioimpedancia", context);

        assertThat(bodyOf(html)).contains(
                "Laudo de composição corporal",
                "Bioimpedância elétrica",
                "Gordura corporal",
                "Bom",
                "Massa magra",
                "Massa gorda",
                "IMC calculado",
                "Tabela de classificação",
                "Valores em %",
                "class=\"ref-table\"",
                "class=\"ref-row-current\"",
                "30–39 anos",
                "13,8–17,4",
                "class=\"ref-cell ref-cell-current\"",
                "background-color:#10b981;color:#FFFFFF;",
                "Célula destacada: Bom (resultado do cliente)",
                "Distribuição da massa corporal",
                "class=\"comp-donut-layout\"",
                "aria-label=\"Composição corporal: 71,5% de massa magra e 28,5% de massa gorda\"",
                "MASSA MAGRA",
                "Mapeamento corporal",
                "Vista frontal",
                "Vista dorsal",
                "aria-label=\"Silhueta frontal\"",
                "aria-label=\"Silhueta dorsal\"",
                "Medidas registradas",
                "10 parâmetros registrados",
                "Faixa atual e interpretação",
                "Faixa atual",
                "13,8–17,4 %",
                "Massa gorda = peso",
                "Parâmetros adicionais medidos",
                "Água corporal total",
                "Gordura visceral",
                "Taxa metabólica basal",
                "39,8 L",
                "class=\"doc-page\"",
                "Autenticidade do laudo",
                "Documento digital",
                "class=\"page-number\""
            )
            .doesNotContain("Régua de referência", "class=\"gauge\"", "gauge-pointer",
                "gauge-current", "viewBox=\"0 0 1000 112\"", "Frequência cardíaca durante o teste", " th:");
        assertThat(html).doesNotContain("@import", "fonts.googleapis");

        byte[] pdf = new LaudoPdfRenderer().render(html);
        gravarAmostra("laudo-bioimpedancia", html, pdf);

        assertThat(pdf).isNotEmpty();
        assertThat(new String(pdf, 0, 5)).isEqualTo("%PDF-");
        assertThat(pdf.length).isGreaterThan(8_000);
        try (PDDocument documento = PDDocument.load(pdf)) {
            assertThat(documento.getNumberOfPages()).isEqualTo(2);
            assertThat(fontNames(documento))
                .anyMatch(name -> name.contains("Inter"))
                .anyMatch(name -> name.contains("SpaceGrotesk"))
                .anyMatch(name -> name.contains("IBMPlexMono"));
            assertThat(new PDFTextStripper().getText(documento))
                .contains("Bioimpedância", "Documento gerado pelo ProInsight",
                    "Página 1 de 2", "Página 2 de 2");
        }
    }

    @Test
    @DisplayName("renderiza o template de bioimpedancia sem composicao, referencia ou medidas")
    void renderizaTemplateBioimpedanciaSemDadosOpcionais() throws Exception {
        LaudoPdfData dados = new LaudoPdfData(
            "codigo-bio-sem-composicao",
            "Maria Silva",
            "20/05/1990",
            "15/11/2026",
            "Bioimpedancia",
            "Composicao corporal por bioimpedancia",
            "16,0",
            "%",
            null,
            List.of(),
            null,
            null,
            null,
            "assinatura-teste",
            "15/11/2026 10:00",
            null,
            "https://app.proinsight.test/v/codigo-bio-sem-composicao",
            null
        );

        Context context = new Context(Locale.forLanguageTag("pt-BR"));
        context.setVariable("laudo", dados);
        String html = templateEngine().process("laudo-bioimpedancia", context);

        assertThat(bodyOf(html)).contains(
                "Laudo de composição corporal",
                "Bioimpedância elétrica",
                "Gordura corporal",
                "Classificação não informada",
                "QR indisponível",
                "Medidas registradas",
                "Nenhum parâmetro registrado",
                "Nenhuma medida registrada.",
                "Faixa atual e interpretação",
                "Massa gorda = peso"
            )
            .doesNotContain("Régua de referência", "gauge-pointer", "reading-label",
                "Distribuição da massa corporal", "Mapeamento corporal",
                "Parâmetros adicionais medidos", "src=\"null\"", " th:");

        byte[] pdf = new LaudoPdfRenderer().render(html);

        assertThat(new String(pdf, 0, 5)).isEqualTo("%PDF-");
        try (PDDocument documento = PDDocument.load(pdf)) {
            assertThat(documento.getNumberOfPages()).isEqualTo(1);
        }

        gravarAmostra("laudo-bioimpedancia-sem-composicao", html, pdf);
    }

    @Test
    @DisplayName("renderiza o template Fullerton com desempenho por teste, avatares e sem regua")
    void renderizaTemplateFullertonComTestes() throws Exception {
        SpringTemplateEngine templateEngine = templateEngine();
        FuncionalAvatarProvider avatars = new FuncionalAvatarProvider();

        List<LaudoPdfData.Teste> testes = List.of(
            new LaudoPdfData.Teste("Sentar e levantar da cadeira em 30 segundos", "18",
                "repetições", "Acima da média", ClassificacaoPalette.EXCELENTE, 80,
                avatars.dataUri(TesteFuncionalTipo.SENTAR_LEVANTAR_30S), "Sentar e levantar 30s"),
            new LaudoPdfData.Teste("Flexão de cotovelo em 30 segundos", "14",
                "repetições", "Adequado para a idade", ClassificacaoPalette.NEUTRO, 62,
                avatars.dataUri(TesteFuncionalTipo.FLEXAO_COTOVELO_30S), "Flexão de cotovelo 30s"),
            new LaudoPdfData.Teste("Marcha estacionária de 2 minutos", "96",
                "passos", "Adequado para a idade", ClassificacaoPalette.NEUTRO, 45,
                avatars.dataUri(TesteFuncionalTipo.MARCHA_ESTACIONARIA_2MIN), "Marcha estacionária 2 min"),
            new LaudoPdfData.Teste("Sentar e alcançar os pés", "-2",
                "cm", "Abaixo da média", ClassificacaoPalette.RISCO, 20,
                avatars.dataUri(TesteFuncionalTipo.SENTAR_ALCANCAR_PES), "Sentar e alcançar os pés"),
            new LaudoPdfData.Teste("Alcançar as costas", "3",
                "cm", "Abaixo da média", ClassificacaoPalette.RISCO, null,
                avatars.dataUri(TesteFuncionalTipo.ALCANCAR_COSTAS), "Alcançar as costas"),
            new LaudoPdfData.Teste("Levantar e caminhar 2,5 metros", "6,4",
                "segundos", "Adequado para a idade", ClassificacaoPalette.NEUTRO, 75,
                avatars.dataUri(TesteFuncionalTipo.LEVANTAR_CAMINHAR_2M5), "Levantar e caminhar 2,5 m")
        );
        LaudoPdfData.Funcional funcional = new LaudoPdfData.Funcional(
            56.4,
            testes,
            new SvgChartRenderer().barrasPercentil(testes)
        );
        LaudoPdfData.Visual visual = new LaudoPdfData.Visual(
            "laudo-fullerton",
            "Masculino",
            "68 anos",
            "Adequado para a idade",
            ClassificacaoPalette.NEUTRO,
            null,
            null,
            null,
            null,
            funcional
        );

        LaudoPdfData dados = new LaudoPdfData(
            "codigo-fullerton",
            "Maria Silva",
            "20/05/1958",
            "15/11/2026",
            "Avaliação Funcional do Idoso (Fullerton)",
            "Avaliação funcional do idoso",
            "56,4",
            "percentil médio",
            "NORMAL",
            List.of(),
            "Bateria aplicada sem intercorrências",
            "Carlos Avaliador",
            "123456-G/SP",
            "assinatura-teste",
            "15/11/2026 10:00",
            new QrCodeService().gerarDataUri("https://app.proinsight.test/v/codigo-fullerton"),
            "https://app.proinsight.test/v/codigo-fullerton",
            visual
        );

        Context context = new Context(Locale.forLanguageTag("pt-BR"));
        context.setVariable("laudo", dados);
        String html = templateEngine.process("laudo-fullerton", context);

        assertThat(bodyOf(html)).contains(
                "Laudo de avaliação funcional",
                "Bateria de Fullerton",
                "Resultado global",
                "percentil médio",
                "56,4",
                "Adequado para a idade",
                "Média dos percentis dos testes aplicados",
                "Desempenho por teste",
                "6 testes avaliados",
                "class=\"test-avatar\"",
                "alt=\"Ilustração do teste Sentar e levantar da cadeira em 30 segundos\"",
                "Sentar e levantar da cadeira em 30 segundos",
                "Alcançar as costas",
                "Acima da média",
                "Abaixo da média",
                "test-percentile-value\">80<",
                "Abaixo do percentil 5",
                "Perfil de percentis",
                "Escala de 0 a 100 por teste",
                "aria-label=\"Gráfico de percentis por teste funcional\"",
                "Sentar e levantar 30s",
                "Abaixo do P5",
                "P80",
                "6,4",
                "Leitura do resultado",
                "Percentil médio = soma dos percentis",
                "Observações",
                "Bateria aplicada sem intercorrências",
                "Autenticidade do laudo",
                "class=\"page-number\""
            )
            .doesNotContain("Régua de referência", "class=\"gauge\"", "gauge-pointer",
                "Frequência cardíaca durante o teste", "src=\"null\"", " th:");
        assertThat(html).doesNotContain("@import", "fonts.googleapis");
        assertThat(bodyOf(html).split("class=\"test-avatar\"", -1).length - 1).isEqualTo(6);
        assertThat(bodyOf(html).split("width=\"54\" height=\"54\"", -1).length - 1).isEqualTo(6);

        byte[] pdf = new LaudoPdfRenderer().render(html);
        gravarAmostra("laudo-fullerton", html, pdf);

        assertThat(pdf).isNotEmpty();
        assertThat(new String(pdf, 0, 5)).isEqualTo("%PDF-");
        assertThat(pdf.length).isGreaterThan(10_000);
        try (PDDocument documento = PDDocument.load(pdf)) {
            assertThat(documento.getNumberOfPages()).isEqualTo(2);
            assertThat(fontNames(documento))
                .anyMatch(name -> name.contains("Inter"))
                .anyMatch(name -> name.contains("SpaceGrotesk"))
                .anyMatch(name -> name.contains("IBMPlexMono"));
            assertThat(new PDFTextStripper().getText(documento))
                .contains("Bateria de Fullerton", "56,4",
                    "Documento gerado pelo ProInsight", "Página 1 de 2", "Página 2 de 2");
        }
    }

    @Test
    @DisplayName("renderiza o template Fullerton sem testes registrados")
    void renderizaTemplateFullertonSemTestes() throws Exception {
        LaudoPdfData dados = new LaudoPdfData(
            "codigo-fullerton-vazio",
            "Maria Silva",
            "20/05/1958",
            "15/11/2026",
            "Bateria de Fullerton",
            "Avaliação funcional do idoso",
            null,
            "percentil médio",
            null,
            List.of(),
            null,
            "Carlos Avaliador",
            null,
            "assinatura-teste",
            "15/11/2026 10:00",
            null,
            "https://app.proinsight.test/v/codigo-fullerton-vazio",
            null
        );

        Context context = new Context(Locale.forLanguageTag("pt-BR"));
        context.setVariable("laudo", dados);
        String html = templateEngine().process("laudo-fullerton", context);

        assertThat(bodyOf(html)).contains(
                "Bateria de Fullerton",
                "Resultado global",
                "Sem dados",
                "Não informada",
                "Classificação do resultado principal",
                "Desempenho por teste",
                "Nenhum teste registrado",
                "Nenhum teste registrado para esta avaliação.",
                "QR indisponível",
                "Autenticidade do laudo",
                "class=\"page-number\""
            )
            .doesNotContain("test-avatar", "Leitura do resultado", "Régua de referência",
                "percentil médio", "src=\"null\"", " th:");

        byte[] pdf = new LaudoPdfRenderer().render(html);

        assertThat(new String(pdf, 0, 5)).isEqualTo("%PDF-");
        try (PDDocument documento = PDDocument.load(pdf)) {
            assertThat(documento.getNumberOfPages()).isEqualTo(1);
        }

        gravarAmostra("laudo-fullerton-sem-testes", html, pdf);
    }

    private static LaudoPdfData.Tabela tabelaCooperExemplo() {
        return new LaudoPdfData.Tabela(false,
            List.of("Idade", "Muito ruim", "Ruim", "Médio", "Bom", "Excelente"),
            List.of(
                new LaudoPdfData.Linha(false, List.of(
                    new LaudoPdfData.Celula("18–29 anos"),
                    new LaudoPdfData.Celula("< 1.600"),
                    new LaudoPdfData.Celula("1.600–2.100"),
                    new LaudoPdfData.Celula("2.100–2.400"),
                    new LaudoPdfData.Celula("2.400–2.700"),
                    new LaudoPdfData.Celula("≥ 2.700")
                )),
                new LaudoPdfData.Linha(true, List.of(
                    new LaudoPdfData.Celula("30–39 anos"),
                    new LaudoPdfData.Celula("< 1.600"),
                    new LaudoPdfData.Celula("1.600–2.200"),
                    new LaudoPdfData.Celula("2.200–2.400"),
                    new LaudoPdfData.Celula("2.400–2.800", true, ClassificacaoPalette.BOM, "#FFFFFF"),
                    new LaudoPdfData.Celula("≥ 2.800")
                ))
            ));
    }

    private static LaudoPdfData.Tabela tabelaEsteiraExemplo() {
        return new LaudoPdfData.Tabela(false,
            List.of("Idade", "Muito ruim", "Ruim", "Médio", "Bom", "Excelente"),
            List.of(
                new LaudoPdfData.Linha(false, List.of(
                    new LaudoPdfData.Celula("18–29 anos"),
                    new LaudoPdfData.Celula("< 31"),
                    new LaudoPdfData.Celula("31–35"),
                    new LaudoPdfData.Celula("35–40"),
                    new LaudoPdfData.Celula("40–44"),
                    new LaudoPdfData.Celula("≥ 44")
                )),
                new LaudoPdfData.Linha(true, List.of(
                    new LaudoPdfData.Celula("30–39 anos"),
                    new LaudoPdfData.Celula("< 31"),
                    new LaudoPdfData.Celula("31–35"),
                    new LaudoPdfData.Celula("35–40"),
                    new LaudoPdfData.Celula("40–44", true, ClassificacaoPalette.BOM, "#FFFFFF"),
                    new LaudoPdfData.Celula("≥ 44")
                ))
            ));
    }

    private static LaudoPdfData.Tabela tabelaImcExemplo() {
        return new LaudoPdfData.Tabela(true,
            List.of("Classificação", "Faixa (kg/m²)"),
            List.of(
                new LaudoPdfData.Linha(false, List.of(
                    new LaudoPdfData.Celula("Abaixo do peso"),
                    new LaudoPdfData.Celula("< 18,5")
                )),
                new LaudoPdfData.Linha(false, List.of(
                    new LaudoPdfData.Celula("Normal"),
                    new LaudoPdfData.Celula("18,5–25")
                )),
                new LaudoPdfData.Linha(true, List.of(
                    new LaudoPdfData.Celula("Sobrepeso", true, ClassificacaoPalette.ATENCAO, "#0f172a"),
                    new LaudoPdfData.Celula("25–30")
                )),
                new LaudoPdfData.Linha(false, List.of(
                    new LaudoPdfData.Celula("Obesidade I"),
                    new LaudoPdfData.Celula("30–35")
                )),
                new LaudoPdfData.Linha(false, List.of(
                    new LaudoPdfData.Celula("Obesidade II"),
                    new LaudoPdfData.Celula("35–40")
                )),
                new LaudoPdfData.Linha(false, List.of(
                    new LaudoPdfData.Celula("Obesidade III"),
                    new LaudoPdfData.Celula("≥ 40")
                ))
            ));
    }

    private static LaudoPdfData.Tabela tabelaBioExemplo() {
        return new LaudoPdfData.Tabela(false,
            List.of("Idade", "Atleta", "Excelente", "Bom", "Médio", "Abaixo da média", "Risco"),
            List.of(
                new LaudoPdfData.Linha(false, List.of(
                    new LaudoPdfData.Celula("18–29 anos"),
                    new LaudoPdfData.Celula("2–10"),
                    new LaudoPdfData.Celula("10–12"),
                    new LaudoPdfData.Celula("12–16"),
                    new LaudoPdfData.Celula("16–19"),
                    new LaudoPdfData.Celula("19–23"),
                    new LaudoPdfData.Celula("≥ 23")
                )),
                new LaudoPdfData.Linha(true, List.of(
                    new LaudoPdfData.Celula("30–39 anos"),
                    new LaudoPdfData.Celula("2–11,3"),
                    new LaudoPdfData.Celula("11,3–13,8"),
                    new LaudoPdfData.Celula("13,8–17,4", true, ClassificacaoPalette.BOM, "#FFFFFF"),
                    new LaudoPdfData.Celula("17,4–20,4"),
                    new LaudoPdfData.Celula("20,4–24,1"),
                    new LaudoPdfData.Celula("≥ 24,1")
                ))
            ));
    }

    private static String bodyOf(String html) {
        int start = html.indexOf("<body>");
        return start >= 0 ? html.substring(start) : html;
    }

    private static LaudoPdfData laudoGenerico(String cliente,
                                              String protocolo,
                                              String observacoes,
                                              String classificacao,
                                              String qrDataUri,
                                              List<LaudoPdfData.Medida> medidas) {
        String codigo = "codigo-vo2";
        String url = "https://app.proinsight.test/v/" + codigo;
        return new LaudoPdfData(
            codigo,
            cliente,
            "12/03/1988",
            "15/11/2026",
            protocolo,
            "Avaliação cardiorrespiratória",
            "42,4",
            "mL/kg/min",
            classificacao,
            medidas,
            observacoes,
            "Carlos Avaliador",
            "123456-G/SP",
            "assinatura-teste",
            "15/11/2026 10:00",
            qrDataUri,
            url,
            null
        );
    }

    private static SpringTemplateEngine templateEngine() {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setCharacterEncoding("UTF-8");
        resolver.setTemplateMode("HTML");

        SpringTemplateEngine templateEngine = new SpringTemplateEngine();
        templateEngine.setTemplateResolver(resolver);
        return templateEngine;
    }

    private static List<String> fontNames(PDDocument document) throws IOException {
        List<String> names = new ArrayList<>();
        for (PDPage page : document.getPages()) {
            for (COSName fontName : page.getResources().getFontNames()) {
                PDFont font = page.getResources().getFont(fontName);
                if (font.getFontDescriptor() != null) {
                    names.add(font.getFontDescriptor().getFontName());
                }
            }
        }
        return names;
    }

    private static void gravarAmostra(String nome, String html, byte[] pdf) {
        String destino = System.getProperty("laudo.visual.output");
        if (destino == null || destino.isBlank()) {
            return;
        }
        try {
            Path diretorio = Path.of(destino);
            Files.createDirectories(diretorio);
            Files.writeString(diretorio.resolve(nome + ".html"), html);
            Files.write(diretorio.resolve(nome + ".pdf"), pdf);
        } catch (IOException ex) {
            throw new IllegalStateException("Nao foi possivel gravar a amostra visual do laudo", ex);
        }
    }
}

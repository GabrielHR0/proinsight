package com.prosup.proinsight.service.laudo;

import com.prosup.proinsight.api.dto.response.LaudoPdfData;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

class LaudoPdfRendererTest {

    @Test
    @DisplayName("renderiza o template Thymeleaf do laudo em um PDF valido")
    void renderizaTemplateEmPdf() {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setCharacterEncoding("UTF-8");
        resolver.setTemplateMode("HTML");

        SpringTemplateEngine templateEngine = new SpringTemplateEngine();
        templateEngine.setTemplateResolver(resolver);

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

        assertThat(html).contains("Maria Silva", "Bioimpedancia", "72,4 kg", "codigo-teste");

        byte[] pdf = new LaudoPdfRenderer().render(html);

        assertThat(pdf).isNotEmpty();
        assertThat(new String(pdf, 0, 5)).isEqualTo("%PDF-");
    }

    @Test
    @DisplayName("renderiza o template Cooper com regua e grafico SVG inline")
    void renderizaTemplateCooperComSvg() throws Exception {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setCharacterEncoding("UTF-8");
        resolver.setTemplateMode("HTML");

        SpringTemplateEngine templateEngine = new SpringTemplateEngine();
        templateEngine.setTemplateResolver(resolver);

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
            )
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

        assertThat(html).contains("Teste de Cooper", "Régua de referência", "<svg",
            "viewBox=\"0 0 1000 112\"", "viewBox=\"0 0 1000 310\"", "legend-label",
            "legend-range");

        byte[] pdf = new LaudoPdfRenderer().render(html);

        assertThat(pdf).isNotEmpty();
        assertThat(new String(pdf, 0, 5)).isEqualTo("%PDF-");
        assertThat(pdf.length).isGreaterThan(8_000);
        try (PDDocument documento = PDDocument.load(pdf)) {
            assertThat(documento.getNumberOfPages()).isEqualTo(1);
        }

        gravarAmostra("laudo-cooper", html, pdf);
    }

    @Test
    @DisplayName("renderiza o template IMC com regua SVG e medidas antropometricas")
    void renderizaTemplateImcComSvg() throws Exception {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setCharacterEncoding("UTF-8");
        resolver.setTemplateMode("HTML");

        SpringTemplateEngine templateEngine = new SpringTemplateEngine();
        templateEngine.setTemplateResolver(resolver);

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
            )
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

        assertThat(html).contains("Índice de Massa Corporal", "Régua normativa", "<svg",
            "viewBox=\"0 0 1000 112\"", "kg/m²", "Sobrepeso", "18,5", "IMC = massa corporal")
            .doesNotContain("Frequência cardíaca durante o teste");

        byte[] pdf = new LaudoPdfRenderer().render(html);

        assertThat(pdf).isNotEmpty();
        assertThat(new String(pdf, 0, 5)).isEqualTo("%PDF-");
        assertThat(pdf.length).isGreaterThan(8_000);
        try (PDDocument documento = PDDocument.load(pdf)) {
            assertThat(documento.getNumberOfPages()).isEqualTo(1);
        }

        gravarAmostra("laudo-imc", html, pdf);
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

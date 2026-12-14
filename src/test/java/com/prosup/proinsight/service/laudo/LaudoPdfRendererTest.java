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

        gravarAmostra(html, pdf);
    }

    private static void gravarAmostra(String html, byte[] pdf) {
        String destino = System.getProperty("laudo.visual.output");
        if (destino == null || destino.isBlank()) {
            return;
        }
        try {
            Path diretorio = Path.of(destino);
            Files.createDirectories(diretorio);
            Files.writeString(diretorio.resolve("laudo-cooper.html"), html);
            Files.write(diretorio.resolve("laudo-cooper.pdf"), pdf);
        } catch (IOException ex) {
            throw new IllegalStateException("Nao foi possivel gravar a amostra visual do laudo", ex);
        }
    }
}

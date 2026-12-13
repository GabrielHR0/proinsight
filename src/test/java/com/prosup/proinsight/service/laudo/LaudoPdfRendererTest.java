package com.prosup.proinsight.service.laudo;

import com.prosup.proinsight.api.dto.response.LaudoPdfData;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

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
            "https://app.proinsight.test/v/codigo-teste"
        );

        Context context = new Context(Locale.forLanguageTag("pt-BR"));
        context.setVariable("laudo", dados);
        String html = templateEngine.process("laudo", context);

        assertThat(html).contains("Maria Silva", "Bioimpedancia", "72,4 kg", "codigo-teste");

        byte[] pdf = new LaudoPdfRenderer().render(html);

        assertThat(pdf).isNotEmpty();
        assertThat(new String(pdf, 0, 5)).isEqualTo("%PDF-");
    }
}

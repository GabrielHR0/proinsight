package com.prosup.proinsight.service.laudo;

import com.prosup.proinsight.api.dto.response.LaudoPdfData;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SvgChartRendererTest {

    private final SvgChartRenderer renderer = new SvgChartRenderer();

    @Test
    @DisplayName("gera regua com faixas, marcador e limites formatados")
    void geraReguaComMarcador() {
        LaudoPdfData.Referencia referencia = new LaudoPdfData.Referencia(
            "Régua Cooper",
            "m",
            "Masculino · 36 anos",
            2400.0,
            0.0,
            3360.0,
            List.of(
                new LaudoPdfData.Faixa("Muito ruim", 0.0, 1600.0, ClassificacaoPalette.RISCO, false),
                new LaudoPdfData.Faixa("Bom", 1600.0, 2800.0, ClassificacaoPalette.BOM, true)
            )
        );

        String svg = renderer.regua(referencia);

        assertThat(svg)
            .contains("<svg", "viewBox=\"0 0 1000 112\"")
            .contains("Muito ruim", "Bom")
            .contains("2.400 m")
            .contains("1.600", "2.800");
    }

    @Test
    @DisplayName("gera regua IMC com limites decimais e unidade metro quadrado")
    void geraReguaImc() {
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

        String svg = renderer.regua(referencia);

        assertThat(svg)
            .contains("<svg", "viewBox=\"0 0 1000 112\"")
            .contains("Abaixo do peso", "Sobrepeso")
            .contains("18,5", "26 kg/m²")
            .contains("40", "48");
    }

    @Test
    @DisplayName("escapa texto das faixas para nao quebrar o XML")
    void escapaTextoDasFaixas() {
        LaudoPdfData.Referencia referencia = new LaudoPdfData.Referencia(
            "Régua",
            "m",
            null,
            10.0,
            0.0,
            20.0,
            List.of(new LaudoPdfData.Faixa("<script>alert(1)</script>", 0.0, 20.0,
                ClassificacaoPalette.NEUTRO, false))
        );

        String svg = renderer.regua(referencia);

        assertThat(svg).doesNotContain("<script>").contains("&lt;script&gt;");
    }

    @Test
    @DisplayName("gera grafico de FC com eixo, area e ultimo valor")
    void geraGraficoDeFrequenciaCardiaca() {
        String svg = renderer.linhaFc(List.of(
            new SvgChartRenderer.Ponto(0, 88),
            new SvgChartRenderer.Ponto(180, 128),
            new SvgChartRenderer.Ponto(360, 152),
            new SvgChartRenderer.Ponto(720, 174)
        ));

        assertThat(svg)
            .contains("<svg", "viewBox=\"0 0 1000 310\"")
            .contains("<polyline", "<path")
            .contains("174 bpm")
            .contains("00:00", "12:00");
    }

    @Test
    @DisplayName("nao gera grafico com menos de dois pontos validos")
    void naoGeraGraficoComMenosDeDoisPontos() {
        assertThat(renderer.linhaFc(List.of())).isNull();
        assertThat(renderer.linhaFc(List.of(new SvgChartRenderer.Ponto(0, 90)))).isNull();
        assertThat(renderer.linhaFc(List.of(
            new SvgChartRenderer.Ponto(0, 90),
            new SvgChartRenderer.Ponto(10, 0)
        ))).isNull();
    }
}

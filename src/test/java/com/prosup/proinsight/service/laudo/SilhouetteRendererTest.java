package com.prosup.proinsight.service.laudo;

import com.prosup.proinsight.domain.enums.Sexo;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SilhouetteRendererTest {

    private final SilhouetteRenderer renderer = new SilhouetteRenderer();

    @Test
    @DisplayName("renderiza silhueta frontal masculina em SVG inline com traco do blueprint")
    void renderizaFrenteMasculina() {
        String svg = renderer.frente(Sexo.MASCULINO);

        assertThat(svg)
            .contains("<svg", "viewBox=\"0 0 160 280\"", "aria-label=\"Silhueta frontal\"",
                "fill=\"#f1f5f9\"", "stroke=\"#94a3b8\"", "stroke-width=\"1\"")
            .doesNotContain("stroke-dasharray");
        assertThat(svg).isEqualTo(renderer.frente(Sexo.MASCULINO));
    }

    @Test
    @DisplayName("diferencia silhuetas feminina e masculina")
    void diferenciaSilhuetasPorSexo() {
        assertThat(renderer.frente(Sexo.FEMININO))
            .isNotEqualTo(renderer.frente(Sexo.MASCULINO));
        assertThat(renderer.costas(Sexo.FEMININO))
            .isNotEqualTo(renderer.costas(Sexo.MASCULINO));
    }

    @Test
    @DisplayName("renderiza silhueta dorsal com linha de coluna e escapulas")
    void renderizaCostasComDetalhesDorsais() {
        String svg = renderer.costas(Sexo.MASCULINO);

        assertThat(svg)
            .contains("<svg", "viewBox=\"0 0 160 280\"", "aria-label=\"Silhueta dorsal\"",
                "stroke-dasharray=\"3 4\"", "M66 64 L72 80 M94 64 L88 80\"");
    }
}

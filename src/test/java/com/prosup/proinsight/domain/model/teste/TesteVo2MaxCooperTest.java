package com.prosup.proinsight.domain.model.teste;

import com.prosup.proinsight.domain.DadosAvaliacao;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class TesteVo2MaxCooperTest {

    @Test
    @DisplayName("Deve calcular VO2max normal para distâncias acima do limiar")
    void deveCalcularVo2Normal() {
        var cooper = new TesteVo2MaxCooper(2400);
        // (2400 - 504.9) / 44.73 = 1895.1 / 44.73 ≈ 42.367
        Double vo2 = cooper.calcularVo2Max(new DadosAvaliacao());
        assertThat(vo2).isNotNull();
        assertThat(vo2).isCloseTo(42.367, within(0.01));
    }

    @Test
    @DisplayName("Deve aplicar o piso fisiológico de 3.5 mL/kg/min (1 MET) para distâncias abaixo de 505m")
    void deveAplicarPisoFisiologicoParaDistanciasBaixas() {
        var cooper400 = new TesteVo2MaxCooper(400);
        assertThat(cooper400.calcularVo2Max(new DadosAvaliacao())).isEqualTo(3.5);

        var cooper100 = new TesteVo2MaxCooper(100);
        assertThat(cooper100.calcularVo2Max(new DadosAvaliacao())).isEqualTo(3.5);

        var cooper0 = new TesteVo2MaxCooper(0);
        assertThat(cooper0.calcularVo2Max(new DadosAvaliacao())).isEqualTo(3.5);
    }

    @Test
    @DisplayName("Deve retornar null quando distância for null")
    void deveRetornarNullParaDistanciaNula() {
        var cooper = new TesteVo2MaxCooper(null);
        assertThat(cooper.calcularVo2Max(new DadosAvaliacao())).isNull();
    }
}

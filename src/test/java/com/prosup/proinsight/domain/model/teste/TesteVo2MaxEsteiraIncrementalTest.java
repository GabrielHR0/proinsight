package com.prosup.proinsight.domain.model.teste;

import com.prosup.proinsight.domain.DadosAvaliacao;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class TesteVo2MaxEsteiraIncrementalTest {

    @Test
    @DisplayName("Caminhada plana (<= 6 km/h, 0% inclinação) aplica componente horizontal do ACSM")
    void caminhadaPlana() {
        var teste = new TesteVo2MaxEsteiraIncremental(6.0, 0.0);
        // v = 6.0 km/h = 100.0 m/min
        // VO2 = (0.1 * 100) + (1.8 * 100 * 0) + 3.5 = 10.0 + 3.5 = 13.5
        Double vo2 = teste.calcularVo2Max(new DadosAvaliacao());
        assertThat(vo2).isNotNull();
        assertThat(vo2).isCloseTo(13.5, within(0.001));
    }

    @Test
    @DisplayName("Caminhada inclinada (<= 6 km/h, 2% inclinação) aplica componentes horizontal e vertical do ACSM")
    void caminhadaInclinada() {
        var teste = new TesteVo2MaxEsteiraIncremental(6.0, 2.0);
        // v = 6.0 km/h = 100.0 m/min, inclinação = 0.02
        // VO2 = (0.1 * 100) + (1.8 * 100 * 0.02) + 3.5 = 10.0 + 3.6 + 3.5 = 17.1
        Double vo2 = teste.calcularVo2Max(new DadosAvaliacao());
        assertThat(vo2).isNotNull();
        assertThat(vo2).isCloseTo(17.1, within(0.001));
    }

    @Test
    @DisplayName("Corrida plana (> 6 km/h, 0% inclinação) aplica componente horizontal do ACSM")
    void corridaPlana() {
        var teste = new TesteVo2MaxEsteiraIncremental(10.0, 0.0);
        // v = 10.0 km/h = 166.6667 m/min
        // VO2 = (0.2 * 166.6667) + 3.5 = 33.3333 + 3.5 = 36.8333
        Double vo2 = teste.calcularVo2Max(new DadosAvaliacao());
        assertThat(vo2).isNotNull();
        assertThat(vo2).isCloseTo(36.833, within(0.01));
    }

    @Test
    @DisplayName("Corrida inclinada (> 6 km/h, 5% inclinação) aplica componentes horizontal e vertical de corrida do ACSM")
    void corridaInclinada() {
        var teste = new TesteVo2MaxEsteiraIncremental(12.0, 5.0);
        // v = 12.0 km/h = 200.0 m/min, inclinação = 0.05
        // VO2 = (0.2 * 200) + (0.9 * 200 * 0.05) + 3.5 = 40.0 + 9.0 + 3.5 = 52.5
        Double vo2 = teste.calcularVo2Max(new DadosAvaliacao());
        assertThat(vo2).isNotNull();
        assertThat(vo2).isCloseTo(52.5, within(0.001));
    }

    @Test
    @DisplayName("Retorna null quando velocidade é null")
    void velocidadeNula() {
        var teste = new TesteVo2MaxEsteiraIncremental(null, 5.0);
        assertThat(teste.calcularVo2Max(new DadosAvaliacao())).isNull();
    }
}

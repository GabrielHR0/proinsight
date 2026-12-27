package com.prosup.proinsight.service;

import com.prosup.proinsight.api.dto.response.NivelReferenciaResponse;
import com.prosup.proinsight.api.dto.response.ReferenciaClassificacaoResponse;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ReferenciaClassificacaoServiceTest {

    private final ReferenciaClassificacaoService service = new ReferenciaClassificacaoService();

    @Test
    void deveClassificarRespeitandoLimitesExclusivosEInclusivos() {
        ReferenciaClassificacaoResponse referencia = new ReferenciaClassificacaoResponse(
            null, null, null, List.of(
                nivel("BAIXO", null, 10.0, null, "EXCLUSIVO"),
                nivel("NORMAL", 10.0, 20.0, "INCLUSIVO", "EXCLUSIVO"),
                nivel("ALTO", 20.0, null, "INCLUSIVO", null)
            )
        );

        assertThat(service.classificar(referencia, 9.99)).isEqualTo("BAIXO");
        assertThat(service.classificar(referencia, 10.0)).isEqualTo("NORMAL");
        assertThat(service.classificar(referencia, 19.99)).isEqualTo("NORMAL");
        assertThat(service.classificar(referencia, 20.0)).isEqualTo("ALTO");
        assertThat(service.classificar(referencia, 150.0)).isEqualTo("ALTO");
    }

    @Test
    void deveAceitarSimbolosETiposEmInglesSemDiferenciarMaiusculas() {
        ReferenciaClassificacaoResponse simbolos = new ReferenciaClassificacaoResponse(
            null, null, null, List.of(
                nivel("INFERIOR", null, 10.0, null, "<="),
                nivel("INTERMEDIARIO", 10.0, 20.0, ">", "<"),
                nivel("SUPERIOR", 20.0, null, ">=", null)
            )
        );
        assertThat(service.classificar(simbolos, 10.0)).isEqualTo("INFERIOR");
        assertThat(service.classificar(simbolos, 10.01)).isEqualTo("INTERMEDIARIO");
        assertThat(service.classificar(simbolos, 20.0)).isEqualTo("SUPERIOR");

        ReferenciaClassificacaoResponse ingles = new ReferenciaClassificacaoResponse(
            null, null, null, List.of(
                nivel("FAIXA", 10.0, 20.0, " exclusive ", "INCLUSIVE")
            )
        );
        assertThat(service.classificar(ingles, 10.0)).isNull();
        assertThat(service.classificar(ingles, 20.0)).isEqualTo("FAIXA");
    }

    @Test
    void deveRetornarPrimeiraClassificacaoValidaQueAtendeAoValor() {
        ReferenciaClassificacaoResponse referencia = new ReferenciaClassificacaoResponse(
            null, null, null, List.of(
                nivel(" ", null, 100.0, null, null),
                nivel("PRIMEIRA", 0.0, 100.0, null, null),
                nivel("SEGUNDA", 0.0, 100.0, null, null)
            )
        );

        assertThat(service.classificar(referencia, 50.0)).isEqualTo("PRIMEIRA");
    }

    @Test
    void deveRetornarNullParaEntradasInvalidasOuSemCorrespondencia() {
        ReferenciaClassificacaoResponse referencia = new ReferenciaClassificacaoResponse(
            null, null, null, List.of(nivel("FAIXA", 10.0, 20.0, "INCLUSIVO", "INCLUSIVO"))
        );

        assertThat(service.classificar(null, 15.0)).isNull();
        assertThat(service.classificar(new ReferenciaClassificacaoResponse(null, null, null, null), 15.0))
            .isNull();
        assertThat(service.classificar(referencia, null)).isNull();
        assertThat(service.classificar(referencia, Double.NaN)).isNull();
        assertThat(service.classificar(referencia, Double.POSITIVE_INFINITY)).isNull();
        assertThat(service.classificar(referencia, 5.0)).isNull();
        assertThat(service.classificar(referencia, 25.0)).isNull();
    }

    private static NivelReferenciaResponse nivel(String classificacao, Double min, Double max,
                                                  String tipoMin, String tipoMax) {
        return new NivelReferenciaResponse(
            classificacao, classificacao, min, max, tipoMin, tipoMax);
    }
}

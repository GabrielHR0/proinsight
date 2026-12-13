package com.prosup.proinsight.controller;

import com.prosup.proinsight.api.controller.api.v1.LaudoController;
import com.prosup.proinsight.api.dto.response.LaudoVerificacaoResponse;
import com.prosup.proinsight.service.laudo.LaudoService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LaudoControllerTest {

    private final LaudoService laudoService = mock(LaudoService.class);
    private final LaudoController controller = new LaudoController(laudoService);

    @Test
    @DisplayName("Retorna PDF com Content-Disposition inline e cache desabilitado")
    void retornaPdf() {
        when(laudoService.gerarPdf("av-1")).thenReturn("%PDF-teste".getBytes(StandardCharsets.UTF_8));

        ResponseEntity<byte[]> response = controller.baixarPdf("av-1");

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PDF);
        assertThat(response.getHeaders().getFirst("Content-Disposition")).contains("laudo-av-1.pdf");
        assertThat(response.getHeaders().getCacheControl()).contains("no-store");
        assertThat(new String(response.getBody(), StandardCharsets.UTF_8)).isEqualTo("%PDF-teste");
    }

    @Test
    @DisplayName("Retorna verificacao publica sem cache")
    void retornaVerificacao() {
        LaudoVerificacaoResponse verificacao = new LaudoVerificacaoResponse(
            "codigo", "Maria", "Bioimpedancia", "09/12/2026", "Composicao corporal",
            28.5, "%", "ELEVADO", "Carlos", "123456-G/SP",
            "09/12/2026 12:00", "assinatura", true
        );
        when(laudoService.verificar("codigo")).thenReturn(verificacao);

        ResponseEntity<LaudoVerificacaoResponse> response = controller.verificar("codigo");

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).isEqualTo(verificacao);
        assertThat(response.getHeaders().getCacheControl()).contains("no-store");
    }
}

package com.prosup.proinsight.service.handler;

import com.prosup.proinsight.api.dto.request.AvaliacaoBioimpedanciaRequest;
import com.prosup.proinsight.domain.enums.Protocolo;
import com.prosup.proinsight.infrastructure.persistence.document.AvaliacaoFisicaDocument;
import com.prosup.proinsight.infrastructure.persistence.document.MedicaoBioimpedanciaDocument;
import com.prosup.proinsight.infrastructure.persistence.document.ProtocoloAvaliacaoDocument;
import com.prosup.proinsight.infrastructure.persistence.repository.ProtocoloAvaliacaoRepository;
import com.prosup.proinsight.service.AvaliacaoService;
import com.prosup.proinsight.service.ClassificacaoBioimpedanciaService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AvaliacaoBioimpedanciaHandlerTest {

    @Mock
    private ProtocoloAvaliacaoRepository protocoloRepository;

    @Mock
    private AvaliacaoService avaliacaoService;

    @Mock
    private ClassificacaoBioimpedanciaService classificacaoService;

    private AvaliacaoBioimpedanciaHandler handler;

    @BeforeEach
    void setUp() {
        handler = new AvaliacaoBioimpedanciaHandler(protocoloRepository, avaliacaoService);
    }

    @Test
    void deveDerivarMassasEUsarProtocoloPadrao() {
        when(protocoloRepository.findById(AvaliacaoBioimpedanciaHandler.DEFAULT_PROTOCOL_ID))
            .thenReturn(Optional.of(protocoloBioimpedancia()));
        when(avaliacaoService.save(any())).thenAnswer(invocation -> {
            AvaliacaoFisicaDocument doc = invocation.getArgument(0);
            doc.setId("avaliacao-1");
            return doc;
        });

        var request = new AvaliacaoBioimpedanciaRequest(
            "cliente-1", null, "avaliador-1",
            80.0, 180, 25.0,
            null, null, 55.0, 8.0, 1700.0, 30,
            Instant.parse("2026-12-09T10:00:00Z"), "Medicao em jejum"
        );

        var response = handler.processar(request);

        assertThat(response.avaliacaoId()).isEqualTo("avaliacao-1");
        assertThat(response.protocoloId()).isEqualTo(AvaliacaoBioimpedanciaHandler.DEFAULT_PROTOCOL_ID);
        assertThat(response.protocoloNome()).isEqualTo("Bioimpedancia");
        assertThat(response.status()).isEqualTo("CONCLUIDA");
        assertThat(response.medicoes())
            .containsEntry("massaGordaKg", 20.0)
            .containsEntry("massaMagraKg", 60.0)
            .containsEntry("alturaCm", 180);

        ArgumentCaptor<AvaliacaoFisicaDocument> captor =
            ArgumentCaptor.forClass(AvaliacaoFisicaDocument.class);
        verify(avaliacaoService).save(captor.capture());

        var salvo = captor.getValue();
        assertThat(salvo.getClienteId()).isEqualTo("cliente-1");
        assertThat(salvo.getAvaliadorId()).isEqualTo("avaliador-1");
        assertThat(salvo.getProtocoloId()).isEqualTo(AvaliacaoBioimpedanciaHandler.DEFAULT_PROTOCOL_ID);
        assertThat(salvo.getMedicoes()).hasSize(1);

        var medicao = (MedicaoBioimpedanciaDocument) salvo.getMedicoes().get(0);
        assertThat(medicao.getPesoKg()).isEqualTo(80.0);
        assertThat(medicao.getAlturaCm()).isEqualTo(180);
        assertThat(medicao.getPercentualGordura()).isEqualTo(25.0);
        assertThat(medicao.getMassaGordaKg()).isEqualTo(20.0);
        assertThat(medicao.getMassaMagraKg()).isEqualTo(60.0);
        assertThat(medicao.getAguaCorporalPercentual()).isEqualTo(55.0);
        assertThat(medicao.getGorduraVisceral()).isEqualTo(8.0);
        assertThat(medicao.getTmbKcal()).isEqualTo(1700.0);
        assertThat(medicao.getIdadeMetabolica()).isEqualTo(30);
        assertThat(medicao.getObservacoes()).isEqualTo("Medicao em jejum");
    }

    @Test
    void devePreservarMassasInformadasPeloEquipamento() {
        when(protocoloRepository.findById("protocolo_bioimpedancia"))
            .thenReturn(Optional.of(protocoloBioimpedancia()));
        when(avaliacaoService.save(any())).thenAnswer(invocation -> {
            AvaliacaoFisicaDocument doc = invocation.getArgument(0);
            doc.setId("avaliacao-2");
            return doc;
        });

        var request = new AvaliacaoBioimpedanciaRequest(
            "cliente-1", "protocolo_bioimpedancia", "avaliador-1",
            70.0, 170, 20.0,
            55.0, 15.0, null, null, null, null,
            null, null
        );

        handler.processar(request);

        ArgumentCaptor<AvaliacaoFisicaDocument> captor =
            ArgumentCaptor.forClass(AvaliacaoFisicaDocument.class);
        verify(avaliacaoService).save(captor.capture());
        var medicao = (MedicaoBioimpedanciaDocument) captor.getValue().getMedicoes().get(0);

        assertThat(medicao.getMassaMagraKg()).isEqualTo(55.0);
        assertThat(medicao.getMassaGordaKg()).isEqualTo(15.0);
    }

    @Test
    void devePersistirClassificacaoBioimpedanciaCalculada() {
        var protocolo = new ProtocoloAvaliacaoDocument(
            AvaliacaoBioimpedanciaHandler.DEFAULT_PROTOCOL_ID,
            "Bioimpedancia", "BIOIMPEDANCIA", true,
            Protocolo.BIOIMPEDANCIA, null, "classificacao_gordura_corporal"
        );
        when(protocoloRepository.findById(AvaliacaoBioimpedanciaHandler.DEFAULT_PROTOCOL_ID))
            .thenReturn(Optional.of(protocolo));
        when(classificacaoService.classificar(protocolo, "cliente-1", 25.0)).thenReturn("SOBREPESO");
        when(avaliacaoService.save(any())).thenAnswer(invocation -> {
            AvaliacaoFisicaDocument doc = invocation.getArgument(0);
            doc.setId("avaliacao-classificada");
            return doc;
        });
        handler.setClassificacaoService(classificacaoService);

        var request = new AvaliacaoBioimpedanciaRequest(
            "cliente-1", null, "avaliador-1",
            80.0, 180, 25.0,
            null, null, null, null, null, null,
            null, null
        );

        var response = handler.processar(request);

        ArgumentCaptor<AvaliacaoFisicaDocument> captor =
            ArgumentCaptor.forClass(AvaliacaoFisicaDocument.class);
        verify(avaliacaoService).save(captor.capture());
        var medicao = (MedicaoBioimpedanciaDocument) captor.getValue().getMedicoes().get(0);
        assertThat(medicao.getClassificacaoBioimpedancia()).isEqualTo("SOBREPESO");
        assertThat(response.medicoes()).containsEntry("classificacaoBioimpedancia", "SOBREPESO");
    }

    @Test
    void deveFalharQuandoProtocoloNaoExiste() {
        when(protocoloRepository.findById("protocolo_inexistente")).thenReturn(Optional.empty());

        var request = new AvaliacaoBioimpedanciaRequest(
            "cliente-1", "protocolo_inexistente", "avaliador-1",
            80.0, 180, 25.0,
            null, null, null, null, null, null,
            null, null
        );

        assertThatThrownBy(() -> handler.processar(request))
            .isInstanceOf(java.util.NoSuchElementException.class)
            .hasMessageContaining("Protocolo nao encontrado");
    }

    @Test
    void deveFalharQuandoProtocoloNaoEhDeBioimpedancia() {
        var protocolo = new ProtocoloAvaliacaoDocument(
            "protocolo_imc_oms", "IMC OMS", "IMC", true,
            Protocolo.IMC, "IMC", "classificacao_imc_oms"
        );
        when(protocoloRepository.findById("protocolo_imc_oms")).thenReturn(Optional.of(protocolo));

        var request = new AvaliacaoBioimpedanciaRequest(
            "cliente-1", "protocolo_imc_oms", "avaliador-1",
            80.0, 180, 25.0,
            null, null, null, null, null, null,
            null, null
        );

        assertThatThrownBy(() -> handler.processar(request))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("nao e de bioimpedancia");
    }

    private ProtocoloAvaliacaoDocument protocoloBioimpedancia() {
        return new ProtocoloAvaliacaoDocument(
            AvaliacaoBioimpedanciaHandler.DEFAULT_PROTOCOL_ID,
            "Bioimpedancia", "BIOIMPEDANCIA", true,
            Protocolo.BIOIMPEDANCIA, null, null
        );
    }
}

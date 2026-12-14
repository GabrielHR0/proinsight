package com.prosup.proinsight.service.laudo;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.prosup.proinsight.api.dto.response.LaudoPdfData;
import com.prosup.proinsight.api.dto.response.LaudoVerificacaoResponse;
import com.prosup.proinsight.infrastructure.persistence.document.AvaliacaoFisicaDocument;
import com.prosup.proinsight.infrastructure.persistence.document.ClienteDocument;
import com.prosup.proinsight.infrastructure.persistence.document.MedicaoBioimpedanciaDocument;
import com.prosup.proinsight.infrastructure.persistence.document.MedicaoImcDocument;
import com.prosup.proinsight.infrastructure.persistence.document.ProtocoloAvaliacaoDocument;
import com.prosup.proinsight.infrastructure.persistence.document.UserDocument;
import com.prosup.proinsight.infrastructure.persistence.repository.AvaliacaoFisicaRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.ClienteRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.ProtocoloAvaliacaoRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.UserRepository;
import com.prosup.proinsight.service.ClienteService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;

import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LaudoServiceTest {

    @Mock
    private AvaliacaoFisicaRepository avaliacaoRepository;
    @Mock
    private ClienteRepository clienteRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private ProtocoloAvaliacaoRepository protocoloRepository;
    @Mock
    private ClienteService clienteService;
    @Mock
    private TemplateEngine templateEngine;
    @Mock
    private QrCodeService qrCodeService;
    @Mock
    private LaudoPdfRenderer pdfRenderer;
    @Mock
    private LaudoVisualBuilder visualBuilder;

    private LaudoService laudoService;

    @BeforeEach
    void setUp() {
        ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
        laudoService = new LaudoService(
            avaliacaoRepository,
            clienteRepository,
            userRepository,
            protocoloRepository,
            clienteService,
            templateEngine,
            qrCodeService,
            pdfRenderer,
            visualBuilder,
            objectMapper,
            "https://app.proinsight.test/v",
            "test-secret"
        );
    }

    @Test
    @DisplayName("gerarPdf cria codigo e assinatura uma unica vez e renderiza o template")
    void gerarPdfCriaCodigoEAssinatura() {
        AvaliacaoFisicaDocument avaliacao = avaliacao();
        ClienteDocument cliente = cliente();
        UserDocument avaliador = avaliador();
        ProtocoloAvaliacaoDocument protocolo = protocolo();

        when(avaliacaoRepository.findById("av-1")).thenReturn(Optional.of(avaliacao));
        when(clienteService.validarAcessoCliente("cliente-1")).thenReturn(cliente);
        when(userRepository.findById("user-1")).thenReturn(Optional.of(avaliador));
        when(protocoloRepository.findById("protocolo_bioimpedancia")).thenReturn(Optional.of(protocolo));
        when(qrCodeService.gerarDataUri(anyString())).thenReturn("data:image/png;base64,abc");
        when(visualBuilder.construir(any(), any(), any(), any())).thenReturn(visual());
        when(templateEngine.process(eq("laudo"), any(Context.class))).thenReturn("<html>laudo</html>");
        when(pdfRenderer.render("<html>laudo</html>")).thenReturn(new byte[]{1, 2, 3});
        when(avaliacaoRepository.save(any(AvaliacaoFisicaDocument.class))).thenAnswer(inv -> inv.getArgument(0));

        byte[] pdf = laudoService.gerarPdf("av-1");

        assertThat(pdf).containsExactly(1, 2, 3);
        assertThat(avaliacao.getVerificationCode()).isNotBlank();
        assertThat(avaliacao.getLaudoSignature()).hasSize(64);
        assertThat(avaliacao.getLaudoEmitidoEm()).isNotNull();
        verify(avaliacaoRepository).save(avaliacao);
        verify(qrCodeService).gerarDataUri("https://app.proinsight.test/v/" + avaliacao.getVerificationCode());
    }

    @Test
    @DisplayName("observacoes ficam apenas no bloco de notas e nao duplicam na tabela de medidas")
    void observacoesNaoDuplicamNaTabela() {
        AvaliacaoFisicaDocument avaliacao = avaliacao();
        when(avaliacaoRepository.findById("av-1")).thenReturn(Optional.of(avaliacao));
        when(clienteService.validarAcessoCliente("cliente-1")).thenReturn(cliente());
        when(userRepository.findById("user-1")).thenReturn(Optional.of(avaliador()));
        when(protocoloRepository.findById("protocolo_bioimpedancia")).thenReturn(Optional.of(protocolo()));
        when(qrCodeService.gerarDataUri(anyString())).thenReturn("data:image/png;base64,abc");
        when(visualBuilder.construir(any(), any(), any(), any())).thenReturn(visual());
        when(pdfRenderer.render(anyString())).thenReturn(new byte[]{1});
        when(avaliacaoRepository.save(any(AvaliacaoFisicaDocument.class))).thenAnswer(inv -> inv.getArgument(0));

        ArgumentCaptor<Context> contextCaptor = ArgumentCaptor.forClass(Context.class);
        when(templateEngine.process(eq("laudo"), contextCaptor.capture())).thenReturn("<html>laudo</html>");

        laudoService.gerarPdf("av-1");

        LaudoPdfData dados = (LaudoPdfData) contextCaptor.getValue().getVariable("laudo");
        assertThat(dados.medidas())
            .isNotEmpty()
            .noneMatch(medida -> "Observacoes".equals(medida.rotulo()));
        assertThat(dados.observacoes()).isNotBlank();
    }

    @Test
    @DisplayName("verificar retorna dados publicos e integridade da assinatura")
    void verificarRetornaIntegridade() {
        AvaliacaoFisicaDocument avaliacao = avaliacao();
        when(avaliacaoRepository.findById("av-1")).thenReturn(Optional.of(avaliacao));
        when(clienteService.validarAcessoCliente("cliente-1")).thenReturn(cliente());
        when(userRepository.findById("user-1")).thenReturn(Optional.of(avaliador()));
        when(protocoloRepository.findById("protocolo_bioimpedancia")).thenReturn(Optional.of(protocolo()));
        when(qrCodeService.gerarDataUri(anyString())).thenReturn("data:image/png;base64,abc");
        when(visualBuilder.construir(any(), any(), any(), any())).thenReturn(visual());
        when(templateEngine.process(eq("laudo"), any(Context.class))).thenReturn("<html>laudo</html>");
        when(pdfRenderer.render(anyString())).thenReturn(new byte[]{1});
        when(avaliacaoRepository.save(any(AvaliacaoFisicaDocument.class))).thenAnswer(inv -> inv.getArgument(0));

        laudoService.gerarPdf("av-1");
        when(clienteRepository.findById("cliente-1")).thenReturn(Optional.of(cliente()));
        when(avaliacaoRepository.findByVerificationCode(avaliacao.getVerificationCode()))
            .thenReturn(Optional.of(avaliacao));

        LaudoVerificacaoResponse response = laudoService.verificar(avaliacao.getVerificationCode());

        assertThat(response.integro()).isTrue();
        assertThat(response.clienteNome()).isEqualTo("Maria Silva");
        assertThat(response.protocoloNome()).isEqualTo("Bioimpedancia");
        assertThat(response.avaliadorCref()).isEqualTo("123456-G/SP");
        assertThat(response.valor()).isEqualTo(28.5);
        assertThat(response.unidade()).isEqualTo("%");
    }

    @Test
    @DisplayName("unidade principal do IMC usa metro quadrado")
    void unidadePrincipalImcUsaMetroQuadrado() {
        MedicaoImcDocument medicao = new MedicaoImcDocument();
        medicao.setImcCalculado(26.0);

        assertThat(LaudoService.unidadePrincipal(medicao)).isEqualTo("kg/m²");
    }

    @Test
    @DisplayName("verificar rejeita codigo inexistente")
    void verificarCodigoInexistente() {
        when(avaliacaoRepository.findByVerificationCode("nao-existe")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> laudoService.verificar("nao-existe"))
            .isInstanceOf(NoSuchElementException.class)
            .hasMessageContaining("Laudo nao encontrado");
    }

    private static AvaliacaoFisicaDocument avaliacao() {
        MedicaoBioimpedanciaDocument medicao = new MedicaoBioimpedanciaDocument();
        medicao.setPesoKg(72.4);
        medicao.setAlturaCm(170);
        medicao.setPercentualGordura(28.5);
        medicao.setMassaMagraKg(51.8);
        medicao.setMassaGordaKg(20.6);
        medicao.setObservacoes("Excelente evolucao nos ultimos 90 dias, com perda de massa adiposa e manutencao da massa magra.");

        AvaliacaoFisicaDocument avaliacao = new AvaliacaoFisicaDocument();
        avaliacao.setId("av-1");
        avaliacao.setClienteId("cliente-1");
        avaliacao.setAvaliadorId("user-1");
        avaliacao.setProtocoloId("protocolo_bioimpedancia");
        avaliacao.setAcademiaId("academia-1");
        avaliacao.setCreatedAt(Instant.parse("2026-12-09T12:00:00Z"));
        avaliacao.setMedicoes(List.of(medicao));
        return avaliacao;
    }

    private static ClienteDocument cliente() {
        ClienteDocument cliente = new ClienteDocument();
        cliente.setId("cliente-1");
        cliente.setFullName("Maria Silva");
        cliente.setAcademiaId("academia-1");
        return cliente;
    }

    private static UserDocument avaliador() {
        UserDocument avaliador = new UserDocument();
        avaliador.setId("user-1");
        avaliador.setUserName("Carlos Avaliador");
        avaliador.setCref("123456-G/SP");
        return avaliador;
    }

    private static ProtocoloAvaliacaoDocument protocolo() {
        ProtocoloAvaliacaoDocument protocolo = new ProtocoloAvaliacaoDocument();
        protocolo.setId("protocolo_bioimpedancia");
        protocolo.setNome("Bioimpedancia");
        return protocolo;
    }

    private static LaudoPdfData.Visual visual() {
        return new LaudoPdfData.Visual(
            "laudo",
            null,
            null,
            "Elevado",
            ClassificacaoPalette.RISCO,
            null,
            null,
            null
        );
    }
}

package com.prosup.proinsight.service;

import com.prosup.proinsight.config.TenantContext;
import com.prosup.proinsight.infrastructure.persistence.document.AvaliacaoFisicaDocument;
import com.prosup.proinsight.infrastructure.persistence.document.ClienteDocument;
import com.prosup.proinsight.infrastructure.persistence.document.TenantDocument;
import com.prosup.proinsight.infrastructure.persistence.document.TenantType;
import com.prosup.proinsight.infrastructure.persistence.document.UserDocument;
import com.prosup.proinsight.infrastructure.persistence.repository.AvaliacaoFisicaRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.ClienteRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.TenantRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.UserRepository;
import com.prosup.proinsight.infrastructure.transaction.AfterCommitExecutor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AvaliacaoServiceTest {

    @Mock private ClienteRepository clienteRepository;
    @Mock private UserRepository userRepository;
    @Mock private AvaliacaoFisicaRepository avaliacaoFisicaRepository;
    @Mock private HistoricoAvaliacoesService historicoAvaliacoesService;
    @Mock private AfterCommitExecutor afterCommitExecutor;
    @Mock private TenantService tenantService;
    @Mock private ClienteService clienteService;
    @Mock private TenantRepository tenantRepository;

    private AvaliacaoService avaliacaoService;

    @BeforeEach
    void setUp() {
        avaliacaoService = new AvaliacaoService(
                clienteRepository, userRepository, avaliacaoFisicaRepository,
                historicoAvaliacoesService, afterCommitExecutor, tenantService);
        avaliacaoService.setTenantRepository(tenantRepository);
        lenient().doAnswer(inv -> {
            ((Runnable) inv.getArgument(0)).run();
            return null;
        }).when(afterCommitExecutor).execute(any(Runnable.class));
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("rejeita save em HTTP quando TenantContext está ausente")
    void rejeitaEmHttpSemTenantContext() {
        TenantContext.setInHttpRequest(true);

        var doc = new AvaliacaoFisicaDocument();
        doc.setClienteId("cli-1");
        doc.setAvaliadorId("eval-1");

        assertThatThrownBy(() -> avaliacaoService.save(doc))
                .isInstanceOf(AccessDeniedException.class);

        verify(tenantService, never()).checkAndConsumeQuota(any(), any());
        verify(avaliacaoFisicaRepository, never()).save(any());
    }

    @Test
    @DisplayName("rejeita save cross-tenant quando cliente pertence a outra academia")
    void rejeitaCrossTenant() {
        TenantContext.setInHttpRequest(true);
        TenantContext.setAcademiaId("acad-b");

        var cliente = new ClienteDocument();
        cliente.setId("cli-a");
        cliente.setAcademiaId("acad-a");
        when(clienteRepository.findById("cli-a")).thenReturn(Optional.of(cliente));

        var doc = new AvaliacaoFisicaDocument();
        doc.setClienteId("cli-a");
        doc.setAvaliadorId("eval-b");

        assertThatThrownBy(() -> avaliacaoService.save(doc))
                .isInstanceOf(AccessDeniedException.class);

        verify(tenantService, never()).checkAndConsumeQuota(any(), any());
        verify(avaliacaoFisicaRepository, never()).save(any());
    }

    @Test
    @DisplayName("propaga AccessDeniedException de ClienteService quando allowStaffSharing=false")
    void propagaRestricaoAllowStaffSharing() {
        avaliacaoService.setClienteService(clienteService);
        TenantContext.setInHttpRequest(true);
        TenantContext.setAcademiaId("acad-a");

        when(clienteService.validarAcessoCliente("cli-1"))
                .thenThrow(new AccessDeniedException("Acesso restrito ao avaliador responsável"));

        var doc = new AvaliacaoFisicaDocument();
        doc.setClienteId("cli-1");
        doc.setAvaliadorId("eval-2");

        assertThatThrownBy(() -> avaliacaoService.save(doc))
                .isInstanceOf(AccessDeniedException.class);

        verify(tenantService, never()).checkAndConsumeQuota(any(), any());
        verify(avaliacaoFisicaRepository, never()).save(any());
    }

    @Test
    @DisplayName("rejeita avaliador estrangeiro antes de consumir quota")
    void rejeitaAvaliadorEstrangeiroAntesDeQuota() {
        TenantContext.setInHttpRequest(true);
        TenantContext.setAcademiaId("acad-a");

        var cliente = new ClienteDocument();
        cliente.setId("cli-a");
        cliente.setAcademiaId("acad-a");
        when(clienteRepository.findById("cli-a")).thenReturn(Optional.of(cliente));

        var foreignEval = new UserDocument();
        foreignEval.setId("eval-b");
        foreignEval.setActive(true);
        foreignEval.setAcademiaRoles(Map.of("acad-b", Set.of("role_evaluator")));
        foreignEval.setTenantIds(Set.of("acad-b"));
        when(userRepository.findById("eval-b")).thenReturn(Optional.of(foreignEval));

        var tenantA = new TenantDocument("acad-a", TenantType.ACADEMIA, "Gym A", "gym-a", null, null, "owner-a");
        when(tenantRepository.findById("acad-a")).thenReturn(Optional.of(tenantA));

        var doc = new AvaliacaoFisicaDocument();
        doc.setClienteId("cli-a");
        doc.setAvaliadorId("eval-b");

        assertThatThrownBy(() -> avaliacaoService.save(doc))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessageContaining("Avaliador");

        verify(tenantService, never()).checkAndConsumeQuota(any(), any());
        verify(avaliacaoFisicaRepository, never()).save(any());
    }

    @Test
    @DisplayName("salva avaliação válida, consome quota e invalida histórico")
    void salvaAvaliacaoValida() {
        TenantContext.setInHttpRequest(true);
        TenantContext.setAcademiaId("acad-a");

        var cliente = new ClienteDocument();
        cliente.setId("cli-a");
        cliente.setAcademiaId("acad-a");
        when(clienteRepository.findById("cli-a")).thenReturn(Optional.of(cliente));

        var eval = new UserDocument();
        eval.setId("eval-a");
        eval.setActive(true);
        eval.setAcademiaRoles(Map.of("acad-a", Set.of("role_evaluator")));
        when(userRepository.findById("eval-a")).thenReturn(Optional.of(eval));

        var doc = new AvaliacaoFisicaDocument();
        doc.setClienteId("cli-a");
        doc.setAvaliadorId("eval-a");

        when(avaliacaoFisicaRepository.save(doc)).thenAnswer(inv -> {
            AvaliacaoFisicaDocument arg = inv.getArgument(0);
            arg.setId("av-1");
            return arg;
        });

        var saved = avaliacaoService.save(doc);

        assertThat(saved.getId()).isEqualTo("av-1");
        assertThat(saved.getAcademiaId()).isEqualTo("acad-a");
        verify(tenantService).checkAndConsumeQuota("acad-a", "avaliacoes_mes");
        verify(historicoAvaliacoesService).invalidar("cli-a");
    }
}

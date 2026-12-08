package com.prosup.proinsight.service;

import com.prosup.proinsight.config.TenantContext;
import com.prosup.proinsight.infrastructure.persistence.document.AvaliacaoFisicaDocument;
import com.prosup.proinsight.infrastructure.persistence.document.ClienteDocument;
import com.prosup.proinsight.infrastructure.persistence.document.UserDocument;
import com.prosup.proinsight.infrastructure.persistence.repository.AvaliacaoFisicaRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.ClienteRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.TenantRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.UserRepository;
import com.prosup.proinsight.infrastructure.transaction.AfterCommitExecutor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.util.NoSuchElementException;


@Service
public class AvaliacaoService {

    private final ClienteRepository clienteRepository;
    private final UserRepository userRepository;
    private final AvaliacaoFisicaRepository avaliacaoFisicaRepository;
    private final HistoricoAvaliacoesService historicoAvaliacoesService;
    private final AfterCommitExecutor afterCommitExecutor;
    private final TenantService tenantService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    @org.springframework.context.annotation.Lazy
    private ClienteService clienteService;

    @Autowired(required = false)
    private TenantRepository tenantRepository;

    public void setClienteService(ClienteService clienteService) {
        this.clienteService = clienteService;
    }

    public void setTenantRepository(TenantRepository tenantRepository) {
        this.tenantRepository = tenantRepository;
    }

    @org.springframework.beans.factory.annotation.Autowired
    public AvaliacaoService(ClienteRepository clienteRepository,
                            UserRepository userRepository,
                            AvaliacaoFisicaRepository avaliacaoFisicaRepository,
                            HistoricoAvaliacoesService historicoAvaliacoesService,
                            AfterCommitExecutor afterCommitExecutor,
                            @org.springframework.beans.factory.annotation.Autowired(required = false) TenantService tenantService)
    {
        this.clienteRepository = clienteRepository;
        this.userRepository = userRepository;
        this.avaliacaoFisicaRepository = avaliacaoFisicaRepository;
        this.historicoAvaliacoesService = historicoAvaliacoesService;
        this.afterCommitExecutor = afterCommitExecutor;
        this.tenantService = tenantService;
    }

    public AvaliacaoService(ClienteRepository clienteRepository,
                            UserRepository userRepository,
                            AvaliacaoFisicaRepository avaliacaoFisicaRepository,
                            HistoricoAvaliacoesService historicoAvaliacoesService,
                            AfterCommitExecutor afterCommitExecutor)
    {
        this(clienteRepository, userRepository, avaliacaoFisicaRepository, historicoAvaliacoesService, afterCommitExecutor, null);
    }

    public AvaliacaoFisicaDocument save(AvaliacaoFisicaDocument avaliacaoDoc) {
        String tenantId = TenantContext.getAcademiaId();
        if (TenantContext.isInHttpRequest() && (tenantId == null || tenantId.isBlank())) {
            throw new AccessDeniedException("Acesso a avaliações exige X-Academia-Id");
        }

        ClienteDocument cliente;
        if (clienteService != null && (TenantContext.isInHttpRequest() || (tenantId != null && !tenantId.isBlank()))) {
            cliente = clienteService.validarAcessoCliente(avaliacaoDoc.getClienteId());
        } else {
            cliente = clienteRepository.findById(avaliacaoDoc.getClienteId())
                .orElseThrow(() -> new NoSuchElementException(
                    "Cliente não encontrado: " + avaliacaoDoc.getClienteId()));
            if (tenantId != null && !tenantId.isBlank()
                    && (cliente.getAcademiaId() == null || !tenantId.equals(cliente.getAcademiaId()))) {
                throw new AccessDeniedException("Cliente não pertence à academia do contexto");
            }
        }

        String effectiveTenant = cliente.getAcademiaId() != null ? cliente.getAcademiaId() : tenantId;
        if (TenantContext.isInHttpRequest() && (effectiveTenant == null || effectiveTenant.isBlank())) {
            throw new AccessDeniedException("Cliente não pertence à academia do contexto");
        }

        UserDocument avaliador = userRepository.findById(avaliacaoDoc.getAvaliadorId())
            .filter(UserDocument::isActive)
            .orElseThrow(() -> new NoSuchElementException(
                "Avaliador não encontrado: " + avaliacaoDoc.getAvaliadorId()));
        if (effectiveTenant != null && !effectiveTenant.isBlank() && !isAvaliadorInTenant(avaliador, effectiveTenant)) {
            throw new AccessDeniedException("Avaliador não pertence à academia informada");
        }

        avaliacaoDoc.setAcademiaId(cliente.getAcademiaId());

        if (effectiveTenant != null && !effectiveTenant.isBlank() && tenantService != null) {
            tenantService.checkAndConsumeQuota(effectiveTenant, "avaliacoes_mes");
        }

        var saved = avaliacaoFisicaRepository.save(avaliacaoDoc);

        afterCommitExecutor.execute(
                () -> historicoAvaliacoesService.invalidar(avaliacaoDoc.getClienteId()));

        return saved;
    }

    private boolean isAvaliadorInTenant(UserDocument avaliador, String tenantId) {
        if ((avaliador.getAcademiaRoles() != null && avaliador.getAcademiaRoles().containsKey(tenantId))
                || (avaliador.getTenantIds() != null && avaliador.getTenantIds().contains(tenantId))) {
            return true;
        }
        if (tenantRepository != null) {
            return tenantRepository.findById(tenantId)
                    .map(t -> avaliador.getId().equals(t.getOwnerId())
                            || (t.getMembers() != null && t.getMembers().contains(avaliador.getId())))
                    .orElse(false);
        }
        return false;
    }

}

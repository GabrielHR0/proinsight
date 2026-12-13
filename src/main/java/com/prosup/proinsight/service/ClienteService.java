package com.prosup.proinsight.service;

import com.prosup.proinsight.api.dto.request.AvaliacaoImcRequest;
import com.prosup.proinsight.api.dto.request.ClienteComImcRequest;
import com.prosup.proinsight.api.dto.request.ClienteRequest;
import com.prosup.proinsight.api.dto.response.AvaliacaoImcResponse;
import com.prosup.proinsight.api.dto.response.ClienteComImcResponse;
import com.prosup.proinsight.api.dto.response.ClienteResponse;
import com.prosup.proinsight.api.dto.response.PageResponse;
import com.prosup.proinsight.api.pagination.PageQuery;
import com.prosup.proinsight.api.pagination.PaginationSupport;
import com.prosup.proinsight.config.TenantCheck;
import com.prosup.proinsight.config.TenantContext;
import com.prosup.proinsight.domain.model.CustomUserDetails;
import com.prosup.proinsight.domain.model.Endereco;
import com.prosup.proinsight.domain.util.DocumentNumberUtils;
import com.prosup.proinsight.infrastructure.persistence.document.ClienteDocument;
import com.prosup.proinsight.infrastructure.persistence.document.TenantDocument;
import com.prosup.proinsight.infrastructure.persistence.document.UserDocument;
import com.prosup.proinsight.infrastructure.persistence.mapper.ClienteMapper;
import com.prosup.proinsight.infrastructure.persistence.repository.AcademiaRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.ClienteRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.TenantRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import com.prosup.proinsight.infrastructure.transaction.MongoTransactionExecutor;
import com.prosup.proinsight.service.handler.AvaliacaoImcHandler;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import java.util.List;
import java.util.NoSuchElementException;

@Service
public class ClienteService {

    private final ClienteRepository clienteRepository;
    private final ClienteMapper clienteMapper;
    private final AcademiaRepository academiaRepository;
    private final UserRepository userRepository;
    private final AvaliacaoImcHandler avaliacaoImcHandler;
    private final MongoTransactionExecutor transactionExecutor;

    @Autowired(required = false)
    private TenantRepository tenantRepository;

    @Autowired(required = false)
    private TenantService tenantService;

    public void setTenantRepository(TenantRepository tenantRepository) {
        this.tenantRepository = tenantRepository;
    }

    public void setTenantService(TenantService tenantService) {
        this.tenantService = tenantService;
    }

    public ClienteService(ClienteRepository clienteRepository,
                          ClienteMapper clienteMapper,
                          AcademiaRepository academiaRepository,
                          UserRepository userRepository,
                          AvaliacaoImcHandler avaliacaoImcHandler,
                          MongoTransactionExecutor transactionExecutor)
    {
        this.clienteRepository = clienteRepository;
        this.clienteMapper = clienteMapper;
        this.academiaRepository = academiaRepository;
        this.userRepository = userRepository;
        this.avaliacaoImcHandler = avaliacaoImcHandler;
        this.transactionExecutor = transactionExecutor;
    }

    public ClienteResponse create(ClienteRequest request) {
        String contextId = TenantContext.getAcademiaId();
        String effectiveAcademiaId = request.getAcademiaId();
        if ((effectiveAcademiaId == null || effectiveAcademiaId.isBlank()) && contextId != null && !contextId.isBlank()) {
            effectiveAcademiaId = contextId;
        }
        if (TenantContext.isInHttpRequest() && (effectiveAcademiaId == null || effectiveAcademiaId.isBlank())) {
            throw new AccessDeniedException("Acesso a dados de academia exige X-Academia-Id");
        }
        if (contextId != null && !contextId.isBlank()
                && request.getAcademiaId() != null && !request.getAcademiaId().isBlank()
                && !contextId.equals(request.getAcademiaId())) {
            throw new AccessDeniedException("academiaId diverge do X-Academia-Id do contexto");
        }

        String normalizedCpf = DocumentNumberUtils.normalizeDigits(request.getCpf());
        boolean existsInTenant = false;
        if (effectiveAcademiaId != null && !effectiveAcademiaId.isBlank()) {
            existsInTenant = tenantRepository != null && tenantRepository.existsById(effectiveAcademiaId);
            boolean existsInAcademia = academiaRepository != null && academiaRepository.existsById(effectiveAcademiaId);
            if (!existsInTenant && !existsInAcademia) {
                throw new NoSuchElementException("Academia não encontrada: " + effectiveAcademiaId);
            }
            if (normalizedCpf != null
                    && clienteRepository.existsByAcademiaIdAndCpf(effectiveAcademiaId, normalizedCpf)) {
                throw new DuplicateKeyException(
                        "Conflito ao salvar dados. Verifique se já existe um registro com os mesmos dados.");
            }
        }
        validateAvaliadorInTenant(request.getAvaliadorId(), effectiveAcademiaId);
        if (effectiveAcademiaId != null && !effectiveAcademiaId.isBlank() && existsInTenant && tenantService != null) {
            tenantService.checkAndConsumeQuota(effectiveAcademiaId, "clientes");
        }

        var doc = clienteMapper.toDocument(request);
        if (effectiveAcademiaId != null && !effectiveAcademiaId.isBlank()) {
            doc.setAcademiaId(effectiveAcademiaId);
        }
        var saved = clienteRepository.save(doc);
        return clienteMapper.toResponse(saved);
    }

    public ClienteComImcResponse criarComImc(ClienteComImcRequest request) {
        if ((request.getPesoGramas() != null && request.getAlturaCm() == null)
                || (request.getPesoGramas() == null && request.getAlturaCm() != null)) {
            throw new IllegalArgumentException("Para registrar a avaliação de IMC inicial, informe tanto peso quanto altura");
        }
        if (request.temImc()
                && (request.getAvaliadorId() == null || request.getAvaliadorId().isBlank())) {
            throw new IllegalArgumentException("É necessário estar logado para cadastrar um aluno com avaliação");
        }
        return transactionExecutor.execute(() -> persistClienteComImc(request));
    }

    private ClienteComImcResponse persistClienteComImc(ClienteComImcRequest request) {
        String contextId = TenantContext.getAcademiaId();
        String effectiveAcademiaId = request.getAcademiaId();
        if ((effectiveAcademiaId == null || effectiveAcademiaId.isBlank()) && contextId != null && !contextId.isBlank()) {
            effectiveAcademiaId = contextId;
        }
        if (TenantContext.isInHttpRequest() && (effectiveAcademiaId == null || effectiveAcademiaId.isBlank())) {
            throw new AccessDeniedException("Acesso a dados de academia exige X-Academia-Id");
        }
        if (contextId != null && !contextId.isBlank()
                && request.getAcademiaId() != null && !request.getAcademiaId().isBlank()
                && !contextId.equals(request.getAcademiaId())) {
            throw new AccessDeniedException("academiaId diverge do X-Academia-Id do contexto");
        }

        String normalizedCpf = DocumentNumberUtils.normalizeDigits(request.getCpf());
        if (effectiveAcademiaId != null && !effectiveAcademiaId.isBlank()
                && normalizedCpf != null
                && clienteRepository.existsByAcademiaIdAndCpf(effectiveAcademiaId, normalizedCpf)) {
            throw new DuplicateKeyException(
                    "Conflito ao salvar dados. Verifique se já existe um registro com os mesmos dados.");
        }

        boolean existsInTenant = false;
        if (effectiveAcademiaId != null && !effectiveAcademiaId.isBlank()) {
            existsInTenant = tenantRepository != null && tenantRepository.existsById(effectiveAcademiaId);
            boolean existsInAcademia = academiaRepository != null && academiaRepository.existsById(effectiveAcademiaId);
            if (!existsInTenant && !existsInAcademia) {
                throw new NoSuchElementException("Academia não encontrada: " + effectiveAcademiaId);
            }
        }
        validateAvaliadorInTenant(request.getAvaliadorId(), effectiveAcademiaId);

        if (effectiveAcademiaId != null && !effectiveAcademiaId.isBlank()
                && existsInTenant
                && tenantService != null) {
            tenantService.checkAndConsumeQuota(effectiveAcademiaId, "clientes");
        }
        var doc = toClienteDocument(request);
        if (effectiveAcademiaId != null && !effectiveAcademiaId.isBlank()) {
            doc.setAcademiaId(effectiveAcademiaId);
        }
        var saved = clienteRepository.save(doc);
        var clienteResponse = clienteMapper.toResponse(saved);

        AvaliacaoImcResponse imcResponse = null;

        if (request.temImc()) {
            var protocoloId = request.getProtocoloId() != null
                ? request.getProtocoloId()
                : "protocolo_imc_oms";

            var imcRequest = new AvaliacaoImcRequest(
                saved.getId(),
                protocoloId,
                request.getAvaliadorId(),
                request.getPesoGramas(),
                request.getAlturaCm()
            );

            imcResponse = avaliacaoImcHandler.processar(imcRequest);
        }

        return new ClienteComImcResponse(clienteResponse, imcResponse);
    }

    @TenantCheck
    public List<ClienteResponse> listAll() {
        String tenantId = TenantContext.getAcademiaId();
        if (isStaffSharingRestricted(tenantId)) {
            String currentUserId = getCurrentUserId();
            if (currentUserId == null) {
                return List.of();
            }
            return clienteRepository.findByAvaliadorIdAndAcademiaId(currentUserId, tenantId).stream()
                .map(clienteMapper::toResponse)
                .toList();
        }
        return clienteRepository.findByAcademiaId(tenantId).stream()
            .map(clienteMapper::toResponse)
            .toList();
    }

    @TenantCheck
    public PageResponse<ClienteResponse> listPage(PageQuery query) {
        String tenantId = TenantContext.getAcademiaId();
        Pageable pageable = toPageable(query);
        Page<ClienteDocument> page;
        if (isStaffSharingRestricted(tenantId)) {
            String currentUserId = getCurrentUserId();
            if (currentUserId == null) {
                return PageResponse.empty();
            }
            page = clienteRepository.findByAvaliadorIdAndAcademiaId(
                currentUserId, tenantId, pageable);
        } else {
            page = clienteRepository.findByAcademiaId(tenantId, pageable);
        }
        return PaginationSupport.fromSpringPage(page.map(clienteMapper::toResponse));
    }

    @TenantCheck
    public ClienteResponse findById(String id) {
        var doc = fetchScoped(id);
        return clienteMapper.toResponse(doc);
    }

    @TenantCheck
    public List<ClienteResponse> findByAcademiaId(String academiaId) {
        String contextId = TenantContext.getAcademiaId();
        if (contextId != null && !contextId.isBlank() && !contextId.equals(academiaId)) {
            throw new AccessDeniedException("Acesso à academia não permitido");
        }
        if (isStaffSharingRestricted(academiaId)) {
            String currentUserId = getCurrentUserId();
            if (currentUserId == null) {
                return List.of();
            }
            return clienteRepository.findByAvaliadorIdAndAcademiaId(currentUserId, academiaId).stream()
                .map(clienteMapper::toResponse)
                .toList();
        }
        return clienteRepository.findByAcademiaId(academiaId).stream()
            .map(clienteMapper::toResponse)
            .toList();
    }

    @TenantCheck
    public PageResponse<ClienteResponse> findByAcademiaIdPage(String academiaId, PageQuery query) {
        String contextId = TenantContext.getAcademiaId();
        if (contextId != null && !contextId.isBlank() && !contextId.equals(academiaId)) {
            throw new AccessDeniedException("Acesso à academia não permitido");
        }
        Pageable pageable = toPageable(query);
        Page<ClienteDocument> page;
        if (isStaffSharingRestricted(academiaId)) {
            String currentUserId = getCurrentUserId();
            if (currentUserId == null) {
                return PageResponse.empty();
            }
            page = clienteRepository.findByAvaliadorIdAndAcademiaId(
                currentUserId, academiaId, pageable);
        } else {
            page = clienteRepository.findByAcademiaId(academiaId, pageable);
        }
        return PaginationSupport.fromSpringPage(page.map(clienteMapper::toResponse));
    }

    @TenantCheck
    public List<ClienteResponse> findByAvaliadorId(String avaliadorId) {
        String tenantId = TenantContext.getAcademiaId();
        if (isStaffSharingRestricted(tenantId)) {
            String currentUserId = getCurrentUserId();
            if (currentUserId == null || !currentUserId.equals(avaliadorId)) {
                throw new AccessDeniedException("Acesso a clientes de outro avaliador não permitido");
            }
        }
        return clienteRepository.findByAvaliadorIdAndAcademiaId(avaliadorId, tenantId).stream()
            .map(clienteMapper::toResponse)
            .toList();
    }

    @TenantCheck
    public PageResponse<ClienteResponse> findByAvaliadorIdPage(String avaliadorId, PageQuery query) {
        String tenantId = TenantContext.getAcademiaId();
        if (isStaffSharingRestricted(tenantId)) {
            String currentUserId = getCurrentUserId();
            if (currentUserId == null || !currentUserId.equals(avaliadorId)) {
                throw new AccessDeniedException("Acesso a clientes de outro avaliador não permitido");
            }
        }
        Page<ClienteDocument> page = clienteRepository.findByAvaliadorIdAndAcademiaId(
            avaliadorId, tenantId, toPageable(query));
        return PaginationSupport.fromSpringPage(page.map(clienteMapper::toResponse));
    }

    private static Pageable toPageable(PageQuery query) {
        int pageNumber = query.offset() / query.limit();
        return PageRequest.of(
            pageNumber, query.limit(), Sort.by(Sort.Direction.ASC, "fullName"));
    }

    @TenantCheck
    public ClienteResponse update(String id, ClienteRequest request) {
        var doc = fetchScoped(id);

        if (request.getAcademiaId() != null
                && !request.getAcademiaId().equals(doc.getAcademiaId())) {
            throw new AccessDeniedException(
                    "Não é permitido mover cliente para outra academia");
        }

        String normalizedCpf = DocumentNumberUtils.normalizeDigits(request.getCpf());
        String targetAcademiaId = request.getAcademiaId() != null
                ? request.getAcademiaId() : doc.getAcademiaId();
        if (targetAcademiaId != null && !targetAcademiaId.isBlank() && normalizedCpf != null) {
            clienteRepository.findByAcademiaIdAndCpf(targetAcademiaId, normalizedCpf)
                    .filter(existing -> !existing.getId().equals(doc.getId()))
                    .ifPresent(existing -> {
                        throw new DuplicateKeyException(
                                "Conflito ao salvar dados. Verifique se já existe um registro com os mesmos dados.");
                    });
        }
        validateAvaliadorInTenant(request.getAvaliadorId(), targetAcademiaId);

        doc.setFullName(request.getFullName());
        doc.setEmail(request.getEmail());
        doc.setPhone(request.getPhone());
        doc.setCpf(normalizedCpf);
        doc.setDataNascimento(request.getDataNascimento());
        doc.setSexo(request.getSexo());
        doc.setEndereco(request.toEndereco());
        doc.setAcademiaId(request.getAcademiaId() != null
                ? request.getAcademiaId() : doc.getAcademiaId());
        doc.setAvaliadorId(request.getAvaliadorId());
        doc.setActive(request.getActive() != null ? request.getActive() : doc.isActive());

        var saved = clienteRepository.save(doc);
        return clienteMapper.toResponse(saved);
    }

    public ClienteDocument validarAcessoCliente(String id) {
        return fetchScoped(id);
    }

    private ClienteDocument fetchScoped(String id) {
        String tenantId = TenantContext.getAcademiaId();
        if (tenantId == null || tenantId.isBlank()) {
            throw new AccessDeniedException(
                    "Acesso a dados de academia exige X-Academia-Id");
        }
        var doc = clienteRepository.findById(id)
            .orElseThrow(() -> new NoSuchElementException("Cliente não encontrado: " + id));
        if (!tenantId.equals(doc.getAcademiaId())) {
            throw new AccessDeniedException(
                    "Acesso ao cliente " + id + " não permitido");
        }
        if (isStaffSharingRestricted(tenantId)) {
            String currentUserId = getCurrentUserId();
            if (currentUserId == null || doc.getAvaliadorId() == null || !currentUserId.equals(doc.getAvaliadorId())) {
                throw new AccessDeniedException(
                        "Acesso ao cliente " + id + " restrito ao avaliador responsável");
            }
        }
        return doc;
    }

    private void validateAvaliadorInTenant(String avaliadorId, String tenantId) {
        if (avaliadorId == null || avaliadorId.isBlank()) {
            return;
        }
        UserDocument avaliador = userRepository.findById(avaliadorId)
                .filter(UserDocument::isActive)
                .orElseThrow(() -> new NoSuchElementException("Avaliador não encontrado: " + avaliadorId));
        if (tenantId == null || tenantId.isBlank()) {
            return;
        }
        boolean inRoles = avaliador.getAcademiaRoles() != null
                && avaliador.getAcademiaRoles().containsKey(tenantId);
        boolean inTenants = avaliador.getTenantIds() != null
                && avaliador.getTenantIds().contains(tenantId);
        if (inRoles || inTenants) {
            return;
        }
        if (tenantRepository != null) {
            boolean inTenantDoc = tenantRepository.findById(tenantId)
                    .map(t -> avaliadorId.equals(t.getOwnerId())
                            || (t.getMembers() != null && t.getMembers().contains(avaliadorId)))
                    .orElse(false);
            if (inTenantDoc) {
                return;
            }
        }
        throw new AccessDeniedException("Avaliador não pertence à academia informada");
    }

    boolean isStaffSharingRestricted(String tenantId) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()
                || auth instanceof AnonymousAuthenticationToken
                || "anonymousUser".equals(auth.getPrincipal())) {
            return false;
        }
        if (!(auth.getPrincipal() instanceof CustomUserDetails cud)) {
            return false;
        }
        boolean isPrivileged = auth.getAuthorities().stream().anyMatch(a -> {
            String ga = a.getAuthority();
            return "SUPER_ADMIN".equals(ga)
                    || "ACADEMIAS_ATUALIZAR".equals(ga)
                    || "USUARIOS_LER".equals(ga)
                    || "AVALIADORES_LER".equals(ga);
        });
        if (isPrivileged) {
            return false;
        }
        if (tenantId == null || tenantId.isBlank() || tenantRepository == null) {
            return false;
        }
        TenantDocument tenant = tenantRepository.findById(tenantId).orElse(null);
        if (tenant == null) {
            return false;
        }
        if (tenant.getOwnerId() != null && cud.getUser() != null && tenant.getOwnerId().equals(cud.getUser().getId())) {
            return false;
        }
        return tenant.getSettings() != null && !tenant.getSettings().isAllowStaffSharing();
    }

    private static String getCurrentUserId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof CustomUserDetails cud && cud.getUser() != null) {
            return cud.getUser().getId();
        }
        return null;
    }

    private ClienteDocument toClienteDocument(ClienteComImcRequest req) {
        Endereco endereco = req.toEndereco();
        return new ClienteDocument(
            null,
            req.getFullName(),
            req.getEmail(),
            req.getPhone(),
            DocumentNumberUtils.normalizeDigits(req.getCpf()),
            req.getDataNascimento(),
            req.getSexo(),
            endereco,
            req.getAcademiaId(),
            req.getAvaliadorId(),
            req.getActive() != null ? req.getActive() : true
        );
    }
}

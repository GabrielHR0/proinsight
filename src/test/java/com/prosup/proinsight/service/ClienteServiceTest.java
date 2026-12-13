package com.prosup.proinsight.service;

import com.prosup.proinsight.api.dto.request.ClienteComImcRequest;
import com.prosup.proinsight.api.dto.request.ClienteRequest;
import com.prosup.proinsight.api.pagination.PageQuery;
import com.prosup.proinsight.config.TenantContext;
import com.prosup.proinsight.domain.enums.Sexo;
import com.prosup.proinsight.domain.model.CustomUserDetails;
import com.prosup.proinsight.domain.model.User;
import com.prosup.proinsight.infrastructure.persistence.document.ClienteDocument;
import com.prosup.proinsight.infrastructure.persistence.document.TenantDocument;
import com.prosup.proinsight.infrastructure.persistence.document.TenantType;
import com.prosup.proinsight.infrastructure.persistence.document.UserDocument;
import com.prosup.proinsight.infrastructure.persistence.mapper.ClienteMapper;
import com.prosup.proinsight.infrastructure.persistence.repository.AcademiaRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.ClienteRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.TenantRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.UserRepository;
import com.prosup.proinsight.infrastructure.transaction.MongoTransactionExecutor;
import com.prosup.proinsight.service.handler.AvaliacaoImcHandler;
import com.prosup.proinsight.testutil.TestDocumentGenerator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ClienteServiceTest {

    @Mock private ClienteRepository clienteRepository;
    @Mock private AcademiaRepository academiaRepository;
    @Mock private UserRepository userRepository;
    @Mock private AvaliacaoImcHandler avaliacaoImcHandler;
    @Mock private MongoTransactionExecutor transactionExecutor;
    @Mock private TenantRepository tenantRepository;
    @Mock private TenantService tenantService;

    private ClienteService clienteService;

    @BeforeEach
    void setUp() {
        clienteService = new ClienteService(
                clienteRepository, new ClienteMapper(), academiaRepository,
                userRepository, avaliacaoImcHandler, transactionExecutor);
        clienteService.setTenantRepository(tenantRepository);
        clienteService.setTenantService(tenantService);

        lenient().when(transactionExecutor.execute(any(Supplier.class)))
                .thenAnswer(inv -> ((Supplier<?>) inv.getArgument(0)).get());
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("create normaliza CPF formatado e verifica duplicidade antes de consumir quota")
    void create_normalizesCpfAndChecksDuplicateBeforeQuota() {
        String rawCpf = TestDocumentGenerator.nextValidCpf();
        ClienteRequest req = new ClienteRequest();
        req.setFullName("Aluno Teste");
        req.setEmail("aluno@test.com");
        req.setPhone("11999990000");
        req.setCpf(" " + TestDocumentGenerator.formatCpf(rawCpf) + " ");
        req.setDataNascimento(LocalDate.of(1990, 1, 1));
        req.setSexo(Sexo.MASCULINO);
        req.setAcademiaId("acad-1");

        when(tenantRepository.existsById("acad-1")).thenReturn(true);
        when(clienteRepository.existsByAcademiaIdAndCpf("acad-1", rawCpf)).thenReturn(false);
        when(clienteRepository.save(any(ClienteDocument.class))).thenAnswer(inv -> {
            ClienteDocument doc = inv.getArgument(0);
            doc.setId("cli-1");
            return doc;
        });

        var resp = clienteService.create(req);

        ArgumentCaptor<ClienteDocument> captor = ArgumentCaptor.forClass(ClienteDocument.class);
        verify(clienteRepository).save(captor.capture());
        assertThat(captor.getValue().getCpf()).isEqualTo(rawCpf);
        assertThat(resp.cpf()).isEqualTo(rawCpf);
        verify(tenantService).checkAndConsumeQuota("acad-1", "clientes");
    }

    @Test
    @DisplayName("create rejeita CPF duplicado com DuplicateKeyException sem consumir quota")
    void create_duplicateCpfThrowsBeforeConsumingQuota() {
        String rawCpf = TestDocumentGenerator.nextValidCpf();
        ClienteRequest req = new ClienteRequest();
        req.setFullName("Aluno Dup");
        req.setEmail("dup@test.com");
        req.setPhone("11999990000");
        req.setCpf(TestDocumentGenerator.formatCpf(rawCpf));
        req.setDataNascimento(LocalDate.of(1990, 1, 1));
        req.setSexo(Sexo.MASCULINO);
        req.setAcademiaId("acad-1");

        when(tenantRepository.existsById("acad-1")).thenReturn(true);
        when(clienteRepository.existsByAcademiaIdAndCpf("acad-1", rawCpf)).thenReturn(true);

        assertThatThrownBy(() -> clienteService.create(req))
                .isInstanceOf(DuplicateKeyException.class);

        verify(tenantService, never()).checkAndConsumeQuota(any(), any());
        verify(clienteRepository, never()).save(any());
    }

    @Test
    @DisplayName("criarComImc rejeita CPF duplicado com DuplicateKeyException antes de consumir quota")
    void criarComImc_duplicateCpfThrowsBeforeConsumingQuota() {
        String rawCpf = TestDocumentGenerator.nextValidCpf();
        ClienteComImcRequest req = new ClienteComImcRequest();
        req.setFullName("Aluno IMC Dup");
        req.setEmail("imcdup@test.com");
        req.setPhone("11999990000");
        req.setCpf(TestDocumentGenerator.formatCpf(rawCpf));
        req.setDataNascimento(LocalDate.of(1990, 1, 1));
        req.setSexo(Sexo.FEMININO);
        req.setAcademiaId("acad-1");

        when(clienteRepository.existsByAcademiaIdAndCpf("acad-1", rawCpf)).thenReturn(true);

        assertThatThrownBy(() -> clienteService.criarComImc(req))
                .isInstanceOf(DuplicateKeyException.class);

        verify(tenantService, never()).checkAndConsumeQuota(any(), any());
        verify(clienteRepository, never()).save(any());
    }

    @Test
    @DisplayName("create rejeita avaliador estrangeiro antes de consumir quota")
    void create_foreignAvaliadorThrowsBeforeQuota() {
        ClienteRequest req = new ClienteRequest();
        req.setFullName("Aluno Foreign Eval");
        req.setEmail("fe@test.com");
        req.setPhone("11999990000");
        req.setCpf(TestDocumentGenerator.nextValidCpf());
        req.setDataNascimento(LocalDate.of(1990, 1, 1));
        req.setSexo(Sexo.MASCULINO);
        req.setAcademiaId("acad-a");
        req.setAvaliadorId("eval-b");

        UserDocument foreignEval = new UserDocument();
        foreignEval.setId("eval-b");
        foreignEval.setActive(true);
        foreignEval.setAcademiaRoles(Map.of("acad-b", Set.of("role_evaluator")));
        foreignEval.setTenantIds(Set.of("acad-b"));

        TenantDocument tenantA = new TenantDocument("acad-a", TenantType.ACADEMIA, "Gym A", "gym-a", null, null, "owner-a");

        when(tenantRepository.existsById("acad-a")).thenReturn(true);
        when(clienteRepository.existsByAcademiaIdAndCpf(any(), any())).thenReturn(false);
        when(userRepository.findById("eval-b")).thenReturn(Optional.of(foreignEval));
        when(tenantRepository.findById("acad-a")).thenReturn(Optional.of(tenantA));

        assertThatThrownBy(() -> clienteService.create(req))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessageContaining("Avaliador");

        verify(tenantService, never()).checkAndConsumeQuota(any(), any());
        verify(clienteRepository, never()).save(any());
    }

    @Test
    @DisplayName("allowStaffSharing=false restringe avaliador não-admin aos próprios clientes")
    void allowStaffSharingFalse_restrictsNonAdminEvaluator() {
        TenantContext.setInHttpRequest(true);
        TenantContext.setAcademiaId("acad-1");

        User eval2User = new User();
        eval2User.setId("eval-2");
        var details = new CustomUserDetails(eval2User, List.of(new SimpleGrantedAuthority("CLIENTES_LER")), Map.of());
        var ctx = SecurityContextHolder.createEmptyContext();
        ctx.setAuthentication(new UsernamePasswordAuthenticationToken(details, "", details.getAuthorities()));
        SecurityContextHolder.setContext(ctx);

        TenantDocument tenant = new TenantDocument("acad-1", TenantType.ACADEMIA, "Gym", "gym", null, null, "owner-1");
        tenant.getSettings().setAllowStaffSharing(false);
        when(tenantRepository.findById("acad-1")).thenReturn(Optional.of(tenant));

        ClienteDocument eval1Client = new ClienteDocument();
        eval1Client.setId("cli-1");
        eval1Client.setAcademiaId("acad-1");
        eval1Client.setAvaliadorId("eval-1");
        when(clienteRepository.findById("cli-1")).thenReturn(Optional.of(eval1Client));
        when(clienteRepository.findByAvaliadorIdAndAcademiaId("eval-2", "acad-1")).thenReturn(List.of());

        assertThat(clienteService.listAll()).isEmpty();
        assertThat(clienteService.findByAcademiaId("acad-1")).isEmpty();
        assertThatThrownBy(() -> clienteService.findByAvaliadorId("eval-1"))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> clienteService.findById("cli-1"))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("allowStaffSharing=false mantém visibilidade completa para admin")
    void allowStaffSharingFalse_keepsVisibilityForAdmin() {
        TenantContext.setInHttpRequest(true);
        TenantContext.setAcademiaId("acad-1");

        User adminUser = new User();
        adminUser.setId("admin-1");
        var details = new CustomUserDetails(
                adminUser,
                List.of(new SimpleGrantedAuthority("CLIENTES_LER"), new SimpleGrantedAuthority("ACADEMIAS_ATUALIZAR")),
                Map.of());
        var ctx = SecurityContextHolder.createEmptyContext();
        ctx.setAuthentication(new UsernamePasswordAuthenticationToken(details, "", details.getAuthorities()));
        SecurityContextHolder.setContext(ctx);

        ClienteDocument eval1Client = new ClienteDocument();
        eval1Client.setId("cli-1");
        eval1Client.setAcademiaId("acad-1");
        eval1Client.setAvaliadorId("eval-1");
        when(clienteRepository.findById("cli-1")).thenReturn(Optional.of(eval1Client));
        when(clienteRepository.findByAcademiaId("acad-1")).thenReturn(List.of(eval1Client));

        assertThat(clienteService.findById("cli-1").id()).isEqualTo("cli-1");
        assertThat(clienteService.listAll()).hasSize(1);
    }

    @Test
    @DisplayName("listPage usa Pageable do Mongo e expõe cursor opaco")
    void listPage_usesMongoPageableAndExposesCursor() {
        TenantContext.setAcademiaId("acad-1");
        ClienteDocument first = cliente("cli-1", "Ana");
        when(clienteRepository.findByAcademiaId(eq("acad-1"), any(Pageable.class)))
                .thenReturn(new PageImpl<>(
                        List.of(first),
                        PageRequest.of(0, 1, Sort.by("fullName")),
                        2));

        var page = clienteService.listPage(PageQuery.of(1, null, null));

        assertThat(page.content()).hasSize(1);
        assertThat(page.content().get(0).id()).isEqualTo("cli-1");
        assertThat(page.hasMore()).isTrue();
        assertThat(page.nextCursor()).isNotBlank();
        assertThat(page.totalElements()).isEqualTo(2);

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(clienteRepository).findByAcademiaId(eq("acad-1"), pageable.capture());
        assertThat(pageable.getValue().getPageNumber()).isZero();
        assertThat(pageable.getValue().getPageSize()).isEqualTo(1);
        assertThat(pageable.getValue().getSort().getOrderFor("fullName")).isNotNull();
    }

    @Test
    @DisplayName("listPage segue o nextCursor recebido sem recarregar a lista inteira")
    void listPage_followsCursorToNextMongoPage() {
        TenantContext.setAcademiaId("acad-1");
        when(clienteRepository.findByAcademiaId(eq("acad-1"), any(Pageable.class)))
                .thenReturn(
                        new PageImpl<>(List.of(cliente("cli-1", "Ana")),
                                PageRequest.of(0, 1, Sort.by("fullName")), 2),
                        new PageImpl<>(List.of(cliente("cli-2", "Bruno")),
                                PageRequest.of(1, 1, Sort.by("fullName")), 2));

        var first = clienteService.listPage(PageQuery.of(1, null, null));
        var second = clienteService.listPage(PageQuery.of(1, first.nextCursor(), null));

        assertThat(first.content().get(0).id()).isEqualTo("cli-1");
        assertThat(second.content().get(0).id()).isEqualTo("cli-2");
        assertThat(second.hasMore()).isFalse();
        assertThat(second.nextCursor()).isNull();

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(clienteRepository, org.mockito.Mockito.times(2))
                .findByAcademiaId(eq("acad-1"), pageable.capture());
        assertThat(pageable.getAllValues().get(1).getPageNumber()).isEqualTo(1);
    }

    @Test
    @DisplayName("listPage respeita allowStaffSharing=false na paginação")
    void listPage_restrictsEvaluatorWhenStaffSharingDisabled() {
        TenantContext.setInHttpRequest(true);
        TenantContext.setAcademiaId("acad-1");

        User evaluator = new User();
        evaluator.setId("eval-2");
        var details = new CustomUserDetails(
                evaluator, List.of(new SimpleGrantedAuthority("CLIENTES_LER")), Map.of());
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(
                new UsernamePasswordAuthenticationToken(details, "", details.getAuthorities()));
        SecurityContextHolder.setContext(context);

        TenantDocument tenant = new TenantDocument(
                "acad-1", TenantType.ACADEMIA, "Gym", "gym", null, null, "owner-1");
        tenant.getSettings().setAllowStaffSharing(false);
        when(tenantRepository.findById("acad-1")).thenReturn(Optional.of(tenant));
        when(clienteRepository.findByAvaliadorIdAndAcademiaId(
                eq("eval-2"), eq("acad-1"), any(Pageable.class)))
                .thenReturn(new PageImpl<>(
                        List.of(cliente("cli-1", "Ana")),
                        PageRequest.of(0, 20, Sort.by("fullName")),
                        1));

        var page = clienteService.listPage(PageQuery.of(null, null, null));

        assertThat(page.content()).hasSize(1);
        assertThat(page.totalElements()).isEqualTo(1);
        verify(clienteRepository).findByAvaliadorIdAndAcademiaId(
                eq("eval-2"), eq("acad-1"), any(Pageable.class));
        verify(clienteRepository, never())
                .findByAcademiaId(eq("acad-1"), any(Pageable.class));
    }

    private static ClienteDocument cliente(String id, String fullName) {
        ClienteDocument doc = new ClienteDocument();
        doc.setId(id);
        doc.setFullName(fullName);
        doc.setAcademiaId("acad-1");
        return doc;
    }
}

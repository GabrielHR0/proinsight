package com.prosup.proinsight.service;

import com.prosup.proinsight.api.dto.request.AcademiaRequest;
import com.prosup.proinsight.api.dto.request.MinhaAcademiaRequest;
import com.prosup.proinsight.api.dto.response.AcademiaResponse;
import com.prosup.proinsight.bootstrap.RoleInitializer;
import com.prosup.proinsight.infrastructure.persistence.document.AcademiaDocument;
import com.prosup.proinsight.infrastructure.persistence.document.TenantDocument;
import com.prosup.proinsight.infrastructure.persistence.document.TenantType;
import com.prosup.proinsight.infrastructure.persistence.document.UserDocument;
import com.prosup.proinsight.infrastructure.persistence.mapper.AcademiaMapper;
import com.prosup.proinsight.infrastructure.persistence.repository.AcademiaRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.TenantRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.UserRepository;
import com.prosup.proinsight.testutil.TestDocumentGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(SpringExtension.class)
class AcademiaServiceTest {

    @Mock
    private AcademiaRepository repo;

    @Mock
    private UserRepository userRepo;

    @Mock
    private AcademiaMapper mapper;

    @InjectMocks
    private AcademiaService service;

    // ── CREATE ──────────────────────────────────────────────────────────

    @Test
    void create_shouldSaveAndReturnResponse() {
        // arrange
        var request = buildRequest();
        var doc = buildDocument("new-id");
        var response = buildResponse("new-id");

        when(userRepo.existsById("user-1")).thenReturn(true);
        when(mapper.toDocument(request)).thenReturn(doc);
        when(repo.save(doc)).thenReturn(doc);
        when(mapper.toResponse(doc)).thenReturn(response);

        // act
        var result = service.create(request);

        // assert
        assertThat(result).isSameAs(response);
        verify(repo).save(doc);
    }

    @Test
    void create_shouldThrowWhenUserNotFound() {
        var request = buildRequest();
        when(userRepo.existsById("user-1")).thenReturn(false);

        assertThatThrownBy(() -> service.create(request))
                .isInstanceOf(NoSuchElementException.class)
                .hasMessageContaining("User not found");

        verify(repo, never()).save(any());
    }

    // ── FIND BY ID ──────────────────────────────────────────────────────

    @Test
    void findById_shouldReturnResponse() {
        var doc = buildDocument("id-1");
        var response = buildResponse("id-1");

        when(repo.findById("id-1")).thenReturn(Optional.of(doc));
        when(mapper.toResponse(doc)).thenReturn(response);

        var result = service.findById("id-1");

        assertThat(result).isSameAs(response);
    }

    @Test
    void findById_shouldThrowWhenNotFound() {
        when(repo.findById("missing")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.findById("missing"))
                .isInstanceOf(NoSuchElementException.class)
                .hasMessageContaining("não encontrada");
    }

    // ── FIND BY OWNER ────────────────────────────────────────────────────

    @Test
    void findByOwnerId_shouldReturnResponse() {
        var doc = buildDocument("id-1");
        var response = buildResponse("id-1");

        when(repo.findByOwnerId("user-1")).thenReturn(List.of(doc));
        when(mapper.toResponse(doc)).thenReturn(response);

        var result = service.findByOwnerId("user-1");

        assertThat(result).hasSize(1);
        assertThat(result.get(0)).isSameAs(response);
    }

    @Test
    void findByOwnerId_shouldReturnEmptyListWhenNotFound() {
        when(repo.findByOwnerId("user-unknown")).thenReturn(List.of());

        var result = service.findByOwnerId("user-unknown");

        assertThat(result).isEmpty();
    }

    // ── UPDATE ──────────────────────────────────────────────────────────

    @Test
    void update_shouldSaveAndReturnResponse() {
        var request = buildRequest();
        request.setNomeFantasia("Academia Atualizada");
        var existingDoc = buildDocument("id-1");
        var newDoc = buildDocument("id-1");
        var response = buildResponse("id-1");

        when(repo.findById("id-1")).thenReturn(Optional.of(existingDoc));
        when(mapper.toDocument(request)).thenReturn(newDoc);
        when(repo.save(newDoc)).thenReturn(newDoc);
        when(mapper.toResponse(newDoc)).thenReturn(response);

        var result = service.update("id-1", request);

        assertThat(result).isSameAs(response);
        verify(repo).save(newDoc);
    }

    @Test
    void update_shouldThrowWhenNotFound() {
        var request = buildRequest();
        when(repo.findById("missing")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.update("missing", request))
                .isInstanceOf(NoSuchElementException.class)
                .hasMessageContaining("não encontrada");
    }

    // ── DELETE ──────────────────────────────────────────────────────────

    @Test
    void delete_shouldCallRepository() {
        service.delete("id-1");

        verify(repo).deleteById("id-1");
    }

    @Test
    void create_unifiedWithTenantRepository_createsTenantAndSyncsOwner() {
        TenantRepository tenantRepo = mock(TenantRepository.class);
        UserPermissionService permService = mock(UserPermissionService.class);
        service.setTenantRepository(tenantRepo);
        service.setUserPermissionService(permService);

        String cnpj = TestDocumentGenerator.nextValidCnpj();
        var request = new AcademiaRequest("user-1", "Gym Unificada", "Gym LTDA",
                TestDocumentGenerator.formatCnpj(cnpj), null, "11999990000");

        UserDocument owner = new UserDocument("user-1", "owner", "owner@test.com", "pw", new java.util.HashMap<>(), true);
        when(userRepo.findById("user-1")).thenReturn(Optional.of(owner));
        when(tenantRepo.existsByDocumentNumber(cnpj)).thenReturn(false);
        when(tenantRepo.existsBySlug("gym-unificada")).thenReturn(false);
        when(tenantRepo.save(any(TenantDocument.class))).thenAnswer(inv -> {
            TenantDocument t = inv.getArgument(0);
            t.setId("tenant-new");
            return t;
        });
        when(userRepo.save(any(UserDocument.class))).thenAnswer(inv -> inv.getArgument(0));

        AcademiaResponse resp = service.create(request);

        assertThat(resp.id()).isEqualTo("tenant-new");
        assertThat(resp.cnpj()).isEqualTo(cnpj);
        assertThat(owner.getTenantIds()).contains("tenant-new");
        assertThat(owner.getAcademiaRoles().get("tenant-new")).contains(RoleInitializer.ROLE_ADMIN_ID);
        verify(permService).evict("user-1");
    }

    @Test
    void update_preservesOwnerIdAndDetectsDuplicateCnpj() {
        TenantRepository tenantRepo = mock(TenantRepository.class);
        service.setTenantRepository(tenantRepo);

        String cnpjA = TestDocumentGenerator.nextValidCnpj();
        String cnpjOther = TestDocumentGenerator.nextValidCnpj();
        TenantDocument existing = new TenantDocument("acad-1", TenantType.ACADEMIA, "Gym", "gym", cnpjA, "Gym LTDA", "original-owner");
        TenantDocument other = new TenantDocument("acad-2", TenantType.ACADEMIA, "Other", "other", cnpjOther, "Other LTDA", "other-owner");

        when(tenantRepo.findById("acad-1")).thenReturn(Optional.of(existing));
        when(tenantRepo.findByDocumentNumber(cnpjA)).thenReturn(Optional.of(existing));
        when(tenantRepo.save(any(TenantDocument.class))).thenAnswer(inv -> inv.getArgument(0));

        var takeoverReq = new AcademiaRequest("attacker-owner", "Gym Renamed", "Gym LTDA", cnpjA, null, "11999990000");
        AcademiaResponse updated = service.update("acad-1", takeoverReq);

        assertThat(updated.ownerId()).isEqualTo("original-owner");
        assertThat(updated.nomeFantasia()).isEqualTo("Gym Renamed");

        when(tenantRepo.findByDocumentNumber(cnpjOther)).thenReturn(Optional.of(other));
        var dupReq = new AcademiaRequest("attacker-owner", "Gym Renamed", "Gym LTDA", cnpjOther, null, "11999990000");
        assertThatThrownBy(() -> service.update("acad-1", dupReq))
                .isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
    }

    @Test
    void update_rejectsInactiveTenant() {
        TenantRepository tenantRepo = mock(TenantRepository.class);
        service.setTenantRepository(tenantRepo);

        TenantDocument inactive = new TenantDocument("acad-off", TenantType.ACADEMIA, "Gym", "gym",
                TestDocumentGenerator.nextValidCnpj(), "Gym LTDA", "owner");
        inactive.setActive(false);
        when(tenantRepo.findById("acad-off")).thenReturn(Optional.of(inactive));

        assertThatThrownBy(() -> service.update("acad-off", buildRequest()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("inativa");
        verify(tenantRepo, never()).save(any(TenantDocument.class));
    }

    @Test
    void updateFromSelf_rejectsInactiveTenant() {
        TenantRepository tenantRepo = mock(TenantRepository.class);
        service.setTenantRepository(tenantRepo);

        TenantDocument inactive = new TenantDocument("acad-off2", TenantType.ACADEMIA, "Gym", "gym",
                TestDocumentGenerator.nextValidCnpj(), "Gym LTDA", "owner");
        inactive.setActive(false);
        when(tenantRepo.findById("acad-off2")).thenReturn(Optional.of(inactive));

        MinhaAcademiaRequest request = new MinhaAcademiaRequest();
        request.setNomeFantasia("Gym Renamed");

        assertThatThrownBy(() -> service.updateFromSelf("acad-off2", request))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("inativa");
        verify(tenantRepo, never()).save(any(TenantDocument.class));
    }

    @Test
    void updateFromSelf_rejectsInvalidCnpj() {
        TenantRepository tenantRepo = mock(TenantRepository.class);
        service.setTenantRepository(tenantRepo);

        TenantDocument active = new TenantDocument("acad-1", TenantType.ACADEMIA, "Gym", "gym",
                TestDocumentGenerator.nextValidCnpj(), "Gym LTDA", "owner");
        when(tenantRepo.findById("acad-1")).thenReturn(Optional.of(active));

        MinhaAcademiaRequest request = new MinhaAcademiaRequest();
        request.setNomeFantasia("Gym Renamed");
        request.setCnpj("123");

        assertThatThrownBy(() -> service.updateFromSelf("acad-1", request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("CNPJ inválido");
        verify(tenantRepo, never()).save(any(TenantDocument.class));
    }

    // ── HELPERS ─────────────────────────────────────────────────────────

    private AcademiaRequest buildRequest() {
        var request = new AcademiaRequest();
        request.setOwnerId("user-1");
        request.setNomeFantasia("Academia Teste");
        request.setCnpj("12.345.678/0001-95");
        request.setTelefone("11999999999");
        return request;
    }

    private AcademiaDocument buildDocument(String id) {
        return new AcademiaDocument(id, "user-1", "12.345.678/0001-95",
                "Academia Teste", null, null, "11999999999");
    }

    private AcademiaResponse buildResponse(String id) {
        return new AcademiaResponse(id, "user-1", "Academia Teste",
                null, "12.345.678/0001-95", null, "11999999999", null, null);
    }
}

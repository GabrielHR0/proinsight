package com.prosup.proinsight.api.controller.api.v1;

import com.prosup.proinsight.api.dto.response.PageResponse;
import com.prosup.proinsight.api.dto.response.ProtocoloDetalheResponse;
import com.prosup.proinsight.api.dto.response.ProtocoloHubResponse;
import com.prosup.proinsight.api.dto.response.ProtocoloResumoResponse;
import com.prosup.proinsight.api.pagination.PageQuery;
import com.prosup.proinsight.api.pagination.PaginationSupport;
import com.prosup.proinsight.service.ProtocoloHubService;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@Validated
@RestController
@RequestMapping("/avaliacoes")
public class ProtocoloHubController {

    private final ProtocoloHubService hubService;

    public ProtocoloHubController(ProtocoloHubService hubService) {
        this.hubService = hubService;
    }

    @GetMapping("/hub")
    @PreAuthorize("(hasAuthority('PROTOCOLOS_LER') or @auth.hasNoTenants()) and @auth.isCurrentUser(#userId)")
    public ResponseEntity<ProtocoloHubResponse> getHub(@NotBlank @RequestParam String userId) {
        var hub = hubService.getHub(userId);
        return ResponseEntity.ok(hub);
    }

    @GetMapping("/protocolos")
    @PreAuthorize("hasAuthority('PROTOCOLOS_LER') or @auth.hasNoTenants()")
    public ResponseEntity<PageResponse<ProtocoloResumoResponse>> listarProtocolos(
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String cursor,
            @RequestParam(required = false) Integer page) {
        return ResponseEntity.ok(PaginationSupport.page(
                hubService.listarTodos(), PageQuery.of(size, cursor, page)));
    }

    @GetMapping("/protocolos/{id}")
    @PreAuthorize("hasAuthority('PROTOCOLOS_LER') or @auth.hasNoTenants()")
    public ResponseEntity<ProtocoloDetalheResponse> getDetalheProtocolo(@PathVariable String id) {
        var detalhe = hubService.getDetalhe(id);
        return ResponseEntity.ok(detalhe);
    }

    @PostMapping("/favoritos")
    @PreAuthorize("(hasAuthority('PROTOCOLOS_LER') or @auth.hasNoTenants()) and @auth.isCurrentUser(#userId)")
    public ResponseEntity<Void> favoritar(@NotBlank @RequestParam String userId, @NotBlank @RequestParam String protocoloId) {
        hubService.favoritar(userId, protocoloId);
        return ResponseEntity.ok().build();
    }

    @DeleteMapping("/favoritos")
    @PreAuthorize("(hasAuthority('PROTOCOLOS_LER') or @auth.hasNoTenants()) and @auth.isCurrentUser(#userId)")
    public ResponseEntity<Void> desfavoritar(@NotBlank @RequestParam String userId, @NotBlank @RequestParam String protocoloId) {
        hubService.desfavoritar(userId, protocoloId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/favoritos")
    @PreAuthorize("(hasAuthority('PROTOCOLOS_LER') or @auth.hasNoTenants()) and @auth.isCurrentUser(#userId)")
    public ResponseEntity<PageResponse<ProtocoloResumoResponse>> listarFavoritos(
            @NotBlank @RequestParam String userId,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String cursor,
            @RequestParam(required = false) Integer page) {
        return ResponseEntity.ok(PaginationSupport.page(
                hubService.listarFavoritos(userId), PageQuery.of(size, cursor, page)));
    }

    @GetMapping("/favoritos/verificar")
    @PreAuthorize("(hasAuthority('PROTOCOLOS_LER') or @auth.hasNoTenants()) and @auth.isCurrentUser(#userId)")
    public ResponseEntity<Map<String, Boolean>> verificarFavorito(@NotBlank @RequestParam String userId, @NotBlank @RequestParam String protocoloId) {
        boolean isFavorito = hubService.isFavorito(userId, protocoloId);
        return ResponseEntity.ok(Map.of("isFavorito", isFavorito));
    }
}

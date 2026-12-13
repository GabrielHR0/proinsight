package com.prosup.proinsight.api.controller.api.v1;

import com.prosup.proinsight.api.annotation.Audited;
import com.prosup.proinsight.api.dto.response.LaudoVerificacaoResponse;
import com.prosup.proinsight.config.TenantCheck;
import com.prosup.proinsight.service.laudo.LaudoService;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/laudos")
public class LaudoController {

    private final LaudoService laudoService;

    public LaudoController(LaudoService laudoService) {
        this.laudoService = laudoService;
    }

    @GetMapping("/{avaliacaoId}/pdf")
    @Audited
    @TenantCheck
    @PreAuthorize("hasAuthority('AVALIACOES_LER')")
    public ResponseEntity<byte[]> baixarPdf(@PathVariable String avaliacaoId) {
        byte[] pdf = laudoService.gerarPdf(avaliacaoId);
        String filename = "laudo-" + avaliacaoId + ".pdf";
        return ResponseEntity.ok()
            .contentType(MediaType.APPLICATION_PDF)
            .header(HttpHeaders.CONTENT_DISPOSITION,
                ContentDisposition.inline().filename(filename).build().toString())
            .cacheControl(CacheControl.noStore())
            .body(pdf);
    }

    @GetMapping("/verificacao/{codigo}")
    public ResponseEntity<LaudoVerificacaoResponse> verificar(@PathVariable String codigo) {
        return ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(laudoService.verificar(codigo));
    }
}

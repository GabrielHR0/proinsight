package com.prosup.proinsight.service.handler;

import com.prosup.proinsight.api.dto.request.AvaliacaoBioimpedanciaRequest;
import com.prosup.proinsight.api.dto.response.AvaliacaoBioimpedanciaResponse;
import com.prosup.proinsight.config.TenantContext;
import com.prosup.proinsight.domain.enums.Protocolo;
import com.prosup.proinsight.infrastructure.persistence.document.AvaliacaoFisicaDocument;
import com.prosup.proinsight.infrastructure.persistence.document.MedicaoBioimpedanciaDocument;
import com.prosup.proinsight.infrastructure.persistence.repository.ProtocoloAvaliacaoRepository;
import com.prosup.proinsight.service.AvaliacaoService;
import com.prosup.proinsight.service.ClassificacaoBioimpedanciaService;
import com.prosup.proinsight.service.ClienteService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

@Service
public class AvaliacaoBioimpedanciaHandler {

    public static final String DEFAULT_PROTOCOL_ID = "protocolo_bioimpedancia";

    private final ProtocoloAvaliacaoRepository protocoloRepository;
    private final AvaliacaoService avaliacaoService;

    @Autowired(required = false)
    @Lazy
    private ClienteService clienteService;

    @Autowired(required = false)
    @Lazy
    private ClassificacaoBioimpedanciaService classificacaoService;

    public AvaliacaoBioimpedanciaHandler(
        ProtocoloAvaliacaoRepository protocoloRepository,
        AvaliacaoService avaliacaoService
    ) {
        this.protocoloRepository = protocoloRepository;
        this.avaliacaoService = avaliacaoService;
    }

    public void setClienteService(ClienteService clienteService) {
        this.clienteService = clienteService;
    }

    public void setClassificacaoService(ClassificacaoBioimpedanciaService classificacaoService) {
        this.classificacaoService = classificacaoService;
    }

    public AvaliacaoBioimpedanciaResponse processar(AvaliacaoBioimpedanciaRequest request) {
        validarAcessoCliente(request.clienteId());

        String protocoloId = normalizarProtocoloId(request.protocoloId());
        var protocolo = protocoloRepository.findById(protocoloId)
            .orElseThrow(() -> new NoSuchElementException("Protocolo nao encontrado: " + protocoloId));
        if (protocolo.getProtocolo() != Protocolo.BIOIMPEDANCIA) {
            throw new IllegalArgumentException("Protocolo nao e de bioimpedancia: " + protocoloId);
        }

        var medicao = new MedicaoBioimpedanciaDocument();
        medicao.setMedidoEm(request.medidoEm() != null ? request.medidoEm() : Instant.now());
        medicao.setObservacoes(request.observacoes());
        medicao.setPesoKg(request.pesoKg());
        medicao.setAlturaCm(request.alturaCm());
        medicao.setPercentualGordura(request.percentualGordura());
        if (classificacaoService != null) {
            medicao.setClassificacaoBioimpedancia(classificacaoService.classificar(
                protocolo, request.clienteId(), request.percentualGordura()));
        }

        double massaGordaKg = request.massaGordaKg() != null
            ? request.massaGordaKg()
            : request.pesoKg() * request.percentualGordura() / 100.0;
        double massaMagraKg = request.massaMagraKg() != null
            ? request.massaMagraKg()
            : request.pesoKg() - massaGordaKg;

        medicao.setMassaGordaKg(massaGordaKg);
        medicao.setMassaMagraKg(massaMagraKg);
        medicao.setAguaCorporalPercentual(request.aguaCorporalPercentual());
        medicao.setGorduraVisceral(request.gorduraVisceral());
        medicao.setTmbKcal(request.tmbKcal());
        medicao.setIdadeMetabolica(request.idadeMetabolica());

        var avaliacao = new AvaliacaoFisicaDocument();
        avaliacao.setClienteId(request.clienteId());
        avaliacao.setAvaliadorId(request.avaliadorId());
        avaliacao.setProtocoloId(protocoloId);
        avaliacao.setMedicoes(List.of(medicao));

        var saved = avaliacaoService.save(avaliacao);

        Map<String, Object> detalhes = new LinkedHashMap<>();
        detalhes.put("pesoKg", medicao.getPesoKg());
        detalhes.put("alturaCm", medicao.getAlturaCm());
        detalhes.put("percentualGordura", medicao.getPercentualGordura());
        detalhes.put("massaMagraKg", medicao.getMassaMagraKg());
        detalhes.put("massaGordaKg", medicao.getMassaGordaKg());
        putIfPresent(detalhes, "aguaCorporalPercentual", medicao.getAguaCorporalPercentual());
        putIfPresent(detalhes, "gorduraVisceral", medicao.getGorduraVisceral());
        putIfPresent(detalhes, "tmbKcal", medicao.getTmbKcal());
        putIfPresent(detalhes, "idadeMetabolica", medicao.getIdadeMetabolica());
        putIfPresent(detalhes, "classificacaoBioimpedancia", medicao.getClassificacaoBioimpedancia());
        putIfPresent(detalhes, "medidoEm", medicao.getMedidoEm());
        putIfPresent(detalhes, "observacoes", medicao.getObservacoes());

        return new AvaliacaoBioimpedanciaResponse(
            saved.getId(),
            request.clienteId(),
            request.avaliadorId(),
            protocoloId,
            protocolo.getNome(),
            "CONCLUIDA",
            detalhes
        );
    }

    private void validarAcessoCliente(String clienteId) {
        if (clienteService == null) {
            return;
        }
        boolean tenantContextAtivo = TenantContext.isInHttpRequest()
            || TenantContext.getAcademiaId() != null && !TenantContext.getAcademiaId().isBlank();
        if (tenantContextAtivo) {
            clienteService.validarAcessoCliente(clienteId);
        }
    }

    private static String normalizarProtocoloId(String protocoloId) {
        return protocoloId == null || protocoloId.isBlank()
            ? DEFAULT_PROTOCOL_ID
            : protocoloId.trim();
    }

    private static void putIfPresent(Map<String, Object> target, String key, Object value) {
        if (value != null) {
            target.put(key, value);
        }
    }
}

package com.prosup.proinsight.service;

import com.prosup.proinsight.api.dto.response.DadosPreAvaliacaoResponse;
import com.prosup.proinsight.config.TenantCheck;
import com.prosup.proinsight.config.TenantContext;
import com.prosup.proinsight.infrastructure.persistence.document.ProtocoloAvaliacaoDocument;
import com.prosup.proinsight.infrastructure.persistence.repository.ClienteRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.ProtocoloAvaliacaoRepository;
import org.bson.Document;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.util.List;
import java.util.NoSuchElementException;

@Service
public class PreAvaliacaoService {

    private final ClienteRepository clienteRepository;
    private final ProtocoloAvaliacaoRepository protocoloRepository;
    private final MongoTemplate mongoTemplate;

    @Autowired(required = false)
    private ClienteService clienteService;

    public void setClienteService(ClienteService clienteService) {
        this.clienteService = clienteService;
    }

    public PreAvaliacaoService(ClienteRepository clienteRepository,
                               ProtocoloAvaliacaoRepository protocoloRepository,
                               MongoTemplate mongoTemplate) {
        this.clienteRepository = clienteRepository;
        this.protocoloRepository = protocoloRepository;
        this.mongoTemplate = mongoTemplate;
    }

    @TenantCheck
    @SuppressWarnings("unchecked")
    public DadosPreAvaliacaoResponse buscarDados(String clienteId, String protocoloId) {
        String tenantId = TenantContext.getAcademiaId();
        if (TenantContext.isInHttpRequest() && (tenantId == null || tenantId.isBlank())) {
            throw new AccessDeniedException("Acesso a dados pré-avaliação exige X-Academia-Id");
        }
        var cliente = (clienteService != null && (TenantContext.isInHttpRequest() || (tenantId != null && !tenantId.isBlank())))
                ? clienteService.validarAcessoCliente(clienteId)
                : clienteRepository.findById(clienteId)
                    .orElseThrow(() -> new NoSuchElementException("Cliente não encontrado: " + clienteId));

        String protocoloImcId = protocoloRepository.findFirstByCategoria("IMC")
                .map(ProtocoloAvaliacaoDocument::getId)
                .orElse(null);

        Integer idade = null;
        if (cliente.getDataNascimento() != null) {
            idade = Period.between(cliente.getDataNascimento(), LocalDate.now()).getYears();
        }

        Double pesoKg = null;
        Integer alturaCm = null;
        Instant dataUltimoImc = null;

        if (protocoloImcId != null) {
            Criteria criteria = Criteria.where("clienteId").is(clienteId)
                    .and("protocoloId").is(protocoloImcId);
            if (tenantId != null && !tenantId.isBlank()) {
                criteria = criteria.and("academiaId").is(tenantId);
            }
            var query = new Query(criteria)
                .with(Sort.by(Sort.Direction.DESC, "createdAt"))
                .limit(1);
            query.fields().include("createdAt").include("medicoes");

            var rawDoc = mongoTemplate.findOne(query, Document.class, "avaliacoesFisicas");
            if (rawDoc != null) {
                dataUltimoImc = rawDoc.getDate("createdAt") != null
                    ? rawDoc.getDate("createdAt").toInstant()
                    : null;

                var medicoes = (List<Document>) rawDoc.get("medicoes");
                if (medicoes != null) {
                    for (var m : medicoes) {
                        var tipo = m.getString("tipo");
                        if ("IMC".equals(tipo)) {
                            Object rawMassa = m.get("massaCorporalGramas");
                            if (rawMassa instanceof Number numMassa) {
                                pesoKg = numMassa.doubleValue() / 1000.0;
                            }
                            Object rawAltura = m.get("alturaCm");
                            if (rawAltura instanceof Number numAltura) {
                                alturaCm = numAltura.intValue();
                            }
                            break;
                        }
                    }
                }
            }
        }

        return new DadosPreAvaliacaoResponse(
            protocoloId,
            protocoloImcId,
            cliente.getSexo(),
            idade,
            pesoKg,
            alturaCm,
            dataUltimoImc
        );
    }
}

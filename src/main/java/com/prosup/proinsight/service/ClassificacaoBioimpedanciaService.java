package com.prosup.proinsight.service;

import com.prosup.proinsight.api.dto.response.ReferenciaClassificacaoResponse;
import com.prosup.proinsight.domain.enums.Sexo;
import com.prosup.proinsight.domain.model.TabelaClassificacao;
import com.prosup.proinsight.infrastructure.persistence.document.ClienteDocument;
import com.prosup.proinsight.infrastructure.persistence.document.ProtocoloAvaliacaoDocument;
import com.prosup.proinsight.infrastructure.persistence.document.TabelaClassificacaoDocument;
import com.prosup.proinsight.infrastructure.persistence.mapper.TabelaClassificacaoMapper;
import com.prosup.proinsight.infrastructure.persistence.repository.ClienteRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.TabelaClassificacaoRepository;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.Period;

@Service
public class ClassificacaoBioimpedanciaService {

    private final TabelaClassificacaoRepository tabelaRepository;
    private final TabelaClassificacaoMapper tabelaMapper;
    private final ClienteRepository clienteRepository;
    private final ReferenciaClassificacaoService referenciaService;

    public ClassificacaoBioimpedanciaService(TabelaClassificacaoRepository tabelaRepository,
                                             TabelaClassificacaoMapper tabelaMapper,
                                             ClienteRepository clienteRepository,
                                             ReferenciaClassificacaoService referenciaService) {
        this.tabelaRepository = tabelaRepository;
        this.tabelaMapper = tabelaMapper;
        this.clienteRepository = clienteRepository;
        this.referenciaService = referenciaService;
    }

    public String classificar(ProtocoloAvaliacaoDocument protocolo, String clienteId, Double percentualGordura) {
        if (protocolo == null || percentualGordura == null || clienteId == null || clienteId.isBlank()) {
            return null;
        }
        String tabelaId = protocolo.getTabelaClassificacaoId();
        if (tabelaId == null || tabelaId.isBlank()) {
            return null;
        }
        ClienteDocument cliente = clienteRepository.findById(clienteId).orElse(null);
        if (cliente == null) {
            return null;
        }
        TabelaClassificacaoDocument documento = tabelaRepository.findById(tabelaId).orElse(null);
        if (documento == null) {
            return null;
        }
        TabelaClassificacao tabela = tabelaMapper.toDomain(documento);
        if (tabela == null || tabela.getRaiz() == null) {
            return null;
        }
        Sexo sexo = cliente.getSexo();
        Integer idade = idade(cliente.getDataNascimento());
        ReferenciaClassificacaoResponse referencia = referenciaService.extrair(tabela.getRaiz(), sexo, idade);
        return referenciaService.classificar(referencia, percentualGordura);
    }

    private static Integer idade(LocalDate nascimento) {
        return nascimento == null ? null : Period.between(nascimento, LocalDate.now()).getYears();
    }
}

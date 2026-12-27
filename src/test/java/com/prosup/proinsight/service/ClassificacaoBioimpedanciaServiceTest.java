package com.prosup.proinsight.service;

import com.prosup.proinsight.api.dto.response.ReferenciaClassificacaoResponse;
import com.prosup.proinsight.domain.enums.Sexo;
import com.prosup.proinsight.domain.model.TabelaClassificacao;
import com.prosup.proinsight.domain.model.composite.Component;
import com.prosup.proinsight.infrastructure.persistence.document.ClienteDocument;
import com.prosup.proinsight.infrastructure.persistence.document.ProtocoloAvaliacaoDocument;
import com.prosup.proinsight.infrastructure.persistence.document.TabelaClassificacaoDocument;
import com.prosup.proinsight.infrastructure.persistence.mapper.TabelaClassificacaoMapper;
import com.prosup.proinsight.infrastructure.persistence.repository.ClienteRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.TabelaClassificacaoRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ClassificacaoBioimpedanciaServiceTest {

    @Mock private TabelaClassificacaoRepository tabelaRepository;
    @Mock private TabelaClassificacaoMapper tabelaMapper;
    @Mock private ClienteRepository clienteRepository;
    @Mock private ReferenciaClassificacaoService referenciaService;

    private ClassificacaoBioimpedanciaService service;

    @BeforeEach
    void setUp() {
        service = new ClassificacaoBioimpedanciaService(
            tabelaRepository, tabelaMapper, clienteRepository, referenciaService);
    }

    @Test
    void deveResolverTabelaPelaIdadeESexoEClassificarPercentualDeGordura() {
        var protocolo = new ProtocoloAvaliacaoDocument();
        protocolo.setTabelaClassificacaoId("classificacao_gordura_corporal");
        var cliente = new ClienteDocument();
        cliente.setSexo(Sexo.MASCULINO);
        cliente.setDataNascimento(LocalDate.now().minusYears(32).minusDays(1));
        var tabela = mock(TabelaClassificacao.class);
        var raiz = mock(Component.class);
        when(tabela.getRaiz()).thenReturn(raiz);
        var referencia = new ReferenciaClassificacaoResponse(null, null, null, List.of());

        when(clienteRepository.findById("cliente-1")).thenReturn(Optional.of(cliente));
        when(tabelaRepository.findById("classificacao_gordura_corporal"))
            .thenReturn(Optional.of(new TabelaClassificacaoDocument()));
        when(tabelaMapper.toDomain(any(TabelaClassificacaoDocument.class))).thenReturn(tabela);
        when(referenciaService.extrair(raiz, Sexo.MASCULINO, 32)).thenReturn(referencia);
        when(referenciaService.classificar(referencia, 24.5)).thenReturn("BOM");

        assertThat(service.classificar(protocolo, "cliente-1", 24.5)).isEqualTo("BOM");
        verify(referenciaService).classificar(referencia, 24.5);
    }

    @Test
    void deveRetornarNullParaEntradasOuDependenciasAusentes() {
        var protocolo = new ProtocoloAvaliacaoDocument();

        assertThat(service.classificar(null, "cliente-1", 24.5)).isNull();
        assertThat(service.classificar(protocolo, "cliente-1", 24.5)).isNull();
        assertThat(service.classificar(protocolo, " ", 24.5)).isNull();
        assertThat(service.classificar(protocolo, "cliente-1", null)).isNull();

        protocolo.setTabelaClassificacaoId("tabela-1");
        when(clienteRepository.findById("cliente-1")).thenReturn(Optional.empty());
        assertThat(service.classificar(protocolo, "cliente-1", 24.5)).isNull();
        verifyNoInteractions(tabelaRepository, tabelaMapper);
    }

    @Test
    void deveRetornarNullQuandoTabelaOuRaizNaoExistem() {
        var protocolo = new ProtocoloAvaliacaoDocument();
        protocolo.setTabelaClassificacaoId("tabela-1");
        var cliente = new ClienteDocument();
        cliente.setSexo(Sexo.FEMININO);
        when(clienteRepository.findById("cliente-1")).thenReturn(Optional.of(cliente));

        assertThat(service.classificar(protocolo, "cliente-1", 24.5)).isNull();

        when(tabelaRepository.findById("tabela-1"))
            .thenReturn(Optional.of(new TabelaClassificacaoDocument()));
        when(tabelaMapper.toDomain(any(TabelaClassificacaoDocument.class)))
            .thenReturn(mock(TabelaClassificacao.class));

        assertThat(service.classificar(protocolo, "cliente-1", 24.5)).isNull();
    }
}

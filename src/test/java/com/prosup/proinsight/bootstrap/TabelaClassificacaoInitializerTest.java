package com.prosup.proinsight.bootstrap;

import com.prosup.proinsight.config.properties.TabelaClassificacaoProperties;
import com.prosup.proinsight.infrastructure.persistence.document.TabelaClassificacaoDocument;
import com.prosup.proinsight.infrastructure.persistence.repository.TabelaClassificacaoRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TabelaClassificacaoInitializerTest {

    @Mock
    private TabelaClassificacaoRepository repository;

    private TabelaClassificacaoProperties properties;
    private TabelaClassificacaoInitializer initializer;

    @BeforeEach
    void setUp() {
        properties = new TabelaClassificacaoProperties();
        properties.setCooperId("cooper");
        properties.setEsteiraIncrementalId("esteira");
        properties.setImcId("imc");
        properties.setGorduraCorporalId("gordura");
        properties.setFullertonSentarLevantarId("fullerton-sl");
        properties.setFullertonFlexaoCotoveloId("fullerton-fc");
        properties.setFullertonMarcha2MinId("fullerton-m2");
        properties.setFullertonSentarAlcancarPesId("fullerton-sap");
        properties.setFullertonAlcancarCostasId("fullerton-ac");
        properties.setFullertonLevantarCaminharId("fullerton-lc");
        initializer = new TabelaClassificacaoInitializer(repository, properties);
    }

    @Test
    @DisplayName("Primeira execução salva 10 tabelas e segunda execução com dados idênticos não grava nada")
    void secondRunWithUnchangedTablesSkipsSaves() {
        Map<String, TabelaClassificacaoDocument> store = new HashMap<>();

        when(repository.existsById(anyString())).thenAnswer(inv -> store.containsKey(inv.getArgument(0)));
        when(repository.findById(anyString())).thenAnswer(inv -> Optional.ofNullable(store.get(inv.getArgument(0))));
        when(repository.save(any(TabelaClassificacaoDocument.class))).thenAnswer(inv -> {
            TabelaClassificacaoDocument doc = inv.getArgument(0);
            store.put(doc.getId(), doc);
            return doc;
        });

        initializer.run();
        assertThat(store).hasSize(10);
        verify(repository, times(10)).save(any(TabelaClassificacaoDocument.class));

        clearInvocations(repository);

        initializer.run();
        verify(repository, never()).save(any(TabelaClassificacaoDocument.class));
    }

    @Test
    @DisplayName("Execução subsequente atualiza tabela Fullerton quando o nome ou estrutura muda")
    void subsequentRunUpdatesWhenFullertonDiffers() {
        Map<String, TabelaClassificacaoDocument> store = new HashMap<>();

        when(repository.existsById(anyString())).thenAnswer(inv -> store.containsKey(inv.getArgument(0)));
        when(repository.findById(anyString())).thenAnswer(inv -> Optional.ofNullable(store.get(inv.getArgument(0))));
        when(repository.save(any(TabelaClassificacaoDocument.class))).thenAnswer(inv -> {
            TabelaClassificacaoDocument doc = inv.getArgument(0);
            store.put(doc.getId(), doc);
            return doc;
        });

        initializer.run();
        store.get("fullerton-sl").setNome("Nome antigo");
        clearInvocations(repository);

        initializer.run();

        verify(repository, times(1)).save(any(TabelaClassificacaoDocument.class));
        assertThat(store.get("fullerton-sl").getNome())
                .isEqualTo("Classificação Fullerton - Sentar e Levantar 30s");
    }
}

package com.prosup.proinsight.bootstrap;

import com.prosup.proinsight.config.properties.TabelaClassificacaoProperties;
import com.prosup.proinsight.infrastructure.persistence.document.ProtocoloAvaliacaoDocument;
import com.prosup.proinsight.infrastructure.persistence.repository.ProtocoloAvaliacaoRepository;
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
class ProtocoloAvaliacaoInitializerTest {

    @Mock
    private ProtocoloAvaliacaoRepository repository;

    private ProtocoloAvaliacaoInitializer initializer;

    @BeforeEach
    void setUp() {
        TabelaClassificacaoProperties props = new TabelaClassificacaoProperties();
        props.setCooperId("cooper");
        props.setEsteiraIncrementalId("esteira");
        props.setImcId("imc");
        props.setFullertonSentarLevantarId("fullerton-sl");
        props.setFullertonFlexaoCotoveloId("fullerton-fc");
        props.setFullertonMarcha2MinId("fullerton-m2");
        props.setFullertonSentarAlcancarPesId("fullerton-sap");
        props.setFullertonAlcancarCostasId("fullerton-ac");
        props.setFullertonLevantarCaminharId("fullerton-lc");
        initializer = new ProtocoloAvaliacaoInitializer(repository, props);
    }

    @Test
    @DisplayName("Primeira execução salva 4 protocolos e segunda execução idêntica não regrava")
    void secondRunWithUnchangedProtocolsSkipsSaves() {
        Map<String, ProtocoloAvaliacaoDocument> store = new HashMap<>();

        when(repository.findById(anyString())).thenAnswer(inv -> Optional.ofNullable(store.get(inv.getArgument(0))));
        when(repository.save(any(ProtocoloAvaliacaoDocument.class))).thenAnswer(inv -> {
            ProtocoloAvaliacaoDocument doc = inv.getArgument(0);
            store.put(doc.getId(), doc);
            return doc;
        });

        initializer.run();
        assertThat(store).hasSize(4);
        verify(repository, times(4)).save(any(ProtocoloAvaliacaoDocument.class));

        clearInvocations(repository);

        initializer.run();
        verify(repository, never()).save(any(ProtocoloAvaliacaoDocument.class));
    }
}

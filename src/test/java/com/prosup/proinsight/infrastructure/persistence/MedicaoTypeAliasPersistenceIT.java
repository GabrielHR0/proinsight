package com.prosup.proinsight.infrastructure.persistence;

import com.prosup.proinsight.AbstractIntegrationTest;
import com.prosup.proinsight.infrastructure.persistence.document.AvaliacaoFisicaDocument;
import com.prosup.proinsight.infrastructure.persistence.document.MedicaoBioimpedanciaDocument;
import com.prosup.proinsight.infrastructure.persistence.document.MedicaoFuncionalDocument;
import com.prosup.proinsight.infrastructure.persistence.document.MedicaoImcDocument;
import com.prosup.proinsight.infrastructure.persistence.document.MedicaoVo2MaxDocument;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.mapping.MongoMappingContext;
import org.springframework.data.mongodb.core.mapping.MongoPersistentEntity;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class MedicaoTypeAliasPersistenceIT extends AbstractIntegrationTest {

    @Autowired
    private MongoTemplate mongoTemplate;

    @Autowired
    private MongoMappingContext mappingContext;

    private final String avaliacaoId = new ObjectId().toHexString();

    @AfterEach
    void cleanup() {
        mongoTemplate.getCollection("avaliacoesFisicas")
            .deleteOne(new Document("_id", new ObjectId(avaliacaoId)));
    }

    @Test
    @DisplayName("aliases das medicoes sao registrados eagerly no mapping context")
    void aliasesDeMedicaoSaoRegistradosNaInicializacao() {
        Set<Class<?>> persistentTypes = mappingContext.getPersistentEntities().stream()
            .map(MongoPersistentEntity::getType)
            .collect(Collectors.toSet());

        assertThat(persistentTypes).contains(
            MedicaoVo2MaxDocument.class,
            MedicaoImcDocument.class,
            MedicaoBioimpedanciaDocument.class,
            MedicaoFuncionalDocument.class
        );
    }

    @Test
    @DisplayName("leitura a frio resolve o alias medicaoBioimpedancia sem save previo")
    void leituraAFrioResolveAliasDeMedicao() {
        Document medicao = new Document("tipo", "BIOIMPEDANCIA")
            .append("pesoKg", 81.4)
            .append("percentualGordura", 14.2)
            .append("massaMagraKg", 69.8)
            .append("massaGordaKg", 11.6)
            .append("_class", "medicaoBioimpedancia");

        Document avaliacao = new Document("_id", new ObjectId(avaliacaoId))
            .append("clienteId", "cliente-1")
            .append("avaliadorId", "user-1")
            .append("academiaId", "academia_padrao")
            .append("protocoloId", "protocolo_pollock_7dobras")
            .append("medicoes", List.of(medicao))
            .append("_class", AvaliacaoFisicaDocument.class.getName());

        mongoTemplate.getCollection("avaliacoesFisicas").insertOne(avaliacao);

        AvaliacaoFisicaDocument loaded = mongoTemplate.findById(avaliacaoId, AvaliacaoFisicaDocument.class);

        assertThat(loaded).isNotNull();
        assertThat(loaded.getMedicoes()).hasSize(1);
        assertThat(loaded.getMedicoes().get(0)).isInstanceOf(MedicaoBioimpedanciaDocument.class);
    }
}

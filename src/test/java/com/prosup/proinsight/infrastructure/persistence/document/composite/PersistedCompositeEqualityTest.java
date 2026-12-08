package com.prosup.proinsight.infrastructure.persistence.document.composite;

import com.prosup.proinsight.domain.enums.TipoLimite;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PersistedCompositeEqualityTest {

    @Test
    @DisplayName("PersistedNivelForca implementa equals/hashCode estrutural para todos os campos")
    void persistedNivelForcaStructuralEqualsAndHashCode() {
        var a = new PersistedNivelForca("Força", 3, "Bom", 40.0, 60.0, TipoLimite.INCLUSIVO, TipoLimite.EXCLUSIVO);
        var b = new PersistedNivelForca("Força", 3, "Bom", 40.0, 60.0, TipoLimite.INCLUSIVO, TipoLimite.EXCLUSIVO);

        // Reflexividade, simetria e consistência de hashCode
        assertThat(a).isEqualTo(a);
        assertThat(a).isEqualTo(b);
        assertThat(b).isEqualTo(a);
        assertThat(a.hashCode()).isEqualTo(b.hashCode());
        assertThat(a).isNotEqualTo(null);
        assertThat(a).isNotEqualTo("other");

        // Desigualdade por campo individual
        var diffNome = new PersistedNivelForca("Outro", 3, "Bom", 40.0, 60.0, TipoLimite.INCLUSIVO, TipoLimite.EXCLUSIVO);
        var diffNivel = new PersistedNivelForca("Força", 4, "Bom", 40.0, 60.0, TipoLimite.INCLUSIVO, TipoLimite.EXCLUSIVO);
        var diffClassificacao = new PersistedNivelForca("Força", 3, "Ruim", 40.0, 60.0, TipoLimite.INCLUSIVO, TipoLimite.EXCLUSIVO);
        var diffMin = new PersistedNivelForca("Força", 3, "Bom", 41.0, 60.0, TipoLimite.INCLUSIVO, TipoLimite.EXCLUSIVO);
        var diffMax = new PersistedNivelForca("Força", 3, "Bom", 40.0, 61.0, TipoLimite.INCLUSIVO, TipoLimite.EXCLUSIVO);
        var diffTipoMin = new PersistedNivelForca("Força", 3, "Bom", 40.0, 60.0, TipoLimite.EXCLUSIVO, TipoLimite.EXCLUSIVO);
        var diffTipoMax = new PersistedNivelForca("Força", 3, "Bom", 40.0, 60.0, TipoLimite.INCLUSIVO, TipoLimite.INCLUSIVO);

        assertThat(a).isNotEqualTo(diffNome);
        assertThat(a).isNotEqualTo(diffNivel);
        assertThat(a).isNotEqualTo(diffClassificacao);
        assertThat(a).isNotEqualTo(diffMin);
        assertThat(a).isNotEqualTo(diffMax);
        assertThat(a).isNotEqualTo(diffTipoMin);
        assertThat(a).isNotEqualTo(diffTipoMax);
    }

    @Test
    @DisplayName("PersistedTabelaEquipamento implementa equals/hashCode estrutural incluindo componentes herdados")
    void persistedTabelaEquipamentoStructuralEqualsAndHashCode() {
        var child1 = new PersistedNivelForca("Força", 1, "Regular", 10.0, 20.0, TipoLimite.INCLUSIVO, TipoLimite.EXCLUSIVO);
        var child2 = new PersistedNivelForca("Força", 1, "Regular", 10.0, 20.0, TipoLimite.INCLUSIVO, TipoLimite.EXCLUSIVO);
        var differentChild = new PersistedNivelForca("Força", 2, "Bom", 20.0, 30.0, TipoLimite.INCLUSIVO, TipoLimite.EXCLUSIVO);

        var t1 = new PersistedTabelaEquipamento(null);
        t1.addComponente(child1);

        var t2 = new PersistedTabelaEquipamento(null);
        t2.addComponente(child2);

        // Reflexividade, simetria e hashCode consistente
        assertThat(t1).isEqualTo(t1);
        assertThat(t1).isEqualTo(t2);
        assertThat(t2).isEqualTo(t1);
        assertThat(t1.hashCode()).isEqualTo(t2.hashCode());
        assertThat(t1).isNotEqualTo(null);
        assertThat(t1).isNotEqualTo(new PersistedTabelaIdade());

        // Diferença em componentes herdados quebra igualdade
        var tDifferentChildren = new PersistedTabelaEquipamento(null);
        tDifferentChildren.addComponente(differentChild);
        assertThat(t1).isNotEqualTo(tDifferentChildren);
        assertThat(tDifferentChildren).isNotEqualTo(t1);

        var tEmpty = new PersistedTabelaEquipamento();
        assertThat(t1).isNotEqualTo(tEmpty);
    }
}

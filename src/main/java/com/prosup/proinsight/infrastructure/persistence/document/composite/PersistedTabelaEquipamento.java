package com.prosup.proinsight.infrastructure.persistence.document.composite;

import com.prosup.proinsight.domain.enums.Equipamento;
import org.springframework.data.annotation.TypeAlias;

import java.util.Objects;

@TypeAlias("persistedTabelaEquipamento")
public class PersistedTabelaEquipamento extends PersistedComposite {

    private Equipamento equipamento;

    public PersistedTabelaEquipamento() {
    }

    public PersistedTabelaEquipamento(Equipamento equipamento) {
        this.equipamento = equipamento;
    }

    public Equipamento getEquipamento() {
        return equipamento;
    }

    public void setEquipamento(Equipamento equipamento) {
        this.equipamento = equipamento;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        if (!super.equals(o)) return false;
        PersistedTabelaEquipamento that = (PersistedTabelaEquipamento) o;
        return equipamento == that.equipamento;
    }

    @Override
    public int hashCode() {
        return Objects.hash(super.hashCode(), equipamento);
    }
}

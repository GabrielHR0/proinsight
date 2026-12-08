package com.prosup.proinsight.infrastructure.persistence.document.composite;

import com.prosup.proinsight.domain.enums.Protocolo;
import org.springframework.data.annotation.TypeAlias;

import java.util.Objects;

@TypeAlias("persistedTabelaVo2Max")
public class PersistedTabelaVo2Max extends PersistedComposite {

    private Protocolo protocolo;

    public PersistedTabelaVo2Max() {}

    public PersistedTabelaVo2Max(Protocolo protocolo) {
        this.protocolo = protocolo;
    }

    public Protocolo getProtocolo() {
        return this.protocolo;
    }

    public void setProtocolo(Protocolo protocolo) {
        this.protocolo = protocolo;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        if (!super.equals(o)) return false;
        PersistedTabelaVo2Max that = (PersistedTabelaVo2Max) o;
        return protocolo == that.protocolo;
    }

    @Override
    public int hashCode() {
        return Objects.hash(super.hashCode(), protocolo);
    }
}

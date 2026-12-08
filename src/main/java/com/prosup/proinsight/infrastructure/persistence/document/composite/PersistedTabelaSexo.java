package com.prosup.proinsight.infrastructure.persistence.document.composite;

import com.prosup.proinsight.domain.enums.Sexo;
import org.springframework.data.annotation.TypeAlias;

import java.util.Objects;

@TypeAlias("persistedTabelaSexo")
public class PersistedTabelaSexo extends PersistedComposite {

    private Sexo sexo;

    public PersistedTabelaSexo() {
    }

    public PersistedTabelaSexo(Sexo sexo) {
        this.sexo = sexo;
    }

    public Sexo getSexo() {
        return sexo;
    }

    public void setSexo(Sexo sexo) {
        this.sexo = sexo;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        if (!super.equals(o)) return false;
        PersistedTabelaSexo that = (PersistedTabelaSexo) o;
        return sexo == that.sexo;
    }

    @Override
    public int hashCode() {
        return Objects.hash(super.hashCode(), sexo);
    }
}

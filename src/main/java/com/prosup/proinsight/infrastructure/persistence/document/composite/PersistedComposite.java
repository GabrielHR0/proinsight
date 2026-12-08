package com.prosup.proinsight.infrastructure.persistence.document.composite;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

public abstract class PersistedComposite implements PersistedComponent {

    private List<PersistedComponent> componentes = new ArrayList<>();

    public void addComponente(PersistedComponent componente) {
        if (componente == null) {
            throw new IllegalArgumentException("componente cannot be null");
        }
        componentes.add(componente);
    }

    public void removeComponente(PersistedComponent componente) {
        componentes.remove(componente);
    }

    public List<PersistedComponent> getComponentes() {
        return Collections.unmodifiableList(componentes);
    }

    public void setComponentes(List<PersistedComponent> componentes) {
        this.componentes = componentes == null ? new ArrayList<>() : new ArrayList<>(componentes);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        PersistedComposite that = (PersistedComposite) o;
        return Objects.equals(componentes, that.componentes);
    }

    @Override
    public int hashCode() {
        return Objects.hash(getClass(), componentes);
    }
}

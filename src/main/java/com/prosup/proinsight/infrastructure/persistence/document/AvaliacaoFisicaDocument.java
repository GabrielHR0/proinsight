package com.prosup.proinsight.infrastructure.persistence.document;

import com.prosup.proinsight.config.ScopedByAcademia;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Document(collection = "avaliacoesFisicas")
@ScopedByAcademia
@CompoundIndexes({
        @CompoundIndex(name = "academia_cliente_idx", def = "{'academiaId': 1, 'clienteId': 1}"),
        @CompoundIndex(name = "academia_avaliador_idx", def = "{'academiaId': 1, 'avaliadorId': 1}"),
        @CompoundIndex(name = "academia_cliente_data_idx", def = "{'academiaId': 1, 'clienteId': 1, 'createdAt': -1}")
})
public class AvaliacaoFisicaDocument {

    @Id
    private String id;

    @Indexed
    private String clienteId;

    @Indexed
    private String avaliadorId;

    @Indexed
    private String academiaId;

    private String protocoloId;
    private String versaoProtocolo;
    private java.util.Map<String, Object> metadados;
    private List<MedicaoDocument> medicoes = new ArrayList<>();

    @Indexed(unique = true, sparse = true)
    private String verificationCode;

    private String laudoSignature;
    private Instant laudoEmitidoEm;

    @CreatedDate
    private Instant createdAt;

    @LastModifiedDate
    private Instant updatedAt;

    public AvaliacaoFisicaDocument() {
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getClienteId() {
        return clienteId;
    }

    public void setClienteId(String clienteId) {
        this.clienteId = clienteId;
    }

    public String getAvaliadorId() {
        return avaliadorId;
    }

    public void setAvaliadorId(String avaliadorId) {
        this.avaliadorId = avaliadorId;
    }

    public List<MedicaoDocument> getMedicoes() {
        return medicoes;
    }

    public void setMedicoes(List<MedicaoDocument> medicoes) {
        this.medicoes = medicoes == null ? new ArrayList<>() : new ArrayList<>(medicoes);
    }

    public String getProtocoloId() {
        return protocoloId;
    }

    public void setProtocoloId(String protocoloId) {
        this.protocoloId = protocoloId;
    }

    public String getVersaoProtocolo() {
        return versaoProtocolo;
    }

    public void setVersaoProtocolo(String versaoProtocolo) {
        this.versaoProtocolo = versaoProtocolo;
    }

    public java.util.Map<String, Object> getMetadados() {
        return metadados;
    }

    public void setMetadados(java.util.Map<String, Object> metadados) {
        this.metadados = metadados;
    }

    public String getAcademiaId() {
        return academiaId;
    }

    public void setAcademiaId(String academiaId) {
        this.academiaId = academiaId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }

    public String getVerificationCode() {
        return verificationCode;
    }

    public void setVerificationCode(String verificationCode) {
        this.verificationCode = verificationCode;
    }

    public String getLaudoSignature() {
        return laudoSignature;
    }

    public void setLaudoSignature(String laudoSignature) {
        this.laudoSignature = laudoSignature;
    }

    public Instant getLaudoEmitidoEm() {
        return laudoEmitidoEm;
    }

    public void setLaudoEmitidoEm(Instant laudoEmitidoEm) {
        this.laudoEmitidoEm = laudoEmitidoEm;
    }
}

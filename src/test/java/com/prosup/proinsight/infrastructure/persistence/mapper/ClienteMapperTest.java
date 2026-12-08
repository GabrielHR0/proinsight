package com.prosup.proinsight.infrastructure.persistence.mapper;

import com.prosup.proinsight.api.dto.request.ClienteRequest;
import com.prosup.proinsight.domain.enums.Sexo;
import com.prosup.proinsight.infrastructure.persistence.document.ClienteDocument;
import com.prosup.proinsight.testutil.TestDocumentGenerator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class ClienteMapperTest {

    private final ClienteMapper mapper = new ClienteMapper();

    @Test
    @DisplayName("toDocument(ClienteRequest) normaliza CPF formatado para 11 dígitos")
    void toDocument_normalizesFormattedCpf() {
        String rawCpf = TestDocumentGenerator.nextValidCpf();
        ClienteRequest req = new ClienteRequest();
        req.setFullName("Maria Silva");
        req.setEmail("maria@test.com");
        req.setPhone("11999998888");
        req.setCpf(" " + TestDocumentGenerator.formatCpf(rawCpf) + " ");
        req.setDataNascimento(LocalDate.of(1992, 3, 10));
        req.setSexo(Sexo.FEMININO);
        req.setAcademiaId("acad-1");

        ClienteDocument doc = mapper.toDocument(req);

        assertThat(doc.getCpf()).isEqualTo(rawCpf);
    }

    @Test
    @DisplayName("toDocument(ClienteRequest) mantém cpf nulo quando omitido")
    void toDocument_keepsNullCpfWhenNull() {
        ClienteRequest req = new ClienteRequest();
        req.setFullName("João Souza");
        req.setCpf(null);

        ClienteDocument doc = mapper.toDocument(req);

        assertThat(doc.getCpf()).isNull();
    }
}

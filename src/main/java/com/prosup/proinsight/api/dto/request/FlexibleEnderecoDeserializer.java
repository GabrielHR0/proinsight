package com.prosup.proinsight.api.dto.request;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.JsonNode;
import com.prosup.proinsight.domain.model.Endereco;

import java.io.IOException;

public class FlexibleEnderecoDeserializer extends JsonDeserializer<Endereco> {

    @Override
    public Endereco deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
        JsonNode node = p.getCodec().readTree(p);
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.isTextual()) {
            String raw = node.asText().trim();
            return raw.isEmpty() ? null : new Endereco(raw, null, null, null, null);
        }
        if (node.isObject()) {
            return new Endereco(
                    textOrNull(node, "rua"),
                    textOrNull(node, "numero"),
                    textOrNull(node, "cidade"),
                    textOrNull(node, "estado"),
                    textOrNull(node, "cep")
            );
        }
        return (Endereco) ctxt.handleUnexpectedToken(Endereco.class, p);
    }

    private static String textOrNull(JsonNode node, String field) {
        JsonNode child = node.get(field);
        if (child == null || child.isNull()) {
            return null;
        }
        String text = child.asText().trim();
        return text.isEmpty() ? null : text;
    }
}

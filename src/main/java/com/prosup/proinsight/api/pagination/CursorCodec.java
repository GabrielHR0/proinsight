package com.prosup.proinsight.api.pagination;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * Codifica/decodifica o cursor opaco de paginação.
 *
 * <p>O cursor é um token que o cliente devolve sem interpretar. Hoje ele carrega
 * um deslocamento, mas o formato é interno: no futuro pode carregar uma chave
 * (createdAt + id) para paginação por rolagem sem quebrar o contrato.</p>
 */
public final class CursorCodec {

    private static final String OFFSET_PREFIX = "o:";

    private CursorCodec() {
    }

    public static String encodeOffset(int offset) {
        int safe = Math.max(0, offset);
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString((OFFSET_PREFIX + safe).getBytes(StandardCharsets.UTF_8));
    }

    public static int decodeOffset(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return 0;
        }
        try {
            String decoded = new String(
                    Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
            if (!decoded.startsWith(OFFSET_PREFIX)) {
                throw new IllegalArgumentException("Prefixo de cursor desconhecido");
            }
            int offset = Integer.parseInt(decoded.substring(OFFSET_PREFIX.length()));
            if (offset < 0) {
                throw new IllegalArgumentException("Offset negativo");
            }
            return offset;
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Cursor de paginação inválido");
        }
    }
}

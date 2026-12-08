package com.prosup.proinsight.api.dto.response;

import java.util.List;

/**
 * Contrato único de resposta paginada.
 *
 * <p>Deliberadamente não expõe {@code page}/{@code totalPages}: clientes devem
 * consumir {@code content} e, quando {@code hasMore} for verdadeiro, reenviar
 * {@code nextCursor} para a próxima leva. Isso atende tanto telas com paginação
 * por página quanto listas com rolagem infinita (mobile).</p>
 *
 * @param content       itens da página atual
 * @param nextCursor    token opaco para a próxima página; {@code null} no fim
 * @param hasMore       indica se há mais itens além desta página
 * @param totalElements total de itens, quando conhecido (pode ser {@code null})
 */
public record PageResponse<T>(
        List<T> content,
        String nextCursor,
        boolean hasMore,
        Long totalElements
) {
    public static <T> PageResponse<T> of(List<T> content, String nextCursor,
                                        boolean hasMore, Long totalElements) {
        return new PageResponse<>(content, nextCursor, hasMore, totalElements);
    }

    public static <T> PageResponse<T> empty() {
        return new PageResponse<>(List.of(), null, false, 0L);
    }
}

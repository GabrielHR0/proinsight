package com.prosup.proinsight.api.pagination;

import com.prosup.proinsight.api.dto.response.PageResponse;
import org.springframework.data.domain.Page;

import java.util.List;

/**
 * Utilitário de paginação. O contrato devolvido ({@link PageResponse}) não expõe
 * número de página nem total de páginas: apenas itens, {@code nextCursor} e
 * {@code hasMore}. Assim, telas paginadas e listas com rolagem infinita
 * compartilham o mesmo contrato.
 */
public final class PaginationSupport {

    private PaginationSupport() {
    }

    /**
     * Pagina uma lista já carregada. Adequado a catálogos pequenos e bounded.
     * O cursor gerado é opaco e pode ser reenviado pelo cliente.
     */
    public static <T> PageResponse<T> page(List<T> all, PageQuery query) {
        int total = all == null ? 0 : all.size();
        int offset = Math.min(query.offset(), total);
        int end = Math.min(offset + query.limit(), total);
        List<T> content = total == 0 ? List.of() : all.subList(offset, end);
        boolean hasMore = end < total;
        String nextCursor = hasMore ? CursorCodec.encodeOffset(end) : null;
        return new PageResponse<>(List.copyOf(content), nextCursor, hasMore, (long) total);
    }

    /**
     * Adapta uma página do Spring Data ao contrato genérico, preservando o
     * cálculo de {@code nextCursor}. Uso interno de implementações offset-based.
     */
    public static <T> PageResponse<T> fromSpringPage(Page<T> page) {
        boolean hasMore = page.hasNext();
        String nextCursor = hasMore
                ? CursorCodec.encodeOffset((page.getNumber() + 1) * page.getSize())
                : null;
        return new PageResponse<>(page.getContent(), nextCursor, hasMore, page.getTotalElements());
    }
}

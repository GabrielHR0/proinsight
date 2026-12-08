package com.prosup.proinsight.api.pagination;

/**
 * Parâmetros de paginação agnósticos de algoritmo.
 *
 * <p>Aceita três formas de entrada, em ordem de precedência:</p>
 * <ol>
 *   <li>{@code cursor} — token opaco devolvido em {@code nextCursor}; ideal para
 *       rolagem/infinite scroll em mobile.</li>
 *   <li>{@code page} — página zero-based; compatibilidade com telas paginadas.</li>
 *   <li>nenhuma — primeira página.</li>
 * </ol>
 *
 * <p>O cliente nunca precisa saber qual algoritmo o servidor usou; ele apenas
 * reaproveita o {@code nextCursor} recebido.</p>
 */
public record PageQuery(int limit, String cursor, Integer page) {

    public static final int DEFAULT_LIMIT = 20;
    public static final int MAX_LIMIT = 100;

    public static PageQuery of(Integer size, String cursor, Integer page) {
        int effectiveLimit = size == null ? DEFAULT_LIMIT : Math.clamp(size, 1, MAX_LIMIT);
        String effectiveCursor = (cursor == null || cursor.isBlank()) ? null : cursor;
        Integer effectivePage = (page == null || page < 0) ? null : page;
        return new PageQuery(effectiveLimit, effectiveCursor, effectivePage);
    }

    public int offset() {
        if (cursor != null) {
            return CursorCodec.decodeOffset(cursor);
        }
        if (page != null) {
            return page * limit;
        }
        return 0;
    }
}

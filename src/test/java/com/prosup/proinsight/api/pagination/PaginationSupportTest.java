package com.prosup.proinsight.api.pagination;

import com.prosup.proinsight.api.dto.response.PageResponse;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaginationSupportTest {

    private final List<String> items = List.of("a", "b", "c", "d", "e");

    @Test
    void page_firstCursorPage_exposesHasMoreAndOpaqueCursor() {
        PageResponse<String> first = PaginationSupport.page(items, PageQuery.of(2, null, null));

        assertThat(first.content()).containsExactly("a", "b");
        assertThat(first.hasMore()).isTrue();
        assertThat(first.nextCursor()).isNotBlank();
        assertThat(first.totalElements()).isEqualTo(5L);
    }

    @Test
    void page_followNextCursor_walksWholeListWithoutDuplicates() {
        PageResponse<String> first = PaginationSupport.page(items, PageQuery.of(2, null, null));
        PageResponse<String> second = PaginationSupport.page(
                items, PageQuery.of(2, first.nextCursor(), null));
        PageResponse<String> third = PaginationSupport.page(
                items, PageQuery.of(2, second.nextCursor(), null));

        assertThat(second.content()).containsExactly("c", "d");
        assertThat(third.content()).containsExactly("e");
        assertThat(third.hasMore()).isFalse();
        assertThat(third.nextCursor()).isNull();
    }

    @Test
    void page_offsetPage_supportsClassicPaging() {
        PageResponse<String> page = PaginationSupport.page(items, PageQuery.of(2, null, 1));

        assertThat(page.content()).containsExactly("c", "d");
        assertThat(page.hasMore()).isTrue();
    }

    @Test
    void page_offsetBeyondEnd_returnsEmptyWithoutCursor() {
        PageResponse<String> page = PaginationSupport.page(items, PageQuery.of(10, null, 5));

        assertThat(page.content()).isEmpty();
        assertThat(page.hasMore()).isFalse();
        assertThat(page.nextCursor()).isNull();
    }

    @Test
    void pageQuery_clampsLimitAndNormalizesInputs() {
        assertThat(PageQuery.of(0, null, null).limit()).isEqualTo(1);
        assertThat(PageQuery.of(500, null, null).limit()).isEqualTo(PageQuery.MAX_LIMIT);
        assertThat(PageQuery.of(null, "  ", -1).cursor()).isNull();
        assertThat(PageQuery.of(null, null, -1).page()).isNull();
        assertThat(PageQuery.of(null, null, null).limit()).isEqualTo(PageQuery.DEFAULT_LIMIT);
    }

    @Test
    void cursorCodec_roundTripsOffset() {
        String cursor = CursorCodec.encodeOffset(42);

        assertThat(CursorCodec.decodeOffset(cursor)).isEqualTo(42);
        assertThat(CursorCodec.decodeOffset(null)).isZero();
    }

    @Test
    void cursorCodec_rejectsMalformedCursor() {
        assertThatThrownBy(() -> CursorCodec.decodeOffset("not-a-cursor"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CursorCodec.decodeOffset("bm90Om9mZnNldA"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}

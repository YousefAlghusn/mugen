package com.mugen.web.unit;

import com.mugen.shared.response.CursorPage;
import com.mugen.web.pagination.Cursor;
import com.mugen.web.pagination.CursorPages;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/** How fetched rows become a page: the extra row signals more, and is never served. */
class CursorPagesTest {

    private record Row(Instant createdAt, UUID id) {
    }

    private static final Function<Row, Cursor> CURSOR_OF = row -> new Cursor(row.createdAt(), row.id());

    @Test
    void theExtraRowMeansAnotherPageAndIsNotServed() {
        List<Row> fetched = rows(CursorPages.rowsToFetch(3));

        CursorPage<Row> page = CursorPages.of(fetched, 3, CURSOR_OF, Function.identity());

        assertThat(page.items()).containsExactlyElementsOf(fetched.subList(0, 3));
        // Names the last row served, so the next page starts right after it.
        assertThat(Cursor.decodeOrStart(page.nextCursor())).isEqualTo(CURSOR_OF.apply(fetched.get(2)));
    }

    @Test
    void noExtraRowMeansTheLastPage() {
        CursorPage<Row> page = CursorPages.of(rows(3), 3, CURSOR_OF, Function.identity());

        assertThat(page.items()).hasSize(3);
        assertThat(page.nextCursor()).isNull();
    }

    @Test
    void aClientCannotAskForMoreThanTheCapOrForNothing() {
        assertThat(CursorPages.size(CursorPages.MAX_SIZE + 1)).isEqualTo(CursorPages.MAX_SIZE);
        assertThat(CursorPages.size(0)).isEqualTo(CursorPages.DEFAULT_SIZE);
        assertThat(CursorPages.size(-5)).isEqualTo(CursorPages.DEFAULT_SIZE);
        assertThat(CursorPages.size(null)).isEqualTo(CursorPages.DEFAULT_SIZE);
        assertThat(CursorPages.size(7)).isEqualTo(7);
    }

    @Test
    void theFirstPageStartsAheadOfEveryRow() {
        assertThat(Cursor.decodeOrStart(null)).isEqualTo(Cursor.START);
        assertThat(Cursor.START.createdAt()).isAfter(Instant.now().plusSeconds(100L * 365 * 24 * 3600));
    }

    private static List<Row> rows(int count) {
        Instant now = Instant.now();
        return IntStream.range(0, count)
                .mapToObj(i -> new Row(now.minusSeconds(i), UUID.randomUUID()))
                .toList();
    }
}

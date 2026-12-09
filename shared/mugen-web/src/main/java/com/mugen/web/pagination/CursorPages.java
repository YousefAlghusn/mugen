package com.mugen.web.pagination;

import com.mugen.shared.response.CursorPage;

import java.util.List;
import java.util.function.Function;

/**
 * The mechanics every keyset-paginated endpoint shares: how big a page is, how many rows
 * to ask the database for, and how the rows become a {@link CursorPage}.
 */
public final class CursorPages {

    public static final int DEFAULT_SIZE = 20;

    /** The cap on {@code ?limit=}; a client asking for more gets this many. */
    public static final int MAX_SIZE = 100;

    private CursorPages() {
    }

    /** The page size to serve: the default when absent or nonsensical, never above the cap. */
    public static int size(Integer requested) {
        if (requested == null || requested < 1) {
            return DEFAULT_SIZE;
        }
        return Math.min(requested, MAX_SIZE);
    }

    /** One more than the page: that extra row's presence is the only way to know a next page exists. */
    public static int rowsToFetch(int size) {
        return size + 1;
    }

    /**
     * Turns {@link #rowsToFetch} rows into a page. The extra row is never returned — the
     * cursor names the last row that is.
     *
     * @param cursorOf the keyset of a row, in the order the query sorts by
     * @param toItems  takes the whole page at once, so a lookup per page stays one query
     */
    public static <R, T> CursorPage<T> of(List<R> rows, int size,
                                          Function<R, Cursor> cursorOf,
                                          Function<List<R>, List<T>> toItems) {
        boolean hasMore = rows.size() > size;
        List<R> page = hasMore ? rows.subList(0, size) : rows;
        String next = hasMore ? cursorOf.apply(page.getLast()).encode() : null;
        return CursorPage.of(toItems.apply(page), next);
    }
}

package com.grabit.util;

import com.grabit.model.Reportable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * GENERICS: a generic class. One type parameter T means "a page of anything".
 * The same Page works for orders, menu items or strings and the compiler keeps them apart.
 *
 * STREAMS: {@link #of} cuts a page out of a longer list with skip() and limit().
 * A record is an immutable data class; the compiler writes the constructor, getters and equals().
 */
public record Page<T>(List<T> items, int page, int size, long total) {

    /** Page number is 1-based. Out-of-range input is corrected instead of failing. */
    public static <T> Page<T> of(List<T> all, int page, int size) {
        int safeSize = Math.max(1, Math.min(50, size));
        int pages = Math.max(1, (int) Math.ceil(all.size() / (double) safeSize));
        int safePage = Math.max(1, Math.min(pages, page));
        List<T> slice = all.stream()
                .skip((long) (safePage - 1) * safeSize)
                .limit(safeSize)
                .toList();
        return new Page<>(slice, safePage, safeSize, all.size());
    }

    public int totalPages() {
        return Math.max(1, (int) Math.ceil(total / (double) size));
    }

    public boolean hasNext() {
        return page < totalPages();
    }

    /** Generic method with a wildcard: any function that accepts a T and returns some R. */
    public <R> Page<R> map(Function<? super T, ? extends R> mapper) {
        return new Page<>(items.stream().<R>map(mapper).toList(), page, size, total);
    }

    /** JSON-friendly view. The item mapper decides how each element is turned into a Map. */
    public Map<String, Object> toMap(Function<? super T, ? extends Map<String, Object>> itemMapper) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("items", items.stream().map(itemMapper).toList());
        m.put("page", page);
        m.put("size", size);
        m.put("total", total);
        m.put("totalPages", totalPages());
        m.put("hasNext", hasNext());
        return m;
    }
}

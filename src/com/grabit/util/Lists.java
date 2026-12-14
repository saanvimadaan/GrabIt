package com.grabit.util;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.ToDoubleFunction;
import java.util.stream.Collectors;

/**
 * GENERICS: generic METHODS, bounded types and wildcards in one small toolbox.
 *
 *  - {@code <T>} before the return type declares a type parameter for one method.
 *  - {@code <T extends Comparable<? super T>>} is a BOUND: T must be comparable with itself.
 *  - {@code ? extends T} (producer) is for collections we only READ from.
 *  - {@code ? super T}  (consumer) is for collections/comparators we only WRITE to or compare with.
 *    Remember it as PECS: Producer Extends, Consumer Super.
 */
public final class Lists {

    private Lists() { }

    /** The n best elements under the given ordering. Works for a List&lt;Order&gt; or a Set&lt;MenuItem&gt; alike. */
    public static <T> List<T> topN(Collection<? extends T> source, Comparator<? super T> order, int n) {
        return source.stream()
                .sorted(order)
                .limit(Math.max(0, n))
                .collect(Collectors.toList());
    }

    /** Largest element by natural ordering (T must implement Comparable). */
    public static <T extends Comparable<? super T>> Optional<T> maxOf(Collection<? extends T> source) {
        return source.stream().map(x -> (T) x).max(Comparator.naturalOrder());
    }

    /** Adds up any double property: Lists.sumBy(orders, Order::getTotal). */
    public static <T> double sumBy(Collection<? extends T> source, ToDoubleFunction<? super T> property) {
        double sum = 0;
        for (T item : source) {
            sum += property.applyAsDouble(item);
        }
        return sum;
    }

    /** Groups items by a key, keeping first-seen order of the keys. */
    public static <K, T> Map<K, List<T>> groupBy(Collection<? extends T> source, Function<? super T, ? extends K> key) {
        Map<K, List<T>> groups = new LinkedHashMap<>();
        for (T item : source) {
            groups.computeIfAbsent(key.apply(item), k -> new ArrayList<>()).add(item);
        }
        return groups;
    }

    /** PECS in action: read from a List of a subtype, write into a List of a supertype. */
    public static <T> void copyInto(List<? super T> destination, List<? extends T> source) {
        for (T item : source) {
            destination.add(item);
        }
    }
}

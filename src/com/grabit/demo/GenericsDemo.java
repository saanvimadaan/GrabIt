package com.grabit.demo;

import com.grabit.db.Dao;
import com.grabit.model.MenuItem;
import com.grabit.service.SeedData;
import com.grabit.util.Lists;
import com.grabit.util.Page;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** UNIT XV: generic classes and methods, type safety, diamond operator, bounded types, wildcards. */
public class GenericsDemo {

    /** A generic class with TWO type parameters. */
    record Pair<A, B>(A first, B second) {
        <C> Pair<A, C> withSecond(C other) {                  // a generic METHOD inside a generic class
            return new Pair<>(first, other);
        }
    }

    /** Bounded type: T must be a Number, so we may call doubleValue() on it. */
    static <T extends Number> double average(List<T> numbers) {
        double sum = 0;
        for (T n : numbers) sum += n.doubleValue();
        return numbers.isEmpty() ? 0 : sum / numbers.size();
    }

    /** Upper-bounded wildcard: reads from a list of "Number or any subclass". */
    static double total(List<? extends Number> numbers) {
        double sum = 0;
        for (Number n : numbers) sum += n.doubleValue();
        return sum;
    }

    /** Lower-bounded wildcard: can put Integers into a list of Integer, Number or Object. */
    static void fillWithSquares(List<? super Integer> target) {
        for (int i = 1; i <= 3; i++) target.add(i * i);
    }

    /** A tiny generic in-memory DAO: the same interface JDBC uses, backed by a Map. */
    static class MemoryDao<T> implements Dao<T, String> {
        private final Map<String, T> rows = new java.util.LinkedHashMap<>();
        private final java.util.function.Function<T, String> idOf;

        MemoryDao(java.util.function.Function<T, String> idOf) { this.idOf = idOf; }

        @Override public void save(T entity) { rows.put(idOf.apply(entity), entity); }
        @Override public Optional<T> findById(String id) { return Optional.ofNullable(rows.get(id)); }
        @Override public List<T> findAll() { return new ArrayList<>(rows.values()); }
        @Override public boolean deleteById(String id) { return rows.remove(id) != null; }
        @Override public long count() { return rows.size(); }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    public static void run() {
        Demo.title("Generics: type safety, diamond, generic classes/methods, bounds, wildcards");

        List raw = new ArrayList();                           // raw type: the compiler cannot help
        raw.add("chai");
        raw.add(42);
        try {
            String s = (String) raw.get(1);                   // compiles, fails at RUN time
        } catch (ClassCastException e) {
            System.out.println("raw list  : " + e.getClass().getSimpleName() + " discovered only while running");
        }
        List<String> typed = new ArrayList<>();               // diamond <>: the compiler infers String
        typed.add("chai");
        // typed.add(42);                                      // would NOT compile: the mistake is found early
        System.out.println("List<String>: type errors are caught at compile time");

        Pair<String, Integer> line = new Pair<>("Masala Chai", 2);
        Pair<String, Double> priced = line.withSecond(24.0);
        System.out.println("Pair<A,B>  : " + line + " -> " + priced);

        System.out.println("<T extends Number> average(List<Integer>) = " + average(List.of(3, 4, 8))
                + ", average(List<Double>) = " + average(List.of(1.5, 2.5)));
        System.out.println("? extends Number total(...)                = " + total(List.of(1, 2.5, 3L)));
        List<Number> numbers = new ArrayList<>();
        fillWithSquares(numbers);                              // ? super Integer accepts List<Number>
        System.out.println("? super Integer fills a List<Number>       = " + numbers);

        List<MenuItem> menu = SeedData.defaultMenu();
        List<MenuItem> dearest = Lists.topN(menu, Comparator.comparingDouble(MenuItem::getPrice).reversed(), 3);
        System.out.println("Lists.topN (generic method) : " + dearest.stream().map(MenuItem::getName).toList());
        System.out.println("Lists.maxOf (T extends Comparable<? super T>) : " + Lists.maxOf(menu).map(MenuItem::getName).orElse("?"));
        System.out.println("Lists.sumBy                  : Rs." + Lists.sumBy(menu, MenuItem::getPrice));
        Page<MenuItem> page2 = Page.of(menu, 2, 5);
        System.out.println("Page<T>                      : page " + page2.page() + " of " + page2.totalPages() + " -> "
                + page2.map(MenuItem::getName).items());

        Dao<MenuItem, String> dao = new MemoryDao<>(MenuItem::getId);
        menu.forEach(dao::save);
        System.out.println("Dao<MenuItem,String>         : " + dao.count() + " rows, M01 = " + dao.findById("M01").map(MenuItem::getName).orElse("?"));
        System.out.println("Type erasure: at run time List<String> and List<Integer> are both just List (generics are a compile-time tool).");
    }
}

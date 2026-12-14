package com.grabit.demo;

import com.grabit.model.MenuItem;
import com.grabit.service.SeedData;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/** UNITS XIII and XIV: lambdas, functional interfaces, method references, the Stream API. */
public class StreamsDemo {

    /** Our own functional interface: exactly one abstract method, so a lambda can implement it. */
    @FunctionalInterface
    interface PriceRule {
        double apply(double subtotal);
    }

    public static void run() {
        lambdas();
        pipelines();
    }

    static void lambdas() {
        Demo.title("Lambdas, functional interfaces, method references");
        List<MenuItem> menu = SeedData.defaultMenu();

        // lambda syntax: (parameters) -> expression      or      (parameters) -> { statements; }
        Predicate<MenuItem> cheap = item -> item.getPrice() <= 30;            // T -> boolean
        Function<MenuItem, String> label = item -> item.getEmoji() + " " + item.getName();   // T -> R
        Consumer<String> shout = text -> System.out.println("  " + text.toUpperCase());     // T -> void
        Supplier<String> today = () -> "Menu of the day";                                    // () -> T
        BiFunction<Double, Integer, Double> lineTotal = (price, qty) -> price * qty;        // (T, U) -> R
        UnaryOperator<String> trim = String::trim;                                           // T -> T

        shout.accept(today.get());
        System.out.println("Predicate  : " + menu.stream().filter(cheap).count() + " dishes cost Rs.30 or less");
        System.out.println("Function   : " + label.apply(menu.get(0)));
        System.out.println("BiFunction : 3 chai = Rs." + lineTotal.apply(12.0, 3));
        System.out.println("Predicate.and/negate: " + menu.stream().filter(cheap.and(MenuItem::isVeg).negate()).count()
                + " dishes are NOT (cheap and veg)");
        System.out.println("UnaryOperator: [" + trim.apply("  chai  ") + "]");

        PriceRule tenPercent = subtotal -> Math.min(50, subtotal * 0.10);     // our own interface
        PriceRule flat20 = subtotal -> 20;
        System.out.println("PriceRule  : on Rs.240 -> " + tenPercent.apply(240) + " / " + flat20.apply(240));

        // the four kinds of method reference
        Function<String, Integer> parse = Integer::parseInt;                   // static method
        Function<String, String> upper = String::toUpperCase;                  // method of an arbitrary object of a type
        Consumer<Object> printer = System.out::println;                        // method of a specific object
        Supplier<List<String>> maker = ArrayList::new;                         // constructor
        printer.accept("Method refs: " + parse.apply("42") + ", " + upper.apply("chai") + ", new list " + maker.get());
    }

    static void pipelines() {
        Demo.title("Stream pipeline: source -> intermediate operations -> terminal operation");
        List<MenuItem> menu = SeedData.defaultMenu();

        // LAZINESS: the peek() lines print only when the terminal operation (toList) starts pulling items,
        // and limit(2) stops the pipeline early, so only a few elements are ever touched.
        List<String> firstTwoCheapSnacks = menu.stream()
                .filter(i -> i.getCategory().equals("Snacks"))
                .peek(i -> System.out.println("  looking at " + i.getName()))
                .filter(i -> i.getPrice() < 45)
                .map(MenuItem::getName)
                .limit(2)
                .toList();
        System.out.println("first two cheap snacks: " + firstTwoCheapSnacks);

        System.out.println("sorted by price, skip 3, limit 4: " + menu.stream()
                .sorted(Comparator.comparingDouble(MenuItem::getPrice).thenComparing(MenuItem::getName))
                .skip(3).limit(4).map(MenuItem::getName).toList());

        System.out.println("distinct categories : " + menu.stream().map(MenuItem::getCategory).distinct().toList());
        System.out.println("sorted names (TreeSet): " + menu.stream().map(MenuItem::getName)
                .collect(Collectors.toCollection(TreeSet::new)).first() + " ...");

        Map<String, Long> perCategory = menu.stream().collect(Collectors.groupingBy(MenuItem::getCategory, Collectors.counting()));
        System.out.println("groupingBy + counting: " + perCategory);
        Map<String, Double> avgPrice = menu.stream()
                .collect(Collectors.groupingBy(MenuItem::getCategory, Collectors.averagingDouble(MenuItem::getPrice)));
        avgPrice.forEach((cat, avg) -> System.out.printf("  average price in %-9s Rs.%.1f%n", cat, avg));
        System.out.println("joining       : " + menu.stream().filter(i -> i.getCategory().equals("Desserts"))
                .map(MenuItem::getName).collect(Collectors.joining(" | ", "[", "]")));
        System.out.println("mapToDouble.sum: total price of all dishes Rs." + menu.stream().mapToDouble(MenuItem::getPrice).sum());
        System.out.println("anyMatch/allMatch: " + menu.stream().anyMatch(i -> i.getPrice() > 100) + " / "
                + menu.stream().allMatch(i -> i.getPrice() > 5));
        System.out.println("max/min       : " + menu.stream().max(Comparator.comparingDouble(MenuItem::getPrice)).map(MenuItem::getName).orElse("?")
                + " / " + menu.stream().min(Comparator.comparingDouble(MenuItem::getPrice)).map(MenuItem::getName).orElse("?"));
        System.out.println("IntStream     : squares " + IntStream.rangeClosed(1, 5).map(n -> n * n).boxed().toList());
        System.out.println("A stream can be used ONCE: a second terminal operation on the same stream throws IllegalStateException.");
    }
}

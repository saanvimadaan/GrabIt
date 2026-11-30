package com.grabit;

import com.grabit.db.FileDatabase;
import com.grabit.exception.OutOfStockException;
import com.grabit.exception.GrabItException;
import com.grabit.model.MenuItem;
import com.grabit.model.Order;
import com.grabit.service.MenuService;
import com.grabit.service.OrderService;
import com.grabit.service.OrderService.LineRequest;

import java.nio.file.Files;
import java.time.DayOfWeek;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Short console programs that revisit the syllabus topics, using GrabIt data where it fits.
 * Run with:  ./run.sh console
 */
public class ConsoleDemo {

    public static void main(String[] args) throws Exception {
        strings();
        wrappers();
        arrays();
        collections();
        exceptions();
        threads();
        miniGrabIt();
    }

    // ------------------------------------------------------------------ 1. strings

    static void strings() {
        title("Strings: pool, immutability, comparison, StringBuilder");
        String a = "grab";
        String b = "grab";                       // same literal -> same object from the String pool
        String c = new String("grab");           // forced new object on the heap
        System.out.println("a == b           : " + (a == b));
        System.out.println("a == c           : " + (a == c));
        System.out.println("a.equals(c)      : " + a.equals(c));
        System.out.println("c.intern() == a  : " + (c.intern() == a));

        String upper = a.toUpperCase();          // strings are immutable: a NEW string is returned
        System.out.println("a after toUpperCase: " + a + " / result: " + upper);

        String order = "  GB-101 | riya sharma | masala chai x2  ";
        String[] parts = order.trim().split("\\s*\\|\\s*");
        System.out.println("split -> " + parts.length + " parts, token=" + parts[0]
                + ", contains 'chai'? " + parts[2].contains("chai")
                + ", indexOf('x')=" + parts[2].indexOf('x'));
        System.out.println("compareToIgnoreCase(\"Chai\",\"chai\") = " + "Chai".compareToIgnoreCase("chai"));
        System.out.println(String.format("formatted: %-12s Rs.%6.2f %s", "Masala Chai", 12.0, "x2"));

        StringBuilder sb = new StringBuilder();  // mutable: no new object per change
        for (int i = 1; i <= 3; i++) {
            sb.append("GB-").append(100 + i).append(i < 3 ? ", " : "");
        }
        sb.insert(0, "Tokens: ").reverse().reverse();
        System.out.println(sb);
        System.out.println("StringBuffer is the thread-safe (synchronized) twin of StringBuilder.");
    }

    // ------------------------------------------------------------------ 2. wrapper classes

    static void wrappers() {
        title("Wrapper classes: boxing, caching, parsing");
        Integer x = 127, y = 127;                // inside the Integer cache (-128..127)
        Integer p = 1000, q = 1000;              // outside: two different objects
        System.out.println("127 == 127   : " + (x == y));
        System.out.println("1000 == 1000 : " + (p == q) + "   <- compare wrappers with equals()");
        System.out.println("1000 equals  : " + p.equals(q));
        int parsed = Integer.parseInt("42");
        double price = Double.parseDouble("12.50");
        List<Integer> quantities = new ArrayList<>();
        quantities.add(2);                       // autoboxing int -> Integer
        int first = quantities.get(0);           // unboxing
        System.out.println("parseInt=" + parsed + ", parseDouble=" + price + ", first=" + first
                + ", max int=" + Integer.MAX_VALUE + ", Boolean.parseBoolean(\"TRUE\")=" + Boolean.parseBoolean("TRUE"));
    }

    // ------------------------------------------------------------------ 3. multi-dimensional arrays

    static void arrays() {
        title("2-D arrays: sales by section and time slot");
        String[] sections = {"Meals", "Snacks", "Drinks"};
        String[] slots = {"Morning", "Lunch", "Evening"};
        int[][] sold = {
            {4, 31, 6},
            {9, 22, 17},
            {15, 26, 12}
        };
        System.out.printf("%-8s", "");
        for (String s : slots) System.out.printf("%9s", s);
        System.out.printf("%9s%n", "Total");
        int[] columnTotals = new int[slots.length];
        for (int r = 0; r < sold.length; r++) {
            int rowTotal = 0;
            System.out.printf("%-8s", sections[r]);
            for (int c = 0; c < sold[r].length; c++) {
                System.out.printf("%9d", sold[r][c]);
                rowTotal += sold[r][c];
                columnTotals[c] += sold[r][c];
            }
            System.out.printf("%9d%n", rowTotal);
        }
        System.out.printf("%-8s", "Total");
        for (int t : columnTotals) System.out.printf("%9d", t);
        System.out.println();

        int[][] jagged = new int[3][];           // rows may have different lengths
        for (int r = 0; r < jagged.length; r++) {
            jagged[r] = new int[r + 1];
            java.util.Arrays.fill(jagged[r], r + 1);
        }
        System.out.println("jagged array: " + java.util.Arrays.deepToString(jagged));
    }

    // ------------------------------------------------------------------ 4. collections

    static void collections() {
        title("Collections: choosing the right one for GrabIt");
        List<String> menuList = new ArrayList<>(List.of("Chai", "Samosa", "Maggi"));
        System.out.println("ArrayList    (fast get(i), the menu list)         : " + menuList + " -> " + menuList.get(1));

        LinkedList<String> pickupLine = new LinkedList<>(List.of("GB-101", "GB-102"));
        pickupLine.addFirst("GB-100");
        System.out.println("LinkedList   (cheap add/remove at the ends)       : " + pickupLine);

        Set<String> hash = new HashSet<>(List.of("Samosa", "Chai", "Maggi", "Chai"));
        Set<String> linked = new LinkedHashSet<>(List.of("Samosa", "Chai", "Maggi", "Chai"));
        Set<String> tree = new TreeSet<>(List.of("Samosa", "Chai", "Maggi", "Chai"));
        System.out.println("HashSet      (no duplicates, no order)            : " + hash.size() + " items");
        System.out.println("LinkedHashSet(no duplicates, insertion order)     : " + linked);
        System.out.println("TreeSet      (no duplicates, sorted)              : " + tree);

        Map<String, Integer> stock = new HashMap<>();
        stock.put("B01", 150);
        stock.merge("B01", -2, Integer::sum);
        Map<String, Integer> sortedStock = new TreeMap<>(stock);
        System.out.println("HashMap/TreeMap (id -> portions left)             : " + sortedStock);

        Deque<String> undo = new ArrayDeque<>();
        undo.push("added Chai");
        undo.push("added Samosa");
        System.out.println("Deque        (stack: undo last cart action)       : pop -> " + undo.pop());

        PriorityQueue<int[]> byPrep = new PriorityQueue<>((u, v) -> Integer.compare(u[1], v[1]));
        byPrep.add(new int[]{101, 8});
        byPrep.add(new int[]{102, 2});
        byPrep.add(new int[]{103, 5});
        System.out.println("PriorityQueue(shortest job first)                 : next order GB-" + byPrep.peek()[0]);
    }

    // ------------------------------------------------------------------ 5. exceptions

    static void exceptions() {
        title("Exceptions: try/catch/finally, multi-catch, propagation, custom");
        try {
            levelOne();
        } catch (OutOfStockException e) {                 // custom checked exception caught two levels up
            System.out.println("caught in main : " + e.getMessage() + " (HTTP " + e.getStatusCode() + ")");
        } finally {
            System.out.println("finally runs whether or not an exception happened");
        }

        String[] inputs = {"3", "abc", null};
        for (String in : inputs) {
            try {
                int qty = Integer.parseInt(in.trim());    // NumberFormatException or NullPointerException
                System.out.println("qty = " + qty);
            } catch (NumberFormatException | NullPointerException e) {   // multi-catch
                System.out.println("bad input " + in + " -> " + e.getClass().getSimpleName());
            }
        }
    }

    static void levelOne() throws OutOfStockException {   // throws: "I do not handle it, my caller must"
        levelTwo();
    }

    static void levelTwo() throws OutOfStockException {
        throw new OutOfStockException("Masala Chai", 0);   // throw: creates and raises the exception
    }

    // ------------------------------------------------------------------ 6. threads

    static void threads() throws InterruptedException {
        title("Threads: life-cycle, race condition, synchronization");
        Thread t = new Thread(() -> {
            try {
                Thread.sleep(300);
            } catch (InterruptedException e) {
                System.out.println("  (interrupted while sleeping)");
            }
        }, "demo");
        System.out.println("after new        : " + t.getState());
        t.start();
        Thread.sleep(80);
        System.out.println("while sleeping  : " + t.getState());
        t.join();
        System.out.println("after join       : " + t.getState());

        Counter unsafe = new Counter();
        Counter safe = new Counter();
        AtomicInteger atomic = new AtomicInteger();
        Runnable work = () -> {
            for (int i = 0; i < 100_000; i++) {
                unsafe.plain++;                 // read-modify-write is NOT atomic -> lost updates
                safe.increment();               // synchronized method
                atomic.incrementAndGet();       // lock-free atomic
            }
        };
        List<Thread> workers = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            Thread w = new Thread(work);
            workers.add(w);
            w.start();
        }
        for (Thread w : workers) w.join();
        System.out.println("expected 400000 | plain int: " + unsafe.plain + " (usually less)"
                + " | synchronized: " + safe.value + " | AtomicInteger: " + atomic.get());
    }

    static class Counter {
        int plain;
        int value;
        synchronized void increment() { value++; }
    }

    // ------------------------------------------------------------------ 7. GrabIt end to end

    static void miniGrabIt() throws Exception {
        title("GrabIt in the console");
        FileDatabase db = new FileDatabase(Files.createTempDirectory("grabit-demo"));
        MenuService menu = new MenuService(db);
        OrderService orders = new OrderService(menu, db, 2, 1, 0);
        orders.setAutoMode(false);               // we only want to look at the queue, not cook anything

        System.out.println("Menu for MONDAY:");
        for (MenuItem item : menu.menuFor(DayOfWeek.MONDAY, null, null)) {
            System.out.println("  " + item.describe());
        }

        Order riya = orders.place("Riya", List.of(new LineRequest("M01", 1), new LineRequest("B01", 2)));
        Order dev = orders.place("Dev", List.of(new LineRequest("S02", 2)));
        Order nisha = orders.place("Nisha", List.of(new LineRequest("D02", 1)));
        for (Order o : List.of(riya, dev, nisha)) {
            Map<String, Object> q = orders.queueInfo(o.getToken());
            System.out.printf("%s %-6s position #%s, about %s min%n",
                    o.getToken(), o.getStudentName(), q.get("position"), q.get("etaMinutes"));
        }
        orders.cancel(dev.getToken());
        System.out.println("After " + dev.getToken() + " cancels: " + nisha.getToken() + " is now #"
                + orders.queueInfo(nisha.getToken()).get("position"));
        try {
            orders.place("Karan", List.of(new LineRequest("ZZ9", 1)));
        } catch (GrabItException e) {
            System.out.println("Rejected: " + e.getMessage());
        }
        orders.shutdown();
    }

    private static void title(String text) {
        System.out.println();
        System.out.println("=== " + text + " ===");
    }
}

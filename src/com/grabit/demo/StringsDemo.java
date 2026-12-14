package com.grabit.demo;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** UNIT II: strings (pool, immutability, formatting), StringBuilder / StringBuffer, wrappers, 2-D arrays. */
public class StringsDemo {

    public static void run() {
        strings();
        wrappers();
        arrays();
    }

    static void strings() {
        Demo.title("Strings: pool, immutability, comparison, search, formatting, StringBuilder");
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
                + ", indexOf('x')=" + parts[2].indexOf('x')
                + ", lastIndexOf('a')=" + parts[2].lastIndexOf('a'));
        System.out.println("compareToIgnoreCase(\"Chai\",\"chai\") = " + "Chai".compareToIgnoreCase("chai"));
        System.out.println("replace / substring / charAt: " + parts[1].replace(' ', '_') + " / "
                + parts[0].substring(3) + " / " + parts[0].charAt(0));
        System.out.println(String.format("formatted: %-12s Rs.%6.2f %s", "Masala Chai", 12.0, "x2"));
        System.out.println("String.join: " + String.join(", ", "GB-101", "GB-102", "GB-103"));

        StringBuilder sb = new StringBuilder();  // mutable: no new object per change
        for (int i = 1; i <= 3; i++) {
            sb.append("GB-").append(100 + i).append(i < 3 ? ", " : "");
        }
        sb.insert(0, "Tokens: ").append('.');
        System.out.println(sb + "  (length " + sb.length() + ", reversed: " + new StringBuilder("GB-101").reverse() + ")");
        StringBuffer safe = new StringBuffer("shared");   // same API, but every method is synchronized
        safe.append(" log");
        System.out.println("StringBuffer (thread-safe twin of StringBuilder): " + safe);
    }

    static void wrappers() {
        Demo.title("Wrapper classes: boxing, caching, parsing");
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
        System.out.println("Integer.valueOf(\"7\") + Integer.compare(3, 9) = " + (Integer.valueOf("7") + Integer.compare(3, 9))
                + ", Character.isDigit('7') = " + Character.isDigit('7') + ", Integer.toBinaryString(10) = " + Integer.toBinaryString(10));
        try {
            Integer.parseInt("12 chai");
        } catch (NumberFormatException e) {
            System.out.println("bad number -> " + e.getMessage());
        }
    }

    static void arrays() {
        Demo.title("2-D arrays: sales by section and time slot");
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
            Arrays.fill(jagged[r], r + 1);
        }
        System.out.println("jagged array: " + Arrays.deepToString(jagged));
        int[][] transposed = new int[sold[0].length][sold.length];
        for (int r = 0; r < sold.length; r++) {
            for (int c = 0; c < sold[r].length; c++) {
                transposed[c][r] = sold[r][c];
            }
        }
        System.out.println("transposed   : " + Arrays.deepToString(transposed));
    }
}

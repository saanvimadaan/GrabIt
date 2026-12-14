package com.grabit.demo;

/** Shared print helper for the console programs. */
final class Demo {
    private Demo() { }

    static void title(String text) {
        System.out.println();
        System.out.println("=== " + text + " ===");
    }
}

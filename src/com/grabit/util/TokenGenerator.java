package com.grabit.util;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Hands out pickup tokens such as GB-101.
 * static + AtomicInteger: one shared counter, and two threads can never get the same number
 * (atomicity without needing a synchronized block).
 */
public final class TokenGenerator {

    private static final AtomicInteger COUNTER = new AtomicInteger(100);

    private TokenGenerator() { }

    public static String next() {
        return String.format("GB-%03d", COUNTER.incrementAndGet());
    }

    /** After a restart, continue numbering above the largest token already stored. */
    public static void ensureAbove(int number) {
        COUNTER.accumulateAndGet(number, Math::max);
    }

    public static int numberOf(String token) {
        return Integer.parseInt(token.substring(token.indexOf('-') + 1));
    }
}

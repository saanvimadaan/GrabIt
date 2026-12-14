package com.grabit.demo;

import com.grabit.exception.OutOfStockException;
import com.grabit.exception.ValidationException;
import com.grabit.util.Validator;

/** UNITS III and IV: checked/unchecked, try/catch/finally, multi-catch, propagation, throw/throws, custom exceptions. */
public class ExceptionsDemo {

    public static void run() {
        Demo.title("Exceptions: try/catch/finally, multi-catch, propagation, custom");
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

        System.out.println("finally and return: f() returns " + finallyOrder());

        try {                                              // unchecked custom exception from the validation layer
            Validator.requireName("R2D2");
        } catch (ValidationException e) {
            System.out.println("validation says: " + e.getMessage());
        }

        try {                                              // exception chaining: keep the original cause
            try {
                Integer.parseInt("x");
            } catch (NumberFormatException low) {
                throw new IllegalStateException("could not read the order file", low);
            }
        } catch (IllegalStateException high) {
            System.out.println("wrapped: " + high.getMessage() + "  <- cause: " + high.getCause().getClass().getSimpleName());
        }

        try (Door d1 = new Door("kitchen"); Door d2 = new Door("store")) {   // try-with-resources
            System.out.println("inside the try block with two open doors");
            throw new RuntimeException("something broke inside");
        } catch (RuntimeException e) {
            System.out.println("caught: " + e.getMessage() + "   (the doors were closed in reverse order BEFORE this line)");
        }
    }

    static void levelOne() throws OutOfStockException {   // throws: "I do not handle it, my caller must"
        levelTwo();
    }

    static void levelTwo() throws OutOfStockException {
        throw new OutOfStockException("Masala Chai", 0);   // throw: creates and raises the exception
    }

    @SuppressWarnings("finally")
    static int finallyOrder() {
        try {
            return 1;
        } finally {
            System.out.println("  (finally block runs before the method really returns)");
        }
    }

    /** Anything that implements AutoCloseable can sit in a try-with-resources header. */
    static class Door implements AutoCloseable {
        private final String name;

        Door(String name) {
            this.name = name;
            System.out.println("  opened " + name);
        }

        @Override
        public void close() {
            System.out.println("  closed " + name);
        }
    }
}

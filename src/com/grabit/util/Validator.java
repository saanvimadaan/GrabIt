package com.grabit.util;

import com.grabit.exception.ValidationException;

import java.util.regex.Pattern;

/**
 * Input validation. Shows String methods (trim, replaceAll, split, matches),
 * StringBuilder, and the wrapper classes Integer / Double / Boolean.
 */
public final class Validator {

    private static final Pattern NAME = Pattern.compile("[A-Za-z][A-Za-z .'-]{1,29}");
    private static final Pattern TOKEN = Pattern.compile("[A-Z]{1,3}-\\d{1,6}");

    private Validator() { }

    /** Cleans and validates a student name: "  riya   sharma " -> "Riya Sharma". */
    public static String requireName(Object raw) {
        if (!(raw instanceof String)) {
            throw new ValidationException("Please enter your name");
        }
        String cleaned = ((String) raw).trim().replaceAll("\\s+", " ");
        if (!NAME.matcher(cleaned).matches()) {
            throw new ValidationException("Name must be 2-30 letters (spaces, . ' - allowed)");
        }
        return titleCase(cleaned);
    }

    /** Accepts a JSON number or a numeric string and returns a quantity between 1 and 10. */
    public static int requireQty(Object raw) {
        Integer qty;                                   // wrapper class
        if (raw instanceof Number n) {
            qty = Integer.valueOf(n.intValue());       // boxing
        } else if (raw instanceof String s) {
            try {
                qty = Integer.parseInt(s.trim());      // String -> int
            } catch (NumberFormatException e) {        // unchecked exception from the JDK
                throw new ValidationException("Quantity must be a whole number");
            }
        } else {
            throw new ValidationException("Quantity is required");
        }
        if (qty < 1 || qty > 10) {                     // unboxing
            throw new ValidationException("Quantity must be between 1 and 10");
        }
        return qty;
    }

    public static String requireToken(String raw) {
        String t = raw == null ? "" : raw.trim().toUpperCase();
        if (!TOKEN.matcher(t).matches()) {
            throw new ValidationException("Token looks like GB-101");
        }
        return t;
    }

    /** Capitalises every word using a StringBuilder. */
    public static String titleCase(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        boolean startOfWord = true;
        for (char c : s.toCharArray()) {
            sb.append(startOfWord ? Character.toUpperCase(c) : Character.toLowerCase(c));
            startOfWord = (c == ' ' || c == '-' || c == '.');
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------ numbers for admin forms and CSV import

    /**
     * Whole number from a JSON number or a text cell such as " 40 ". Wrapper-class workout:
     * Number -> Integer (boxing), String -> Integer.valueOf, "40.0" is accepted but "4.5" is not.
     */
    public static int requireInt(String field, Object raw, int min, int max) {
        Integer value;
        if (raw instanceof Number n) {
            if (n.doubleValue() != Math.rint(n.doubleValue())) {
                throw new ValidationException(field + " must be a whole number");
            }
            value = Integer.valueOf(n.intValue());
        } else if (raw instanceof String s && !s.isBlank()) {
            try {
                value = Integer.valueOf((int) Math.rint(Double.parseDouble(s.trim())));
                if (Double.parseDouble(s.trim()) != value.doubleValue()) {
                    throw new ValidationException(field + " must be a whole number");
                }
            } catch (NumberFormatException e) {
                throw new ValidationException(field + " must be a number");
            }
        } else {
            throw new ValidationException(field + " is required");
        }
        if (value < min || value > max) {
            throw new ValidationException(field + " must be between " + min + " and " + max);
        }
        return value;
    }

    /** Money amount with at most two decimals, for example 12.5 or "45". */
    public static double requireMoney(String field, Object raw, double min, double max) {
        Double value;
        if (raw instanceof Number n) {
            value = Double.valueOf(n.doubleValue());
        } else if (raw instanceof String s && !s.isBlank()) {
            try {
                value = Double.valueOf(s.trim());
            } catch (NumberFormatException e) {
                throw new ValidationException(field + " must be a number");
            }
        } else {
            throw new ValidationException(field + " is required");
        }
        if (value.isNaN() || value < min || value > max) {
            throw new ValidationException(field + " must be between " + Math.round(min) + " and " + Math.round(max));
        }
        return Math.round(value * 100) / 100.0;
    }

    /** Trimmed text with a length limit. Control characters and the CSV/DB separators are rejected. */
    public static String requireText(String field, Object raw, int minLen, int maxLen) {
        String text = raw instanceof String s ? s.trim().replaceAll("\\s+", " ") : "";
        if (text.length() < minLen || text.length() > maxLen) {
            throw new ValidationException(field + " must be " + minLen + "-" + maxLen + " characters");
        }
        if (text.chars().anyMatch(Character::isISOControl) || text.indexOf('|') >= 0) {
            throw new ValidationException(field + " contains characters that are not allowed");
        }
        return text;
    }
}

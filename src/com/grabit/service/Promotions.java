package com.grabit.service;

import com.grabit.exception.InvalidOrderException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.DoubleUnaryOperator;

/**
 * Promo codes. Each code knows its own rule as a lambda (DoubleUnaryOperator: subtotal -> discount),
 * so adding a new offer is one line in the static block.
 */
public final class Promotions {

    /** One offer shown to students and applied by the server. */
    public record Promo(String code, String title, String rule, double minimum, DoubleUnaryOperator discount) { }

    private static final Map<String, Promo> OFFERS = new LinkedHashMap<>();

    static {
        add(new Promo("GRAB10", "10% off", "10% off, up to \u20b950, on orders of \u20b9100 or more", 100,
                subtotal -> Math.min(50, Math.round(subtotal * 0.10))));
        add(new Promo("CAMPUS20", "\u20b920 off", "Flat \u20b920 off orders of \u20b9150 or more", 150, subtotal -> 20));
        add(new Promo("FIRSTBITE", "\u20b930 off", "Flat \u20b930 off orders of \u20b9250 or more", 250, subtotal -> 30));
    }

    private Promotions() { }

    private static void add(Promo p) {
        OFFERS.put(p.code(), p);
    }

    /** Offers in a shape the web layer can send as JSON. */
    public static List<Map<String, Object>> describeAll() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Promo p : OFFERS.values()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("code", p.code());
            m.put("title", p.title());
            m.put("rule", p.rule());
            m.put("minimum", p.minimum());
            out.add(m);
        }
        return out;
    }

    /** Discount in rupees for this code and subtotal; blank code means no discount. */
    public static double discountFor(String rawCode, double subtotal) throws InvalidOrderException {
        if (rawCode == null || rawCode.isBlank()) {
            return 0;
        }
        Promo p = OFFERS.get(rawCode.trim().toUpperCase(Locale.ROOT));
        if (p == null) {
            throw new InvalidOrderException("Promo code " + rawCode.trim().toUpperCase(Locale.ROOT) + " is not valid");
        }
        if (subtotal < p.minimum()) {
            throw new InvalidOrderException(p.code() + " needs an order of at least \u20b9" + Math.round(p.minimum())
                    + ". Add \u20b9" + Math.round(p.minimum() - subtotal) + " more");
        }
        return Math.min(subtotal, p.discount().applyAsDouble(subtotal));
    }

    public static String normalise(String rawCode) {
        return rawCode == null ? "" : rawCode.trim().toUpperCase(Locale.ROOT);
    }
}

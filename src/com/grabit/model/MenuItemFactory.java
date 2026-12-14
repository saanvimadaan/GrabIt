package com.grabit.model;

import com.grabit.exception.ValidationException;
import com.grabit.util.Validator;

import java.time.DayOfWeek;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Factory: turns plain values (a database row, a CSV line, an admin form) back into the right
 * MenuItem subclass. This is polymorphism seen from the other side: the caller asks for "an item of
 * category X" and gets a MainCourse, Snack, Beverage or Dessert without ever writing {@code new}.
 */
public final class MenuItemFactory {

    public static final List<String> CATEGORIES = List.of("Meals", "Snacks", "Beverages", "Desserts");

    private static final Pattern ID = Pattern.compile("[A-Z]{1,3}\\d{1,3}");
    private static final Map<String, String> DEFAULT_EMOJI = Map.of(
            "Meals", "\uD83C\uDF5B", "Snacks", "\uD83E\uDD5F", "Beverages", "\u2615", "Desserts", "\uD83C\uDF6E");

    private MenuItemFactory() { }

    /**
     * Validates raw input (admin form, CSV row) and builds the item. Every problem is reported as an
     * unchecked ValidationException whose message names the field, so the screen can show it as is.
     */
    public static MenuItem fromInput(Map<String, ?> in) {
        String id = Validator.requireText("Id", in.get("id"), 2, 6).toUpperCase(Locale.ROOT);
        if (!ID.matcher(id).matches()) {
            throw new ValidationException("Id must look like M07 or SN12 (1-3 letters then 1-3 digits)");
        }
        String name = Validator.requireText("Name", in.get("name"), 2, 40);
        String category = canonicalCategory(in.get("category"));
        double price = Validator.requireMoney("Price", in.get("price"), 1, 2000);
        int stock = Validator.requireInt("Daily stock", in.get("stock"), 0, 500);
        Object variantRaw = in.get("variant");
        int variant = variantRaw == null || "".equals(variantRaw) ? defaultVariant(category)
                : Validator.requireInt("Variant", variantRaw, 0, 3);
        Object emojiRaw = in.get("emoji");
        String emoji = emojiRaw instanceof String e && !e.isBlank() ? Validator.requireText("Emoji", e, 1, 8)
                : DEFAULT_EMOJI.get(category);
        Object descRaw = in.get("description");
        String description = descRaw instanceof String d && !d.isBlank() ? Validator.requireText("Description", d, 1, 120) : "";
        return create(category, id, name, price, stock, emoji, description, parseDays(in.get("days")), variant);
    }

    private static int defaultVariant(String category) {
        return category.equals("Meals") ? 1 : 0;       // meals are vegetarian unless said otherwise
    }

    private static String canonicalCategory(Object raw) {
        String c = raw instanceof String s ? s.trim() : "";
        return CATEGORIES.stream()
                .filter(known -> known.equalsIgnoreCase(c))
                .findFirst()
                .orElseThrow(() -> new ValidationException("Category must be one of " + String.join(", ", CATEGORIES)));
    }

    /** Accepts "ALL", "MON|WED|FRI", "monday", or a JSON list of those. */
    public static Set<DayOfWeek> parseDays(Object raw) {
        List<String> parts = new ArrayList<>();
        if (raw instanceof Collection<?> c) {
            c.forEach(x -> parts.add(String.valueOf(x)));
        } else if (raw instanceof String s) {
            for (String p : s.split("[|;/ ]+")) {
                parts.add(p);
            }
        }
        Set<DayOfWeek> days = EnumSet.noneOf(DayOfWeek.class);
        for (String part : parts) {
            String p = part.trim().toUpperCase(Locale.ROOT);
            if (p.isEmpty()) continue;
            if (p.equals("ALL")) {
                return EnumSet.allOf(DayOfWeek.class);
            }
            DayOfWeek match = null;
            for (DayOfWeek d : DayOfWeek.values()) {
                if (d.name().equals(p) || d.name().startsWith(p) && p.length() >= 3) {
                    match = d;
                }
            }
            if (match == null) {
                throw new ValidationException("Unknown day \"" + part.trim() + "\" (use ALL or MON|TUE|...)");
            }
            days.add(match);
        }
        if (days.isEmpty()) {
            throw new ValidationException("Pick at least one day the dish is served");
        }
        return days;
    }

    /** "ALL" when served every day, else MON|WED|FRI. Used by the CSV export. */
    public static String daysToText(Set<DayOfWeek> days) {
        if (days.size() == 7) return "ALL";
        StringBuilder sb = new StringBuilder();
        for (DayOfWeek d : days) {
            if (sb.length() > 0) sb.append('|');
            sb.append(d.name(), 0, 3);
        }
        return sb.toString();
    }

    public static MenuItem create(String category, String id, String name, double price, int dailyStock,
                                  String emoji, String description, Set<DayOfWeek> days, int variant) {
        return switch (category) {
            case "Meals" -> new MainCourse(id, name, price, dailyStock, emoji, description, days, variant != 0);
            case "Snacks" -> new Snack(id, name, price, dailyStock, emoji, description, days, Math.max(0, Math.min(3, variant)));
            case "Beverages" -> new Beverage(id, name, price, dailyStock, emoji, description, days, variant != 0);
            case "Desserts" -> new Dessert(id, name, price, dailyStock, emoji, description, days);
            default -> throw new ValidationException("Unknown category: " + category);
        };
    }
}

package com.grabit.service;

import com.grabit.db.Database;
import com.grabit.model.Beverage;
import com.grabit.model.Dessert;
import com.grabit.model.MainCourse;
import com.grabit.model.MenuItem;
import com.grabit.model.Snack;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static java.time.DayOfWeek.FRIDAY;
import static java.time.DayOfWeek.MONDAY;
import static java.time.DayOfWeek.SATURDAY;
import static java.time.DayOfWeek.SUNDAY;
import static java.time.DayOfWeek.THURSDAY;
import static java.time.DayOfWeek.TUESDAY;
import static java.time.DayOfWeek.WEDNESDAY;

/**
 * Owns the menu. A LinkedHashMap keeps items in insertion order and gives O(1) lookup by id.
 * "Daily menus" work because each item knows which weekdays it is cooked on.
 */
public class MenuService {

    public static final String[] CATEGORIES = {"Meals", "Snacks", "Beverages", "Desserts"};

    private static final Set<DayOfWeek> ALL = EnumSet.allOf(DayOfWeek.class);

    private final Map<String, MenuItem> items = new LinkedHashMap<>();
    private final Database db;

    public MenuService(Database db) {
        this.db = db;
        seed();
        restoreStock();
    }

    private static Set<DayOfWeek> on(DayOfWeek first, DayOfWeek... rest) {
        return EnumSet.of(first, rest);
    }

    private void add(MenuItem item) {
        items.put(item.getId(), item);
    }

    private void seed() {
        // Meals
        add(new MainCourse("M01", "Veg Thali", 70, 40, "🍛", "Dal, seasonal sabzi, rice, two rotis and salad", ALL));
        add(new MainCourse("M02", "Rajma Chawal", 60, 35, "🍚", "Slow-cooked rajma over steamed rice", on(MONDAY, WEDNESDAY, FRIDAY, SUNDAY)));
        add(new MainCourse("M03", "Chole Bhature", 65, 30, "🫓", "Spicy chole with two fluffy bhature", on(TUESDAY, THURSDAY, SATURDAY)));
        add(new MainCourse("M04", "Paneer Butter Masala", 90, 25, "🧈", "Paneer in creamy tomato gravy with two rotis", on(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY, SATURDAY)));
        add(new MainCourse("M05", "Chicken Biryani", 110, 20, "🍗", "Dum-style biryani with raita", on(TUESDAY, THURSDAY, SATURDAY, SUNDAY), false));
        add(new MainCourse("M06", "Egg Fried Rice", 70, 25, "🍳", "Wok-tossed rice with egg and veggies", on(MONDAY, WEDNESDAY, FRIDAY), false));
        // Snacks
        add(new Snack("S01", "Samosa (2 pcs)", 20, 80, "🥟", "Crisp pastry with spiced potato filling", ALL, 1));
        add(new Snack("S02", "Veg Burger", 45, 40, "🍔", "Aloo-tikki patty, cheese slice, mint mayo", ALL, 0));
        add(new Snack("S03", "Masala Maggi", 35, 50, "🍜", "Street-style noodles with vegetables", ALL, 2));
        add(new Snack("S04", "Veg Sandwich", 40, 40, "🥪", "Grilled with chutney and cheese", on(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY, SATURDAY), 0));
        add(new Snack("S05", "French Fries", 40, 45, "🍟", "Salted, with peri-peri dust", ALL, 1));
        add(new Snack("S06", "Paneer Roll", 55, 35, "🌯", "Tandoori paneer wrapped in a rumali roti", on(MONDAY, TUESDAY, THURSDAY, FRIDAY, SATURDAY, SUNDAY), 2));
        // Beverages
        add(new Beverage("B01", "Masala Chai", 12, 150, "☕", "Ginger and cardamom chai", ALL, true));
        add(new Beverage("B02", "Cold Coffee", 40, 60, "🧋", "Blended with ice cream", ALL, false));
        add(new Beverage("B03", "Fresh Lime Soda", 25, 60, "🍋", "Sweet, salted or mixed", ALL, false));
        add(new Beverage("B04", "Sweet Lassi", 35, 40, "🥛", "Thick dahi lassi", on(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY, SATURDAY), false));
        // Desserts
        add(new Dessert("D01", "Gulab Jamun (2 pcs)", 30, 50, "🍮", "Warm, in saffron syrup", ALL));
        add(new Dessert("D02", "Ice Cream Cup", 30, 50, "🍨", "Vanilla, chocolate or butterscotch", ALL));
        add(new Dessert("D03", "Choco Brownie", 45, 30, "🍫", "Fudgy brownie with chocolate sauce", on(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY)));
    }

    /** Re-applies today's remaining portions after a restart. A new day starts with full stock. */
    private void restoreStock() {
        Map<String, Integer> saved = db.loadStock(LocalDate.now());
        for (Map.Entry<String, Integer> e : saved.entrySet()) {
            MenuItem item = items.get(e.getKey());
            if (item != null) {
                item.setStock(e.getValue());
            }
        }
    }

    public void persistStock() {
        Map<String, Integer> snapshot = new LinkedHashMap<>();
        for (MenuItem item : items.values()) {
            snapshot.put(item.getId(), item.getStock());
        }
        db.saveStock(LocalDate.now(), snapshot);
    }

    public Optional<MenuItem> find(String id) {
        return Optional.ofNullable(id == null ? null : items.get(id));
    }

    public Collection<MenuItem> all() {
        return Collections.unmodifiableCollection(items.values());
    }

    /**
     * Menu for a weekday, optionally narrowed by a search text and a category.
     * Searching is a case-insensitive "contains" on the name and the description.
     */
    public List<MenuItem> menuFor(DayOfWeek day, String query, String category) {
        String q = query == null ? "" : query.trim().toLowerCase();
        List<MenuItem> result = new ArrayList<>();
        for (MenuItem item : items.values()) {
            if (!item.isAvailableOn(day)) continue;
            if (category != null && !category.isBlank() && !category.equalsIgnoreCase("All")
                    && !item.getCategory().equalsIgnoreCase(category)) continue;
            if (!q.isEmpty()
                    && !item.getName().toLowerCase().contains(q)
                    && !item.getDescription().toLowerCase().contains(q)) continue;
            result.add(item);
        }
        // sort by section first, then alphabetically (Comparator chaining)
        Comparator<MenuItem> bySection = Comparator.comparingInt(i -> Arrays.asList(CATEGORIES).indexOf(i.getCategory()));
        result.sort(bySection.thenComparing(Comparator.naturalOrder()));
        return result;
    }
}

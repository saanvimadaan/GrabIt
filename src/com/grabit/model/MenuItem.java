package com.grabit.model;

import java.time.DayOfWeek;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Abstract parent of everything the canteen sells.
 *
 * Concepts shown here: abstraction, encapsulation, constructors, static members,
 * interfaces (Preparable, Reportable, Comparable) and thread-safe stock handling
 * with synchronized methods.
 */
public abstract class MenuItem implements Preparable, Reportable, Comparable<MenuItem> {

    /** static: one counter shared by every MenuItem object. */
    private static int itemsCreated = 0;

    private final String id;
    private final String name;
    private final double price;
    private final String emoji;
    private final String description;
    private final int dailyStock;
    private final Set<DayOfWeek> days;
    private int stock;

    protected MenuItem(String id, String name, double price, int dailyStock,
                       String emoji, String description, Set<DayOfWeek> days) {
        this.id = id;
        this.name = name;
        this.price = price;
        this.dailyStock = dailyStock;
        this.stock = dailyStock;
        this.emoji = emoji;
        this.description = description;
        this.days = EnumSet.copyOf(days);
        itemsCreated++;
    }

    public static int getItemsCreated() { return itemsCreated; }

    /** Abstract: every subclass must say which menu section it belongs to. */
    public abstract String getCategory();

    /** Small label shown on the card (Veg, Hot, ...). Subclasses override it. */
    public String getTag() { return ""; }

    /** Polymorphic description used by the console programs. */
    public String describe() {
        return String.format("%s [%s] Rs.%.0f", name, getCategory(), price);
    }

    // ---- stock handling: synchronized so two students can never take the last portion together ----

    public synchronized boolean reserve(int qty) {
        if (qty <= 0 || qty > stock) {
            return false;
        }
        stock -= qty;
        return true;
    }

    public synchronized void restock(int qty) {
        stock = Math.min(dailyStock, stock + qty);
    }

    public synchronized int getStock() { return stock; }

    public synchronized void setStock(int value) {
        this.stock = Math.max(0, Math.min(dailyStock, value));
    }

    public boolean isAvailableOn(DayOfWeek day) { return days.contains(day); }

    public String getId() { return id; }
    public String getName() { return name; }
    public double getPrice() { return price; }
    public String getEmoji() { return emoji; }
    public String getDescription() { return description; }
    public int getDailyStock() { return dailyStock; }

    @Override
    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("name", name);
        m.put("category", getCategory());
        m.put("tag", getTag());
        m.put("price", price);
        m.put("stock", getStock());
        m.put("emoji", emoji);
        m.put("description", description);
        m.put("prepMinutes", getPrepMinutes());
        return m;
    }

    @Override
    public int compareTo(MenuItem other) {
        return name.compareToIgnoreCase(other.name);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof MenuItem other && id.equals(other.id);
    }

    @Override
    public int hashCode() { return Objects.hash(id); }

    @Override
    public String toString() { return describe(); }
}

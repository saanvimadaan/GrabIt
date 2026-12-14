package com.grabit.model;

import java.time.DayOfWeek;
import java.util.Set;

public class Snack extends MenuItem {

    private final int spiceLevel; // 0 (mild) .. 3 (very spicy)

    public Snack(String id, String name, double price, int stock,
                 String emoji, String description, Set<DayOfWeek> days, int spiceLevel) {
        super(id, name, price, stock, emoji, description, days);
        this.spiceLevel = spiceLevel;
    }

    @Override public String getCategory() { return "Snacks"; }

    @Override public int getVariant() { return spiceLevel; }

    @Override public int getPrepMinutes() { return 3 + (spiceLevel > 1 ? 2 : 1); }

    @Override public String getTag() { return spiceLevel == 0 ? "Mild" : "Spicy " + "🌶".repeat(spiceLevel); }

    @Override
    public String describe() { return super.describe() + " spice=" + spiceLevel; }
}

package com.grabit.model;

import java.time.DayOfWeek;
import java.util.Set;

public class Beverage extends MenuItem {

    private final boolean hot;

    public Beverage(String id, String name, double price, int stock,
                    String emoji, String description, Set<DayOfWeek> days, boolean hot) {
        super(id, name, price, stock, emoji, description, days);
        this.hot = hot;
    }

    @Override public String getCategory() { return "Beverages"; }

    @Override public int getVariant() { return hot ? 1 : 0; }

    @Override public int getPrepMinutes() { return hot ? 2 : 3; }

    @Override public String getTag() { return hot ? "Hot" : "Cold"; }

    @Override
    public String describe() { return super.describe() + (hot ? " served hot" : " served cold"); }
}

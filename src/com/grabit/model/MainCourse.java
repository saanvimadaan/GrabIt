package com.grabit.model;

import java.time.DayOfWeek;
import java.util.Set;

/** Inheritance + constructor overloading (this(...) chaining) + method overriding. */
public class MainCourse extends MenuItem {

    private final boolean vegetarian;

    /** Convenience constructor: meals are vegetarian unless said otherwise. */
    public MainCourse(String id, String name, double price, int stock,
                      String emoji, String description, Set<DayOfWeek> days) {
        this(id, name, price, stock, emoji, description, days, true);
    }

    public MainCourse(String id, String name, double price, int stock,
                      String emoji, String description, Set<DayOfWeek> days, boolean vegetarian) {
        super(id, name, price, stock, emoji, description, days);
        this.vegetarian = vegetarian;
    }

    public boolean isVegetarian() { return vegetarian; }

    @Override public boolean isVeg() { return vegetarian; }

    @Override public int getVariant() { return vegetarian ? 1 : 0; }

    @Override public String getCategory() { return "Meals"; }

    @Override public int getPrepMinutes() { return vegetarian ? 8 : 10; }

    @Override public String getTag() { return vegetarian ? "Veg" : "Non-veg"; }

    @Override
    public String describe() {
        return super.describe() + (vegetarian ? " (veg)" : " (non-veg)");
    }
}

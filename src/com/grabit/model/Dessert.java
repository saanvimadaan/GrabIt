package com.grabit.model;

import java.time.DayOfWeek;
import java.util.Set;

public class Dessert extends MenuItem {

    public Dessert(String id, String name, double price, int stock,
                   String emoji, String description, Set<DayOfWeek> days) {
        super(id, name, price, stock, emoji, description, days);
    }

    @Override public String getCategory() { return "Desserts"; }

    @Override public int getPrepMinutes() { return 2; }

    @Override public String getTag() { return "Sweet"; }
}

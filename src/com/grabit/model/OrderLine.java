package com.grabit.model;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One line of an order. It stores a snapshot of the name/price at order time,
 * so later menu changes never rewrite history. Immutable (final class, final fields).
 */
public final class OrderLine implements Reportable {

    private final String itemId;
    private final String name;
    private final String category;
    private final double unitPrice;
    private final int qty;
    private final int prepMinutes;

    public OrderLine(String itemId, String name, String category, double unitPrice, int qty, int prepMinutes) {
        this.itemId = itemId;
        this.name = name;
        this.category = category;
        this.unitPrice = unitPrice;
        this.qty = qty;
        this.prepMinutes = prepMinutes;
    }

    public String getItemId() { return itemId; }
    public String getName() { return name; }
    public String getCategory() { return category; }
    public double getUnitPrice() { return unitPrice; }
    public int getQty() { return qty; }
    public int getPrepMinutes() { return prepMinutes; }
    public double getSubtotal() { return unitPrice * qty; }

    @Override
    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", itemId);
        m.put("name", name);
        m.put("category", category);
        m.put("price", unitPrice);
        m.put("qty", qty);
        m.put("subtotal", getSubtotal());
        return m;
    }
}

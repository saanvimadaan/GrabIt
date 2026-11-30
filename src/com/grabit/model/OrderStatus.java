package com.grabit.model;

/** Life-cycle of an order: PLACED -> PREPARING -> READY -> COLLECTED (or CANCELLED while still PLACED). */
public enum OrderStatus {
    PLACED(0, "Order placed"),
    PREPARING(1, "Being prepared"),
    READY(2, "Ready for pickup"),
    COLLECTED(3, "Collected"),
    CANCELLED(-1, "Cancelled");

    private final int step;
    private final String label;

    OrderStatus(int step, String label) {
        this.step = step;
        this.label = label;
    }

    public int getStep() { return step; }
    public String getLabel() { return label; }
}

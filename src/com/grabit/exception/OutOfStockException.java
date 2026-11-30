package com.grabit.exception;

/** Thrown when a student asks for more portions than are left. */
public class OutOfStockException extends GrabItException {

    private static final long serialVersionUID = 1L;

    private final String itemName;
    private final int available;

    public OutOfStockException(String itemName, int available) {
        super(available <= 0
                ? itemName + " is sold out"
                : "Only " + available + " left of " + itemName, 409);
        this.itemName = itemName;
        this.available = available;
    }

    public String getItemName() { return itemName; }
    public int getAvailable() { return available; }
}
